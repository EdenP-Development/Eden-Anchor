import test from "node:test";
import assert from "node:assert/strict";
import {makeCircleShellClient,signalLabels} from "./circle-web-shell-client.mjs";
const origin="https://anchor.test",invite=origin+"/circle/invite#"+"a".repeat(64)+"."+"b".repeat(64);
const active={result:"connected",incomingPaused:false,scope:"c".repeat(64)};
function fixture(responses){
  const calls=[];
  const client=makeCircleShellClient({origin,clock:()=>42,random:()=>new Uint8Array(32).fill(9),fetcher:async(url,opts)=>{
    assert.equal(new URL(url).origin,origin);assert.equal(opts.credentials,"same-origin");assert.equal(opts.redirect,"error");
    assert.equal(opts.cache,"no-store");assert.equal(opts.referrerPolicy,"no-referrer");assert.equal(opts.headers.authorization,undefined);
    calls.push({route:new URL(url).pathname.split("/").at(-1),body:JSON.parse(opts.body)});
    const response=responses.shift();
    if(response==="lost")throw new Error("synthetic transport interruption");
    assert.ok(response,"unexpected request");return Response.json(response[1],{status:response[0]});
  }});
  return {client,calls};
}
test("shell joins with consent, scoped browser status and no script credential",async()=>{
  const f=fixture([[401,{result:"not_connected"}],[200,{result:"prepared"}],[201,{result:"connected"}],[200,active]]);
  assert.deepEqual(await f.client.join(invite,false),{result:"invalid"});
  assert.equal(f.calls.length,0);
  assert.deepEqual(await f.client.join(invite,true),active);
  assert.deepEqual(f.calls.map(c=>c.route),["status","prepare","accept","status"]);
  assert.equal(f.calls[1].body.consent,true);
  assert.equal(f.calls[2].body.inviteId,"a".repeat(64));
});
test("shell recovers after lost accept without automatically resending invitation",async()=>{
  const f=fixture([[401,{result:"not_connected"}],[409,{result:"pending"}],"lost",[200,{result:"connected"}],[200,active]]);
  assert.deepEqual(await f.client.join(invite,true),active);
  assert.deepEqual(f.calls.map(c=>c.route),["status","prepare","accept","recover","status"]);
  assert.deepEqual(f.calls[3].body,{});
});
test("shell distinguishes queued from uncertain send and never submits free text",async()=>{
  const f=fixture([[200,active],[202,{result:"queued"}],[200,active],"lost"]);
  assert.equal(signalLabels.love,"I love you");
  assert.deepEqual(await f.client.send("anything else"),{result:"invalid"});
  assert.deepEqual(await f.client.send("love"),{result:"queued"});
  assert.deepEqual(await f.client.send("heart"),{result:"unconfirmed"});
  assert.equal(f.calls.filter(c=>c.route==="send").length,2);
  assert.deepEqual(f.calls[1].body,{kind:"love",eventId:"09".repeat(32),createdAt:42});
});
test("shell refuses malformed scope and does not pretend remote disconnect happened",async()=>{
  const f=fixture([[200,{...active,scope:"not-a-scope"}],"lost",[200,{result:"forgotten"}]]);
  assert.deepEqual(await f.client.status(),{result:"unconfirmed"});
  assert.deepEqual(await f.client.disconnect(),{result:"unconfirmed"});
  assert.deepEqual(await f.client.forget(),{result:"forgotten"});
});
