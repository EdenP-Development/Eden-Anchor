// EA-CIRCLE-01A.6 — request adapter for fixed personal signals.
// This is deliberately NOT wired to the public Worker or an enrollment route.
const ID=/^[a-f0-9]{64}$/;
const MAX_BYTES=1024;
export const keys=(value,expected)=>value!==null&&typeof value==="object"&&!Array.isArray(value)&&
  Object.keys(value).length===(expected?expected.split(",").length:0)&&Object.keys(value).sort().join(",")===expected;
export const id=x=>typeof x==="string"&&ID.test(x);
const revision=x=>Number.isSafeInteger(x)&&x>=1;
const routes=new Set(["/v1/circle/signals/send","/v1/circle/signals/next","/v1/circle/signals/ack"]);
const status={queued:202,available:200,empty:200,removed:200,unavailable:404,
  denied:403,invalid:400,expired:400,duplicate:409,limited:429,paused:403};
export function reply(result,code,extra={}){
  return new Response(JSON.stringify({result,...extra}),{status:code,headers:{
    "content-type":"application/json; charset=utf-8","cache-control":"no-store",
    "x-content-type-options":"nosniff","referrer-policy":"no-referrer"
  }});
}
export async function boundedJson(request){
  if(!request.body||request.headers.get("content-type")?.split(";")[0].trim().toLowerCase()!=="application/json")
    throw new TypeError("Invalid body");
  const len=request.headers.get("content-length");
  if(len!==null&&(!/^\d+$/.test(len)||Number(len)>MAX_BYTES))throw new RangeError("Body too large");
  const reader=request.body.getReader(),decoder=new TextDecoder("utf-8",{fatal:true});
  let n=0,body="";
  try{
    for(;;){
      const {done,value}=await reader.read();
      if(done)break;
      n+=value.byteLength;
      if(n>MAX_BYTES){await reader.cancel();throw new RangeError("Body too large");}
      body+=decoder.decode(value,{stream:true});
    }
    body+=decoder.decode();
    return JSON.parse(body);
  }finally{reader.releaseLock();}
}
export function makeCircleSignalHandler({registry,ledger,clock=Date.now}){
  if(!registry?.db||registry.db!==ledger?.db||typeof clock!=="function")throw new TypeError("Shared transaction required");
  return async function handle(request){
    const url=new URL(request.url);
    if(!routes.has(url.pathname)||url.search||url.hash)return reply("unavailable",404);
    if(request.method!=="POST")return reply("invalid",405);
    // No URL tokens, cookies, caller identity, caller time or recipient selection.
    const auth=request.headers.get("authorization");
    const token=auth?.match(/^Bearer ([a-f0-9]{64})$/)?.[1];
    if(!token)return reply("denied",401);
    let body;
    try{body=await boundedJson(request);}catch(e){
      return reply("invalid",e instanceof RangeError?413:400);
    }
    const path=url.pathname;
    if(path.endsWith("/send")&&!keys(body,"createdAt,eventId,kind,pairId,revision"))return reply("invalid",400);
    if(path.endsWith("/next")&&!keys(body,""))return reply("invalid",400);
    if(path.endsWith("/ack")&&(!keys(body,"eventId,pairId,revision")||!id(body.eventId)||!id(body.pairId)||!revision(body.revision)))return reply("invalid",400);
    try{
      const now=clock();
      const out=path.endsWith("/send")?await ledger.enqueueWithCredential({registry,token,event:body,now}):
        path.endsWith("/next")?await ledger.nextSignalWithCredential({registry,token,now}):
        await ledger.acknowledgeSignalWithCredential({registry,token,pairId:body.pairId,eventId:body.eventId,revision:body.revision,now});
      // Explicit response allowlist, never serialize domain objects or exception text.
      if(out.result==="queued")return reply("queued",202,{expiresAt:out.expiresAt});
      if(out.result==="available"){
        const {pairId,eventId,kind,revision,createdAt,expiresAt}=out.signal;
        return reply("available",200,{signal:{pairId,eventId,kind,revision,createdAt,expiresAt}});
      }
      if(out.result==="paused")return reply("denied",403);
      if(Object.hasOwn(status,out.result)&&!["queued","available"].includes(out.result))return reply(out.result,status[out.result]);
      return reply("unavailable",503);
    }catch{return reply("unavailable",503);}
  };
}
