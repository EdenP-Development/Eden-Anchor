// Local-only browser notification smoke; no live service, subscription or credentials.
import {createServer} from "node:http";
import {spawn} from "node:child_process";
import {mkdtemp,readFile,rm} from "node:fs/promises";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {fileURLToPath} from "node:url";
import {setTimeout as delay} from "node:timers/promises";
const dir=fileURLToPath(new URL(".",import.meta.url));
// Serve only disposable local test assets; no actual subscription or remote requests.
const server=createServer(async(req,res)=>{
  if(req.method!=="GET"){res.writeHead(405).end();return}
  let body,mime;
  try{
    if(req.url==="/circle/web"){body="<!doctype html><title>Anchor notification smoke</title>";mime="text/html; charset=utf-8"}
    else if(req.url==="/circle/sw.mjs"){body='import {installCirclePushHandler} from "./circle-web-push.mjs";installCirclePushHandler(self);';mime="text/javascript; charset=utf-8"}
    else if(req.url==="/circle/circle-web-push.mjs"){body=await readFile(join(dir,"circle-web-push.mjs"));mime="text/javascript; charset=utf-8"}
    else {res.writeHead(404).end();return}
    res.writeHead(200,{"content-type":mime,"cache-control":"no-store"});res.end(body);
  }catch{res.writeHead(500).end()}
});
const profile=await mkdtemp(join(tmpdir(),"anchor-push-smoke-"));
let chrome,socket;
function send(ws,id,method,params={}){
  return new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>{ws.removeEventListener("message",onMessage);reject(new Error("Browser protocol timed out"))},4000);
    function onMessage({data}){
      try{
        const msg=JSON.parse(data);
        if(msg.id!==id)return;
        clearTimeout(timer);ws.removeEventListener("message",onMessage);
        if(msg.error)reject(new Error("Browser protocol error"));else resolve(msg.result);
      }catch(e){clearTimeout(timer);ws.removeEventListener("message",onMessage);reject(e)}
    }
    ws.addEventListener("message",onMessage);ws.send(JSON.stringify({id,method,params}));
  });
}
try{
  await new Promise((resolve,reject)=>{server.once("error",reject);server.listen(0,"127.0.0.1",resolve)});
  const url="http://127.0.0.1:"+server.address().port+"/circle/web";
  const binary=process.env.CHROME_BIN||"google-chrome";
  chrome=spawn(binary,["--headless","--no-first-run","--disable-gpu","--disable-dev-shm-usage","--disable-background-networking",
    "--remote-debugging-port=0","--remote-debugging-address=127.0.0.1","--user-data-dir="+profile,url],
    {stdio:["ignore","ignore","pipe"]});
  let launchError,diagnostic="";
  chrome.on("error",e=>{launchError=e});chrome.stderr.on("data",data=>{diagnostic=(diagnostic+data.toString()).slice(-2000)});
  let port;
  for(let i=0;i<100&&!port;i++){
    if(launchError||chrome.exitCode!==null)throw new Error("Chrome launch failed: "+(launchError?.message||diagnostic));
    try{port=Number((await readFile(join(profile,"DevToolsActivePort"),"utf8")).split("\n")[0])}catch{}
    if(!port)await delay(100);
  }
  if(!port)throw new Error("Chrome debugging endpoint unavailable");
  let target;
  for(let i=0;i<100&&!target;i++){
    const r=await fetch("http://127.0.0.1:"+port+"/json/list",{signal:AbortSignal.timeout(3000)});
    target=(await r.json()).find(x=>x.type==="page"&&x.url===url);
    if(!target)await delay(100);
  }
  if(!target)throw new Error("Smoke page not found");
  socket=new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(new Error("Browser socket timeout")),4000);
    socket.addEventListener("open",()=>{clearTimeout(timer);resolve()},{once:true});
    socket.addEventListener("error",()=>{clearTimeout(timer);reject(new Error("Browser socket failed"))},{once:true});
  });
  const origin=new URL(url).origin;
  let seq=1,registrationId;
  socket.addEventListener("message",({data})=>{
    const msg=JSON.parse(data);
    if(msg.method==="ServiceWorker.workerRegistrationUpdated"){
      const registration=msg.params.registrations.find(r=>!r.isDeleted&&r.scopeURL===origin+"/circle/");
      if(registration)registrationId=registration.registrationId;
    }
  });
  const call=(method,params={})=>send(socket,seq++,method,params);
  const evaluate=async expression=>{
    const out=await call("Runtime.evaluate",{expression,awaitPromise:true,returnByValue:true});
    if(out.exceptionDetails)throw Error("Browser evaluation failed");
    return out.result?.value;
  };
  await call("Browser.grantPermissions",{origin,permissions:["notifications"]});
  await call("ServiceWorker.enable");
  const ready=await evaluate('(async()=>{await navigator.serviceWorker.register("/circle/sw.mjs",{type:"module",scope:"/circle/"}); const r=await navigator.serviceWorker.ready; return r.scope})()');
  if(ready!==origin+"/circle/")throw Error("Unexpected service worker scope");
  for(let n=0;n<100&&!registrationId;n++)await delay(100);
  if(!registrationId)throw Error("Service worker registration id missing");
  // DevTools test delivery, not a real remote push or permission prompt.
  await call("ServiceWorker.deliverPushMessage",{origin,registrationId,data:JSON.stringify({v:1,kind:"circle_update"})});
  let notices=[];
  for(let n=0;n<100;n++){
    notices=await evaluate('(async()=>{const r=await navigator.serviceWorker.ready;return (await r.getNotifications()).map(n=>({title:n.title,body:n.body,tag:n.tag,data:n.data}))})()');
    if(notices.some(n=>n.tag==="anchor-circle-update"))break;
    await delay(100);
  }
  if(notices.length!==1||notices[0].title!=="Eden Anchor"||
    notices[0].body!=="Open Anchor to check your circle."||notices[0].tag!=="anchor-circle-update"||
    notices[0].data!=null)throw Error("Unexpected notification content");
  await evaluate('(async()=>{const r=await navigator.serviceWorker.ready;for(const n of await r.getNotifications())n.close();return r.unregister()})()');
  console.log("PASS: actual Chromium service worker accepted synthetic wake and displayed a generic notice.");
}finally{
  socket?.close();
  if(chrome&&chrome.exitCode===null){chrome.kill("SIGTERM");await Promise.race([new Promise(r=>chrome.once("exit",r)),delay(1000)]);if(chrome.exitCode===null)chrome.kill("SIGKILL")}
  await new Promise(r=>server.close(r));await rm(profile,{recursive:true,force:true,maxRetries:3});
}
