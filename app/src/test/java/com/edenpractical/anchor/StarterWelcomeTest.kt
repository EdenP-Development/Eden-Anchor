package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class StarterWelcomeTest {
    @Test fun freshEmptyNotebookOffersOptionalSetup() {
        assertTrue(StarterWelcome.shouldOffer(10,10,false,false))
    }
    @Test fun completedOrSkippedSetupDoesNotRepeat() {
        assertFalse(StarterWelcome.shouldOffer(10,10,true,false))
    }
    @Test fun existingRecordsAndUpgradesNeverInterrupt() {
        assertFalse(StarterWelcome.shouldOffer(10,10,false,true))
        assertFalse(StarterWelcome.shouldOffer(10,20,false,false))
        assertFalse(StarterWelcome.shouldOffer(10,20,false,true))
    }
    @Test fun unknownInstallMetadataFailsClosed() {
        assertFalse(StarterWelcome.shouldOffer(0,0,false,false))
        assertFalse(StarterWelcome.shouldOffer(10,0,false,false))
    }
    @Test fun profileImportRoutesOnlySelectedTaskDraftsToReview() {
        assertEquals("Add task",StarterWelcome.importDestination(true,true))
        assertEquals("Today",StarterWelcome.importDestination(true,false))
        assertEquals("Today",StarterWelcome.importDestination(false,true))
        assertEquals("Today",StarterWelcome.importDestination(false,false))
    }
}
