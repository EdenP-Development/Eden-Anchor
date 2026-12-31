// Hosted connectivity smoke. No real credential, private record, or successful enrollment.
import assert from "node:assert/strict";
import {WEB_ASSETS} from "./circle-web-assets.generated.mjs";
import {ICON192,ICON512} from "./circle-web-icons.mjs";
const origin="https://eden-anchor-circle.playerj-d-eden.workers.dev";
const fingerprint="F0:6A:AF:A0:C9:8E:AB:AB:51:62:75:62:B0:AA:D9:F8:2F:E4:12:A9:6C:7A:7B:EE:F6:62:00:B9:90:5A:A4:A9";
async function request(path,method="GET",body,token,extraHeaders={}){
  const response=await fetch(origin+path,{method,redirect:"error",signal:AbortSignal.timeout(15000),
    headers:{"accept":"application/json","content-type":"application/json",...(token?{authorization:"Bearer "+token}:{}),...extraHeaders},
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


if(process.argv.includes('--web-off')){
// WEB05E: roll out the runtime first while browser access remains explicitly off.
// These requests contain no real link, token, account or message. All must be
// denied before any browser admission or cookie issuance.
const setup=await request("/circle/setup");
assert.equal(setup.status,200);
assert.equal(setup.headers.get("referrer-policy"),"no-referrer");
assert.match(await setup.text(),/Open this link on your phone with Eden Anchor installed/);
const inviteAgain=await request("/circle/invite");
assert.equal(inviteAgain.status,200);
assert.match(await inviteAgain.text(),/Open this link on your phone with Eden Anchor installed/);
for(const path of [
  "/circle/web","/circle/web/manifest.webmanifest","/circle/web/icon-192.png","/circle/web/icon-512.png",
  "/circle/web/circle-web-shell.css","/circle/web/circle-web-shell.mjs",
  "/circle/web/circle-web-shell-client.mjs","/circle/web/circle-web-client.mjs",
  "/circle/web/circle-web-inbox.mjs"
]){
  const response=await request(path);
  assert.equal(response.status,404,path);
  assert.equal(response.headers.get("set-cookie"),null);
  assert.deepEqual(await response.json(),{result:"unavailable"});
}
for(const path of ["/v1/web/prepare","/v1/web/accept","/v1/web/recover","/v1/web/status","/v1/web/send","/v1/web/peek","/v1/web/ack","/v1/web/pause","/v1/web/disconnect","/v1/web/forget"]){
  const response=await request(path,"POST",{});
  assert.equal(response.status,404,path);
  assert.equal(response.headers.get("set-cookie"),null);
  assert.deepEqual(await response.json(),{result:"unavailable"});
}
console.log("PASS: installed Android fallbacks and all browser assets/routes denied without cookies");

}else{

// WEB05F: compare live static bytes to the exact committed package, then prove
// unauthenticated and cross-origin access are denied. No actual invite or account.
const setup=await request("/circle/setup");
assert.equal(setup.status,200);
assert.match(await setup.text(),/Open this link on your phone with Eden Anchor installed/);
const headers={"referrer-policy":"no-referrer","x-content-type-options":"nosniff","cross-origin-resource-policy":"same-origin"};
const checkPublic=async (path,mime,expected)=>{
  const r=await request(path);
  assert.equal(r.status,200,path);
  assert.equal(r.headers.get("set-cookie"),null,path);
  assert.equal(r.headers.get("content-type"),mime,path);
  for(const [key,value] of Object.entries(headers))assert.equal(r.headers.get(key),value,path);
  assert.match(r.headers.get("content-security-policy"),/frame-ancestors 'none'/);
  assert.match(r.headers.get("content-security-policy"),/connect-src 'self'/);
  assert.deepEqual(Buffer.from(await r.arrayBuffer()),expected,path);
};
for(const [path,a] of Object.entries(WEB_ASSETS))await checkPublic(path,a.mime,Buffer.from(a.body));
await checkPublic("/circle/invite",WEB_ASSETS["/circle/web"].mime,Buffer.from(WEB_ASSETS["/circle/web"].body));
await checkPublic("/circle/web/icon-192.png","image/png",Buffer.from(ICON192,"base64"));
await checkPublic("/circle/web/icon-512.png","image/png",Buffer.from(ICON512,"base64"));
console.log("PASS: exact live browser shell, manifest, scripts, icons and security headers");
const same={"origin":origin,"sec-fetch-site":"same-origin"};
for(const [path,method,body,extra,status,result] of [
  ["/v1/web/status","POST",{},same,401,"not_connected"],
  ["/v1/web/peek","POST",{},same,401,"not_connected"],
  ["/v1/web/send","POST",{},same,401,"not_connected"],
  ["/v1/web/disconnect","POST",{},same,401,"not_connected"],
  ["/v1/web/prepare","POST",{},same,400,"invalid"],
  ["/v1/web/recover","POST",{},same,409,"not_prepared"],
  ["/v1/web/status","POST",{},{"origin":"https://example.invalid","sec-fetch-site":"cross-site"},403,"denied"],
  ["/v1/web/status","POST",{},{},403,"denied"],
  ["/v1/web/status","GET",undefined,{},404,"unavailable"],
  ["/circle/web/unknown.js","GET",undefined,{},404,"unavailable"],
  ["/circle/web?unexpected=1","GET",undefined,{},404,"unavailable"]
]){
  const r=await request(path,method,body,undefined,extra);
  assert.equal(r.status,status,path);assert.equal(r.headers.get("set-cookie"),null,path);
  assert.equal(r.headers.get("access-control-allow-origin"),null,path);
  assert.deepEqual(await r.json(),{result},path);
}
console.log("PASS: browser requests without a valid session, cross-origin requests, unknown assets and query strings rejected");

}
