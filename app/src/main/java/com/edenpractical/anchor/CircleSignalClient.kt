package com.edenpractical.anchor

import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom

internal enum class CircleRoute(val path:String) {
    SEND("/v1/circle/signals/send"), NEXT("/v1/circle/signals/next"), ACK("/v1/circle/signals/ack")
}
internal class CircleReply(val status:Int,val body:String) {
    override fun toString()="CircleReply(status=$status)"
}
internal fun interface CircleTransport {
    fun post(route:CircleRoute,credential:CircleCredential,body:JSONObject):CircleReply
}

/** Only for a trusted build-configured origin. No origin in settings/imports.
 * Not instantiated by the app yet; no live host or background work configured.
 */
internal class CircleHttpsTransport(origin:String):CircleTransport,CirclePairTransport {
    private val base=URI(origin).also {
        require(it.scheme=="https"&&it.host!=null&&it.rawUserInfo==null&&
            it.port==-1&&it.rawQuery==null&&it.rawFragment==null&&
            (it.rawPath.isNullOrEmpty()||it.rawPath=="/"))
    }
    override fun post(route:CircleRoute,credential:CircleCredential,body:JSONObject):CircleReply =
        postFixed(route.path,credential,body)
    override fun post(route:CirclePairRoute,credential:CircleCredential?,body:JSONObject):CircleReply {
        require((route in setOf(CirclePairRoute.ENROLL,CirclePairRoute.START,CirclePairRoute.ACCEPT_LINK_NEW,CirclePairRoute.ACCEPT_CODE_NEW))==(credential==null))
        return postFixed(route.path,credential,body,if(route==CirclePairRoute.PROFILE_REQUESTS)8192 else 4096)
    }
    private fun postFixed(path:String,credential:CircleCredential?,body:JSONObject,responseLimit:Int=4096):CircleReply {
        if(credential!=null)require(Regex("[a-f0-9]{64}").matches(credential.token))
        val bytes=body.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size<=1024)
        val connection=base.resolve(path).toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.useCaches=false
            connection.connectTimeout=8000
            connection.readTimeout=8000
            connection.requestMethod="POST"
            if(credential!=null)connection.setRequestProperty("Authorization","Bearer "+credential.token)
            connection.setRequestProperty("Content-Type","application/json")
            connection.setRequestProperty("Accept","application/json")
            connection.setRequestProperty("Cache-Control","no-store")
            connection.doOutput=true
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status=connection.responseCode
            require(status in 200..299||status in 400..599)
            require(connection.contentType?.substringBefore(';')?.trim()?.lowercase()=="application/json")
            val stream=if(status>=400)connection.errorStream else connection.inputStream
            val response=ByteArrayOutputStream()
            requireNotNull(stream).use { input->
                val buffer=ByteArray(512)
                while(true) {
                    val size=input.read(buffer)
                    if(size<0)break
                    require(response.size()+size<=responseLimit)
                    response.write(buffer,0,size)
                }
            }
            val decoded=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(response.toByteArray())).toString()
            return CircleReply(status,decoded)
        } finally { connection.disconnect() }
    }
}

internal enum class CircleClientResult { QUEUED, EMPTY, RECEIVED, STORED_ACK_PENDING, REJECTED, UNCONFIRMED }

/** Synchronous, called off the UI thread. Explicit caller actions only.
 * QUEUED means server acceptance, never delivered or read. No automatic resend.
 */
internal class CircleSignalClient(private val store:CircleLocalStore,private val transport:CircleTransport,
    private val clock:()->Long=System::currentTimeMillis) {
    companion object {
        private val id=Regex("[a-f0-9]{64}")
        private val lock=Any()
        private const val DAY=86_400_000L
        private fun eventId():String=ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it.toInt() and 255) }
        private fun JSONObject.exact(vararg names:String)=keys().asSequence().toSet()==names.toSet()
        private fun JSONObject.string(name:String)=opt(name) as? String ?: error("Invalid signal")
        private fun JSONObject.number(name:String):Long=when(val n=opt(name)){is Int->n.toLong();is Long->n;else->error("Invalid signal")}
        private fun parse(reply:CircleReply):JSONObject {
            require(reply.body.toByteArray(Charsets.UTF_8).size<=4096)
            val tokener=JSONTokener(reply.body)
            val obj=tokener.nextValue() as? JSONObject ?: error("Invalid signal")
            require(tokener.nextClean()=='\u0000')
            return obj
        }
        private fun isResult(reply:CircleReply,obj:JSONObject,status:Int,result:String)=
            reply.status==status&&obj.exact("result")&&obj.string("result")==result
    }
    fun send(pairId:String,kind:CircleSignal):CircleClientResult=synchronized(lock) {
        try {
            val now=clock()
            val credential=store.credentialForRequest(now)?:return@synchronized CircleClientResult.REJECTED
            val pair=store.pairs(now).firstOrNull { it.pairId==pairId }?:return@synchronized CircleClientResult.REJECTED
            if(!store.isCurrent(credential,pairId,pair.revision,now,false))return@synchronized CircleClientResult.REJECTED
            val body=JSONObject().put("createdAt",now).put("eventId",eventId()).put("kind",kind.wireKind)
                .put("pairId",pairId).put("revision",pair.revision)
            val reply=transport.post(CircleRoute.SEND,credential,body)
            val obj=parse(reply)
            if(reply.status==202&&obj.exact("result","expiresAt")&&obj.string("result")=="queued"&&
                obj.number("expiresAt")==now+DAY&&store.isCurrent(credential,pairId,pair.revision,clock(),false))
                CircleClientResult.QUEUED
            else CircleClientResult.UNCONFIRMED
        } catch (_:Exception) { CircleClientResult.UNCONFIRMED }
    }
    fun pollOne(onNewNote:((CircleInboxItem)->Unit)?=null):CircleClientResult=
        poll({true},null,onNewNote)

    /** Poll one event, refresh only its already-known pair before storage, then recheck
     * credential, revision and cancellation. No all-pair requests or automatic retry. */
    fun pollOneVerified(allowed:()->Boolean,refreshPair:(String)->CirclePairReply,
        onNewNote:((CircleInboxItem)->Unit)?=null):CircleClientResult=
        poll(allowed,refreshPair,onNewNote)

    private fun poll(allowed:()->Boolean,refreshPair:((String)->CirclePairReply)?,
        onNewNote:((CircleInboxItem)->Unit)?):CircleClientResult=synchronized(lock) {
        var durable=false
        try {
            if(!allowed())return@synchronized CircleClientResult.REJECTED
            val credential=store.credentialForRequest(clock())?:return@synchronized CircleClientResult.REJECTED
            val reply=transport.post(CircleRoute.NEXT,credential,JSONObject())
            if(!allowed())return@synchronized CircleClientResult.REJECTED
            val obj=parse(reply)
            if(isResult(reply,obj,200,"empty"))return@synchronized CircleClientResult.EMPTY
            if(reply.status!=200||!obj.exact("result","signal")||obj.string("result")!="available")
                return@synchronized CircleClientResult.UNCONFIRMED
            val s=obj.optJSONObject("signal")?:return@synchronized CircleClientResult.UNCONFIRMED
            require(s.exact("pairId","eventId","kind","revision","createdAt","expiresAt"))
            val item=CircleInboxItem(s.string("pairId"),s.string("eventId"),
                CircleSignal.entries.single { it.wireKind==s.string("kind") },s.number("revision"),
                s.number("createdAt"),s.number("expiresAt"))
            require(id.matches(item.pairId)&&id.matches(item.eventId))
            if(refreshPair!=null){
                if(!allowed()||!store.credentialCurrent(credential,clock())||
                    store.pairs(clock()).none { it.pairId==item.pairId })
                    return@synchronized CircleClientResult.REJECTED
                val fresh=refreshPair(item.pairId)
                if(fresh.outcome!=CirclePairOutcome.ACTIVE||fresh.pairId!=item.pairId||
                    fresh.revision!=item.revision||fresh.incomingPaused!=false)
                    return@synchronized CircleClientResult.REJECTED
            }
            if(!allowed())return@synchronized CircleClientResult.REJECTED
            val accepted=store.accept(item,clock(),credential)
            if(!accepted.mayAcknowledge)return@synchronized CircleClientResult.REJECTED
            durable=true
            // Only the first durable receipt can produce an alert; ACK retries do not.
            if(accepted==CircleAccept.STORED&&allowed()&&store.isCurrent(credential,item.pairId,item.revision,clock(),true))
                runCatching { onNewNote?.invoke(item) }
            if(!allowed()||!store.isCurrent(credential,item.pairId,item.revision,clock(),true))return@synchronized CircleClientResult.STORED_ACK_PENDING
            val ack=transport.post(CircleRoute.ACK,credential,JSONObject().put("pairId",item.pairId)
                .put("eventId",item.eventId).put("revision",item.revision))
            if(isResult(ack,parse(ack),200,"removed"))CircleClientResult.RECEIVED else CircleClientResult.STORED_ACK_PENDING
        } catch (_:Exception) { if(durable)CircleClientResult.STORED_ACK_PENDING else CircleClientResult.UNCONFIRMED }
    }
}
