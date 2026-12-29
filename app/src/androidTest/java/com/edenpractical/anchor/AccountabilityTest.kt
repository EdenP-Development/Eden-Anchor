package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class AccountabilityTest {
    private val zone=ZoneId.of("America/Chicago")
    private val day=LocalDate.of(2026,12,29)
    private val task=DailyTask("test-task","Example routine",8,0,TaskKind.ROUTINE,true)
    private val person=SupportPerson("example-person","Example supporter",phone="5550100")
    private fun fixture(t:DailyTask=task):JSONObject = JSONObject().also {
        PrivateStore.putTasks(it,listOf(t))
        SupportPeople.write(it,person)
    }
    @Test fun optInAddsOnlyOneSlotAndNeverBeforeDelay() {
        val data=fixture()
        val start=task.occurrence(day,zone)
        assertNull(Accountability.slot(data,task,day,zone))
        Accountability.write(data,task.id,AccountabilityRule(person.id,30))
        assertEquals(3,Accountability.slots(data,task,day,zone).size)
        assertFalse(Accountability.promptDue(data,task,start.plusMinutes(29)))
        assertTrue(Accountability.promptDue(data,task,start.plusMinutes(30)))
        Accountability.write(data,task.id,AccountabilityRule(person.id,60))
        assertEquals(4,Accountability.slots(data,task,day,zone).size)
        assertEquals(start.plusMinutes(60),Accountability.next(data,task,start.plusMinutes(31)))
    }
    @Test fun recordedResponseStopsPromptAndNextOccurrenceIsTomorrow() {
        val data=fixture()
        val start=task.occurrence(day,zone)
        Accountability.write(data,task.id,AccountabilityRule(person.id,30))
        data.put("responses",JSONObject().put(task.key(day),JSONObject().put("status","SKIPPED")))
        assertFalse(Accountability.promptDue(data,task,start.plusMinutes(31)))
        assertEquals(start.plusDays(1),Accountability.next(data,task,start))
    }
    @Test fun disableAndRemoveRecipientInvalidateRule() {
        val data=fixture()
        Accountability.write(data,task.id,AccountabilityRule(person.id,30))
        Accountability.write(data,task.id,null)
        assertNull(Accountability.read(data,task.id))
        Accountability.write(data,task.id,AccountabilityRule(person.id,30))
        SupportPeople.remove(data,person.id)
        assertNull(Accountability.slot(data,task,day,zone))
        Accountability.clearForPerson(data,person.id)
        assertNull(Accountability.read(data,task.id))
    }
    @Test fun lateTaskNeverEscalatesIntoNextDay() {
        val late=task.copy(hour=23,minute=45)
        val data=fixture(late)
        Accountability.write(data,late.id,AccountabilityRule(person.id,30))
        assertNull(Accountability.slot(data,late,day,zone))
        assertEquals(late.reminderSlots(day,zone),Accountability.slots(data,late,day,zone))
    }
}
