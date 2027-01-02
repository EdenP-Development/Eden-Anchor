package com.edenpractical.anchor

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MoodHistoryTest {
    private val today=LocalDate.parse("2026-12-29")
    private val zone=ZoneId.of("America/Chicago")
    private fun sample(time:String,mood:Int)=MoodSample(Instant.parse(time),mood)
    @Test fun sameLocalDayKeepsAllFeelings() {
        val days=MoodHistory.summarize(listOf(
            sample("2026-12-29T07:00:00Z",1),
            sample("2026-12-29T08:00:00Z",5),
            sample("2026-12-29T22:00:00Z",5)
        ),today,zone,7)
        assertEquals(7,days.size)
        assertEquals(listOf(1,0,0,0,2),days.last().counts)
        assertEquals(3,days.last().total)
        assertEquals(1,days.last().lowest)
        assertEquals(5,days.last().highest)
    }
    @Test fun missingDatesRemainUnrecorded() {
        val days=MoodHistory.summarize(emptyList(),today,zone,30)
        assertEquals(today.minusDays(29),days.first().date)
        assertEquals(today,days.last().date)
        assertTrue(days.all { it.total==0 && it.lowest==null && it.highest==null })
    }
    @Test fun midnightUsesDeviceZoneNotUtc() {
        val days=MoodHistory.summarize(listOf(sample("2026-12-29T01:00:00Z",3)),today,zone,7)
        assertEquals(1,days[5].total)
        assertEquals(0,days[6].total)
    }
    @Test fun ignoresOutsideWindowAndInvalidRatings() {
        val days=MoodHistory.summarize(listOf(
            sample("2026-12-22T18:00:00Z",3),
            sample("2026-12-23T18:00:00Z",2),
            sample("2026-12-29T18:00:00Z",0),
            sample("2026-12-29T18:00:00Z",6),
            sample("2026-12-30T18:00:00Z",4)
        ),today,zone,7)
        assertEquals(1,days.sumOf { it.total })
        assertEquals(2,days.first().lowest)
    }
    @Test fun breakdownUsesOnlyRecordedFeelingsInSelectedWindow() {
        val samples=listOf(
            sample("2026-12-28T18:00:00Z",1),
            sample("2026-12-29T08:00:00Z",5),
            sample("2026-12-29T18:00:00Z",5),
            sample("2026-12-14T18:00:00Z",3),
            sample("2026-12-30T18:00:00Z",2),
            sample("2026-12-29T18:00:00Z",0)
        )
        val week=MoodHistory.summarize(samples,today,zone,7)
        val month=MoodHistory.summarize(samples,today,zone,30)
        assertEquals(listOf(1,0,0,0,2),MoodHistory.breakdown(week))
        assertEquals(listOf(1,0,1,0,2),MoodHistory.breakdown(month))
        assertEquals(week.sumOf { it.total },MoodHistory.breakdown(week).sum())
        assertEquals(listOf(0,0,0,0,0),MoodHistory.breakdown(MoodHistory.summarize(emptyList(),today,zone,30)))
    }
}
