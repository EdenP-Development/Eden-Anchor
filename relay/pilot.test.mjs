import test from "node:test";
import assert from "node:assert/strict";
import {webcrypto} from "node:crypto";
import {handlePilot,alertPayload} from "./pilot.mjs";
import {sendFcm} from "./fcm.mjs";
globalThis.crypto??=webcrypto;
const key="a".repeat(64),eventId="b".repeat(64);
function request(body={type:"support_due",eventId},token=key){
  return new Request("https://example.invalid/v1/support-alert",{method:"POST",
    headers:{authorization:"Bearer "+token,"content-type":"application/json"},body:JSON.stringify(body)});
}
function fixture(){
  let calls=0;const seen=new Set();
  const config={sendKey:key,claim:async id=>seen.has(id)?"duplicate":(seen.add(id),"claimed"),
    send:async payload=>{assert.deepEqual(payload,alertPayload());calls++;return true;}};
  return {config,calls:()=>calls};
}
test("explicit authenticated fixed event triggers only generic message",async()=>{
  const f=fixture();assert.equal((await handlePilot(request(),f.config)).status,202);
  assert.equal(f.calls(),1);
  assert.equal((await handlePilot(request(),f.config)).status,409);assert.equal(f.calls(),1);
});
test("wrong credentials, arbitrary fields, and unknown event kinds cannot send",async()=>{
  const f=fixture();assert.equal((await handlePilot(request(undefined,"c".repeat(64)),f.config)).status,401);
  assert.equal((await handlePilot(request({type:"support_due",eventId,recipient:"other"}),f.config)).status,400);
  assert.equal((await handlePilot(request({type:"mood",eventId}),f.config)).status,400);
  assert.equal((await handlePilot(request({type:"support_due",eventId:"x".repeat(1000)}),f.config)).status,413);
  assert.equal(f.calls(),0);
});
test("rate limit and ambiguous provider failure never retry",async()=>{
  const f=fixture();assert.equal((await handlePilot(request(),{...f.config,claim:async()=>"limited"})).status,429);
  assert.equal((await handlePilot(request(),{...f.config,send:async()=>{throw Error("offline")}})).status,502);
  const replay=await handlePilot(request(),f.config);assert.equal(replay.status,409);assert.equal(f.calls(),0);
});
test("FCM adapter signs a restricted scope and sends only fixed-recipient payload",async()=>{
  const generated=await crypto.subtle.generateKey({name:"RSASSA-PKCS1-v1_5",modulusLength:2048,
    publicExponent:new Uint8Array([1,0,1]),hash:"SHA-256"},true,["sign","verify"]);
  const pkcs8=await crypto.subtle.exportKey("pkcs8",generated.privateKey);
  const pem="-----BEGIN PRIVATE KEY-----\n"+Buffer.from(pkcs8).toString("base64")+"\n-----END PRIVATE KEY-----";
  const account=JSON.stringify({project_id:"anchor-pilot-example",client_email:"example@example.invalid",private_key:pem});
  let calls=0;
  const fetcher=async(url,options)=>{
    calls++;
    if(calls===1){
      assert.equal(url,"https://oauth2.googleapis.com/token");
      const jwt=options.body.get("assertion");const [h,c,s]=jwt.split(".");
      assert.equal(JSON.parse(Buffer.from(c,"base64url")).scope,"https://www.googleapis.com/auth/firebase.messaging");
      assert.equal(await crypto.subtle.verify("RSASSA-PKCS1-v1_5",generated.publicKey,Buffer.from(s,"base64url"),new TextEncoder().encode(h+"."+c)),true);
      return Response.json({access_token:"fake-token"});
    }
    assert.equal(url,"https://fcm.googleapis.com/v1/projects/anchor-pilot-example/messages:send");
    assert.deepEqual(JSON.parse(options.body).message.notification,alertPayload());
    assert.equal(JSON.parse(options.body).message.token,"synthetic-recipient");
    return Response.json({name:"synthetic"});
  };
  assert.equal(await sendFcm(account,"synthetic-recipient",alertPayload(),{fetcher}),true);
  assert.equal(calls,2);
});
