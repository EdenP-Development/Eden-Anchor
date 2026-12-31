// Synthetic browser companion client. Auth lives in host-only HttpOnly cookies.
import {parseWebInvite} from "./circle-web-client.mjs";
export const signalLabels=Object.freeze({heart:"♥",love:"I love you",thinking_of_you:"Thinking of you",hug:"Sending a hug",
  here_for_you:"I'm here for you",talk_when_free:"Let's talk when you're free"});
const ID=/^[a-f0-9]{64}$/;
const exact=(o,keys)=>o!==null&&typeof o==="object"&&!Array.isArray(o)&&Object.keys(o).sort().join(",")===keys;
const unknown=()=>({result:"unconfirmed"});
export function makeCircleShellClient({origin,fetcher=globalThis.fetch,clock=Date.now,random=()=>crypto.getRandomValues(new Uint8Array(32))}){
  const u=new URL(origin);if(u.protocol!=="https:"||u.origin!==origin||u.port)throw new TypeError("Invalid origin");
  let busy=false;
  async function post(route,body={}){
    try{
      const r=await fetcher(origin+"/v1/web/"+route,{method:"POST",headers:{"content-type":"application/json"},
        credentials:"same-origin",cache:"no-store",redirect:"error",referrerPolicy:"no-referrer",body:JSON.stringify(body)});
      if(!r.headers.get("content-type")?.toLowerCase().startsWith("application/json"))return null;
      const raw=await r.text();if(raw.length>2048)return null;
      return {status:r.status,body:JSON.parse(raw)};
    }catch{return null}
  }
  const simple=(r,status,result)=>r?.status===status&&exact(r.body,"result")&&r.body.result===result;
  async function status(){
    const r=await post("status"),b=r?.body;
    if(simple(r,401,"not_connected"))return {result:"not_connected"};
    if(r?.status===200&&exact(b,"incomingPaused,result,scope")&&b.result==="connected"&&
      typeof b.incomingPaused==="boolean"&&typeof b.scope==="string"&&ID.test(b.scope))return b;
    return unknown();
  }
  async function recover(){
    const r=await post("recover");
    if(simple(r,200,"connected")||simple(r,409,"already_connected"))return status();
    if(simple(r,409,"not_prepared"))return {result:"not_connected"};
    return unknown();
  }
  async function serial(fn){
    if(busy)return {result:"busy"};busy=true;
    try{return await fn()}catch{return unknown()}finally{busy=false}
  }
  return Object.freeze({
    status:()=>serial(status),
    recover:()=>serial(recover),
    join:(link,consent)=>serial(async()=>{
      const invite=parseWebInvite(link,origin);
      if(!invite||consent!==true)return {result:"invalid"};
      const initial=await status();
      if(initial.result==="connected")return initial;
      if(initial.result!=="not_connected")return unknown();
      const body={...invite,consent:true};
      const prep=await post("prepare",body);
      if(simple(prep,403,"denied"))return {result:"invalid_invite"};
      if(simple(prep,429,"limited"))return {result:"limited"};
      if(!simple(prep,200,"prepared")&&!simple(prep,409,"pending"))return unknown();
      const accepted=await post("accept",body);
      if(simple(accepted,201,"connected"))return status();
      // A lost response may still mean enrollment committed. Never resend the
      // acceptance automatically; recover using the pending cookie instead.
      return recover();
    }),
    send:kind=>serial(async()=>{
      if(!Object.hasOwn(signalLabels,kind))return {result:"invalid"};
      const s=await status();if(s.result!=="connected")return unknown();
      const bytes=random(),createdAt=clock();
      if(!(bytes instanceof Uint8Array)||bytes.length!==32||!Number.isSafeInteger(createdAt)||createdAt<0)return unknown();
      const eventId=Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");
      const r=await post("send",{kind,eventId,createdAt});
      if(simple(r,202,"queued"))return {result:"queued"};
      if(simple(r,429,"limited"))return {result:"limited"};
      if(simple(r,403,"denied"))return {result:"denied"};
      return unknown();
    }),
    pause:paused=>serial(async()=>{
      if(typeof paused!=="boolean")return {result:"invalid"};
      const s=await status();if(s.result!=="connected")return unknown();
      const r=await post("pause",{paused}),b=r?.body;
      if(r?.status!==200||!exact(b,"incomingPaused,result,scope")||b.result!=="connected"||b.scope!==s.scope||b.incomingPaused!==paused)return unknown();
      return status();
    }),
    disconnect:()=>serial(async()=>{
      const r=await post("disconnect");
      return simple(r,200,"disconnected")?{result:"disconnected"}:unknown();
    }),
    forget:()=>serial(async()=>{
      const r=await post("forget");
      return simple(r,200,"forgotten")?{result:"forgotten"}:unknown();
    })
  });
}
