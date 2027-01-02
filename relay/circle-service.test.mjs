import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {makePrivateCircleService,publicCirclePage,isCirclePost} from "./circle-service.mjs";
import {makeWebCircleClient,parseWebInvite} from "./circle-web-client.mjs";
import {makeCircleWebSession} from "./circle-web-session.mjs";
import {CirclePairing} from "./circle-pairing.mjs";
import {CircleLedger} from "./circle-ledger.mjs";
import {CircleDeviceRegistry} from "./circle-device-registry.mjs";
import {makeWebInbox} from "./circle-web-inbox.mjs";
const origin="https://example.invalid",now=1800000000000,key="a".repeat(64);
const id=n=>n.toString(16).padStart(64,"0");
function fixture(t,enabled=true,bootstrapGrant,operatorKey=key,webEnabled=false,selfServiceEnabled=false){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
  let time=now;
  let handle=makePrivateCircleService({db:adapter,origin,enabled,webEnabled,operatorKey,bootstrapGrant,selfServiceEnabled,clock:()=>time});
  const call=async(path,token,body=null,method="POST",host=origin)=>{
    const r=await handle(new Request(host+path,{method,headers:{"content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},
      ...(body===null?{}:{body:JSON.stringify(body)})}));
    assert.equal(r.headers.get("cache-control"),"no-store");return [r.status,await r.json()];
  };
  return {db,adapter,call,request:req=>handle(req),setTime:n=>time=n,reopen:()=>{handle=makePrivateCircleService({db:adapter,origin,enabled,webEnabled,operatorKey,bootstrapGrant,selfServiceEnabled,clock:()=>time})}};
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

test("readable first-device setup code requires preapproval and can be used only once",async t=>{
  const code="START-7K3MP82VND",redeem="/v1/circle/enrollment/redeem";
  const grant=async(createdAt=now)=>JSON.stringify({codeHash:await codeHash(code),createdAt,expiresAt:createdAt+15*60000});
  const body={code,consent:true};
  for(const binding of [undefined,await grant(now-15*60000),await grant(now+1)]){
    const f=fixture(t,true,binding,null);
    assert.equal((await f.call(redeem,null,body))[0],403);
    assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,0);
  }
  const f=fixture(t,true,await grant(),null);
  assert.equal((await f.call(redeem,null,{code,consent:false}))[0],403);
  assert.equal((await f.call(redeem,null,{code:"START-7K3MP-82VND",consent:true}))[0],400);
  assert.equal((await f.call(redeem,null,{code:"START-7K3MP82VNE",consent:true}))[0],403);
  assert.equal((await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:code,consent:true}))[0],400);
  const results=await Promise.all([f.call(redeem,null,body),f.call(redeem,null,body)]);
  assert.deepEqual(results.map(x=>x[0]).sort(),[201,403]);
  const first=results.find(x=>x[0]===201)[1];
  f.reopen();
  assert.equal((await f.call(redeem,null,body))[0],403);
  const [status,invite]=await f.call("/v1/circle/invite/create-request",first.token,{consent:true});
  assert.equal(status,200);
  const [joined,second]=await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:invite.friendCode,consent:true});
  assert.equal(joined,201);
  const [,pair]=await f.call("/v1/circle/invite/status",first.token,{inviteId:invite.inviteId});
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:pair.pairId,eventId:id(48),kind:"heart",revision:pair.revision,createdAt:now}))[0],202);
  assert.equal((await f.call("/v1/circle/signals/next",second.token,{}))[1].signal.kind,"heart");
  const blocked=fixture(t,true,await grant());
  const [,approved]=await blocked.call("/v1/operator/enrollment/approve",key);
  assert.equal((await blocked.call(redeem,null,{code:approved.code,consent:true}))[0],201);
  assert.equal((await blocked.call(redeem,null,body))[0],403);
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
  const newAdapter=()=>makeCircleWebSession({origin,clock:()=>now,admit:()=>true,enrollment:new CirclePairing(new CircleDeviceRegistry(f.adapter),new CircleLedger(f.adapter)),handle:async req=>{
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
  assert.equal((await web("accept",accept)).status,409);
  const prepare=await web("prepare",accept);
  assert.deepEqual(await prepare.json(),{result:"prepared"});
  const pending=prepare.headers.get("set-cookie");
  assert.match(pending,/^__Host-AnchorPending=[a-f0-9]{64}\.[a-f0-9]{64}; Path=\/; Secure; HttpOnly; SameSite=Strict; Max-Age=300$/);
  const pendingCookie=pending.split(";")[0];
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,1);
  assert.equal((await web("recover",{},pendingCookie)).status,409);
  const r=await web("accept",accept,pendingCookie);
  assert.equal(r.status,201);assert.deepEqual(await r.json(),{result:"connected"});
  assert.equal(r.headers.get("cache-control"),"no-store");
  const set=r.headers.get("set-cookie");
  assert.match(set,/^__Host-AnchorCircle=[a-f0-9]{64}\.[a-f0-9]{64}; Path=\/; Secure; HttpOnly; SameSite=Strict; Max-Age=7776000$/);
  const cookie=set.split(";")[0];
  // Even if the successful promotion response is lost, the pending cookie suffices.
  adapter=newAdapter();
  const recovered=await web("recover",{},pendingCookie);
  assert.equal(recovered.status,200);assert.deepEqual(await recovered.json(),{result:"connected"});
  assert.equal(recovered.headers.get("set-cookie"),set);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,2);
  adapter=newAdapter();
  assert.equal((await web("status",{})).status,401);
  assert.equal((await web("status",{},cookie+"; "+cookie)).status,401);
  const statusBody=await (await web("status",{},cookie)).json();
  assert.equal(statusBody.result,"connected");assert.equal(statusBody.incomingPaused,false);
  assert.match(statusBody.scope,/^[a-f0-9]{64}$/);assert.equal(cookie.includes(statusBody.scope),false);
  assert.equal((await web("accept",accept,cookie)).status,409);
  assert.equal((await web("send",{eventId:id(8),kind:"heart",createdAt:now},cookie)).status,202);
  const [,next]=await f.call("/v1/circle/signals/next",first.token,{});
  assert.equal(next.signal.kind,"heart");
  const [,pair]=await f.call("/v1/circle/invite/status",first.token,{inviteId:invite.inviteId});
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:pair.pairId,eventId:id(41),kind:"love",revision:pair.revision,createdAt:now}))[0],202);
  const expected={result:"available",kind:"love",eventId:id(41),createdAt:now,expiresAt:now+86400000,revision:pair.revision,scope:statusBody.scope};
  assert.deepEqual(await (await web("peek",{},cookie)).json(),expected);
  assert.deepEqual(await (await web("peek",{},cookie)).json(),expected);
  assert.equal((await web("ack",{scope:id(999),eventId:id(41),revision:pair.revision},cookie)).status,409);
  assert.equal((await web("ack",{scope:statusBody.scope,eventId:id(41),revision:pair.revision},cookie,"https://other.invalid")).status,403);
  const rows=new Map();let fail=true,loseAck=false,loseAfterAck=false,acks=0;
  const store={putOnce:async note=>{
    if(fail)throw new Error("Synthetic storage failure");
    const k=note.scope+note.eventId,old=rows.get(k);
    if(old){assert.deepEqual(old,note);return false}
    rows.set(k,note);return true;
  }};
  const inbox=()=>makeWebInbox({origin,clock:()=>now,store,fetcher:async(url,options)=>{
    assert.equal(options.credentials,"same-origin");assert.equal(options.redirect,"error");
    const route=new URL(url).pathname.split("/").at(-1),body=JSON.parse(options.body);
    if(route==="ack"){acks++;assert.equal(rows.has(body.scope+body.eventId),true);if(loseAck)throw new Error("before server receives ACK")}
    const response=await web(route,body,cookie);
    if(route==="ack"&&loseAfterAck)throw new Error("after server receives ACK");
    return response;
  }});
  assert.deepEqual(await inbox().check(),{result:"not_saved"});assert.equal(acks,0);
  fail=false;loseAck=true;
  assert.deepEqual(await inbox().check(),{result:"saved",kind:"love",acknowledged:false});
  assert.equal(rows.size,1);
  loseAck=false;adapter=newAdapter();
  assert.deepEqual(await inbox().check(),{result:"already_saved",kind:"love",acknowledged:true});
  assert.equal(rows.size,1);
  assert.deepEqual(await inbox().check(),{result:"empty"});
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:pair.pairId,eventId:id(42),kind:"hug",revision:pair.revision,createdAt:now}))[0],202);
  loseAfterAck=true;
  assert.deepEqual(await inbox().check(),{result:"saved",kind:"hug",acknowledged:false});
  assert.equal(rows.size,2);
  assert.deepEqual(await inbox().check(),{result:"empty"}); // durable record survived the lost response
  assert.deepEqual(await (await web("pause",{paused:true},cookie)).json(),{result:"connected",incomingPaused:true,scope:statusBody.scope});
  assert.equal((await web("peek",{},cookie)).status,409);
  const gone=await web("disconnect",{},cookie);
  assert.deepEqual(await gone.json(),{result:"disconnected"});
  assert.match(gone.headers.get("set-cookie"),/Max-Age=0$/);
  assert.equal((await web("send",{eventId:id(9),kind:"heart",createdAt:now},cookie)).status,503);
  assert.deepEqual(await (await web("forget",{},cookie)).json(),{result:"forgotten"});
});


test("web inbox waits for store commit and rejects an invalid signal before acknowledgement",async()=>{
  const note={result:"available",scope:id(8),eventId:id(9),kind:"heart",revision:1,createdAt:now,expiresAt:now+86400000};
  let commit,acks=0;
  const pending=new Promise(resolve=>{commit=resolve});
  const inbox=makeWebInbox({origin,clock:()=>now,store:{putOnce:()=>pending},fetcher:async(url)=>{
    if(url.endsWith("/peek"))return Response.json(note);
    acks++;return Response.json({result:"removed"});
  }});
  const first=inbox.check();
  await new Promise(resolve=>setImmediate(resolve));
  assert.deepEqual(await inbox.check(),{result:"busy"});assert.equal(acks,0);
  commit(true);
  assert.deepEqual(await first,{result:"saved",kind:"heart",acknowledged:true});assert.equal(acks,1);
  const bad=makeWebInbox({origin,clock:()=>now,store:{putOnce(){assert.fail("invalid record persisted")}},fetcher:async()=>Response.json({...note,kind:"private free text"})});
  assert.deepEqual(await bad.check(),{result:"unconfirmed"});
});


test("web handshake fails closed on missing, foreign, expired or replayed pending proof and denied admission",async t=>{
  const f=fixture(t);
  const [,grant]=await f.call("/v1/operator/enrollment/approve",key);
  const [,first]=await f.call("/v1/circle/enrollment/redeem",null,{code:grant.code,consent:true});
  const [,link]=await f.call("/v1/circle/invite/create-link",first.token,{consent:true});
  const [,other]=await f.call("/v1/circle/invite/create-link",first.token,{consent:true});
  const body={inviteId:link.inviteId,secret:link.secret,consent:true};
  const enrollment=new CirclePairing(new CircleDeviceRegistry(f.adapter),new CircleLedger(f.adapter));
  let admitted=true,time=now,calls=0;
  const handle=async req=>{
    const [status,json]=await f.call(new URL(req.url).pathname,req.headers.get("authorization")?.slice(7),await req.json());
    return Response.json(json,{status});
  };
  const web=makeCircleWebSession({origin,clock:()=>time,enrollment,admit:()=>{calls++;return admitted},handle});
  const req=(route,body={},cookie,from=origin)=>new Request(origin+"/v1/web/"+route,{method:"POST",
    headers:{"content-type":"application/json",origin:from,"sec-fetch-site":"same-origin",...(cookie?{cookie}:{})},body:JSON.stringify(body)});
  const count=()=>f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n;
  assert.throws(()=>makeCircleWebSession({origin,enrollment,handle}),/admission/);
  const disabled=makeCircleWebSession({origin,handle});
  assert.equal((await disabled(req("accept",body))).status,404);
  assert.equal((await web(req("prepare",body,null,"https://other.invalid"))).status,403);
  assert.equal(calls,0);
  admitted=false;
  assert.equal((await web(req("prepare",body))).status,429);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_web_pending").get().n,0);
  admitted=true;
  const prepared=await web(req("prepare",body));
  const cookie=prepared.headers.get("set-cookie").split(";")[0];
  assert.equal((await web(req("prepare",body,cookie))).status,409);
  assert.equal((await web(req("accept",body,cookie+"; "+cookie))).status,400);
  assert.equal((await web(req("accept",{inviteId:other.inviteId,secret:other.secret,consent:true},cookie))).status,403);
  const forged="__Host-AnchorPending="+id(2)+"."+link.inviteId;
  assert.equal((await web(req("accept",body,forged))).status,409);
  assert.equal((await web(req("recover",{},forged))).status,409);
  assert.equal((await web(req("recover",{proof:id(2)},cookie))).status,400);
  assert.equal(count(),1);
  time=now+300000;f.setTime(time);
  assert.equal((await web(req("accept",body,cookie))).status,409);
  assert.equal((await web(req("recover",{},cookie))).status,409);
  const fresh=await web(req("prepare",body));
  const freshCookie=fresh.headers.get("set-cookie").split(";")[0];
  const connected=await web(req("accept",body,freshCookie));
  assert.equal(connected.status,201);
  const activeCookie=connected.headers.get("set-cookie").split(";")[0];
  assert.equal((await web(req("prepare",body,activeCookie))).status,409);
  assert.equal((await web(req("accept",body,activeCookie+"; "+freshCookie))).status,409);
  assert.equal((await web(req("recover",{},forged))).status,409);
  assert.equal(count(),2);
  assert.equal((await f.call("/v1/circle/pair/disconnect",first.token,{pairId:link.inviteId}))[0],200);
  assert.equal((await web(req("recover",{},freshCookie))).status,409);
  const forgotten=await web(req("forget",{},activeCookie+"; "+freshCookie));
  assert.equal(forgotten.status,200);
  assert.equal(forgotten.headers.getSetCookie().length,2);
  assert.ok(forgotten.headers.getSetCookie().every(c=>c.endsWith("Max-Age=0")));
  // Public/native service still has no web route or browser-provided proof field.
  assert.equal((await f.call("/v1/web/prepare",null,body))[0],404);
  assert.equal((await f.call("/v1/circle/invite/accept-link-new",null,{...body,proof:id(2)}))[0],400);
});

test("composed web admission shares native budget and remains disabled by default",async t=>{
  const body={inviteId:id(1),secret:id(2),consent:true};
  const request=(f,route,payload=body,headers={},host=origin)=>f.request(new Request(host+"/v1/web/"+route,{method:"POST",
    headers:{"content-type":"application/json",origin,"sec-fetch-site":"same-origin",...headers},body:JSON.stringify(payload)}));
  const off=fixture(t),disabled=fixture(t,false,undefined,key,true),on=fixture(t,true,undefined,key,true);
  assert.equal((await request(off,"prepare")).status,404);
  assert.equal((await request(disabled,"prepare")).status,404);
  assert.equal((await request(on,"unknown")).status,404);
  assert.equal((await request(on,"prepare",body,{origin:"https://other.invalid"})).status,403);
  assert.equal((await request(on,"prepare",body,{},"https://other.invalid")).status,404);
  for(let i=0;i<12;i++)assert.equal((await on.call("/v1/circle/invite/accept-link-new",null,{}))[0],400);
  for(let i=0;i<12;i++)assert.equal((await request(on,"prepare")).status,403);
  assert.equal((await request(on,"prepare")).status,429);
  assert.equal((await on.call("/v1/circle/invite/accept-link-new",null,{}))[0],429);
  on.reopen();
  assert.equal((await request(on,"recover",{})).status,429);
  assert.equal(on.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,0);
  on.setTime(now+60000);
  assert.equal((await request(on,"recover",{})).status,409);
});

test("composed service recovers browser invite via current cookie and uses one outer admission per request",async t=>{
  const f=fixture(t,true,undefined,key,true);
  const [,grant]=await f.call("/v1/operator/enrollment/approve",key);
  const [,first]=await f.call("/v1/circle/enrollment/redeem",null,{code:grant.code,consent:true});
  const [,link]=await f.call("/v1/circle/invite/create-link",first.token,{consent:true});
  const body={inviteId:link.inviteId,secret:link.secret,consent:true};
  const web=(route,payload,cookie)=>f.request(new Request(origin+"/v1/web/"+route,{method:"POST",
    headers:{"content-type":"application/json",origin,"sec-fetch-site":"same-origin",...(cookie?{cookie}:{})},body:JSON.stringify(payload)}));
  const prep=await web("prepare",body);assert.equal(prep.status,200);
  const pending=prep.headers.get("set-cookie").split(";")[0];
  const accepted=await web("accept",body,pending);assert.equal(accepted.status,201);
  f.reopen();
  const recovered=await web("recover",{},pending);assert.equal(recovered.status,200);
  const cookie=recovered.headers.get("set-cookie").split(";")[0];
  const status=await web("status",{},cookie);assert.equal(status.status,200);
  assert.equal((await status.json()).result,"connected");
  // Three native requests and four web requests. Internal pair status never
  // consumes a second outer budget or opens an operator route.
  assert.equal(f.db.prepare("SELECT n FROM circle_admission WHERE scope='all'").get().n,7);
  assert.equal(f.db.prepare("SELECT n FROM circle_admission WHERE scope='admit'").get().n,4);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,2);
  assert.equal((await web("disconnect",{},cookie)).status,200);
  assert.equal((await web("recover",{},pending)).status,409);
});

test("web assets and routes are exact, default off, same-origin and install entry never contains an invite",async()=>{
  const settings={origin,enabled:true,webEnabled:true};
  assert.equal(isCirclePost("/v1/web/prepare"),false);
  assert.equal(isCirclePost("/v1/web/prepare",true),true);
  assert.equal(isCirclePost("/v1/web/prepare","1"),false);
  assert.equal(isCirclePost("/v1/web/unknown",true),false);
  assert.equal(isCirclePost("/v1/circle/signals/send"),true);
  const get=(path,config=settings)=>publicCirclePage(new Request(origin+path),config);
  assert.equal((await get("/circle/web",{origin,enabled:true})).status,404);
  assert.match(await get("/circle/invite",{origin,enabled:true}).text(),/Open this link on your phone/);
  assert.equal(get("/circle/web",{origin,enabled:false,webEnabled:true}).status,404);
  const page=get("/circle/invite");assert.equal(page.status,200);
  const text=await page.text();assert.match(text,/manifest\.webmanifest/);assert.match(text,/apple-touch-icon/);
  assert.match(page.headers.get("content-security-policy"),/frame-ancestors 'none'/);
  assert.match(page.headers.get("content-security-policy"),/manifest-src 'self'/);
  assert.equal(page.headers.get("cache-control"),"no-store");
  const manifest=await get("/circle/web/manifest.webmanifest").json();
  assert.equal(manifest.start_url,"/circle/web");assert.equal(manifest.display,"standalone");assert.equal(manifest.id,"/circle/web");
  for(const icon of manifest.icons){
    const r=get(icon.src);assert.equal(r.status,200);assert.equal(r.headers.get("content-type"),"image/png");
    const bytes=new DataView(await r.arrayBuffer()),[w,h]=icon.sizes.split("x").map(Number);
    assert.equal(bytes.getUint32(0),0x89504e47);assert.equal(bytes.getUint32(16),w);assert.equal(bytes.getUint32(20),h);
  }
  for(const path of ["/circle/web/manifest.webmanifest?x=1","/circle/web/circle-web-cookie-smoke.mjs","/circle/web/circle-service.mjs","/circle/web/unknown","/circle/web/../circle-web-icons.mjs"])
    assert.equal(get(path).status,404);
  assert.equal(publicCirclePage(new Request("https://else.invalid/circle/web"),settings).status,404);
  assert.match(await get("/circle/setup").text(),/Open this link on your phone/);
});

test("friend request supports a code or link, and new recipient needs only explicit acceptance",async t=>{
  const f=fixture(t);
  assert.equal((await f.call("/v1/circle/invite/create-request",null,{consent:true}))[0],401);
  const [,grant]=await f.call("/v1/operator/enrollment/approve",key);
  const [,first]=await f.call("/v1/circle/enrollment/redeem",null,{code:grant.code,consent:true});
  const [status,i]=await f.call("/v1/circle/invite/create-request",first.token,{consent:true});
  assert.equal(status,200);
  assert.match(i.friendCode,/^[0-9A-HJKMNP-TV-Z]{10}$/);
  assert.equal((await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:"123456",consent:true}))[0],400);
  assert.equal((await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:i.friendCode,consent:false}))[0],403);
  assert.equal((await f.call("/v1/circle/invite/accept-code-new",first.token,{friendCode:i.friendCode,consent:true}))[0],403);
  const [accepted,second]=await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:i.friendCode,consent:true});
  assert.equal(accepted,201);
  assert.equal(second.pairId,i.inviteId);
  assert.equal((await f.call("/v1/circle/invite/accept-link-new",null,{inviteId:i.inviteId,secret:i.secret,consent:true}))[0],403);
  assert.equal((await f.call("/v1/circle/invite/status",first.token,{inviteId:i.inviteId}))[1].result,"active");
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:i.inviteId,eventId:id(99),kind:"heart",revision:2,createdAt:now}))[0],202);
  assert.equal((await f.call("/v1/circle/signals/next",second.token,{}))[1].signal.kind,"heart");
});
test("friend-code attempts from enrolled and new devices share existing admission budget",async t=>{
  const f=fixture(t);
  const [,grant]=await f.call("/v1/operator/enrollment/approve",key);
  const [,first]=await f.call("/v1/circle/enrollment/redeem",null,{code:grant.code,consent:true});
  for(let i=0;i<23;i++){
    const response=await f.call(i%2?"/v1/circle/invite/accept-code":"/v1/circle/invite/accept-code-new",i%2?first.token:null,{friendCode:"0000000000",consent:true});
    assert.equal(response[0],403);
  }
  assert.equal((await f.call("/v1/circle/invite/accept-code",first.token,{friendCode:"0000000000",consent:true}))[0],429);
  assert.equal((await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:"0000000000",consent:true}))[0],429);
  f.setTime(now+60000);
  assert.equal((await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:"0000000000",consent:true}))[0],403);
});


test("self-service pilot is opt-in, refuses operator/bootstrap coexistence and invalid consent",async t=>{
  const path="/v1/circle/enrollment/start";
  assert.equal(isCirclePost(path),false);
  assert.equal(isCirclePost(path,false,true),true);
  for(const f of [fixture(t),fixture(t,true,undefined,key,false,true),fixture(t,true,await startupGrant(),null,false,true)]){
    assert.equal((await f.call(path,null,{consent:true}))[0],404);
    assert.equal(f.db.prepare("SELECT count(*) n FROM circle_devices").get().n,0);
  }
  const f=fixture(t,true,undefined,null,false,true);
  assert.equal((await f.call(path,null,{consent:false}))[0],403);
  assert.equal((await f.call(path,null,{consent:true,deviceId:id(1)}))[0],400);
  assert.equal((await f.call(path,id(1),{consent:true}))[0],403);
  assert.equal(f.db.prepare("SELECT count(*) n FROM circle_devices").get().n,0);
});
test("in-app start creates an unconnected installation, then friend accepts and sends a note",async t=>{
  const f=fixture(t,true,undefined,null,false,true),start="/v1/circle/enrollment/start";
  const [s,first]=await f.call(start,null,{consent:true});assert.equal(s,201);
  assert.equal(f.db.prepare("SELECT count(*) n FROM circle_pairs").get().n,0);
  const [i,invite]=await f.call("/v1/circle/invite/create-request",first.token,{consent:true});assert.equal(i,200);
  const [a,second]=await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:invite.friendCode,consent:true});assert.equal(a,201);
  const [,pair]=await f.call("/v1/circle/invite/status",first.token,{inviteId:invite.inviteId});
  assert.equal(pair.result,"active");
  const [,outsider]=await f.call(start,null,{consent:true});
  assert.equal((await f.call("/v1/circle/pair/status",outsider.token,{pairId:pair.pairId}))[0],403);
  assert.deepEqual(await f.call("/v1/circle/signals/next",outsider.token,{}),[200,{result:"empty"}]);
  assert.equal((await f.call("/v1/circle/signals/send",first.token,{pairId:pair.pairId,eventId:id(48),kind:"heart",revision:pair.revision,createdAt:now}))[0],202);
  assert.equal((await f.call("/v1/circle/signals/next",second.token,{}))[1].signal.kind,"heart");
});
test("self-start allocations are atomic, daily bounded and reserve recipient capacity",async t=>{
  const f=fixture(t,true,undefined,null,false,true),path="/v1/circle/enrollment/start";
  const result=await Promise.all(Array.from({length:5},()=>f.call(path,null,{consent:true})));
  assert.deepEqual(result.map(x=>x[0]).sort(),[201,201,201,201,429]);
  f.reopen();assert.equal((await f.call(path,null,{consent:true}))[0],429);
  f.setTime(now+86400001);
  for(let n=0;n<4;n++)assert.equal((await f.call(path,null,{consent:true}))[0],201);
  f.setTime(now+2*86400001);assert.equal((await f.call(path,null,{consent:true}))[0],429);
  assert.equal(f.db.prepare("SELECT count(*) n FROM circle_devices").get().n,8);
  const first=result.find(x=>x[0]===201)[1];
  const [s,invite]=await f.call("/v1/circle/invite/create-request",first.token,{consent:true});assert.equal(s,200);
  assert.equal((await f.call("/v1/circle/invite/accept-code-new",null,{friendCode:invite.friendCode,consent:true}))[0],201);
});
test("stable profile codes address requests, not login or connection authority",async t=>{
  const f=fixture(t,true,undefined,null,false,true),p="/v1/circle/";
  const start=async()=>{const [s,r]=await f.call(p+"enrollment/start",null,{consent:true});assert.equal(s,201);return r.token};
  const a=await start(),b=await start(),c=await start();
  const profile=async token=>{const [s,r]=await f.call(p+"profile/code",token,{});assert.equal(s,200);return r.profileCode};
  const ac=await profile(a),bc=await profile(b);await profile(c);assert.notEqual(ac,bc);
  assert.match(ac,/^P-[0-9A-HJKMNP-TV-Z]{10}$/);
  f.reopen();assert.equal(await profile(a),ac);
  assert.equal((await f.call(p+"profile/code",null,{}))[0],401);
  assert.equal((await f.call(p+"profile/request",a,{profileCode:ac,consent:true}))[0],403);
  const [s,r]=await f.call(p+"profile/request",a,{profileCode:bc,consent:true});assert.equal(s,200);
  assert.deepEqual(await f.call(p+"profile/request",a,{profileCode:bc,consent:true}),[200,r]);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,0);
  assert.deepEqual((await f.call(p+"profile/requests",b,{}))[1].requests,[{requestId:r.requestId,profileCode:ac,direction:"incoming",state:"pending"}]);
  assert.deepEqual((await f.call(p+"profile/requests",c,{}))[1].requests,[]);
  for(const token of [a,c])assert.equal((await f.call(p+"profile/respond",token,{requestId:r.requestId,accept:true}))[0],403);
  const [accepted,pair]=await f.call(p+"profile/respond",b,{requestId:r.requestId,accept:true});assert.equal(accepted,200);
  assert.equal(pair.result,"active");
  assert.deepEqual(await f.call(p+"profile/respond",b,{requestId:r.requestId,accept:true}),[200,pair]);
  const [_,list]=await f.call(p+"profile/requests",a,{});assert.equal(list.requests[0].pairId,pair.pairId);
  assert.equal((await f.call(p+"signals/send",a,{pairId:pair.pairId,eventId:id(49),kind:"heart",revision:pair.revision,createdAt:now}))[0],202);
  assert.equal((await f.call(p+"signals/next",b,{}))[1].signal.kind,"heart");
  assert.equal((await f.call(p+"pair/status",c,{pairId:pair.pairId}))[0],403);
  const cc=await profile(c);
  const [,r2]=await f.call(p+"profile/request",a,{profileCode:cc,consent:true});
  assert.equal((await f.call(p+"profile/respond",c,{requestId:r2.requestId,accept:false}))[1].result,"declined");
  assert.equal((await f.call(p+"profile/respond",c,{requestId:r2.requestId,accept:true}))[0],403);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,1);
  assert.equal(await profile(a),ac);
});

test("profile aliases are optional and disclosed only to incoming requests and accepted friends",async t=>{
  const f=fixture(t,true,undefined,null,false,true),p="/v1/circle/";
  const start=async()=>{const [s,r]=await f.call(p+"enrollment/start",null,{consent:true});assert.equal(s,201);return r.token};
  const a=await start(),b=await start(),c=await start();
  const profile=async token=>(await f.call(p+"profile/code",token,{}))[1];
  const ac=(await profile(a)).profileCode,bc=(await profile(b)).profileCode;await profile(c);
  assert.equal((await f.call(p+"profile/name",null,{displayName:"Example"}))[0],401);
  for(const n of [" A","A\nB","A\u202eB","A\u2028B","x".repeat(33),123])
    assert.equal((await f.call(p+"profile/name",a,{displayName:n}))[0],400);
  assert.deepEqual(await f.call(p+"profile/name",a,{displayName:"Example A"}),[200,{result:"profile",profileCode:ac,displayName:"Example A"}]);
  assert.deepEqual(await f.call(p+"profile/name",b,{displayName:"Example B"}),[200,{result:"profile",profileCode:bc,displayName:"Example B"}]);
  f.reopen();assert.equal((await profile(a)).displayName,"Example A");
  const [,r]=await f.call(p+"profile/request",a,{profileCode:bc,consent:true});
  const list=async token=>(await f.call(p+"profile/requests",token,{}))[1].requests;
  assert.equal((await list(b))[0].displayName,"Example A");
  assert.equal((await list(a))[0].displayName,undefined);
  assert.deepEqual(await list(c),[]);
  assert.equal((await f.call(p+"profile/respond",b,{requestId:r.requestId,accept:true}))[0],200);
  assert.equal((await list(a))[0].displayName,"Example B");
  assert.equal((await list(b))[0].displayName,"Example A");
  assert.deepEqual(await f.call(p+"profile/name",a,{displayName:""}),[200,{result:"profile",profileCode:ac}]);
  assert.equal((await list(b))[0].displayName,undefined);
  assert.equal((await f.call(p+"pair/disconnect",a,{pairId:r.requestId}))[0],200);
  assert.deepEqual(await list(b),[]);
  assert.equal((await f.call(p+"profile/name",a,{displayName:"Example",journal:"not allowed"}))[0],400);
});
