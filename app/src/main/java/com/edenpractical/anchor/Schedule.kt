package com.edenpractical.anchor

import java.time.*

enum class TaskKind { ROUTINE, MEDICATION, CHECK_IN }
enum class Response { COMPLETE, TAKEN, NOT_TAKEN, UNSURE, SKIPPED }
data class DailyTask(val id: String, val title: String, val hour: Int, val minute: Int, val kind: TaskKind, val followUps: Boolean = false) {
    init { require(id.isNotBlank() && title.isNotBlank()); require(hour in 0..23 && minute in 0..59) }
    fun occurrence(day: LocalDate, zone: ZoneId): ZonedDateTime = day.atTime(hour, minute).atZone(zone)
    fun next(now: ZonedDateTime): ZonedDateTime {
        val today = occurrence(now.toLocalDate(), now.zone)
        return if (today.isAfter(now)) today else occurrence(now.toLocalDate().plusDays(1), now.zone)
    }
    fun reminderSlots(day: LocalDate, zone: ZoneId): List<ZonedDateTime> {
        val due = occurrence(day, zone)
        return (if (followUps) listOf(0L, 15L, 30L) else listOf(0L))
            .map { due.plusMinutes(it) }.filter { it.toLocalDate() == day }
    }
    fun nextReminder(now: ZonedDateTime, responded: (LocalDate) -> Boolean): ZonedDateTime? =
        (0L..2L).flatMap { offset ->
            val day = now.toLocalDate().plusDays(offset)
            if (responded(day)) emptyList() else reminderSlots(day, now.zone)
        }.firstOrNull { it.isAfter(now) }
    fun key(day: LocalDate): String = "$id/$day"
    fun allows(response: Response) = if (kind == TaskKind.MEDICATION) response != Response.COMPLETE
        else response == Response.COMPLETE || response == Response.SKIPPED
}
