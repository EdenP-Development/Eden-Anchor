package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test
import com.edenpractical.anchor.FocusInterruptionPolicy.Entry
import com.edenpractical.anchor.FocusInterruptionPolicy.Inputs
import com.edenpractical.anchor.FocusInterruptionPolicy.Session

class FocusInterruptionPolicyTest {
    private val start = 1000L
    private val duration = FocusInterruptionPolicy.MAX_DURATION_MS
    private val gap = FocusInterruptionPolicy.COOLDOWN_MS
    private val input = Inputs(start,true,Session(start,duration),false,true,true,true,true,Entry.SELECTED_NONESSENTIAL)
    private fun reserve(value: Inputs) = FocusInterruptionPolicy.reserve(value)

    @Test fun requiresExplicitSessionAndOptIn() {
        assertNull(reserve(input.copy(session=null)))
        assertNull(reserve(input.copy(focusEnabled=false)))
        assertNull(reserve(input.copy(paused=true)))
    }
    @Test fun requiresCurrentAuthorizationsAndUnlockedScreen() {
        assertNull(reserve(input.copy(usageAuthorized=false)))
        assertNull(reserve(input.copy(overlayAuthorized=false)))
        assertNull(reserve(input.copy(screenUnlocked=false)))
    }
    @Test fun requiresPendingRoutineAndNewEligibleEntry() {
        assertNull(reserve(input.copy(hasUnconfirmedSelectedRoutine=false)))
        Entry.values().filter { it != Entry.SELECTED_NONESSENTIAL }.forEach {
            assertNull(reserve(input.copy(entry=it)))
        }
        assertNotNull(reserve(input))
    }
    @Test fun reservationIsImmutableAndGlobalCooldownApplies() {
        val first = reserve(input)!!
        assertEquals(0,input.session!!.promptCount)
        assertEquals(1,first.promptCount)
        assertEquals(start,first.lastPromptAtMs!!)
        assertNull(reserve(input.copy(session=first,nowMs=start+gap-1)))
        assertEquals(2,reserve(input.copy(session=first,nowMs=start+gap))!!.promptCount)
    }
    @Test fun capIsAcrossWholeSession() {
        val first = reserve(input)!!
        val second = reserve(input.copy(session=first,nowMs=start+gap))!!
        val third = reserve(input.copy(session=second,nowMs=start+2*gap))!!
        assertEquals(3,third.promptCount)
        assertNull(reserve(input.copy(session=third,nowMs=start+3*gap)))
    }
    @Test fun sessionExpiresAndClockAnomaliesFailOpen() {
        assertNull(reserve(input.copy(nowMs=start-1)))
        assertNull(reserve(input.copy(nowMs=start+duration)))
        assertNull(reserve(input.copy(session=Session(-1L,duration))))
        assertNull(reserve(input.copy(session=Session(start,0L))))
        assertNull(reserve(input.copy(session=Session(start,duration+1))))
        assertNotNull(reserve(input.copy(nowMs=start+duration-1)))
    }
    @Test fun inconsistentSessionCannotReserve() {
        listOf(Session(start,duration,-1),Session(start,duration,1),
            Session(start,duration,0,start),Session(start,duration,1,start-1),
            Session(start,duration,1,start+1)).forEach {
            assertNull(reserve(input.copy(session=it)))
        }
    }
    @Test fun stopOrProcessLossDoesNotResumeOldSession() {
        val first = reserve(input)!!
        assertNull(reserve(input.copy(session=first,focusEnabled=false,nowMs=start+gap)))
        assertNull(reserve(input.copy(session=null,nowMs=start+gap)))
    }
}
