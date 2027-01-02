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
class CircleInviteScreenTest {
    private val now=1_800_000_000_000L
    private fun id(n:Int)=n.toString(16).padStart(64,'0')
    @Test fun senderRecoversPendingInvitationAfterReconstructionWithoutStoringSecret() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=PrivateStore.circleStore(ctx);val before=raw.read()
        try {
            raw.write(JSONObject())
            val store=CircleLocalStore(ctx)
            assertTrue(store.install(CircleCredential(id(1),1,now+86_400_000L),now))
            val client=CirclePairingClient(CirclePairTransport { route,_,_->
                val obj=when(route){
                    CirclePairRoute.CREATE_LINK->JSONObject().put("result","open").put("inviteId",id(2))
                        .put("secret",id(3)).put("expiresAt",now+600_000)
                    CirclePairRoute.INVITE_STATUS->JSONObject().put("result","active").put("pairId",id(2)).put("revision",2)
                    CirclePairRoute.PAIR_STATUS->JSONObject().put("result","active").put("pairId",id(2)).put("revision",2).put("incomingPaused",false)
                    else->error("Unexpected route")
                };CircleReply(200,obj.toString())
            },{now})
            val ctl=CircleConnectionController(store,client,{now})
            assertEquals(CirclePairOutcome.OPEN,ctl.createLink(true).outcome)
            assertFalse(raw.read().toString().contains(id(3)))
            val reopened=CircleConnectionController(CircleLocalStore(ctx),client,{now})
            assertEquals(listOf(CirclePendingInvite(id(2),now+600_000)),reopened.pendingInvites())
            assertEquals(CirclePairOutcome.ACTIVE,reopened.checkInvitation(id(2)).outcome)
            assertEquals(1,reopened.connectedCount())
            assertTrue(reopened.pendingInvites().isEmpty())
        } finally {raw.write(before)}
    }
    @Test fun unconfiguredInvitationScreenNeverShowsFakeAcceptOrShare() {
        assertEquals("",BuildConfig.CIRCLE_ORIGIN)
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val activity=i.startActivitySync(Intent(ctx,CircleInviteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        fun labels(v:View):List<TextView> = when(v) {
            is TextView->listOf(v)
            is ViewGroup->(0 until v.childCount).flatMap { labels(v.getChildAt(it)) }
            else->emptyList()
        }
        try {
            i.waitForIdleSync()
            i.runOnMainSync {
                val views=labels(activity.window.decorView)
                assertTrue(views.any { it.text.toString().contains("aren't available in this build") })
                assertTrue(views.any { it is Button&&it.text.toString()=="Back to My circle" })
                assertFalse(views.any { it is Button&&it.text.toString() in listOf("Accept invitation","Invite someone","Enter friend code or link") })
            }
        } finally {i.runOnMainSync {activity.finish()}}
    }

    @Test fun dialogHonorsLocalScreenPrivacyPreference() {
        val i=InstrumentationRegistry.getInstrumentation()
        val ctx=i.targetContext
        val before=ScreenPrivacy.allows(ctx)
        val activity=i.startActivitySync(Intent(ctx,CircleInviteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            i.runOnMainSync {
                val dialog=android.app.AlertDialog.Builder(activity).setTitle("Test").create()
                try {
                    ScreenPrivacy.setAllowed(ctx,false)
                    ScreenPrivacy.apply(dialog)
                    dialog.show()
                    ScreenPrivacy.apply(dialog)
                    val mask=android.view.WindowManager.LayoutParams.FLAG_SECURE
                    assertTrue(requireNotNull(dialog.window).attributes.flags and mask != 0)
                    ScreenPrivacy.setAllowed(ctx,true)
                    ScreenPrivacy.apply(dialog)
                    assertTrue(requireNotNull(dialog.window).attributes.flags and mask == 0)
                } finally { dialog.dismiss() }
            }
        } finally { i.runOnMainSync {ScreenPrivacy.setAllowed(ctx,before);activity.finish()} }
    }
    @Test fun senderRequestRetainsPendingIdButNotCodeOrLinkSecret() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val raw=PrivateStore.circleStore(ctx);val before=raw.read()
        try {
            raw.write(JSONObject())
            val store=CircleLocalStore(ctx)
            assertTrue(store.install(CircleCredential(id(1),1,now+86_400_000L),now))
            val code="7K3MP82VND"
            val client=CirclePairingClient(CirclePairTransport { route,_,_->
                assertEquals(CirclePairRoute.CREATE_REQUEST,route)
                CircleReply(200,JSONObject().put("result","open").put("inviteId",id(2))
                    .put("secret",id(3)).put("friendCode",code).put("expiresAt",now+600_000).toString())
            },{now})
            val ctl=CircleConnectionController(store,client,{now})
            assertEquals(code,ctl.createRequest(true).friendCode)
            assertEquals(listOf(CirclePendingInvite(id(2),now+600_000)),ctl.pendingInvites())
            assertFalse(raw.read().toString().contains(code))
            assertFalse(raw.read().toString().contains(id(3)))
        } finally {raw.write(before)}
    }
}
