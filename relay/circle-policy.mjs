// Synthetic domain policy only. NOT a live endpoint or authentication implementation.
// authenticatedSender and pair MUST come from verified server-side identity/storage,
// never from event JSON. Integrate with an atomic grant/replay claim before delivery.
const ID=/^[a-f0-9]{64}$/;
// A label is rendered only for a signal chosen by the sending person. Not a generated personal note.
const LABELS=Object.freeze({
  thinking_of_you:"I'm thinking of you",
  love:"I love you",
  hug:"Sending you a hug",
  here_for_you:"I'm here for you",
  talk_when_free:"Let's talk when we're free",
  heart:"❤️"
});
const KINDS=new Set(Object.keys(LABELS));
export const connectionText=kind=>KINDS.has(kind)?LABELS[kind]:null;
const sentKeys="createdAt,eventId,kind,pairId,revision";
const ttl=24*60*60*1000, skew=5*60*1000;
const id=x=>typeof x==="string"&&ID.test(x);
const safeTime=x=>Number.isSafeInteger(x)&&x>=0;

export function authorizeConnection({authenticatedSender,pair,event,now}) {
  if(!id(authenticatedSender)||!safeTime(now))return {result:"denied"};
  if(!event||typeof event!=="object"||Array.isArray(event)||
    Object.keys(event).sort().join(",")!==sentKeys||
    !id(event.eventId)||!id(event.pairId)||!KINDS.has(event.kind)||
    !safeTime(event.createdAt)||!Number.isSafeInteger(event.revision)||event.revision<1)
    return {result:"invalid"};
  if(event.createdAt>now+skew||now-event.createdAt>=ttl)return {result:"expired"};
  if(!pair||pair.id!==event.pairId||pair.revision!==event.revision||
    pair.active!==true||!Array.isArray(pair.members)||pair.members.length!==2)
    return {result:"denied"};
  const [a,b]=pair.members;
  if(!a||!b||!id(a.id)||!id(b.id)||a.id===b.id||
    ![a,b].every(m=>m.accepted===true&&m.connectionEnabled===true))
    return {result:"denied"};
  if(authenticatedSender!==a.id&&authenticatedSender!==b.id)
    return {result:"denied"};
  const recipient=authenticatedSender===a.id?b:a;
  if(recipient.paused!==false)return {result:"paused"};
  // Do not equate approval with a claimed, sent, delivered or read event.
  return {result:"eligible",recipientId:recipient.id,expiresAt:event.createdAt+ttl};
}
