package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class ReminderPhrasesTest {
    @Test fun allNinePoolsHaveEighteenDistinctShortPhrases() {
        val all=mutableListOf<String>()
        for(tone in ReminderTone.entries) for(kind in ReminderPhrases.Context.entries) {
            val pool=ReminderPhrases.pool(tone,kind)
            assertTrue(pool.size>=18)
            assertEquals(pool.size,pool.toSet().size)
            assertTrue(pool.all { it.isNotBlank() && it.length<=130 })
            all.addAll(pool)
        }
        assertTrue(all.size>=162)
        assertEquals(all.size,all.toSet().size)
    }
    @Test fun eachPoolCyclesOnlyAfterExhaustionAndNormalizesIndices() {
        for(tone in ReminderTone.entries) for(kind in ReminderPhrases.Context.entries) {
            val pool=ReminderPhrases.pool(tone,kind)
            assertEquals(pool,pool.indices.map { ReminderPhrases.phrase(tone,kind,it) })
            assertEquals(pool.first(),ReminderPhrases.phrase(tone,kind,pool.size))
            assertEquals(pool.last(),ReminderPhrases.phrase(tone,kind,-1))
        }
    }
    @Test fun supportTakesPriorityOverFocus() {
        assertEquals(ReminderPhrases.Context.SUPPORT,ReminderPhrases.context(true,true))
        assertEquals(ReminderPhrases.Context.FOCUS,ReminderPhrases.context(false,true))
        assertEquals(ReminderPhrases.Context.ROUTINE,ReminderPhrases.context(false,false))
    }
}
