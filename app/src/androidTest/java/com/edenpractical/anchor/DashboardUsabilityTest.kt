package com.edenpractical.anchor

import android.content.Intent
import android.graphics.Rect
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

@RunWith(AndroidJUnit4::class)
class DashboardUsabilityTest {
    private fun find(view:View,label:String):TextView? {
        if(view is TextView && view.text.toString()==label)return view
        if(view is ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i),label)?.let { return it }
        return null
    }
    @Test fun emptyScheduleActionIsVisibleBeforeOptionalTools() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        try {
            store.write(JSONObject())
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val root=activity.window.decorView
                    val add=find(root,"+ Add your first task")!!
                    val streak=find(root,"See my progress")!!
                    val focus=find(root,"Focus mode")!!
                    val rect=Rect()
                    assertTrue("The main setup action must be visible without scrolling",add.getGlobalVisibleRect(rect))
                    assertTrue("The main action must not be clipped",rect.height()>=add.height-2)
                    fun y(view:View):Int { val pos=IntArray(2);view.getLocationOnScreen(pos);return pos[1] }
                    assertTrue(y(add)<y(streak));assertTrue(y(add)<y(focus))
                    fun nav(view:View):Button? {
                        if(view is Button && view.text=="Today") return view
                        if(view is ViewGroup) for(n in 0 until view.childCount) nav(view.getChildAt(n))?.let { return it }
                        return null
                    }
                    assertNotNull(nav(root)?.compoundDrawables?.get(1))
                    assertFalse(store.read().has("responses"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
    @Test fun moodChoicesHaveReadableLabelsAndIcons() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        try {
            store.write(JSONObject())
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Check-in").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val root=activity.window.decorView
                    val choices=listOf("Very low","Low","Okay","Good","Very good").map { find(root,it) as Button }
                    assertTrue(choices.all { it.compoundDrawables[1]!=null && it.height>=it.resources.displayMetrics.density*48 })
                    choices[0].performClick();choices[4].performClick()
                    assertFalse(choices[0].isSelected);assertTrue(choices[4].isSelected)
                    assertFalse(store.read().has("checkIns"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
    @Test fun populatedScheduleKeepsFocusBeforeCompactBacklogAndRestoresTaskActions() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        val tasks=(0..16).map { n ->
            DailyTask("dashboard-fixture-"+n,"Synthetic task "+n,0,0,
                if(n==0) TaskKind.CHECK_IN else if(n==1) TaskKind.MEDICATION else TaskKind.ROUTINE)
        }
        val fixture=JSONObject()
        PrivateStore.putTasks(fixture,tasks)
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val root=activity.window.decorView
                    fun byDescription(v:View):Button? {
                        if(v is Button && v.contentDescription?.toString()?.contains("Synthetic task 1, waiting for your answer")==true)return v
                        if(v is ViewGroup)for(n in 0 until v.childCount)byDescription(v.getChildAt(n))?.let { return it }
                        return null
                    }
                    fun y(v:View):Int { val pos=IntArray(2);v.getLocationOnScreen(pos);return pos[1] }
                    val primary=find(root,"Record check-in")!!
                    val focus=find(root,"Focus mode")!!
                    val schedule=find(root,"Manage schedule")!!
                    val backlog=find(root,"Waiting for your answer (16)")!!
                    assertTrue(y(primary)<y(focus))
                    assertTrue(y(focus)<y(backlog));assertTrue(y(schedule)<y(backlog))
                    val row=byDescription(root)!!
                    val title=find(root,"Synthetic task 1")!!
                    val answer=find(root,"Did you take it?")!!
                    assertTrue(row.contentDescription.toString().contains("collapsed"))
                    assertFalse(title.isShown);assertFalse(answer.isShown)
                    assertTrue(row.performClick())
                    assertTrue(row.contentDescription.toString().contains("expanded"))
                    assertTrue(title.isShown);assertTrue(answer.isShown)
                    assertFalse(store.read().has("responses"))
                    assertTrue(row.performClick())
                    assertFalse(answer.isShown)
                    assertEquals(17,PrivateStore.tasks(store.read()).size)
                    assertFalse(store.read().has("responses"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }

}
