import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {createHash} from "node:crypto";
import {CircleDeviceRegistry,credentialLifetimeMs} from "./circle-device-registry.mjs";
import {CircleLedger} from "./circle-ledger.mjs";
const now=1800000000000;
function fixture(t){
  const db=new DatabaseSync(":memory:");
  t.after(()=>db.close());
  const adapter={
    run:(sql,...args)=>db.prepare(sql).run(...args),
    get:(sql,...args)=>db.prepare(sql).get(...args),
    transaction(fn){
      db.exec("BEGIN IMMEDIATE");
      try{const result=fn();db.exec("COMMIT");return result;}
      catch(e){db.exec("ROLLBACK");throw e;}
    }
  };
  return {db,adapter,registry:new CircleDeviceRegistry(adapter)};
}
test("approved internal issuance creates unique opaque device identities and stores only credential hash",async t=>{
  const {db,registry}=fixture(t);
  const a=await registry.issue(now),b=await registry.issue(now);
  assert.match(a.token,/^[0-9a-f]{64}$/);
  assert.match(a.deviceId,/^[0-9a-f]{64}$/);
  assert.notEqual(a.deviceId,b.deviceId);
  assert.notEqual(a.token,b.token);
  const row=db.prepare("SELECT * FROM circle_devices WHERE id=?").get(a.deviceId);
  assert.equal(row.token_hash,createHash("sha256").update(a.token).digest("hex"));
  assert.ok(!JSON.stringify(row).includes(a.token));
  assert.deepEqual(await registry.withCredential(a.token,now,p=>p),
    {deviceId:a.deviceId,generation:1,expiresAt:now+credentialLifetimeMs});
});
test("wrong or malformed tokens never call the authenticated operation",async t=>{
  const {registry}=fixture(t);const a=await registry.issue(now);
  for(const bad of ["",a.deviceId,"x".repeat(64),"a".repeat(65),null,{"token":a.token},"f".repeat(64)]){
    assert.equal(await registry.withCredential(bad,now,()=>assert.fail("unauthenticated")),null);
  }
});
test("rotation preserves install identity and invalidates old proof",async t=>{
  const {registry}=fixture(t);
  const a=await registry.issue(now),b=await registry.rotate(a.token,now+1);
  assert.equal(b.deviceId,a.deviceId);
  assert.equal(b.generation,2);
  assert.notEqual(b.token,a.token);
  assert.equal(await registry.withCredential(a.token,now+1,()=>true),null);
  assert.equal(await registry.rotate(a.token,now+1),null);
  assert.equal(await registry.revoke(a.token,now+1),false);
  assert.equal(await registry.withCredential(b.token,now+1,p=>p.generation),2);
});
test("revocation survives registry reconstruction and prevents rotation",async t=>{
  const {registry,adapter}=fixture(t);
  const a=await registry.issue(now),b=await registry.issue(now);
  assert.equal(await registry.revoke(a.token,now+1),true);
  const recreated=new CircleDeviceRegistry(adapter);
  assert.equal(await recreated.withCredential(a.token,now+1,()=>true),null);
  assert.equal(await recreated.rotate(a.token,now+1),null);
  assert.equal(await recreated.withCredential(b.token,now+1,p=>p.deviceId),b.deviceId);
});
test("expiry and backward clock fail closed",async t=>{
  const {registry}=fixture(t);
  const a=await registry.issue(now);
  assert.equal(await registry.withCredential(a.token,now-1,()=>true),null);
  assert.equal(await registry.withCredential(a.token,a.expiresAt-1,()=>true),true);
  assert.equal(await registry.withCredential(a.token,a.expiresAt,()=>true),null);
  assert.equal(await registry.rotate(a.token,a.expiresAt),null);
});
test("operation failure rolls back transaction rather than authorizing stale work",async t=>{
  const {db,registry}=fixture(t);
  const a=await registry.issue(now);
  await assert.rejects(registry.withCredential(a.token,now,()=>{
    db.prepare("UPDATE circle_devices SET revoked=1 WHERE id=?").run(a.deviceId);
    throw new Error("fixture failure");
  }));
  assert.equal(await registry.withCredential(a.token,now,p=>p.deviceId),a.deviceId);
  await assert.rejects(registry.withCredential(a.token,now,()=>Promise.resolve(true)),/synchronous/);
});
test("concurrent rotations invalidate the same token exactly once",async t=>{
  const {registry}=fixture(t);const a=await registry.issue(now);
  const results=await Promise.all([registry.rotate(a.token,now+1),registry.rotate(a.token,now+1)]);
  assert.equal(results.filter(Boolean).length,1);
  const winner=results.find(Boolean);
  assert.equal(await registry.withCredential(winner.token,now+1,p=>p.generation),2);
});

test("signal claim uses authenticated sender and active recipient within same database transaction",async t=>{
  const {registry,adapter,db}=fixture(t);
  const ledger=new CircleLedger(adapter);
  const a=await registry.issue(now),b=await registry.issue(now),outsider=await registry.issue(now);
  const pairId="d".repeat(64);
  assert.equal(ledger.propose({pairId,inviter:a.deviceId,invitee:b.deviceId,now}),"pending");
  assert.equal(ledger.accept({pairId,actor:b.deviceId,now}),"accepted");
  const event=n=>({pairId,eventId:n.toString(16).padStart(64,"0"),kind:"love",revision:2,createdAt:now});
  assert.equal((await ledger.claimWithCredential({registry,token:outsider.token,event:event(1),now})).result,"denied");
  assert.equal((await ledger.claimWithCredential({registry,token:a.token,event:{...event(1),senderId:b.deviceId},now})).result,"invalid");
  assert.equal((await ledger.claimWithCredential({registry,token:a.token,event:event(1),now})).recipientId,b.deviceId);
  assert.equal((await ledger.claimWithCredential({registry,token:b.token,event:event(1),now})).result,"duplicate");
  const rotated=await registry.rotate(a.token,now+1);
  assert.equal((await ledger.claimWithCredential({registry,token:a.token,event:event(2),now:now+1})).result,"denied");
  assert.equal((await ledger.claimWithCredential({registry,token:rotated.token,event:event(2),now:now+1})).result,"claimed");
  assert.equal(await registry.revoke(b.token,now+2),true);
  assert.equal((await ledger.claimWithCredential({registry,token:rotated.token,event:event(3),now:now+2})).result,"denied");
  assert.equal((await ledger.claimWithCredential({registry,token:b.token,event:event(3),now:now+2})).result,"denied");
  assert.equal(db.prepare("SELECT COUNT(*) AS n FROM circle_claims").get().n,2);
});
