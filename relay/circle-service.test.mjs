import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {makePrivateCircleService,publicCirclePage} from "./circle-service.mjs";
import {makeWebCircleClient,parseWebInvite} from "./circle-web-client.mjs";
import {makeCircleWebSession} from "./circle-web-session.mjs";
const origin="https://example.invalid",now=1800000000000,key="a".repeat(64);
const id=n=>n.toString(16).padStart(64,"0");
function fixture(t,enabled=true,bootstrapGrant,operatorKey=key){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
  let time=now;
  let handle=makePrivateCircleService({db:adapter,origin,enabled,operatorKey,bootstrapGrant,clock:()=>time});
  const call=async(path,token,body=null,method="POST",host=origin)=>{
    const r=await handle(new Request(host+path,{method,headers:{"content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},
      ...(body===null?{}:{body:JSON.stringify(body)})}));
    assert.equal(r.headers.get("cache-control"),"no-store");return [r.status,await r.json()];
  };
  return {db,call,setTime:n=>time=n,reopen:()=>{handle=makePrivateCircleService({db:adapter,origin,enabled,operatorKey,bootstrapGrant,clock:()=>time})}};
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

const startupCode="b".repeat(64);
const codeHash=async code=>Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(code))),b=>b.toString(16).padStart(2,"0")).join("");
const startupGrant=async(createdAt=now)=>JSON.stringify({codeHash:await codeHash(startupCode),createdAt,expiresAt:createdAt+15*60000});
test("control-plane preapproved first setup link enrolls only once without operator key",async t=>{
  const f=fixture(t,true,await startupGrant(),null);
  const redeem="/v1/circle/enrollment/redeem";
  assert.equal((await f.call("/v1/operator/enrollment/approve",key))[0],403);
  assert.equal((await f.call(redeem,null,{code:startupCode,consent:false}))[0],403);
  assert.equal((await f.call(redeem,null,{code:id(9),consent:true}))[0],403);
  const results=await Promise.all([f.call(redeem,null,{code:startupCode,consent:true}),f.call(redeem,null,{code:startupCode,consent:true})]);
  assert.deepEqual(results.map(x=>x[0]).sort(),[201,403]);
  const first=results.find(x=>x[0]===201)[1];
  f.reopen();
  assert.equal((await f.call(redeem,null,{code:startupCode,consent:true}))[0],403);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,1);
  assert.equal(f.db.prepare("SELECT state FROM circle_enrollment").get().state,"used");
  const [,invite]=await f.call("/v1/circle/invite/create-link",first.token,{consent:true});
  const [status,second]=await f.call("/v1/circle/invite/accept-link-new",null,{inviteId:invite.inviteId,secret:invite.secret,consent:true});
  assert.equal(status,201);
  const [,pair]=await f.call("/v1/circle/invite/status",first.token,{inviteId:invite.inviteId});
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:pair.pairId,eventId:id(48),kind:"heart",revision:pair.revision,createdAt:now}))[0],202);
  const [,next]=await f.call("/v1/circle/signals/next",second.token,{});
  assert.equal(next.signal.kind,"heart");
});
test("bootstrap fails closed if absent, invalid, disabled, future or expired or a device already exists",async t=>{
  const redeem="/v1/circle/enrollment/redeem",body={code:startupCode,consent:true};
  for(const [enabled,grant,status] of [[true,undefined,403],[true,"{}",403],[false,await startupGrant(),404],[true,await startupGrant(now+1),403],[true,await startupGrant(now-15*60000),403]]){
    const f=fixture(t,enabled,grant,null);
    assert.equal((await f.call(redeem,null,body))[0],status);
    assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,0);
  }
  const f=fixture(t,true,await startupGrant());
  const [,grant]=await f.call("/v1/operator/enrollment/approve",key);
  assert.equal((await f.call(redeem,null,{code:grant.code,consent:true}))[0],201);
  assert.equal((await f.call(redeem,null,body))[0],403);
});

test("browser companion uses existing Android link and fixed-note wire protocol",async t=>{
  const f=fixture(t);
  const [,grant]=await f.call("/v1/operator/enrollment/approve",key);
  const [,first]=await f.call("/v1/circle/enrollment/redeem",null,{code:grant.code,consent:true});
  const [,invite]=await f.call("/v1/circle/invite/create-link",first.token,{consent:true});
  const link=origin+"/circle/invite#"+invite.inviteId+"."+invite.secret;
  let browserCalls=0;
  const browser=makeWebCircleClient({origin,clock:()=>now,random:()=>new Uint8Array(32).fill(9),
    fetcher:async(url,options)=>{
      browserCalls++;
      assert.equal(new URL(url).origin,origin);assert.equal(new URL(url).hash,"");
      assert.equal(options.redirect,"error");assert.equal(options.cache,"no-store");assert.equal(options.credentials,"omit");
      const [status,body]=await f.call(new URL(url).pathname,options.headers.authorization?.slice(7),JSON.parse(options.body));
      return Response.json(body,{status});
    }});
  assert.deepEqual(await browser.acceptLink(link,false),{result:"denied"});assert.equal(browserCalls,0);
  assert.deepEqual(await browser.acceptLink("https://other.invalid"+new URL(link).pathname+new URL(link).hash,true),{result:"invalid"});assert.equal(browserCalls,0);
  assert.deepEqual(await browser.acceptLink(link,true),{result:"connected"});
  const [,pair]=await f.call("/v1/circle/invite/status",first.token,{inviteId:invite.inviteId});
  assert.deepEqual(await browser.send("custom text"),{result:"invalid"});
  assert.deepEqual(await browser.send("heart"),{result:"queued"});
  const [,next]=await f.call("/v1/circle/signals/next",first.token,{});
  assert.equal(next.signal.kind,"heart");
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:pair.pairId,eventId:id(45),kind:"love",revision:pair.revision,createdAt:now}))[0],202);
  assert.deepEqual(await browser.peek(),{result:"available",kind:"love"});
  assert.deepEqual(await browser.peek(),{result:"available",kind:"love"}); // no ACK
});
test("browser invite parser rejects wrong origin, path, query and malformed fragments",()=>{
  const fragment=id(1)+"."+id(2);
  assert.deepEqual(parseWebInvite(origin+"/circle/invite#"+fragment,origin),{inviteId:id(1),secret:id(2)});
  for(const link of [origin+"/circle/setup#"+fragment,origin+"/circle/invite?x=1#"+fragment,
      origin+"/circle/invite#"+fragment+".x","http://example.invalid/circle/invite#"+fragment,
      "https://user@example.invalid/circle/invite#"+fragment,origin+"/circle/invite#"+id(1)])
    assert.equal(parseWebInvite(link,origin),null);
});

test("browser session survives client recreation without a script-visible token",async t=>{
  const f=fixture(t);
  const [,grant]=await f.call("/v1/operator/enrollment/approve",key);
  const [,first]=await f.call("/v1/circle/enrollment/redeem",null,{code:grant.code,consent:true});
  const [,invite]=await f.call("/v1/circle/invite/create-link",first.token,{consent:true});
  const newAdapter=()=>makeCircleWebSession({origin,clock:()=>now,handle:async req=>{
    const [status,body]=await f.call(new URL(req.url).pathname,req.headers.get("authorization")?.slice(7),await req.json());
    return Response.json(body,{status});
  }});
  let adapter=newAdapter();
  async function web(route,body,sessionCookie,from=origin,site="same-origin",method="POST"){
    return adapter(new Request(origin+"/v1/web/"+route,{method,headers:{"content-type":"application/json",origin:from,"sec-fetch-site":site,
      ...(sessionCookie?{cookie:sessionCookie}:{})},...(method==="POST"?{body:JSON.stringify(body)}:{})}));
  }
  const accept={inviteId:invite.inviteId,secret:invite.secret,consent:true};
  assert.equal((await web("accept",accept,null,"https://other.invalid")).status,403);
  assert.equal((await web("accept",accept,null,origin,"cross-site")).status,403);
  assert.equal((await web("accept",{...accept,consent:false})).status,400);
  assert.equal((await web("accept",accept,null,origin,"same-origin","GET")).status,405);
  const r=await web("accept",accept);
  assert.equal(r.status,201);assert.deepEqual(await r.json(),{result:"connected"});
  assert.equal(r.headers.get("cache-control"),"no-store");
  const set=r.headers.get("set-cookie");
  assert.match(set,/^__Host-AnchorCircle=[a-f0-9]{64}\.[a-f0-9]{64}; Path=\/; Secure; HttpOnly; SameSite=Strict; Max-Age=7776000$/);
  const cookie=set.split(";")[0];
  adapter=newAdapter();
  assert.equal((await web("status",{})).status,401);
  assert.equal((await web("status",{},cookie+"; "+cookie)).status,401);
  assert.deepEqual(await (await web("status",{},cookie)).json(),{result:"connected",incomingPaused:false});
  assert.equal((await web("accept",accept,cookie)).status,409);
  assert.equal((await web("send",{eventId:id(8),kind:"heart",createdAt:now},cookie)).status,202);
  const [,next]=await f.call("/v1/circle/signals/next",first.token,{});
  assert.equal(next.signal.kind,"heart");
  const [,pair]=await f.call("/v1/circle/invite/status",first.token,{inviteId:invite.inviteId});
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:pair.pairId,eventId:id(41),kind:"love",revision:pair.revision,createdAt:now}))[0],202);
  assert.deepEqual(await (await web("peek",{},cookie)).json(),{result:"available",kind:"love"});
  assert.deepEqual(await (await web("peek",{},cookie)).json(),{result:"available",kind:"love"});
  assert.deepEqual(await (await web("pause",{paused:true},cookie)).json(),{result:"connected",incomingPaused:true});
  assert.equal((await web("peek",{},cookie)).status,409);
  const gone=await web("disconnect",{},cookie);
  assert.deepEqual(await gone.json(),{result:"disconnected"});
  assert.match(gone.headers.get("set-cookie"),/Max-Age=0$/);
  assert.equal((await web("send",{eventId:id(9),kind:"heart",createdAt:now},cookie)).status,503);
  assert.deepEqual(await (await web("forget",{},cookie)).json(),{result:"forgotten"});
});
