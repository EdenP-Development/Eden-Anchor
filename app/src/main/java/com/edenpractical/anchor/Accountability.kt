package com.edenpractical.anchor

import org.json.JSONObject
import java.time.*

data class AccountabilityRule(val personId:String,val minutes:Int) {
    init { require(personId.isNotBlank() && minutes in listOf(30,60,120)) }
}

object Accountability {
    fun read(data:JSONObject,taskId:String):AccountabilityRule? {
        val o=data.optJSONObject("accountability")?.optJSONObject(taskId) ?: return null
        return runCatching { AccountabilityRule(o.getString("person"),o.getInt("minutes")) }.getOrNull()
    }
    fun recipient(data:JSONObject,rule:AccountabilityRule):SupportPerson? =
        SupportPeople.read(data).firstOrNull { it.id==rule.personId && it.phone.isNotBlank() && SupportPeople.validPhone(it.phone) }
    fun write(data:JSONObject,taskId:String,rule:AccountabilityRule?) {
        if(rule==null) { data.optJSONObject("accountability")?.remove(taskId);return }
        require(PrivateStore.tasks(data).any { it.id==taskId })
        require(recipient(data,rule)!=null)
        val rules=data.optJSONObject("accountability") ?: JSONObject().also { data.put("accountability",it) }
        rules.put(taskId,JSONObject().put("person",rule.personId).put("minutes",rule.minutes))
    }
    fun clearForPerson(data:JSONObject,personId:String) {
        val rules=data.optJSONObject("accountability") ?: return
        val keys=rules.keys().asSequence().toList()
        keys.filter { read(data,it)?.personId==personId }.forEach { rules.remove(it) }
    }
    fun slot(data:JSONObject,task:DailyTask,day:LocalDate,zone:ZoneId):ZonedDateTime? {
        if(!task.occursOn(day))return null
        val rule=read(data,task.id) ?: return null
        if(recipient(data,rule)==null) return null
        return task.occurrence(day,zone).plusMinutes(rule.minutes.toLong()).takeIf { it.toLocalDate()==day }
    }
    fun slots(data:JSONObject,task:DailyTask,day:LocalDate,zone:ZoneId):List<ZonedDateTime> =
        (task.reminderSlots(day,zone)+listOfNotNull(slot(data,task,day,zone))).distinct().sorted()
    fun next(data:JSONObject,task:DailyTask,now:ZonedDateTime):ZonedDateTime? =
        (0L..14L).flatMap { offset ->
            val day=now.toLocalDate().plusDays(offset)
            if(data.optJSONObject("responses")?.has(task.key(day))==true) emptyList() else slots(data,task,day,now.zone)
        }.firstOrNull { it.isAfter(now) }
    fun promptDue(data:JSONObject,task:DailyTask,now:ZonedDateTime):Boolean {
        val day=now.toLocalDate()
        if(data.optJSONObject("responses")?.has(task.key(day))==true) return false
        val slot=slot(data,task,day,now.zone) ?: return false
        return !slot.isAfter(now)
    }
}
