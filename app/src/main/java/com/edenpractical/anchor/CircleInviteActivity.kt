package com.edenpractical.anchor

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/** Shared link opens this page; accepting is always a genuine user tap.
 * No fake connection or guessed origin in the ordinary app.
 */
class CircleInviteActivity:Activity() {
    companion object {
        private const val PROFILE_START="anchor.internal.profileStart"
        internal fun openForNewProfile(activity:Activity) {
            val token=CircleProfileLaunch.issue()
            activity.startActivity(Intent(activity,CircleInviteActivity::class.java).putExtra(PROFILE_START,token))
        }
    }
    private val worker=Executors.newSingleThreadExecutor()
    private var controller:CircleConnectionController?=null
    private var codec:CircleInviteLinkCodec?=null
    private var incoming:CircleInviteLink?=null
    private var incomingCode:String?=null
    private var setup:CircleSetupLink?=null
    private var lastLink:CircleInviteLink?=null
    private var lastFriendCode:String?=null
    private var profileCode:String?=null
    private var sharedDisplayName:String?=null
    private var friendRequests:List<CircleProfileRequest> = emptyList()
    private var requestsLoaded=false
    private var busy=false
    private var disposed=false
    private var status=""
    private var enrolled=false
    private var count=0
    private var circleStore:CircleLocalStore?=null
    private var signalClient:CircleSignalClient?=null
    private var connectedPairs:List<CirclePair> = emptyList()
    private var inbox:List<CircleInboxItem> = emptyList()
    private var names:Map<String,String> = emptyMap()
    private fun visibleNames():Map<String,String> = friendRequests.filter { it.state=="active"&&it.pairId!=null&&it.displayName!=null }
        .associate { requireNotNull(it.pairId) to requireNotNull(it.displayName) } + names
    // Explicit, volatile recipient selection. Never saved across activity recreation.
    private var selectedPairId:String?=null
    private var requestedAllNoteAlerts=false
    private data class CircleViewState(val enrolled:Boolean,val pairs:List<CirclePair>,val pending:List<CirclePendingInvite>,val inbox:List<CircleInboxItem>,val names:Map<String,String>)
    private var pending:List<CirclePendingInvite> = emptyList()
    private var unavailable=false
    private lateinit var panel:LinearLayout
    private val ink=Color.rgb(24,43,47)
    private val teal=Color.rgb(18,109,112)
    private val muted=Color.rgb(71,96,99)
    private val canvas=Color.rgb(244,249,247)
    private val soft=Color.rgb(223,240,238)
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenPrivacy.apply(this)
        val origin=BuildConfig.CIRCLE_ORIGIN
        if(origin.isNotEmpty())runCatching {
            codec=CircleInviteLinkCodec(origin)
            val store=CircleLocalStore(this);circleStore=store
            val transport=CircleHttpsTransport(origin)
            controller=CircleConnectionController(store,CirclePairingClient(transport))
            signalClient=CircleSignalClient(store,transport)
        }
        // This exported Activity also receives links. Only a process-local one-use
        // authorization from the profile creation screen can start registration.
        val startProfile=intent.action!=Intent.ACTION_VIEW&&CircleProfileLaunch.consume(intent.getStringExtra(PROFILE_START))
        intent.removeExtra(PROFILE_START)
        if(intent.action==Intent.ACTION_VIEW){
            incoming=intent.dataString?.let { codec?.decode(it) }
            setup=intent.dataString?.let { codec?.decodeSetup(it) }
            // Don't accept automatically, don't preserve the secret in saved instance state.
            if(incoming==null&&setup==null)status="Couldn't open that invitation. Paste the original link here to try again."
        }
        if(controller==null){unavailable=true;render();return}
        if(incoming!=null||setup!=null){render();return}
        if(startProfile)requestMyCode() else reload()
    }
    override fun onResume(){
        super.onResume();ScreenPrivacy.apply(this)
        if(!busy&&incoming==null&&incomingCode==null&&setup==null){
            if(profileCode!=null)refreshFriends()
            else if(pending.isNotEmpty())refreshPendingInvitations()
        }
    }
    override fun onDestroy() {disposed=true;worker.shutdownNow();super.onDestroy()}
    private fun background(color:Int,outline:Boolean=false)=GradientDrawable().apply {setColor(color);cornerRadius=dp(12).toFloat();if(outline)setStroke(dp(1),Color.rgb(177,205,201))}
    private fun label(value:String,size:Float=16f,color:Int=ink,bold:Boolean=false)=TextView(this).apply {
        text=value;textSize=size;setTextColor(color);setPadding(0,dp(5),0,dp(5))
        if(bold)setTypeface(typeface,Typeface.BOLD)
    }
    private fun action(value:String,primary:Boolean=true,enabled:Boolean=true,onTap:()->Unit) {
        panel.addView(Button(this).apply {
            text=value;isAllCaps=false;textSize=16f;minHeight=dp(52);isEnabled=enabled
            setTextColor(if(primary)Color.WHITE else teal);background=this@CircleInviteActivity.background(if(primary)teal else Color.rgb(255,254,250),!primary)
            stateListAnimator=null; elevation=0f
            alpha=if(enabled)1f else .55f
            setOnClickListener {onTap()}
        },LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(8)})
    }
    private fun render() {
        panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(24),dp(20),dp(24));setBackgroundColor(canvas)
            if(android.os.Build.VERSION.SDK_INT>=30)setOnApplyWindowInsetsListener { v,insets->
                val bars=insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                v.setPadding(dp(20)+bars.left,dp(24)+bars.top,dp(20)+bars.right,dp(24)+bars.bottom);insets
            }
        }
        val scroll=ScrollView(this).apply {isFillViewport=true;addView(panel)}
        setContentView(scroll)
        panel.addView(label("My circle",19f,teal,true))
        if(unavailable){
            panel.addView(label("Invite someone",28f,ink,true))
            panel.addView(label("Invitations aren't available in this build yet. You can still send a little note by text.",16f,muted))
            action("Back to My circle",false){finish()}
            return
        }
        val activation=setup
        if(activation!=null){
            panel.addView(label("Let's get connected",28f,ink,true))
            panel.addView(label("Set up this phone so you can invite someone you care about. Your journals, reminders and check-ins stay on your phone.",16f,muted))
            if(status.isNotBlank())panel.addView(label(status,16f,teal,true))
            action(if(busy)"Getting things ready…" else "Get started",true,!busy){
                runOperation({ it.enroll(activation.code,true) }) { result->
                    if(result==CirclePairOutcome.ENROLLED){
                        setup=null;setIntent(Intent(this,CircleInviteActivity::class.java));status="You're ready to invite someone.";loadValuesThenRender()
                    } else {status="Couldn't finish setting up this phone. Ask for a new setup code.";render()}
                }
            }
            action("Not now",false,!busy){finish()}
            return
        }
        val link=incoming
        val friendCode=incomingCode
        if(link!=null||friendCode!=null){
            panel.addView(label("Someone wants to connect",28f,ink,true))
            panel.addView(label("Accept if you know who sent this invitation. You'll be able to send each other little notes. Your journals, routines and check-ins stay private.",16f,muted))
            if(status.isNotBlank())panel.addView(label(status,16f,teal,true))
            action(if(busy)"Connecting…" else "Accept invitation",true,!busy){
                runOperation({ ctl->
                    if(link!=null)ctl.acceptLink(link.inviteId,link.secret,true)
                    else ctl.acceptCode(requireNotNull(friendCode),true)
                }) { result->
                    if(result?.outcome==CirclePairOutcome.ACTIVE){
                        incoming=null;incomingCode=null;setIntent(Intent(this,CircleInviteActivity::class.java));status="You're connected.";loadValuesThenRender()
                    }else {status="Couldn't confirm the connection. Try again or ask for a new invitation.";render()}
                }
            }
            action("Not now",false,!busy){finish()}
            return
        }
        panel.addView(label(if(count>0)"Little notes" else if(profileCode!=null)"Friends" else "Invite someone",28f,ink,true))
        if(count==0&&profileCode==null)panel.addView(label(if(enrolled)"Invite someone you trust, or accept an invitation they send you." else "Connect with someone by opening their invitation.",16f,muted))
        if(status.isNotBlank())panel.addView(label(status,16f,teal,true))
        if(busy){panel.addView(label("Give me a moment…",16f,muted));return}
        showFriends()
        if(count==0&&profileCode==null)action("Enter friend code or link",false){enterInvitation()}
        if(count>0){
            val person=CirclePersonPicker.selected(connectedPairs,selectedPairId)
            if(count>1||person==null){
                panel.addView(label("Choose someone",20f,ink,true))
                for(pair in CirclePersonPicker.ordered(connectedPairs)){
                    val title=CirclePersonPicker.label(pair,connectedPairs,visibleNames())
                    val saved=CirclePersonPicker.notesFor(pair,inbox).size
                    val suffix=if(saved==0) "" else if(saved==1) " · 1 saved note" else " · $saved saved notes"
                    action(title+suffix,pair.pairId==person?.pairId){
                        selectedPairId=pair.pairId;status="";render()
                    }
                }
            }
            if(person!=null){
                val name=names[person.pairId]
                panel.addView(label(CirclePersonPicker.label(person,connectedPairs,visibleNames()),22f,ink,true))
                action("❤️  Send a heart"){sendNote(person.pairId,CircleSignal.HEART)}
                action("Send a little note",false){chooseNote(person.pairId)}
                action(if(name==null)"Add their name" else "Change name",false){editConnectionName(person.pairId,name.orEmpty())}
                action(if(person.incomingPaused)"Resume incoming notes" else "Pause incoming notes",false){
                    runOperation({ it.pause(person.pairId,!person.incomingPaused) }) { result->
                        status=if(result?.outcome==CirclePairOutcome.ACTIVE)
                            (if(result.incomingPaused==true)"Incoming notes paused." else "Incoming notes resumed.")
                            else "Couldn't confirm that change. Try again."
                        loadValuesThenRender()
                    }
                }
                action("Disconnect",false){
                    AlertDialog.Builder(this).setTitle("Disconnect?")
                        .setMessage("This stops direct notes for this connection. Your private records stay on your phone.")
                        .setNegativeButton("Not now",null).setPositiveButton("Disconnect"){_,_->
                            runOperation({ it.disconnect(person.pairId) }) { result->
                                status=if(result?.outcome==CirclePairOutcome.REVOKED)"Disconnected." else "Couldn't confirm disconnection. Try again."
                                loadValuesThenRender()
                            }
                        }.show()
                }
            }
            action("Check for new notes",false){
                runOperation({ ctl->
                    signalClient?.pollOneVerified({true},ctl::refresh) ?: CircleClientResult.UNCONFIRMED
                }) { result->
                    status=when(result){
                        CircleClientResult.EMPTY->"No new notes."
                        CircleClientResult.RECEIVED,CircleClientResult.STORED_ACK_PENDING->"You have a note."
                        else->"Couldn't check for notes. Try again."
                    };loadValuesThenRender()
                }
            }
            val alerts=CircleNoteAlerts.enabled(this)
            val checking=CircleNoteAlerts.canCheck(this,count)
            if(!checking){
                action(if(count>1)"Tell me about notes from everyone in my circle" else "Tell me when a note comes in",false){
                    requestedAllNoteAlerts=count>1
                    if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),460)
                    }else enableNoteAlerts()
                }
            }
            if(alerts)action("Turn off note alerts",false){CircleNoteAlerts.disable(this);status="Note alerts are off.";render()}
            if(checking)panel.addView(label("Your phone checks for little notes in the background. It may take a while.",14f,muted))
            else if(alerts)panel.addView(label("You have more than one connection now. Choose whether to receive alerts from everyone.",14f,muted))
            val visibleNotes=CirclePersonPicker.notesFor(person,inbox)
            if(visibleNotes.isNotEmpty()&&person!=null){
                val from=visibleNames()[person.pairId]
                panel.addView(label(if(from==null)"Little notes for you" else "Little notes from "+CirclePersonPicker.label(person,connectedPairs,visibleNames()),18f,ink,true))
                visibleNotes.take(12).forEach { note->panel.addView(label(note.kind.message,18f,teal,true)) }
            }
        }
        if(count==0&&CircleNoteAlerts.enabled(this)){
            action("Turn off note alerts",false){CircleNoteAlerts.disable(this);status="Note alerts are off.";render()}
        }
        if(enrolled){
            action(if(profileCode==null)"Invite someone" else "Share a one-time invite",profileCode==null){
                runOperation({ it.createRequest(true) }) { result->
                    val i=result?.inviteId;val secret=result?.secret;val code=result?.friendCode
                    if(result?.outcome==CirclePairOutcome.OPEN&&i!=null&&secret!=null&&code!=null){
                        lastLink=CircleInviteLink(i,secret);lastFriendCode=code
                        status="Invitation ready."
                        loadValuesThenRender()
                    } else {status="Couldn't make an invitation right now. Try again later.";render()}
                }
            }
            if(pending.isNotEmpty()){
                panel.addView(label("Sent invitations",20f,ink,true))
                pending.forEachIndexed { index,item->
                    panel.addView(label(if(pending.size==1)"Invitation" else "Invitation "+(index+1),16f,muted))
                    lastLink?.takeIf { it.inviteId==item.inviteId&&item.expiresAt>System.currentTimeMillis() }?.let { saved->
                        lastFriendCode?.let { code->
                            panel.addView(label("Friend code",15f,muted))
                            panel.addView(label(CircleFriendCode.display(code),28f,teal,true))
                            panel.addView(label("Use this code or share the link. Expires 15 minutes after creation.",14f,muted))
                        }
                        action("Share invitation"){share(saved,lastFriendCode)}
                    }
                    action("Check invitation",false){
                        runOperation({ it.checkInvitation(item.inviteId) }) { result->
                            status=when(result?.outcome){
                                CirclePairOutcome.ACTIVE->"You're connected."
                                CirclePairOutcome.CLOSED->"This invitation is closed."
                                CirclePairOutcome.OPEN->"Still waiting for them to accept."
                                else->"Couldn't check the invitation. Try again later."
                            };loadValuesThenRender()
                        }
                    }
                    action("Cancel invitation",false){
                        runOperation({ it.cancelInvitation(item.inviteId) }) { result->
                            status=if(result?.outcome==CirclePairOutcome.CANCELLED)"Invitation cancelled." else "Couldn't confirm cancellation. Check again."
                            loadValuesThenRender()
                        }
                    }
                }
            }
        }
        if(count>0||profileCode!=null)action("Enter friend code or link",false){enterInvitation()}
        action("Back to My circle",false){finish()}
    }
    private fun requestMyCode(){
        runOperation({ it.startProfile(true) }) { result->
            if(result?.outcome==CirclePairOutcome.PROFILE){
                profileCode=result.profileCode;sharedDisplayName=result.displayName;status="Your friend code is ready.";refreshFriends()
            } else {
                status="Your notebook is ready. Couldn't get your friend code right now. Try again later."
                loadValuesThenRender()
            }
        }
    }
    private fun showFriends() {
        val code=profileCode
        if(code==null){
            action("Get my friend code"){requestMyCode()}
            return
        }
        sharedDisplayName?.let { panel.addView(label(it,22f,ink,true)) }
        action(if(sharedDisplayName==null)"Set name for friends" else "Edit name for friends",false){editSharedName()}
        panel.addView(label("Your friend code",16f,muted))
        panel.addView(label(code,26f,teal,true))
        action("Share my code"){
            runCatching {
                val share=Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT,"Add me on Eden Anchor: "+code)
                startActivity(Intent.createChooser(share,"Share my friend code"))
            }.onFailure { status="Couldn't open sharing. Try again.";render() }
        }
        action("Copy my code",false){
            val clipboard=getSystemService(android.content.ClipboardManager::class.java)
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Anchor friend code",code))
            status="Friend code copied.";render()
        }
        action("Add friend"){enterProfileCode()}
        panel.addView(label("Friend requests",20f,ink,true))
        val waiting=friendRequests.filter { it.state=="pending" }
        if(!requestsLoaded)panel.addView(label("Requests not checked yet.",15f,muted))
        else if(waiting.isEmpty())panel.addView(label("No pending requests.",15f,muted))
        for(item in waiting){
            panel.addView(label(item.displayName?:item.profileCode,18f,ink,true))
            if(item.displayName!=null)panel.addView(label(item.profileCode,14f,muted))
            if(item.direction=="incoming"){
                action("Accept request"){respondToFriend(item,true)}
                action("Decline request",false){respondToFriend(item,false)}
            }else panel.addView(label("Request sent · Waiting for them to accept",15f,muted))
        }
        friendRequests.filter { it.state=="declined"&&it.direction=="outgoing" }.forEach {
            panel.addView(label(it.profileCode+" · Request declined",15f,muted))
        }
        action("Refresh friend requests",false){refreshFriends()}
    }
    private fun editSharedName(){
        val field=android.widget.EditText(this).apply {
            hint="Name or nickname";setSingleLine(true);isSaveEnabled=false
            filters=arrayOf(android.text.InputFilter.LengthFilter(32))
            setText(sharedDisplayName.orEmpty())
        }
        val holder=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(8),dp(24),0);addView(field)}
        val dialog=AlertDialog.Builder(this).setTitle("Name for friends")
            .setMessage("People you send requests to and connected friends can see this name. Leave it blank to remove it. Your notebook remains private.")
            .setView(holder).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener {
            ScreenPrivacy.apply(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name=field.text.toString().trim()
                if(!CirclePairingClient.validDisplayName(name)){
                    field.error="Use a short name on one line.";return@setOnClickListener
                }
                dialog.dismiss()
                runOperation({ it.setProfileName(name) }) { response->
                    if(response?.outcome==CirclePairOutcome.PROFILE&&response.profileCode==profileCode){
                        sharedDisplayName=response.displayName;status=if(name.isBlank())"Name removed." else "Name saved."
                    }else status="Couldn't confirm that change. Try again."
                    render()
                }
            }
        }
        dialog.show()
    }
    private fun enterProfileCode(){
        val field=android.widget.EditText(this).apply {
            hint="Their friend code"
            setSingleLine(true);isSaveEnabled=false
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters=arrayOf(android.text.InputFilter.LengthFilter(32))
        }
        val holder=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(8),dp(24),0);addView(field)}
        val dialog=AlertDialog.Builder(this).setTitle("Add friend")
            .setMessage("Enter the friend code they shared with you. They can accept or decline your request.")
            .setView(holder).setNegativeButton("Cancel",null).setPositiveButton("Send request",null).create()
        dialog.setOnShowListener {
            ScreenPrivacy.apply(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val code=field.text.toString().trim().uppercase(java.util.Locale.ROOT)
                if(!CirclePairingClient.profileCodePattern.matches(code)||code==profileCode){
                    field.error="Enter their complete friend code.";return@setOnClickListener
                }
                dialog.dismiss()
                runOperation({ it.requestFriend(code,true) }) { response->
                    status=if(response?.outcome==CirclePairOutcome.REQUESTED)"Friend request sent." else "Couldn't send that request. Check their code and try again."
                    refreshFriends(false)
                }
            }
        }
        dialog.show()
    }
    private fun respondToFriend(item:CircleProfileRequest,accept:Boolean){
        runOperation({ it.respondFriend(item.requestId,accept) }) { result->
            status=when(result?.outcome){
                CirclePairOutcome.ACTIVE->"You're connected."
                CirclePairOutcome.DECLINED->"Request declined."
                else->"Couldn't confirm that change. Try again."
            }
            refreshFriends(false)
        }
    }
    private fun refreshFriends(showError:Boolean=true){
        runOperation({ it.profileRequests() }) { response->
            if(response?.outcome==CirclePairOutcome.REQUESTS){friendRequests=response.requests;requestsLoaded=true}
            else {
                friendRequests=emptyList();requestsLoaded=false
                if(showError)status="Couldn't check friend requests right now. Try again."
            }
            // Friend requests and older one-time invitations are separate relay lists.
            // Refresh both in sequence so a registered profile cannot hide accepted invites.
            if(pending.isNotEmpty())refreshPendingInvitations()
            else loadValuesThenRender()
        }
    }
    private fun enterInvitation() {
        val field=android.widget.EditText(this).apply {
            hint="Friend code, setup code or link"
            maxLines=4
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSaveEnabled=false
            importantForAutofill=android.view.View.IMPORTANT_FOR_AUTOFILL_NO
            filters=arrayOf(android.text.InputFilter.LengthFilter(512))
        }
        val holder=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(8),dp(24),0);addView(field)
        }
        val dialog=AlertDialog.Builder(this).setTitle("Enter an invitation")
            .setMessage("Enter a friend code, setup code or invitation link. You'll confirm before connecting.")
            .setView(holder).setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create()
        ScreenPrivacy.apply(dialog)
        dialog.setOnShowListener {
            ScreenPrivacy.apply(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value=field.text.toString()
                val invite=codec?.decodeEnteredInvite(value)
                val activation=codec?.decodeEnteredSetup(value)
                val code=if(invite==null&&activation==null)codec?.decodeEnteredFriendCode(value) else null
                if(invite==null&&activation==null&&code==null){
                    field.error="Enter a complete Anchor code or link.";return@setOnClickListener
                }
                field.text.clear();dialog.dismiss()
                incoming=invite;incomingCode=code;setup=activation;status=""
                setIntent(Intent(this,CircleInviteActivity::class.java))
                render()
            }
        }
        dialog.show()
    }
    private fun refreshPendingInvitations() {
        val ids=pending.map { it.inviteId }
        if(ids.isEmpty())return
        runOperation({ ctl->ids.map { ctl.checkInvitation(it).outcome } }) { results->
            if(results?.any { it==CirclePairOutcome.ACTIVE }==true)status="You're connected."
            loadValuesThenRender()
        }
    }
    private fun editConnectionName(pairId:String,initial:String) {
        val field=android.widget.EditText(this).apply {
            hint="Their name or nickname"
            setSingleLine(true)
            isSaveEnabled=false
            filters=arrayOf(android.text.InputFilter.LengthFilter(48))
            setText(initial)
            setSelection(text.length)
        }
        val holder=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(8),dp(24),0);addView(field)
        }
        val dialog=AlertDialog.Builder(this).setTitle("Who is this?")
            .setMessage("This name is just for you, on this phone.")
            .setView(holder).setNegativeButton("Not now",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name=field.text.toString().trim()
                if(name.isNotEmpty()&&!CircleLocalStore.validLabel(name)){
                    field.error="Use a short name or nickname.";return@setOnClickListener
                }
                dialog.dismiss()
                runOperation({circleStore?.labelPair(pairId,name,System.currentTimeMillis())==true}) { saved->
                    status=if(saved==true)"" else "Couldn't save that name. Try again."
                    loadValuesThenRender()
                }
            }
        }
        dialog.show()
    }
    private fun enableNoteAlerts() {
        status=if(CircleNoteAlerts.enable(this,requestedAllNoteAlerts))"I'll let you know when a little note comes in."
            else "Couldn't turn on note alerts. Check your phone's notification settings."
        render()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==460)enableNoteAlerts()
    }
    private fun chooseNote(pairId:String) {
        val choices=CircleSignal.entries
        ChoiceSheet.show(this, AlertDialog.Builder(this).setTitle("What would you like to say?")
            .setItems(choices.map { it.message }.toTypedArray()){_,index->
                sendNote(pairId,choices[index])
            }.setNegativeButton("Not now",null))
    }
    private fun sendNote(pairId:String,kind:CircleSignal) {
        runOperation({ ctl->
            if(ctl.refresh(pairId).outcome!=CirclePairOutcome.ACTIVE)CircleClientResult.REJECTED
            else signalClient?.send(pairId,kind) ?: CircleClientResult.UNCONFIRMED
        }) { result->
            status=if(result==CircleClientResult.QUEUED)"Your note is ready for them to receive." else "Couldn't confirm that the note was sent."
            loadValuesThenRender()
        }
    }
    private fun share(link:CircleInviteLink,friendCode:String?) {
        try {codec?.let { startActivity(it.shareIntent(link,friendCode)) }}catch(_:Exception){status="Couldn't open sharing. Try again.";render()}
    }
    private fun reload() { loadValuesThenRender(refreshPendingAfterLoad=true) }
    private fun loadValuesThenRender(refreshPendingAfterLoad:Boolean=false) {
        runOperation({ val t=System.currentTimeMillis();val s=circleStore?:error("Unavailable")
            CircleViewState(it.isEnrolled(),s.pairs(t),it.pendingInvites(),s.inbox(t),s.labels(t)) }) { snap->
            if(snap!=null){
                enrolled=snap.enrolled;connectedPairs=snap.pairs;count=connectedPairs.size;pending=snap.pending;inbox=snap.inbox;names=snap.names
                if(lastLink?.let { link->pending.none { it.inviteId==link.inviteId&&it.expiresAt>System.currentTimeMillis() } }==true){
                    lastLink=null;lastFriendCode=null
                }
            }
            else status="Couldn't open your connections. Try again later."
            if(snap!=null&&!snap.enrolled){profileCode=null;sharedDisplayName=null;friendRequests=emptyList();requestsLoaded=false}
            if(snap!=null&&refreshPendingAfterLoad&&incoming==null&&incomingCode==null&&setup==null){
                if(snap.enrolled)runOperation({ it.profile() }) { response->
                    if(response?.outcome==CirclePairOutcome.PROFILE){
                        profileCode=response.profileCode;sharedDisplayName=response.displayName;refreshFriends(false)
                    } else if(pending.isNotEmpty())refreshPendingInvitations()
                    else render()
                }
                else render()
            }else render()
        }
    }
    private fun <T> runOperation(work:(CircleConnectionController)->T,done:(T?)->Unit) {
        val ctl=controller?:return
        if(busy||disposed)return
        busy=true;render()
        worker.execute {
            val result=runCatching {work(ctl)}.getOrNull()
            runOnUiThread {
                if(!disposed&&!isFinishing){busy=false;done(result)}
            }
        }
    }
}

/** An exported deep-link Activity must never trust an incoming Intent flag alone. */
internal object CircleProfileLaunch {
    private data class Pending(val token:String,val expires:Long)
    private val pending=java.util.concurrent.atomic.AtomicReference<Pending?>()
    internal fun issue(now:Long=android.os.SystemClock.elapsedRealtime()):String {
        val token=java.util.UUID.randomUUID().toString()
        pending.set(Pending(token,now+60_000L))
        return token
    }
    internal fun consume(token:String?,now:Long=android.os.SystemClock.elapsedRealtime()):Boolean {
        val value=pending.get()?:return false
        return token!=null&&token==value.token&&now<value.expires&&now>=value.expires-60_000L&&pending.compareAndSet(value,null)
    }
}
