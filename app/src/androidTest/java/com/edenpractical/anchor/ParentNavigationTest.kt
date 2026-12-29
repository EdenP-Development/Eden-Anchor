package com.edenpractical.anchor

import android.content.Intent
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
class ParentNavigationTest {
    @Test fun visibleBackReturnsToParentWithoutSaving() {
        val i=InstrumentationRegistry.getInstrumentation()
        val context=i.targetContext
        val store=PrivateStore(context)
        val original=store.read()
        fun find(view:View,label:String):Button? {
            if(view is Button && view.text.toString()==label)return view
            if(view is ViewGroup) for(n in 0 until view.childCount) find(view.getChildAt(n),label)?.let { return it }
            return null
        }
        try {
            store.write(JSONObject())
            val activity=i.startActivitySync(Intent(context,MainActivity::class.java)
                .putExtra("anchor_tab","Today").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    fun button(label:String)=find(activity.window.decorView,label)!!
                    fun tap(label:String) { button(label).performClick() }
                    tap("+ Add your first task")
                    assertEquals("Back to Today",button("Back").contentDescription)
                    tap("Back")
                    assertNotNull(find(activity.window.decorView,"+ Add your first task"))
                    tap("History");tap("Mood over time")
                    assertEquals("Back to History",button("Back").contentDescription)
                    tap("Back")
                    assertNotNull(find(activity.window.decorView,"Mood over time"))
                    tap("Plan");tap("Who I can reach out to")
                    assertEquals("Back to Plan",button("Back").contentDescription)
                    tap("Back")
                    assertNotNull(find(activity.window.decorView,"Who I can reach out to"))
                    assertTrue(PrivateStore.tasks(store.read()).isEmpty())
                    assertFalse(store.read().has("responses"))
                }
            } finally { i.runOnMainSync { activity.finish() } }
        } finally { store.write(original) }
    }
}
