package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ConnectionReminderPlanTest {
    private val zone=ZoneId.of("America/New_York")
    private val people=setOf("chosen")
    private val plan=ConnectionReminder("fixture","chosen",ReachNeed.DAY_BOTH,LocalTime.of(18,0),
        setOf(DayOfWeek.MONDAY,DayOfWeek.FRIDAY))
    private fun now(value:String)=ZonedDateTime.parse(value+"[America/New_York]")
    @Test fun nextUsesSelectedDaysAndDoesNotBackfill() {
        val monday=now("2026-12-28T17:59:00-05:00")
        assertEquals(Instant.parse("2026-12-28T23:00:00Z"),ConnectionReminderPlan.next(plan,monday,people))
        assertEquals(Instant.parse("2027-01-01T23:00:00Z"),ConnectionReminderPlan.next(plan,monday.plusMinutes(1),people))
        assertEquals(Instant.parse("2027-01-01T23:00:00Z"),ConnectionReminderPlan.next(plan,monday.plusHours(2),people))
    }
    @Test fun disabledRemovedAndUnsupportedPlansDoNotSchedule() {
        val time=now("2026-12-28T17:59:00-05:00")
        assertNull(ConnectionReminderPlan.next(plan.copy(enabled=false),time,people))
        assertNull(ConnectionReminderPlan.next(plan,time,setOf("someone-else")))
        assertFalse(ConnectionReminderPlan.valid(plan.copy(prompt=ReachNeed.CARE)))
        assertFalse(ConnectionReminderPlan.valid(plan.copy(days=emptySet())))
        assertFalse(ConnectionReminderPlan.valid(plan.copy(personId="")))
        assertFalse(ConnectionReminderPlan.valid(plan.copy(at=LocalTime.of(18,0,1))))
        assertNull(ConnectionReminderPlan.next(plan.copy(prompt=ReachNeed.PRACTICAL),time,people))
    }
    @Test fun clockGapAndOverlapDoNotMoveOrDuplicateReminders() {
        val sunday=plan.copy(days=setOf(DayOfWeek.SUNDAY))
        val gap=sunday.copy(at=LocalTime.of(2,30))
        assertNull(ConnectionReminderPlan.slot(gap,LocalDate.parse("2027-03-14"),zone,people))
        assertEquals(Instant.parse("2027-03-21T06:30:00Z"),
            ConnectionReminderPlan.next(gap,now("2027-03-13T12:00:00-05:00"),people))
        val overlap=sunday.copy(at=LocalTime.of(1,30))
        assertNull(ConnectionReminderPlan.slot(overlap,LocalDate.parse("2027-11-07"),zone,people))
        assertEquals(Instant.parse("2027-11-14T06:30:00Z"),
            ConnectionReminderPlan.next(overlap,now("2027-11-06T12:00:00-04:00"),people))
    }
    @Test fun callbackRechecksSchedulePersonTimeAndPriorPost() {
        val due=Instant.parse("2026-12-28T23:00:00Z")
        val time=now("2026-12-28T18:00:00-05:00")
        assertTrue(ConnectionReminderPlan.canDeliver(plan,due,time,people,null))
        assertTrue(ConnectionReminderPlan.canDeliver(plan,due,time.plusMinutes(14),people,null))
        assertFalse(ConnectionReminderPlan.canDeliver(plan,due,time.minusSeconds(1),people,null))
        assertFalse(ConnectionReminderPlan.canDeliver(plan,due,time.plusMinutes(15),people,null))
        assertFalse(ConnectionReminderPlan.canDeliver(plan,due,time,people,due))
        assertFalse(ConnectionReminderPlan.canDeliver(plan,due,time,emptySet(),null))
        assertFalse(ConnectionReminderPlan.canDeliver(plan.copy(at=LocalTime.of(19,0)),due,time,people,null))
        assertFalse(ConnectionReminderPlan.canDeliver(plan.copy(enabled=false),due,time,people,null))
        assertFalse(ConnectionReminderPlan.canDeliver(plan,due,time.withZoneSameInstant(ZoneId.of("America/Chicago")),people,null))
    }
}
