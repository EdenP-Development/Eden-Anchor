// Provider-neutral private pilot boundary. Only a single fixed event is permitted.
// A deployment adapter must provide atomic durable claim() and fixed-recipient send().
const reply=(status,result)=>Response.json({result},{status,headers:{"cache-control":"no-store"}});
const EVENT=/^[a-f0-9]{64}$/;
const KEY=/^[a-f0-9]{64}$/;
async function matches(a,b) {
  if(!KEY.test(a)||!KEY.test(b))return false;
  const enc=new TextEncoder();
  const [x,y]=await Promise.all([a,b].map(v=>crypto.subtle.digest("SHA-256",enc.encode(v))));
  const xx=new Uint8Array(x),yy=new Uint8Array(y);
  let mismatch=0;for(let i=0;i<xx.length;i++)mismatch|=xx[i]^yy[i];
  return mismatch===0;
}
export function alertPayload() {
  return {title:"Eden Anchor",body:"A planned support check-in is due. Please check in when you can."};
}
export async function handlePilot(request,{sendKey,claim,send,now=Date.now}) {
  if(request.method!=="POST"||new URL(request.url).pathname!=="/v1/support-alert")return reply(404,"not_found");
  if(!KEY.test(sendKey??""))return reply(503,"not_configured");
  const auth=request.headers.get("authorization")??"";
  if(!auth.startsWith("Bearer ")||!await matches(auth.slice(7),sendKey))return reply(401,"unauthorized");
  if(!request.headers.get("content-type")?.startsWith("application/json"))return reply(415,"unsupported_type");
  // Bound payload before decoding, never persist or log request bodies.
  let raw="";
  try {
    const reader=request.body?.getReader();
    if(!reader)return reply(400,"invalid");
    const decoder=new TextDecoder();
    let size=0;
    for(;;) {
      const {done,value}=await reader.read();
      if(done)break;
      size+=value.byteLength;
      if(size>512){await reader.cancel();return reply(413,"too_large");}
      raw+=decoder.decode(value,{stream:true});
    }
    raw+=decoder.decode();
  }catch{return reply(400,"invalid");}
  let event;
  try{event=JSON.parse(raw);}catch{return reply(400,"invalid");}
  if(!event||typeof event!=="object"||Array.isArray(event)||
    Object.keys(event).sort().join(",")!=="eventId,type"||
    event.type!=="support_due"||typeof event.eventId!=="string"||!EVENT.test(event.eventId))return reply(400,"invalid");
  // claim must be durable and atomic: same id once, <= 10 per UTC day,
  // >= 5 minutes between attempts. Store only opaque ID/time; no custom text.
  let decision;
  try{decision=await claim(event.eventId,now());}catch{return reply(503,"unavailable");}
  if(decision==="duplicate")return reply(409,"already_attempted");
  if(decision==="limited")return reply(429,"rate_limited");
  if(decision!=="claimed")return reply(503,"unavailable");
  // Claim BEFORE external send. An ambiguous provider response is not retried automatically.
  try{
    const accepted=await send(alertPayload());
    return accepted===true?reply(202,"provider_accepted"):reply(502,"delivery_unconfirmed");
  }catch{return reply(502,"delivery_unconfirmed");}
}
