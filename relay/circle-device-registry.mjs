// EA-CIRCLE-01A.3. Synthetic install identity, not human identity verification.
// No routes, network calls, or automatic enrollment. Only explicitly approved
// internal enrollment may call issue(); never expose this as an unrestricted API.
const HEX=/^[0-9a-f]{64}$/;
const TTL=90*86400000, DAY=86400000;
export const enrollmentLimits=Object.freeze({ttl:15*60000,open:4,daily:16,activeDevices:16});
const time=x=>Number.isSafeInteger(x)&&x>=0&&x<=Number.MAX_SAFE_INTEGER-TTL;
const isCredential=x=>typeof x==="string"&&HEX.test(x);
export const isSetupCode=x=>typeof x==="string"&&/^START-[0-9A-HJKMNP-TV-Z]{10}$/.test(x);
function hex(bytes){return Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");}
function randomHex(){
  const bytes=crypto.getRandomValues(new Uint8Array(32));
  try{return hex(bytes);}finally{bytes.fill(0);}
}
async function digest(token){
  const bytes=new TextEncoder().encode(token);
  try{return hex(new Uint8Array(await crypto.subtle.digest("SHA-256",bytes)));}
  finally{bytes.fill(0);}
}
export const credentialLifetimeMs=TTL;

// Server-approved digest only; fixed lifetime, never plaintext setup code.
function parseBootstrap(value){
  if(typeof value!=="string"||value.length>256)return null;
  try{
    const g=JSON.parse(value);
    if(!g||Object.keys(g).sort().join(",")!=="codeHash,createdAt,expiresAt"||
      !isCredential(g.codeHash)||!time(g.createdAt)||g.expiresAt!==g.createdAt+enrollmentLimits.ttl)return null;
    return Object.freeze(g);
  }catch{return null;}
}
export class CircleDeviceRegistry {
  constructor(db,bootstrapGrant){
    this.db=db;
    this.bootstrap=parseBootstrap(bootstrapGrant);
    db.transaction(()=>{db.run(`CREATE TABLE IF NOT EXISTS circle_devices (
      id TEXT PRIMARY KEY, token_hash TEXT NOT NULL UNIQUE,
      issued_at INTEGER NOT NULL, expires_at INTEGER NOT NULL,
      generation INTEGER NOT NULL, revoked INTEGER NOT NULL DEFAULT 0,
      CHECK(generation>=1), CHECK(revoked IN (0,1)))`);
      db.run(`CREATE TABLE IF NOT EXISTS circle_self_start (device_id TEXT PRIMARY KEY, created_at INTEGER NOT NULL)`);
      db.run(`CREATE TABLE IF NOT EXISTS circle_enrollment (id TEXT PRIMARY KEY, code_hash TEXT UNIQUE, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, state TEXT NOT NULL CHECK(state IN ('open','used','cancelled')))`);
    });
  }
  // Internal synthetic bootstrap only. Never expose as a request route.
  async issue(now){
    if(!time(now))throw new TypeError("Invalid server time");
    const prepared=await this.#prepareInstall();
    return this.db.transaction(()=>this.#insertInstall(prepared,now));
  }
  async #prepareInstall(token=randomHex()){
    const deviceId=randomHex(),hash=await digest(token);
    return {deviceId,token,hash};
  }
  #insertInstall({deviceId,token,hash},now){
    this.db.run("INSERT INTO circle_devices(id,token_hash,issued_at,expires_at,generation) VALUES (?,?,?,?,1)",
      deviceId,hash,now,now+TTL);
    return {deviceId,token,generation:1,expiresAt:now+TTL};
  }
  // Internal only: pairing validates and consumes a creator-approved link in this transaction.
  async issueFromApprovedInvite(now,activate,preparedToken){
    // An optional pre-issued server token is INTERNAL ONLY. The activation callback
    // must atomically verify its pending invite binding; never source it from native JSON.
    if(!time(now)||typeof activate!=="function"||(preparedToken!==undefined&&!isCredential(preparedToken)))return {result:"denied"};
    const prepared=await this.#prepareInstall(preparedToken);
    return this.db.transaction(()=>{
      const active=Number(this.db.get("SELECT COUNT(*) n FROM circle_devices WHERE revoked=0 AND expires_at>?",now).n);
      if(active>=enrollmentLimits.activeDevices)return {result:"unavailable"};
      if(this.db.get("SELECT id FROM circle_devices WHERE token_hash=?",prepared.hash))return {result:"denied"};
      const result=activate(prepared.deviceId);
      if(result?.result!=="active")return result??{result:"denied"};
      const install=this.#insertInstall(prepared,now);
      return {result:"linked",pairId:result.pairId,revision:result.revision,token:install.token,
        generation:install.generation,expiresAt:install.expiresAt};
    });
  }
  // Explicit self-service pilot only. The public adapter must gate this method.
  // Bound daily allocations and reserve at least half of the existing capacity
  // for invite recipients. A new install is not connected to anyone.
  async startSelfService({consent,now}){
    if(consent!==true||!time(now))return {result:"denied"};
    const prepared=await this.#prepareInstall();
    return this.db.transaction(()=>{
      this.db.run("DELETE FROM circle_self_start WHERE created_at<=?",now-DAY);
      const allocations=Number(this.db.get("SELECT COUNT(*) n FROM circle_self_start").n);
      const active=Number(this.db.get("SELECT COUNT(*) n FROM circle_devices WHERE revoked=0 AND expires_at>?",now).n);
      if(allocations>=4||active>=8)return {result:"limited"};
      const install=this.#insertInstall(prepared,now);
      this.db.run("INSERT INTO circle_self_start(device_id,created_at) VALUES (?,?)",install.deviceId,now);
      return {result:"enrolled",...install};
    });
  }
  // Trusted operator only; no endpoint or automatic grant mint.
  // Deliver one-use code via an independently verified private channel.
  async approveEnrollment(now){
    if(!time(now))throw new TypeError("Invalid server time");
    const grantId=randomHex(),code=randomHex(),hash=await digest(code);
    return this.db.transaction(()=>{
      this.db.run("DELETE FROM circle_enrollment WHERE created_at<?",now-2*DAY);
      const open=Number(this.db.get("SELECT COUNT(*) n FROM circle_enrollment WHERE state='open' AND expires_at>?",now).n);
      const daily=Number(this.db.get("SELECT COUNT(*) n FROM circle_enrollment WHERE created_at>?",now-DAY).n);
      if(open>=enrollmentLimits.open||daily>=enrollmentLimits.daily)return {result:"limited"};
      this.db.run("INSERT INTO circle_enrollment(id,code_hash,created_at,expires_at,state) VALUES (?,?,?,?,'open')",
        grantId,hash,now,now+enrollmentLimits.ttl);
      return {result:"approved",grantId,code,expiresAt:now+enrollmentLimits.ttl};
    });
  }
  // Trusted operator cancellation; cannot revoke a redeemed install by grant ID.
  cancelEnrollment(grantId,now){
    if(!isCredential(grantId)||!time(now))return {result:"denied"};
    return this.db.transaction(()=>{
      const row=this.db.get("SELECT state,created_at,expires_at FROM circle_enrollment WHERE id=?",grantId);
      if(!row||row.state!=="open"||now<row.created_at||now>=row.expires_at)return {result:"denied"};
      this.db.run("UPDATE circle_enrollment SET state='cancelled',code_hash=NULL WHERE id=?",grantId);
      return {result:"cancelled"};
    });
  }
  // Approval and one-use code must be presented. Consume in the SAME
  // transaction as install creation. Rate limit attempts at future service boundary.
  async redeemEnrollment({code,consent,now}){
    if(consent!==true||!(isCredential(code)||isSetupCode(code))||!time(now))return {result:"denied"};
    const hash=await digest(code),prepared=await this.#prepareInstall();
    return this.db.transaction(()=>{
      const row=this.db.get("SELECT id,state,created_at,expires_at FROM circle_enrollment WHERE code_hash=?",hash);
      if(!row){
        // First installation only, approved through secret storage. Atomic consume and issue.
        const g=this.bootstrap;
        if(!g||g.codeHash!==hash||now<g.createdAt||now>=g.expiresAt||
          this.db.get("SELECT id FROM circle_enrollment WHERE id=?",hash)||
          Number(this.db.get("SELECT COUNT(*) n FROM circle_devices").n)!==0)return {result:"denied"};
        this.db.run("INSERT INTO circle_enrollment(id,code_hash,created_at,expires_at,state) VALUES (?,NULL,?,?,'used')",
          hash,g.createdAt,g.expiresAt);
        return {result:"enrolled",...this.#insertInstall(prepared,now)};
      }
      if(!isCredential(code)||row.state!=="open"||now<row.created_at||now>=row.expires_at)return {result:"denied"};
      const active=Number(this.db.get("SELECT COUNT(*) n FROM circle_devices WHERE revoked=0 AND expires_at>?",now).n);
      if(active>=enrollmentLimits.activeDevices)return {result:"unavailable"};
      const install=this.#insertInstall(prepared,now);
      this.db.run("UPDATE circle_enrollment SET state='used',code_hash=NULL WHERE id=?",row.id);
      return {result:"enrolled",...install};
    });
  }
  #verified(hash,now){
    const row=this.db.get("SELECT id,issued_at,expires_at,generation,revoked FROM circle_devices WHERE token_hash=?",hash);
    if(!row||row.revoked!==0||now<row.issued_at||now>=row.expires_at)return null;
    return Object.freeze({deviceId:row.id,generation:row.generation,expiresAt:row.expires_at});
  }
  // Internal only; called inside the same transaction as credential verification.
  isActiveDeviceInTransaction(deviceId,now){
    if(!isCredential(deviceId)||!time(now))return false;
    const row=this.db.get("SELECT issued_at,expires_at,revoked FROM circle_devices WHERE id=?",deviceId);
    return !!row&&row.revoked===0&&now>=row.issued_at&&now<row.expires_at;
  }
  // For eventual integration: caller runs a synchronous server-owned action in
  // the same transaction, with a fresh verified install principal. No caller-supplied IDs.
  // A principal returned earlier is never an authorization proof for a later action.
  async withCredential(token,now,action){
    if(!isCredential(token)||!time(now)||typeof action!=="function")return null;
    const hash=await digest(token);
    return this.db.transaction(()=>{
      const principal=this.#verified(hash,now);
      if(!principal)return null;
      const result=action(principal);
      if(result&&typeof result.then==="function")throw new TypeError("Action must be synchronous");
      return result;
    });
  }
  async rotate(token,now){
    if(!isCredential(token)||!time(now))return null;
    const previous=await digest(token);
    const next=randomHex(),hash=await digest(next);
    return this.db.transaction(()=>{
      const p=this.#verified(previous,now);
      if(!p||!Number.isSafeInteger(p.generation+1))return null;
      const generation=p.generation+1;
      this.db.run("UPDATE circle_devices SET token_hash=?,issued_at=?,expires_at=?,generation=? WHERE id=?",
        hash,now,now+TTL,generation,p.deviceId);
      return {deviceId:p.deviceId,token:next,generation,expiresAt:now+TTL};
    });
  }
  async revoke(token,now){
    if(!isCredential(token)||!time(now))return false;
    const hash=await digest(token);
    return this.db.transaction(()=>{
      const p=this.#verified(hash,now);
      if(!p)return false;
      this.db.run("UPDATE circle_devices SET revoked=1 WHERE id=?",p.deviceId);
      return true;
    });
  }
}

