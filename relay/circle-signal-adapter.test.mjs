import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {CircleLedger} from "./circle-ledger.mjs";
import {CircleDeviceRegistry} from "./circle-device-registry.mjs";
import {CirclePairing} from "./circle-pairing.mjs";
import {makeCircleSignalHandler} from "./circle-signal-adapter.mjs";
const now=1800000000000,id=n=>n.toString(16).padStart(64,"0"),base="https://example.invalid/v1/circle/signals/";
async function fixture(t){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
  const registry=new CircleDeviceRegistry(adapter),ledger=new CircleLedger(adapter),pairing=new CirclePairing(registry,ledger);
  const [a,b,c]=await Promise.all([registry.issue(now),registry.issue(now),registry.issue(now)]);
  const invite=await pairing.create({token:a.token,now,consent:true});
  const joined=await pairing.join({token:b.token,secret:invite.secret,now,consent:true});
  const confirmation={inviteId:invite.inviteId,comparisonCode:joined.comparisonCode,now,consent:true};
  await pairing.confirm({...confirmation,token:a.token});
  assert.equal((await pairing.confirm({...confirmation,token:b.token})).result,"active");
  let current=now;
  const handler=makeCircleSignalHandler({registry,ledger,clock:()=>current});
  const event=(n,kind="love")=>({pairId:invite.inviteId,eventId:id(n),revision:2,createdAt:now,kind});
  const req=(path,token,body,opts={})=>new Request(base+path,{method:"POST",headers:{"content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},body:JSON.stringify(body),...opts});
  const call=async(path,token,body,opts)=>{const r=await handler(req(path,token,body,opts));assert.equal(r.headers.get("cache-control"),"no-store");return [r.status,await r.json()]};
  return {db,registry,ledger,a,b,c,handler,call,req,event,setTime:n=>current=n};
}
test("HTTP fixed signal is queued, fetched and acknowledged by recipient only",async t=>{
  const f=await fixture(t),e=f.event(1),{pairId,eventId,revision}=e,ack={pairId,eventId,revision};
  assert.deepEqual(await f.call("send",f.a.token,e),[202,{result:"queued",expiresAt:now+86400000}]);
  assert.deepEqual(await f.call("next",f.a.token,{}),[200,{result:"empty"}]);
  assert.deepEqual(await f.call("next",f.c.token,{}),[200,{result:"empty"}]);
  assert.deepEqual(await f.call("next",f.b.token,{}),[200,{result:"available",signal:{...e,expiresAt:now+86400000}}]);
  assert.deepEqual(await f.call("ack",f.a.token,ack),[404,{result:"unavailable"}]);
  assert.deepEqual(await f.call("ack",f.b.token,ack),[200,{result:"removed"}]);
  assert.deepEqual(await f.call("next",f.b.token,{}),[200,{result:"empty"}]);
  assert.deepEqual(await f.call("send",f.a.token,e),[409,{result:"duplicate"}]);
});
test("strict routes, methods, credentials and no enrollment endpoint",async t=>{
  const f=await fixture(t);
  for(const path of ["issue","next?token=x","next/"])assert.equal((await f.call(path,f.a.token,{}))[0],404);
  assert.equal((await f.handler(new Request(base+"next"))).status,405);
  assert.equal((await f.call("next",null,{}))[0],401);
  assert.equal((await f.call("next",id(99),{}))[0],403);
  assert.equal((await f.call("send",f.c.token,f.event(1)))[0],403);
});
test("reject private fields, actor override, caller clock and non-fixed kind",async t=>{
  const f=await fixture(t),e=f.event(1);
  for(const body of [{...e,note:"private"},{...e,actor:f.a.deviceId},{...e,now},{...e,recipient:f.c.deviceId},f.event(2,"medication")])
    assert.equal((await f.call("send",f.a.token,body))[0],400);
  for(const body of [null,[],{"":1},{cursor:2}])assert.equal((await f.call("next",f.a.token,body))[0],400);
  assert.equal((await f.call("ack",f.a.token,{pairId:e.pairId,eventId:e.eventId,revision:0}))[0],400);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_signals").get().n,0);
});
test("content type, invalid JSON and byte-bounded body",async t=>{
  const f=await fixture(t),headers={authorization:"Bearer "+f.a.token,"content-type":"application/json"};
  for(const body of ["{","\"unterminated",new Uint8Array([255])])
    assert.equal((await f.handler(new Request(base+"next",{method:"POST",headers,body}))).status,400);
  assert.equal((await f.call("next",f.a.token,{}, {headers:{...headers,"content-type":"text/plain"}}))[0],400);
  assert.equal((await f.call("next",f.a.token,{x:"é".repeat(600)}))[0],413);
  assert.equal((await f.call("next",f.a.token,{}, {headers:{...headers,"content-length":"2048"}}))[0],413);
});
test("pause is generic denial, revocation and expiry rechecked at retrieval",async t=>{
  const f=await fixture(t),e=f.event(1);
  assert.equal((await f.call("send",f.a.token,e))[0],202);
  await f.ledger.pauseWithCredential({registry:f.registry,token:f.b.token,pairId:e.pairId,paused:true,now});
  assert.deepEqual(await f.call("next",f.b.token,{}),[200,{result:"empty"}]);
  assert.deepEqual(await f.call("send",f.a.token,{...f.event(2),revision:3}),[403,{result:"denied"}]);
  await f.ledger.pauseWithCredential({registry:f.registry,token:f.b.token,pairId:e.pairId,paused:false,now});
  assert.equal((await f.call("send",f.a.token,{...f.event(3),revision:4}))[0],202);
  f.setTime(now+86400000);
  assert.deepEqual(await f.call("next",f.b.token,{}),[200,{result:"empty"}]);
  await f.registry.revoke(f.b.token,now+86400000);
  assert.deepEqual(await f.call("next",f.b.token,{}),[403,{result:"denied"}]);
});
test("transaction errors are generic and retry stays possible",async t=>{
  const f=await fixture(t),e=f.event(1);
  f.db.exec("CREATE TRIGGER fail_signal BEFORE INSERT ON circle_signals BEGIN SELECT RAISE(ABORT,'private failure'); END");
  assert.deepEqual(await f.call("send",f.a.token,e),[503,{result:"unavailable"}]);
  f.db.exec("DROP TRIGGER fail_signal");
  assert.equal((await f.call("send",f.a.token,e))[0],202);
});
