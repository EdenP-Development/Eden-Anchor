package com.edenpractical.anchor

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ConsistencyTest {
    private val today=LocalDate.of(2026,12,29)
    private val zone=ZoneId.of("America/Chicago")
    private fun dates(vararg offsets:Long)=offsets.map { today.minusDays(it).atTime(12,0).atZone(zone).toInstant() }
    @Test fun duplicateEntriesCountAsOneDay() {
        val result=Consistency.summarize(dates(0,0,1,2),today,zone)
        assertEquals(3,result.current);assertEquals(3,result.longest);assertEquals(3,result.totalDays)
        assertTrue(result.todayRecorded);assertEquals(3,result.recent.count { it.second })
    }
    @Test fun yesterdayStreakIsStillActiveWhileTodayIsOpen() {
        val result=Consistency.summarize(dates(1,2,3),today,zone)
        assertEquals(3,result.current);assertFalse(result.todayRecorded)
    }
    @Test fun gapsResetOnlyCurrentAndPreserveBest() {
        val result=Consistency.summarize(dates(0,2,3,4,8),today,zone)
        assertEquals(1,result.current);assertEquals(3,result.longest);assertEquals(5,result.totalDays)
        assertEquals(0,Consistency.summarize(dates(2,3),today,zone).current)
    }
    @Test fun calendarZoneAndFutureDatesAreHandled() {
        val result=Consistency.summarize(listOf(Instant.parse("2026-12-29T01:00:00Z"))+dates(-1),today,zone)
        assertEquals(1,result.current);assertFalse(result.todayRecorded);assertEquals(1,result.totalDays)
        assertEquals(today.minusDays(6),result.recent.first().first)
        assertEquals(today,result.recent.last().first)
    }
    @Test fun emptyHistoryHasNoStreak() {
        val result=Consistency.summarize(emptyList(),today,zone)
        assertEquals(0,result.current);assertEquals(0,result.longest);assertEquals(0,result.totalDays)
        assertFalse(result.recent.any { it.second })
    }
}
