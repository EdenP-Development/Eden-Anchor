// Strict allowlist, static same-origin bytes only. No session state, file lookup or redirects.
import {WEB_ASSETS} from "./circle-web-assets.generated.mjs";
import {ICON192,ICON512} from "./circle-web-icons.mjs";
import {privateOrigin} from "./circle-origin.mjs";
const headers={"cache-control":"no-store","referrer-policy":"no-referrer","x-content-type-options":"nosniff",
  "cross-origin-resource-policy":"same-origin","permissions-policy":"camera=(), microphone=(), geolocation=()",
  "content-security-policy":"default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; manifest-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'"};
const icons=new Map([["/circle/web/icon-192.png",ICON192],["/circle/web/icon-512.png",ICON512]]);
export function serveCircleWebAsset(request,{origin,enabled=false,webEnabled=false}){
  const u=new URL(request.url);
  if(enabled!==true||webEnabled!==true||privateOrigin(origin)!==u.origin||u.search||u.hash||request.method!=="GET")return null;
  const path=u.pathname==="/circle/invite"?"/circle/web":u.pathname;
  if(icons.has(path))return new Response(Uint8Array.from(atob(icons.get(path)),c=>c.charCodeAt(0)),{
    headers:{...headers,"content-type":"image/png"}});
  if(!Object.hasOwn(WEB_ASSETS,path))return null;
  const asset=WEB_ASSETS[path];
  return new Response(asset.body,{headers:{...headers,"content-type":asset.mime}});
}
