package com.edenpractical.anchor

/** UI-facing operations, synchronous for a worker thread. The UI must use explicit consent
 * for enroll/create/join/confirm, and explicit user actions for all network operations.
 * No live origin, worker scheduling, or Activity integration in this slice.
 */
internal class CircleConnectionController(private val store:CircleLocalStore,
    private val client:CirclePairingClient,private val clock:()->Long=System::currentTimeMillis) {
    companion object {
        private val lock=Any()
        private fun unknown()=CirclePairReply(CirclePairOutcome.UNCONFIRMED)
        private fun denied()=CirclePairReply(CirclePairOutcome.DENIED)
    }

    /** Never expose an installation credential to the screen. */
    fun enroll(code:String,consent:Boolean):CirclePairOutcome=synchronized(lock) {
        try {
            if(!consent)return@synchronized CirclePairOutcome.DENIED
            val marker=store.enrollmentMarker()?:return@synchronized CirclePairOutcome.DENIED
            val result=client.enroll(code,consent)
            if(result.outcome!=CirclePairOutcome.ENROLLED)return@synchronized result.outcome
            val credential=result.credential?:return@synchronized CirclePairOutcome.UNCONFIRMED
            if(store.installForMarker(marker,credential,clock()))CirclePairOutcome.ENROLLED
            else CirclePairOutcome.UNCONFIRMED
        } catch(_:Exception) { CirclePairOutcome.UNCONFIRMED }
    }

    private fun withCredential(operation:(CircleCredential)->CirclePairReply):CirclePairReply=synchronized(lock) {
        try {
            val c=store.credentialForRequest(clock())?:return@synchronized denied()
            val result=operation(c)
            if(store.credentialCurrent(c,clock()))result else unknown()
        } catch(_:Exception) { unknown() }
    }

    fun createLink(consent:Boolean)=withCredential { c->client.createLink(c,consent) }
    /** Accept the link explicitly. New recipients do not enter a separate enrollment code. */
    fun acceptLink(inviteId:String,secret:String,consent:Boolean):CirclePairReply=synchronized(lock) {
        try {
            if(!consent)return@synchronized denied()
            val c=store.credentialForRequest(clock())
            if(c!=null)return@synchronized withCredential { current->establish(current,client.acceptLink(current,inviteId,secret,true)) }
            val marker=store.enrollmentMarker()?:return@synchronized denied()
            val result=client.acceptLink(null,inviteId,secret,true)
            if(result.outcome!=CirclePairOutcome.LINKED)return@synchronized result
            val credential=result.credential?:return@synchronized unknown()
            val pair=result.pairState()?:return@synchronized unknown()
            if(!store.installLinkedForMarker(marker,credential,pair,clock()))return@synchronized unknown()
            CirclePairReply(CirclePairOutcome.ACTIVE,pairId=pair.pairId,revision=pair.revision,incomingPaused=pair.incomingPaused)
        } catch(_:Exception) { unknown() }
    }
    fun create(consent:Boolean)=withCredential { c->client.create(c,consent) }
    fun join(secret:String,consent:Boolean)=withCredential { c->client.join(c,secret,consent) }
    fun cancel(inviteId:String)=withCredential { c->client.cancel(c,inviteId) }

    /** Even after both confirmations, obtain authenticated pair status with its pause bit
     * before writing the pair. No pair is persisted from an invitation alone. */
    fun confirm(inviteId:String,comparisonCode:String,consent:Boolean)=withCredential { c->
        establish(c,client.confirm(c,inviteId,comparisonCode,consent))
    }
    fun inviteStatus(inviteId:String)=withCredential { c->establish(c,client.inviteStatus(c,inviteId)) }
    private fun establish(c:CircleCredential,result:CirclePairReply):CirclePairReply {
        if(result.outcome!=CirclePairOutcome.ACTIVE)return result
        val pairId=result.pairId?:return unknown()
        if(!store.credentialCurrent(c,clock()))return unknown()
        return refreshAuthenticated(c,pairId)
    }

    /** Only existing local pairs can be independently refreshed/paused/disconnected.
     * Activation enters through verified invitation status or confirmation. */
    private fun known(c:CircleCredential,pairId:String):Boolean =
        store.credentialCurrent(c,clock())&&store.pairs(clock()).any { it.pairId==pairId }
    fun refresh(pairId:String)=withCredential { c->
        if(!known(c,pairId))denied() else refreshAuthenticated(c,pairId)
    }
    private fun refreshAuthenticated(c:CircleCredential,pairId:String):CirclePairReply {
        if(!store.credentialCurrent(c,clock()))return unknown()
        val status=client.pairStatus(c,pairId)
        if(status.outcome==CirclePairOutcome.ACTIVE){
            val pair=status.pairState()?:return unknown()
            if(pair.pairId!=pairId||!store.applyAuthenticatedPair(c,pair,clock()))return unknown()
        } else if(status.outcome==CirclePairOutcome.CLOSED){
            if(!store.forgetAuthenticatedPair(c,pairId,clock()))return unknown()
        }
        return status
    }
    fun pause(pairId:String,paused:Boolean)=withCredential { c->
        if(!known(c,pairId))return@withCredential denied()
        val change=client.pause(c,pairId,paused)
        if(change.outcome !in setOf(CirclePairOutcome.PAUSED,CirclePairOutcome.RESUMED,CirclePairOutcome.UNCHANGED))
            return@withCredential change
        val status=refreshAuthenticated(c,pairId)
        if(status.outcome==CirclePairOutcome.ACTIVE&&status.incomingPaused==paused)status
        else if(status.outcome==CirclePairOutcome.CLOSED)status else unknown()
    }
    fun disconnect(pairId:String)=withCredential { c->
        if(!known(c,pairId))return@withCredential denied()
        val result=client.disconnect(c,pairId)
        if(result.outcome==CirclePairOutcome.REVOKED&&!store.forgetAuthenticatedPair(c,pairId,clock()))unknown()
        else result
    }
}
