package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class WritingPromptsTest {
    @Test fun everyNotebookHasTenDistinctShortIdeasAndCheckInHasTen() {
        val all=NotebookKind.entries.flatMap { kind ->
            (0L..9L).map { WritingPrompts.journal(kind,it) }.also { assertEquals(10,it.toSet().size) }
        } + (0L..9L).map { WritingPrompts.checkIn(it) }
        assertEquals(90,all.size)
        assertEquals(90,all.toSet().size)
        assertTrue(all.all { it.isNotBlank() && it.length<=100 && !it.contains('\n') })
    }
    @Test fun stableWithinDayAndRotatesAcrossDaysWithoutARepeatInTenDays() {
        for(kind in NotebookKind.entries) {
            val day=20454L
            val first=WritingPrompts.journal(kind,day)
            assertEquals(first,WritingPrompts.journal(kind,day))
            assertNotEquals(first,WritingPrompts.journal(kind,day+1))
            assertEquals(first,WritingPrompts.journal(kind,day+10))
        }
        assertNotEquals(WritingPrompts.checkIn(0),WritingPrompts.checkIn(1))
        assertEquals(WritingPrompts.checkIn(0),WritingPrompts.checkIn(10))
    }
    @Test fun signedDayValuesAlwaysResolveWithoutOverflow() {
        for(day in listOf(Long.MIN_VALUE,-11L,-1L,0L,Long.MAX_VALUE)) {
            assertTrue(WritingPrompts.checkIn(day).isNotBlank())
            NotebookKind.entries.forEach { assertTrue(WritingPrompts.journal(it,day).isNotBlank()) }
        }
    }
}
