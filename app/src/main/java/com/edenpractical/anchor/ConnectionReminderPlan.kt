package com.edenpractical.anchor

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Optional local-only conversation reminder. No message content, phone or clinical record. */
internal data class ConnectionReminder(
    val id:String,
    val personId:String,
    val prompt:ReachNeed,
    val at:LocalTime,
    val days:Set<DayOfWeek>,
    val enabled:Boolean=true
)

/** Pure planner. Separate from daily tasks, response history, accountability and focus mode. */
internal object ConnectionReminderPlan {
    val prompts=setOf(ReachNeed.DAY_SHARE,ReachNeed.DAY_ASK,ReachNeed.DAY_BOTH)
    private const val GRACE_SECONDS=15*60L

    fun valid(reminder:ConnectionReminder):Boolean =
        reminder.id.isNotBlank() && reminder.id.length<=80 &&
        reminder.personId.isNotBlank() && reminder.personId.length<=80 &&
        reminder.prompt in prompts && reminder.at.second==0 && reminder.at.nano==0 &&
        reminder.days.isNotEmpty()

    private fun eligible(reminder:ConnectionReminder,people:Set<String>) =
        valid(reminder) && reminder.enabled && reminder.personId in people

    /** Skip nonexistent or ambiguous local times instead of moving or duplicating an alert. */
    fun slot(reminder:ConnectionReminder,date:LocalDate,zone:ZoneId,people:Set<String>):Instant? {
        if(!eligible(reminder,people)||date.dayOfWeek !in reminder.days)return null
        val local=date.atTime(reminder.at)
        val offsets=zone.rules.getValidOffsets(local)
        return if(offsets.size==1)local.toInstant(offsets.single()) else null
    }

    /** Strictly future occurrence; no backlog, missed reminders or repeated follow-up alerts. */
    fun next(reminder:ConnectionReminder,now:ZonedDateTime,people:Set<String>):Instant? {
        if(!eligible(reminder,people))return null
        // A weekly occurrence can be skipped by a clock change; look two weeks ahead.
        return (0L..14L).asSequence()
            .mapNotNull { slot(reminder,now.toLocalDate().plusDays(it),now.zone,people) }
            .firstOrNull { it.isAfter(now.toInstant()) }
    }

    /** Revalidate current chosen person, schedule and timing on every callback. */
    fun canDeliver(reminder:ConnectionReminder,scheduled:Instant,now:ZonedDateTime,
        people:Set<String>,lastPosted:Instant?):Boolean {
        val due=slot(reminder,scheduled.atZone(now.zone).toLocalDate(),now.zone,people)?:return false
        val current=now.toInstant()
        return due==scheduled && !current.isBefore(due) &&
            current.isBefore(due.plusSeconds(GRACE_SECONDS)) && lastPosted!=due
    }
}
