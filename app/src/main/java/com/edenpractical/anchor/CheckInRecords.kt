package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

/** Updates a caller-owned JSON copy; the caller persists it atomically. */
object CheckInRecords {
    fun forOccurrence(data:JSONObject, occurrence:String):JSONObject? {
        val entries=data.optJSONArray("checkIns") ?: return null
        for(i in entries.length()-1 downTo 0) {
            val entry=entries.getJSONObject(i)
            if(entry.optString("occurrence")==occurrence) return entry
        }
        return null
    }
    fun save(data:JSONObject, mood:Int, note:String, now:Instant, task:DailyTask?=null, day:LocalDate?=null) {
        require(mood in 1..5)
        require((task==null)==(day==null))
        if(task!=null) {
            require(task.kind==TaskKind.CHECK_IN)
            require(PrivateStore.tasks(data).any { it.id==task.id && it.kind==TaskKind.CHECK_IN && it.occursOn(requireNotNull(day)) })
        }
        val entries=data.optJSONArray("checkIns") ?: JSONArray().also { data.put("checkIns",it) }
        val key=if(task!=null && day!=null) task.key(day) else null
        val event=JSONObject().put("mood",mood).put("note",note).put("time",now.toString())
        if(key==null) { entries.put(event);return }
        val linkedTask=requireNotNull(task)
        event.put("occurrence",key).put("title",linkedTask.title)
        val updated=JSONArray()
        for(i in 0 until entries.length()) {
            val prior=entries.getJSONObject(i)
            if(prior.optString("occurrence")!=key) updated.put(prior)
        }
        updated.put(event);data.put("checkIns",updated)
        val responses=data.optJSONObject("responses") ?: JSONObject().also { data.put("responses",it) }
        val previous=responses.optJSONObject(key)?.optString("status")
        val response=JSONObject().put("status",Response.COMPLETE.name).put("time",now.toString()).put("title",linkedTask.title)
        responses.put(key,response)
        if(previous!=Response.COMPLETE.name) {
            val log=data.optJSONArray("responseLog") ?: JSONArray().also { data.put("responseLog",it) }
            log.put(JSONObject(response.toString()).put("occurrence",key))
        }
    }
}
