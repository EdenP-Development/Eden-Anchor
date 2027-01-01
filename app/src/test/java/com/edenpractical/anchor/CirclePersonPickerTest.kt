package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class CirclePersonPickerTest {
    private val a=CirclePair("a".repeat(64),1,false)
    private val b=CirclePair("b".repeat(64),2,false)
    private val c=CirclePair("c".repeat(64),3,true)
    @Test fun singleConnectionConvenienceButMultipleRequireChoice(){
        assertNull(CirclePersonPicker.selected(emptyList(),null))
        assertEquals(a,CirclePersonPicker.selected(listOf(a),null))
        assertNull(CirclePersonPicker.selected(listOf(a,b),null))
        assertEquals(b,CirclePersonPicker.selected(listOf(a,b),b.pairId))
    }
    @Test fun missingChoiceNeverSilentlySwitchesRecipient(){
        assertNull(CirclePersonPicker.selected(listOf(a),b.pairId))
        assertNull(CirclePersonPicker.selected(listOf(a,c),b.pairId))
        assertEquals(b,CirclePersonPicker.selected(listOf(b,a),b.pairId))
    }
    @Test fun labelsUseStableDisplayOrderAndNoRawIdentifiers(){
        val pairs=listOf(c,b,a)
        assertEquals(listOf(a,b,c),CirclePersonPicker.ordered(pairs))
        assertEquals("Unnamed connection 1",CirclePersonPicker.label(a,pairs,emptyMap()))
        assertEquals("Example",CirclePersonPicker.label(b,pairs,mapOf(b.pairId to "Example")))
        assertEquals("You're connected",CirclePersonPicker.label(a,listOf(a),emptyMap()))
    }
    @Test fun duplicateLabelsAreDistinguished(){
        val names=mapOf(a.pairId to "Example",b.pairId to "example")
        assertEquals("Example · Connection 1",CirclePersonPicker.label(a,listOf(b,a),names))
        assertEquals("example · Connection 2",CirclePersonPicker.label(b,listOf(b,a),names))
    }
    @Test fun inboxOnlyUsesExactSelectedPair(){
        val first=CircleInboxItem(a.pairId,"d".repeat(64),CircleSignal.HEART,1,10,20)
        val second=CircleInboxItem(b.pairId,"e".repeat(64),CircleSignal.HEART,2,11,20)
        val inbox=listOf(second,first)
        assertEquals(listOf(first),CirclePersonPicker.notesFor(a,inbox))
        assertEquals(listOf(second),CirclePersonPicker.notesFor(b,inbox))
        assertTrue(CirclePersonPicker.notesFor(c,inbox).isEmpty())
        assertTrue(CirclePersonPicker.notesFor(null,inbox).isEmpty())
    }
}
