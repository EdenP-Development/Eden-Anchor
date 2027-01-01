package com.edenpractical.anchor

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickReachOutTest {
    @Test fun exactEditedTextIsAComposeIntentNotAnAutomaticSend() {
        val body="Fictional edited words"
        val intent=SupportContactActions.message("5550100",body)!!
        assertEquals(Intent.ACTION_SENDTO,intent.action)
        assertEquals("smsto",intent.data?.scheme)
        assertEquals("5550100",intent.data?.schemeSpecificPart)
        assertEquals(body,intent.getStringExtra("sms_body"))
        assertNull(SupportContactActions.message("5550100"," "))
        assertNull(SupportContactActions.message("","Fictional words"))
        assertNull(SupportContactActions.message("5550100","x".repeat(1201)))
    }
    @Test fun openingAndCancellingDoesNotSaveOrRequireACheckIn() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button && v.text.toString()==label)return v
                if(v is ViewGroup) for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertNotNull(find(activity.window.decorView,"Reach out"))
                    find(activity.window.decorView,"Reach out")!!.performClick()
                }
                i.waitForIdleSync();Thread.sleep(350)
                ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(
                    "screencap -p /data/local/tmp/anchor-quick-reach.png")).use { it.readBytes() }
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertEquals(fixture.toString(),store.read().toString())
                    find(activity.window.decorView,"Check-in")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"Reach out"))
                    find(activity.window.decorView,"Plan")!!.performClick()
                    assertNotNull(find(activity.window.decorView,"Reach out"))
                    assertEquals(fixture.toString(),store.read().toString())
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior) }
    }
    @Test fun everydayConversationCanBeOpenedAndCancelledWithoutSendingOrSaving() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        SupportPeople.write(fixture,SupportPerson("fixture-day","Example person",phone="5550100"))
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","My circle").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button && v.text.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync { find(activity.window.decorView,"Talk about today")!!.performClick() }
                i.waitForIdleSync()
                var choice:android.view.accessibility.AccessibilityNodeInfo?=null
                for(attempt in 0 until 30) {
                    choice=i.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Tell someone about my day")
                        ?.firstOrNull { it.text?.toString()=="Tell someone about my day" }
                    if(choice!=null)break
                    android.os.SystemClock.sleep(100)
                }
                assertNotNull(choice)
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                i.waitForIdleSync()
                assertEquals(fixture.toString(),store.read().toString())
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior) }
    }

    @Test fun contactFirstCatchUpKeepsChosenRecipientAndDoesNotWriteRecords() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val prior=store.read()
        val fixture=JSONObject()
        SupportPeople.write(fixture,SupportPerson("fixture-first","Example first",phone="5550100"))
        SupportPeople.write(fixture,SupportPerson("fixture-second","Example second",phone="5550101",
            relationship="Example trusted person",
            strengths="Synthetic support note. ".repeat(28),
            boundaries="Synthetic guidance note. ".repeat(28),
            availability="Synthetic availability note. ".repeat(28)))
        try {
            store.write(fixture)
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .putExtra("anchor_tab","My circle").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            fun find(v:View,label:String):Button? {
                if(v is Button && v.contentDescription?.toString()==label)return v
                if(v is ViewGroup)for(n in 0 until v.childCount)find(v.getChildAt(n),label)?.let{return it}
                return null
            }
            fun waitText(label:String):android.view.accessibility.AccessibilityNodeInfo {
                repeat(30) {
                    val match=i.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                        ?.firstOrNull { it.text?.toString()==label }
                    if(match!=null)return match
                    android.os.SystemClock.sleep(100)
                }
                error("Missing dialog text: "+label)
            }
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertNotNull(find(activity.window.decorView,"Catch up with Example first"))
                    find(activity.window.decorView,"Catch up with Example second")!!.performClick()
                }
                waitText("Catch up with Example second")
                val option=waitText("Tell someone about my day")
                assertTrue(option.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                    || option.parent?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)==true)
                waitText("Reach out to Example second")
                // The long profile cannot push actions out of the initially visible dialog.
                for(label in listOf("Write a text","Call","Choose someone else")) {
                    val action=waitText(label)
                    assertTrue("Contact action must be visible: "+label,action.isVisibleToUser)
                    val bounds=android.graphics.Rect();action.getBoundsInScreen(bounds)
                    assertTrue("Contact action must have usable bounds: "+label,bounds.height()>=i.targetContext.resources.displayMetrics.density*44)
                }
                val about=waitText("About this person")
                assertTrue(about.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                waitText("What helps")
                val hide=waitText("Hide contact notes")
                assertTrue(hide.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                val write=waitText("Write a text")
                assertTrue(write.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                waitText("Let's find the words")
                // Back cancels the internal draft; no real SMS/dialer is launched.
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                i.waitForIdleSync()
                assertEquals(fixture.toString(),store.read().toString())
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(prior) }
    }

}
