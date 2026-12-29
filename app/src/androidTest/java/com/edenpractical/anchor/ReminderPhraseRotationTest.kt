package com.edenpractical.anchor

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReminderPhraseRotationTest {
    @Test fun onlyAcceptedPostsAdvanceAndPoolsAreIndependent() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="phrase-test-"+UUID.randomUUID()
        val prefs=context.getSharedPreferences(name,Context.MODE_PRIVATE)
        try {
            val tone=ReminderTone.BALANCED
            val kind=ReminderPhrases.Context.ROUTINE
            val seen=mutableListOf<String>()
            val pool=ReminderPhrases.pool(tone,kind)
            assertFalse(ReminderPhraseRotation.post(prefs,tone,kind) { seen.add(it);false })
            assertTrue(prefs.all.isEmpty())
            repeat(pool.size+1) {
                assertTrue(ReminderPhraseRotation.post(prefs,tone,kind) { seen.add(it);true })
            }
            assertEquals(listOf(pool.first())+pool+pool.first(),seen)
            val other=ReminderTone.DIRECT
            ReminderPhraseRotation.post(prefs,other,kind) {
                assertEquals(ReminderPhrases.pool(other,kind).first(),it);true
            }
            val support=ReminderPhrases.Context.SUPPORT
            ReminderPhraseRotation.post(prefs,tone,support) {
                assertEquals(ReminderPhrases.pool(tone,support).first(),it);true
            }
            ReminderPhraseRotation.post(prefs,tone,kind) { assertEquals(pool[1],it);true }
            assertEquals(3,prefs.all.size)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
