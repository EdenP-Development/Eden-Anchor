import { DurableObject } from "cloudflare:workers";
import { makePrivateCircleService,privateOrigin,isCirclePost,publicCirclePage } from "./circle-service.mjs";
import { reply } from "./circle-signal-adapter.mjs";

// One coordination atom = one explicitly private family circle.
// This binding is not intended to serve independent public users in a global object.
export class PrivateAnchorCircle extends DurableObject {
  constructor(ctx,env){
    super(ctx,env);
    const storage=ctx.storage,sql=storage.sql;
    const db={
      run:(statement,...args)=>sql.exec(statement,...args).toArray(),
      get:(statement,...args)=>sql.exec(statement,...args).toArray()[0],
      transaction:fn=>storage.transactionSync(fn)
    };
    this.handle=makePrivateCircleService({db,origin:env.CIRCLE_ORIGIN,enabled:env.CIRCLE_ENABLED==="1",
      webEnabled:env.CIRCLE_WEB_ENABLED==="1",operatorKey:env.CIRCLE_OPERATOR_KEY,bootstrapGrant:env.CIRCLE_BOOTSTRAP_GRANT,selfServiceEnabled:env.CIRCLE_SELF_SERVICE_ENABLED==="1"});
  }
  // HTTP-shaped flow keeps Request body streaming and Response headers intact.
  async fetch(request){return this.handle(request)}
}

export default {
  async fetch(request,env){
    try{
      const url=new URL(request.url),enabled=env.CIRCLE_ENABLED==="1",webEnabled=env.CIRCLE_WEB_ENABLED==="1";
      if(!enabled||privateOrigin(env.CIRCLE_ORIGIN)!==url.origin||url.search||url.hash)return reply("unavailable",404);
      if(request.method==="GET")return publicCirclePage(request,{origin:env.CIRCLE_ORIGIN,enabled,webEnabled,fingerprint:env.CIRCLE_SIGNING_FINGERPRINT});
      if(request.method!=="POST")return reply("invalid",405);
      if(!isCirclePost(url.pathname,webEnabled,env.CIRCLE_SELF_SERVICE_ENABLED==="1"))return reply("unavailable",404);
      if(!env.ANCHOR_PRIVATE_CIRCLE)return reply("unavailable",503);
      return await env.ANCHOR_PRIVATE_CIRCLE.getByName("private-family-circle-v1").fetch(request);
    }catch{return reply("unavailable",503)}
  }
};

