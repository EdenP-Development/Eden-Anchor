// EA-CIRCLE-01A.4 — internal opt-in invitation flow. No live endpoint, QR renderer,
// transport, enrollment route, or production deployment. Short code is for human
// comparison only; actual authorization always requires current install credential.
const ID=/^[a-f0-9]{64}$/;
const CODE=/^[a-f0-9]{8}$/;
// 50 random bits, readable as two 5-character groups. A friend code is a
// one-use invitation credential, not the legacy comparison code.
const FRIEND_ALPHABET="0123456789ABCDEFGHJKMNPQRSTVWXYZ";
export const isFriendCode=x=>typeof x==="string"&&/^[0-9A-HJKMNP-TV-Z]{10}$/.test(x);
export const isDisplayName=x=>typeof x==="string"&&x.length<=32&&x===x.trim()&&!/[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u.test(x);
export const isProfileCode=x=>typeof x==="string"&&/^P-[0-9A-HJKMNP-TV-Z]{10}$/.test(x);
function randomFriendCode(){
  const b=crypto.getRandomValues(new Uint8Array(10));
  try{return Array.from(b,v=>FRIEND_ALPHABET[v&31]).join("");}finally{b.fill(0);}
}
const WINDOW=15*60000, DAY=86400000, WEB_WINDOW=5*60000;
const validId=x=>typeof x==="string"&&ID.test(x);
const validTime=x=>Number.isSafeInteger(x)&&x>=0&&x<=Number.MAX_SAFE_INTEGER-2*DAY;
function hex(bytes){return Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");}
function randomHex(n){const b=crypto.getRandomValues(new Uint8Array(n));try{return hex(b);}finally{b.fill(0);}}
async function digest(s){const b=new TextEncoder().encode(s);try{return hex(new Uint8Array(await crypto.subtle.digest("SHA-256",b)));}finally{b.fill(0);}}
const denied=()=>({result:"denied"});

export class CirclePairing {
  constructor(registry,ledger) {
    if(!registry?.db||registry.db!==ledger?.db)throw new TypeError("Shared transaction required");
    this.registry=registry;this.ledger=ledger;this.db=registry.db;
    this.db.transaction(()=>this.db.run(`CREATE TABLE IF NOT EXISTS circle_invites (
      id TEXT PRIMARY KEY, secret_hash TEXT UNIQUE, creator TEXT NOT NULL, joining TEXT,
      created INTEGER NOT NULL, expires INTEGER NOT NULL, code TEXT,
      creator_yes INTEGER NOT NULL DEFAULT 0, joining_yes INTEGER NOT NULL DEFAULT 0,
      state TEXT NOT NULL CHECK(state IN ('open','joined','active','cancelled')))`));
    this.db.transaction(()=>this.db.run(`CREATE TABLE IF NOT EXISTS circle_friend_codes (
      code_hash TEXT PRIMARY KEY, invite_id TEXT NOT NULL UNIQUE, expires INTEGER NOT NULL)`));
    this.db.transaction(()=>{
      this.db.run("CREATE TABLE IF NOT EXISTS circle_profiles (device TEXT PRIMARY KEY,code TEXT NOT NULL UNIQUE)");
      this.db.run("CREATE TABLE IF NOT EXISTS circle_profile_names (device TEXT PRIMARY KEY,display_name TEXT NOT NULL)");
      this.db.run("CREATE TABLE IF NOT EXISTS circle_profile_requests (id TEXT PRIMARY KEY,sender TEXT NOT NULL,recipient TEXT NOT NULL,low TEXT NOT NULL,high TEXT NOT NULL,state TEXT NOT NULL CHECK(state IN ('pending','declined','active')),expires INTEGER NOT NULL,UNIQUE(low,high))");
    });
    this.db.transaction(()=>this.db.run(`CREATE TABLE IF NOT EXISTS circle_web_pending (
      proof_hash TEXT PRIMARY KEY, invite_id TEXT NOT NULL,
      created INTEGER NOT NULL, expires INTEGER NOT NULL,
      used INTEGER NOT NULL DEFAULT 0 CHECK(used IN (0,1)))`));
  }
  // A profile code is a public address, not an invitation secret or a login.
  async profile({token,now}){
    const candidate="P-"+randomFriendCode();
    return this.#auth(token,now,actor=>{
      const existing=this.db.get("SELECT code FROM circle_profiles WHERE device=?",actor);
      if(existing){
        const name=this.db.get("SELECT display_name FROM circle_profile_names WHERE device=?",actor)?.display_name;
        return {result:"profile",profileCode:existing.code,...(name?{displayName:name}:{})};
      }
      if(this.db.get("SELECT 1 FROM circle_profiles WHERE code=?",candidate))return {result:"limited"};
      this.db.run("INSERT INTO circle_profiles(device,code) VALUES (?,?)",actor,candidate);
      return {result:"profile",profileCode:candidate};
    });
  }
  // Optional alias only; no name lookup and no notebook content.
  async setProfileName({token,now,displayName}){
    if(!isDisplayName(displayName))return denied();
    return this.#auth(token,now,actor=>{
      const profile=this.db.get("SELECT code FROM circle_profiles WHERE device=?",actor);
      if(!profile)return denied();
      if(displayName)this.db.run("INSERT INTO circle_profile_names(device,display_name) VALUES (?,?) ON CONFLICT(device) DO UPDATE SET display_name=excluded.display_name",actor,displayName);
      else this.db.run("DELETE FROM circle_profile_names WHERE device=?",actor);
      return {result:"profile",profileCode:profile.code,...(displayName?{displayName}:{})};
    });
  }
  async requestFriend({token,now,profileCode,consent}){
    if(consent!==true||!isProfileCode(profileCode))return denied();
    const requestId=randomHex(32);
    return this.#auth(token,now,actor=>{
      const sender=this.db.get("SELECT code FROM circle_profiles WHERE device=?",actor);
      const target=this.db.get("SELECT device FROM circle_profiles WHERE code=?",profileCode);
      if(!sender||!target||target.device===actor||!this.registry.isActiveDeviceInTransaction(target.device,now))return denied();
      this.db.run("DELETE FROM circle_profile_requests WHERE state!='active' AND expires<=?",now);
      const [low,high]=[actor,target.device].sort();
      if(this.db.get("SELECT 1 FROM circle_pairs WHERE low=? AND high=?",low,high))return {result:"unavailable"};
      const existing=this.db.get("SELECT id,sender,state FROM circle_profile_requests WHERE low=? AND high=?",low,high);
      if(existing)return existing.sender===actor&&existing.state==="pending"?{result:"requested",requestId:existing.id}:{result:"unavailable"};
      const count=Number(this.db.get("SELECT COUNT(*) n FROM circle_profile_requests WHERE sender=? AND state!='active'",actor).n);
      if(count>=4)return {result:"limited"};
      this.db.run("INSERT INTO circle_profile_requests(id,sender,recipient,low,high,state,expires) VALUES (?,?,?,?,?,'pending',?)",
        requestId,actor,target.device,low,high,now+7*DAY);
      return {result:"requested",requestId};
    });
  }
  async profileRequests({token,now}){
    return this.#auth(token,now,actor=>{
      const requests=[];
      for(let offset=0;offset<16;offset++){
        const row=this.db.get("SELECT r.*,p.code FROM circle_profile_requests r JOIN circle_profiles p ON p.device=CASE WHEN r.sender=? THEN r.recipient ELSE r.sender END JOIN circle_devices d ON d.id=p.device LEFT JOIN circle_pairs cp ON cp.id=r.id WHERE (r.sender=? OR r.recipient=?) AND d.revoked=0 AND d.expires_at>? AND ((r.state='active' AND cp.state='active') OR (r.state!='active' AND r.expires>?)) ORDER BY r.id LIMIT 1 OFFSET ?",actor,actor,actor,now,now,offset);
        if(!row)break;
        const other=row.sender===actor?row.recipient:row.sender;
        if(!this.registry.isActiveDeviceInTransaction(other,now))continue;
        const pair=row.state==="active"?this.db.get("SELECT state,revision FROM circle_pairs WHERE id=?",row.id):null;
        if(row.state==="active"&&pair?.state!=="active")continue;
        const incoming=row.recipient===actor;
        // A sender may see the recipient name only after acceptance. The recipient
        // can see the name the sender chose to share with their pending request.
        const name=(row.state==="active"||(row.state==="pending"&&incoming))?this.db.get("SELECT display_name FROM circle_profile_names WHERE device=?",other)?.display_name:null;
        requests.push({requestId:row.id,profileCode:row.code,direction:incoming?"incoming":"outgoing",
          state:row.state,...(name?{displayName:name}:{}),...(pair?{pairId:row.id,revision:pair.revision}:{})});
      }
      return {result:"requests",requests};
    });
  }
  async respondFriend({token,now,requestId,accept}){
    if(!validId(requestId)||typeof accept!=="boolean")return denied();
    return this.#auth(token,now,actor=>{
      const row=this.db.get("SELECT * FROM circle_profile_requests WHERE id=?",requestId);
      if(!row||row.recipient!==actor||!this.registry.isActiveDeviceInTransaction(row.sender,now))return denied();
      if(row.state==="active"&&accept){
        const pair=this.db.get("SELECT state,revision FROM circle_pairs WHERE id=?",row.id);
        return pair?.state==="active"?{result:"active",pairId:row.id,revision:pair.revision}:denied();
      }
      if(row.state!=="pending"||row.expires<=now)return denied();
      if(!accept){
        this.db.run("UPDATE circle_profile_requests SET state='declined' WHERE id=?",row.id);
        return {result:"declined"};
      }
      if(this.ledger.activateConfirmedInTransaction({pairId:row.id,inviter:row.sender,invitee:actor,now})!=="active")return {result:"unavailable"};
      this.db.run("UPDATE circle_profile_requests SET state='active' WHERE id=?",row.id);
      return {result:"active",pairId:row.id,revision:2};
    });
  }
  async #auth(token,now,fn){
    if(!validTime(now))return denied();
    return (await this.registry.withCredential(token,now,p=>fn(p.deviceId)))??denied();
  }
  #open(row,now){return !!row&&now>=row.created&&now<row.expires;}
  async create({token,now,consent,link=false,friendCode=false}) {
    if(consent!==true||!validTime(now)||(friendCode===true&&link!==true))return denied();
    const id=randomHex(32),secret=randomHex(32),hash=await digest(secret);
    const short=friendCode===true?randomFriendCode():null;
    const shortHash=short===null?null:await digest(short);
    return this.#auth(token,now,actor=>{
      this.db.run("DELETE FROM circle_friend_codes WHERE expires<=?",now);
      this.db.run("DELETE FROM circle_invites WHERE created < ?",now-2*DAY);
      const active=Number(this.db.get("SELECT COUNT(*) AS n FROM circle_invites WHERE creator=? AND expires>? AND state IN ('open','joined')",actor,now).n);
      const daily=Number(this.db.get("SELECT COUNT(*) AS n FROM circle_invites WHERE creator=? AND created>?",actor,now-DAY).n);
      if(active>=3||daily>=12||shortHash!==null&&this.db.get("SELECT 1 FROM circle_friend_codes WHERE code_hash=?",shortHash))return {result:"limited"};
      this.db.run("INSERT INTO circle_invites(id,secret_hash,creator,created,expires,creator_yes,state) VALUES (?,?,?,?,?,?,'open')",id,hash,actor,now,now+WINDOW,Number(link===true));
      if(shortHash!==null)this.db.run("INSERT INTO circle_friend_codes(code_hash,invite_id,expires) VALUES (?,?,?)",shortHash,id,now+WINDOW);
      // Both credentials refer to the same one-use invitation; no raw code is stored.
      return {result:"open",inviteId:id,secret,expiresAt:now+WINDOW,...(short===null?{}:{friendCode:short})};
    });
  }
  async join({token,secret,now,consent}) {
    if(consent!==true||!validId(secret)||!validTime(now))return denied();
    const hash=await digest(secret),code=randomHex(4);
    return this.#auth(token,now,actor=>{
      const row=this.db.get("SELECT * FROM circle_invites WHERE secret_hash=?",hash);
      if(!this.#open(row,now)||row.state!=="open"||row.creator_yes!==0||row.creator===actor||
        !this.registry.isActiveDeviceInTransaction(row.creator,now))return denied();
      this.db.run("UPDATE circle_invites SET joining=?,code=?,state='joined',secret_hash=NULL WHERE id=?",actor,code,row.id);
      return {result:"joined",inviteId:row.id,comparisonCode:code,expiresAt:row.expires};
    });
  }
  // Creator deliberately approves the one-use link. Legacy comparison invitations cannot use it.
  async acceptLink({token,inviteId,secret,now,consent,newInstall=false}) {
    if(consent!==true||!validId(inviteId)||!validId(secret)||!validTime(now))return denied();
    const hash=await digest(secret);
    const activate=actor=>this.#activateLink(inviteId,hash,actor,now);
    return newInstall===true?this.registry.issueFromApprovedInvite(now,activate):this.#auth(token,now,activate);
  }
  #validLink(inviteId,hash,now){
    const row=this.db.get("SELECT * FROM circle_invites WHERE id=? AND secret_hash=?",inviteId,hash);
    return this.#open(row,now)&&row.state==="open"&&row.creator_yes===1&&
      this.registry.isActiveDeviceInTransaction(row.creator,now)?row:null;
  }
  async acceptCode({token,friendCode,now,consent,newInstall=false}){
    if(consent!==true||!isFriendCode(friendCode)||!validTime(now))return denied();
    const hash=await digest(friendCode);
    const activate=actor=>{
      const row=this.db.get("SELECT i.* FROM circle_friend_codes c JOIN circle_invites i ON i.id=c.invite_id WHERE c.code_hash=? AND c.expires>?",hash,now);
      if(!this.#open(row,now)||row.state!=="open"||row.creator_yes!==1||
        !this.registry.isActiveDeviceInTransaction(row.creator,now))return denied();
      return this.#activateApproved(row,actor,now);
    };
    return newInstall===true?this.registry.issueFromApprovedInvite(now,activate):this.#auth(token,now,activate);
  }
  #activateLink(inviteId,hash,actor,now){
    return this.#activateApproved(this.#validLink(inviteId,hash,now),actor,now);
  }
  #activateApproved(row,actor,now){
    if(!row||row.creator===actor)return denied();
    const activated=this.ledger.activateConfirmedInTransaction({pairId:row.id,inviter:row.creator,invitee:actor,now});
    if(activated!=="active")return {result:"unavailable"};
    this.db.run("UPDATE circle_invites SET joining=?,state='active',joining_yes=1,secret_hash=NULL,code=NULL WHERE id=?",actor,row.id);
    this.db.run("DELETE FROM circle_friend_codes WHERE invite_id=?",row.id);
    return {result:"active",pairId:row.id,revision:2};
  }
  // Synthetic-only browser enrollment foundation. No HTTP route is registered.
  // The server creates the proof before any install exists. Future web adapter
  // must deliver it only as an HttpOnly cookie and receive it back before commit.
  async prepareWebInvite({inviteId,secret,now,consent}){
    if(consent!==true||!validId(inviteId)||!validId(secret)||!validTime(now))return denied();
    const proof=randomHex(32),[hash,proofHash]=await Promise.all([digest(secret),digest(proof)]);
    return this.db.transaction(()=>{
      this.db.run("DELETE FROM circle_web_pending WHERE expires<=?",now);
      const row=this.#validLink(inviteId,hash,now);
      if(!row)return denied();
      const count=Number(this.db.get("SELECT COUNT(*) n FROM circle_web_pending").n);
      const perInvite=Number(this.db.get("SELECT COUNT(*) n FROM circle_web_pending WHERE invite_id=?",inviteId).n);
      if(count>=32||perInvite>=4)return {result:"limited"};
      const expiresAt=Math.min(row.expires,now+WEB_WINDOW);
      this.db.run("INSERT INTO circle_web_pending(proof_hash,invite_id,created,expires) VALUES (?,?,?,?)",proofHash,inviteId,now,expiresAt);
      return {result:"prepared",proof,expiresAt};
    });
  }
  #pending(proofHash,inviteId,now,used){
    const row=this.db.get("SELECT * FROM circle_web_pending WHERE proof_hash=? AND invite_id=?",proofHash,inviteId);
    return !!row&&now>=row.created&&now<row.expires&&row.used===used;
  }
  async commitWebInvite({inviteId,secret,proof,now,consent}){
    if(consent!==true||![inviteId,secret,proof].every(validId)||!validTime(now))return denied();
    const [hash,proofHash]=await Promise.all([digest(secret),digest(proof)]);
    const result=await this.registry.issueFromApprovedInvite(now,actor=>{
      if(!this.#pending(proofHash,inviteId,now,0))return denied();
      const activated=this.#activateLink(inviteId,hash,actor,now);
      if(activated.result==="active")this.db.run("UPDATE circle_web_pending SET used=1 WHERE proof_hash=?",proofHash);
      return activated;
    },proof);
    // No token returned from this method: the browser already holds the proof.
    return result.result==="linked"?{result:"connected",expiresAt:result.expiresAt}:result;
  }
  // Recovery needs the original cookie proof, not the consumed invite secret.
  // Bound by the original pending lifetime and current pair membership/authority.
  async recoverWebInvite({inviteId,proof,now}){
    if(![inviteId,proof].every(validId)||!validTime(now))return denied();
    const proofHash=await digest(proof);
    return (await this.registry.withCredential(proof,now,p=>{
      if(!this.#pending(proofHash,inviteId,now,1))return denied();
      const row=this.db.get("SELECT * FROM circle_pairs WHERE id=?",inviteId);
      if(!row||row.invitee!==p.deviceId||row.state!=="active"||
        ![row.inviter,row.invitee].every(id=>this.registry.isActiveDeviceInTransaction(id,now)))return denied();
      return {result:"connected",expiresAt:p.expiresAt};
    }))??denied();
  }
  async status({token,inviteId,now}) {
    if(!validId(inviteId))return denied();
    return this.#auth(token,now,actor=>{
      const row=this.db.get("SELECT * FROM circle_invites WHERE id=?",inviteId);
      if(!row||![row.creator,row.joining].includes(actor))return denied();
      if(row.state==="active"){
        const pair=this.db.get("SELECT state,revision FROM circle_pairs WHERE id=?",row.id);
        return pair?.state==="active"&&[row.creator,row.joining].every(id=>this.registry.isActiveDeviceInTransaction(id,now))?{result:"active",pairId:row.id,revision:pair.revision}:{result:"closed"};
      }
      if(row.state==="cancelled"||!this.#open(row,now))return {result:"closed"};
      return {result:row.state,inviteId:row.id,expiresAt:row.expires,
        ...(row.state==="joined"?{comparisonCode:row.code,confirmed:!!(actor===row.creator?row.creator_yes:row.joining_yes)}:{})};
    });
  }
  async confirm({token,inviteId,comparisonCode,now,consent}) {
    if(consent!==true||!validId(inviteId)||typeof comparisonCode!=="string"||!CODE.test(comparisonCode))return denied();
    return this.#auth(token,now,actor=>{
      const row=this.db.get("SELECT * FROM circle_invites WHERE id=?",inviteId);
      if(!this.#open(row,now)||row.state!=="joined"||row.code!==comparisonCode||
        ![row.creator,row.joining].includes(actor)||
        ![row.creator,row.joining].every(id=>this.registry.isActiveDeviceInTransaction(id,now)))return denied();
      const creatorConfirmed=row.creator_yes===1||actor===row.creator;
      const joiningConfirmed=row.joining_yes===1||actor===row.joining;
      if(!creatorConfirmed||!joiningConfirmed){
        this.db.run("UPDATE circle_invites SET creator_yes=?,joining_yes=? WHERE id=?",Number(creatorConfirmed),Number(joiningConfirmed),row.id);
        return {result:"waiting"};
      }
      const activated=this.ledger.activateConfirmedInTransaction({pairId:row.id,inviter:row.creator,invitee:row.joining,now});
      if(activated!=="active"){
        this.db.run("UPDATE circle_invites SET state='cancelled',code=NULL WHERE id=?",row.id);
        return {result:"unavailable"};
      }
      this.db.run("UPDATE circle_invites SET state='active',creator_yes=1,joining_yes=1,code=NULL WHERE id=?",row.id);
      return {result:"active",pairId:row.id,revision:2};
    });
  }
  async cancel({token,inviteId,now}) {
    if(!validId(inviteId))return denied();
    return this.#auth(token,now,actor=>{
      const row=this.db.get("SELECT * FROM circle_invites WHERE id=?",inviteId);
      if(!row||![row.creator,row.joining].includes(actor)||!["open","joined"].includes(row.state))return denied();
      this.db.run("UPDATE circle_invites SET state='cancelled',secret_hash=NULL,code=NULL WHERE id=?",row.id);
      this.db.run("DELETE FROM circle_friend_codes WHERE invite_id=?",row.id);
      return {result:"cancelled"};
    });
  }
}
