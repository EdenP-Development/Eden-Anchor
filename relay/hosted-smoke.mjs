// Hosted connectivity smoke. No real credential, private record, or successful enrollment.
import assert from "node:assert/strict";
const origin="https://eden-anchor-circle.playerj-d-eden.workers.dev";
const fingerprint="F0:6A:AF:A0:C9:8E:AB:AB:51:62:75:62:B0:AA:D9:F8:2F:E4:12:A9:6C:7A:7B:EE:F6:62:00:B9:90:5A:A4:A9";
async function request(path,method="GET",body,token){
  const response=await fetch(origin+path,{method,redirect:"error",signal:AbortSignal.timeout(15000),
    headers:{"accept":"application/json","content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},
    ...(body===undefined?{}:{body:JSON.stringify(body)})});
  assert.equal(response.headers.get("cache-control"),"no-store");
  return response;
}
const a=await request("/.well-known/assetlinks.json");
assert.equal(a.status,200);
assert.deepEqual(await a.json(),[{relation:["delegate_permission/common.handle_all_urls"],target:{
  namespace:"android_app",package_name:"com.edenpractical.anchor",sha256_cert_fingerprints:[fingerprint]}}]);
console.log("PASS: real HTTPS Android association");
const landing=await request("/circle/invite");
assert.equal(landing.status,200);assert.equal(landing.headers.get("referrer-policy"),"no-referrer");
assert.match(await landing.text(),/Eden Anchor/);
console.log("PASS: inert invitation landing");
for(const [path,body,token] of [
  ["/v1/operator/enrollment/approve",undefined,undefined],
  ["/v1/circle/enrollment/redeem",{code:"0".repeat(64),consent:true},undefined],
  ["/v1/circle/signals/next",{},"0".repeat(64)]
]){
  const r=await request(path,"POST",body,token);assert.equal(r.status,403);
  assert.deepEqual(await r.json(),{result:"denied"});
}
console.log("PASS: live SQLite admission and authentication reject synthetic invalid credentials");
