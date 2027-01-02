// Local-only browser smoke, no live Circle connection or credentials.
import {createServer} from "node:http";
import {spawn} from "node:child_process";
import {mkdtemp,readFile,rm} from "node:fs/promises";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {fileURLToPath} from "node:url";
import {setTimeout as delay} from "node:timers/promises";
const dir=fileURLToPath(new URL(".",import.meta.url));
const names=new Map([
  ["/",["circle-web-inbox-smoke.html","text/html; charset=utf-8"]],
  ["/circle-web-inbox.mjs",["circle-web-inbox.mjs","text/javascript; charset=utf-8"]]
]);
const server=createServer(async(req,res)=>{
  const item=names.get(req.url);
  if(req.method!=="GET"||!item){res.writeHead(404).end();return}
  try{const bytes=await readFile(join(dir,item[0]));res.writeHead(200,{"content-type":item[1],"cache-control":"no-store"});res.end(bytes)}
  catch{res.writeHead(500).end()}
});
const profile=await mkdtemp(join(tmpdir(),"anchor-inbox-smoke-"));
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
  const url="http://127.0.0.1:"+server.address().port+"/";
  const binary=process.env.CHROME_BIN||"google-chrome";
  chrome=spawn(binary,["--headless","--no-first-run","--disable-gpu","--disable-dev-shm-usage","--disable-background-networking",
    "--remote-debugging-port=0","--remote-debugging-address=127.0.0.1","--user-data-dir="+profile,url],
    {stdio:["ignore","ignore","pipe"]});
  let launchError,diagnostic="";
  chrome.on("error",e=>{launchError=e});chrome.stderr.on("data",data=>{diagnostic=(diagnostic+data.toString()).slice(-2000)});
  let port;
  // Hosted runners may take longer to start Chrome. Keep the gate bounded and
  // expose startup-only diagnostics if the browser never becomes available.
  for(let i=0;i<300&&!port;i++){
    if(launchError||chrome.exitCode!==null)throw new Error("Chrome launch failed: "+(launchError?.message||diagnostic));
    try{port=Number((await readFile(join(profile,"DevToolsActivePort"),"utf8")).split("\n")[0])}catch{}
    if(!port)await delay(100);
  }
  if(!port)throw new Error("Chrome debugging endpoint unavailable after 30s; stderr: "+diagnostic);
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
  let result="";
  for(let i=0;i<100;i++){
    const r=await send(socket,i+1,"Runtime.evaluate",{expression:"document.getElementById('result')?.textContent",returnByValue:true});
    result=r?.result?.value??"";
    if(result.startsWith("PASS:")||result.startsWith("FAIL:"))break;
    await delay(100);
  }
  if(!result.startsWith("PASS:"))throw new Error("IndexedDB smoke did not pass: "+result);
  console.log(result);
}finally{
  socket?.close();
  if(chrome&&chrome.exitCode===null){chrome.kill("SIGTERM");await Promise.race([new Promise(r=>chrome.once("exit",r)),delay(1000)]);if(chrome.exitCode===null)chrome.kill("SIGKILL")}
  await new Promise(r=>server.close(r));await rm(profile,{recursive:true,force:true,maxRetries:3});
}
