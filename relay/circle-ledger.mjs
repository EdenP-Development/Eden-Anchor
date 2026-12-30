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
    return "revoked";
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
