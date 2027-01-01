package com.edenpractical.anchor

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StarterWelcomeScreenTest {
    private fun labels(view:View):List<TextView> = when(view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Suppress("DEPRECATION")
    @Test fun optionalWelcomeAndExistingNotebookProtection() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        assertTrue(context.packageName.endsWith(".qa"))
        val store=PrivateStore(context)
        val previous=store.read()
        val prefs=context.getSharedPreferences("anchor-welcome",Context.MODE_PRIVATE)
        val hadFlag=prefs.contains("finished")
        val previousFlag=prefs.getBoolean("finished",false)
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        val fresh=info.firstInstallTime>0L && info.firstInstallTime==info.lastUpdateTime
        fun launch()=i.startActivitySync(Intent(context,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("anchor_tab","Today"))
        try {
            store.write(JSONObject())
            assertTrue(prefs.edit().remove("finished").commit())
            val activity=launch()
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val views=labels(activity.window.decorView)
                    assertEquals(fresh,views.any { it.text.toString()=="Welcome to Eden Anchor" })
                    if(fresh) {
                        for(label in listOf("Set up my notebook","Import a starter profile","Restore my notebook","I'll set it up later"))
                            assertTrue(views.any { it.text.toString()==label })
                        views.single { it.text.toString()=="I'll set it up later" }.performClick()
                        assertFalse(labels(activity.window.decorView).any { it.text.toString()=="Welcome to Eden Anchor" })
                    }
                }
                if(fresh)assertTrue(prefs.getBoolean("finished",false))
                assertEquals(0,store.read().length())
            } finally { i.runOnMainSync { activity.finish() }; i.waitForIdleSync() }
            assertTrue(prefs.edit().remove("finished").commit())
            store.write(JSONObject().put("preferredName","Synthetic"))
            val existing=launch()
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    assertFalse(labels(existing.window.decorView).any { it.text.toString()=="Welcome to Eden Anchor" })
                }
                assertEquals("Synthetic",PreferredName.read(store.read()))
            } finally { i.runOnMainSync { existing.finish() };i.waitForIdleSync() }
        } finally {
            store.write(previous)
            val editor=prefs.edit()
            if(hadFlag)editor.putBoolean("finished",previousFlag) else editor.remove("finished")
            assertTrue(editor.commit())
        }
    }
}
