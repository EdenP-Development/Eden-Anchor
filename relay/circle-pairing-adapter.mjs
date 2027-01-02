// EA-CIRCLE-01A.8 — synthetic enrollment and pairing request adapter.
// No public Worker binding or operator mint/cancel route. Never log request data.
import {keys,id,reply,boundedJson} from "./circle-signal-adapter.mjs";
import {isFriendCode,isProfileCode,isDisplayName} from "./circle-pairing.mjs";
import {isSetupCode} from "./circle-device-registry.mjs";
const prefix="/v1/circle/";
const schemas=Object.freeze({
  "enrollment/redeem":"code,consent","enrollment/start":"consent","profile/code":"","profile/name":"displayName","profile/request":"consent,profileCode","profile/requests":"","profile/respond":"accept,requestId","invite/create":"consent","invite/join":"consent,secret",
  "invite/create-link":"consent","invite/accept-link":"consent,inviteId,secret",
  "invite/accept-link-new":"consent,inviteId,secret",
  "invite/create-request":"consent","invite/accept-code":"consent,friendCode","invite/accept-code-new":"consent,friendCode",
  "invite/status":"inviteId","invite/confirm":"comparisonCode,consent,inviteId","invite/cancel":"inviteId",
  "pair/status":"pairId","pair/pause":"pairId,paused","pair/disconnect":"pairId"
});
const statuses=Object.freeze({denied:403,invalid:400,limited:429,unavailable:409,waiting:200,closed:200,
  cancelled:200,declined:200,paused:200,resumed:200,unchanged:200,revoked:200});
export function makeCirclePairingHandler({registry,ledger,pairing,clock=Date.now,allowRedemption,selfServiceEnabled=false}){
  if(!registry?.db||registry.db!==ledger?.db||pairing?.registry!==registry||pairing?.ledger!==ledger||
    typeof clock!=="function")throw new TypeError("Shared transaction required");
  return async request=>{
    const url=new URL(request.url),route=url.pathname.slice(prefix.length);
    if(!url.pathname.startsWith(prefix)||url.search||url.hash||!Object.hasOwn(schemas,route))return reply("unavailable",404);
    if(request.method!=="POST")return reply("invalid",405);
    const enrollment=route==="enrollment/redeem",start=route==="enrollment/start",newLink=route==="invite/accept-link-new",newCode=route==="invite/accept-code-new",admission=enrollment||start||newLink||newCode,codeAttempt=newCode||route==="invite/accept-code";
    if((start||route.startsWith("profile/"))&&selfServiceEnabled!==true)return reply("unavailable",404);
    const auth=request.headers.get("authorization"),token=auth?.match(/^Bearer ([a-f0-9]{64})$/)?.[1];
    if(!admission&&!token)return reply("denied",401);
    // Explicit infrastructure-owned admission gate, fail closed without it.
    // Callback must bound all redemption attempts before parsing body; no operator mint here.
    if(admission||codeAttempt||route==="profile/request"){
      if(admission&&auth!==null)return reply("denied",403);
      try{if(typeof allowRedemption!=="function"||await allowRedemption(request)!==true)return reply("unavailable",429);}
      catch{return reply("unavailable",503);}
    }
    let body;
    try{body=await boundedJson(request);}catch(e){return reply("invalid",e instanceof RangeError?413:400);}
    if(!keys(body,schemas[route]))return reply("invalid",400);
    for(const key of ["secret","inviteId","pairId","requestId"])if(Object.hasOwn(body,key)&&!id(body[key]))return reply("invalid",400);
    if(Object.hasOwn(body,"displayName")&&!isDisplayName(body.displayName))return reply("invalid",400);
    if(Object.hasOwn(body,"profileCode")&&!isProfileCode(body.profileCode))return reply("invalid",400);
    if(Object.hasOwn(body,"accept")&&typeof body.accept!=="boolean")return reply("invalid",400);
    if(enrollment&&!id(body.code)&&!isSetupCode(body.code))return reply("invalid",400);
    if(Object.hasOwn(body,"friendCode")&&!isFriendCode(body.friendCode))return reply("invalid",400);
    if(Object.hasOwn(body,"consent")&&body.consent!==true)return reply("denied",403);
    if(Object.hasOwn(body,"comparisonCode")&&(typeof body.comparisonCode!=="string"||! /^[a-f0-9]{8}$/.test(body.comparisonCode)))return reply("invalid",400);
    if(Object.hasOwn(body,"paused")&&typeof body.paused!=="boolean")return reply("invalid",400);
    try{
      const now=clock(),opts={token,now,...body};let out;
      switch(route){
        case "profile/code":out=await pairing.profile(opts);break;
        case "profile/name":out=await pairing.setProfileName(opts);break;
        case "profile/request":out=await pairing.requestFriend(opts);break;
        case "profile/requests":out=await pairing.profileRequests(opts);break;
        case "profile/respond":out=await pairing.respondFriend(opts);break;
        case "enrollment/start":out=await registry.startSelfService({consent:body.consent,now});break;
        case "enrollment/redeem":out=await registry.redeemEnrollment({code:body.code,consent:body.consent,now});break;
        case "invite/create":out=await pairing.create(opts);break;
        case "invite/create-link":out=await pairing.create({...opts,link:true});break;
        case "invite/create-request":out=await pairing.create({...opts,link:true,friendCode:true});break;
        case "invite/accept-link":out=await pairing.acceptLink(opts);break;
        case "invite/accept-link-new":out=await pairing.acceptLink({...opts,newInstall:true});break;
        case "invite/accept-code":out=await pairing.acceptCode(opts);break;
        case "invite/accept-code-new":out=await pairing.acceptCode({...opts,newInstall:true});break;
        case "invite/join":out=await pairing.join(opts);break;
        case "invite/status":out=await pairing.status(opts);break;
        case "invite/confirm":out=await pairing.confirm(opts);break;
        case "invite/cancel":out=await pairing.cancel(opts);break;
        case "pair/status":out=await ledger.pairStateWithCredential({...opts,registry});break;
        case "pair/pause":out={result:await ledger.pauseWithCredential({...opts,registry})};break;
        case "pair/disconnect":out={result:await ledger.revokeWithCredential({...opts,registry})};break;
      }
      switch(out.result){
        case "profile":return reply("profile",200,{profileCode:out.profileCode,...(out.displayName?{displayName:out.displayName}:{})});
        case "requested":return reply("requested",200,{requestId:out.requestId});
        case "requests":return reply("requests",200,{requests:out.requests});
        case "enrolled":
          return enrollment||start?reply("enrolled",201,{token:out.token,generation:out.generation,expiresAt:out.expiresAt}):reply("unavailable",503);
        case "linked":
          return newLink||newCode?reply("linked",201,{pairId:out.pairId,revision:out.revision,token:out.token,generation:out.generation,expiresAt:out.expiresAt}):reply("unavailable",503);
        case "open":
          return reply("open",200,{inviteId:out.inviteId,expiresAt:out.expiresAt,...(["invite/create","invite/create-link","invite/create-request"].includes(route)?{secret:out.secret}:{}),...(route==="invite/create-request"?{friendCode:out.friendCode}:{})});
        case "joined":
          return reply("joined",200,{inviteId:out.inviteId,comparisonCode:out.comparisonCode,expiresAt:out.expiresAt,
            ...(route==="invite/status"?{confirmed:out.confirmed}:{})});
        case "active":
          return reply("active",200,{pairId:out.pairId,revision:out.revision,
            ...(route==="pair/status"?{incomingPaused:out.incomingPaused}:{})});
        default:return Object.hasOwn(statuses,out.result)?reply(out.result,statuses[out.result]):reply("unavailable",503);
      }
    }catch{return reply("unavailable",503);}
  };
}
