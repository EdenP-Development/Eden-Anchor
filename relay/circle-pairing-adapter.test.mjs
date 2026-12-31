import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {CircleDeviceRegistry} from "./circle-device-registry.mjs";
import {CircleLedger} from "./circle-ledger.mjs";
import {CirclePairing} from "./circle-pairing.mjs";
import {makeCirclePairingHandler} from "./circle-pairing-adapter.mjs";
const now=1800000000000,base="https://example.invalid/v1/circle/",id=n=>n.toString(16).padStart(64,"0");
async function fixture(t){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
  const registry=new CircleDeviceRegistry(adapter),ledger=new CircleLedger(adapter),pairing=new CirclePairing(registry,ledger);
  let clock=now;const args={registry,ledger,pairing,clock:()=>clock};
  const handler=makeCirclePairingHandler({...args,allowRedemption:()=>true});
  const req=(path,token,body,opts={})=>new Request(base+path,{method:"POST",headers:{"content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},body:JSON.stringify(body),...opts});
  const call=async(path,token,body,h=handler)=>{const r=await h(req(path,token,body));assert.equal(r.headers.get("cache-control"),"no-store");return [r.status,await r.json()]};
  const [a,b,c]=await Promise.all([registry.issue(now),registry.issue(now),registry.issue(now)]);
  async function invite(){
    const [status,i]=await call("invite/create",a.token,{consent:true});assert.equal(status,200);
    const [s,j]=await call("invite/join",b.token,{secret:i.secret,consent:true});assert.equal(s,200);
    return {i,j,confirm:{inviteId:i.inviteId,comparisonCode:j.comparisonCode,consent:true}};
  }
  async function connect(){
    const v=await invite();assert.deepEqual(await call("invite/confirm",a.token,v.confirm),[200,{result:"waiting"}]);
    assert.deepEqual(await call("invite/confirm",b.token,v.confirm),[200,{result:"active",pairId:v.i.inviteId,revision:2}]);return v.i.inviteId;
  }
  return {db,registry,ledger,pairing,args,handler,req,call,a,b,c,invite,connect,setTime:n=>clock=n};
}
test("enrollment admission fails closed and returns credential only for one approved consented redemption",async t=>{
  const f=await fixture(t),g=await f.registry.approveEnrollment(now),body={code:g.code,consent:true};
  assert.equal((await f.call("enrollment/redeem",null,body,makeCirclePairingHandler(f.args)))[0],429);
  assert.equal((await f.call("enrollment/redeem",null,body,makeCirclePairingHandler({...f.args,allowRedemption:()=>false})))[0],429);
  assert.equal((await f.call("enrollment/redeem",f.a.token,body))[0],403);
  assert.equal((await f.call("enrollment/redeem",null,{...body,consent:false}))[0],403);
  const [s,r]=await f.call("enrollment/redeem",null,body);assert.equal(s,201);
  assert.deepEqual(Object.keys(r).sort(),["expiresAt","generation","result","token"]);
  assert.equal(await f.registry.withCredential(r.token,now,()=>true),true);
  assert.equal((await f.call("enrollment/redeem",null,body))[0],403);
});
test("both authenticated adults compare and confirm; secret is returned only at create",async t=>{
  const f=await fixture(t),{i,j,confirm}=await f.invite();
  const [,st]=await f.call("invite/status",f.a.token,{inviteId:i.inviteId});
  assert.equal(st.comparisonCode,j.comparisonCode);assert.equal(Object.hasOwn(st,"secret"),false);
  assert.equal((await f.call("invite/status",f.c.token,{inviteId:i.inviteId}))[0],403);
  assert.equal((await f.call("invite/confirm",f.a.token,{...confirm,comparisonCode:"ffffffff"===j.comparisonCode?"00000000":"ffffffff"}))[0],403);
  assert.deepEqual(await f.call("invite/confirm",f.a.token,confirm),[200,{result:"waiting"}]);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,0);
  assert.deepEqual(await f.call("invite/confirm",f.b.token,confirm),[200,{result:"active",pairId:i.inviteId,revision:2}]);
});
test("durable pair state after invitation cleanup exposes only own pause and current revision",async t=>{
  const f=await fixture(t),pairId=await f.connect();
  f.db.exec("DELETE FROM circle_invites");f.setTime(now+3*86400000);
  assert.deepEqual(await f.call("pair/status",f.a.token,{pairId}),[200,{result:"active",pairId,revision:2,incomingPaused:false}]);
  assert.deepEqual(await f.call("pair/pause",f.b.token,{pairId,paused:true}),[200,{result:"paused"}]);
  assert.deepEqual(await f.call("pair/status",f.a.token,{pairId}),[200,{result:"active",pairId,revision:3,incomingPaused:false}]);
  assert.deepEqual(await f.call("pair/status",f.b.token,{pairId}),[200,{result:"active",pairId,revision:3,incomingPaused:true}]);
  assert.deepEqual(await f.call("pair/pause",f.b.token,{pairId,paused:false}),[200,{result:"resumed"}]);
  assert.equal((await f.call("pair/status",f.a.token,{pairId}))[1].revision,4);
});
test("outsiders cannot inspect, pause or disconnect; either member can disconnect",async t=>{
  const f=await fixture(t),pairId=await f.connect();
  for(const [route,body] of [["pair/status",{pairId}],["pair/pause",{pairId,paused:true}],["pair/disconnect",{pairId}]]){
    assert.equal((await f.call(route,f.c.token,body))[0],403);
  }
  assert.deepEqual(await f.call("pair/disconnect",f.b.token,{pairId}),[200,{result:"revoked"}]);
  assert.deepEqual(await f.call("pair/status",f.a.token,{pairId}),[200,{result:"closed"}]);
});
test("cancel invitation and reject expired, revoked or malformed requests",async t=>{
  const f=await fixture(t),{i,confirm}=await f.invite();
  assert.deepEqual(await f.call("invite/cancel",f.b.token,{inviteId:i.inviteId}),[200,{result:"cancelled"}]);
  assert.equal((await f.call("invite/confirm",f.a.token,confirm))[0],403);
  const pairId=await f.connect();await f.registry.revoke(f.b.token,now);
  assert.deepEqual(await f.call("pair/status",f.a.token,{pairId}),[200,{result:"closed"}]);
  assert.equal((await f.call("pair/status",f.b.token,{pairId}))[0],403);
});
test("unknown, admin, spoofed identity, clock and private payload routes fail without side effects",async t=>{
  const f=await fixture(t);
  for(const path of ["enrollment/approve","enrollment/cancel","invite/create?secret=x","invite/create/"])assert.equal((await f.call(path,f.a.token,{}))[0],404);
  assert.equal((await f.handler(new Request(base+"invite/create"))).status,405);
  assert.equal((await f.call("invite/create",null,{consent:true}))[0],401);
  for(const body of [{consent:true,actor:id(1)},{consent:true,now},{consent:true,note:"private"},{consent:true,recipient:id(2)}])
    assert.equal((await f.call("invite/create",f.a.token,body))[0],400);
  assert.equal((await f.call("invite/create",f.a.token,{consent:true,note:"x".repeat(1100)}))[0],413);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_invites").get().n,0);
});

test("share link is a single acceptance, not legacy comparison, with no unsolicited activation",async t=>{
  const f=await fixture(t),[s,i]=await f.call("invite/create-link",f.a.token,{consent:true});
  assert.equal(s,200);assert.equal(i.result,"open");
  const body={inviteId:i.inviteId,secret:i.secret,consent:true};
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,0);
  assert.equal((await f.call("invite/join",f.b.token,{secret:i.secret,consent:true}))[0],403);
  assert.equal((await f.call("invite/accept-link",f.a.token,body))[0],403);
  assert.equal((await f.call("invite/accept-link",f.b.token,{...body,consent:false}))[0],403);
  assert.deepEqual(await f.call("invite/accept-link",f.b.token,body),[200,{result:"active",pairId:i.inviteId,revision:2}]);
  assert.equal((await f.call("invite/accept-link",f.c.token,body))[0],403);
  assert.deepEqual(await f.call("invite/status",f.a.token,{inviteId:i.inviteId}),[200,{result:"active",pairId:i.inviteId,revision:2}]);
  assert.equal(f.db.prepare("SELECT secret_hash FROM circle_invites WHERE id=?").get(i.inviteId).secret_hash,null);
});
test("new recipient can accept the link without a separate enrollment code, atomically",async t=>{
  const f=await fixture(t),[,i]=await f.call("invite/create-link",f.a.token,{consent:true});
  const body={inviteId:i.inviteId,secret:i.secret,consent:true};
  const count=()=>f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n;
  const before=count();
  assert.equal((await f.call("invite/accept-link-new",null,body,makeCirclePairingHandler(f.args)))[0],429);
  assert.equal((await f.call("invite/accept-link-new",f.b.token,body))[0],403);
  assert.equal((await f.call("invite/accept-link-new",null,{...body,secret:id(9)}))[0],403);
  assert.equal(count(),before);
  const results=await Promise.all([f.call("invite/accept-link-new",null,body),f.call("invite/accept-link-new",null,body)]);
  assert.deepEqual(results.map(x=>x[0]).sort(),[201,403]);
  const linked=results.find(x=>x[0]===201)[1];
  assert.deepEqual(Object.keys(linked).sort(),["expiresAt","generation","pairId","result","revision","token"]);
  assert.equal(linked.result,"linked");assert.equal(count(),before+1);
  assert.deepEqual(await f.call("pair/status",linked.token,{pairId:i.inviteId}),[200,{result:"active",pairId:i.inviteId,revision:2,incomingPaused:false}]);
});
test("expired, cancelled, revoked inviter and legacy links cannot activate a pair or enroll",async t=>{
  const f=await fixture(t);
  const [,legacy]=await f.call("invite/create",f.a.token,{consent:true});
  assert.equal((await f.call("invite/accept-link-new",null,{inviteId:legacy.inviteId,secret:legacy.secret,consent:true}))[0],403);
  const [,cancelled]=await f.call("invite/create-link",f.a.token,{consent:true});
  await f.call("invite/cancel",f.a.token,{inviteId:cancelled.inviteId});
  assert.equal((await f.call("invite/accept-link-new",null,{inviteId:cancelled.inviteId,secret:cancelled.secret,consent:true}))[0],403);
  const [,expired]=await f.call("invite/create-link",f.a.token,{consent:true});
  f.setTime(expired.expiresAt);
  assert.equal((await f.call("invite/accept-link-new",null,{inviteId:expired.inviteId,secret:expired.secret,consent:true}))[0],403);
  const [,revoked]=await f.call("invite/create-link",f.a.token,{consent:true});
  await f.registry.revoke(f.a.token,expired.expiresAt);
  assert.equal((await f.call("invite/accept-link-new",null,{inviteId:revoked.inviteId,secret:revoked.secret,consent:true}))[0],403);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,0);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,3);
});
