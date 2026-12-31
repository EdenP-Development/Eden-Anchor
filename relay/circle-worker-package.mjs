// Build a deterministic, source-only upload inventory. No account, URL, secret,
// private profile, deployment action, migration or live configuration.
import {readFile} from "node:fs/promises";
import {createHash} from "node:crypto";
import {fileURLToPath} from "node:url";
import {resolve} from "node:path";
export const entry="circle-worker.mjs";
export const runtimeModules=Object.freeze([
  entry,"circle-service.mjs","circle-origin.mjs","circle-web-assets.mjs","circle-web-assets.generated.mjs",
  "circle-web-icons.mjs","circle-web-session.mjs","circle-device-registry.mjs","circle-ledger.mjs",
  "circle-pairing.mjs","circle-pairing-adapter.mjs","circle-signal-adapter.mjs","circle-policy.mjs"
].sort());
export async function buildWorkerReceipt(read=name=>readFile(new URL(name,import.meta.url))){
  const seen=new Set(),allowed=new Set(runtimeModules),modules=[];
  async function visit(name){
    if(seen.has(name))return;
    if(!allowed.has(name))throw new Error("Unexpected runtime module: "+name);
    seen.add(name);
    const bytes=await read(name),source=new TextDecoder("utf-8",{fatal:true}).decode(bytes);
    // Runtime modules use only static, single-line ESM imports/reexports. Disallow
    // dynamic import and require to keep this intentionally narrow inventory exact.
    if(/\bimport\s*\(|\brequire\s*\(/.test(source))throw new Error("Dynamic dependency in "+name);
    for(const line of source.split("\n")){
      if(!/^\s*(?:import\s|export\s+\{.*\}\s+from\s)/.test(line))continue;
      const match=line.match(/(?:from\s*|import\s*)["']([^"']+)["']/);
      if(!match)throw new Error("Unsupported module statement in "+name);
      const dep=match[1];
      if(dep==="cloudflare:workers"&&name===entry)continue;
      if(!/^\.\/[a-z0-9.-]+\.mjs$/.test(dep))throw new Error("Unexpected dependency in "+name);
      await visit(dep.slice(2));
    }
    modules.push({name,bytes:bytes.byteLength,sha256:createHash("sha256").update(bytes).digest("hex")});
  }
  await visit(entry);
  if(seen.size!==allowed.size)throw new Error("Unused or missing runtime module");
  modules.sort((a,b)=>a.name.localeCompare(b.name));
  return {format:1,entry,modules,totalBytes:modules.reduce((n,m)=>n+m.bytes,0),
    packageSha256:createHash("sha256").update(JSON.stringify(modules)).digest("hex")};
}
if(process.argv[1]&&resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  const receipt=await buildWorkerReceipt();
  console.log(JSON.stringify(receipt,null,2));
}
