package com.edenpractical.anchor

import java.time.*

enum class TaskKind { ROUTINE, MEDICATION }
enum class Response { COMPLETE, TAKEN, NOT_TAKEN, UNSURE, SKIPPED }
data class DailyTask(val id: String, val title: String, val hour: Int, val minute: Int, val kind: TaskKind) {
    init { require(id.isNotBlank() && title.isNotBlank()); require(hour in 0..23 && minute in 0..59) }
    fun occurrence(day: LocalDate, zone: ZoneId): ZonedDateTime = day.atTime(hour, minute).atZone(zone)
    fun next(now: ZonedDateTime): ZonedDateTime {
        val today = occurrence(now.toLocalDate(), now.zone)
        return if (today.isAfter(now)) today else occurrence(now.toLocalDate().plusDays(1), now.zone)
    }
    fun key(day: LocalDate): String = "$id/$day"
    fun allows(response: Response) = if (kind == TaskKind.MEDICATION) response != Response.COMPLETE
        else response == Response.COMPLETE || response == Response.SKIPPED
}
