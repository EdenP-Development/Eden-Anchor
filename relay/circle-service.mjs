// Private single-circle service composition. No public/global directory or health data.
import {privateOrigin} from "./circle-origin.mjs";
export {privateOrigin} from "./circle-origin.mjs";
import {serveCircleWebAsset} from "./circle-web-assets.mjs";
import {makeCircleWebSession,isWebCirclePost} from "./circle-web-session.mjs";
import {CircleDeviceRegistry} from "./circle-device-registry.mjs";
import {CircleLedger} from "./circle-ledger.mjs";
import {CirclePairing} from "./circle-pairing.mjs";
import {makeCirclePairingHandler} from "./circle-pairing-adapter.mjs";
import {makeCircleSignalHandler,reply} from "./circle-signal-adapter.mjs";
const HEX=/^[a-f0-9]{64}$/;
const SIGNAL=new Set(["/v1/circle/signals/send","/v1/circle/signals/next","/v1/circle/signals/ack"]);
const PAIR=new Set(["enrollment/redeem","invite/create-link","invite/accept-link","invite/accept-link-new","invite/create-request","invite/accept-code","invite/accept-code-new","invite/status","invite/cancel","pair/status","pair/pause","pair/disconnect"].map(p=>"/v1/circle/"+p));
const PROFILE=new Set(["profile/code","profile/name","profile/request","profile/requests","profile/respond"].map(p=>"/v1/circle/"+p));
const OP="/v1/operator/enrollment/approve",START="/v1/circle/enrollment/start";
const headers={"cache-control":"no-store","referrer-policy":"no-referrer","x-content-type-options":"nosniff","content-security-policy":"default-src 'none'; frame-ancestors 'none'; base-uri 'none'"};
const fp=/^(?:[A-F0-9]{2}:){31}[A-F0-9]{2}$/;
export function isCirclePost(path,webEnabled=false,selfServiceEnabled=false){return (selfServiceEnabled===true&&(path===START||PROFILE.has(path)))||SIGNAL.has(path)||PAIR.has(path)||path===OP||(webEnabled===true&&isWebCirclePost(path))}
export function publicCirclePage(request,{origin,fingerprint,enabled,webEnabled=false}){
  const u=new URL(request.url);
  if(!enabled||privateOrigin(origin)!==u.origin||u.search)return reply("unavailable",404);
  if(request.method!=="GET")return reply("invalid",405);
  if(u.pathname==="/.well-known/assetlinks.json"){
    if(!fp.test(fingerprint??""))return reply("unavailable",503);
    return new Response(JSON.stringify([{relation:["delegate_permission/common.handle_all_urls"],target:{
      namespace:"android_app",package_name:"com.edenpractical.anchor",sha256_cert_fingerprints:[fingerprint]
    }}]),{headers:{...headers,"content-type":"application/json; charset=utf-8"}});
  }
  const web=serveCircleWebAsset(request,{origin,enabled,webEnabled});
  if(web)return web;
  if(u.pathname==="/circle/invite"||u.pathname==="/circle/setup"){
    return new Response("<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'><title>Eden Anchor</title><h1>Eden Anchor</h1><p>Open this link on your phone with Eden Anchor installed. If it doesn't open, ask the person who shared it with you for help.</p></html>",{headers:{...headers,"content-type":"text/html; charset=utf-8"}});
  }
  return reply("unavailable",404);
}
function matchesOperator(auth,key){
  const token=auth?.match(/^Bearer ([a-f0-9]{64})$/)?.[1];
  if(!HEX.test(key??"")||!token)return false;
  let diff=0;for(let i=0;i<64;i++)diff|=token.charCodeAt(i)^key.charCodeAt(i);
  return diff===0;
}
export function makePrivateCircleService({db,origin,enabled=false,webEnabled=false,operatorKey,bootstrapGrant,selfServiceEnabled=false,clock=Date.now}){
  if(!db||typeof clock!=="function")throw new TypeError("Invalid service configuration");
  // The experimental mode cannot coexist with an operator/initial-owner grant.
  const startEnabled=selfServiceEnabled===true&&operatorKey==null&&bootstrapGrant==null;
  const registry=new CircleDeviceRegistry(db,bootstrapGrant),ledger=new CircleLedger(db),pairing=new CirclePairing(registry,ledger);
  db.transaction(()=>db.run("CREATE TABLE IF NOT EXISTS circle_admission (scope TEXT NOT NULL,bucket INTEGER NOT NULL,n INTEGER NOT NULL,PRIMARY KEY(scope,bucket))"));
  const budget=(scope,limit)=>{
    const now=clock();if(!Number.isSafeInteger(now)||now<0)return false;
    const bucket=Math.floor(now/60000);
    return db.transaction(()=>{
      db.run("DELETE FROM circle_admission WHERE bucket<?",bucket-2);
      const row=db.get("SELECT n FROM circle_admission WHERE scope=? AND bucket=?",scope,bucket);
      if((row?.n??0)>=limit)return false;
      db.run("INSERT INTO circle_admission(scope,bucket,n) VALUES (?,?,1) ON CONFLICT(scope,bucket) DO UPDATE SET n=n+1",scope,bucket);
      return true;
    });
  };
  const pairingHandler=makeCirclePairingHandler({registry,ledger,pairing,clock,allowRedemption:()=>budget("admit",24),selfServiceEnabled:startEnabled});
  const signalHandler=makeCircleSignalHandler({registry,ledger,clock});
  // Internal dispatch is never exposed outside this closure. A browser request
  // consumes the outer global budget once, and each enrollment operation shares
  // the native admission bucket. No new worker route is enabled by this source.
  const nativeDispatch=async request=>{
    const path=new URL(request.url).pathname;
    if(SIGNAL.has(path))return signalHandler(request);
    if(PAIR.has(path)||(startEnabled&&(path===START||PROFILE.has(path))))return pairingHandler(request);
    return reply("unavailable",404);
  };
  const web=enabled&&webEnabled===true&&privateOrigin(origin)?makeCircleWebSession({
    origin,handle:nativeDispatch,enrollment:pairing,admit:()=>budget("admit",24),clock
  }):null;
  return async request=>{
    try {
      const url=new URL(request.url);
      if(!enabled||privateOrigin(origin)!==url.origin||url.search||url.hash||(!isCirclePost(url.pathname,false,startEnabled)&&!(web&&isWebCirclePost(url.pathname))))return reply("unavailable",404);
      if(request.method!=="POST")return reply("invalid",405);
      if(!budget("all",120))return reply("limited",429);
      if(web&&isWebCirclePost(url.pathname))return await web(request);
      if(url.pathname===OP){
        if(!matchesOperator(request.headers.get("authorization"),operatorKey))return reply("denied",403);
        if(request.body!==null)return reply("invalid",400);
        if(!budget("operator",4))return reply("limited",429);
        const result=await registry.approveEnrollment(clock());
        return result.result==="approved"?reply("approved",201,{code:result.code,expiresAt:result.expiresAt}):reply("limited",429);
      }
      return await nativeDispatch(request);
    }catch{return reply("unavailable",503)}
  };
}
