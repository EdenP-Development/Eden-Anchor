// FCM HTTP v1. Server-only service account; no client credentials.
const TOKEN_URL="https://oauth2.googleapis.com/token";
const SCOPE="https://www.googleapis.com/auth/firebase.messaging";
const enc=new TextEncoder();
const b64url=bytes=>btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/,"");
const json64=value=>b64url(enc.encode(JSON.stringify(value)));
export async function sendFcm(accountJson,recipientToken,payload,{fetcher=fetch,now=Date.now}={}){
  const account=JSON.parse(accountJson);
  if(!/^[a-z][a-z0-9-]{4,29}$/.test(account.project_id??"")||
    typeof account.client_email!=="string"||typeof account.private_key!=="string"||
    typeof recipientToken!=="string"||!recipientToken.trim())return false;
  const pem=account.private_key.replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","").replace(/\s/g,"");
  const key=await crypto.subtle.importKey("pkcs8",Uint8Array.from(atob(pem),c=>c.charCodeAt(0)),
    {name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["sign"]);
  const t=Math.floor(now()/1000);
  const unsigned=json64({alg:"RS256",typ:"JWT"})+"."+json64({iss:account.client_email,scope:SCOPE,aud:TOKEN_URL,iat:t,exp:t+300});
  const signed=unsigned+"."+b64url(await crypto.subtle.sign("RSASSA-PKCS1-v1_5",key,enc.encode(unsigned)));
  const auth=await fetcher(TOKEN_URL,{method:"POST",headers:{"content-type":"application/x-www-form-urlencoded"},
    body:new URLSearchParams({grant_type:"urn:ietf:params:oauth:grant-type:jwt-bearer",assertion:signed}),redirect:"error"});
  if(!auth.ok)return false;
  const token=(await auth.json()).access_token;
  if(typeof token!=="string"||!token)return false;
  const result=await fetcher("https://fcm.googleapis.com/v1/projects/"+account.project_id+"/messages:send",{
    method:"POST",headers:{"content-type":"application/json",authorization:"Bearer "+token},redirect:"error",
    body:JSON.stringify({message:{token:recipientToken,notification:payload,android:{priority:"high",ttl:"300s",notification:{visibility:"PRIVATE"}}}})
  });
  return result.ok;
}
