package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StarterGuideTest {
    @Test fun bundledExampleMatchesRealImporterAndRemainsDraftOnly() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val guide=StarterGuide.text(context)
        assertTrue(guide.contains(StarterProfiles.SCHEMA))
        assertTrue(guide.contains("BEGIN EXAMPLE JSON"))
        assertTrue(guide.contains("END EXAMPLE JSON"))
        val example=guide.substringAfter("BEGIN EXAMPLE JSON\n").substringBefore("\nEND EXAMPLE JSON")
        val profile=StarterProfiles.parse(example)
        val data=JSONObject()
        StarterProfiles.apply(data,profile,StarterSection.entries.toSet())
        assertEquals("Sample",PreferredName.read(data))
        assertEquals(2,StarterDrafts.read(data).size)
        assertTrue(PrivateStore.tasks(data).isEmpty())
        assertTrue(JournalEntries.read(data).isEmpty())
        assertEquals("starter-my-ideas",StarterPrompts.read(data).single().notebookId)
        assertEquals("",SupportPeople.read(data).single().phone)
        assertFalse(data.has("accountability"))
        assertTrue(guide.contains("No personal records are sent from Anchor to the AI"))
    }

    @Test fun guideSaveRequiresUserSelectedContentDestination() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assertThrows(IllegalArgumentException::class.java) {
            StarterGuide.save(context,android.net.Uri.parse("file:///fixture.txt"))
        }
        assertTrue(StarterGuide.NAME.endsWith(".txt"))
    }
}
