package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalTime

/** Local-only settings in the existing encrypted notebook; not exported or auto-restored. */
internal object ConnectionReminderStore {
    const val KEY="connectionReminders"
    const val LIMIT=32
    private val fields=setOf("personId","prompt","at","days","enabled")

    private fun rows(data:JSONObject):JSONObject? {
        if(!data.has(KEY))return null
        val result=data.opt(KEY) as? JSONObject ?: error("Invalid connection reminder settings")
        require(result.length()<=LIMIT)
        return result
    }

    fun read(data:JSONObject):List<ConnectionReminder> {
        val source=rows(data)?:return emptyList()
        return source.keys().asSequence().map { id ->
            val item=source.getJSONObject(id)
            require(item.keys().asSequence().toSet()==fields)
            val days=item.get("days") as? JSONArray ?: error("Invalid reminder days")
            require(days.length() in 1..7)
            val chosen=(0 until days.length()).map { DayOfWeek.valueOf(days.get(it) as String) }
            require(chosen.distinct().size==chosen.size)
            ConnectionReminder(id,item.get("personId") as String,ReachNeed.valueOf(item.get("prompt") as String),
                LocalTime.parse(item.get("at") as String),chosen.toSet(),item.get("enabled") as Boolean)
                .also { require(ConnectionReminderPlan.valid(it)) }
        }.sortedWith(compareBy<ConnectionReminder>({it.at},{it.id})).toList()
    }

    fun write(data:JSONObject,item:ConnectionReminder) {
        require(ConnectionReminderPlan.valid(item))
        require(SupportPeople.read(data).any { it.id==item.personId })
        // Refuse to overwrite settings that cannot be read faithfully.
        read(data)
        val target=rows(data)?:JSONObject().also { data.put(KEY,it) }
        require(target.has(item.id)||target.length()<LIMIT)
        target.put(item.id,JSONObject().put("personId",item.personId).put("prompt",item.prompt.name)
            .put("at",item.at.toString()).put("days",JSONArray(item.days.sortedBy { it.value }.map { it.name }))
            .put("enabled",item.enabled))
    }

    fun remove(data:JSONObject,id:String) {
        read(data)
        val target=rows(data)?:return
        target.remove(id)
        if(target.length()==0)data.remove(KEY)
    }

    /** Return exact affected IDs so the caller can cancel their device alarms after saving. */
    fun removeForPerson(data:JSONObject,personId:String):List<String> {
        val ids=read(data).filter { it.personId==personId }.map { it.id }
        ids.forEach { remove(data,it) }
        return ids
    }
}
