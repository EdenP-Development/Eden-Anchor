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
                    val streak=find(root,"Start a fresh streak")!!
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
}
