import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {CircleLedger,limits} from "./circle-ledger.mjs";
import {CircleDeviceRegistry} from "./circle-device-registry.mjs";
import {CirclePairing} from "./circle-pairing.mjs";
import {connectionText} from "./circle-policy.mjs";

const now=1800000000000, id=n=>n.toString(16).padStart(64,"0");
async function fixture(t){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const result=fn();db.exec("COMMIT");return result}catch(e){db.exec("ROLLBACK");throw e}}};
  const registry=new CircleDeviceRegistry(adapter),ledger=new CircleLedger(adapter),pairing=new CirclePairing(registry,ledger);
  const [a,b,c]=await Promise.all([registry.issue(now),registry.issue(now),registry.issue(now)]);
  const invite=await pairing.create({token:a.token,now,consent:true});
  const joined=await pairing.join({token:b.token,secret:invite.secret,now,consent:true});
  const confirmation={inviteId:invite.inviteId,comparisonCode:joined.comparisonCode,now,consent:true};
  assert.equal((await pairing.confirm({...confirmation,token:a.token})).result,"waiting");
  assert.equal((await pairing.confirm({...confirmation,token:b.token})).result,"active");
  const pairId=invite.inviteId;
  const event=(n,kind="love",revision=2,createdAt=now)=>({pairId,eventId:id(n),kind,revision,createdAt});
  const enqueue=(actor,e,at=now)=>ledger.enqueueWithCredential({registry,token:actor.token,event:e,now:at});
  const next=(actor,at=now)=>ledger.nextSignalWithCredential({registry,token:actor.token,now:at});
  const ack=(actor,e,at=now)=>ledger.acknowledgeSignalWithCredential({registry,token:actor.token,pairId:e.pairId,eventId:e.eventId,revision:e.revision,now:at});
  return {db,adapter,registry,ledger,a,b,c,pairId,event,enqueue,next,ack};
}
test("mutual fixed signals queue only to chosen other member, no read receipt",async t=>{
  const f=await fixture(t),e=f.event(1);
  assert.deepEqual(await f.enqueue(f.a,e),{result:"queued",expiresAt:now+86400000});
  assert.deepEqual(await f.next(f.a),{result:"empty"});
  assert.deepEqual(await f.next(f.c),{result:"empty"});
  const received=await f.next(f.b);
  assert.deepEqual(received,{result:"available",signal:{...e,expiresAt:now+86400000}});
  assert.equal(connectionText(received.signal.kind),"I love you");
  assert.deepEqual(await f.next(f.b),received);
  assert.deepEqual(await f.ack(f.a,e),{result:"unavailable"});
  assert.deepEqual(await f.ack(f.c,e),{result:"unavailable"});
  assert.deepEqual(await f.ack(f.b,{...e,revision:3}),{result:"unavailable"});
  assert.deepEqual(await f.ack(f.b,e),{result:"removed"});
  assert.deepEqual(await f.ack(f.b,e),{result:"unavailable"});
  assert.deepEqual(await f.next(f.b),{result:"empty"});
  assert.equal((await f.enqueue(f.a,e)).result,"duplicate");
  assert.equal((await f.enqueue(f.b,f.event(2,"hug"))).result,"queued");
  assert.equal((await f.next(f.a)).signal.kind,"hug");
});
test("strict fixed payload, outsider and invalid credential rejected without queue",async t=>{
  const f=await fixture(t);
  assert.equal((await f.enqueue(f.a,{...f.event(1),note:"no"})).result,"invalid");
  assert.equal((await f.enqueue(f.a,f.event(2,"medication_status"))).result,"invalid");
  assert.equal((await f.enqueue(f.c,f.event(3))).result,"denied");
  assert.equal((await f.enqueue({token:id(8)},f.event(4))).result,"denied");
  assert.equal((await f.next({token:id(9)})).result,"denied");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_signals").get().n,0);
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_claims").get().n,0);
});
test("pause and resume purge old queued signals, old revisions do not return",async t=>{
  const f=await fixture(t);
  assert.equal((await f.enqueue(f.a,f.event(1))).result,"queued");
  const opts={registry:f.registry,token:f.b.token,pairId:f.pairId,now};
  assert.equal(await f.ledger.pauseWithCredential({...opts,paused:true}),"paused");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_signals").get().n,0);
  assert.equal((await f.enqueue(f.a,f.event(2,"love",3))).result,"paused");
  assert.equal(await f.ledger.pauseWithCredential({...opts,paused:false}),"resumed");
  assert.equal((await f.next(f.b)).result,"empty");
  assert.equal((await f.enqueue(f.a,f.event(3,"love",3))).result,"denied");
  assert.equal((await f.enqueue(f.a,f.event(4,"love",4))).result,"queued");
  assert.equal((await f.next(f.b)).signal.eventId,id(4));
});
test("disconnect deletes pending content and rejects further signals",async t=>{
  const f=await fixture(t);await f.enqueue(f.a,f.event(1));
  assert.equal(await f.ledger.revokeWithCredential({registry:f.registry,token:f.b.token,pairId:f.pairId,now}),"revoked");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_signals").get().n,0);
  assert.equal((await f.next(f.b)).result,"empty");
  assert.equal((await f.enqueue(f.a,f.event(2,"love",3))).result,"denied");
});
test("revoked sender cannot leave a retrievable signal and revoked recipient cannot poll",async t=>{
  const f=await fixture(t);await f.enqueue(f.a,f.event(1));await f.enqueue(f.b,f.event(2));
  assert.equal(await f.registry.revoke(f.a.token,now+1),true);
  assert.equal((await f.next(f.a,now+1)).result,"denied");
  assert.equal((await f.next(f.b,now+1)).result,"empty");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_signals").get().n,0);
});
test("expiry discards payload and rate limits do not queue extra messages",async t=>{
  const f=await fixture(t);
  for(let i=1;i<=limits.hour;i++)assert.equal((await f.enqueue(f.a,f.event(i))).result,"queued");
  assert.equal((await f.enqueue(f.a,f.event(100))).result,"limited");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_signals").get().n,limits.hour);
  assert.equal((await f.next(f.b,now+86400000)).result,"empty");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_signals").get().n,0);
});
test("queue insertion rollback releases claim and permits exact retry",async t=>{
  const f=await fixture(t),e=f.event(1);
  f.db.exec("CREATE TRIGGER fail_signal BEFORE INSERT ON circle_signals BEGIN SELECT RAISE(ABORT,'synthetic failure'); END");
  await assert.rejects(f.enqueue(f.a,e));
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_claims").get().n,0);
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_signals").get().n,0);
  f.db.exec("DROP TRIGGER fail_signal");
  assert.equal((await f.enqueue(f.a,e)).result,"queued");
});
test("queue survives ledger reinitialization and concurrent duplicate claim is bounded",async t=>{
  const f=await fixture(t),e=f.event(1);
  const results=await Promise.all([f.enqueue(f.a,e),f.enqueue(f.a,e)]);
  assert.deepEqual(results.map(r=>r.result).sort(),["duplicate","queued"]);
  const reopened=new CircleLedger(f.adapter);
  assert.equal((await reopened.nextSignalWithCredential({registry:f.registry,token:f.b.token,now})).signal.eventId,e.eventId);
  assert.deepEqual(Object.keys(f.db.prepare("SELECT * FROM circle_signals").get()).sort(),
    ["created_at","event_id","expires_at","kind","pair_id","queued_at","recipient","revision","sender"]);
});

test("upgrade existing fixed-signal queue without losing notes; send a heart",async t=>{
  const f=await fixture(t), e=f.event(1);
  // Recreate the legacy schema before reopening the ledger.
  const schema=f.db.prepare("SELECT sql FROM sqlite_master WHERE name='circle_signals'").get().sql;
  f.db.exec("DROP TABLE circle_signals");
  f.db.exec(schema.replace(",'heart'",""));
  assert.equal((await f.enqueue(f.a,e)).result,"queued");
  const upgraded=new CircleLedger(f.adapter);
  const received=await upgraded.nextSignalWithCredential({registry:f.registry,token:f.b.token,now});
  assert.equal(received.signal.kind,"love");
  assert.equal((await upgraded.acknowledgeSignalWithCredential({registry:f.registry,token:f.b.token,pairId:e.pairId,eventId:e.eventId,revision:e.revision,now})).result,"removed");
  const heart=f.event(2,"heart");
  assert.equal((await upgraded.enqueueWithCredential({registry:f.registry,token:f.a.token,event:heart,now})).result,"queued");
  assert.equal((await upgraded.nextSignalWithCredential({registry:f.registry,token:f.b.token,now})).signal.kind,"heart");
  assert.equal(connectionText("heart"),"❤️");
  assert.equal((await new CircleLedger(f.adapter).nextSignalWithCredential({registry:f.registry,token:f.b.token,now})).signal.kind,"heart");
});
