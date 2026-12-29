package com.edenpractical.anchor

import org.junit.Assert.*
import org.junit.Test

class BalanceUsageTest {
    private fun e(app:String,millis:Long,start:Boolean,activity:String="a")=BalanceUsage.Event(app,activity,millis,start)
    @Test fun selectionFiltersOtherAppsAndConsentBoundary() {
        val actual=BalanceUsage.estimate(mapOf("video" to 100L),listOf(
            e("video",90,true),e("video",110,false),e("other",120,true),e("video",130,true),e("video",180,false),
            e("other",190,false)),0,200)
        assertEquals(setOf("video"),actual.keys)
        assertEquals(BalanceUsage.Estimate(50,1,true),actual["video"])
    }
    @Test fun beforeDayAndOpenSessionsAreNotInvented() {
        val actual=BalanceUsage.estimate(mapOf("a" to 1L),listOf(e("a",90,true),e("a",110,false),e("a",150,true)),100,200)
        assertEquals(BalanceUsage.Estimate(0,0,true),actual["a"])
    }
    @Test fun overlappingActivitiesWithinAnAppAreNotDoubleCounted() {
        val actual=BalanceUsage.estimate(mapOf("a" to 1L),listOf(e("a",10,true),e("a",20,true,"b"),e("a",30,false),e("a",40,false,"b")),0,50)
        assertEquals(BalanceUsage.Estimate(30,1,false),actual["a"])
    }
    @Test fun emptyEventsDoNotAssertZeroUsageAndSeparateAppTimeCanOverlap() {
        val actual=BalanceUsage.estimate(mapOf("a" to 1L,"b" to 1L,"c" to 1L),listOf(
            e("a",10,true),e("b",20,true),e("a",30,false),e("b",40,false)),0,50)
        assertEquals(20L,actual["a"]!!.millis)
        assertEquals(20L,actual["b"]!!.millis)
        assertEquals(0,actual["c"]!!.completed)
    }
}
