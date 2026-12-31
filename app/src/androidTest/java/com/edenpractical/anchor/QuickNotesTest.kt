package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickNotesTest {
    @Test fun savedShortcutsAreLocalBoundedAndRemovable() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=PrivateStore.quickNoteStore(ctx)
        val original=raw.read()
        try {
            raw.write(JSONObject())
            val notes=QuickNotes(ctx)
            assertTrue(notes.read().isEmpty())
            notes.save("I love you ❤️")
            notes.save("I love you ❤️")
            assertEquals(listOf("I love you ❤️"),QuickNotes(ctx).read())
            for(i in 1 until QuickNotes.MAX_NOTES)notes.save("Note "+i)
            assertEquals(QuickNotes.MAX_NOTES,notes.read().size)
            assertTrue(runCatching { notes.save("Too many") }.isFailure)
            assertFalse(QuickNotes.valid(" "))
            assertFalse(QuickNotes.valid("x".repeat(QuickNotes.MAX_LENGTH+1)))
            notes.remove("I love you ❤️")
            assertEquals(QuickNotes.MAX_NOTES-1,QuickNotes(ctx).read().size)
        } finally { raw.write(original) }
    }
}
