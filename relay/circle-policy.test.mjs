import test from "node:test";
import assert from "node:assert/strict";
import {authorizeConnection,connectionText} from "./circle-policy.mjs";
const a="a".repeat(64),b="b".repeat(64),outsider="c".repeat(64),pairId="d".repeat(64);
const now=1800000000000;
const event={pairId,eventId:"e".repeat(64),kind:"thinking_of_you",createdAt:now,revision:1};
const fixture=()=>({authenticatedSender:a,now,event:{...event},pair:{id:pairId,revision:1,active:true,members:[
  {id:a,accepted:true,connectionEnabled:true,paused:false},
  {id:b,accepted:true,connectionEnabled:true,paused:false}
]}});
test("chosen connection signals have exact natural wording",()=>{
  assert.equal(connectionText("love"),"I love you");
  assert.equal(connectionText("thinking_of_you"),"I'm thinking of you");
  assert.equal(connectionText("unsupported"),null);
  assert.equal(connectionText("constructor"),null);
});
test("both adults can send the same supported manual signals to each other",()=>{
  for(const kind of ["thinking_of_you","love","hug","here_for_you","talk_when_free"]){
    const f=fixture();f.event.kind=kind;
    assert.deepEqual(authorizeConnection(f),{result:"eligible",recipientId:b,expiresAt:now+86400000});
    f.authenticatedSender=b;
    assert.equal(authorizeConnection(f).recipientId,a);
  }
});
test("outsider, self-pair, unaccepted, disabled, revoked and stale grants fail closed",()=>{
  const f=fixture();f.authenticatedSender=outsider;assert.equal(authorizeConnection(f).result,"denied");
  for(const change of [
    p=>p.members[0].id=b,p=>p.members[1].accepted=false,
    p=>p.members[0].connectionEnabled=false,p=>p.active=false,p=>p.revision=2,
    p=>p.members[1].connectionEnabled=false,p=>p.members.pop()
  ]) {const v=fixture();change(v.pair);assert.equal(authorizeConnection(v).result,"denied");}
});
test("pause is honored; generic manual signals are separate from health or arbitrary text",()=>{
  const f=fixture();f.pair.members[1].paused=true;
  assert.equal(authorizeConnection(f).result,"paused");
  for(const change of [
    e=>e.kind="missed_medication",e=>e.kind="mood",e=>e.note="private text",
    e=>e.recipientId=outsider,e=>e.senderId=a,e=>e.eventId="invalid",
    e=>e.revision=0,e=>e.createdAt=NaN
  ]) {const v=fixture();change(v.event);assert.equal(authorizeConnection(v).result,"invalid");}
});
test("stale and excessive future timestamps are rejected without sending",()=>{
  let f=fixture();f.event.createdAt=now-86400000;assert.equal(authorizeConnection(f).result,"expired");
  f=fixture();f.event.createdAt=now+300001;assert.equal(authorizeConnection(f).result,"expired");
  f=fixture();f.event.pairId="f".repeat(64);assert.equal(authorizeConnection(f).result,"denied");
});
