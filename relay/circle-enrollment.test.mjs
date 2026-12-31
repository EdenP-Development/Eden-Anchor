import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {createHash} from "node:crypto";
import {CircleDeviceRegistry,enrollmentLimits} from "./circle-device-registry.mjs";
import {CircleLedger} from "./circle-ledger.mjs";
import {CirclePairing} from "./circle-pairing.mjs";

const now=1800000000000;
function fixture(t){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
  const registry=new CircleDeviceRegistry(adapter);
  return {db,adapter,registry,approve:(at=now)=>registry.approveEnrollment(at),
    redeem:(grant,at=now,consent=true)=>registry.redeemEnrollment({code:grant.code,consent,now:at}),
    count:()=>Number(db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n)};
}
test("explicit approval creates hash-only one-use enrollment, then authenticated install",async t=>{
  const f=fixture(t),g=await f.approve();
  assert.equal(g.result,"approved");assert.match(g.code,/^[a-f0-9]{64}$/);
  const row=f.db.prepare("SELECT * FROM circle_enrollment WHERE id=?").get(g.grantId);
  assert.equal(row.code_hash,createHash("sha256").update(g.code).digest("hex"));
  assert.ok(!JSON.stringify(row).includes(g.code));
  assert.equal(f.count(),0);
  assert.deepEqual(await f.redeem(g,now,false),{result:"denied"});
  assert.deepEqual(await f.redeem({code:g.grantId}),{result:"denied"});
  const d=await f.redeem(g);
  assert.equal(d.result,"enrolled");assert.equal(f.count(),1);
  assert.equal(await f.registry.withCredential(d.token,now,p=>p.deviceId),d.deviceId);
  assert.equal(f.db.prepare("SELECT code_hash FROM circle_enrollment WHERE id=?").get(g.grantId).code_hash,null);
  assert.deepEqual(await f.redeem(g),{result:"denied"});assert.equal(f.count(),1);
});
test("cancelled, expired, future and malformed grants fail closed",async t=>{
  const f=fixture(t),g=await f.approve(),h=await f.approve();
  assert.deepEqual(f.registry.cancelEnrollment(g.grantId,now),{result:"cancelled"});
  assert.deepEqual(await f.redeem(g),{result:"denied"});
  assert.deepEqual(await f.redeem(h,now-1),{result:"denied"});
  assert.deepEqual(await f.redeem(h,h.expiresAt),{result:"denied"});
  assert.deepEqual(await f.redeem({code:"invalid"}),{result:"denied"});
  assert.equal(f.count(),0);
});
test("concurrent redemption of one approval creates exactly one installation",async t=>{
  const f=fixture(t),g=await f.approve();
  const outcomes=await Promise.all([f.redeem(g),f.redeem(g),f.redeem(g)]);
  assert.equal(outcomes.filter(x=>x.result==="enrolled").length,1);
  assert.equal(f.count(),1);
});
test("grant use and credential insertion roll back together",async t=>{
  const f=fixture(t),g=await f.approve();
  f.db.exec("CREATE TRIGGER deny_consume BEFORE UPDATE ON circle_enrollment BEGIN SELECT RAISE(ABORT,'synthetic'); END");
  await assert.rejects(f.redeem(g));assert.equal(f.count(),0);
  f.db.exec("DROP TRIGGER deny_consume");
  assert.equal((await f.redeem(g)).result,"enrolled");
});
test("bounded outstanding and daily approvals, cancelled grants still count",async t=>{
  const f=fixture(t),grants=[];
  for(let i=0;i<enrollmentLimits.open;i++)grants.push(await f.approve());
  assert.deepEqual(await f.approve(),{result:"limited"});
  for(const g of grants)f.registry.cancelEnrollment(g.grantId,now);
  for(let i=enrollmentLimits.open;i<enrollmentLimits.daily;i++){
    const g=await f.approve();assert.equal(g.result,"approved");f.registry.cancelEnrollment(g.grantId,now);
  }
  assert.deepEqual(await f.approve(),{result:"limited"});
  assert.equal((await f.approve(now+86400000)).result,"approved");
});
test("active-install cap is atomic; revocation frees a slot",async t=>{
  const f=fixture(t),devices=[];
  for(let i=0;i<enrollmentLimits.activeDevices;i++)devices.push(await f.registry.issue(now));
  const g=await f.approve();assert.deepEqual(await f.redeem(g),{result:"unavailable"});
  await f.registry.revoke(devices[0].token,now);
  assert.equal((await f.redeem(g)).result,"enrolled");
});
test("enrollment does not establish a personal connection; both must confirm separately",async t=>{
  const f=fixture(t),a=await f.redeem(await f.approve()),b=await f.redeem(await f.approve());
  const ledger=new CircleLedger(f.adapter),pairing=new CirclePairing(f.registry,ledger);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,0);
  const invitation=await pairing.create({token:a.token,now,consent:true});
  const joined=await pairing.join({token:b.token,now,secret:invitation.secret,consent:true});
  const confirm={inviteId:invitation.inviteId,comparisonCode:joined.comparisonCode,now,consent:true};
  assert.equal((await pairing.confirm({...confirm,token:a.token})).result,"waiting");
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,0);
  assert.equal((await pairing.confirm({...confirm,token:b.token})).result,"active");
});
