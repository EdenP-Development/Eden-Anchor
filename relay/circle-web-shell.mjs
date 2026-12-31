// Unrouted synthetic shell. No service worker, background polling, analytics or custom data.
import {makeCircleShellClient,signalLabels} from "./circle-web-shell-client.mjs";
import {makeWebInbox,makeIndexedDbInbox} from "./circle-web-inbox.mjs";
import {parseWebInvite} from "./circle-web-client.mjs";
const $=id=>document.getElementById(id);
const setNotice=text=>{$("notice").textContent=text};
const origin=location.origin;
$("install").hidden=matchMedia("(display-mode: standalone)").matches||navigator.standalone===true;
let invite=parseWebInvite(location.href,origin)?location.href:null;
if(location.hash)history.replaceState(null,"",location.pathname);
let client,store,inbox,state=null,busy=false,confirmedAction=null;
function render(s){
  state=s;
  const connected=s?.result==="connected";
  $("connection").textContent=connected?(s.incomingPaused?"Connected · incoming notes paused":"Connected"):
    s?.result==="unconfirmed"?"Couldn't confirm your connection":"Not connected";
  $("connected").hidden=!connected;$("join").hidden=connected||!invite;
  $("waiting").hidden=connected||!!invite;$("forget").hidden=connected;
  $("notes").replaceChildren();$("empty").hidden=false;
  $("empty").textContent="No notes saved yet.";
  if(connected){
    invite=null;
    $("pause").textContent=s.incomingPaused?"Resume incoming notes":"Pause incoming notes";
  }
}
async function show(s){
  render(s);
  if(s?.result!=="connected"||!store)return;
  try{
    const notes=await store.list(s.scope,Date.now());
    if(state!==s)return;
    const rows=notes.map(n=>{
      const li=document.createElement("li"),time=document.createElement("time");
      li.textContent=signalLabels[n.kind];
      time.dateTime=new Date(n.createdAt).toISOString();
      time.textContent=new Date(n.createdAt).toLocaleString(undefined,{dateStyle:"medium",timeStyle:"short"});
      li.append(time);return li;
    });
    $("notes").replaceChildren(...rows);$("empty").hidden=!!rows.length;
  }catch{$("empty").textContent="Couldn't open your saved notes."}
}
function disable(value){for(const b of document.querySelectorAll("button"))b.disabled=value}
async function run(fn){
  if(busy||!client)return;busy=true;disable(true);
  try{await fn()}catch{setNotice("Something didn't go through. Try checking your connection again.")}
  finally{busy=false;disable(false)}
}
async function refresh(recover=false){
  let s=await client.status();
  if(recover&&s.result==="not_connected"){
    const r=await client.recover();
    if(r.result==="connected"||r.result==="unconfirmed")s=r;
  }
  await show(s);return s;
}
$("accept").addEventListener("click",()=>run(async()=>{
  setNotice("Connecting…");
  const s=await client.join(invite,true);
  if(s.result==="connected"){await show(s);setNotice("You're connected.");return}
  if(s.result==="invalid_invite"){invite=null;await show({result:"not_connected"});setNotice("That invitation isn't available anymore. Ask for a new one.");return}
  setNotice(s.result==="limited"?"Give it a moment, then try again.":"Couldn't confirm your connection. Check again before retrying.");
  await show(s);
}));
$("decline").addEventListener("click",()=>{invite=null;render({result:"not_connected"});setNotice("That's okay. You can open an invitation later.")});
$("retry").addEventListener("click",()=>run(async()=>{setNotice("");const s=await refresh(true);if(s.result!=="connected")setNotice("If you're still not connected, ask for a fresh invitation.")}));
for(const b of document.querySelectorAll("[data-kind]"))b.addEventListener("click",()=>run(async()=>{
  const r=await client.send(b.dataset.kind);
  setNotice(r.result==="queued"?"Your note is ready for them to check.":r.result==="limited"?"Give it a little time before sending another.":"Couldn't confirm that note was sent. Check before sending again.");
  await refresh();
}));
$("check").addEventListener("click",()=>run(async()=>{
  const s=await refresh();
  if(s.result!=="connected"){setNotice("Couldn't confirm your connection.");return}
  if(s.incomingPaused){setNotice("Incoming notes are paused.");return}
  if(!inbox){setNotice("Notes can't be saved on this device right now.");return}
  const r=await inbox.check();
  await refresh();
  setNotice(r.result==="saved"?"A little note for you.":r.result==="already_saved"?"That note is already here.":r.result==="empty"?"Nothing new right now.":r.result==="not_saved"?"Couldn't save that note. You can check again.":"Couldn't confirm new notes. Try again.");
}));
$("pause").addEventListener("click",()=>run(async()=>{
  if(state?.result!=="connected")return;
  const s=await client.pause(!state.incomingPaused);await show(s);
  setNotice(s.result==="connected"?(s.incomingPaused?"Incoming notes are paused.":"Incoming notes are back on."):"Couldn't confirm that change.");
}));
function ask(title,body,label,action){
  $("confirm-title").textContent=title;$("confirm-body").textContent=body;$("confirm-action").textContent=label;
  confirmedAction=action;$("confirm").showModal();
}
$("cancel").addEventListener("click",()=>{$("confirm").close();confirmedAction=null});
$("confirm").addEventListener("cancel",()=>{confirmedAction=null});
$("confirm-action").addEventListener("click",()=>{
  const action=confirmedAction;confirmedAction=null;$("confirm").close();if(action)run(action);
});
async function clearSaved(){
  if(!store)return false;
  try{await store.clear();return true}catch{return false}
}
$("disconnect").addEventListener("click",()=>ask("Disconnect?","This ends the connection for both people and removes saved notes from this device.","Disconnect",async()=>{
  const r=await client.disconnect();
  if(r.result!=="disconnected"){await show({result:"unconfirmed"});setNotice("Couldn't confirm disconnection. Check again.");return}
  const cleared=await clearSaved();await show({result:"not_connected"});
  setNotice(cleared?"You're disconnected.":"You're disconnected. Saved notes could not be cleared.");
}));
$("forget").addEventListener("click",()=>ask("Forget this connection?","This removes the connection and saved notes on this device. It does not disconnect the other person from the service.","Forget",async()=>{
  const r=await client.forget(),cleared=await clearSaved();
  invite=null;await show(r.result==="forgotten"?{result:"not_connected"}:{result:"unconfirmed"});
  setNotice(r.result==="forgotten"&&cleared?"This device's connection was forgotten.":"Couldn't confirm that everything was cleared.");
}));
try{
  client=makeCircleShellClient({origin});
  try{store=makeIndexedDbInbox();inbox=makeWebInbox({origin,store})}catch{}
  run(async()=>{await refresh(!invite)});
  document.addEventListener("visibilitychange",()=>{if(!document.hidden)run(()=>refresh())});
}catch{render({result:"unconfirmed"});setNotice("This connection isn't available here.")}
