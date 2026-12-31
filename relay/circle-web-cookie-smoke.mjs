// Local-only HTTPS Chromium verification, no real endpoint or credentials.
import assert from "node:assert/strict";
import {createServer} from "node:https";
import {spawn,execFileSync} from "node:child_process";
import {createHash,X509Certificate} from "node:crypto";
import {DatabaseSync} from "node:sqlite";
import {mkdtemp,readFile,rm} from "node:fs/promises";
import {tmpdir} from "node:os";
import {join} from "node:path";
import {fileURLToPath} from "node:url";
import {setTimeout as delay} from "node:timers/promises";
import {CircleDeviceRegistry} from "./circle-device-registry.mjs";
import {CircleLedger} from "./circle-ledger.mjs";
import {CirclePairing} from "./circle-pairing.mjs";
import {makePrivateCircleService,publicCirclePage} from "./circle-service.mjs";
const shell=process.env.ANCHOR_SHELL_SMOKE==="1";
const origin="https://anchor.test",dir=fileURLToPath(new URL(".",import.meta.url));
const profile=await mkdtemp(join(tmpdir(),"anchor-cookie-smoke-"));
const db=new DatabaseSync(":memory:");
const storage={run:(s,...a)=>db.prepare(s).run(...a),get:(s,...a)=>db.prepare(s).get(...a),
  transaction(fn){db.exec("BEGIN IMMEDIATE");try{const r=fn();db.exec("COMMIT");return r}catch(e){db.exec("ROLLBACK");throw e}}};
let chrome,socket,server,dropped=0,sent=0,serverFailure=false;
const statuses=[];
function send(ws,id,method,params={}){
  return new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>{ws.removeEventListener("message",onMessage);reject(new Error("Browser protocol timed out"))},4000);
    function onMessage({data}){
      try{const msg=JSON.parse(data);if(msg.id!==id)return;
        clearTimeout(timer);ws.removeEventListener("message",onMessage);
        if(msg.error)reject(new Error("Browser protocol error"));else resolve(msg.result);
      }catch(e){clearTimeout(timer);ws.removeEventListener("message",onMessage);reject(e)}
    }
    ws.addEventListener("message",onMessage);ws.send(JSON.stringify({id,method,params}));
  });
}
try{
  const keyPath=join(profile,"key.pem"),certPath=join(profile,"cert.pem");
  execFileSync("openssl",["req","-x509","-newkey","rsa:2048","-nodes","-days","1","-subj","/CN=anchor.test",
    "-addext","subjectAltName=DNS:anchor.test","-keyout",keyPath,"-out",certPath],{stdio:"ignore"});
  const [key,cert]=await Promise.all([readFile(keyPath),readFile(certPath)]);
  const pin=createHash("sha256").update(new X509Certificate(cert).publicKey.export({type:"spki",format:"der"})).digest("base64");
  const registry=new CircleDeviceRegistry(storage),ledger=new CircleLedger(storage),pairing=new CirclePairing(registry,ledger);
  const first=await registry.issue(Date.now()),invite=await pairing.create({token:first.token,now:Date.now(),consent:true,link:true});
  assert.equal(invite.result,"open");
  const native=makePrivateCircleService({db:storage,origin,enabled:true,webEnabled:true});
  const files=new Map([["/",["circle-web-cookie-smoke.html","text/html; charset=utf-8"]],
    ["/circle-web-cookie-smoke-page.mjs",["circle-web-cookie-smoke-page.mjs","text/javascript; charset=utf-8"]]]);
  server=createServer({key,cert},async(req,res)=>{
    try{
      if(req.headers.host!=="anchor.test"){res.writeHead(400).end();return}
      if(req.method==="GET"&&files.has(req.url)){
        const [name,mime]=files.get(req.url);
        res.writeHead(200,{"content-type":mime,"cache-control":"no-store","referrer-policy":"no-referrer",
          "content-security-policy":"default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'"});
        res.end(await readFile(join(dir,name)));return;
      }
      if(shell&&req.method==="GET"){
        const response=publicCirclePage(new Request(origin+req.url),{origin,enabled:true,webEnabled:true});
        for(const [k,v] of response.headers)res.setHeader(k,v);
        res.writeHead(response.status);res.end(Buffer.from(await response.arrayBuffer()));return;
      }
      if(req.method!=="POST"||!req.url.startsWith("/v1/web/")){res.writeHead(404).end();return}
      const chunks=[];let size=0;
      for await(const chunk of req){size+=chunk.length;if(size>2048){req.destroy();return}chunks.push(chunk)}
      const response=await native(new Request(origin+req.url,{method:"POST",headers:req.headers,body:Buffer.concat(chunks)}));
      statuses.push(req.url.slice(8)+":"+response.status);
      if(req.url==="/v1/web/accept"&&response.status===201){
        // Simulate loss after transaction has committed, before response headers.
        dropped++;req.socket.destroy();return;
      }
      if(req.url==="/v1/web/send"&&response.status===202){
        const status=await native(new Request(origin+"/v1/circle/signals/next",{method:"POST",headers:{"content-type":"application/json",
          authorization:"Bearer "+first.token},body:"{}"}));
        const note=await status.json();assert.equal(note.signal?.kind,shell?"love":"heart");sent++;
      }
      for(const [k,v] of response.headers)if(k!=="set-cookie")res.setHeader(k,v);
      const cookies=response.headers.getSetCookie();if(cookies.length)res.setHeader("set-cookie",cookies);
      res.writeHead(response.status);res.end(Buffer.from(await response.arrayBuffer()));
    }catch{serverFailure=true;if(!res.headersSent)res.writeHead(500);res.end()}
  });
  await new Promise((resolve,reject)=>{server.once("error",reject);server.listen(0,"127.0.0.1",resolve)});
  const port=server.address().port,url=origin+(shell?"/circle/invite":"/")+"#"+invite.inviteId+"."+invite.secret;
  const binary=process.env.CHROME_BIN||"google-chrome";
  chrome=spawn(binary,["--headless","--no-first-run","--disable-gpu","--disable-dev-shm-usage","--disable-background-networking",
    "--no-proxy-server","--host-resolver-rules=MAP anchor.test 127.0.0.1:"+port,
    "--ignore-certificate-errors-spki-list="+pin,
    "--remote-debugging-port=0","--remote-debugging-address=127.0.0.1","--user-data-dir="+profile,url],
    {stdio:["ignore","ignore","ignore"]});
  let launchError,debugPort;
  chrome.on("error",()=>{launchError=true});
  for(let i=0;i<100&&!debugPort;i++){
    if(launchError||chrome.exitCode!==null)throw new Error("Chrome launch failed");
    try{debugPort=Number((await readFile(join(profile,"DevToolsActivePort"),"utf8")).split("\n")[0])}catch{}
    if(!debugPort)await delay(100);
  }
  if(!debugPort)throw new Error("Chrome debugging endpoint unavailable");
  let target;
  for(let i=0;i<100&&!target;i++){
    const r=await fetch("http://127.0.0.1:"+debugPort+"/json/list",{signal:AbortSignal.timeout(3000)});
    target=(await r.json()).find(x=>x.type==="page"&&x.url.startsWith(origin+"/"));
    if(!target)await delay(100);
  }
  if(!target)throw new Error("Synthetic page not found");
  socket=new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(new Error("Browser socket timeout")),4000);
    socket.addEventListener("open",()=>{clearTimeout(timer);resolve()},{once:true});
    socket.addEventListener("error",()=>{clearTimeout(timer);reject(new Error("Browser socket failed"))},{once:true});
  });
  let result="";
  if(shell){
    let sequence=0;
    const evaluate=async expression=>(await send(socket,++sequence,"Runtime.evaluate",{expression,returnByValue:true,awaitPromise:true}))?.result?.value;
    const waitFor=async(expression,label)=>{
      for(let i=0;i<100;i++){
        if(await evaluate(expression))return;
        await delay(100);
      }
      throw new Error("Shell check failed: "+label);
    };
    await send(socket,++sequence,"Emulation.setDeviceMetricsOverride",{width:390,height:844,deviceScaleFactor:1,mobile:true});
    await waitFor("document.getElementById('join') && !document.getElementById('join').hidden && !document.getElementById('accept')?.disabled","invitation visible");
    assert.equal(await evaluate("location.hash === ''"),true);
    assert.equal(await evaluate(`(async()=>{const r=await fetch(document.querySelector('link[rel=manifest]').href);
      const m=await r.json();if(!r.ok||m.start_url!=="/circle/web"||m.display!=="standalone")return false;
      for(const icon of m.icons){const b=await createImageBitmap(await (await fetch(icon.src)).blob());
        if(icon.sizes!==b.width+"x"+b.height)return false;b.close()}return true})()`),true);
    await evaluate("document.getElementById('accept').click()");
    await waitFor("document.getElementById('connected') && !document.getElementById('connected').hidden && !document.querySelector('[data-kind=love]')?.disabled","connected after dropped confirmation");
    assert.equal(await evaluate("!document.cookie.includes('__Host-Anchor')"),true);
    assert.equal(await evaluate("document.documentElement.scrollWidth <= innerWidth"),true);
    await evaluate("document.querySelector('[data-kind=love]').click()");
    await waitFor("document.getElementById('notice').textContent.includes('ready for them') && !document.getElementById('check').disabled","quick love note");
    const pairStatus=await native(new Request(origin+"/v1/circle/pair/status",{method:"POST",
      headers:{"content-type":"application/json",authorization:"Bearer "+first.token},body:JSON.stringify({pairId:invite.inviteId})}));
    const pair=await pairStatus.json();assert.equal(pair.result,"active");
    const incoming=await native(new Request(origin+"/v1/circle/signals/send",{method:"POST",
      headers:{"content-type":"application/json",authorization:"Bearer "+first.token},body:JSON.stringify({
        pairId:invite.inviteId,eventId:"8".repeat(64),revision:pair.revision,kind:"thinking_of_you",createdAt:Date.now()})}));
    assert.equal(incoming.status,202);
    await evaluate("document.getElementById('check').click()");
    await waitFor("document.getElementById('notes').textContent.includes('Thinking of you') && !document.getElementById('check').disabled","received and saved note");
    await evaluate("document.querySelector('details').open=true;document.getElementById('pause').click()");
    await waitFor("document.getElementById('pause').textContent.includes('Resume') && !document.getElementById('pause').disabled","pause");
    await evaluate("document.getElementById('pause').click()");
    await waitFor("document.getElementById('pause').textContent.includes('Pause') && !document.getElementById('pause').disabled","resume");
    await evaluate("document.getElementById('disconnect').click()");
    await waitFor("document.getElementById('confirm').open","disconnect confirmation");
    await evaluate("document.getElementById('confirm-action').click()");
    await waitFor("document.getElementById('notice').textContent.endsWith('re disconnected.') && document.getElementById('connected').hidden","disconnected and cleared");
    result="PASS: mobile shell, manifest/icons, invite recovery, I love you, scoped notes, pause, resume, disconnect";
  }else{

  for(let i=0;i<150;i++){
    try{const r=await send(socket,i+1,"Runtime.evaluate",{expression:"document.getElementById('result')?.textContent",returnByValue:true});
      result=r?.result?.value??""}catch{result=""} // reload may replace execution context
    if(result.startsWith("PASS:")||result.startsWith("FAIL:"))break;
    await delay(100);
  }
  if(!result.startsWith("PASS:"))throw new Error("HTTPS cookie smoke did not pass: "+result+
    " | request statuses "+statuses.join(",")+"; dropped="+dropped+"; serverFailure="+serverFailure);
  }
  assert.equal(serverFailure,false);assert.equal(dropped,1);assert.equal(sent,1);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM circle_devices").get().n,2);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM circle_pairs WHERE state='revoked'").get().n,1);
  console.log(result);
}finally{
  socket?.close();
  if(chrome&&chrome.exitCode===null){chrome.kill("SIGTERM");await Promise.race([new Promise(r=>chrome.once("exit",r)),delay(1000)]);if(chrome.exitCode===null)chrome.kill("SIGKILL")}
  if(server){server.closeAllConnections();await new Promise(r=>server.close(r))}
  db.close();await rm(profile,{recursive:true,force:true,maxRetries:3});
}

