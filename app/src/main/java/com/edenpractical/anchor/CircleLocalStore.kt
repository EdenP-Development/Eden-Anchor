package com.edenpractical.anchor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local connection state only. No network calls, notebook records or portable backup. */
internal class CircleCredential(val token:String,val generation:Long,val expiresAt:Long) {
    override fun toString()="CircleCredential(redacted)"
}
internal data class CirclePendingInvite(val inviteId:String,val expiresAt:Long)
internal data class CirclePair(val pairId:String,val revision:Long,val incomingPaused:Boolean)
internal data class CircleInboxItem(val pairId:String,val eventId:String,val kind:CircleSignal,
    val revision:Long,val createdAt:Long,val expiresAt:Long)
internal enum class CircleAccept { STORED, ALREADY_STORED, REJECTED, FULL;
    val mayAcknowledge:Boolean get()=this==STORED||this==ALREADY_STORED
}

/** Single-process serialization plus AES-GCM/AtomicFile. ACK only after durable write returns.
 * Separate key and no-backup file. No remote revocation is implied by local removal.
 */
internal class CircleLocalStore(context:Context) {
    private val file=PrivateStore.circleStore(context)
    private data class State(val credential:CircleCredential?,val pairs:List<CirclePair>,val inbox:List<CircleInboxItem>,val closed:Set<String>,val pending:List<CirclePendingInvite> = emptyList(),val labels:Map<String,String> = emptyMap())
    companion object {
        private val lock=Any()
        private var sessionMarker=Any()
        private val idPattern=Regex("[a-f0-9]{64}")
        private const val DAY=86_400_000L
        private const val SKEW=300_000L
        internal const val PAIR_LIMIT=16
        internal const val INBOX_LIMIT=128
        internal const val CLOSED_LIMIT=128
        private fun id(value:String)=idPattern.matches(value)
        internal fun validLabel(value:String)=value.isNotBlank()&&value.length<=48&&value.none { it.isISOControl() }
        private fun validTime(now:Long)=now>=0&&now<=Long.MAX_VALUE-91*DAY
        private fun validCredential(c:CircleCredential,now:Long)=validTime(now)&&id(c.token)&&
            c.generation>=1&&c.expiresAt>now&&c.expiresAt<=now+91*DAY
        private fun validPair(p:CirclePair)=id(p.pairId)&&p.revision>=1
        private fun validItem(item:CircleInboxItem)=id(item.pairId)&&id(item.eventId)&&item.revision>=1&&
            validTime(item.createdAt)&&item.expiresAt==item.createdAt+DAY
        private fun JSONObject.exact(vararg fields:String) { require(keys().asSequence().toSet()==fields.toSet()) }
        private fun JSONObject.string(key:String):String=opt(key) as? String ?: error("Invalid connection field")
        private fun JSONObject.long(key:String):Long=when(val v=opt(key)) {
            is Int->v.toLong();is Long->v;else->error("Invalid connection field")
        }
        private fun JSONObject.bool(key:String):Boolean=opt(key) as? Boolean ?: error("Invalid connection field")
    }
    private fun read():State {
        val root=file.read()
        if(root.length()==0)return State(null,emptyList(),emptyList(),emptySet())
        val fields=listOf("credential","pairs","inbox","closed")+
            (if(root.has("pending"))listOf("pending") else emptyList())+
            (if(root.has("labels"))listOf("labels") else emptyList())
        root.exact(*fields.toTypedArray())
        val c=root.getJSONObject("credential").apply { exact("token","generation","expiresAt") }
        val credential=CircleCredential(c.string("token"),c.long("generation"),c.long("expiresAt"))
        require(id(credential.token)&&credential.generation>=1&&credential.expiresAt>0)
        val pairs=root.getJSONArray("pairs")
        require(pairs.length()<=PAIR_LIMIT)
        val parsedPairs=(0 until pairs.length()).map { i->
            val p=pairs.getJSONObject(i).apply { exact("pairId","revision","incomingPaused") }
            CirclePair(p.string("pairId"),p.long("revision"),p.bool("incomingPaused")).also { require(validPair(it)) }
        }
        require(parsedPairs.map { it.pairId }.distinct().size==parsedPairs.size)
        val inbox=root.getJSONArray("inbox")
        require(inbox.length()<=INBOX_LIMIT)
        val parsedInbox=(0 until inbox.length()).map { i->
            val item=inbox.getJSONObject(i).apply { exact("pairId","eventId","kind","revision","createdAt","expiresAt") }
            val kind=CircleSignal.entries.single { it.wireKind==item.string("kind") }
            CircleInboxItem(item.string("pairId"),item.string("eventId"),kind,item.long("revision"),item.long("createdAt"),item.long("expiresAt"))
                .also { require(validItem(it)&&parsedPairs.any { p->p.pairId==it.pairId&&p.revision>=it.revision }) }
        }
        require(parsedInbox.map { it.pairId to it.eventId }.distinct().size==parsedInbox.size)
        val closed=root.getJSONArray("closed")
        require(closed.length()<=CLOSED_LIMIT)
        val closedIds=(0 until closed.length()).map { closed.opt(it) as? String ?: error("Invalid connection field") }
        require(closedIds.all { id(it) }&&closedIds.distinct().size==closedIds.size&&parsedPairs.none { it.pairId in closedIds })
        val pending=root.optJSONArray("pending")?:JSONArray()
        require(!root.has("pending")||root.optJSONArray("pending")!=null)
        require(pending.length()<=32)
        val invites=(0 until pending.length()).map { i->
            val p=pending.getJSONObject(i).apply { exact("inviteId","expiresAt") }
            CirclePendingInvite(p.string("inviteId"),p.long("expiresAt")).also { require(id(it.inviteId)&&it.expiresAt>0) }
        }
        require(invites.map { it.inviteId }.distinct().size==invites.size)
        val labels=if(root.has("labels"))root.getJSONObject("labels") else JSONObject()
        require(labels.length()<=PAIR_LIMIT)
        val names=labels.keys().asSequence().associateWith { pairId->
            labels.string(pairId).also { name->require(validLabel(name)&&parsedPairs.any { it.pairId==pairId }) }
        }
        return State(credential,parsedPairs,parsedInbox,closedIds.toSet(),invites,names)
    }
    private fun write(s:State) {
        val c=s.credential
        if(c==null){require(s.pairs.isEmpty()&&s.inbox.isEmpty()&&s.closed.isEmpty()&&s.pending.isEmpty()&&s.labels.isEmpty());file.write(JSONObject());return}
        file.write(JSONObject().put("credential",JSONObject().put("token",c.token).put("generation",c.generation).put("expiresAt",c.expiresAt))
            .put("pairs",JSONArray().apply { s.pairs.forEach { p->
                put(JSONObject().put("pairId",p.pairId).put("revision",p.revision).put("incomingPaused",p.incomingPaused))
            } }).put("inbox",JSONArray().apply { s.inbox.forEach { item->
                put(JSONObject().put("pairId",item.pairId).put("eventId",item.eventId).put("kind",item.kind.wireKind)
                    .put("revision",item.revision).put("createdAt",item.createdAt).put("expiresAt",item.expiresAt))
            } }).put("closed",JSONArray(s.closed.toList())).put("pending",JSONArray().apply { s.pending.forEach {
                put(JSONObject().put("inviteId",it.inviteId).put("expiresAt",it.expiresAt))
            } }).put("labels",JSONObject().apply { s.labels.forEach { (id,name)->put(id,name) } }))
    }
    /** Process-local marker prevents an in-flight enrollment from restoring a forgotten session. */
    fun enrollmentMarker():Any?=synchronized(lock) { if(read().credential==null)sessionMarker else null }
    fun installForMarker(marker:Any,credential:CircleCredential,now:Long):Boolean=synchronized(lock) {
        if(marker!==sessionMarker)return@synchronized false
        install(credential,now)
    }
    fun installLinkedForMarker(marker:Any,credential:CircleCredential,pair:CirclePair,now:Long):Boolean=synchronized(lock) {
        if(marker!==sessionMarker||read().credential!=null||!validCredential(credential,now)||
            credential.generation!=1L||!validPair(pair)||pair.revision!=2L||pair.incomingPaused)return@synchronized false
        write(State(credential,listOf(pair),emptyList(),emptySet()));true
    }
    fun credentialCurrent(expected:CircleCredential,now:Long):Boolean=synchronized(lock) {
        sameCredential(read().credential,expected)&&validCredential(expected,now)
    }
    fun applyAuthenticatedPair(expected:CircleCredential,pair:CirclePair,now:Long):Boolean=synchronized(lock) {
        if(!credentialCurrent(expected,now))return@synchronized false
        applyPair(pair,now)
    }
    fun forgetAuthenticatedPair(expected:CircleCredential,pairId:String,now:Long):Boolean=synchronized(lock) {
        if(!credentialCurrent(expected,now))return@synchronized false
        forgetPair(pairId);true
    }
    fun pendingInvites(now:Long):List<CirclePendingInvite> = synchronized(lock) {
        val s=read()
        if(s.credential?.let { validCredential(it,now) }!=true)emptyList()
        else s.pending.filter { now-it.expiresAt<=2*DAY }
    }
    fun rememberInvite(expected:CircleCredential,invite:CirclePendingInvite,now:Long):Boolean=synchronized(lock) {
        if(!credentialCurrent(expected,now)||!id(invite.inviteId)||invite.expiresAt<=now||invite.expiresAt>now+1_200_000)return@synchronized false
        val s=read();val retained=s.pending.filter { now-it.expiresAt<=2*DAY&&it.inviteId!=invite.inviteId }
        if(retained.size>=32)return@synchronized false
        write(s.copy(pending=retained+invite));true
    }
    fun removeInvite(expected:CircleCredential,inviteId:String,now:Long):Boolean=synchronized(lock) {
        if(!credentialCurrent(expected,now))return@synchronized false
        val s=read()
        if(s.pending.any { it.inviteId==inviteId })write(s.copy(pending=s.pending.filterNot { it.inviteId==inviteId }))
        true
    }
    fun credentialForRequest(now:Long):CircleCredential?=synchronized(lock) { read().credential?.takeIf { validCredential(it,now) } }
    fun install(credential:CircleCredential,now:Long):Boolean=synchronized(lock) {
        if(!validCredential(credential,now)||credential.generation!=1L||read().credential!=null)return@synchronized false
        write(State(credential,emptyList(),emptyList(),emptySet()));true
    }
    fun rotate(expectedGeneration:Long,replacement:CircleCredential,now:Long):Boolean=synchronized(lock) {
        val s=read();val previous=s.credential?:return@synchronized false
        if(!validCredential(previous,now)||!validCredential(replacement,now)||expectedGeneration==Long.MAX_VALUE||
            previous.generation!=expectedGeneration||replacement.generation!=expectedGeneration+1||
            previous.token==replacement.token)return@synchronized false
        write(s.copy(credential=replacement));true
    }
    /** Called only with authenticated current pair response, never imported data or a contact guess. */
    fun applyPair(pair:CirclePair,now:Long):Boolean=synchronized(lock) {
        val s=read()
        if(s.credential?.let { validCredential(it,now) }!=true||!validPair(pair)||pair.pairId in s.closed)return@synchronized false
        val old=s.pairs.firstOrNull { it.pairId==pair.pairId }
        if(old!=null&&(pair.revision<old.revision||(pair.revision==old.revision&&pair!=old)))return@synchronized false
        if(old==null&&(s.pairs.size>=PAIR_LIMIT||s.closed.size+s.pairs.size>=CLOSED_LIMIT))return@synchronized false
        if(old!=pair)write(s.copy(pairs=s.pairs.filterNot { it.pairId==pair.pairId }+pair,
            inbox=s.inbox.filter { it.expiresAt>now }))
        true
    }
    fun pairs(now:Long):List<CirclePair> = synchronized(lock) {
        val s=read();if(s.credential?.let { validCredential(it,now) }==true)s.pairs.toList() else emptyList()
    }
    /** Private contact label, chosen by this phone's user; never a verified remote identity. */
    fun labels(now:Long):Map<String,String> = synchronized(lock) {
        val state=read()
        if(state.credential?.let { validCredential(it,now) }==true)state.labels.toMap() else emptyMap()
    }
    fun labelPair(pairId:String,value:String,now:Long):Boolean = synchronized(lock) {
        val state=read()
        val name=value.trim()
        if(state.credential?.let { validCredential(it,now) }!=true||state.pairs.none { it.pairId==pairId }||
            (name.isNotEmpty()&&!validLabel(name)))return@synchronized false
        val next=if(name.isEmpty())state.labels-pairId else state.labels+(pairId to name)
        if(next!=state.labels)write(state.copy(labels=next))
        true
    }
    private fun sameCredential(current:CircleCredential?,expected:CircleCredential)=
        current!=null&&current.token==expected.token&&current.generation==expected.generation&&current.expiresAt==expected.expiresAt
    fun isCurrent(expected:CircleCredential,pairId:String,revision:Long,now:Long,incoming:Boolean):Boolean=synchronized(lock) {
        val s=read()
        sameCredential(s.credential,expected)&&validCredential(expected,now)&&
            s.pairs.any { it.pairId==pairId&&it.revision==revision&&(!incoming||!it.incomingPaused) }
    }
    /** Consumed server signal remains visible for its bounded 24h lifetime.
     * A full store never drops an unexpired signal to make room; no ACK on failure/full.
     */
    fun accept(item:CircleInboxItem,now:Long,expected:CircleCredential?=null):CircleAccept=synchronized(lock) {
        val s=read()
        if(expected!=null&&!sameCredential(s.credential,expected))return@synchronized CircleAccept.REJECTED
        val pair=s.pairs.firstOrNull { it.pairId==item.pairId }
        if(s.credential?.let { validCredential(it,now) }!=true||pair==null||pair.incomingPaused||
            pair.revision!=item.revision||!validItem(item)||item.createdAt>now+SKEW||item.expiresAt<=now)
            return@synchronized CircleAccept.REJECTED
        val retained=s.inbox.filter { it.expiresAt>now }
        val old=retained.firstOrNull { it.pairId==item.pairId&&it.eventId==item.eventId }
        if(old!=null)return@synchronized if(old==item)CircleAccept.ALREADY_STORED else CircleAccept.REJECTED
        if(retained.size>=INBOX_LIMIT)return@synchronized CircleAccept.FULL
        write(s.copy(inbox=retained+item));CircleAccept.STORED
    }
    fun inbox(now:Long):List<CircleInboxItem> = synchronized(lock) {
        val s=read();if(s.credential?.let { validCredential(it,now) }==true)
            s.inbox.filter { it.expiresAt>now }.sortedByDescending { it.createdAt } else emptyList()
    }
    /** Only after authenticated closed/revoked response or explicit local forget. */
    fun forgetPair(pairId:String)=synchronized(lock) {
        require(id(pairId))
        val s=read()
        if(s.credential==null)return@synchronized
        if(s.pairs.none { it.pairId==pairId })return@synchronized
        require(s.closed.size<CLOSED_LIMIT)
        write(s.copy(pairs=s.pairs.filterNot { it.pairId==pairId },inbox=s.inbox.filterNot { it.pairId==pairId },closed=s.closed+pairId,labels=s.labels-pairId))
    }
    /** Clears only this device's connection file, not the remote grant or notebook. */
    fun forgetLocal()=synchronized(lock) { file.write(JSONObject());sessionMarker=Any() }
}
