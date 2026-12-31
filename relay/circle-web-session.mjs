// EA-WEB04B: synthetic-only same-origin HttpOnly session adapter.
// Not registered with circle-worker; never use with real invites before review.
import {boundedJson,keys,id,reply} from "./circle-signal-adapter.mjs";
import {privateOrigin} from "./circle-origin.mjs";
const NAME="__Host-AnchorCircle",PENDING="__Host-AnchorPending";
const prefix="/v1/web/";
const routes=new Set(["prepare","accept","recover","status","send","peek","ack","pause","disconnect","forget"]);
export const isWebCirclePost=path=>typeof path==="string"&&path.startsWith(prefix)&&routes.has(path.slice(prefix.length));
const kinds=new Set(["thinking_of_you","love","hug","here_for_you","talk_when_free","heart"]);
const TTL=90*86400000,PENDING_TTL=300000;
const enrollmentRoutes=new Set(["prepare","accept","recover"]);
const cookie=(name,token,pairId,age)=>name+"="+token+"."+pairId+"; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age="+age;
const clear=name=>name+"=; Path=/; Secure; HttpOnly; SameSite=Strict; Max-Age=0";
function session(header,name=NAME){
  const matching=(header??"").split(";").map(s=>s.trim()).filter(s=>s.startsWith(name+"="));
  if(!matching.length)return {state:"missing"};
  if(matching.length!==1)return {state:"invalid"};
  const [token,pairId,...rest]=matching[0].slice(name.length+1).split(".");
  return id(token)&&id(pairId)&&!rest.length?{state:"valid",token,pairId}:{state:"invalid"};
}
function result(name,status=200,extra={},setCookie){
  const r=reply(name,status,extra);
  if(setCookie)for(const value of Array.isArray(setCookie)?setCookie:[setCookie])r.headers.append("set-cookie",value);
  return r;
}
const safeInt=n=>Number.isSafeInteger(n)&&n>=0;
// A non-authorizing, per-session inbox namespace. Never reveal bearer or pair ID.
async function inboxScope(s){
  const bytes=new TextEncoder().encode("anchor-web-inbox-v1:"+s.token+":"+s.pairId);
  return Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",bytes)),b=>b.toString(16).padStart(2,"0")).join("");
}
export function makeCircleWebSession({origin,handle,enrollment,admit,clock=Date.now}){
  if(typeof origin!=="string"||privateOrigin(origin)!==origin||typeof handle!=="function")throw new TypeError("Invalid session config");
  if(enrollment!==undefined&&(!["prepareWebInvite","commitWebInvite","recoverWebInvite"].every(k=>typeof enrollment?.[k]==="function")||typeof admit!=="function"))
    throw new TypeError("Enrollment requires internal pairing and admission gate");
  async function forward(route,body,token){
    const r=await handle(new Request(origin+"/v1/circle/"+route,{
      method:"POST",headers:{"content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},body:JSON.stringify(body)}));
    return {status:r.status,body:await r.json()};
  }
  async function active(s){
    const r=await forward("pair/status",{pairId:s.pairId},s.token),b=r.body;
    if(r.status!==200||!keys(b,"incomingPaused,pairId,result,revision")||b.result!=="active"||
      b.pairId!==s.pairId||!safeInt(b.revision)||b.revision<1||typeof b.incomingPaused!=="boolean")return null;
    return b;
  }
  return async request=>{
    try{
      const u=new URL(request.url),route=u.pathname.slice(prefix.length);
      if(u.origin!==origin||u.search||u.hash||!isWebCirclePost(u.pathname))return result("unavailable",404);
      if(request.method!=="POST")return result("invalid",405);
      // Origin must be the exact first-party origin, not just the same site.
      // No CORS, GET mutations, browser-supplied Authorization, or cross-site fetch.
      const site=request.headers.get("sec-fetch-site");
      if(request.headers.get("origin")!==origin||(site&&site!=="same-origin")||request.headers.has("authorization"))return result("denied",403);
      if(enrollmentRoutes.has(route)){
        if(!enrollment)return result("unavailable",404);
        if(admit()!==true)return result("limited",429);
      }
      let body;
      try{body=await boundedJson(request)}catch(e){return result("invalid",e instanceof RangeError?413:400)}
      const header=request.headers.get("cookie"),s=session(header),pending=session(header,PENDING);
      const clearBoth=[clear(NAME),clear(PENDING)];
      if(route==="forget"){
        if(!keys(body,""))return result("invalid",400);
        return result("forgotten",200,{},clearBoth); // local cookie only; not remote revocation
      }
      // Explicit consent and the server-created pending cookie must round-trip
      // BEFORE any link is spent. Never fall back to the older one-step enrollment.
      if(enrollmentRoutes.has(route)){
        if(s.state!=="missing")return result("already_connected",409);
        if(pending.state==="invalid")return result("invalid",400);
        const now=clock();
        if(!safeInt(now))return result("unconfirmed",503);
        if(route==="recover"){
          if(!keys(body,""))return result("invalid",400);
        }else if(!keys(body,"consent,inviteId,secret")||!id(body.inviteId)||!id(body.secret)||body.consent!==true)return result("invalid",400);
        if(route==="prepare"){
          if(pending.state!=="missing")return result("pending",409);
          const prepared=await enrollment.prepareWebInvite({...body,now});
          if(prepared?.result==="denied")return result("denied",403);
          if(prepared?.result==="limited")return result("limited",429);
          if(!keys(prepared,"expiresAt,proof,result")||prepared.result!=="prepared"||!id(prepared.proof)||
            !safeInt(prepared.expiresAt)||prepared.expiresAt-now<1000||prepared.expiresAt>now+PENDING_TTL)return result("unconfirmed",503);
          return result("prepared",200,{},cookie(PENDING,prepared.proof,body.inviteId,Math.floor((prepared.expiresAt-now)/1000)));
        }
        if(pending.state!=="valid")return result("not_prepared",409);
        if(route==="accept"&&body.inviteId!==pending.pairId)return result("denied",403);
        const committed=route==="accept"
          ?await enrollment.commitWebInvite({...body,proof:pending.token,now})
          :await enrollment.recoverWebInvite({inviteId:pending.pairId,proof:pending.token,now});
        if(committed?.result==="denied")return result("unconfirmed",409);
        if(committed?.result==="limited")return result("limited",429);
        if(!keys(committed,"expiresAt,result")||committed.result!=="connected"||!safeInt(committed.expiresAt)||
          committed.expiresAt-now<1000||committed.expiresAt>now+TTL||!await active(pending))return result("unconfirmed",503);
        // Keep the short pending cookie until its natural expiry: if promotion
        // response is lost, the original proof can still recover; active wins.
        return result("connected",route==="accept"?201:200,{},cookie(NAME,pending.token,pending.pairId,Math.floor((committed.expiresAt-now)/1000)));
      }
      if(s.state!=="valid")return result("not_connected",401);
      if(route==="status"||route==="peek"||route==="disconnect"){
        if(!keys(body,""))return result("invalid",400);
      }else if(route==="ack"){
        if(!keys(body,"eventId,revision,scope")||!id(body.eventId)||!id(body.scope)||!safeInt(body.revision)||body.revision<1)return result("invalid",400);
      }else if(route==="pause"){
        if(!keys(body,"paused")||typeof body.paused!=="boolean")return result("invalid",400);
      }else if(!keys(body,"createdAt,eventId,kind")||!safeInt(body.createdAt)||!id(body.eventId)||!kinds.has(body.kind))return result("invalid",400);
      const p=await active(s);
      if(!p)return result("unconfirmed",503);
      if(route==="status")return result("connected",200,{incomingPaused:p.incomingPaused,scope:await inboxScope(s)});
      if(route==="send"){
        const r=await forward("signals/send",{...body,pairId:s.pairId,revision:p.revision},s.token);
        if(r.status===202&&keys(r.body,"expiresAt,result")&&r.body.result==="queued")return result("queued",202);
        if(r.status===403)return result("denied",403);
        if(r.status===429)return result("limited",429);
        return result("unconfirmed",503);
      }
      if(route==="peek"){
        if(p.incomingPaused)return result("paused",409);
        const r=await forward("signals/next",{},s.token),b=r.body,n=b?.signal;
        if(r.status===200&&keys(b,"result")&&b.result==="empty")return result("empty");
        if(r.status===200&&keys(b,"result,signal")&&b.result==="available"&&keys(n,"createdAt,eventId,expiresAt,kind,pairId,revision")&&
          n.pairId===s.pairId&&n.revision===p.revision&&id(n.eventId)&&kinds.has(n.kind)&&safeInt(n.createdAt)&&
          n.createdAt<=clock()+300000&&n.expiresAt===n.createdAt+86400000&&n.expiresAt>clock())
          return result("available",200,{kind:n.kind,eventId:n.eventId,revision:n.revision,createdAt:n.createdAt,expiresAt:n.expiresAt,scope:await inboxScope(s)});
        return result("unconfirmed",503);
      }
      if(route==="ack"){
        if(p.incomingPaused)return result("paused",409);
        if(body.scope!==await inboxScope(s)||body.revision!==p.revision)return result("unconfirmed",409);
        const r=await forward("signals/ack",{pairId:s.pairId,eventId:body.eventId,revision:body.revision},s.token);
        if(r.status===200&&keys(r.body,"result")&&r.body.result==="removed")return result("removed");
        // A lost ACK response may leave no server row. Do not claim acknowledgement.
        return result("unconfirmed",503);
      }
      if(route==="pause"){
        const r=await forward("pair/pause",{pairId:s.pairId,paused:body.paused},s.token);
        if(r.status!==200||!keys(r.body,"result")||!["paused","resumed","unchanged"].includes(r.body.result))return result("unconfirmed",503);
        const updated=await active(s);
        return updated?.incomingPaused===body.paused?result("connected",200,{incomingPaused:updated.incomingPaused,scope:await inboxScope(s)}):result("unconfirmed",503);
      }
      const r=await forward("pair/disconnect",{pairId:s.pairId},s.token);
      return r.status===200&&keys(r.body,"result")&&r.body.result==="revoked"?result("disconnected",200,{},clearBoth):result("unconfirmed",503);
    }catch{return result("unconfirmed",503)}
  };
}


