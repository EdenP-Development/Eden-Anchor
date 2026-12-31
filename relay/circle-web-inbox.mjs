// WEB03A prototype: fixed-note durable browser inbox boundary.
// Never call ACK until the store's transaction has completed. No real routing yet.
const ID=/^[a-f0-9]{64}$/;
const kinds=new Set(["thinking_of_you","love","hug","here_for_you","talk_when_free","heart"]);
const integer=n=>Number.isSafeInteger(n)&&n>=0;
const exact=(o,k)=>o!==null&&typeof o==="object"&&!Array.isArray(o)&&Object.keys(o).sort().join(",")===k;
const valid=(n,now)=>exact(n,"createdAt,eventId,expiresAt,kind,revision,scope")&&
  typeof n.scope==="string"&&ID.test(n.scope)&&typeof n.eventId==="string"&&ID.test(n.eventId)&&
  kinds.has(n.kind)&&integer(n.revision)&&n.revision>=1&&integer(n.createdAt)&&
  integer(n.expiresAt)&&n.expiresAt===n.createdAt+86400000&&n.expiresAt>now&&n.createdAt<=now+300000;
const same=(a,b)=>Object.keys(b).every(k=>a?.[k]===b[k]);
/** Store contract: putOnce(note, now) resolves only after a durable transaction
 * commits; returns true for a new note, false for an identical replay.
 * A conflicting duplicate or storage failure MUST reject.
 */
export function makeWebInbox({origin,store,fetcher=globalThis.fetch,clock=Date.now}){
  const url=new URL(origin);
  if(url.protocol!=="https:"||url.origin!==origin||url.port||typeof store?.putOnce!=="function")throw new TypeError("Invalid inbox config");
  let busy=false;
  async function request(route,body){
    const r=await fetcher(origin+"/v1/web/"+route,{method:"POST",credentials:"same-origin",redirect:"error",cache:"no-store",
      referrerPolicy:"no-referrer",headers:{"content-type":"application/json"},body:JSON.stringify(body)});
    if(!r.headers.get("content-type")?.toLowerCase().startsWith("application/json"))return null;
    const text=await r.text();if(text.length>2048)return null;
    return {status:r.status,body:JSON.parse(text)};
  }
  return Object.freeze({check:async()=>{
    if(busy)return {result:"busy"};
    busy=true;
    try{
      const r=await request("peek",{}),b=r?.body,now=clock();
      if(r?.status===200&&exact(b,"result")&&b.result==="empty")return {result:"empty"};
      if(r?.status===409&&exact(b,"result")&&b.result==="paused")return {result:"paused"};
      if(r?.status!==200||!exact(b,"createdAt,eventId,expiresAt,kind,result,revision,scope")||b.result!=="available"||!integer(now))return {result:"unconfirmed"};
      const {result,...note}=b;
      if(!valid(note,now))return {result:"unconfirmed"};
      let fresh;
      try{fresh=await store.putOnce(note,now);if(typeof fresh!=="boolean")throw new Error("Invalid storage result")}catch{return {result:"not_saved"}}
      // Return local success even if the non-user-visible server cleanup is interrupted.
      let acknowledged=false;
      try{
        const a=await request("ack",{scope:note.scope,eventId:note.eventId,revision:note.revision});
        acknowledged=a?.status===200&&exact(a.body,"result")&&a.body.result==="removed";
      }catch{}
      return {result:fresh?"saved":"already_saved",kind:note.kind,acknowledged};
    }catch{return {result:"unconfirmed"}}finally{busy=false}
  }});
}
/** Local origin-only IndexedDB implementation. Only fixed signals, no auth tokens,
 * notes, journaling or personal health data. The future shell must clear the inbox
 * on explicit disconnect/forget, and show it only for the active session scope.
 */
export function makeIndexedDbInbox(indexedDB=globalThis.indexedDB){
  if(!indexedDB?.open)throw new TypeError("IndexedDB unavailable");
  let opened;
  const open=()=>opened??=(new Promise((resolve,reject)=>{
    const req=indexedDB.open("anchor-circle-inbox",1);
    req.onupgradeneeded=()=>req.result.createObjectStore("notes",{keyPath:"key"});
    req.onsuccess=()=>{const db=req.result;db.onversionchange=()=>{db.close();opened=null};resolve(db)};
    req.onerror=()=>{opened=null;reject(req.error)};
    req.onblocked=()=>{opened=null;reject(new Error("Inbox unavailable"))};
  }));
  async function transaction(mode,work){
    const db=await open();
    return new Promise((resolve,reject)=>{
      const tx=db.transaction("notes",mode),records=tx.objectStore("notes");
      let value;
      tx.oncomplete=()=>resolve(value);
      tx.onerror=tx.onabort=()=>reject(tx.error??new Error("Inbox transaction failed"));
      try{work(records,v=>{value=v},()=>tx.abort())}catch{tx.abort()}
    });
  }
  return Object.freeze({
    putOnce:async(note,now)=>{
      if(!integer(now)||!valid(note,now))throw new TypeError("Invalid signal");
      return transaction("readwrite",(records,done,abort)=>{
        const key=note.scope+":"+note.eventId;
        const req=records.getAll();
        req.onsuccess=()=>{
          const rows=req.result,existing=rows.find(x=>x.key===key);
          if(existing&&!same(existing,note)){abort();return}
          const retained=rows.filter(x=>x.expiresAt>now&&x.key!==key).sort((a,b)=>b.createdAt-a.createdAt||a.key.localeCompare(b.key));
          for(const row of rows)if(row.key!==key&&(row.expiresAt<=now||!retained.slice(0,63).some(x=>x.key===row.key)))records.delete(row.key);
          if(!existing)records.add({key,...note});
          done(!existing);
        };
      });
    },
    list:async(scope,now)=>{
      if(typeof scope!=="string"||!ID.test(scope)||!integer(now))throw new TypeError("Invalid inbox scope");
      return transaction("readonly",(records,done)=>{
        const req=records.getAll();
        req.onsuccess=()=>{
          const notes=req.result.flatMap(({key,...note})=>note.scope===scope&&key===scope+":"+note.eventId&&valid(note,now)?[note]:[]);
          done(notes.sort((a,b)=>b.createdAt-a.createdAt||a.eventId.localeCompare(b.eventId)).slice(0,64));
        };
      });
    },
    clear:()=>transaction("readwrite",(records,done)=>{records.clear();done(true)})
  });
}

