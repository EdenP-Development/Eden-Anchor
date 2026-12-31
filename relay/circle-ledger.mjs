// EA-CIRCLE-01A.2. Transactional domain ledger; NO HTTP or FCM route.
// Every actor/recipient identity here must be resolved by a trusted enrollment layer.
// Adapter must provide synchronous transaction(fn), run(sql,...args), get(sql,...args).
import {authorizeConnection} from "./circle-policy.mjs";

const isId=x=>typeof x==="string"&&/^[a-f0-9]{64}$/.test(x);
const isTime=x=>Number.isSafeInteger(x)&&x>=0&&x<=Number.MAX_SAFE_INTEGER-2*86400000;
const DAY=86400000, HOUR=3600000;
export const limits=Object.freeze({hour:20,day:60,inviteMs:DAY,retentionMs:2*DAY});

export class CircleLedger {
  constructor(db) {
    this.db=db;
    db.transaction(()=>{
      db.run(`CREATE TABLE IF NOT EXISTS circle_pairs (
        id TEXT PRIMARY KEY, inviter TEXT NOT NULL, invitee TEXT NOT NULL,
        low TEXT NOT NULL, high TEXT NOT NULL, state TEXT NOT NULL,
        revision INTEGER NOT NULL, expires INTEGER NOT NULL,
        inviter_paused INTEGER NOT NULL DEFAULT 0, invitee_paused INTEGER NOT NULL DEFAULT 0,
        UNIQUE(low,high), CHECK(inviter<>invitee),
        CHECK(state IN ('pending','active','revoked')))`);
      db.run(`CREATE TABLE IF NOT EXISTS circle_claims (
        pair_id TEXT NOT NULL, event_id TEXT NOT NULL, sender TEXT NOT NULL, at INTEGER NOT NULL,
        PRIMARY KEY(pair_id,event_id))`);
      db.run("CREATE INDEX IF NOT EXISTS circle_claim_direction ON circle_claims(pair_id,sender,at)");
      const signalTable=name=>`CREATE TABLE IF NOT EXISTS ${name} (
        pair_id TEXT NOT NULL, event_id TEXT NOT NULL, sender TEXT NOT NULL, recipient TEXT NOT NULL,
        kind TEXT NOT NULL CHECK(kind IN ('thinking_of_you','love','hug','here_for_you','talk_when_free','heart')),
        revision INTEGER NOT NULL, created_at INTEGER NOT NULL, queued_at INTEGER NOT NULL, expires_at INTEGER NOT NULL,
        PRIMARY KEY(pair_id,event_id), CHECK(sender<>recipient))`;
      db.run(signalTable("circle_signals"));
      // Preserve existing queued notes when upgrading a deployed fixed-kind ledger.
      const schema=db.get("SELECT sql FROM sqlite_master WHERE type='table' AND name='circle_signals'");
      if(!schema.sql.includes("'heart'")){
        db.run(signalTable("circle_signals_heart"));
        db.run("INSERT INTO circle_signals_heart(pair_id,event_id,sender,recipient,kind,revision,created_at,queued_at,expires_at) SELECT pair_id,event_id,sender,recipient,kind,revision,created_at,queued_at,expires_at FROM circle_signals");
        db.run("DROP TABLE circle_signals");
        db.run("ALTER TABLE circle_signals_heart RENAME TO circle_signals");
      }
      db.run("CREATE INDEX IF NOT EXISTS circle_signal_recipient ON circle_signals(recipient,queued_at)");
    });
  }
  // Pair ID generated server-side. Inviter must identify an already independently verified recipient.
  // No bearer invitation, contact enumeration, endpoint or enrollment is implemented.
  propose({pairId,inviter,invitee,now}) {
    if(![pairId,inviter,invitee].every(isId)||inviter===invitee||!isTime(now))return "invalid";
    const [low,high]=[inviter,invitee].sort();
    return this.db.transaction(()=>{
      if(this.db.get("SELECT id FROM circle_pairs WHERE id=? OR (low=? AND high=?)",pairId,low,high))return "unavailable";
      this.db.run("INSERT INTO circle_pairs(id,inviter,invitee,low,high,state,revision,expires) VALUES (?,?,?,?,?,'pending',1,?)",
        pairId,inviter,invitee,low,high,now+limits.inviteMs);
      return "pending";
    });
  }
  accept({pairId,actor,now}) {
    if(!isId(pairId)||!isId(actor)||!isTime(now))return "invalid";
    return this.db.transaction(()=>{
      const p=this.db.get("SELECT * FROM circle_pairs WHERE id=?",pairId);
      if(!p||p.invitee!==actor||p.state!=="pending"||now>=p.expires)return "denied";
      this.db.run("UPDATE circle_pairs SET state='active',revision=revision+1 WHERE id=?",pairId);
      return "accepted";
    });
  }
  // Internal, only called by confirmed pairing domain within its existing transaction.
  activateConfirmedInTransaction({pairId,inviter,invitee,now}) {
    if(![pairId,inviter,invitee].every(isId)||inviter===invitee||!isTime(now))return "invalid";
    const [low,high]=[inviter,invitee].sort();
    if(this.db.get("SELECT id FROM circle_pairs WHERE id=? OR (low=? AND high=?)",pairId,low,high))return "unavailable";
    this.db.run("INSERT INTO circle_pairs(id,inviter,invitee,low,high,state,revision,expires) VALUES (?,?,?,?,?,'active',2,?)",
      pairId,inviter,invitee,low,high,now);
    return "active";
  }
  setPaused({pairId,actor,paused}) {
    return this.db.transaction(()=>this.#pauseInTransaction(pairId,actor,paused));
  }
  #pauseInTransaction(pairId,actor,paused) {
    if(!isId(pairId)||!isId(actor)||typeof paused!=="boolean")return "invalid";
    const p=this.db.get("SELECT * FROM circle_pairs WHERE id=?",pairId);
    if(!p||p.state!=="active"||![p.inviter,p.invitee].includes(actor))return "denied";
    const column=actor===p.inviter?"inviter_paused":"invitee_paused";
    if(Boolean(p[column])===paused)return "unchanged";
    this.db.run(`UPDATE circle_pairs SET ${column}=?,revision=revision+1 WHERE id=?`,Number(paused),pairId);
    this.db.run("DELETE FROM circle_signals WHERE pair_id=?",pairId);
    return paused?"paused":"resumed";
  }
  revoke({pairId,actor}) {
    return this.db.transaction(()=>this.#revokeInTransaction(pairId,actor));
  }
  #revokeInTransaction(pairId,actor) {
    if(!isId(pairId)||!isId(actor))return "invalid";
    const p=this.db.get("SELECT * FROM circle_pairs WHERE id=?",pairId);
    if(!p||![p.inviter,p.invitee].includes(actor))return "denied";
    if(p.state==="revoked")return "unchanged";
    this.db.run("UPDATE circle_pairs SET state='revoked',revision=revision+1 WHERE id=?",pairId);
    this.db.run("DELETE FROM circle_signals WHERE pair_id=?",pairId);
    return "revoked";
  }
  // Durable member-only state, independent of short-lived invitation records.
  // No partner identity, pause status or activity history is returned.
  async pairStateWithCredential({registry,token,pairId,now}) {
    if(registry?.db!==this.db||!isId(pairId)||!isTime(now))return {result:"denied"};
    return (await registry.withCredential(token,now,p=>{
      const row=this.db.get("SELECT * FROM circle_pairs WHERE id=?",pairId);
      if(!row||![row.inviter,row.invitee].includes(p.deviceId))return {result:"denied"};
      if(row.state!=="active"||![row.inviter,row.invitee].every(id=>registry.isActiveDeviceInTransaction(id,now)))
        return {result:"closed"};
      const incomingPaused=Boolean(row[p.deviceId===row.inviter?"inviter_paused":"invitee_paused"]);
      return {result:"active",pairId,revision:row.revision,incomingPaused};
    }))??{result:"denied"};
  }
  async pauseWithCredential({registry,token,pairId,paused,now}) {
    if(registry?.db!==this.db||!isTime(now))return "denied";
    return (await registry.withCredential(token,now,p=>this.#pauseInTransaction(pairId,p.deviceId,paused)))??"denied";
  }
  async revokeWithCredential({registry,token,pairId,now}) {
    if(registry?.db!==this.db||!isTime(now))return "denied";
    return (await registry.withCredential(token,now,p=>this.#revokeInTransaction(pairId,p.deviceId)))??"denied";
  }
  // Internal server grant, never taken from event JSON or exposed as a public read route.
  #grant(row) {
    if(!row)return null;
    return {id:row.id,revision:row.revision,active:row.state==="active",
      members:[{id:row.inviter,accepted:true,connectionEnabled:row.state==="active",paused:Boolean(row.inviter_paused)},
        {id:row.invitee,accepted:row.state==="active",connectionEnabled:row.state==="active",paused:Boolean(row.invitee_paused)}]};
  }
  claim({actor,event,now}) {
    if(!isId(actor)||!isTime(now))return {result:"denied"};
    return this.db.transaction(()=>this.#claimInTransaction(actor,event,now));
  }
  // Trusted server adapter must supply the registry sharing this exact transaction adapter.
  // Credential, actor grant, recipient validity and claim are verified atomically.
  async claimWithCredential({registry,token,event,now}) {
    if(registry?.db!==this.db||!isTime(now))return {result:"denied"};
    const result=await registry.withCredential(token,now,p=>
      this.#claimInTransaction(p.deviceId,event,now,id=>registry.isActiveDeviceInTransaction(id,now)));
    return result??{result:"denied"};
  }
  // Fixed signals only; no journal, medical alert, read receipt or delivery proof.
  // All access remains inside an authenticated registry transaction.
  #pruneSignalsInTransaction(now) {
    this.db.run(`DELETE FROM circle_signals WHERE expires_at<=? OR NOT EXISTS (
      SELECT 1 FROM circle_pairs p
      WHERE p.id=circle_signals.pair_id AND p.state='active' AND p.revision=circle_signals.revision
        AND ((p.inviter=circle_signals.sender AND p.invitee=circle_signals.recipient AND p.invitee_paused=0)
          OR (p.invitee=circle_signals.sender AND p.inviter=circle_signals.recipient AND p.inviter_paused=0))
    ) OR NOT EXISTS (
      SELECT 1 FROM circle_devices d WHERE d.id=circle_signals.sender AND d.revoked=0 AND d.issued_at<=? AND d.expires_at>?
    ) OR NOT EXISTS (
      SELECT 1 FROM circle_devices d WHERE d.id=circle_signals.recipient AND d.revoked=0 AND d.issued_at<=? AND d.expires_at>?
    )`,now,now,now,now,now);
  }
  async enqueueWithCredential({registry,token,event,now}) {
    if(registry?.db!==this.db||!isTime(now))return {result:"denied"};
    return (await registry.withCredential(token,now,p=>{
      this.#pruneSignalsInTransaction(now);
      const claimed=this.#claimInTransaction(p.deviceId,event,now,id=>registry.isActiveDeviceInTransaction(id,now));
      if(claimed.result!=="claimed")return claimed;
      // Queue insert and replay/rate claim succeed or roll back together.
      this.db.run("INSERT INTO circle_signals(pair_id,event_id,sender,recipient,kind,revision,created_at,queued_at,expires_at) VALUES (?,?,?,?,?,?,?,?,?)",
        event.pairId,event.eventId,p.deviceId,claimed.recipientId,event.kind,claimed.revision,event.createdAt,now,claimed.expiresAt);
      return {result:"queued",expiresAt:claimed.expiresAt};
    }))??{result:"denied"};
  }
  async nextSignalWithCredential({registry,token,now}) {
    if(registry?.db!==this.db||!isTime(now))return {result:"denied"};
    return (await registry.withCredential(token,now,p=>{
      this.#pruneSignalsInTransaction(now);
      const row=this.db.get("SELECT pair_id,event_id,kind,revision,created_at,expires_at FROM circle_signals WHERE recipient=? ORDER BY queued_at,event_id LIMIT 1",p.deviceId);
      if(!row)return {result:"empty"};
      // Same event may appear until receiver durably processes and acknowledges it.
      return {result:"available",signal:{pairId:row.pair_id,eventId:row.event_id,kind:row.kind,revision:row.revision,
        createdAt:row.created_at,expiresAt:row.expires_at}};
    }))??{result:"denied"};
  }
  async acknowledgeSignalWithCredential({registry,token,pairId,eventId,revision,now}) {
    if(registry?.db!==this.db||!isTime(now)||!isId(pairId)||!isId(eventId)||!Number.isSafeInteger(revision)||revision<1)
      return {result:"denied"};
    return (await registry.withCredential(token,now,p=>{
      this.#pruneSignalsInTransaction(now);
      const row=this.db.get("SELECT event_id FROM circle_signals WHERE pair_id=? AND event_id=? AND revision=? AND recipient=?",
        pairId,eventId,revision,p.deviceId);
      if(!row)return {result:"unavailable"};
      this.db.run("DELETE FROM circle_signals WHERE pair_id=? AND event_id=? AND revision=? AND recipient=?",
        pairId,eventId,revision,p.deviceId);
      // Internal cleanup, never exposed as a read receipt.
      return {result:"removed"};
    }))??{result:"denied"};
  }
  #claimInTransaction(actor,event,now,recipientAllowed=()=>true) {
      const row=isId(event?.pairId)?this.db.get("SELECT * FROM circle_pairs WHERE id=?",event.pairId):null;
      const result=authorizeConnection({authenticatedSender:actor,pair:this.#grant(row),event,now});
      if(result.result!=="eligible")return result;
      if(!recipientAllowed(result.recipientId))return {result:"denied"};
      this.db.run("DELETE FROM circle_claims WHERE at < ?",now-limits.retentionMs);
      if(this.db.get("SELECT event_id FROM circle_claims WHERE pair_id=? AND event_id=?",row.id,event.eventId))
        return {result:"duplicate"};
      const count=window=>Number(this.db.get("SELECT COUNT(*) AS n FROM circle_claims WHERE pair_id=? AND sender=? AND at>?",
        row.id,actor,now-window).n);
      if(count(HOUR)>=limits.hour||count(DAY)>=limits.day)return {result:"limited"};
      this.db.run("INSERT INTO circle_claims(pair_id,event_id,sender,at) VALUES (?,?,?,?)",row.id,event.eventId,actor,now);
      // Durable claim only; does not imply queue, send, delivery, or read. No payload retained.
      return {result:"claimed",recipientId:result.recipientId,expiresAt:result.expiresAt,revision:row.revision};
  }
}
