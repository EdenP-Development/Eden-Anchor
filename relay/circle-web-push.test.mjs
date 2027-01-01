import {test} from "node:test";
import assert from "node:assert/strict";
import {validCircleWake,circleNotice,openCircleHome,installCirclePushHandler} from "./circle-web-push.mjs";

const origin="https://example.invalid", home=origin+"/circle/web";
const wake=JSON.stringify({v:1,kind:"circle_update"});
test("only versioned generic wake is accepted",()=>{
  assert.equal(validCircleWake(wake),true);
  for(const value of [undefined,null,{}, "", "{", "null", "[]", "1", " ".repeat(97),
    JSON.stringify({v:2,kind:"circle_update"}), JSON.stringify({v:1,kind:"love"}),
    JSON.stringify({v:"1",kind:"circle_update"})]) assert.equal(validCircleWake(value),false);
});
test("rejects any extra message, identity or URL fields",()=>{
  for(const field of ["sender","body","url","medication","pairId","eventId","token"]){
    assert.equal(circleNotice(JSON.stringify({v:1,kind:"circle_update",[field]:"synthetic"})),null);
  }
  assert.deepEqual(circleNotice(wake),{title:"Eden Anchor",options:{
    body:"Open Anchor to check your circle.",tag:"anchor-circle-update"}});
});
test("focuses only exact clean Circle home",async()=>{
  const seen=[];
  const client=url=>({url,focus:async()=>seen.push(url)});
  await openCircleHome({matchAll:async opts=>{
    assert.equal(opts.type,"window");
    return [client(origin+"/circle/invite#private"),client(home+"?private=1"),client(home+"#private"),
      client("https://other.invalid/circle/web"),client(home)];
  },openWindow:async url=>seen.push("opened:"+url)},origin);
  assert.deepEqual(seen,[home]);
});
test("opens only fixed same-origin home when no window matches",async()=>{
  let opened;
  await openCircleHome({matchAll:async()=>[{url:origin+"/circle/invite#private",
    focus:async()=>assert.fail("Do not focus invite")}],openWindow:async url=>{opened=url}},origin);
  assert.equal(opened,home);
});
test("failed focus falls back to fixed home",async()=>{
  let opened;
  await openCircleHome({matchAll:async()=>[{url:home,focus:async()=>{throw Error("unavailable")}}],
    openWindow:async url=>{opened=url}},origin);
  assert.equal(opened,home);
});
function fixture(){
  const handlers={},shown=[],opened=[];
  installCirclePushHandler({addEventListener:(type,fn)=>{handlers[type]=fn},
    registration:{showNotification:async(title,options)=>shown.push({title,options})},
    clients:{matchAll:async()=>[],openWindow:async url=>opened.push(url)},location:{origin}});
  return {handlers,shown,opened};
}
test("push handler waits on generic notification and ignores bad data",async()=>{
  const f=fixture();let task;
  for(const data of [undefined,{text:()=>{throw Error("bad")}}, {text:()=>"{bad"},
    {text:()=>JSON.stringify({v:1,kind:"circle_update",body:"private"})}]){
    f.handlers.push({data,waitUntil:p=>{task=p}});
    await task;
  }
  assert.deepEqual(f.shown,[]);
  f.handlers.push({data:{text:()=>wake},waitUntil:p=>{task=p}});
  await task;assert.deepEqual(f.shown,[circleNotice(wake)]);
  assert.deepEqual(f.opened,[]);
});
test("notification click ignores unrelated tags and payload destinations",async()=>{
  const f=fixture();let closed=0,task;
  f.handlers.notificationclick({notification:{tag:"another",close:()=>closed++},
    waitUntil:()=>assert.fail("Unexpected navigation")});
  assert.equal(closed,0);
  f.handlers.notificationclick({notification:{tag:"anchor-circle-update",
    data:{url:"https://other.invalid"},close:()=>closed++},waitUntil:p=>{task=p}});
  await task;
  assert.equal(closed,1);assert.deepEqual(f.opened,[home]);
});
