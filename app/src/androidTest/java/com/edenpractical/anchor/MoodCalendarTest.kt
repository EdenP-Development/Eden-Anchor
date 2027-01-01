package com.edenpractical.anchor

import android.content.Intent
import android.os.Build
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@RunWith(AndroidJUnit4::class)
class MoodCalendarTest {
    @Test fun calendarRetainsMixedFeelingsAndMissingDaysAcrossDateRanges() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val zone=ZoneId.systemDefault()
        val today=LocalDate.now(zone)
        val instant=today.atTime(12,0).atZone(zone).toInstant()
        val fixture=JSONObject()
        CheckInRecords.save(fixture,1,"",instant)
        CheckInRecords.save(fixture,5,"",instant.plusSeconds(1))
        CheckInRecords.save(fixture,5,"",instant.plusSeconds(2))
        fun views(view:View):List<TextView> {
            if(view is TextView)return listOf(view)
            if(view is ViewGroup)return (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
            return emptyList()
        }
        val dateFmt=DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
        fun desc(day:LocalDate,label:String,count:Int)=day.format(dateFmt)+", "+label+": $count check-ins"
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","History").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun current()=views(activity.window.decorView)
                    fun tap(label:String) { (current().first { it is Button && it.text.toString()==label } as Button).performClick() }
                    fun cell(day:LocalDate,label:String,count:Int)=current().firstOrNull { it.contentDescription?.toString()==desc(day,label,count) }
                    tap("Mood over time")
                    assertEquals("●",cell(today,"Very low",1)?.text?.toString())
                    assertEquals("2",cell(today,"Very good",2)?.text?.toString())
                    assertEquals("",cell(today.minusDays(1),"Okay",0)?.text?.toString())
                    tap("30 days")
                    assertEquals("",cell(today.minusDays(29),"Very low",0)?.text?.toString())
                    assertEquals("2",cell(today,"Very good",2)?.text?.toString())
                    assertEquals(3,store.read().getJSONArray("checkIns").length())
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }

    @Test fun datedMoodDetailsRespectScreenshotPrivacy() {
        // WindowInspector is a public API on Android 10 and newer.
        if(Build.VERSION.SDK_INT < 29)return
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val prefs=context.getSharedPreferences("anchor_screen_privacy",0)
        val previous=prefs.all["allow_screenshots"] as? Boolean
        val zone=ZoneId.systemDefault()
        val today=LocalDate.now(zone)
        val fixture=JSONObject()
        val note="Synthetic mood detail privacy test"
        CheckInRecords.save(fixture,3,note,today.atTime(12,0).atZone(zone).toInstant())
        fun find(view:View,predicate:(TextView)->Boolean):TextView? {
            if(view is TextView && predicate(view))return view
            if(view is ViewGroup)for(n in 0 until view.childCount)find(view.getChildAt(n),predicate)?.let{return it}
            return null
        }
        try {
            store.write(fixture)
            for(allowed in listOf(false,true)) {
                ScreenPrivacy.setAllowed(context,allowed)
                val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                    .putExtra("anchor_tab","History").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                try {
                    i.waitForIdleSync()
                    i.runOnMainSync {
                        find(activity.window.decorView){it is Button && it.text.toString()=="Mood over time"}!!.performClick()
                        val description="View check-ins for "+today.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
                        find(activity.window.decorView){it.contentDescription?.toString()==description}!!.performClick()
                    }
                    i.waitForIdleSync()
                    i.runOnMainSync {
                        val root=WindowInspector.getGlobalWindowViews().first { find(it){t->t.text.toString()==note}!=null }
                        val flags=(root.layoutParams as WindowManager.LayoutParams).flags
                        assertEquals(!allowed,(flags and WindowManager.LayoutParams.FLAG_SECURE)!=0)
                        find(root){it is Button && it.text.toString()=="Close"}!!.performClick()
                    }
                } finally { i.runOnMainSync { activity.finish() };i.waitForIdleSync() }
            }
        } finally {
            store.write(original)
            val editor=prefs.edit()
            if(previous==null)editor.remove("allow_screenshots") else editor.putBoolean("allow_screenshots",previous)
            editor.commit()
        }
    }
}
