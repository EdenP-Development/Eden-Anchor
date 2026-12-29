package com.edenpractical.anchor

/** Estimate completed foreground intervals only; never guess missing starts or ends. */
object BalanceUsage {
    data class Event(val app:String,val activity:String,val millis:Long,val entered:Boolean)
    data class Estimate(val millis:Long,val completed:Int,val incomplete:Boolean)
    fun estimate(selection:Map<String,Long>,events:List<Event>,dayStart:Long,end:Long):Map<String,Estimate> {
        return selection.mapValues { (app,consent) ->
            val start=maxOf(dayStart,consent)
            if(start>=end) return@mapValues Estimate(0,0,true)
            val active=mutableSetOf<String>()
            var sessionStart:Long?=null
            var total=0L
            var complete=0
            var incomplete=false
            events.asSequence().filter { it.app==app && it.millis>=start && it.millis<end }
                .sortedBy { it.millis }.forEach { event ->
                    if(event.entered) {
                        if(active.isEmpty()) sessionStart=event.millis
                        if(!active.add(event.activity)) incomplete=true
                    } else if(active.remove(event.activity)) {
                        if(active.isEmpty()) {
                            sessionStart?.let { total+=event.millis-it;complete++ }
                            sessionStart=null
                        }
                    } else incomplete=true
                }
            Estimate(total,complete,incomplete || active.isNotEmpty())
        }
    }
}
