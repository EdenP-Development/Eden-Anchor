import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {makePrivateCircleService,publicCirclePage} from "./circle-service.mjs";
const origin="https://example.invalid",now=1800000000000,key="a".repeat(64);
const id=n=>n.toString(16).padStart(64,"0");
function fixture(t,enabled=true){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
  const handle=makePrivateCircleService({db:adapter,origin,enabled,operatorKey:key,clock:()=>now});
  const call=async(path,token,body=null,method="POST",host=origin)=>{
    const r=await handle(new Request(host+path,{method,headers:{"content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},
      ...(body===null?{}:{body:JSON.stringify(body)})}));
    assert.equal(r.headers.get("cache-control"),"no-store");return [r.status,await r.json()];
  };
  return {db,call};
}
test("private service connects two installations via one invite and relays a fixed personal signal",async t=>{
  const f=fixture(t);
  const [s,grant]=await f.call("/v1/operator/enrollment/approve",key);
  assert.equal(s,201);assert.equal(grant.result,"approved");
  const [e,first]=await f.call("/v1/circle/enrollment/redeem",null,{code:grant.code,consent:true});
  assert.equal(e,201);
  const [i,invite]=await f.call("/v1/circle/invite/create-link",first.token,{consent:true});
  assert.equal(i,200);
  const [a,second]=await f.call("/v1/circle/invite/accept-link-new",null,{inviteId:invite.inviteId,secret:invite.secret,consent:true});
  assert.equal(a,201);assert.equal(second.pairId,invite.inviteId);
  assert.equal((await f.call("/v1/circle/invite/accept-link-new",null,{inviteId:invite.inviteId,secret:invite.secret,consent:true}))[0],403);
  const [,status]=await f.call("/v1/circle/invite/status",first.token,{inviteId:invite.inviteId});
  assert.equal(status.result,"active");
  const event={pairId:status.pairId,eventId:id(7),kind:"love",revision:status.revision,createdAt:now};
  assert.equal((await f.call("/v1/circle/signals/send",first.token,event))[0],202);
  const [,next]=await f.call("/v1/circle/signals/next",second.token,{});
  assert.equal(next.result,"available");assert.equal(next.signal.kind,"love");
  assert.deepEqual(await f.call("/v1/circle/signals/ack",second.token,{pairId:event.pairId,eventId:event.eventId,revision:event.revision}),[200,{result:"removed"}]);
  assert.deepEqual(await f.call("/v1/circle/signals/next",second.token,{}),[200,{result:"empty"}]);
});
test("private service fails closed with disabled, wrong-origin, missing-key and unknown routes",async t=>{
  const disabled=fixture(t,false),f=fixture(t);
  assert.equal((await disabled.call("/v1/operator/enrollment/approve",key))[0],404);
  assert.equal((await f.call("/v1/operator/enrollment/approve",null))[0],403);
  assert.equal((await f.call("/v1/operator/enrollment/approve",id(9)))[0],403);
  assert.equal((await f.call("/v1/operator/enrollment/approve",key,{}))[0],400);
  assert.equal((await f.call("/v1/operator/enrollment/approve?code=x",key))[0],404);
  assert.equal((await f.call("/v1/operator/enrollment/approve",key,null,"POST","https://other.invalid"))[0],404);
  assert.equal((await f.call("/v1/circle/invite/create",key,{consent:true}))[0],404);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,0);
});
test("unauthenticated admission requests are bounded before application body parsing",async t=>{
  const f=fixture(t);
  for(let n=0;n<24;n++)assert.equal((await f.call("/v1/circle/invite/accept-link-new",null,{}))[0],400);
  assert.equal((await f.call("/v1/circle/invite/accept-link-new",null,{}))[0],429);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,0);
});
test("public association is restricted to the configured signing identity and landing is inert",async()=>{
  const fingerprint=Array(32).fill("AB").join(":");
  const config={origin,enabled:true,fingerprint};
  const r=publicCirclePage(new Request(origin+"/.well-known/assetlinks.json"),config);
  assert.equal(r.status,200);
  assert.deepEqual(await r.json(),[{relation:["delegate_permission/common.handle_all_urls"],target:{namespace:"android_app",package_name:"com.edenpractical.anchor",sha256_cert_fingerprints:[fingerprint]}}]);
  assert.equal(publicCirclePage(new Request(origin+"/.well-known/assetlinks.json"),{...config,fingerprint:"bad"}).status,503);
  const landing=publicCirclePage(new Request(origin+"/circle/invite"),config);
  assert.equal(landing.headers.get("referrer-policy"),"no-referrer");
  assert.equal((await landing.text()).includes("<script"),false);
  assert.equal(publicCirclePage(new Request(origin+"/circle/invite?secret=not-allowed"),config).status,404);
});
