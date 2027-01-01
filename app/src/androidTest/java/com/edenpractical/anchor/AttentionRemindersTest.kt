package com.edenpractical.anchor

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AttentionRemindersTest {
    private val day = LocalDate.of(2027, 1, 1)
    private val zone = ZoneId.of("America/Chicago")
    private val task = DailyTask("example", "Example routine", 8, 0, TaskKind.ROUTINE, true)
    private val now = day.atTime(8, 30).atZone(zone)
    private val slot = now.toInstant().toEpochMilli()
    private fun data(t: DailyTask = task) = JSONObject().also {
        PrivateStore.putTasks(it, listOf(t))
        FocusMode.setEnabled(it, true)
        FocusMode.select(it, t.id, true)
    }

    @Test fun onlyFreshFinalFollowUpIsEligible() {
        val d = data()
        assertTrue(AttentionReminders.eligible(d, task, day, slot, now))
        assertFalse(AttentionReminders.eligible(d, task, day, slot - 15 * 60_000L, now))
        assertFalse(AttentionReminders.eligible(d, task, day, slot, now.minusSeconds(1)))
        assertFalse(AttentionReminders.eligible(d, task, day, slot, now.plusMinutes(16)))
        assertFalse(AttentionReminders.eligible(d, task, day, slot, now.plusDays(1)))
        val noFollowUps = task.copy(followUps = false)
        assertFalse(AttentionReminders.eligible(data(noFollowUps), noFollowUps, day, slot, now))
    }

    @Test fun focusAndRecordedAnswersTakePrecedence() {
        val d = data()
        FocusMode.pause(d, now)
        assertFalse(AttentionReminders.eligible(d, task, day, slot, now))
        FocusMode.resume(d)
        FocusMode.select(d, task.id, false)
        assertFalse(AttentionReminders.eligible(d, task, day, slot, now))
        FocusMode.select(d, task.id, true)
        FocusMode.setEnabled(d, false)
        assertFalse(AttentionReminders.eligible(d, task, day, slot, now))
        FocusMode.setEnabled(d, true)
        d.put("responses", JSONObject().put(task.key(day), "SKIPPED"))
        assertFalse(AttentionReminders.eligible(d, task, day, slot, now))
    }

    @Test fun answeringOneTaskClearsOnlyItsOwnAttentionNotice() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("anchor_attention_reminders", android.content.Context.MODE_PRIVATE)
        val prior = prefs.getString("activeTask", null)
        try {
            prefs.edit().putString("activeTask", "synthetic-task-a").commit()
            AttentionReminders.cancelForTask(context, "synthetic-task-b")
            assertEquals("synthetic-task-a", prefs.getString("activeTask", null))
            AttentionReminders.cancelForTask(context, "synthetic-task-a")
            assertNull(prefs.getString("activeTask", null))
        } finally {
            prefs.edit().putString("activeTask", prior).commit()
        }
    }

    @Test fun cooldownAcrossTasksAndClockChanges() {
        assertTrue(AttentionReminders.outsideCooldown(0L, slot))
        assertFalse(AttentionReminders.outsideCooldown(slot, slot))
        assertFalse(AttentionReminders.outsideCooldown(slot, slot - 1))
        assertFalse(AttentionReminders.outsideCooldown(slot, slot + 29 * 60_000L))
        assertTrue(AttentionReminders.outsideCooldown(slot, slot + 30 * 60_000L))
    }
}
