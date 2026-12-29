package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

enum class AnchorKind(val label:String) {
    LITTLE_THINGS("Little things"), MESSAGE("Personal message"), IDENTITY("Remember who I am"),
    VALUES("Values and faith"), GOAL("My goals"), MEMORY("Memories")
}
enum class ReminderTone(val label:String) { GENTLE("Gentle"), BALANCED("Balanced"), DIRECT("Direct") }
data class PersonalAnchor(val id:String,val kind:AnchorKind,val title:String,val body:String,
    val from:String="",val onToday:Boolean=false)

/** Local-only personal text. Explicit selection for preview; never linked to task outcomes. */
object PersonalAnchors {
    const val MAX_ITEMS=40
    const val MAX_TITLE=80
    const val MAX_BODY=1200
    const val MAX_FROM=80
    private const val KEY="personalAnchors"
    private const val PREVIEW="personalAnchorPreview"
    private const val TONE="reminderTone"
    fun valid(item:PersonalAnchor)=item.id.isNotBlank() && item.id.length<=80 &&
        item.title.isNotBlank() && item.title.length<=MAX_TITLE &&
        item.body.isNotBlank() && item.body.length<=MAX_BODY && item.from.length<=MAX_FROM
    fun read(data:JSONObject):List<PersonalAnchor> {
        val a=data.optJSONArray(KEY)?:return emptyList()
        return (0 until minOf(a.length(),MAX_ITEMS)).mapNotNull { i ->
            runCatching {
                val o=a.getJSONObject(i)
                PersonalAnchor(o.getString("id"),AnchorKind.valueOf(o.getString("kind")),
                    o.getString("title"),o.getString("body"),o.optString("from"),
                    o.optBoolean("onToday",false)).takeIf(::valid)
            }.getOrNull()
        }.distinctBy { it.id }
    }
    fun write(data:JSONObject,item:PersonalAnchor) {
        require(valid(item))
        val current=read(data)
        require(current.any { it.id==item.id } || current.size<MAX_ITEMS)
        val items=current.toMutableList()
        val idx=items.indexOfFirst { it.id==item.id }
        if(idx<0) items.add(item) else items[idx]=item
        save(data,items)
    }
    fun remove(data:JSONObject,id:String) = save(data,read(data).filterNot { it.id==id })
    private fun save(data:JSONObject,items:List<PersonalAnchor>) {
        data.put(KEY,JSONArray().apply { items.forEach { i ->
            put(JSONObject().put("id",i.id).put("kind",i.kind.name).put("title",i.title)
                .put("body",i.body).put("from",i.from).put("onToday",i.onToday))
        } })
    }
    fun previewEnabled(data:JSONObject)=data.optBoolean(PREVIEW,false)
    fun setPreview(data:JSONObject,enabled:Boolean) { data.put(PREVIEW,enabled) }
    fun preview(data:JSONObject,day:LocalDate):PersonalAnchor? {
        if(!previewEnabled(data)) return null
        val eligible=read(data).filter { it.onToday }
        if(eligible.isEmpty()) return null
        return eligible[Math.floorMod(day.toEpochDay(),eligible.size.toLong()).toInt()]
    }
    fun tone(data:JSONObject)=ReminderTone.entries.firstOrNull { it.name==data.optString(TONE) }?:ReminderTone.BALANCED
    fun setTone(data:JSONObject,tone:ReminderTone) { data.put(TONE,tone.name) }
    // Fixed generic copy only: never include personal notes, contacts, task names, mood or medication.
    fun reminder(tone:ReminderTone,support:Boolean,focus:Boolean):String = when(tone) {
        ReminderTone.GENTLE -> when {
            support -> "If you need someone, take a moment to reach out."
            focus -> "Let's make a little space for something you wanted to do."
            else -> "Take a moment for yourself when you're ready. It's time to check in."
        }
        ReminderTone.BALANCED -> when {
            support -> "You don't have to handle everything alone. Time to reach out if you need to."
            focus -> "Let's check in on what you planned before moving on."
            else -> "Hey, time to check in. Let's see how things are going."
        }
        ReminderTone.DIRECT -> when {
            support -> "Time to review your reach-out plan. Choose the next step."
            focus -> "Time to check in on your chosen task before moving on."
            else -> "It's time to check in. Open your routine and tell us what happened."
        }
    }
}
