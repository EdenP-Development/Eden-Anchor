import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {CirclePairing} from "./circle-pairing.mjs";
import {CircleLedger} from "./circle-ledger.mjs";
import {CircleDeviceRegistry} from "./circle-device-registry.mjs";
const now=1800000000000;
async function fixture(t){
  const db=new DatabaseSync(":memory:");t.after(()=>db.close());
  const adapter={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
    transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r;}catch(e){db.exec("ROLLBACK");throw e;}}};
  const registry=new CircleDeviceRegistry(adapter),ledger=new CircleLedger(adapter),pairing=new CirclePairing(registry,ledger);
  const [a,b,c]=await Promise.all([registry.issue(now),registry.issue(now),registry.issue(now)]);
  return {db,registry,ledger,pairing,a,b,c};
}
async function join(f) {
  const invite=await f.pairing.create({token:f.a.token,now,consent:true});
  assert.equal(invite.result,"open");
  const joined=await f.pairing.join({token:f.b.token,secret:invite.secret,now,consent:true});
  assert.equal(joined.result,"joined");
  return {...invite,comparisonCode:joined.comparisonCode};
}
const confirm=(f,who,i,at=now,consent=true)=>f.pairing.confirm({token:who.token,inviteId:i.inviteId,comparisonCode:i.comparisonCode,now:at,consent});
const event=(i,n=1,revision=2)=>({pairId:i.inviteId,eventId:n.toString(16).padStart(64,"0"),kind:"love",createdAt:now,revision});
test("only mutual comparison confirmations activate a pair and allow signals",async t=>{
  const f=await fixture(t),i=await join(f);
  const status=await f.pairing.status({token:f.a.token,inviteId:i.inviteId,now});
  assert.equal(status.comparisonCode,i.comparisonCode);
  assert.equal((await f.ledger.claimWithCredential({registry:f.registry,token:f.a.token,event:event(i),now})).result,"denied");
  assert.equal((await confirm(f,f.a,i)).result,"waiting");
  assert.equal((await confirm(f,f.a,i)).result,"waiting");
  assert.equal((await confirm(f,f.b,i)).result,"active");
  assert.equal((await f.ledger.claimWithCredential({registry:f.registry,token:f.a.token,event:event(i),now})).recipientId,f.b.deviceId);
  assert.equal((await f.pairing.status({token:f.b.token,inviteId:i.inviteId,now})).result,"active");
});
test("explicit consent, private hash, one-use secret and self-pair guard",async t=>{
  const f=await fixture(t);
  assert.equal((await f.pairing.create({token:f.a.token,now,consent:false})).result,"denied");
  const i=await f.pairing.create({token:f.a.token,now,consent:true});
  assert.ok(!JSON.stringify(f.db.prepare("SELECT * FROM circle_invites").get()).includes(i.secret));
  assert.equal((await f.pairing.join({token:f.a.token,secret:i.secret,now,consent:true})).result,"denied");
  assert.equal((await f.pairing.join({token:f.b.token,secret:i.secret,now,consent:false})).result,"denied");
  assert.equal((await f.pairing.join({token:f.b.token,secret:i.secret,now,consent:true})).result,"joined");
  assert.equal((await f.pairing.join({token:f.c.token,secret:i.secret,now,consent:true})).result,"denied");
  assert.equal(f.db.prepare("SELECT secret_hash FROM circle_invites").get().secret_hash,null);
});
test("wrong comparison code, outsider, and refusal cannot activate",async t=>{
  const f=await fixture(t),i=await join(f);
  assert.equal((await f.pairing.status({token:f.c.token,inviteId:i.inviteId,now})).result,"denied");
  assert.equal((await confirm(f,f.c,i)).result,"denied");
  const wrong=i.comparisonCode==="00000000"?"11111111":"00000000";
  assert.equal((await confirm(f,f.a,{...i,comparisonCode:wrong})).result,"denied");
  assert.equal((await confirm(f,f.b,i,now,false)).result,"denied");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_pairs").get().n,0);
});
test("expired or cancelled invitation cannot activate",async t=>{
  const f=await fixture(t),i=await join(f);
  assert.equal((await confirm(f,f.a,i,i.expiresAt)).result,"denied");
  const j=await join(f);
  assert.equal((await f.pairing.cancel({token:f.b.token,inviteId:j.inviteId,now})).result,"cancelled");
  assert.equal((await confirm(f,f.a,j)).result,"denied");
});
test("revoked joining device prevents final activation",async t=>{
  const f=await fixture(t),i=await join(f);
  assert.equal((await confirm(f,f.b,i)).result,"waiting");
  await f.registry.revoke(f.b.token,now+1);
  assert.equal((await confirm(f,f.a,i,now+1)).result,"denied");
  assert.equal(f.db.prepare("SELECT COUNT(*) AS n FROM circle_pairs").get().n,0);
});
test("authenticated pause and disconnect are member-only and invalidate prior revisions",async t=>{
  const f=await fixture(t),i=await join(f);await confirm(f,f.b,i);await confirm(f,f.a,i);
  const opts={registry:f.registry,pairId:i.inviteId,now};
  assert.equal(await f.ledger.pauseWithCredential({...opts,token:f.c.token,paused:true}),"denied");
  assert.equal(await f.ledger.pauseWithCredential({...opts,token:f.b.token,paused:true}),"paused");
  assert.equal((await f.ledger.claimWithCredential({registry:f.registry,token:f.a.token,event:event(i,1,3),now})).result,"paused");
  assert.equal(await f.ledger.revokeWithCredential({...opts,token:f.c.token}),"denied");
  assert.equal(await f.ledger.revokeWithCredential({...opts,token:f.a.token}),"revoked");
  assert.equal((await f.pairing.status({token:f.b.token,inviteId:i.inviteId,now})).result,"closed");
});
test("outstanding invitation limit and concurrent join prevent abuse",async t=>{
  const f=await fixture(t);
  const a=await f.pairing.create({token:f.a.token,now,consent:true});
  const results=await Promise.all([f.b,f.c].map(who=>f.pairing.join({token:who.token,secret:a.secret,now,consent:true})));
  assert.equal(results.filter(x=>x.result==="joined").length,1);
  await f.pairing.create({token:f.a.token,now,consent:true});
  await f.pairing.create({token:f.a.token,now,consent:true});
  assert.equal((await f.pairing.create({token:f.a.token,now,consent:true})).result,"limited");
});
test("atomic confirmation rolls back if pair insert fails",async t=>{
  const f=await fixture(t),i=await join(f);await confirm(f,f.a,i);
  f.db.exec("CREATE TRIGGER fixture_failure BEFORE INSERT ON circle_pairs BEGIN SELECT RAISE(ABORT,'fixture'); END");
  await assert.rejects(confirm(f,f.b,i));
  assert.equal((await f.pairing.status({token:f.b.token,inviteId:i.inviteId,now})).confirmed,false);
  f.db.exec("DROP TRIGGER fixture_failure");
  assert.equal((await confirm(f,f.b,i)).result,"active");
});


test("web proof is prepared before invite consumption, and a lost commit response recovers only that browser",async t=>{
  const f=await fixture(t),link=await f.pairing.create({token:f.a.token,now,consent:true,link:true});
  const opts={inviteId:link.inviteId,secret:link.secret,now,consent:true};
  const count=()=>f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n;
  assert.equal((await f.pairing.prepareWebInvite({...opts,consent:false})).result,"denied");
  const pending=await f.pairing.prepareWebInvite(opts);
  assert.equal(pending.result,"prepared");assert.equal(pending.expiresAt,now+300000);
  assert.match(pending.proof,/^[a-f0-9]{64}$/);
  assert.equal(count(),3);
  assert.ok(!JSON.stringify(f.db.prepare("SELECT * FROM circle_web_pending").get()).includes(pending.proof));
  const second=await f.pairing.prepareWebInvite(opts);
  const recovery={inviteId:link.inviteId,proof:pending.proof,now:now+1};
  assert.equal((await f.pairing.recoverWebInvite(recovery)).result,"denied");
  assert.equal((await f.pairing.commitWebInvite({...opts,proof:f.b.token})).result,"denied");
  assert.equal((await f.pairing.commitWebInvite({...opts,proof:pending.proof,consent:false})).result,"denied");
  assert.equal((await f.pairing.commitWebInvite({...opts,proof:pending.proof,secret:second.proof})).result,"denied");
  assert.equal(count(),3);
  // Simulate losing the response after commit and reconstructing server objects.
  const result=await f.pairing.commitWebInvite({...opts,proof:pending.proof});
  assert.deepEqual(result,{result:"connected",expiresAt:now+90*86400000});
  const newRegistry=new CircleDeviceRegistry(f.registry.db),newLedger=new CircleLedger(f.registry.db);
  const reopened=new CirclePairing(newRegistry,newLedger);
  assert.deepEqual(await reopened.recoverWebInvite(recovery),result);
  assert.equal((await reopened.recoverWebInvite({...recovery,proof:second.proof})).result,"denied");
  assert.equal((await reopened.recoverWebInvite({...recovery,proof:link.secret})).result,"denied");
  assert.equal((await reopened.commitWebInvite({...opts,proof:second.proof})).result,"denied");
  assert.equal((await reopened.commitWebInvite({...opts,proof:pending.proof})).result,"denied");
  assert.equal(count(),4);
  assert.equal((await reopened.recoverWebInvite({...recovery,now:pending.expiresAt})).result,"denied");
  assert.equal(await f.ledger.revokeWithCredential({registry:f.registry,token:f.a.token,pairId:link.inviteId,now:now+2}),"revoked");
  assert.equal((await reopened.recoverWebInvite({...recovery,now:now+3})).result,"denied");
});

test("web invite proof commit is atomic with installation; concurrent proofs cannot both enroll",async t=>{
  const f=await fixture(t),link=await f.pairing.create({token:f.a.token,now,consent:true,link:true});
  const opts={inviteId:link.inviteId,secret:link.secret,now,consent:true};
  const a=await f.pairing.prepareWebInvite(opts),b=await f.pairing.prepareWebInvite(opts);
  f.db.exec("CREATE TRIGGER fail_web BEFORE INSERT ON circle_devices BEGIN SELECT RAISE(ABORT,'fixture'); END");
  await assert.rejects(f.pairing.commitWebInvite({...opts,proof:a.proof}));
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,0);
  assert.equal(f.db.prepare("SELECT SUM(used) n FROM circle_web_pending").get().n,0);
  assert.equal(f.db.prepare("SELECT state FROM circle_invites").get().state,"open");
  f.db.exec("DROP TRIGGER fail_web");
  const results=await Promise.all([a,b].map(p=>f.pairing.commitWebInvite({...opts,proof:p.proof})));
  assert.equal(results.filter(r=>r.result==="connected").length,1);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,4);
  assert.equal(f.db.prepare("SELECT SUM(used) n FROM circle_web_pending").get().n,1);
});

test("web proof rejects wrong invite, expired proof, cancelled invite, and bounds outstanding preparation",async t=>{
  const f=await fixture(t);
  const i=await f.pairing.create({token:f.a.token,now,consent:true,link:true});
  const j=await f.pairing.create({token:f.a.token,now,consent:true,link:true});
  const opts={inviteId:i.inviteId,secret:i.secret,now,consent:true};
  const first=await f.pairing.prepareWebInvite(opts);
  for(let n=0;n<3;n++)assert.equal((await f.pairing.prepareWebInvite(opts)).result,"prepared");
  assert.equal((await f.pairing.prepareWebInvite(opts)).result,"limited");
  assert.equal((await f.pairing.commitWebInvite({...opts,inviteId:j.inviteId,secret:j.secret,proof:first.proof})).result,"denied");
  assert.equal((await f.pairing.commitWebInvite({...opts,proof:first.proof,now:first.expiresAt})).result,"denied");
  const updated=await f.pairing.prepareWebInvite({...opts,now:first.expiresAt});
  assert.equal(updated.result,"prepared");
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_web_pending").get().n,1);
  await f.pairing.cancel({token:f.a.token,inviteId:i.inviteId,now:first.expiresAt});
  assert.equal((await f.pairing.commitWebInvite({...opts,proof:updated.proof,now:first.expiresAt})).result,"denied");
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,3);
});

test("web recovery enrollment shares native active-device admission cap without consuming rejected invite",async t=>{
  const f=await fixture(t),i=await f.pairing.create({token:f.a.token,now,consent:true,link:true});
  const opts={inviteId:i.inviteId,secret:i.secret,now,consent:true};
  const pending=await f.pairing.prepareWebInvite(opts);
  const others=await Promise.all(Array.from({length:13},()=>f.registry.issue(now)));
  assert.equal((await f.pairing.commitWebInvite({...opts,proof:pending.proof})).result,"unavailable");
  assert.equal(f.db.prepare("SELECT state FROM circle_invites").get().state,"open");
  assert.equal(f.db.prepare("SELECT used FROM circle_web_pending").get().used,0);
  assert.equal(await f.registry.revoke(others[0].token,now),true);
  assert.equal((await f.pairing.commitWebInvite({...opts,proof:pending.proof})).result,"connected");
});

test("friend code and full link are alternate credentials for the same one-use request",async t=>{
  const f=await fixture(t);
  const i=await f.pairing.create({token:f.a.token,now,consent:true,link:true,friendCode:true});
  assert.equal(i.result,"open");
  assert.match(i.friendCode,/^[0-9A-HJKMNP-TV-Z]{10}$/);
  assert.equal(i.friendCode.length,10);
  assert.ok(!JSON.stringify(f.db.prepare("SELECT * FROM circle_friend_codes").get()).includes(i.friendCode));
  assert.equal((await f.pairing.acceptCode({token:f.a.token,friendCode:i.friendCode,now,consent:true})).result,"denied");
  assert.equal((await f.pairing.acceptCode({token:f.b.token,friendCode:i.friendCode,now,consent:false})).result,"denied");
  assert.equal((await f.pairing.acceptCode({token:f.b.token,friendCode:i.friendCode,now,consent:true})).result,"active");
  assert.equal((await f.pairing.acceptLink({token:f.c.token,inviteId:i.inviteId,secret:i.secret,now,consent:true})).result,"denied");
  assert.equal((await f.pairing.acceptCode({token:f.c.token,friendCode:i.friendCode,now,consent:true})).result,"denied");
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_friend_codes").get().n,0);
});
test("link acceptance, cancellation, expiry and inactive creator invalidate friend codes",async t=>{
  const f=await fixture(t);
  const create=()=>f.pairing.create({token:f.a.token,now,consent:true,link:true,friendCode:true});
  const accept=(i,at=now)=>f.pairing.acceptCode({token:f.c.token,friendCode:i.friendCode,now:at,consent:true});
  const i=await create();
  assert.equal((await f.pairing.acceptLink({token:f.b.token,inviteId:i.inviteId,secret:i.secret,now,consent:true})).result,"active");
  assert.equal((await accept(i)).result,"denied");
  const cancelled=await create();
  assert.equal((await f.pairing.cancel({token:f.a.token,inviteId:cancelled.inviteId,now})).result,"cancelled");
  assert.equal((await accept(cancelled)).result,"denied");
  const expired=await create();
  assert.equal((await accept(expired,expired.expiresAt)).result,"denied");
  const revoked=await create();
  f.db.prepare("UPDATE circle_devices SET revoked=1 WHERE id=?").run(f.a.deviceId);
  assert.equal((await accept(revoked)).result,"denied");
});
test("concurrent new recipient code and link claims yield only one connection",async t=>{
  const f=await fixture(t);
  const i=await f.pairing.create({token:f.a.token,now,consent:true,link:true,friendCode:true});
  const results=await Promise.all([
    f.pairing.acceptCode({friendCode:i.friendCode,now,consent:true,newInstall:true}),
    f.pairing.acceptLink({inviteId:i.inviteId,secret:i.secret,now,consent:true,newInstall:true})
  ]);
  assert.equal(results.filter(x=>x.result==="linked").length,1);
  assert.equal(results.filter(x=>x.result==="denied").length,1);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_pairs").get().n,1);
  assert.equal(f.db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,4);
});
