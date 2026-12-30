package com.edenpractical.anchor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class JournalDraftsTest {
    private val page=JournalEntry("sample",NotebookKind.DAILY,"Example","Original",Instant.parse("2026-01-01T12:00:00Z"))
    @Test fun partialEncryptedDraftDoesNotChangeSavedRecords() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val drafts=JournalDraftStore(ctx)
        val prior=drafts.read()
        val store=PrivateStore(ctx)
        val before=store.read().toString()
        val partial=JournalDraft(page.copy(body=""),page)
        try {
            drafts.write(partial)
            assertEquals(partial,JournalDraftStore(ctx).read())
            assertEquals(before,store.read().toString())
            assertFalse(JournalDrafts.canCommit(JSONObject(),partial))
            drafts.clear()
            assertNull(JournalDraftStore(ctx).read())
        } finally {
            if(prior==null)drafts.clear()else drafts.write(prior)
        }
    }
    @Test fun commitIsIdempotentAndStaleDraftCannotOverwriteOrRecreateSavedPage() {
        val data=JSONObject()
        JournalEntries.write(data,page)
        val draft=JournalDraft(page.copy(body="Edited example"),page)
        assertEquals(draft,JournalDrafts.decode(JournalDrafts.encode(draft)))
        assertTrue(JournalDrafts.canCommit(data,draft))
        JournalDrafts.commit(data,draft);JournalDrafts.commit(data,draft)
        assertEquals(listOf(draft.page),JournalEntries.read(data))
        JournalEntries.write(data,page.copy(body="Newer saved writing"))
        assertFalse(JournalDrafts.canCommit(data,draft))
        assertThrows(Exception::class.java){JournalDrafts.commit(data,draft)}
        JournalEntries.remove(data,page.id)
        assertFalse(JournalDrafts.canCommit(data,draft))
        val newDraft=JournalDraft(page.copy(id="new"))
        assertTrue(JournalDrafts.canCommit(data,newDraft))
        JournalDrafts.commit(data,newDraft)
        assertEquals(listOf(newDraft.page),JournalEntries.read(data))
        assertFalse(JournalDrafts.valid(newDraft.copy(page=newDraft.page.copy(body="a".repeat(6001)))))
    }
}
