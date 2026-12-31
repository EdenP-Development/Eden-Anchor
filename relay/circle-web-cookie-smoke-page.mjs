// Test-only browser logic; never served by the real Circle worker.
const result=document.getElementById("result");
const check=(ok,step)=>{if(!ok)throw new Error(step)};
const noScriptCookie=()=>check(!document.cookie.includes("__Host-Anchor"),"HttpOnly cookie visible");
async function post(route,body={},credentials="same-origin"){
  const r=await fetch("/v1/web/"+route,{method:"POST",headers:{"content-type":"application/json"},
    credentials,redirect:"error",cache:"no-store",referrerPolicy:"no-referrer",body:JSON.stringify(body)});
  check(r.headers.get("set-cookie")===null,"Set-Cookie exposed");
  return {status:r.status,body:await r.json()};
}
try{
  check(location.origin==="https://anchor.test"&&isSecureContext,"secure synthetic origin");
  if(sessionStorage.getItem("anchor-smoke-stage")==="recover"){
    check(location.hash==="","invite fragment retained");
    noScriptCookie();
    check((await post("status")).status===401,"active session before promotion");
    check((await post("recover",{},"omit")).status===409,"recovery without cookie");
    const recovered=await post("recover");
    check(recovered.status===200&&recovered.body.result==="connected","cookie recovery");
    noScriptCookie();
    check((await post("status")).body.result==="connected","active cookie not returned");
    const sent=await post("send",{eventId:"9".repeat(64),kind:"heart",createdAt:Date.now()});
    check(sent.status===202&&sent.body.result==="queued","authenticated fixed signal");
    check((await post("disconnect")).body.result==="disconnected","disconnect");
    check((await post("status")).status===401,"active cookie not cleared");
    check((await post("recover")).body.result==="not_prepared","pending cookie not cleared");
    sessionStorage.removeItem("anchor-smoke-stage");
    result.textContent="PASS: HTTPS pending cookie, response loss, reload, recovery, HttpOnly, fixed signal, disconnect";
  }else{
    const match=location.hash.match(/^#([a-f0-9]{64})\.([a-f0-9]{64})$/);
    check(!!match,"synthetic invite fragment");
    const body={inviteId:match[1],secret:match[2],consent:true};
    history.replaceState(null,"","/");
    check((await post("accept",body)).body.result==="not_prepared","accepted before prepare");
    const prepared=await post("prepare",body);
    check(prepared.status===200&&prepared.body.result==="prepared","prepare failed");
    noScriptCookie();
    check((await post("accept",body,"omit")).body.result==="not_prepared","accepted without pending cookie");
    let lost=false,unexpected;
    try{
      const response=await post("accept",body);
      // Chromium may retry a transport-level interruption. A retry must never
      // claim a new connection. The server separately asserts the committed
      // response was actually dropped exactly once.
      lost=response.status===409&&response.body.result==="unconfirmed";
      unexpected=response.status+":"+String(response.body.result).slice(0,32);
    }catch{lost=true}
    check(lost,"commit response was not lost: "+(unexpected??"unknown"));
    sessionStorage.setItem("anchor-smoke-stage","recover");
    location.reload();
  }
}catch(e){result.textContent="FAIL: "+(e instanceof Error?e.message:"unknown browser error")}
