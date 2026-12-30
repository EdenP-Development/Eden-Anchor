package com.edenpractical.anchor

import java.time.*

enum class TaskKind { ROUTINE, MEDICATION, CHECK_IN }
enum class Response { COMPLETE, TAKEN, NOT_TAKEN, UNSURE, SKIPPED }
data class DailyTask(val id: String, val title: String, val hour: Int, val minute: Int, val kind: TaskKind, val followUps: Boolean = false, val days:Set<DayOfWeek> = ALL_DAYS) {
    companion object { val ALL_DAYS=DayOfWeek.entries.toSet() }
    init { require(id.isNotBlank() && title.isNotBlank()); require(hour in 0..23 && minute in 0..59);require(days.isNotEmpty() && (kind!=TaskKind.MEDICATION || days==ALL_DAYS)) }
    fun occursOn(day:LocalDate)=day.dayOfWeek in days
    fun occurrence(day: LocalDate, zone: ZoneId): ZonedDateTime = day.atTime(hour, minute).atZone(zone)
    fun next(now: ZonedDateTime): ZonedDateTime {
        return (0L..7L).map { now.toLocalDate().plusDays(it) }.filter(::occursOn)
            .map { occurrence(it,now.zone) }.first { it.isAfter(now) }
    }
    fun reminderSlots(day: LocalDate, zone: ZoneId): List<ZonedDateTime> {
        if(!occursOn(day))return emptyList()
        val due = occurrence(day, zone)
        return (if (followUps) listOf(0L, 15L, 30L) else listOf(0L))
            .map { due.plusMinutes(it) }.filter { it.toLocalDate() == day }
    }
    fun nextReminder(now: ZonedDateTime, responded: (LocalDate) -> Boolean): ZonedDateTime? =
        (0L..14L).flatMap { offset ->
            val day = now.toLocalDate().plusDays(offset)
            if (responded(day)) emptyList() else reminderSlots(day, now.zone)
        }.firstOrNull { it.isAfter(now) }
    fun key(day: LocalDate): String = "$id/$day"
    fun allows(response: Response) = if (kind == TaskKind.MEDICATION) response != Response.COMPLETE
        else response == Response.COMPLETE || response == Response.SKIPPED
}
