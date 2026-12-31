// Browser-side protocol foundation for the private Circle companion.
// No page, persistence, polling, push or live deployment in this milestone.
const ID=/^[a-f0-9]{64}$/;
const validId=value=>typeof value==="string"&&ID.test(value);
const int=n=>Number.isSafeInteger(n)&&n>=0;
const exact=(o,keys)=>o!==null&&typeof o==="object"&&!Array.isArray(o)&&Object.keys(o).sort().join(",")===keys;
const allowed=new Set(["thinking_of_you","love","hug","here_for_you","talk_when_free","heart"]);
const day=86400000;
function httpsOrigin(value){
  const u=new URL(value);
  if(u.protocol!=="https:"||u.origin!==value||u.port||u.username||u.password)throw new TypeError("Invalid origin");
  return value;
}
export function parseWebInvite(link,origin){
  try{
    httpsOrigin(origin);
    if(typeof link!=="string"||link.length>512)return null;
    const u=new URL(link);
    if(u.origin!==origin||u.username||u.password||u.pathname!=="/circle/invite"||u.search)return null;
    const [inviteId,secret,...extra]=u.hash.slice(1).split(".");
    return validId(inviteId)&&validId(secret)&&!extra.length?{inviteId,secret}:null;
  }catch{return null}
}
/** Explicit synthetic integration client. Credentials remain in memory only.
 * Never expose this client in a live invite flow until durable secure enrollment
 * and recovery are implemented; a reload otherwise strands an accepted invite.
 */
export function makeWebCircleClient({origin,fetcher=globalThis.fetch,clock=Date.now,random=()=>crypto.getRandomValues(new Uint8Array(32))}){
  httpsOrigin(origin);
  let credential=null,pair=null,busy=false;
  const unknown=()=>({result:"unconfirmed"});
  async function request(route,body,token=null){
    try{
      const r=await fetcher(origin+"/v1/circle/"+route,{method:"POST",redirect:"error",credentials:"omit",cache:"no-store",referrerPolicy:"no-referrer",
        headers:{"content-type":"application/json",...(token?{authorization:"Bearer "+token}:{})},body:JSON.stringify(body)});
      if(!r.headers.get("content-type")?.toLowerCase().startsWith("application/json"))return null;
      const raw=await r.text();
      if(raw.length>4096)return null;
      return {status:r.status,body:JSON.parse(raw)};
    }catch{return null}
  }
  function token(){return credential&&int(clock())&&clock()<credential.expiresAt?credential.token:null}
  async function serialized(fn){
    if(busy)return {result:"busy"};
    busy=true;try{return await fn()}catch{return unknown()}finally{busy=false}
  }
  async function refresh(){
    if(!token()||!pair)return null;
    const r=await request("pair/status",{pairId:pair.id},token()),b=r?.body;
    if(r?.status!==200||!exact(b,"incomingPaused,pairId,result,revision")||b.result!=="active"||
      b.pairId!==pair.id||!int(b.revision)||b.revision<pair.revision||typeof b.incomingPaused!=="boolean")return null;
    if(b.revision===pair.revision&&pair.paused!==null&&b.incomingPaused!==pair.paused)return null;
    pair={id:b.pairId,revision:b.revision,paused:b.incomingPaused};return pair;
  }
  return Object.freeze({
    acceptLink:(link,consent)=>serialized(async()=>{
      if(consent!==true||credential)return {result:"denied"};
      const invite=parseWebInvite(link,origin);if(!invite)return {result:"invalid"};
      const r=await request("invite/accept-link-new",{...invite,consent:true}),b=r?.body;
      if(r?.status===403)return {result:"denied"};
      if(r?.status!==201||!exact(b,"expiresAt,generation,pairId,result,revision,token")||b.result!=="linked"||
        b.pairId!==invite.inviteId||!validId(b.token)||b.generation!==1||!int(b.revision)||b.revision<1||
        !int(b.expiresAt)||b.expiresAt<=clock()||b.expiresAt>clock()+91*day)return unknown();
      credential={token:b.token,expiresAt:b.expiresAt};pair={id:b.pairId,revision:b.revision,paused:null};
      return await refresh()?{result:"connected"}:unknown();
    }),
    status:()=>serialized(async()=>{
      const p=await refresh();return p?{result:"connected",incomingPaused:p.paused}:unknown();
    }),
    send:kind=>serialized(async()=>{
      if(!allowed.has(kind))return {result:"invalid"};
      const p=await refresh();if(!p)return unknown();
      const bytes=random();if(!(bytes instanceof Uint8Array)||bytes.length!==32)return unknown();
      const eventId=Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");
      const r=await request("signals/send",{createdAt:clock(),eventId,kind,pairId:p.id,revision:p.revision},token());
      const b=r?.body;
      if(r?.status===202&&exact(b,"expiresAt,result")&&b.result==="queued"&&int(b.expiresAt))return {result:"queued"};
      if(r?.status===403)return {result:"denied"};
      if(r?.status===429)return {result:"limited"};
      return unknown();
    }),
    // Deliberate preview only. No acknowledgement before a future durable inbox.
    peek:()=>serialized(async()=>{
      const p=await refresh();if(!p||p.paused)return unknown();
      const r=await request("signals/next",{},token()),b=r?.body;
      if(r?.status===200&&exact(b,"result")&&b.result==="empty")return {result:"empty"};
      const s=b?.signal,now=clock();
      if(r?.status!==200||!exact(b,"result,signal")||b.result!=="available"||
        !exact(s,"createdAt,eventId,expiresAt,kind,pairId,revision")||s.pairId!==p.id||s.revision!==p.revision||
        !validId(s.eventId)||!allowed.has(s.kind)||!int(s.createdAt)||s.createdAt>now+300000||
        s.expiresAt!==s.createdAt+day||s.expiresAt<=now)return unknown();
      return {result:"available",kind:s.kind};
    })
  });
}
