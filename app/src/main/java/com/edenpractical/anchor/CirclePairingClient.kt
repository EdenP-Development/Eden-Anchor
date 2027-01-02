package com.edenpractical.anchor

import org.json.JSONObject
import org.json.JSONTokener

internal enum class CirclePairRoute(val path:String) {
    ENROLL("/v1/circle/enrollment/redeem"),
    CREATE_LINK("/v1/circle/invite/create-link"), ACCEPT_LINK("/v1/circle/invite/accept-link"),
    ACCEPT_LINK_NEW("/v1/circle/invite/accept-link-new"),
    CREATE_REQUEST("/v1/circle/invite/create-request"), ACCEPT_CODE("/v1/circle/invite/accept-code"),
    ACCEPT_CODE_NEW("/v1/circle/invite/accept-code-new"),
    CREATE("/v1/circle/invite/create"), JOIN("/v1/circle/invite/join"),
    INVITE_STATUS("/v1/circle/invite/status"), CONFIRM("/v1/circle/invite/confirm"),
    CANCEL("/v1/circle/invite/cancel"), PAIR_STATUS("/v1/circle/pair/status"),
    PAUSE("/v1/circle/pair/pause"), DISCONNECT("/v1/circle/pair/disconnect")
}
internal fun interface CirclePairTransport {
    fun post(route:CirclePairRoute,credential:CircleCredential?,body:JSONObject):CircleReply
}
internal enum class CirclePairOutcome {
    ENROLLED, LINKED, OPEN, JOINED, WAITING, ACTIVE, CLOSED, CANCELLED, PAUSED, RESUMED, UNCHANGED, REVOKED,
    DENIED, LIMITED, UNCONFIRMED
}
/** Sensitive response fields remain process-local. No logs, saved instance state, or imports.
 * A waiting or joined response is not consent from both people. A pair-status response is
 * authoritative for incoming pause and revision; a confirm response does not include pause.
 */
internal class CirclePairReply(val outcome:CirclePairOutcome,val credential:CircleCredential?=null,
    val inviteId:String?=null,val secret:String?=null,val comparisonCode:String?=null,
    val expiresAt:Long?=null,val confirmed:Boolean?=null,val pairId:String?=null,
    val revision:Long?=null,val incomingPaused:Boolean?=null,val friendCode:String?=null) {
    override fun toString()="CirclePairReply(outcome=$outcome)"
    fun pairState():CirclePair? =
        if(outcome in setOf(CirclePairOutcome.ACTIVE,CirclePairOutcome.LINKED)&&pairId!=null&&revision!=null&&incomingPaused!=null)
            CirclePair(pairId,revision,incomingPaused) else null
}

/** Off-main-thread, explicitly invoked protocol only. No persistence or automatic retries.
 * The controller must check the initiating credential/session before applying any response.
 */
internal class CirclePairingClient(private val transport:CirclePairTransport,private val clock:()->Long=System::currentTimeMillis) {
    companion object {
        private val id=Regex("[a-f0-9]{64}")
        private val code=Regex("[a-f0-9]{8}")
        private const val DAY=86_400_000L
        private const val WINDOW=900_000L
        private fun JSONObject.exact(vararg names:String)=keys().asSequence().toSet()==names.toSet()
        private fun JSONObject.string(name:String)=opt(name) as? String ?: error("Invalid pairing response")
        private fun JSONObject.number(name:String):Long=when(val value=opt(name)){
            is Int->value.toLong();is Long->value;else->error("Invalid pairing response")
        }
        private fun JSONObject.boolean(name:String)=opt(name) as? Boolean ?: error("Invalid pairing response")
        private fun JSONObject.identifier(name:String)=string(name).also { require(id.matches(it)) }
        private fun denied()=CirclePairReply(CirclePairOutcome.DENIED)
        private fun unknown()=CirclePairReply(CirclePairOutcome.UNCONFIRMED)
    }
    fun enroll(enrollmentCode:String,consent:Boolean)=if(consent&&(id.matches(enrollmentCode)||CircleSetupCode.valid(enrollmentCode)))
        request(CirclePairRoute.ENROLL,null,JSONObject().put("code",enrollmentCode).put("consent",true)) else denied()
    fun create(c:CircleCredential,consent:Boolean)=if(consent)
        request(CirclePairRoute.CREATE,c,JSONObject().put("consent",true)) else denied()
    fun createLink(c:CircleCredential,consent:Boolean)=if(consent)
        request(CirclePairRoute.CREATE_LINK,c,JSONObject().put("consent",true)) else denied()
    fun createRequest(c:CircleCredential,consent:Boolean)=if(consent)
        request(CirclePairRoute.CREATE_REQUEST,c,JSONObject().put("consent",true)) else denied()
    fun acceptCode(c:CircleCredential?,friendCode:String,consent:Boolean)=
        if(consent&&CircleFriendCode.valid(friendCode))
            request(if(c==null)CirclePairRoute.ACCEPT_CODE_NEW else CirclePairRoute.ACCEPT_CODE,c,
                JSONObject().put("friendCode",friendCode).put("consent",true)) else denied()
    fun acceptLink(c:CircleCredential?,inviteId:String,secret:String,consent:Boolean)=
        if(consent&&id.matches(inviteId)&&id.matches(secret))
            request(if(c==null)CirclePairRoute.ACCEPT_LINK_NEW else CirclePairRoute.ACCEPT_LINK,c,
                JSONObject().put("inviteId",inviteId).put("secret",secret).put("consent",true)) else denied()
    fun join(c:CircleCredential,secret:String,consent:Boolean)=if(consent&&id.matches(secret))
        request(CirclePairRoute.JOIN,c,JSONObject().put("secret",secret).put("consent",true)) else denied()
    fun inviteStatus(c:CircleCredential,inviteId:String)=withId(CirclePairRoute.INVITE_STATUS,c,"inviteId",inviteId)
    fun confirm(c:CircleCredential,inviteId:String,comparisonCode:String,consent:Boolean)=if(consent&&id.matches(inviteId)&&code.matches(comparisonCode))
        request(CirclePairRoute.CONFIRM,c,JSONObject().put("inviteId",inviteId).put("comparisonCode",comparisonCode).put("consent",true)) else denied()
    fun cancel(c:CircleCredential,inviteId:String)=withId(CirclePairRoute.CANCEL,c,"inviteId",inviteId)
    fun pairStatus(c:CircleCredential,pairId:String)=withId(CirclePairRoute.PAIR_STATUS,c,"pairId",pairId)
    fun pause(c:CircleCredential,pairId:String,paused:Boolean)=if(id.matches(pairId))
        request(CirclePairRoute.PAUSE,c,JSONObject().put("pairId",pairId).put("paused",paused)) else denied()
    fun disconnect(c:CircleCredential,pairId:String)=withId(CirclePairRoute.DISCONNECT,c,"pairId",pairId)
    private fun withId(route:CirclePairRoute,c:CircleCredential,key:String,value:String)=if(id.matches(value))
        request(route,c,JSONObject().put(key,value)) else denied()
    private fun request(route:CirclePairRoute,c:CircleCredential?,body:JSONObject):CirclePairReply {
        try {
            val started=clock()
            if(started<0||started>Long.MAX_VALUE-91*DAY)return denied()
            if(c!=null&&(!id.matches(c.token)||c.generation<1||c.expiresAt<=started))return denied()
            val response=transport.post(route,c,body)
            require(response.body.toByteArray(Charsets.UTF_8).size<=4096)
            val tokener=JSONTokener(response.body)
            val obj=tokener.nextValue() as? JSONObject ?: return unknown()
            require(tokener.nextClean()=='\u0000')
            val now=clock()
            require(now>=started&&now<=Long.MAX_VALUE-91*DAY)
            if(c!=null&&c.expiresAt<=now)return unknown()
            val result=obj.string("result")
            if(response.status==401||response.status==403)return if(obj.exact("result")&&result=="denied")denied() else unknown()
            if(response.status==429)return if(obj.exact("result")&&result in setOf("limited","unavailable"))CirclePairReply(CirclePairOutcome.LIMITED) else unknown()
            if(route==CirclePairRoute.ENROLL&&response.status==201&&result=="enrolled"){
                require(obj.exact("result","token","generation","expiresAt"))
                val expiration=obj.number("expiresAt")
                require(obj.number("generation")==1L&&expiration>now&&expiration<=now+91*DAY)
                return CirclePairReply(CirclePairOutcome.ENROLLED,credential=CircleCredential(obj.identifier("token"),1,expiration))
            }
            if(route in setOf(CirclePairRoute.ACCEPT_LINK_NEW,CirclePairRoute.ACCEPT_CODE_NEW)&&response.status==201&&result=="linked"){
                require(obj.exact("result","token","generation","expiresAt","pairId","revision"))
                val expiration=obj.number("expiresAt")
                val pairId=obj.identifier("pairId")
                val revision=obj.number("revision")
                require(obj.number("generation")==1L&&expiration>now&&expiration<=now+91*DAY&&
                    (route==CirclePairRoute.ACCEPT_CODE_NEW||pairId==body.getString("inviteId"))&&revision==2L)
                return CirclePairReply(CirclePairOutcome.LINKED,credential=CircleCredential(obj.identifier("token"),1,expiration),
                    pairId=pairId,revision=revision,incomingPaused=false)
            }
            if(response.status!=200)return unknown()
            fun expiry():Long=obj.number("expiresAt").also { require(it>now&&it<=now+WINDOW+SIDE_SKEW) }
            fun checkedId(key:String):String=obj.identifier(key).also {
                val requested=body.optString(key)
                require(requested.isEmpty()||requested==it)
            }
            return when(result){
                "open"->{
                    require(route in setOf(CirclePairRoute.CREATE,CirclePairRoute.CREATE_LINK,CirclePairRoute.CREATE_REQUEST,CirclePairRoute.INVITE_STATUS))
                    val creating=route in setOf(CirclePairRoute.CREATE,CirclePairRoute.CREATE_LINK,CirclePairRoute.CREATE_REQUEST)
                    val coded=route==CirclePairRoute.CREATE_REQUEST
                    require(if(coded)obj.exact("result","inviteId","expiresAt","secret","friendCode")
                        else if(creating)obj.exact("result","inviteId","expiresAt","secret") else obj.exact("result","inviteId","expiresAt"))
                    CirclePairReply(CirclePairOutcome.OPEN,inviteId=checkedId("inviteId"),
                        secret=if(creating)obj.identifier("secret") else null,expiresAt=expiry(),
                        friendCode=if(coded)obj.string("friendCode").also { require(CircleFriendCode.valid(it)) } else null)
                }
                "joined"->{
                    require(route==CirclePairRoute.JOIN||route==CirclePairRoute.INVITE_STATUS)
                    val status=route==CirclePairRoute.INVITE_STATUS
                    require(if(status)obj.exact("result","inviteId","comparisonCode","expiresAt","confirmed") else obj.exact("result","inviteId","comparisonCode","expiresAt"))
                    CirclePairReply(CirclePairOutcome.JOINED,inviteId=checkedId("inviteId"),
                        comparisonCode=obj.string("comparisonCode").also { require(code.matches(it)) },
                        expiresAt=expiry(),confirmed=if(status)obj.boolean("confirmed") else null)
                }
                "active"->{
                    val status=route==CirclePairRoute.PAIR_STATUS
                    require(status||route==CirclePairRoute.CONFIRM||route==CirclePairRoute.INVITE_STATUS||route==CirclePairRoute.ACCEPT_LINK||route==CirclePairRoute.ACCEPT_CODE)
                    require(if(status)obj.exact("result","pairId","revision","incomingPaused") else obj.exact("result","pairId","revision"))
                    val pairId=checkedId("pairId")
                    if(!status&&route!=CirclePairRoute.ACCEPT_CODE)require(pairId==body.getString("inviteId"))
                    val revision=obj.number("revision").also { require(it>=1&&(route!=CirclePairRoute.ACCEPT_CODE||it==2L)) }
                    CirclePairReply(CirclePairOutcome.ACTIVE,pairId=pairId,revision=revision,
                        incomingPaused=if(status)obj.boolean("incomingPaused") else null)
                }
                else->{
                    require(obj.exact("result"))
                    val allowed=when(route){
                        CirclePairRoute.CONFIRM->setOf("waiting")
                        CirclePairRoute.INVITE_STATUS,CirclePairRoute.PAIR_STATUS->setOf("closed")
                        CirclePairRoute.CANCEL->setOf("cancelled")
                        CirclePairRoute.PAUSE->if(body.getBoolean("paused"))setOf("paused","unchanged") else setOf("resumed","unchanged")
                        CirclePairRoute.DISCONNECT->setOf("revoked")
                        else->emptySet()
                    }
                    require(result in allowed)
                    CirclePairReply(CirclePairOutcome.valueOf(result.uppercase(java.util.Locale.ROOT)))
                }
            }
        } catch(_:Exception) { return unknown() }
    }
    private val SIDE_SKEW=300_000L
}
