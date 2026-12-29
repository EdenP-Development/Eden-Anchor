package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class GroundingCardsTest {
    @Test fun optionalExercisesHaveShortReadableSteps() {
        assertEquals(3,GroundingCard.entries.size)
        assertEquals(5,GroundingCard.SURROUNDINGS.steps.size)
        assertTrue(GroundingCard.entries.all { card -> card.steps.size in 3..5 &&
            card.steps.all { it.title.isNotBlank() && it.prompt.isNotBlank() && it.prompt.length<=220 } })
    }
}
