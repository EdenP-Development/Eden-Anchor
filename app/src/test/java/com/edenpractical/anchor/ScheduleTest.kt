package com.edenpractical.anchor
import org.junit.Test
import org.junit.Assert.*
import java.time.*
class ScheduleTest {
    private val zone=ZoneId.of("America/Chicago")
    private val task=DailyTask("one","Example",8,0,TaskKind.MEDICATION)
    @Test fun futureToday(){ val now=LocalDateTime.of(2026,12,28,7,0).atZone(zone);assertEquals(now.toLocalDate(),task.next(now).toLocalDate()) }
    @Test fun elapsedTomorrow(){val now=LocalDateTime.of(2026,12,28,8,0).atZone(zone);assertEquals(now.toLocalDate().plusDays(1),task.next(now).toLocalDate())}
    @Test fun springTransition(){val t=DailyTask("two","Example",2,30,TaskKind.ROUTINE);val due=t.occurrence(LocalDate.of(2026,3,8),zone);assertEquals(3,due.hour);assertEquals(30,due.minute)}
    @Test fun repeatedHourSingleOccurrence(){val t=DailyTask("two","Example",1,30,TaskKind.ROUTINE);val d=LocalDate.of(2026,11,1);assertEquals("-05:00",t.occurrence(d,zone).offset.toString())}
    @Test fun explicitMedicationStates(){assertTrue(task.allows(Response.UNSURE));assertTrue(task.allows(Response.NOT_TAKEN));assertFalse(task.allows(Response.COMPLETE))}
    @Test fun routineCannotRecordDose(){assertFalse(task.copy(kind=TaskKind.ROUTINE).allows(Response.TAKEN))}
    @Test fun distinctOccurrences(){assertNotEquals(task.key(LocalDate.of(2026,12,28)),task.key(LocalDate.of(2026,12,29)))}
    @Test(expected=IllegalArgumentException::class) fun invalidClock(){task.copy(hour=24)}
    @Test fun boundedFollowUps(){val t=task.copy(followUps=true);val d=LocalDate.of(2026,12,28);assertEquals(listOf(0,15,30),t.reminderSlots(d,zone).map{it.minute})}
    @Test fun responseStopsToday(){val t=task.copy(followUps=true);val now=LocalDateTime.of(2026,12,28,8,1).atZone(zone);assertEquals(now.toLocalDate().plusDays(1),t.nextReminder(now){it==now.toLocalDate()}?.toLocalDate())}
    @Test fun unconfirmedGetsNextFollowUp(){val now=LocalDateTime.of(2026,12,28,8,1).atZone(zone);assertEquals(15,task.copy(followUps=true).nextReminder(now){false}?.minute ?: -1)}
    @Test fun noDayRollover(){val t=task.copy(hour=23,minute=50,followUps=true);assertEquals(1,t.reminderSlots(LocalDate.of(2026,12,28),zone).size)}
    @Test fun followUpsOptIn(){assertEquals(1,task.reminderSlots(LocalDate.of(2026,12,28),zone).size)}
}
