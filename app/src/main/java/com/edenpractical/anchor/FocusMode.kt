package com.edenpractical.anchor

import org.json.JSONObject
import java.time.ZonedDateTime

/** Local, voluntary reminder preference. Never controls other apps or reports activity. */
object FocusMode {
    private const val ENABLED="focusEnabled"
    private const val SELECTED="focusTasks"
    private const val PAUSE="focusPauseUntil"
    fun enabled(data:JSONObject)=data.optBoolean(ENABLED,false)
    fun paused(data:JSONObject,now:ZonedDateTime)=data.optLong(PAUSE,0L)>now.toInstant().toEpochMilli()
    fun active(data:JSONObject,now:ZonedDateTime)=enabled(data) && !paused(data,now)
    fun setEnabled(data:JSONObject,value:Boolean) { data.put(ENABLED,value);data.remove(PAUSE) }
    fun pause(data:JSONObject,now:ZonedDateTime) {
        if(enabled(data)) data.put(PAUSE,now.plusMinutes(30).toInstant().toEpochMilli())
    }
    fun resume(data:JSONObject) { data.remove(PAUSE) }
    fun selected(data:JSONObject,id:String)=data.optJSONObject(SELECTED)?.optBoolean(id,false)==true
    fun select(data:JSONObject,id:String,value:Boolean) {
        if(!value) { data.optJSONObject(SELECTED)?.remove(id);return }
        require(PrivateStore.tasks(data).any { it.id==id })
        val all=data.optJSONObject(SELECTED)?:JSONObject().also { data.put(SELECTED,it) }
        all.put(id,true)
    }
    fun due(data:JSONObject,now:ZonedDateTime):List<DailyTask> {
        if(!active(data,now)) return emptyList()
        val day=now.toLocalDate()
        return PrivateStore.tasks(data).filter {
            it.occursOn(day) && selected(data,it.id) && !it.occurrence(day,now.zone).isAfter(now) &&
                data.optJSONObject("responses")?.has(it.key(day))!=true
        }.sortedWith(compareBy({it.hour},{it.minute}))
    }
}
