import test from "node:test";
import assert from "node:assert/strict";
import {DatabaseSync} from "node:sqlite";
import {mkdtempSync,rmSync} from "node:fs";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {CircleLedger,limits} from "./circle-ledger.mjs";
const a="a".repeat(64),b="b".repeat(64),outside="c".repeat(64),pairId="d".repeat(64);
const now=1800000000000;
const id=n=>n.toString(16).padStart(64,"0");
function adapt(db) {
  return {
    run:(sql,...args)=>db.prepare(sql).run(...args),
    get:(sql,...args)=>db.prepare(sql).get(...args),
    transaction(fn) {
      db.exec("BEGIN IMMEDIATE");
      try { const out=fn();db.exec("COMMIT");return out; }
      catch(e){db.exec("ROLLBACK");throw e;}
    }
  };
}
function fixture(t) {
  const db=new DatabaseSync(":memory:");
  t.after(()=>db.close());
  const adapter=adapt(db);
  const ledger=new CircleLedger(adapter);
  return {ledger,adapter,db};
}
function invite(ledger) {
  assert.equal(ledger.propose({pairId,inviter:a,invitee:b,now}),"pending");
}
function activate(ledger) {
  invite(ledger);
  assert.equal(ledger.accept({pairId,actor:b,now}),"accepted");
}
const event=(n,revision=2,createdAt=now)=>({pairId,eventId:id(n),kind:"love",revision,createdAt});
test("a pending invitation requires acceptance by the intended distinct person",t=>{
  const {ledger}=fixture(t);
  assert.equal(ledger.propose({pairId,inviter:a,invitee:a,now}),"invalid");
  invite(ledger);
  assert.equal(ledger.claim({actor:a,event:event(1,1),now}).result,"denied");
  assert.equal(ledger.accept({pairId,actor:a,now}),"denied");
  assert.equal(ledger.accept({pairId,actor:outside,now}),"denied");
  assert.equal(ledger.accept({pairId,actor:b,now}),"accepted");
  assert.equal(ledger.claim({actor:a,event:event(1),now}).recipientId,b);
  assert.equal(ledger.claim({actor:b,event:event(2),now}).recipientId,a);
  assert.equal(ledger.claim({actor:outside,event:event(3),now}).result,"denied");
});
test("expired invitations and duplicate pair IDs or reversed members do not activate",t=>{
  const {ledger}=fixture(t);
  invite(ledger);
  assert.equal(ledger.accept({pairId,actor:b,now:now+limits.inviteMs}),"denied");
  assert.equal(ledger.propose({pairId:id(99),inviter:b,invitee:a,now}),"unavailable");
  assert.equal(ledger.propose({pairId,inviter:a,invitee:outside,now}),"unavailable");
});
test("pause, resume and revoke invalidate old grants; only members may change them",t=>{
  const {ledger}=fixture(t);activate(ledger);
  assert.equal(ledger.setPaused({pairId,actor:outside,paused:true}),"denied");
  assert.equal(ledger.setPaused({pairId,actor:b,paused:true}),"paused");
  assert.equal(ledger.claim({actor:a,event:event(1),now}).result,"denied");
  assert.equal(ledger.claim({actor:a,event:event(2,3),now}).result,"paused");
  assert.equal(ledger.claim({actor:b,event:event(3,3),now}).recipientId,a);
  assert.equal(ledger.setPaused({pairId,actor:b,paused:false}),"resumed");
  assert.equal(ledger.claim({actor:a,event:event(4,3),now}).result,"denied");
  assert.equal(ledger.claim({actor:a,event:event(5,4),now}).result,"claimed");
  assert.equal(ledger.revoke({pairId,actor:outside}),"denied");
  assert.equal(ledger.revoke({pairId,actor:a}),"revoked");
  assert.equal(ledger.claim({actor:b,event:event(6,5),now}).result,"denied");
  assert.equal(ledger.accept({pairId,actor:b,now}),"denied");
});
test("claims are durable, idempotent across ledger reconstruction and pair-wide",t=>{
  const {ledger,adapter,db}=fixture(t);activate(ledger);
  assert.equal(ledger.claim({actor:a,event:event(1),now}).result,"claimed");
  const recreated=new CircleLedger(adapter);
  assert.equal(recreated.claim({actor:a,event:event(1),now}).result,"duplicate");
  assert.equal(recreated.claim({actor:b,event:event(1),now}).result,"duplicate");
  const row=db.prepare("SELECT * FROM circle_claims").get();
  assert.deepEqual(Object.keys(row).sort(),["at","event_id","pair_id","sender"]);
  assert.equal(row.sender,a);
});
test("rolling limits apply independently per sender, with no claim for denied traffic",t=>{
  const {ledger}=fixture(t);activate(ledger);
  for(let i=1;i<=limits.hour;i++)assert.equal(ledger.claim({actor:a,event:event(i),now}).result,"claimed");
  assert.equal(ledger.claim({actor:a,event:event(100),now}).result,"limited");
  assert.equal(ledger.claim({actor:b,event:event(101),now}).result,"claimed");
  for(let hour=1;hour<=2;hour++)for(let i=0;i<limits.hour;i++){
    const at=now+hour*3600000;
    assert.equal(ledger.claim({actor:a,event:event(200+hour*30+i,2,at),now:at}).result,"claimed");
  }
  const at=now+3*3600000;
  assert.equal(ledger.claim({actor:a,event:event(999,2,at),now:at}).result,"limited");
});
test("strict event policy and expiry run before inserting any claim",t=>{
  const {ledger,db}=fixture(t);activate(ledger);
  assert.equal(ledger.claim({actor:a,event:{...event(1),note:"fixture"},now}).result,"invalid");
  assert.equal(ledger.claim({actor:a,event:event(2,2,now-86400000),now}).result,"expired");
  assert.equal(db.prepare("SELECT COUNT(*) AS n FROM circle_claims").get().n,0);
});
test("claim transaction rolls back if insertion fails, allowing a safe later claim",t=>{
  const {ledger,db}=fixture(t);activate(ledger);
  db.exec("CREATE TRIGGER fixture_fail BEFORE INSERT ON circle_claims BEGIN SELECT RAISE(ABORT,'fixture'); END");
  assert.throws(()=>ledger.claim({actor:a,event:event(1),now}));
  assert.equal(db.prepare("SELECT COUNT(*) AS n FROM circle_claims").get().n,0);
  db.exec("DROP TRIGGER fixture_fail");
  assert.equal(ledger.claim({actor:a,event:event(1),now}).result,"claimed");
});

test("accepted state, replay claim and revocation survive disk close and reopen",t=>{
  const dir=mkdtempSync(join(tmpdir(),"anchor-circle-fixture-"));
  t.after(()=>rmSync(dir,{recursive:true,force:true}));
  const path=join(dir,"ledger.sqlite");
  let db=new DatabaseSync(path);
  try {
    const ledger=new CircleLedger(adapt(db));activate(ledger);
    assert.equal(ledger.claim({actor:a,event:event(1),now}).result,"claimed");
  } finally {db.close();}
  db=new DatabaseSync(path);
  try {
    const recovered=new CircleLedger(adapt(db));
    assert.equal(recovered.claim({actor:a,event:event(1),now}).result,"duplicate");
    assert.equal(recovered.revoke({pairId,actor:b}),"revoked");
  } finally {db.close();}
  db=new DatabaseSync(path);
  try {
    assert.equal(new CircleLedger(adapt(db)).claim({actor:a,event:event(2,3),now}).result,"denied");
  } finally {db.close();}
});
test("cleanup expires old claims but stale event timestamps remain rejected",t=>{
  const {ledger,db}=fixture(t);activate(ledger);
  assert.equal(ledger.claim({actor:a,event:event(1),now}).result,"claimed");
  const later=now+limits.retentionMs+1;
  assert.equal(ledger.claim({actor:a,event:event(2,2,later),now:later}).result,"claimed");
  assert.equal(ledger.claim({actor:a,event:event(1),now:later}).result,"expired");
  assert.equal(db.prepare("SELECT COUNT(*) AS n FROM circle_claims").get().n,1);
});
