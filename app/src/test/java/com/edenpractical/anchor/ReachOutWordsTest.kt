package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class ReachOutWordsTest {
    @Test fun suggestedPeopleUseOnlyChosenProfileSituations() {
        val listener=SupportPerson("a","Example A",situations=setOf(SupportSituation.LISTENING))
        val helper=SupportPerson("b","Example B",situations=setOf(SupportSituation.PRACTICAL))
        val untagged=SupportPerson("c","Example C")
        val people=listOf(listener,helper,untagged)
        assertEquals(listOf(listener),ReachNeed.LISTEN.matches(people))
        assertEquals(listOf(helper),ReachNeed.PRACTICAL.matches(people))
        assertTrue(ReachNeed.CARE.matches(people).isEmpty())
        assertEquals(people,ReachNeed.UNSURE.matches(people))
    }
    @Test fun everyNeedHasDistinctEditableStarters() {
        val phrases=ReachNeed.entries.flatMap { need ->
            assertTrue(need.phrases.size>=3);need.phrases
        }
        assertTrue(phrases.size>=21)
        assertEquals(phrases.size,phrases.toSet().size)
        assertTrue(phrases.all { it.isNotBlank() && it.length<=1200 })
    }
}
