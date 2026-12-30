package com.edenpractical.anchor

import android.content.Intent
import android.provider.CalendarContract
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId

enum class AppointmentKind(val label:String) { CARE("Appointment"), REFILL("Refill"), OTHER("Other") }
enum class AppointmentStatus(val label:String) { PLANNED("Planned"), DONE("Done"), CANCELLED("Cancelled") }
data class NotebookAppointment(val id:String,val title:String,val kind:AppointmentKind,val whenLocal:LocalDateTime,
    val place:String="",val note:String="",val status:AppointmentStatus=AppointmentStatus.PLANNED,val remindMinutes:Int?=null)

object AppointmentNotebook {
    private const val KEY="appointmentNotebook"
    const val LIMIT=100
    val REMINDER_MINUTES=listOf(0,15,60,1440)
    internal fun readReminder(o:JSONObject):Int? {
        if(!o.has("remindMinutes"))return null
        val value=o.opt("remindMinutes")
        require(value is Int && value in REMINDER_MINUTES)
        return value
    }
    fun valid(item:NotebookAppointment)=item.id.isNotBlank() && item.id.length<=80 &&
        item.title.isNotBlank() && item.title.length<=120 && item.place.length<=300 && item.note.length<=2000 &&
        item.whenLocal.year in 1900..2200 && item.whenLocal.second==0 && item.whenLocal.nano==0 && (item.remindMinutes==null||item.remindMinutes in REMINDER_MINUTES)
    fun read(data:JSONObject):List<NotebookAppointment> {
        val rows=data.optJSONObject(KEY)?:return emptyList()
        return rows.keys().asSequence().take(LIMIT).mapNotNull { id ->
            runCatching {
                val o=rows.getJSONObject(id)
                NotebookAppointment(id,o.getString("title"),AppointmentKind.valueOf(o.getString("kind")),
                    LocalDateTime.parse(o.getString("whenLocal")),o.optString("place"),o.optString("note"),
                    AppointmentStatus.valueOf(o.getString("status")),readReminder(o)).takeIf(::valid)
            }.getOrNull()
        }.sortedWith(compareBy<NotebookAppointment>({it.status!=AppointmentStatus.PLANNED},{it.whenLocal},{it.id})).toList()
    }
    fun write(data:JSONObject,item:NotebookAppointment) {
        require(valid(item))
        val rows=data.optJSONObject(KEY)?:JSONObject().also { data.put(KEY,it) }
        require(rows.has(item.id)||rows.length()<LIMIT)
        rows.put(item.id,JSONObject().put("title",item.title).put("kind",item.kind.name)
            .put("whenLocal",item.whenLocal.toString()).put("place",item.place).put("note",item.note).put("status",item.status.name).apply { item.remindMinutes?.let { put("remindMinutes",it) } })
    }
    fun remove(data:JSONObject,id:String) { data.optJSONObject(KEY)?.remove(id) }
    fun next(data:JSONObject,now:LocalDateTime)=read(data).firstOrNull { it.status==AppointmentStatus.PLANNED && !it.whenLocal.isBefore(now) }
}

object AppointmentCalendar {
    /** Deliberate external calendar draft only. No clinical title, notes, location, contact or permissions. */
    fun intent(item:NotebookAppointment,zone:ZoneId):Intent? {
        if(!AppointmentNotebook.valid(item)||item.status!=AppointmentStatus.PLANNED)return null
        val offsets=zone.rules.getValidOffsets(item.whenLocal)
        if(offsets.size!=1)return null
        return Intent(Intent.ACTION_INSERT,CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE,"Appointment")
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,item.whenLocal.toInstant(offsets.single()).toEpochMilli())
    }
}
