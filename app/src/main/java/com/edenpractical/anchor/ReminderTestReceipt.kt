package com.edenpractical.anchor

import android.content.Context
import java.util.UUID

/** Only the latest synthetic test's timestamps and outcome; no task or health content. */
object ReminderTestReceipt {
    const val EXTRA_ID="testReceiptId"
    enum class State { WAITING, POST_REQUESTED, BLOCKED, ERROR }
    data class Receipt(val id:String,val dueAt:Long,val state:State,val resultAt:Long)
    private fun prefs(context:Context)=context.getSharedPreferences("anchor_reminder_test",Context.MODE_PRIVATE)
    @Synchronized fun read(context:Context):Receipt? {
        val p=prefs(context)
        val id=p.getString("id",null)?:return null
        val due=p.getLong("due",0L)
        val state=runCatching { State.valueOf(p.getString("state","")!!) }.getOrNull()?:return null
        if(due<=0)return null
        return Receipt(id,due,state,p.getLong("result",0L))
    }
    @Synchronized fun begin(context:Context,dueAt:Long):String {
        require(dueAt>0)
        val id=UUID.randomUUID().toString()
        check(prefs(context).edit().putString("id",id).putLong("due",dueAt)
            .putString("state",State.WAITING.name).putLong("result",0L).commit())
        return id
    }
    @Synchronized fun isWaiting(context:Context,id:String?):Boolean {
        val current=read(context)
        return id!=null && current!=null && current.id==id && current.state==State.WAITING
    }
    @Synchronized fun finish(context:Context,id:String,state:State,now:Long=System.currentTimeMillis()):Boolean {
        require(state!=State.WAITING)
        if(!isWaiting(context,id))return false
        return prefs(context).edit().putString("state",state.name).putLong("result",now).commit()
    }
    @Synchronized fun clear(context:Context) { prefs(context).edit().clear().commit() }
}
