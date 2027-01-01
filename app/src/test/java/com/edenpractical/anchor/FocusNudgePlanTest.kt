package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class FocusNudgePlanTest {
    private val minute=FocusNudgePlan.MINUTE
    private fun start()=FocusNudgePlan.start(0,120*minute)
    private fun observation(now:Long=0,entry:Long=1)=FocusNudgePlan.Observation(
        now,entry,FocusNudgePlan.Eligibility.VERIFIED_CHOSEN_DISCRETIONARY,true,true,true,true,true,true
    )
    @Test fun onlyAnEligibleNewEntryWithAnOpenRoutinePrompts() {
        val first=FocusNudgePlan.evaluate(start(),observation())
        assertTrue(first.showReminder)
        assertEquals(1,first.session.prompts)
        assertFalse(FocusNudgePlan.evaluate(first.session,observation(20*minute)).showReminder)
        assertFalse(FocusNudgePlan.evaluate(start(),observation().copy(hasOpenChosenRoutine=false)).showReminder)
        assertFalse(FocusNudgePlan.evaluate(start(),observation().copy(focusActive=false)).showReminder)
    }
    @Test fun uncertainOrEssentialForegroundNeverPrompts() {
        for(o in listOf(observation().copy(verifiedForeground=false),
            observation().copy(eligibility=FocusNudgePlan.Eligibility.OTHER_OR_UNKNOWN),
            observation(entry=0))) {
            assertFalse(FocusNudgePlan.evaluate(start(),o).showReminder)
        }
    }
    @Test fun suppressedEntryIsNotReplayedWhenRoutineBecomesDue() {
        val suppressed=FocusNudgePlan.evaluate(start(),observation().copy(hasOpenChosenRoutine=false))
        assertFalse(FocusNudgePlan.evaluate(suppressed.session,observation(minute)).showReminder)
        assertTrue(FocusNudgePlan.evaluate(suppressed.session,observation(minute,2)).showReminder)
    }
    @Test fun cooldownIsGlobalAcrossFreshEntriesAndConsumesSuppressedEntry() {
        val first=FocusNudgePlan.evaluate(start(),observation())
        val second=FocusNudgePlan.evaluate(first.session,observation(minute,2))
        assertFalse(second.showReminder)
        assertFalse(FocusNudgePlan.evaluate(second.session,observation(15*minute,2)).showReminder)
        assertTrue(FocusNudgePlan.evaluate(second.session,observation(15*minute,3)).showReminder)
    }
    @Test fun sessionCapPreventsMoreThanFourNudges() {
        var session=start()
        for(i in 1..4) {
            val decision=FocusNudgePlan.evaluate(session,observation((i-1)*15*minute,i.toLong()))
            assertTrue(decision.showReminder);session=decision.session
        }
        assertFalse(FocusNudgePlan.evaluate(session,observation(60*minute,5)).showReminder)
    }
    @Test fun permissionLossLockAndExplicitStopRequireFreshStart() {
        for(o in listOf(observation().copy(usageAllowed=false),observation().copy(overlayAllowed=false),
            observation().copy(unlocked=false))) {
            val denied=FocusNudgePlan.evaluate(start(),o)
            assertFalse(denied.showReminder)
            assertTrue(denied.session.stopped)
            assertFalse(FocusNudgePlan.evaluate(denied.session,observation(minute,2)).showReminder)
        }
        assertFalse(FocusNudgePlan.evaluate(FocusNudgePlan.stop(start()),observation()).showReminder)
    }
    @Test fun elapsedTimeReversalAndExpiryStopSession() {
        val advanced=FocusNudgePlan.evaluate(start(),observation(5*minute))
        val reversed=FocusNudgePlan.evaluate(advanced.session,observation(4*minute,2))
        assertTrue(reversed.session.stopped);assertFalse(reversed.showReminder)
        val expired=FocusNudgePlan.evaluate(start(),observation(120*minute))
        assertTrue(expired.session.stopped);assertFalse(expired.showReminder)
    }
    @Test fun oldTransitionTokenCannotCreateAdditionalNudge() {
        val first=FocusNudgePlan.evaluate(start(),observation(entry=5))
        assertFalse(FocusNudgePlan.evaluate(first.session,observation(20*minute,4)).showReminder)
    }
}
