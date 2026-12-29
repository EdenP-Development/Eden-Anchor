import { DurableObject } from "cloudflare:workers";
import { handlePilot } from "./pilot.mjs";
import { sendFcm } from "./fcm.mjs";

// One explicitly configured recipient in this private pilot. No public pairing endpoint.
export class PilotRecipient extends DurableObject {
  constructor(ctx,env){
    super(ctx,env);
    this.sql=ctx.storage.sql;
    this.sql.exec("CREATE TABLE IF NOT EXISTS attempts (id TEXT PRIMARY KEY, at INTEGER NOT NULL)");
  }
  claim(id,now){
    // Synchronous SQL statements, no await between check and write in the per-recipient DO.
    this.sql.exec("DELETE FROM attempts WHERE at < ?",now-7*86400000);
    if(this.sql.exec("SELECT id FROM attempts WHERE id=?",id).toArray().length)return "duplicate";
    const latest=this.sql.exec("SELECT MAX(at) AS last FROM attempts").one().last;
    const day=Math.floor(now/86400000)*86400000;
    const count=this.sql.exec("SELECT COUNT(*) AS n FROM attempts WHERE at >= ?",day).one().n;
    if(count>=10||(latest!==null&&now-latest<300000))return "limited";
    this.sql.exec("INSERT INTO attempts (id,at) VALUES (?,?)",id,now);
    return "claimed";
  }
}
export default {
  async fetch(request,env){
    if(!env.PILOT_RECIPIENT_TOKEN||!env.FCM_SERVICE_ACCOUNT||!env.PILOT_SEND_KEY)
      return Response.json({result:"not_configured"},{status:503,headers:{"cache-control":"no-store"}});
    return handlePilot(request,{
      sendKey:env.PILOT_SEND_KEY,
      claim:(id,now)=>env.PILOT_RECIPIENT.getByName("private-pilot-recipient").claim(id,now),
      send:payload=>sendFcm(env.FCM_SERVICE_ACCOUNT,env.PILOT_RECIPIENT_TOKEN,payload)
    });
  }
};
