package com.edenpractical.anchor

import org.json.JSONObject

/** Local context attached to an already-recorded routine answer. Never changes the answer or its time. */
internal object RoutineAnswerNotes {
    const val MAX_LENGTH=500
    private fun row(data:JSONObject,key:String)=data.optJSONObject("responses")?.optJSONObject(key)
    fun read(data:JSONObject,key:String):String = row(data,key)?.optString("note").orEmpty()

    private fun matchingLog(data:JSONObject,key:String,current:JSONObject):JSONObject? {
        val log=data.optJSONArray("responseLog") ?: return null
        for(i in log.length()-1 downTo 0) {
            val entry=log.optJSONObject(i) ?: continue
            if(entry.optString("occurrence")!=key)continue
            // The latest answer must match the current answer, not an earlier correction.
            return entry.takeIf {
                it.optString("time")==current.optString("time") &&
                it.optString("title")==current.optString("title") &&
                it.optString("status")==current.optString("status")
            }
        }
        return null
    }
    fun canEdit(data:JSONObject,key:String):Boolean {
        val current=row(data,key) ?: return false
        if(current.optString("time").isBlank() || Response.entries.none { it.name==current.optString("status") })return false
        return matchingLog(data,key,current)!=null
    }
    fun update(data:JSONObject,key:String,expectedTime:String,expectedNote:String,note:String) {
        require(note.length<=MAX_LENGTH)
        val current=requireNotNull(row(data,key))
        require(canEdit(data,key) && current.optString("time")==expectedTime && read(data,key)==expectedNote)
        val logged=requireNotNull(matchingLog(data,key,current))
        require(logged.optString("note")==expectedNote)
        if(note.isBlank()) {
            current.remove("note");logged.remove("note")
        } else {
            current.put("note",note);logged.put("note",note)
        }
    }
}
