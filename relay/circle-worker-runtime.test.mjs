// Exercise the actual exported Worker and Durable Object entrypoint in Node with
// a narrowly scoped runtime adapter. This is not a deployed Cloudflare test.
import test from "node:test";
import assert from "node:assert/strict";
import {registerHooks} from "node:module";
import {DatabaseSync} from "node:sqlite";
import {buildWorkerReceipt,runtimeModules} from "./circle-worker-package.mjs";
const hook=registerHooks({resolve(specifier,context,next){
  if(specifier==="cloudflare:workers")return {url:"data:text/javascript,export class DurableObject {}",shortCircuit:true};
  return next(specifier,context);
}});
let worker,PrivateAnchorCircle;
try{({default:worker,PrivateAnchorCircle}=await import("./circle-worker.mjs"))}finally{hook.deregister()}
const origin="https://anchor.test",key="a".repeat(64),fingerprint=Array(32).fill("AB").join(":");
function fixture(t,webSwitch){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const storage={sql:{exec(statement,...args){const stmt=db.prepare(statement);return {toArray:()=>stmt.all(...args)}}},
    transactionSync(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
  const env={CIRCLE_ENABLED:"1",CIRCLE_ORIGIN:origin,CIRCLE_SIGNING_FINGERPRINT:fingerprint,CIRCLE_OPERATOR_KEY:key,
    ...(webSwitch===undefined?{}:{CIRCLE_WEB_ENABLED:webSwitch})};
  let instance=new PrivateAnchorCircle({storage},env),calls=0;
  env.ANCHOR_PRIVATE_CIRCLE={getByName(name){assert.equal(name,"private-family-circle-v1");calls++;return instance}};
  const request=(path,opts={},host=origin)=>worker.fetch(new Request(host+path,opts),env);
  const post=(path,body,headers={})=>request(path,{method:"POST",headers:{"content-type":"application/json",...headers},
    ...(body===null?{}:{body:JSON.stringify(body)})});
  const web=(route,body,cookie)=>post("/v1/web/"+route,body,{origin,"sec-fetch-site":"same-origin",...(cookie?{cookie}:{})});
  return {env,db,request,post,web,calls:()=>calls,reopen:()=>{instance=new PrivateAnchorCircle({storage},env)}};
}
test("runtime upload receipt includes exactly the complete static dependency closure",async()=>{
  const r=await buildWorkerReceipt();assert.equal(r.entry,"circle-worker.mjs");
  assert.deepEqual(r.modules.map(m=>m.name).sort(),[...runtimeModules].sort());
  assert.equal(r.modules.length,13);assert.match(r.packageSha256,/^[a-f0-9]{64}$/);
  assert.ok(r.modules.every(m=>m.bytes>0&&/^[a-f0-9]{64}$/.test(m.sha256)));
  assert.ok(!r.modules.some(m=>/test|smoke|build/.test(m.name)));
  assert.deepEqual(await buildWorkerReceipt(),r);
  await assert.rejects(buildWorkerReceipt(async name=>name==="circle-worker.mjs"?Buffer.from('import "./unexpected.mjs";'):Buffer.from("")),/Unexpected runtime module/);
});
test("actual Worker gates static and POST routes without forwarding disabled requests",async t=>{
  const f=fixture(t),on=fixture(t,"1"),wrong=fixture(t,"true");
  assert.equal((await f.request("/circle/web")).status,404);
  assert.match(await (await f.request("/circle/invite")).text(),/Open this link on your phone/);
  assert.equal((await f.web("prepare",{})).status,404);
  assert.equal(f.calls(),0);
  assert.equal((await wrong.request("/circle/web")).status,404);
  const association=await (await on.request("/.well-known/assetlinks.json")).json();
  assert.equal(association[0].target.sha256_cert_fingerprints[0],fingerprint);
  assert.equal((await on.request("/circle/web")).status,200);
  assert.match(await (await on.request("/circle/setup")).text(),/Open this link on your phone/);
  assert.equal((await on.request("/circle/web?x=1")).status,404);
  assert.equal((await on.request("/circle/web",{},"https://else.invalid")).status,404);
  assert.equal((await on.web("unknown",{})).status,404);
  assert.equal(on.calls(),0);
  assert.equal((await on.web("prepare",{})).status,400);
  assert.equal(on.calls(),1);
  delete on.env.ANCHOR_PRIVATE_CIRCLE;
  assert.equal((await on.web("status",{})).status,503);
  on.env.CIRCLE_ENABLED="0";
  assert.equal((await on.request("/circle/web")).status,404);
});
test("actual Worker and DO preserve cookie headers and one-use enrollment across recreation",async t=>{
  const f=fixture(t,"1");
  const approve=await f.post("/v1/operator/enrollment/approve",null,{authorization:"Bearer "+key});
  assert.equal(approve.status,201);const grant=await approve.json();
  const first=await f.post("/v1/circle/enrollment/redeem",{code:grant.code,consent:true});
  assert.equal(first.status,201);const inviter=await first.json();
  const linkResponse=await f.post("/v1/circle/invite/create-link",{consent:true},{authorization:"Bearer "+inviter.token});
  const link=await linkResponse.json();assert.equal(linkResponse.status,200);
  const body={inviteId:link.inviteId,secret:link.secret,consent:true};
  const prepare=await f.web("prepare",body);assert.equal(prepare.status,200);
  const pending=prepare.headers.get("set-cookie").split(";")[0];
  assert.match(prepare.headers.get("set-cookie"),/Secure; HttpOnly; SameSite=Strict/);
  assert.equal((await f.web("accept",body,pending)).status,201);
  f.reopen();
  const recovered=await f.web("recover",{},pending);assert.equal(recovered.status,200);
  const cookie=recovered.headers.get("set-cookie").split(";")[0];
  assert.equal((await f.web("status",{},cookie)).status,200);
  const sent=await f.web("send",{eventId:"9".repeat(64),kind:"love",createdAt:Date.now()},cookie);
  assert.equal(sent.status,202);
  const next=await f.post("/v1/circle/signals/next",{},{authorization:"Bearer "+inviter.token});
  assert.equal((await next.json()).signal.kind,"love");
  const gone=await f.web("disconnect",{},cookie);
  assert.equal(gone.status,200);assert.equal(gone.headers.getSetCookie().length,2);
  assert.equal((await f.web("recover",{},pending)).status,409);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,2);
});
