package com.edenpractical.anchor

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class ConsistencySummary(
    val current:Int,
    val longest:Int,
    val totalDays:Int,
    val todayRecorded:Boolean,
    val recent:List<Pair<LocalDate,Boolean>>
)

/** Counts days with a record, independent of the contents or mood score. */
object Consistency {
    fun summarize(instants:List<Instant>,today:LocalDate,zone:ZoneId):ConsistencySummary {
        val dates=instants.map { it.atZone(zone).toLocalDate() }.filter { !it.isAfter(today) }.toSortedSet()
        var run=0
        var longest=0
        var previous:LocalDate?=null
        for(date in dates) {
            run=if(previous?.plusDays(1)==date) run+1 else 1
            longest=maxOf(longest,run)
            previous=date
        }
        // The current day remains open; yesterday's streak survives until today ends.
        val current=if(previous==today || previous==today.minusDays(1)) run else 0
        val recent=(6 downTo 0).map { offset ->
            val day=today.minusDays(offset.toLong())
            day to (day in dates)
        }
        return ConsistencySummary(current,longest,dates.size,today in dates,recent)
    }
}
