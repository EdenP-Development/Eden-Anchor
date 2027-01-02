package com.edenpractical.anchor

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.CheckBox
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
                        for(label in listOf("Create my profile","Import a starter profile","Restore my notebook","I'll set it up later"))
                            assertTrue(views.any { it.text.toString()==label })
                        assertTrue(views.indexOfFirst { it.text.toString()=="Create my profile" } in 0 until views.indexOfFirst { it.text.toString()=="My routine" })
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

    @Test fun profileReviewProtectsPreviewAndRequiresASelection() {
        // Inspect the actual dialog window using a public Android 10+ API.
        if(Build.VERSION.SDK_INT < 29)return
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val previous=store.read()
        val privacy=ctx.getSharedPreferences("anchor_screen_privacy",0)
        val previousPrivacy=privacy.all["allow_screenshots"] as? Boolean
        val welcome=ctx.getSharedPreferences("anchor-welcome",0)
        val previousWelcome=welcome.all["finished"] as? Boolean
        val profile=StarterProfiles.parse("""{"schema":"eden-anchor-starter-v1","name":"Synthetic profile","tasks":[{"id":"sample","kind":"ROUTINE","title":"Synthetic routine"}]}""")
        try {
            for(allowed in listOf(false,true)) {
                store.write(JSONObject())
                ScreenPrivacy.setAllowed(ctx,allowed)
                val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("anchor_tab","Today"))
                try {
                    i.waitForIdleSync()
                    i.runOnMainSync {
                        // Exercise the actual post-picker review with a synthetic, validated profile.
                        MainActivity::class.java.getDeclaredMethod("reviewStarterProfile",StarterProfile::class.java)
                            .apply { isAccessible=true }.invoke(activity,profile)
                    }
                    i.waitForIdleSync()
                    i.runOnMainSync {
                        val root=WindowInspector.getGlobalWindowViews().first { view ->
                            labels(view).any { it.text.toString()=="Review starter profile" }
                        }
                        val flags=(root.layoutParams as WindowManager.LayoutParams).flags
                        assertEquals(!allowed,(flags and WindowManager.LayoutParams.FLAG_SECURE)!=0)
                        val views=labels(root)
                        val name=views.single { it is CheckBox && it.text.toString()=="Name" } as CheckBox
                        val tasks=views.single { it is CheckBox && it.text.toString()=="Unscheduled draft reminders" } as CheckBox
                        val add=views.single { it.text.toString()=="Add selected" }
                        assertTrue(add.isEnabled)
                        name.isChecked=false;tasks.isChecked=false
                        assertFalse(add.isEnabled)
                        assertEquals(0,store.read().length())
                        name.isChecked=true
                        assertTrue(add.isEnabled)
                        add.performClick()
                        assertEquals("Synthetic profile",PreferredName.read(store.read()))
                        assertTrue(StarterDrafts.read(store.read()).isEmpty())
                        assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                    }
                } finally { i.runOnMainSync { activity.finish() }; i.waitForIdleSync() }
            }
        } finally {
            store.write(previous)
            val p=privacy.edit()
            if(previousPrivacy==null)p.remove("allow_screenshots") else p.putBoolean("allow_screenshots",previousPrivacy)
            assertTrue(p.commit())
            val w=welcome.edit()
            if(previousWelcome==null)w.remove("finished") else w.putBoolean("finished",previousWelcome)
            assertTrue(w.commit())
        }
    }
}
