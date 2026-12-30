package com.edenpractical.anchor

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class AppointmentRemindersTest {
    private val zone=ZoneId.of("America/Chicago")
    private val sample=NotebookAppointment("sample-reminder","Sample appointment",AppointmentKind.CARE,
        LocalDateTime.of(2030,5,1,9,0),remindMinutes=60)
    @Test fun optionalSlotRejectsStaleEarlyLateAndAmbiguousTimes() {
        val slot=AppointmentReminderPlan.slot(sample,zone)!!
        assertEquals(sample.whenLocal.atZone(zone).toInstant().minusSeconds(3600),slot.due)
        assertFalse(AppointmentReminderPlan.canDeliver(slot,slot.due.toEpochMilli(),slot.due.minusSeconds(1)))
        assertTrue(AppointmentReminderPlan.canDeliver(slot,slot.due.toEpochMilli(),slot.due))
        assertFalse(AppointmentReminderPlan.canDeliver(slot,slot.due.toEpochMilli(),slot.latest))
        assertFalse(AppointmentReminderPlan.canDeliver(slot,slot.due.minusSeconds(60).toEpochMilli(),slot.due))
        assertNull(AppointmentReminderPlan.slot(sample.copy(status=AppointmentStatus.CANCELLED),zone))
        assertNull(AppointmentReminderPlan.slot(sample.copy(status=AppointmentStatus.DONE),zone))
        assertNull(AppointmentReminderPlan.slot(sample.copy(remindMinutes=null),zone))
        assertNull(AppointmentReminderPlan.slot(sample.copy(whenLocal=LocalDateTime.of(2027,3,14,2,30)),zone))
        assertNull(AppointmentReminderPlan.slot(sample.copy(whenLocal=LocalDateTime.of(2027,11,7,1,30)),zone))
        val moved=AppointmentReminderPlan.slot(sample.copy(whenLocal=sample.whenLocal.plusDays(1)),zone)!!
        assertFalse(AppointmentReminderPlan.canDeliver(moved,slot.due.toEpochMilli(),moved.due))
        assertFalse(AppointmentReminderPlan.canDeliver(AppointmentReminderPlan.slot(sample,ZoneId.of("America/New_York"))!!,slot.due.toEpochMilli(),slot.due))
    }
    @Test fun reminderPortableRestoreIsPausedEvenWithoutRoutineTasks() {
        val data=JSONObject()
        AppointmentNotebook.write(data,sample)
        val restored=PortableSnapshot.decode(PortableSnapshot.encode(data))
        assertEquals(listOf(sample),AppointmentNotebook.read(restored))
        val opened=NotebookBackupRestore.Opened(restored)
        assertEquals(0,opened.tasks)
        assertEquals(1,opened.appointmentReminders)
        assertTrue(NotebookBackupRestore.remindersPaused(opened.replacement(JSONObject())))
        val legacy=JSONObject()
        AppointmentNotebook.write(legacy,sample.copy(remindMinutes=null))
        assertFalse(legacy.getJSONObject("appointmentNotebook").getJSONObject(sample.id).has("remindMinutes"))
        assertFalse(NotebookBackupRestore.remindersPaused(NotebookBackupRestore.Opened(legacy).replacement(JSONObject())))
        assertThrows(Exception::class.java){AppointmentNotebook.write(data,sample.copy(remindMinutes=5))}
        val invalid=JSONObject(data.toString())
        invalid.getJSONObject("appointmentNotebook").getJSONObject(sample.id).put("remindMinutes",5)
        assertThrows(Exception::class.java){PortableSnapshot.encode(invalid)}
    }
    @Test fun alarmIdentityIsSeparateAndEditCancelAndRestoredPauseRemoveIt() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val item=sample.copy(id="fixture-appt-alarm",whenLocal=LocalDate.now().plusDays(2).atTime(9,0))
        val data=JSONObject()
        val intent=Intent(ctx,ReminderReceiver::class.java).setAction(AppointmentReminders.ACTION)
            .setData(Uri.Builder().scheme("anchor").authority("appointment").appendPath(item.id).build())
        fun pending()=PendingIntent.getBroadcast(ctx,0,intent,PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        try {
            AppointmentReminders.cancel(ctx,item.id,true)
            AppointmentNotebook.write(data,item);store.write(data)
            AppointmentReminders.refresh(ctx,item.id)
            assertNotNull(pending())
            AppointmentNotebook.write(data,item.copy(status=AppointmentStatus.CANCELLED));store.write(data)
            AppointmentReminders.refresh(ctx,item.id);assertNull(pending())
            AppointmentNotebook.write(data,item);store.write(data)
            AppointmentReminders.refresh(ctx,item.id);assertNotNull(pending())
            data.put(NotebookBackupRestore.REVIEW_KEY,true);store.write(data)
            AppointmentReminders.rebuild(ctx);assertNull(pending())
            assertEquals(data.toString(),store.read().toString())
        }finally{AppointmentReminders.cancel(ctx,item.id,true);store.write(prior)}
    }
}
