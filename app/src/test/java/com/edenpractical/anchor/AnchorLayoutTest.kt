package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class AnchorLayoutTest {
    @Test fun normalWidthLeavesCompactRowsAndSevenDayCalendar() {
        assertFalse(AnchorLayout.stack(393,1f))
        assertEquals(7,AnchorLayout.calendarColumns(393,1f))
    }
    @Test fun narrowerOrLargerTextUsesFewerColumns() {
        assertTrue(AnchorLayout.stack(320,1f))
        assertTrue(AnchorLayout.stack(393,1.4f))
        assertEquals(4,AnchorLayout.calendarColumns(393,1.4f))
        assertEquals(3,AnchorLayout.calendarColumns(320,1f))
        assertEquals(3,AnchorLayout.calendarColumns(393,2f))
    }
    @Test fun subpagesReturnToTheirActualParentAndTopLevelDoesNotIntercept() {
        assertEquals("Today",AnchorLayout.parent("Add task"))
        assertEquals("Today",AnchorLayout.parent("Check-in",true))
        assertEquals("History",AnchorLayout.parent("Mood history"))
        assertEquals("Plan",AnchorLayout.parent("Support people"))
        assertEquals("Settings",AnchorLayout.parent("About"))
        assertEquals("Settings",AnchorLayout.parent("Help"))
        assertEquals("Settings",AnchorLayout.parent("Personal preferences"))
        assertNull(AnchorLayout.parent("My notebooks"))
        assertNull(AnchorLayout.parent("Today"))
        assertNull(AnchorLayout.parent("Check-in"))
    }
}
