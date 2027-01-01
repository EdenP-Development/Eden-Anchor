package com.edenpractical.anchor

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompactCheckInScreenTest {
    private fun labels(view:View):List<TextView> = when(view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun choicesAndUrgentSupportStayAccessibleAndSaveOnlySelectedMood() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val store=PrivateStore(ctx)
        val previous=store.read()
        try {
            store.write(JSONObject())
            val activity=i.startActivitySync(Intent(ctx,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("anchor_tab","Check-in"))
            try {
                i.waitForIdleSync()
                i.runOnMainSync {
                    val views=labels(activity.window.decorView)
                    fun button(label:String)=views.single { it is Button && it.text.toString()==label } as Button
                    fun index(label:String)=views.indexOfFirst { it.text.toString()==label }.also { assertTrue(it>=0) }
                    val question=index("How are you feeling right now?")
                    assertTrue(index("Reach out")<question)
                    assertTrue(index("My safety plan")<question)
                    assertTrue(question<index("Save check-in"))
                    assertTrue(index("Save check-in")<index("Take a moment"))
                    for(label in listOf("Reach out","My safety plan","Take a moment")) assertTrue(button(label).isEnabled)
                    val ratings=listOf("Very low","Low","Okay","Good","Very good").map(::button)
                    assertTrue(ratings.none { it.isSelected })
                    ratings[0].performClick()
                    assertTrue(ratings[0].isSelected)
                    assertTrue(ratings[0].typeface.isBold)
                    assertEquals("Very low, selected",ratings[0].contentDescription.toString())
                    ratings[3].performClick()
                    assertFalse(ratings[0].isSelected)
                    assertTrue(ratings[3].isSelected)
                    assertEquals("Good, selected",ratings[3].contentDescription.toString())
                    assertEquals(1,ratings.count { it.isSelected })
                    assertEquals(0,store.read().optJSONArray("checkIns")?.length()?:0)
                    button("Add a note (optional)").performClick()
                    val note=views.single { it is EditText } as EditText
                    note.setText("Synthetic note")
                    button("Save check-in").performClick()
                    val saved=store.read().getJSONArray("checkIns")
                    assertEquals(1,saved.length())
                    assertEquals(4,saved.getJSONObject(0).getInt("mood"))
                    assertEquals("Synthetic note",saved.getJSONObject(0).getString("note"))
                }
            } finally { i.runOnMainSync { activity.finish() }; i.waitForIdleSync() }
        } finally { store.write(previous) }
    }
}
