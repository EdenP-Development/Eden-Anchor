package com.edenpractical.anchor

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.InputType
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import android.os.*
import android.provider.Settings
import android.provider.MediaStore
import android.view.*
import android.widget.*
import org.json.*
import java.time.*
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var store: PrivateStore
    private lateinit var data: JSONObject
    private lateinit var content: LinearLayout
    private var tab = "Today"
    private var notebookFilter:NotebookKind?=null
    private var customNotebookFilter:String?=null
    private var showWritingIdeas=false
    private var paperFilter=false
    private val journalDraftStore by lazy { JournalDraftStore(this) }
    private var flushJournalDraft:(()->Unit)?=null
    private var allNotebookPages=false
    private var notebookQuery=""
    private var resourceFavorites=false
    private var showUpdateDetails=false
    private val notebookTabs = listOf("Today","Check-in","My notebooks","History","Plan")
    private var settingsReturn = "Today"
    private var circleReturn = "Today"
    private var remindersReturn = "Today"
    private val ink = Color.rgb(24,43,47)
    private val accent = Color.rgb(18,109,112)
    private val muted = Color.rgb(71,96,99)
    private val paper = Color.rgb(255,254,250)
    private val canvas = Color.rgb(244,249,247)
    private val soft = Color.rgb(223,240,238)
    private val warningInk = Color.rgb(111,66,18)
    private val warningFill = Color.rgb(255,242,219)
    private var ready = false
    private var lastExact: Boolean? = null
    private var showRecorded = false
    private var historyFilter = 0
    private val expandedRoutineRows = mutableSetOf<String>()
    private var moodDays = 7
    private var moodBreakdown = false
    private var supportSituation:SupportSituation? = null
    private var scheduledCheckIn: Pair<String,LocalDate>? = null
    private val nfcScanner by lazy { NfcScanController(this) }
    private var recentRoutineAnswer:String?=null
    private var pendingPhoto:Pair<String,LocalDate>?=null
    private val photoRequest=2201
    private val memoryPhotoRequest=2202
    private val saveGuideRequest=2203
    private val starterProfileRequest=2204
    private val saveStarterGuideRequest=2205
    private val saveNotebookRequest=2206
    private val restoreNotebookRequest=2207
    private val saveStarterProfileRequest=2208
    private var pendingStarterExport:ByteArray?=null
    private var restoringNotebook=false
    private var exportingNotebook=false
    private var importingMemory=false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ScreenPrivacy.apply(this)
        store = PrivateStore(this)
        try {
            data = store.read(); ready = true; Reminders.channel(this)
            tab = savedInstanceState?.getString("anchor_tab")?.takeIf { it in listOf("Today","Check-in","History","Plan","Reminders","Help","Mood history","Support people","Consistency","Focus","Add task","My Anchors","About","Settings","Personal preferences","My Balance","Balance settings","My notebooks","My resources","My safety plan","Appointments","My circle") } ?: requestedTab(intent) ?: "Today"
            if(tab=="My notebooks") {
                notebookFilter=savedInstanceState?.getString("notebook_kind")?.let { runCatching { NotebookKind.valueOf(it) }.getOrNull() }
                customNotebookFilter=savedInstanceState?.getString("notebook_id")
                allNotebookPages=savedInstanceState?.getBoolean("notebook_all")?:false
                paperFilter=savedInstanceState?.getBoolean("notebook_paper")?:false
            }
            historyFilter=savedInstanceState?.getInt("history_filter")?.takeIf { it in 0..2 } ?: 0
            moodDays=savedInstanceState?.getInt("mood_days")?.takeIf { it==7 || it==30 } ?: 7
            moodBreakdown=savedInstanceState?.getBoolean("mood_breakdown")?:false
            settingsReturn=savedInstanceState?.getString("settings_return")?.takeIf { it in notebookTabs } ?: "Today"
            circleReturn=savedInstanceState?.getString("circle_return")?.takeIf { it in listOf("Today","Plan") } ?: "Today"
            remindersReturn=savedInstanceState?.getString("reminders_return")?.takeIf { it in listOf("Today","Settings","Help") } ?: "Today"
            val taskId=savedInstanceState?.getString("scheduled_task")
            val date=savedInstanceState?.getString("scheduled_day")
            if(tab=="Check-in" && taskId!=null && date!=null) scheduledCheckIn=taskId to LocalDate.parse(date)
            val photoTask=savedInstanceState?.getString("photo_task")
            val photoDay=savedInstanceState?.getString("photo_day")
            if(photoTask!=null && photoDay!=null) pendingPhoto=runCatching { photoTask to LocalDate.parse(photoDay) }.getOrNull()
            render()
        }
        catch (_: Exception) { setContentView(TextView(this).apply { text = "Your records could not be opened. No data was reset. Please seek help before reinstalling."; setPadding(24,48,24,24) }) }
    }
    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("anchor_tab",tab)
        outState.putInt("history_filter",historyFilter)
        outState.putInt("mood_days",moodDays)
        outState.putBoolean("mood_breakdown",moodBreakdown)
        outState.putString("settings_return",settingsReturn)
        outState.putString("circle_return",circleReturn)
        outState.putString("reminders_return",remindersReturn)
        if(tab=="My notebooks") {
            outState.putString("notebook_kind",notebookFilter?.name)
            outState.putString("notebook_id",customNotebookFilter)
            outState.putBoolean("notebook_all",allNotebookPages)
            outState.putBoolean("notebook_paper",paperFilter)
        }
        scheduledCheckIn?.let { outState.putString("scheduled_task",it.first);outState.putString("scheduled_day",it.second.toString()) }
        pendingPhoto?.let { outState.putString("photo_task",it.first);outState.putString("photo_day",it.second.toString()) }
    }
    private fun requestedTab(intent: Intent): String? =
        intent.getStringExtra("anchor_tab")?.takeIf { it in listOf("Today","Check-in","History","Plan","Reminders","Focus","Add task","My notebooks","Appointments","My circle") }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); nfcScanner.cancel(); pendingPhoto=null; setIntent(intent)
        if(ready) { requestedTab(intent)?.let { openTab(it) } ?: render() }
    }
    override fun onResume() {
        super.onResume()
        ScreenPrivacy.apply(this)
        runCatching { PhotoShare.cleanup(this) }
        if (ready) {
            try {
                data = store.read()
                runCatching { AnchorWidget.refresh(this) }
                val exact=Reminders.exactAvailable(this)
                if(lastExact != exact) {
                    Reminders.rebuild(this)
                    lastExact=exact
                }
                if (tab in listOf("Today","Reminders","Focus","Help","Settings","Personal preferences","My Balance","Balance settings","My circle")) render()
            }
            catch (_: Exception) { ready = false; setContentView(TextView(this).apply { text = "Records unavailable. No data was reset." }) }
        }
    }
    override fun onPause() {
        flushJournalDraft?.invoke()
        nfcScanner.cancel()
        super.onPause()
    }
    private fun dp(n: Int) = (n*resources.displayMetrics.density).toInt()
    private fun stackRows()=AnchorLayout.stack(resources.configuration.screenWidthDp,resources.configuration.fontScale)
    private fun flexibleRow()=LinearLayout(this).apply {
        orientation=if(stackRows()) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity=Gravity.CENTER_VERTICAL
    }
    private fun flexibleSlot(weighted:Boolean=true,second:Boolean=false)=
        if(stackRows()) LinearLayout.LayoutParams(-1,-2).apply { if(second) topMargin=dp(4) }
        else if(weighted) LinearLayout.LayoutParams(0,-2,1f).apply { if(second) marginStart=dp(4) else marginEnd=dp(4) }
        else LinearLayout.LayoutParams(-2,-2)
    private fun surface(color: Int, radius: Int = 16, border: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius=dp(radius).toFloat()
        border?.let { setStroke(dp(1),it) }
    }
    private fun text(value: String, size: Float = 16f, color: Int = ink, bold: Boolean = false): TextView = TextView(this).apply {
        text=value; textSize=size; setTextColor(color); setPadding(0,dp(2),0,dp(2))
        if(bold) setTypeface(typeface,Typeface.BOLD)
    }
    private fun routineStatusTag(label:String,foreground:Int,fill:Int)=text(label,13f,foreground,true).apply {
        background=surface(fill,10)
        setPadding(dp(10),dp(5),dp(10),dp(5))
        gravity=Gravity.CENTER
        layoutParams=LinearLayout.LayoutParams(-2,-2).apply { bottomMargin=dp(4) }
    }
    private fun button(label: String, primary: Boolean = true, action: () -> Unit) = Button(this).apply {
        text=label; isAllCaps=false; textSize=15f; minHeight=dp(48);minWidth=0;minimumWidth=0
        setTextColor(if(primary) Color.WHITE else accent)
        stateListAnimator=null; elevation=0f
        background=RippleDrawable(ColorStateList.valueOf(Color.argb(48,18,109,112)),surface(if(primary) accent else paper,12,if(primary) null else Color.rgb(177,205,201)),null)
        setPadding(dp(12),dp(6),dp(12),dp(6))
        setOnClickListener { action() }
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6) }
    }
    private fun rowLink(label:String,action:()->Unit)=button(label,false,action).apply {
        gravity=Gravity.START or Gravity.CENTER_VERTICAL
        setTextColor(ink)
        background=RippleDrawable(ColorStateList.valueOf(Color.argb(35,18,109,112)),surface(Color.TRANSPARENT,8),null)
        val arrow=AnchorIcon("Chevron",muted,dp(18));arrow.setBounds(0,0,dp(18),dp(18))
        setCompoundDrawablesRelative(null,null,arrow,null);compoundDrawablePadding=dp(12)
        setPadding(dp(2),dp(8),dp(4),dp(8))
        layoutParams=LinearLayout.LayoutParams(-1,-2)
    }
    private fun groupHeading(label:String,parent:LinearLayout=content) {
        parent.addView(text(label,17f,ink,true).apply {
            if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(12);bottomMargin=dp(6) })
    }
    private fun edit(hint: String, initial: String = "", multiline: Boolean = false) = EditText(this).apply {
        this.hint=hint; setText(initial); setTextColor(ink); setHintTextColor(muted); textSize=16f
        background=surface(Color.rgb(248,251,250),12,Color.rgb(199,220,217))
        setPadding(dp(12),dp(12),dp(12),dp(12))
        inputType=InputType.TYPE_CLASS_TEXT or (if(multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        if(multiline) { minLines=3; gravity=Gravity.TOP or Gravity.START } else setSingleLine(true)
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6); bottomMargin=dp(10) }
    }
    private fun card(parent: LinearLayout = content, fill: Int = paper): LinearLayout {
        val view=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; background=surface(fill,16,if(fill==paper) Color.rgb(218,232,226) else null)
            setPadding(dp(14),dp(12),dp(14),dp(12))
        }
        parent.addView(view,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) })
        return view
    }
    private fun section(title:String, subtitle:String?=null) {
        val notebook=tab !in listOf("Settings","Help","About","Reminders","Personal preferences","Balance settings")
        content.addView(text(title,if(notebook) 29f else 25f,ink,true).apply {
            if(notebook) typeface=Typeface.create("serif",Typeface.BOLD)
            if(Build.VERSION.SDK_INT>=28) isAccessibilityHeading=true
        })
        if(subtitle!=null) content.addView(text(subtitle,15f,muted),LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(5) })
        if(notebook) content.addView(View(this).apply { setBackgroundColor(Color.rgb(208,226,221)) },
            LinearLayout.LayoutParams(-1,dp(1)).apply { topMargin=dp(4);bottomMargin=dp(8) })
    }
    private fun notebookShelfSelected()=customNotebookFilter==null && notebookFilter==null && !allNotebookPages && !paperFilter
    private fun resetNotebookView() { notebookFilter=null;customNotebookFilter=null;allNotebookPages=false;paperFilter=false;showWritingIdeas=false;notebookQuery="" }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if(tab=="My notebooks" && !notebookShelfSelected()) {resetNotebookView();render()}
        else if(tab=="My circle") openTab(circleReturn)
        else super.onBackPressed()
    }
    private fun openTab(next:String) {
        if(next=="My notebooks")resetNotebookView()
        else if(tab=="My notebooks")notebookQuery=""
        if(next=="Settings" && tab in notebookTabs) settingsReturn=tab
        if(next=="My circle" && tab in listOf("Today","Plan")) circleReturn=tab
        if(next=="Balance settings" && tab=="My Balance") settingsReturn="Today"
        if(next=="Reminders" && tab!="Reminders") remindersReturn=if(tab in listOf("Settings","Help")) tab else "Today"
        scheduledCheckIn=null; tab=next; render()
    }
    private fun openScheduledCheckIn(task:DailyTask,day:LocalDate) { scheduledCheckIn=task.id to day; tab="Check-in"; render() }
    private fun kindLabel(kind:TaskKind)=when(kind) { TaskKind.ROUTINE -> "Routine"; TaskKind.MEDICATION -> "Medication"; TaskKind.CHECK_IN -> "Mood check-in" }
    private fun localTime(hour:Int,minute:Int)=LocalTime.of(hour,minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    private fun readableTime(value:String):String = try {
        Instant.parse(value).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT))
    } catch (_: Exception) { value }
    private fun statusLabel(value:String)=when(value) {
        "TAKEN" -> "Taken"; "COMPLETE" -> "Complete"; "NOT_TAKEN" -> "Not taken"
        "UNSURE" -> "Unsure"; "SKIPPED" -> "Skipped"; else -> "Not answered yet"
    }
    private fun persist(change: (JSONObject) -> Unit): Boolean {
        return try {
            val copy = JSONObject(data.toString()); change(copy); store.write(copy); data = copy
            runCatching { AnchorWidget.refresh(this) }
            true
        } catch (_: Exception) { Toast.makeText(this,"Couldn't save. Nothing was confirmed.",Toast.LENGTH_LONG).show(); false }
    }
    private fun render() {
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(canvas) }
        root.setOnApplyWindowInsetsListener { view,insets ->
            if(Build.VERSION.SDK_INT >= 30) {
                val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
            }
            insets
        }
        val heading=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(16),dp(3),dp(12),dp(3)) }
        val brandGroup=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        brandGroup.addView(text("Eden Anchor",19f,ink,true))
        if(packageName.endsWith(".qa")) brandGroup.addView(text("QA • test data only",11f,muted))
        if(!stackRows()) heading.addView(ImageView(this).apply {
            setImageResource(R.drawable.anchor_mark)
            scaleType=ImageView.ScaleType.FIT_CENTER
            background=surface(accent,8);clipToOutline=true
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(32),dp(32)).apply { marginEnd=dp(8) })
        heading.addView(brandGroup,LinearLayout.LayoutParams(0,-2,1f))
        val parentTab=when(tab) { "My notebooks" -> if(notebookShelfSelected()) null else "My notebooks"; "Settings" -> settingsReturn; "Reminders" -> remindersReturn; "My circle" -> circleReturn; else -> AnchorLayout.parent(tab,scheduledCheckIn!=null) }
        val help=button(if(parentTab==null) "Settings" else "Back",false) { openTab(parentTab ?: "Settings") }.apply {
            background=surface(Color.TRANSPARENT,12);textSize=14f
            if(parentTab!=null) contentDescription="Back to "+parentTab
            else if(!stackRows()) {
                val icon=AnchorIcon("Settings",accent,dp(18));icon.setBounds(0,0,dp(18),dp(18))
                setCompoundDrawables(icon,null,null,null);compoundDrawablePadding=dp(4)
            }
        }
        heading.addView(help,LinearLayout.LayoutParams(-2,-2))
        root.addView(heading)
        root.addView(View(this).apply { setBackgroundColor(Color.rgb(218,232,226)) },LinearLayout.LayoutParams(-1,dp(1)))
        content = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(6),dp(14),dp(12)) }
        val scroll = ScrollView(this).apply { isFillViewport=true; addView(content) }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val nav = LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(8),dp(4),dp(8),dp(4));setBackgroundColor(paper)
        }
        val groups=if(stackRows()) listOf(notebookTabs.take(3),notebookTabs.drop(3)) else listOf(notebookTabs)
        groups.forEach { labels ->
            val navRow=LinearLayout(this)
            labels.forEach { destination ->
                val label=if(destination=="My notebooks") "Notebooks" else destination
                val selected=tab==destination || (tab in listOf("Mood history","Consistency") && destination=="History") || (tab in listOf("Support people","My Anchors","My resources","My safety plan","Appointments") && destination=="Plan") || (tab in listOf("Focus","Add task","My Balance") && destination=="Today") || (tab in listOf("Settings","Help","About","Personal preferences","Balance settings") && destination==settingsReturn) || (tab=="Reminders" && destination==(if(remindersReturn=="Today") "Today" else settingsReturn)) || (tab=="My circle" && destination==circleReturn)
                val item=button(label,selected) { openTab(destination) }.apply {
                    textSize=12f; minHeight=dp(if(stackRows()) 48 else 56); setPadding(dp(2),dp(4),dp(2),dp(4))
                    setSingleLine(true); maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END
                    if(!stackRows()) {
                        val icon=AnchorIcon(label,if(selected) accent else muted,dp(23));icon.setBounds(0,0,dp(23),dp(23))
                        setCompoundDrawables(null,icon,null,null);compoundDrawablePadding=dp(3)
                    }
                    setTextColor(if(selected) accent else muted)
                    if(selected) setTypeface(typeface,Typeface.BOLD)
                    background=RippleDrawable(ColorStateList.valueOf(Color.argb(42,18,109,112)),surface(if(selected) soft else paper,14),null)
                    isSelected=selected
                    contentDescription=if(selected) "$label, selected" else label
                }
                if(destination=="My notebooks") item.addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_ ->
                    val available=right-left-item.compoundPaddingLeft-item.compoundPaddingRight
                    if(available>0) {
                        val fitted=AnchorLayout.notebookTabLabel(available.toFloat(),item.paint.measureText("Notebooks"))
                        if(item.text.toString()!=fitted)item.text=fitted
                    }
                }
                navRow.addView(item,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(2);marginEnd=dp(2) })
            }
            nav.addView(navRow)
        }
        root.addView(View(this).apply { setBackgroundColor(Color.rgb(218,232,226)) },LinearLayout.LayoutParams(-1,dp(1)))
        root.addView(nav); setContentView(root); root.requestApplyInsets()
        when(tab) { "Today" -> today(); "Check-in" -> checkIn(); "Plan" -> plan(); "My safety plan" -> safetyPlan(); "Appointments" -> appointments(); "My circle" -> myCircle(); "Settings" -> settingsMenu(); "Balance settings" -> balanceSettings(); "My Balance" -> myBalance(); "My notebooks" -> myNotebooks(); "Personal preferences" -> personalPreferences(); "Help" -> guide(); "Reminders" -> reminderSettings(); "Mood history" -> moodHistory(); "Support people" -> supportPeople(); "Consistency" -> consistency(); "Focus" -> focus(); "Add task" -> taskSetup(); "My Anchors" -> myAnchors(); "My resources" -> myResources(); "About" -> aboutUpdates(); else -> history() }
    }
    private val starterWelcomePrefs by lazy { getSharedPreferences("anchor-welcome",Context.MODE_PRIVATE) }
    @Suppress("DEPRECATION")
    private fun showStarterWelcome():Boolean {
        val info=runCatching { packageManager.getPackageInfo(packageName,0) }.getOrNull() ?: return false
        return StarterWelcome.shouldOffer(info.firstInstallTime,info.lastUpdateTime,
            starterWelcomePrefs.getBoolean("finished",false),data.length()!=0)
    }
    private fun finishStarterWelcome() {
        starterWelcomePrefs.edit().putBoolean("finished",true).apply()
    }
    private fun starterWelcomeActions(welcome:LinearLayout) {
        welcome.addView(button("Create my profile"){startMyNotebook()})
        welcome.addView(button("Import a starter profile",false){chooseStarterProfile()})
        welcome.addView(button("Restore my notebook",false){chooseNotebookRestore()})
        welcome.addView(rowLink("I'll set it up later"){finishStarterWelcome();render()})
    }
    private fun startMyNotebook() {
        val wrap=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))
        }
        wrap.addView(text("What should I call you? You can leave this blank.",15f,muted))
        val name=edit("Name or nickname",PreferredName.read(data).orEmpty())
        wrap.addView(name)
        wrap.addView(text("Create your profile and get a friend code. Your private notebook stays on this phone. You can also use Anchor offline.",15f,muted))
        val dialog=AlertDialog.Builder(this).setTitle("Create your profile")
            .setView(ScrollView(this).apply { addView(wrap) })
            .setNegativeButton("Back",null).setNeutralButton("Use offline",null).setPositiveButton("Create profile",null).create()
        dialog.setOnShowListener {
            fun complete(connect:Boolean) {
                val value=name.text.toString()
                if(!PreferredName.valid(value)) {
                    name.error="Use up to 32 characters on one line.";return
                }
                if(value.isBlank() || persist { PreferredName.write(it,value) }) {
                    finishStarterWelcome();dialog.dismiss();openTab("Today")
                    if(connect) CircleInviteActivity.openForNewProfile(this)
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { complete(true) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { complete(false) }
        }
        if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    private fun today() {
        val day=LocalDate.now()
        val now=ZonedDateTime.now()
        section("Today",day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)))
        restoreReminderNotice()
        val offerWelcome=showStarterWelcome()
        if(offerWelcome){
            val welcome=card(fill=soft)
            welcome.addView(text("Welcome to Eden Anchor",22f,ink,true))
            welcome.addView(text("Create your profile or bring your existing notebook.",15f,muted))
            starterWelcomeActions(welcome)
        }
        // Reach a real person or the safety plan without scrolling through the routine.
        val support=flexibleRow()
        support.addView(button("Reach out",false){quickReachOut()},flexibleSlot())
        support.addView(button("My safety plan",false){openTab("My safety plan")},flexibleSlot(true,true))
        // Keep all three familiar entry points in a single row at normal widths.
        // At narrow widths or large text sizes, flexibleRow keeps full-width touch targets.
        support.addView(button("My circle",false){openTab("My circle")},flexibleSlot(true,true))
        content.addView(support,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(4) })
        val allTasks=PrivateStore.tasks(data).sortedWith(compareBy({it.hour},{it.minute}))
        val tasks=allTasks.filter { it.occursOn(day) }
        fun status(t:DailyTask)=data.optJSONObject("responses")?.optJSONObject(t.key(day))?.optString("status") ?: "UNCONFIRMED"
        val recorded=tasks.count { status(it)!="UNCONFIRMED" }
        val dueCount=tasks.count { status(it)=="UNCONFIRMED" && !it.occurrence(day,now.zone).isAfter(now) }
        PreferredName.todayPrompt(data,dueCount>0)?.let { content.addView(text(it,15f,muted)) }
        val allowed=Reminders.notificationsAvailable(this)
        val exact=Reminders.exactAvailable(this)
        if(!allowed || !exact) {
            val warning=card(fill=warningFill)
            val row=flexibleRow()
            row.addView(text(if(!allowed) "Notifications off" else "Alerts may be delayed",14f,warningInk,true),flexibleSlot())
            row.addView(button("Reminder settings",false) { openTab("Reminders") }.apply {
                textSize=if(stackRows()) 15f else 12f;setTextColor(warningInk);background=surface(paper,12)
            },flexibleSlot(false,true))
            warning.addView(row)
        }
        val focusDue=FocusMode.due(data,now).size
        val focusLabel=when { !FocusMode.enabled(data) -> "Focus mode"; FocusMode.paused(data,now) -> "Focus paused"; focusDue>0 -> "Focus • $focusDue to review"; else -> "Focus active" }
        fun quickActions() {
            groupHeading("A moment for you")
            val panel=card()
            val row=flexibleRow()
            row.addView(button("Quick check-in",false) { openTab("Check-in") },flexibleSlot())
            row.addView(button("Take a moment",false) { chooseGrounding() },flexibleSlot(true,true))
            panel.addView(row)
            val links=flexibleRow()
            links.addView(rowLink("Write a page"){openTab("My notebooks");if(JournalEntries.read(data).size<JournalEntries.MAX_ENTRIES)journalEditor(null)},flexibleSlot())
            links.addView(rowLink(focusLabel){openTab("Focus")},flexibleSlot(true,true))
            panel.addView(links)
            if(allTasks.isNotEmpty())panel.addView(rowLink("Manage schedule"){scheduleList()})
        }
        val pending=tasks.filter { status(it)=="UNCONFIRMED" }
        val recordedTasks=tasks.filter { status(it)!="UNCONFIRMED" }
        val next=pending.firstOrNull()
        val actions=flexibleRow()
        actions.addView(text("My routine",20f,ink,true),flexibleSlot())
        if(allTasks.isNotEmpty()) actions.addView(button("+ Add task",false) { addTask() },flexibleSlot(false,true))
        content.addView(actions,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(4) })
        if(tasks.isNotEmpty()) {
            val summary=flexibleRow()
            summary.addView(text("$recorded of ${tasks.size} recorded",14f,muted,true),flexibleSlot())
            summary.addView(routineStatusTag(if(dueCount>0) "$dueCount to review" else "No tasks due",
                if(dueCount>0) warningInk else accent,if(dueCount>0) warningFill else soft),flexibleSlot(false,true))
            content.addView(summary)
            content.addView(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                val track=surface(Color.rgb(208,228,224),8)
                val fill=android.graphics.drawable.ScaleDrawable(surface(accent,8),Gravity.START,1f,-1f)
                progressDrawable=android.graphics.drawable.LayerDrawable(arrayOf(track,fill)).apply {
                    setId(0,android.R.id.background);setId(1,android.R.id.progress)
                }
                setPadding(0,0,0,0)
                max=tasks.size; this.progress=recorded
                contentDescription="$recorded of ${tasks.size} recorded"
                layoutParams=LinearLayout.LayoutParams(-1,dp(10)).apply { topMargin=dp(5);bottomMargin=dp(12) }
            })
        }
        if(tasks.isEmpty() && allTasks.isNotEmpty()) {
            val empty=card()
            empty.addView(text("Nothing scheduled today",18f,ink,true))
            empty.addView(text("Your other routines are still saved. Enjoy a little room in your day.",15f,muted))
        }
        if(allTasks.isEmpty()) {
            val empty=card()
            empty.addView(button("+ Add your first task") { addTask() })
            empty.addView(button("Choose an example",false) { examples() })
        }
        fun taskCard(t:DailyTask,highlight:Boolean=false,parent:LinearLayout=content) {
            val state=status(t); val due=t.occurrence(day,now.zone)
            val tile=card(parent,fill=if(highlight) soft else paper)
            if(highlight) tile.background=surface(soft,18,accent)
            if(highlight) tile.addView(routineStatusTag(if(due.isAfter(now)) "Next up" else "Time to check in",
                if(due.isAfter(now)) accent else warningInk,if(due.isAfter(now)) paper else warningFill))
            val row=flexibleRow()
            val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            labels.addView(text(localTime(t.hour,t.minute)+" • "+kindLabel(t.kind),14f,muted))
            labels.addView(text(t.title,18f,ink,true))
            if(t.kind==TaskKind.MEDICATION) MedicationDetails.read(data,t.id).dose.takeIf { it.isNotBlank() }?.let { labels.addView(text("Prescribed: "+it,14f,muted)) }
            row.addView(labels,flexibleSlot())
            row.addView(button("Manage",false) { manageTask(t) }.apply { textSize=if(stackRows()) 15f else 13f; background=surface(canvas,12) },flexibleSlot(false,true))
            tile.addView(row)
            if(t.kind==TaskKind.MEDICATION) {
                val notes=MedicationDetails.read(data,t.id).directions
                if(notes.isNotBlank()) tile.addView(button("Prescription notes",false) {
                    AlertDialog.Builder(this).setTitle("My prescription notes").setMessage(notes)
                        .setPositiveButton("Close",null).show()
                })
            }
            val display=if(state=="UNCONFIRMED") { if(due.isAfter(now)) "Upcoming" else "Waiting for your answer" } else statusLabel(state)
            if(!highlight || state!="UNCONFIRMED") {
                val affirmative=state in listOf("COMPLETE","TAKEN")
                val waiting=state=="UNCONFIRMED" && !due.isAfter(now)
                tile.addView(routineStatusTag(display,if(affirmative) accent else if(waiting) warningInk else muted,
                    if(affirmative) soft else if(waiting) warningFill else canvas))
            }
            val rule=Accountability.read(data,t.id)
            val supporter=rule?.let { Accountability.recipient(data,it) }
            if(rule!=null && supporter!=null && state=="UNCONFIRMED") {
                if(Accountability.promptDue(data,t,now)) tile.addView(button("Ask ${supporter.name} to check in",false) {
                    val current=Accountability.read(data,t.id)
                    val recipient=current?.let { Accountability.recipient(data,it) }
                    if(recipient!=null && Accountability.promptDue(data,t,ZonedDateTime.now())) draftSupportMessage(recipient.phone)
                })
            }
            if(t.kind==TaskKind.CHECK_IN) {
                tile.addView(button(if(state=="COMPLETE") "Update check-in" else "Record check-in",highlight) { openScheduledCheckIn(t,day) })
            } else {
                val paired=NfcBindings.read(data,t.id)!=null
                if(paired && state=="UNCONFIRMED") tile.addView(button("Scan NFC tag",highlight) { scanTask(t,day) })
                tile.addView(button(if(state=="UNCONFIRMED") (if(t.kind==TaskKind.MEDICATION) "Did you take it?" else "How did it go?") else "Change my answer",highlight && !paired) { respond(t,day) })
                if(state!="UNCONFIRMED" && RoutineAnswerNotes.canEdit(data,t.key(day))) {
                    tile.addView(rowLink(if(RoutineAnswerNotes.read(data,t.key(day)).isBlank()) "Add a note" else "Edit note") { editRoutineAnswerNote(t,day) })
                }
            }
        }
        next?.let { taskCard(it,true) }
        tasks.firstOrNull { it.kind!=TaskKind.CHECK_IN && it.key(day)==recentRoutineAnswer && RoutineAnswerNotes.canEdit(data,it.key(day)) }?.let { task ->
            if(!showRecorded) content.addView(rowLink("Add or edit a note on your last answer") { editRoutineAnswerNote(task,day) })
        }
        quickActions()
        if(pending.size>1) {
            groupHeading("The rest of today")
            val rest=pending.drop(1)
            val overdue=rest.filter { !it.occurrence(day,now.zone).isAfter(now) }
            val future=rest.filter { it.occurrence(day,now.zone).isAfter(now) }
            // Keep short schedules immediately actionable. Large backlogs get one readable
            // expandable row per item, not a wall of repeated buttons.
            val compactOverdue=overdue.size>3
            val compact=(if(compactOverdue) overdue else emptyList())+future
            expandedRoutineRows.retainAll(compact.map { it.key(day) }.toSet())
            fun compactGroup(label:String,items:List<DailyTask>,waiting:Boolean) {
                if(items.isEmpty())return
                val panel=card()
                panel.addView(text(label,16f,ink,true))
                items.forEach { task ->
                    val key=task.key(day)
                    val title=localTime(task.hour,task.minute)+" • "+task.title
                    val details=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
                    lateinit var toggle:Button
                    fun sync() {
                        val expanded=key in expandedRoutineRows
                        details.visibility=if(expanded) View.VISIBLE else View.GONE
                        toggle.isSelected=expanded
                        toggle.contentDescription=title+(if(waiting) ", waiting for your answer" else ", upcoming")+
                            (if(expanded) ", expanded. Collapse details" else ", collapsed. Expand details")
                        val icon=AnchorIcon(if(expanded) "ChevronUp" else "ChevronDown",muted,dp(18))
                        icon.setBounds(0,0,dp(18),dp(18))
                        toggle.setCompoundDrawablesRelative(null,null,icon,null)
                    }
                    toggle=rowLink(title) {
                        if(!expandedRoutineRows.add(key))expandedRoutineRows.remove(key)
                        sync()
                    }
                    panel.addView(toggle)
                    taskCard(task,parent=details)
                    panel.addView(details)
                    sync()
                }
            }
            if(compactOverdue)compactGroup("Waiting for your answer (${overdue.size})",overdue,true)
            else overdue.forEach { taskCard(it) }
            compactGroup("Later today",future,false)
        } else expandedRoutineRows.clear()
        if(tasks.isNotEmpty() && pending.isEmpty()) {
            val done=card(fill=soft)
            done.addView(text("You checked in on everything today",18f,ink,true))
            done.addView(text("You made time to check in today. If anything changes, you can update your answers.",15f,muted))
        }
        if(recordedTasks.isNotEmpty()) {
            content.addView(button(if(showRecorded) "Hide my answers (${recordedTasks.size})" else "See my answers (${recordedTasks.size})",false) {
                showRecorded=!showRecorded;render()
            })
            if(showRecorded) recordedTasks.forEach { taskCard(it) }
        }
        // Longer-term tools and appointments remain available without competing with the next task.
        AppointmentNotebook.next(data,now.toLocalDateTime())?.let { upcoming ->
            val panel=card()
            panel.addView(text("Coming up",14f,accent,true))
            panel.addView(text(upcoming.title,18f,ink,true))
            panel.addView(text(appointmentTime(upcoming),15f,muted))
            panel.addView(button("Appointments & refills",false) { openTab("Appointments") })
        }
        val showProgress=data.optBoolean("showConsistency",true)
        val showBalance=BalancePreferences.selection(data).isNotEmpty()
        if(showProgress||showBalance) {
            groupHeading("Everyday tools")
            val tools=card()
            if(showProgress) {
                val streak=consistencySummary(false)
                val label=if(streak.current==0) "See my progress" else "${streak.current} day check-in streak"
                tools.addView(rowLink(label) { openTab("Consistency") })
            }
            if(showBalance) tools.addView(rowLink("My Balance") { openTab("My Balance") })
        }
        PersonalAnchors.preview(data,day)?.let { note ->
            val panel=card(fill=soft)
            panel.addView(text(note.kind.label,13f,accent,true))
            panel.addView(text(note.title,18f,ink,true).apply { maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END })
            panel.addView(text(note.body,15f,ink).apply { maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END })
            if(note.from.isNotBlank()) panel.addView(text("From: "+note.from,13f,muted).apply { maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END })
            panel.addView(button("My Anchors",false) { openTab("My Anchors") })
        }
        MemoryPhotos.preview(data,day)?.let { memory ->
            memoryPhotoImage(data,memory)?.let { image ->
                val panel=card(fill=soft)
                panel.addView(text("A little memory",18f,ink,true))
                panel.addView(image)
                if(memory.caption.isNotBlank())panel.addView(text(memory.caption,15f,ink))
                panel.addView(button("My Anchors",false) { openTab("My Anchors") })
            }
        }
    }
    private fun focus() {
        val now=ZonedDateTime.now()
        val enabled=FocusMode.enabled(data)
        val paused=FocusMode.paused(data,now)
        val due=FocusMode.due(data,now)
        section("Focus mode","Let's make a little space for the things you want to do.")
        val status=card()
        status.addView(text(if(!enabled) "Off" else if(paused) "Paused" else if(due.isEmpty()) "No chosen tasks due" else "${due.size} to review",20f,ink,true))
        status.addView(text("I'll give your chosen tasks a clearer nudge. Your phone stays yours: nothing is locked, watched or sent.",14f,muted))
        if(enabled && !paused && due.isNotEmpty()) {
            val first=due.first()
            status.addView(text(first.title,18f,ink,true))
            status.addView(text(localTime(first.hour,first.minute)+" • Waiting for your answer",14f,muted))
            status.addView(button("Review next task") {
                val freshNow=ZonedDateTime.now()
                val current=FocusMode.due(data,freshNow).firstOrNull()
                if(current!=null) respond(current,freshNow.toLocalDate()) else render()
            })
        }
        if(enabled) {
            status.addView(button(if(paused) "Resume focus" else "Pause for 30 minutes",false) {
                if(persist { if(paused) FocusMode.resume(it) else FocusMode.pause(it,ZonedDateTime.now()) }) {
                    if(!paused) AttentionReminders.cancel(this)
                    render()
                }
            })
        }
        status.addView(button(if(enabled) "Turn off focus" else "Turn on focus",!enabled) {
            if(persist { FocusMode.setEnabled(it,!enabled) }) {
                if(enabled) AttentionReminders.cancel(this)
                render()
            }
        })
        val attention=card()
        attention.addView(text("Extra follow-up reminders",18f,ink,true))
        attention.addView(text("If a chosen task has follow-ups on, its 30-minute reminder can use a separate sound, vibration and banner while focus is active. Dismiss it or review your routine. Your phone's notification settings still apply.",14f,muted))
        val attentionCheck=CheckBox(this).apply {
            text="More noticeable follow-ups";isChecked=AttentionReminders.enabled(this@MainActivity);minHeight=dp(48);setTextColor(ink)
        }
        attention.addView(attentionCheck)
        attentionCheck.setOnCheckedChangeListener { _,checked -> AttentionReminders.setEnabled(this,checked);render() }
        if(AttentionReminders.enabled(this)) attention.addView(button("Follow-up sound and banner settings",false) {
            AttentionReminders.channel(this)
            openReminderSetting(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,packageName).putExtra(Settings.EXTRA_CHANNEL_ID,AttentionReminders.CHANNEL))
        })
        val preview=card(fill=soft)
        preview.addView(text("Before you scroll",18f,ink,true))
        preview.addView(text("Try out a little reminder before getting distracted. This is a preview inside Anchor. No other apps are monitored.",14f,muted))
        preview.addView(button("Preview a reminder",false) { focusNudgePreview() })
        val choices=card()
        choices.addView(text("Which tasks matter to you?",18f,ink,true))
        choices.addView(text("Choose what you want help remembering. Even 'skipped' or 'unsure' is a real answer. Pausing focus won't stop your usual reminders.",14f,muted))
        val tasks=PrivateStore.tasks(data).sortedWith(compareBy({it.hour},{it.minute}))
        if(tasks.isEmpty()) {
            choices.addView(text("Let's add something to your routine first.",15f,muted))
            choices.addView(button("Go to today",false) { openTab("Today") })
        }
        for(task in tasks) {
            val checkbox=CheckBox(this).apply {
                text=task.title+" • "+localTime(task.hour,task.minute)
                isChecked=FocusMode.selected(data,task.id); minHeight=dp(48);setTextColor(ink)
            }
            checkbox.setOnCheckedChangeListener { _,checked ->
                persist { FocusMode.select(it,task.id,checked) }; render()
            }
            choices.addView(checkbox)
        }
        content.addView(button("Back to today",false) { openTab("Today") })
    }
    private fun focusNudgePreview() {
        val phrases=FocusNudgeCopy.phrases(PersonalAnchors.tone(data))
        var index=0
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(12)) }
        val dialog=AlertDialog.Builder(this).setTitle("Before you scroll").setView(ScrollView(this).apply { addView(wrap) }).create()
        wrap.addView(text("Preview only",13f,accent,true))
        val message=text(phrases[index],19f,ink,true)
        val panel=card(wrap,fill=soft)
        panel.addView(message)
        wrap.addView(button("Review my routine") { dialog.dismiss();openTab("Today") })
        wrap.addView(button("Continue anyway",false) { dialog.dismiss() })
        wrap.addView(button("Try another wording",false) {
            index=(index+1)%phrases.size
            message.text=phrases[index]
        })
        dialog.show()
    }
    private fun addTask() { openTab("Add task") }
    private fun taskSetup() {
        section("Add to your day","What's something you'd like a little help with?")
        val drafts=StarterDrafts.read(data)
        if(drafts.isNotEmpty()) {
            val panel=card(fill=soft)
            panel.addView(text("Your starter suggestions",19f,ink,true))
            panel.addView(text("Nothing here is scheduled yet. Choose what you want and confirm the time.",14f,muted))
            if(StarterDrafts.eligibleRoutines(data).isNotEmpty()) panel.addView(button("Review suggested routine times") { reviewStarterRoutineTimes() })
            drafts.forEach { draft ->
                val label=draft.title+if(draft.dose.isBlank()) "" else " • "+draft.dose
                panel.addView(button(label,false) { taskDialog(suggested=draft.title,suggestedKind=draft.kind,starter=draft) })
                panel.addView(button("Remove suggestion",false) {
                    AlertDialog.Builder(this).setTitle("Remove this suggestion?")
                        .setNegativeButton("Keep",null).setPositiveButton("Remove") { _,_ ->
                            if(persist { StarterDrafts.remove(it,draft.id) }) render()
                        }.show()
                }.apply { contentDescription="Remove suggestion: "+draft.title })
            }
        }
        val routine=card()
        routine.addView(text("Daily routine",19f,ink,true))
        routine.addView(text("A meal, brushing your teeth, rest, or anything that helps you care for yourself.",14f,muted))
        routine.addView(button("Add routine") { taskDialog() })
        val medication=card()
        medication.addView(text("Medication reminder",19f,ink,true))
        medication.addView(text("I'll help you remember the medication schedule you and your care team agreed on.",14f,muted))
        medication.addView(button("Add medication") { taskDialog(suggestedKind=TaskKind.MEDICATION) })
        val check=card()
        check.addView(text("Mood check-in",19f,ink,true))
        check.addView(text("A little time to ask yourself how you're really doing.",14f,muted))
        check.addView(button("Add check-in") { taskDialog(suggested="Mood check-in",suggestedKind=TaskKind.CHECK_IN) })
        content.addView(button("Choose an example",false) { examples() })
        content.addView(button("Back to Today",false) { openTab("Today") })
    }
    private fun reviewStarterRoutineTimes() {
        val drafts=StarterDrafts.eligibleRoutines(data)
        if(drafts.isEmpty())return
        val layout=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10)) }
        layout.addView(text("Pick what fits your day. You can change any time later. Medication reminders need their own review.",15f,muted))
        val checks=linkedMapOf<String,CheckBox>()
        layout.addView(button("Select all routine suggestions",false) { checks.values.forEach { it.isChecked=true } })
        layout.addView(button("Clear selection",false) { checks.values.forEach { it.isChecked=false } })
        drafts.forEach { d ->
            val check=CheckBox(this).apply { text=d.title+" • "+localTime(d.hour!!,d.minute!!)+" • "+daysLabel(d.days);setTextColor(ink);minHeight=dp(48) }
            checks[d.id]=check;layout.addView(check)
        }
        val dialog=AlertDialog.Builder(this).setTitle("Make a starter routine")
            .setView(ScrollView(this).apply { addView(layout) }).setNegativeButton("Cancel",null).setPositiveButton("Add selected",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected=checks.filterValues { it.isChecked }.keys
                if(selected.isEmpty()) { Toast.makeText(this,"Choose at least one routine first.",Toast.LENGTH_SHORT).show();return@setOnClickListener }
                var added=emptyList<DailyTask>()
                if(persist { added=StarterDrafts.activateRoutines(it,selected) }) {
                    val failed=added.count { t -> runCatching { Reminders.schedule(this,t) }.isFailure }
                    dialog.dismiss()
                    Toast.makeText(this,if(failed>0) "Saved. Open reminder settings to retry setup." else "Added ${added.size} to your day.",Toast.LENGTH_LONG).show()
                    openTab("Today")
                }
            }
        }
        dialog.show()
    }
    private fun daysLabel(days:Set<DayOfWeek>):String =
        if(days==DailyTask.ALL_DAYS) "Every day" else days.sortedBy { it.value }.joinToString(", ") {
            it.getDisplayName(java.time.format.TextStyle.SHORT,resources.configuration.locales[0])
        }
    private fun scheduleList() {
        val tasks=PrivateStore.tasks(data).sortedWith(compareBy({it.hour},{it.minute}))
        AlertDialog.Builder(this).setTitle("My schedule")
            .setItems(tasks.map { it.title+" • "+localTime(it.hour,it.minute)+" • "+daysLabel(it.days) }.toTypedArray()){_,i->manageTask(tasks[i])}
            .setNegativeButton("Close",null).show()
    }
    private fun manageTask(t:DailyTask) {
        val options=mutableListOf("Edit schedule","Support check-in reminder")
        if(t.kind!=TaskKind.CHECK_IN) options.add("NFC tag")
        options.add("Remove future reminders")
        ChoiceSheet.show(this, AlertDialog.Builder(this).setTitle(t.title).setItems(options.toTypedArray()) { _,which ->
            when(options[which]) {
                "Edit schedule" -> taskDialog(t)
                "Support check-in reminder" -> accountabilityDialog(t)
                "NFC tag" -> nfcSettings(t)
                else -> AlertDialog.Builder(this).setMessage("Remove future reminders? History stays on this device.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove") { _,_ ->
                        if(persist { copy -> PrivateStore.putTasks(copy,PrivateStore.tasks(copy).filterNot { x -> x.id==t.id });Accountability.write(copy,t.id,null);NfcBindings.remove(copy,t.id);FocusMode.select(copy,t.id,false);MedicationDetails.remove(copy,t.id) }) { Reminders.cancel(this,t); render() }
                    }.show()
            }
        }.setNegativeButton("Cancel",null))
    }
    private fun nfcSettings(task:DailyTask) {
        val paired=NfcBindings.read(data,task.id)!=null
        val builder=AlertDialog.Builder(this).setTitle("NFC tag")
            .setMessage((if(paired) "A tag is paired with this task. You can replace or remove it." else "Pair a tag near where you do this task.")+
                "\n\nTags are a convenience, not proof that a task or medication was completed. You still record your own response.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton(if(paired) "Replace tag" else "Pair tag") { _,_ ->
                nfcScanner.scan("Pair NFC tag","Hold the phone near your chosen tag. Anchor reads only its identifier.",{ true }) { fingerprint ->
                    AlertDialog.Builder(this).setTitle("Pair this tag?")
                        .setMessage("Use the scanned tag with this task? Your existing responses will not change.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Pair") { _,_ ->
                            if(persist { NfcBindings.bind(it,task.id,fingerprint) }) { render();Toast.makeText(this,"Tag paired",Toast.LENGTH_SHORT).show() }
                        }.show()
                }
            }
        if(paired) builder.setNeutralButton("Remove tag"){_,_->
            if(persist { NfcBindings.remove(it,task.id) }) render()
        }
        builder.show()
    }
    private fun scanTask(task:DailyTask,day:LocalDate) {
        nfcScanner.scan("Scan your NFC tag","Hold the phone near the tag paired with this task. Nothing is recorded by scanning alone.",
            { fingerprint -> NfcBindings.matches(data,task.id,fingerprint) }) { fingerprint ->
            if(NfcBindings.canAssist(data,task,day,LocalDate.now(),fingerprint)) respond(task,day,fingerprint)
            else { Toast.makeText(this,"This task has changed. Open today's schedule and try again.",Toast.LENGTH_LONG).show();render() }
        }
    }
    private fun refreshSupportReminders() {
        try { Reminders.rebuild(this) }
        catch (_:Exception) { Toast.makeText(this,"Saved, but reminder setup failed. Reopen Anchor to retry.",Toast.LENGTH_LONG).show() }
    }
    private fun accountabilityDialog(task:DailyTask) {
        val existing=Accountability.read(data,task.id)
        val people=SupportPeople.read(data).filter { it.phone.isNotBlank() && SupportPeople.validPhone(it.phone) }
        val body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(10),dp(20),dp(10)) }
        body.addView(text("If you haven't checked in yet, would it help to reach out to someone you trust?",15f,ink))
        body.addView(text("You're in charge of the message. Nothing is sent without you.",14f,muted))
        if(people.isEmpty()) {
            body.addView(text("Add a support person with a phone number first.",15f,ink,true))
            val b=AlertDialog.Builder(this).setTitle("Support check-in reminder").setView(body)
                .setNegativeButton("Cancel",null).setPositiveButton("Support people") { _,_ -> supportSituation=null;openTab("Support people") }
            if(existing!=null) b.setNeutralButton("Turn off") { _,_ -> if(persist { Accountability.write(it,task.id,null) }) { refreshSupportReminders();render() } }
            b.show();return
        }
        body.addView(text("Who should I reach out to?",16f,ink,true))
        val personSpinner=Spinner(this)
        personSpinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,people.map { it.name+" — "+it.phone })
        personSpinner.setSelection(people.indexOfFirst { it.id==existing?.personId }.coerceAtLeast(0))
        body.addView(personSpinner)
        body.addView(text("Wait after the scheduled time",16f,ink,true))
        val delays=listOf(30,60,120)
        val delaySpinner=Spinner(this)
        delaySpinner.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,delays.map { "$it minutes" })
        delaySpinner.setSelection(delays.indexOf(existing?.minutes).coerceAtLeast(0));body.addView(delaySpinner)
        body.addView(text("I'll only nudge you that day if you haven't answered yet. Any answer stops this nudge.",14f,muted))
        val builder=AlertDialog.Builder(this).setTitle("Support check-in reminder").setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("Cancel",null).setPositiveButton("Enable",null)
        if(existing!=null) builder.setNeutralButton("Turn off") { _,_ ->
            if(persist { Accountability.write(it,task.id,null) }) { refreshSupportReminders();render() }
        }
        val dialog=builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val person=people[personSpinner.selectedItemPosition]
                val minutes=delays[delaySpinner.selectedItemPosition]
                if(task.hour*60+task.minute+minutes>=24*60) {
                    Toast.makeText(this,"Choose a shorter delay or an earlier task time to stay within the day.",Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if(persist { Accountability.write(it,task.id,AccountabilityRule(person.id,minutes)) }) {
                    refreshSupportReminders();dialog.dismiss();render()
                }
            }
        };dialog.show()
    }
    private fun openReminderSetting(intent:Intent) {
        try { startActivity(intent) }
        catch (_:Exception) {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName"))) }
            catch (_:Exception) { Toast.makeText(this,"Open Android Settings and find Eden Anchor manually.",Toast.LENGTH_LONG).show() }
        }
    }
    private fun reminderSettings() {
        section("Reminder settings","Let's make sure your reminders can reach you.")
        restoreReminderNotice()
        val allowed=Reminders.notificationsAvailable(this)
        val exact=Reminders.exactAvailable(this)
        val manager=getSystemService(NotificationManager::class.java)
        val channel=manager.getNotificationChannel(Reminders.CHANNEL)
        val settings=card()
        settings.addView(text(if(allowed) "Notifications enabled" else "Notifications off",18f,ink,true))
        settings.addView(text(if(allowed) "Your phone allows reminders." else "Let's turn reminders on so your phone can give you a nudge.",14f,muted))
        if (!allowed) settings.addView(button("Enable notifications") {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),1)
            else openReminderSetting(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
        })
        val timing=card()
        timing.addView(text(if(exact) "Precise alarms available" else "Precise alarms unavailable",18f,ink,true))
        timing.addView(text(if(exact) "Your phone allows reminders at the chosen time. They can still be delayed." else "Your reminders might arrive late. If your phone offers precise alarms, turn them on.",14f,muted))
        if(!exact && Build.VERSION.SDK_INT>=31) timing.addView(button("Allow precise alarms") {
            openReminderSetting(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,android.net.Uri.parse("package:$packageName")))
        })
        val alert=card()
        alert.addView(text("Sound and vibration",18f,ink,true))
        val sound=when { channel==null -> "Unknown"; channel.sound==null || channel.importance<NotificationManager.IMPORTANCE_DEFAULT -> "Silent"; else -> "Configured" }
        val vibration=if(channel==null) "Unknown" else if(channel.shouldVibrate()) "Configured" else "Off"
        alert.addView(text("Sound: $sound",15f,ink))
        alert.addView(text("Vibration: $vibration",15f,ink))
        alert.addView(text("These settings don't guarantee you'll hear or feel a reminder. Let's test it. Silent mode, volume and Do Not Disturb can still get in the way.",14f,muted))
        alert.addView(button("Open reminder sound settings",false) {
            openReminderSetting(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,packageName).putExtra(Settings.EXTRA_CHANNEL_ID,Reminders.CHANNEL))
        })
        val test=card()
        test.addView(text("Test on this phone",18f,ink,true))
        val receipt=ReminderTestReceipt.read(this)
        if(receipt==null) test.addView(text("No test scheduled yet.",14f,muted))
        else {
            val state=when(receipt.state) {
                ReminderTestReceipt.State.WAITING -> "Waiting for your phone"
                ReminderTestReceipt.State.POST_REQUESTED -> "Test alert requested"
                ReminderTestReceipt.State.BLOCKED -> "Test blocked by notification settings"
                ReminderTestReceipt.State.ERROR -> "The test didn't work"
            }
            test.addView(text(state,16f,if(receipt.state==ReminderTestReceipt.State.BLOCKED || receipt.state==ReminderTestReceipt.State.ERROR) warningInk else accent,true))
            test.addView(text("Scheduled for: "+readableTime(Instant.ofEpochMilli(receipt.dueAt).toString()),13f,muted))
            if(receipt.resultAt>0) test.addView(text("Result: "+readableTime(Instant.ofEpochMilli(receipt.resultAt).toString()),13f,muted))
            val explanation=when(receipt.state) {
                ReminderTestReceipt.State.WAITING -> "Your phone hasn't reported a result yet. Give it a little time; reminders can be delayed."
                ReminderTestReceipt.State.POST_REQUESTED -> "I asked your phone to show the test. Did you actually see, hear or feel it?"
                ReminderTestReceipt.State.BLOCKED -> "Your phone blocked the reminder. Check your notification and sound settings, then let's try again."
                ReminderTestReceipt.State.ERROR -> "Try again after checking reminder settings."
            }
            test.addView(text(explanation,14f,muted))
            if(receipt.state==ReminderTestReceipt.State.WAITING) test.addView(button("Check test result",false) { render() })
        }
        if(getSystemService(PowerManager::class.java).isPowerSaveMode) test.addView(text("Battery Saver is on. Your phone may delay background work.",14f,muted))
        test.addView(button("Test a reminder") {
            try {
                if(Reminders.scheduleTest(this)) {
                    render()
                    AlertDialog.Builder(this).setTitle("Test reminder scheduled")
                        .setMessage("Go ahead and lock your phone. I'll try to remind you in about 15 seconds, though your phone might take longer. Did you see, hear or feel it? Come back to check the result. This won't change any of your records.")
                        .setPositiveButton("OK",null).show()
                } else Toast.makeText(this,"Enable notifications first.",Toast.LENGTH_LONG).show()
            } catch (_: Exception) { render();Toast.makeText(this,"Couldn't schedule the test. Check your phone settings.",Toast.LENGTH_LONG).show() }
        })
        if(!NotebookBackupRestore.remindersPaused(data))test.addView(button("Refresh scheduled reminders",false) {
            try {
                Reminders.rebuild(this)
                Toast.makeText(this,"Reminder schedule refreshed. Test delivery separately.",Toast.LENGTH_LONG).show()
            } catch (_:Exception) { Toast.makeText(this,"Could not refresh every reminder. Check phone settings and try again.",Toast.LENGTH_LONG).show() }
            render()
        })
        test.addView(text("If reminders aren't reaching you, please keep a backup, especially for medication. Your phone may not deliver every alert.",14f,muted))
        content.addView(button("Back to "+remindersReturn,false) { openTab(remindersReturn) })
    }
    private fun taskDialog(existing: DailyTask? = null, suggested: String = "", suggestedHour: Int = 8, suggestedKind:TaskKind=TaskKind.ROUTINE, starter:StarterTask?=null) {
        val layout = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        val kind=existing?.kind ?: suggestedKind
        val name = edit(when(kind) { TaskKind.MEDICATION -> "Medication name or reminder label"; TaskKind.CHECK_IN -> "e.g. Evening check-in"; else -> "e.g. Brush teeth" },existing?.title ?: suggested)
        var hour=existing?.hour?:starter?.hour?:suggestedHour
        var minute=existing?.minute?:starter?.minute?:0
        var timeChosen=starter==null && (kind!=TaskKind.MEDICATION || existing!=null)
        val clock=button(if(timeChosen) localTime(hour,minute) else if(kind==TaskKind.MEDICATION) "Choose the prescribed time" else if(starter?.hour!=null) "Confirm "+localTime(hour,minute) else "Choose a time",false) {}
        val details=existing?.let { MedicationDetails.read(data,it.id) } ?: starter?.let { MedicationInformation(it.dose,it.directions) } ?: MedicationInformation()
        val dose=edit("e.g. exactly as on the prescription label",details.dose)
        val directions=edit("Optional: instructions from your care team",details.directions,multiline=true)
        clock.setOnClickListener {
            TimePickerDialog(this,{ _,h,m -> hour=h;minute=m;timeChosen=true;clock.text=localTime(h,m) },hour,minute,android.text.format.DateFormat.is24HourFormat(this)).show()
        }
        val follow=CheckBox(this).apply { text="Follow-up reminders"; isChecked=existing?.followUps?:false;setTextColor(ink);minHeight=dp(48) }
        layout.addView(text(kindLabel(kind),14f,accent,true))
        layout.addView(text("Name",15f,ink,true));layout.addView(name)
        if(kind==TaskKind.MEDICATION) {
            layout.addView(text("Prescribed dose (optional)",15f,ink,true));layout.addView(dose)
            layout.addView(text("Instructions (optional)",15f,ink,true));layout.addView(directions)
            layout.addView(text("Copy the instructions from your prescription or care team. Anchor does not choose doses or tell you what to do about a missed dose.",14f,muted))
        }
        layout.addView(text(if(kind==TaskKind.MEDICATION) "Daily time" else "Time",15f,ink,true));layout.addView(clock)
        var selectedDays=existing?.days ?: starter?.days ?: DailyTask.ALL_DAYS
        if(kind!=TaskKind.MEDICATION) {
            layout.addView(text("Repeat on",15f,ink,true))
            val dayButton=button(daysLabel(selectedDays),false){}
            dayButton.setOnClickListener {
                val weekdays=DayOfWeek.entries
                val chosen=weekdays.map { it in selectedDays }.toBooleanArray()
                val picker=AlertDialog.Builder(this).setTitle("Which days?")
                    .setMultiChoiceItems(weekdays.map { it.getDisplayName(java.time.format.TextStyle.FULL,resources.configuration.locales[0]) }.toTypedArray(),
                        chosen){_,index,checked->chosen[index]=checked}
                    .setNegativeButton("Cancel",null).setPositiveButton("Done",null).create()
                picker.setOnShowListener {
                    picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val next=weekdays.filterIndexed { index,_->chosen[index] }.toSet()
                        if(next.isEmpty())Toast.makeText(this,"Choose at least one day.",Toast.LENGTH_SHORT).show()
                        else {selectedDays=next;dayButton.text=daysLabel(next);picker.dismiss()}
                    }
                };picker.show()
            }
            layout.addView(dayButton)
        }
        layout.addView(text(if(kind==TaskKind.MEDICATION) "Use the time from your care plan." else "Tap the time to change it.",14f,muted))
        layout.addView(follow)
        layout.addView(text("If you haven't answered, I'll remind you again after 15 and 30 minutes.",14f,muted))
        val dialog=AlertDialog.Builder(this).setTitle(if(existing==null)"Add to your schedule" else "Edit schedule")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title=name.text.toString().trim()
            if(title.isBlank() || title.length>120) { name.error="Enter a name (1–120 characters)"; return@setOnClickListener }
            if(!timeChosen) {Toast.makeText(this,if(kind==TaskKind.MEDICATION) "Choose the time agreed with your care team." else "Choose the time you want.",Toast.LENGTH_LONG).show();return@setOnClickListener}
            val info=MedicationInformation(dose.text.toString().trim(),directions.text.toString().trim())
            if(kind==TaskKind.MEDICATION && !MedicationDetails.valid(info)) {Toast.makeText(this,"Keep dose and instructions short (80 and 500 characters).",Toast.LENGTH_LONG).show();return@setOnClickListener}
            val t=DailyTask(existing?.id?:UUID.randomUUID().toString(),title,hour,minute,kind,follow.isChecked,selectedDays)
            if(persist { copy ->
                PrivateStore.putTasks(copy,PrivateStore.tasks(copy).filterNot{x->x.id==t.id}+t)
                if(kind==TaskKind.MEDICATION) MedicationDetails.write(copy,t.id,info)
                if(starter!=null) StarterDrafts.remove(copy,starter.id)
            }) {
                try { Reminders.schedule(this,t) } catch (_: Exception) { Toast.makeText(this,"Saved, but reminder setup failed. Reopen Anchor to retry.",Toast.LENGTH_LONG).show() }
                dialog.dismiss();openTab("Today")
            }
        } };dialog.show()
    }
    private fun examples() {
        val suggestions=listOf(
            Triple("Morning check-in",8,TaskKind.CHECK_IN),Triple("Brush teeth",8,TaskKind.ROUTINE),Triple("Drink water",9,TaskKind.ROUTINE),Triple("Lunch",12,TaskKind.ROUTINE),
            Triple("Afternoon check-in",15,TaskKind.CHECK_IN),Triple("Evening reflection",20,TaskKind.CHECK_IN),Triple("Journal",20,TaskKind.ROUTINE),Triple("Prepare for tomorrow",21,TaskKind.ROUTINE)
        )
        AlertDialog.Builder(this).setTitle("Choose an example")
            .setItems(suggestions.map{it.first}.toTypedArray()){_,index->
                val example=suggestions[index];taskDialog(suggested=example.first,suggestedHour=example.second,suggestedKind=example.third)
            }.setNegativeButton("Cancel",null).show()
    }
    private fun settingsMenu() {
        section("Settings")
        val everyday=card()
        everyday.addView(text("Make it yours",18f,ink,true))
        everyday.addView(rowLink("Reminder settings") { openTab("Reminders") })
        everyday.addView(rowLink("My profile & preferences") { openTab("Personal preferences") })
        everyday.addView(rowLink("Phone time & balance") { openTab("Balance settings") })
        val notebook=card()
        notebook.addView(text("Your notebook",18f,ink,true))
        notebook.addView(rowLink("Keep a copy of my notebook") { chooseNotebookBackup() })
        notebook.addView(rowLink("Bring back my notebook") { chooseNotebookRestore() })
        val profile=card()
        profile.addView(text("Starter profiles",18f,ink,true))
        profile.addView(rowLink("Import a starter profile") { chooseStarterProfile() })
        profile.addView(rowLink("Export my profile") { chooseStarterExport() })
        profile.addView(rowLink("Reset starter setup") { resetStarterProfile() })
        profile.addView(text("Only available before you start recording. This does not reset the whole app.",14f,muted))
        val privacy=card()
        privacy.addView(text("Privacy",18f,ink,true))
        privacy.addView(Switch(this).apply {
            text="Allow screenshots";setTextColor(ink);textSize=16f;minHeight=dp(48)
            isChecked=ScreenPrivacy.allows(this@MainActivity)
            setOnCheckedChangeListener { _,allowed ->
                ScreenPrivacy.setAllowed(this@MainActivity,allowed)
                ScreenPrivacy.apply(this@MainActivity)
            }
        })
        privacy.addView(text("Turn this off if you want to keep your notebook out of screenshots and screen recordings.",14f,muted))
        val help=card()
        help.addView(text("Help and updates",18f,ink,true))
        help.addView(rowLink("Help & setup") { openTab("Help") })
        help.addView(rowLink("A little guide to Anchor") { showGuide() })
        help.addView(rowLink("Updates") { showUpdateDetails=false;openTab("About") })
        content.addView(rowLink("Back to my notebook") { openTab(settingsReturn) })
    }
    private fun chooseNotebookBackup() {
        if(!ready || exportingNotebook)return
        AlertDialog.Builder(this).setTitle("Keep a copy of your notebook")
            .setMessage("Save a private, password-protected copy of your notes, routines, check-ins, plans and saved photos. Unfinished journal drafts, phone permissions and automatic support alerts are not included. Choose a place you trust. Keep the recovery phrase somewhere safe; there is no way to recover it if you forget it. Keep the original notebook until you have checked that your copy restores correctly.")
            .setNegativeButton("Not now",null)
            .setPositiveButton("Choose where to save") { _,_ ->
                try {
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type="application/octet-stream";addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_TITLE,NotebookBackupExport.FILE_NAME)
                    },saveNotebookRequest)
                } catch (_:Exception) { Toast.makeText(this,"Couldn't open a place to save your copy.",Toast.LENGTH_LONG).show() }
            }.show()
    }
    private fun notebookBackupPhrase(destination:android.net.Uri) {
        if(destination.scheme!="content" || !ready || exportingNotebook)return
        val wrap=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        wrap.addView(text("Choose at least 16 characters using ordinary English letters, numbers, spaces or punctuation. Use a phrase you can keep somewhere safe. Cancelling here may leave an empty file.",15f,ink))
        fun field(hint:String)=edit(hint).apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters=arrayOf(android.text.InputFilter.LengthFilter(256))
        }
        val phrase=field("Recovery phrase"); val confirm=field("Type it again")
        wrap.addView(phrase);wrap.addView(confirm)
        val dialog=AlertDialog.Builder(this).setTitle("Protect your copy")
            .setView(ScrollView(this).apply { addView(wrap) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save private copy",null).create()
        dialog.setOnDismissListener { phrase.text.clear();confirm.text.clear() }
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            fun copy(field:EditText):CharArray=CharArray(field.text.length).also { field.text.getChars(0,it.size,it,0) }
            val first=copy(phrase);val second=copy(confirm)
            val valid=NotebookBackupExport.valid(first) && first.contentEquals(second)
            second.fill('\u0000')
            if(!valid) {
                first.fill('\u0000')
                confirm.error="Use the same recovery phrase in both boxes (16–256 ordinary characters)."
                return@setOnClickListener
            }
            // persist() replaces the previous object and never mutates it in place.
            // Hold the exact record revision selected here, without copying large photos on the UI thread.
            val snapshot=data
            exportingNotebook=true
            dialog.dismiss()
            Toast.makeText(this,"Protecting your notebook…",Toast.LENGTH_SHORT).show()
            Thread({
                val saved=runCatching {
                    NotebookBackupExport.write(snapshot,first) {
                        contentResolver.openOutputStream(destination,"wt") ?: error("No destination")
                    }
                }.isSuccess
                runOnUiThread {
                    exportingNotebook=false
                    if(!isFinishing && !isDestroyed) AlertDialog.Builder(this)
                        .setTitle(if(saved) "Your private copy is saved" else "Couldn't save your copy")
                        .setMessage(if(saved) "Keep the recovery phrase safe and keep using your original notebook. This copy hasn't been restored or checked on another device." else "Your notebook is unchanged. The selected file may be empty or incomplete. Try again in a different location.")
                        .setPositiveButton("OK",null).show()
                }
            },"anchor-notebook-export").start()
        }
    }
    private fun chooseNotebookRestore() {
        if(!ready || restoringNotebook || exportingNotebook)return
        val unfinished=runCatching { journalDraftStore.read() }
        if(unfinished.isFailure||unfinished.getOrNull()!=null) {
            AlertDialog.Builder(this).setTitle("Keep your unfinished page safe")
                .setMessage("Finish or discard your unfinished page in My notebooks before bringing back a backup.")
                .setPositiveButton("Okay",null).show();return
        }
        if(!NotebookBackupRestore.canRestore(data)) {
            AlertDialog.Builder(this).setTitle("Your notebook already has something in it")
                .setMessage("To keep your current notes safe, a backup can only be restored into an empty notebook. Nothing has been changed. Keep your current notebook.")
                .setPositiveButton("OK",null).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Bring back your notebook")
            .setMessage("Choose your encrypted Anchor copy and enter its recovery phrase. You'll see what's in it before you decide. Your reminders will stay paused until you've checked your schedule. Phone permissions, automatic support alerts and other device settings need to be set up again.")
            .setNegativeButton("Not now",null)
            .setPositiveButton("Choose copy") { _,_ ->
                try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type="*/*";addCategory(Intent.CATEGORY_OPENABLE)
                },restoreNotebookRequest) }
                catch (_:Exception) { Toast.makeText(this,"Couldn't open your files.",Toast.LENGTH_LONG).show() }
            }.show()
    }
    private fun readNotebookPhrase(source:android.net.Uri) {
        if(source.scheme!="content" || !ready || restoringNotebook || !NotebookBackupRestore.canRestore(data))return
        val wrap=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        wrap.addView(text("Enter the recovery phrase you chose when saving this copy.",15f,ink))
        val field=edit("Recovery phrase").apply {
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters=arrayOf(android.text.InputFilter.LengthFilter(256))
        }
        wrap.addView(field)
        val dialog=AlertDialog.Builder(this).setTitle("Open your private copy")
            .setView(wrap).setNegativeButton("Cancel",null).setPositiveButton("Open",null).create()
        dialog.setOnDismissListener { field.text.clear() }
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val phrase=CharArray(field.text.length).also { field.text.getChars(0,it.size,it,0) }
            if(!NotebookBackupExport.valid(phrase)) {
                phrase.fill('\u0000');field.error="Enter your recovery phrase (16–256 characters).";return@setOnClickListener
            }
            restoringNotebook=true
            dialog.dismiss()
            Toast.makeText(this,"Opening your private copy…",Toast.LENGTH_SHORT).show()
            Thread({
                val opened=runCatching { NotebookBackupRestore.open(phrase) {
                    contentResolver.openInputStream(source) ?: error("No source")
                } }.getOrNull()
                runOnUiThread {
                    restoringNotebook=false
                    if(!isFinishing && !isDestroyed && ready) {
                        if(opened==null) AlertDialog.Builder(this).setTitle("Couldn't open that copy")
                            .setMessage("Check the recovery phrase and make sure you chose a complete Anchor backup. Nothing in your notebook changed.")
                            .setPositiveButton("OK",null).show()
                        else reviewNotebookRestore(opened)
                    }
                }
            },"anchor-notebook-restore-read").start()
        }
    }
    private fun reviewNotebookRestore(opened:NotebookBackupRestore.Opened) {
        if(!opened.hasRecords || !NotebookBackupRestore.canRestore(data)) {
            Toast.makeText(this,"Nothing was restored. Your notebook is unchanged.",Toast.LENGTH_LONG).show();return
        }
        val summary="Scheduled tasks: ${opened.tasks} (${opened.medicationTasks} medication)\nAppointment reminders: ${opened.appointmentReminders}\nJournal entries: ${opened.journalEntries}\nCheck-ins: ${opened.checkIns}\nRecorded responses: ${opened.responses}\nSaved photos: ${opened.photos+opened.memories}\n\nYour other saved notebook records will also be brought back. Reminders will stay paused until you review them. No automatic support messages or phone permissions will be restored."
        AlertDialog.Builder(this).setTitle("Does this look like your notebook?")
            .setMessage(summary).setNegativeButton("Cancel",null)
            .setPositiveButton("Bring it back") { _,_ ->
                // Re-read immediately before committing, including changes made while the preview was open.
                val restored=runCatching {
                    val current=store.read()
                    val copy=opened.replacement(current)
                    store.write(copy)
                    data=copy
                }.isSuccess
                if(restored) {
                    finishStarterWelcome()
                    runCatching { AnchorWidget.refresh(this) }
                    openTab("Today")
                    AlertDialog.Builder(this).setTitle("Your notebook is back")
                        .setMessage(if(opened.tasks>0||opened.appointmentReminders>0) "Take a moment to check your routine, appointments and medication instructions against your current care plan. When you're ready, review and turn reminders back on. Keep using your usual reminder backup until then." else "Your saved records are back. Check that everything looks right before removing your original copy.")
                        .setPositiveButton("OK",null).show()
                } else Toast.makeText(this,"Couldn't restore. Existing records were not replaced.",Toast.LENGTH_LONG).show()
            }.show()
    }
    private fun restoreReminderNotice() {
        if(!NotebookBackupRestore.remindersPaused(data))return
        val panel=card(fill=warningFill)
        panel.addView(text("Your restored reminders are paused",18f,warningInk,true))
        panel.addView(text("Check your schedule and current medication instructions first. Keep your usual reminder backup until you've tested this phone.",14f,muted))
        if(tab!="Today")panel.addView(button("Look at my schedule",false){openTab("Today")})
        panel.addView(button("I've checked my schedule",false) {
            AlertDialog.Builder(this).setTitle("Ready to turn your reminders on?")
                .setMessage("Only continue once the times in your schedule match what you need today. This starts local routine and appointment alerts, not automatic support messages.")
                .setNegativeButton("Not yet",null)
                .setPositiveButton("Turn reminders on") { _,_ ->
                    if(persist { it.remove(NotebookBackupRestore.REVIEW_KEY) }) {
                        val scheduled=runCatching { Reminders.rebuild(this) }.isSuccess
                        Toast.makeText(this,if(scheduled) "Your reminders are ready to test." else "Couldn't schedule every reminder. Check settings and try again.",Toast.LENGTH_LONG).show()
                        render()
                    }
                }.show()
        })
    }
    private fun resetStarterProfile() {
        val pending=runCatching { journalDraftStore.read() }
        if(pending.isFailure||pending.getOrNull()!=null) {
            AlertDialog.Builder(this).setTitle("Keep your unfinished page safe")
                .setMessage("Finish or discard your unfinished page in My notebooks before resetting the profile.")
                .setPositiveButton("Okay",null).show();return
        }
        if(!StarterReset.canReset(data)) {
            AlertDialog.Builder(this).setTitle("Keep your notebook safe")
                .setMessage("You've started using this notebook. Resetting a starter profile is only available before you add active reminders, appointments, photos or recorded entries. Your records are safe. You can edit or remove individual suggestions instead.")
                .setPositiveButton("Okay",null).show()
            return
        }
        if(!StarterReset.hasSetup(data)) {
            Toast.makeText(this,"There's no starter profile to reset.",Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Start over with your profile?")
            .setMessage("This will remove your name, support and safety plan, personal anchors, resources, custom notebooks, writing ideas and unscheduled task suggestions from this phone. It includes anything you've edited or added in those sections. There is no undo. Your phone settings stay the same. Keep your original starter file if you want to import it again.")
            .setNegativeButton("Keep my setup",null)
            .setPositiveButton("Reset starter profile") { _,_ ->
                if(persist { StarterReset.reset(it) }) {
                    customNotebookFilter=null;notebookFilter=null;supportSituation=null
                    Toast.makeText(this,"Starter profile reset. You can import another file.",Toast.LENGTH_LONG).show()
                    render()
                }
            }.show()
    }
    private fun chooseStarterExport() {
        if(!ready || pendingStarterExport!=null)return
        val wrap=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        wrap.addView(text("Save your setup for another phone. This file is not password-protected and may contain private text. For your full history and a protected backup, use Keep a copy of my notebook.",15f,ink))
        val labels=linkedMapOf(
            StarterSection.NAME to "My name",StarterSection.PLAN to "My personal plan",
            StarterSection.PEOPLE to "Support people (no phone numbers)",
            StarterSection.ANCHORS to "My anchors",
            StarterSection.TASKS to "Routines and medication suggestions",
            StarterSection.RESOURCES to "Resources",StarterSection.JOURNAL to "Notebooks, reference pages and writing ideas")
        val checks=linkedMapOf<StarterSection,CheckBox>()
        wrap.addView(button("Select all",false){checks.values.forEach { it.isChecked=true }})
        labels.forEach { (section,label) ->
            val check=CheckBox(this).apply {text=label;minHeight=dp(48);setTextColor(ink)}
            checks[section]=check;wrap.addView(check)
        }
        wrap.addView(text("Recorded journal entries, check-in history, phone permissions and friend connections are not included.",14f,muted))
        val dialog=AlertDialog.Builder(this).setTitle("Export my profile")
            .setView(ScrollView(this).apply {addView(wrap)})
            .setNegativeButton("Cancel",null).setPositiveButton("Choose where to save",null).create()
        dialog.setOnShowListener {
            val save=dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            fun refresh(){save.isEnabled=checks.values.any { it.isChecked }}
            checks.values.forEach { it.setOnCheckedChangeListener { _,_->refresh() } };refresh()
            save.setOnClickListener {
                val bytes=runCatching { StarterProfileExport.build(data,checks.filterValues { it.isChecked }.keys) }.getOrNull()
                if(bytes==null) {
                    Toast.makeText(this,"This selection is empty, too large or contains conflicting items. Try fewer sections or keep a notebook backup.",Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                pendingStarterExport=bytes
                try {
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type="application/json";addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_TITLE,StarterProfileExport.FILE_NAME)
                    },saveStarterProfileRequest)
                    dialog.dismiss()
                } catch (_:Exception) {
                    pendingStarterExport=null
                    Toast.makeText(this,"Couldn't open a place to save your profile.",Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }
    private fun chooseStarterProfile() {
        AlertDialog.Builder(this).setTitle("Make this notebook yours")
            .setMessage("A starter file can suggest a name, safety notes, support people, personal anchors, resources, journal prompts and routine or medication drafts. Review everything before adding it. It won't overwrite your existing notes, start reminders or contact anyone.")
            .setNegativeButton("Not now",null)
            .setNeutralButton("Get instructions") { _,_ -> showStarterInstructions() }
            .setPositiveButton("Choose file") { _,_ ->
                try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type="*/*";addCategory(Intent.CATEGORY_OPENABLE)
                },starterProfileRequest) } catch (_:Exception) {
                    Toast.makeText(this,"Couldn't open files.",Toast.LENGTH_LONG).show()
                }
            }.show()
    }
    private fun showStarterInstructions() {
        AlertDialog.Builder(this).setTitle("A little help making your profile")
            .setMessage("Take these instructions to an AI you like and talk through what you want in your notebook. You can skip anything. Nothing from your records is included. When you have your starter file, come back here and choose it.")
            .setNegativeButton("Back",null)
            .setNeutralButton("Save instructions") { _,_ ->
                try {
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type="text/plain";addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_TITLE,StarterGuide.NAME)
                    },saveStarterGuideRequest)
                } catch (_:Exception) { Toast.makeText(this,"Couldn't open a place to save the instructions.",Toast.LENGTH_LONG).show() }
            }
            .setPositiveButton("Copy instructions") { _,_ ->
                try {
                    val clipboard=getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Eden Anchor starter instructions",StarterGuide.text(this)))
                    Toast.makeText(this,"Copied. Paste into your AI when you're ready.",Toast.LENGTH_LONG).show()
                } catch (_:Exception) { Toast.makeText(this,"Couldn't copy. Try saving the instructions.",Toast.LENGTH_LONG).show() }
            }.show()
    }
    private fun readStarterProfile(uri:android.net.Uri) {
        if(uri.scheme!="content")return
        Thread({
            val profile=runCatching {
                contentResolver.openInputStream(uri)?.use { StarterProfiles.read(it) } ?: error("No file")
            }.getOrNull()
            runOnUiThread {
                if(!isFinishing && !isDestroyed && ready) {
                    if(profile==null) Toast.makeText(this,"That isn't a supported starter file. Nothing was added.",Toast.LENGTH_LONG).show()
                    else reviewStarterProfile(profile)
                }
            }
        },"anchor-starter-read").start()
    }
    private fun reviewStarterProfile(profile:StarterProfile) {
        val wrap=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        wrap.addView(text("Only add what feels right for you. Existing entries stay as they are. These are suggestions, not a diagnosis or medication order.",15f,ink))
        val selected=mutableMapOf<StarterSection,CheckBox>()
        fun group(section:StarterSection,label:String,body:String) {
            if(body.isBlank())return
            val toggle=CheckBox(this).apply {text=label;isChecked=true;setTextColor(ink);minHeight=dp(48)}
            selected[section]=toggle;wrap.addView(toggle);wrap.addView(text(body,14f,muted))
        }
        group(StarterSection.NAME,"Name",profile.name)
        group(StarterSection.PLAN,"Safety plan",profile.plan.entries.joinToString("\n\n") { it.key.label+": "+it.value })
        group(StarterSection.PEOPLE,"Support people (no phone numbers or sharing)",profile.people.joinToString("\n\n") { listOf(it.name+" — "+it.relationship,it.situations.joinToString { s -> s.label },it.strengths,it.boundaries,it.availability).filter { v -> v.isNotBlank() }.joinToString("\n") })
        group(StarterSection.ANCHORS,"Personal anchors",profile.anchors.joinToString("\n\n") { it.title+": "+it.body })
        group(StarterSection.TASKS,"Unscheduled draft reminders",profile.tasks.joinToString("\n\n") { d ->
            listOf(d.title,kindLabel(d.kind),d.dose,d.directions,if(d.hour!=null && d.minute!=null) "Suggested: "+localTime(d.hour,d.minute)+" • "+daysLabel(d.days) else "").filter { it.isNotBlank() }.joinToString(" • ")
        })
        group(StarterSection.RESOURCES,"Resources",profile.resources.joinToString("\n\n") { listOf(it.title,it.url,it.note).filter { v -> v.isNotBlank() }.joinToString("\n") })
        group(StarterSection.JOURNAL,"Notebooks, reference pages and writing ideas",(profile.notebooks.map { "Notebook: "+it.name }+profile.prompts.map { (if(it.reference)"Reference: " else "Writing idea: ")+it.title+": "+it.prompt }).joinToString("\n\n"))
        wrap.addView(text("Nothing is scheduled until you choose a time. Confirm prescriptions with your care team. Keep this file private; it can contain sensitive information.",14f,muted))
        val connectAfterImport=CheckBox(this).apply {
            text="Get my friend code after import";isChecked=false;minHeight=dp(48);setTextColor(ink)
        }
        if(showStarterWelcome())wrap.addView(connectAfterImport)
        val dialog=AlertDialog.Builder(this).setTitle("Review starter profile")
            .setView(ScrollView(this).apply { addView(wrap) })
            .setNegativeButton("Cancel",null).setPositiveButton("Add selected",null).create()
        dialog.setOnShowListener {
            val add=dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            fun updateSelection() { add.isEnabled=selected.values.any { it.isChecked } }
            selected.values.forEach { toggle -> toggle.setOnCheckedChangeListener { _,_ -> updateSelection() } }
            updateSelection()
            add.setOnClickListener {
                val chosen=selected.filterValues { it.isChecked }.keys
                if(chosen.isEmpty()) return@setOnClickListener
                if(persist { StarterProfiles.apply(it,profile,chosen) }) {
                    finishStarterWelcome()
                    dialog.dismiss()
                    Toast.makeText(this,"Starter suggestions added where there was room. Existing entries stayed.",Toast.LENGTH_LONG).show()
                    openTab(StarterWelcome.importDestination(StarterSection.TASKS in chosen,StarterDrafts.read(data).isNotEmpty()))
                    if(connectAfterImport.isChecked)CircleInviteActivity.openForNewProfile(this)
                }
            }
        }
        if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    private fun showGuide() {
        AlertDialog.Builder(this).setTitle("A little guide to Anchor")
            .setItems(arrayOf("Read the guide","Save a copy","Share")) { _, choice ->
                when(choice) {
                    0 -> try {
                        startActivity(GuideShare.viewIntent(this,GuideShare.prepare(this)))
                    } catch (_:Exception) { Toast.makeText(this,"No PDF reader opened. You can still save or share the guide.",Toast.LENGTH_LONG).show() }
                    1 -> try {
                        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            type="application/pdf";addCategory(Intent.CATEGORY_OPENABLE)
                            putExtra(Intent.EXTRA_TITLE,GuideShare.NAME)
                        },saveGuideRequest)
                    } catch (_:Exception) { Toast.makeText(this,"Couldn't open a place to save the guide.",Toast.LENGTH_LONG).show() }
                    2 -> try {
                        startActivity(Intent.createChooser(GuideShare.intent(this,GuideShare.prepare(this)),"Share the guide"))
                    } catch (_:Exception) { Toast.makeText(this,"Couldn't open sharing.",Toast.LENGTH_LONG).show() }
                }
            }.setNegativeButton("Close",null).show()
    }
    private fun balanceSettings() {
        section("Phone time & balance","Choose whether you want to see where your phone time goes.")
        var selected=BalancePreferences.selection(data)
        val access=PhoneTime.hasAccess(this)
        val panel=card()
        panel.addView(text("Your choice",19f,ink,true))
        panel.addView(text("Anchor can show an estimate of time spent in apps you choose. It won't read messages, videos or websites. Usage stays on this phone, and nothing is collected in the background.",15f,ink))
        panel.addView(text(if(access) "Phone access allowed" else "Phone access off",14f,if(access) accent else muted,true))
        panel.addView(button("Manage phone access",false) {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            catch (_:Exception) { Toast.makeText(this,"Open Usage access in your phone settings.",Toast.LENGTH_LONG).show() }
        })
        if(!access && selected.isNotEmpty()) {
            if(persist { BalancePreferences.clear(it) }) {
                selected=emptyMap()
                panel.addView(text("Your choices were cleared because access was turned off. Choose your apps again if you want to restart.",14f,muted))
            }
        }
        if(access) {
            panel.addView(button("Choose apps") { chooseBalanceApps() })
            if(selected.isNotEmpty()) panel.addView(text("${selected.size} apps chosen",14f,muted))
        }
        if(selected.isNotEmpty()) panel.addView(button("Turn off and clear my choices",false) {
            AlertDialog.Builder(this).setTitle("Turn off My Balance?")
                .setMessage("This clears your selected apps. No routine or journal records will change. You can turn off phone access separately.")
                .setNegativeButton("Keep it",null)
                .setPositiveButton("Turn off") { _,_ -> if(persist { BalancePreferences.clear(it) }) render() }.show()
        })
        panel.addView(text("This first version reads today's completed foreground sessions only when you open My Balance. It does not keep a usage history or send alerts.",14f,muted))
        content.addView(button("Back to settings",false) { openTab("Settings") })
    }
    private fun chooseBalanceApps() {
        if(!PhoneTime.hasAccess(this)) { render();return }
        val apps=PhoneTime.apps(this)
        if(apps.isEmpty()) { Toast.makeText(this,"No apps are available to choose.",Toast.LENGTH_LONG).show();return }
        val prior=BalancePreferences.selection(data)
        val chosen=apps.map { prior.containsKey(it.id) }.toBooleanArray()
        val labels=apps.map { app ->
            if(apps.count { it.label==app.label }>1) "${app.label} (${app.id})" else app.label
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Which apps do you want to see?")
            .setMultiChoiceItems(labels,chosen) { dialog,index,value ->
                if(value && (chosen.indices.count { it!=index && chosen[it] }>=BalancePreferences.MAX_APPS)) {
                    chosen[index]=false
                    (dialog as AlertDialog).listView.setItemChecked(index,false)
                    Toast.makeText(this,"Choose up to ${BalancePreferences.MAX_APPS} apps.",Toast.LENGTH_SHORT).show()
                } else chosen[index]=value
            }.setNegativeButton("Cancel",null)
            .setPositiveButton("Save choices") { _,_ ->
                if(PhoneTime.hasAccess(this) && persist { BalancePreferences.setSelection(it,
                    apps.filterIndexed { index,_ -> chosen[index] }.map { it.id }.toSet(),System.currentTimeMillis()) }) render()
            }.show()
    }
    private fun myBalance() {
        section("My Balance","Let's see where your time went today.")
        val selected=BalancePreferences.selection(data)
        if(!PhoneTime.hasAccess(this) || selected.isEmpty()) {
            if(selected.isNotEmpty()) persist { BalancePreferences.clear(it) }
            content.addView(text("Phone time is not turned on. You can choose whether to set it up.",15f,muted))
            content.addView(button("Phone time settings",false) { openTab("Balance settings") })
            return
        }
        val now=ZonedDateTime.now()
        val panel=card()
        panel.addView(text("Time in my chosen apps",19f,ink,true))
        val results=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        results.addView(text("Looking at today's phone time…",15f,muted))
        panel.addView(results)
        Thread {
            val summary=PhoneTime.today(applicationContext,selected,now)
            val names=if(summary==null) emptyMap() else PhoneTime.apps(applicationContext).associate { it.id to it.label }
            runOnUiThread {
                if(isDestroyed || tab!="My Balance" || !results.isAttachedToWindow ||
                    BalancePreferences.selection(data)!=selected || !PhoneTime.hasAccess(this)) return@runOnUiThread
                results.removeAllViews()
                if(summary==null) results.addView(text("Phone time isn't available right now. Try again later.",15f,muted))
                else {
                    summary.entries.sortedByDescending { it.value.millis }.forEach { (app,estimate) ->
                        val minutes=estimate.millis/60000
                        val duration=when {
                            estimate.completed==0 -> "No complete sessions found"
                            minutes==0L -> "Under a minute"
                            minutes<60 -> "$minutes min"
                            else -> "${minutes/60}h ${minutes%60}m"
                        }
                        val row=flexibleRow()
                        row.addView(text(names[app]?:app,15f,ink,true),flexibleSlot())
                        row.addView(text(duration,15f,accent,true),flexibleSlot(false,true))
                        results.addView(row)
                    }
                }
            }
        }.start()
        panel.addView(text("These are estimates since your choices were saved, limited to today. Open or incomplete sessions can be missing, and app times can overlap.",13f,muted))
        val routine=card(fill=soft)
        val tasks=PrivateStore.tasks(data)
        val day=now.toLocalDate()
        val responses=data.optJSONObject("responses")
        val answered=tasks.count { responses?.has(it.key(day))==true }
        routine.addView(text("My routine today",19f,ink,true))
        routine.addView(text("$answered of ${tasks.size} answers recorded",17f,ink))
        if(tasks.size>answered) {
            routine.addView(text("You still have some things to check in on. Want to take a look?",15f,muted))
        } else routine.addView(text("Take a moment to think about how today went.",15f,muted))
        routine.addView(button("Open my routine",false) { openTab("Today") })
        content.addView(button("Phone time settings",false) { openTab("Balance settings") })
    }
    private fun guide() {
        section("Help & setup","You don't have to set everything up today. One small step is enough.")
        content.addView(button("Go to my schedule") {
            if(persist{it.put("guideSeen",true)}) openTab("Today")
        })
        content.addView(text("Get started",20f,ink,true))
        val taskCount=PrivateStore.tasks(data).size
        val people=SupportPeople.read(data).size
        val notification=Reminders.notificationsAvailable(this)
        val precise=Reminders.exactAvailable(this)
        fun setupItem(title:String,state:String,description:String,actionLabel:String,needsAttention:Boolean=false,action:()->Unit) {
            val item=card()
            item.addView(text(title,18f,ink,true))
            item.addView(text(state,14f,if(needsAttention) warningInk else accent,true))
            item.addView(text(description,14f,muted))
            item.addView(button(actionLabel,false,action))
        }
        setupItem("Your schedule",if(taskCount==0) "Nothing planned yet" else "$taskCount scheduled",
            "Start with one routine, a medication reminder or a mood check-in.",
            if(taskCount==0) "Add a task" else "Review schedule",taskCount==0) {
            if(taskCount==0) addTask() else openTab("Today")
        }
        setupItem("Reminders",when { !notification -> "Notifications off"; !precise -> "Alerts may be delayed"; else -> "Notifications and precise alarms allowed" },
            "Open settings and test an alert with your phone locked. Check sound and vibration before relying on reminders.",
            "Reminder settings",!notification || !precise) { openTab("Reminders") }
        setupItem("Support plan",if(people==0) "No support people added yet" else "$people people in your circle",
            "Add your warning signs, helpful steps and people you can reach out to.",
            "Open support plan") { openTab("Plan") }
        content.addView(text("How to use Anchor",20f,ink,true))
        fun topic(title:String,description:String,actionLabel:String?=null,action:(()->Unit)?=null) {
            val panel=card()
            val details=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;visibility=View.GONE }
            details.addView(text(description,15f,muted))
            if(actionLabel!=null && action!=null) details.addView(button(actionLabel,false,action))
            lateinit var toggle:Button
            toggle=button(title+" +",false) {
                val opening=details.visibility!=View.VISIBLE
                details.visibility=if(opening) View.VISIBLE else View.GONE
                toggle.text=if(opening) title+" −" else title+" +"
                toggle.contentDescription=title+", "+if(opening) "expanded" else "collapsed"
            }.apply { contentDescription=title+", collapsed";textSize=15f }
            panel.addView(toggle);panel.addView(details)
        }
        topic("Record a task or feeling","From Today, tap the question beside your task, or Change my answer. For medication, choose taken, not taken, unsure or skipped. Be honest about what happened. For feelings, tap Save check-in. You can check in anytime.","Open check-in") { openTab("Check-in") }
        topic("Use NFC tags","For a routine or medication task, open Manage > NFC tag, pair a tag and use Scan NFC tag from Today. Scanning opens your choices. You can always record manually; a tag does not prove completion.")
        topic("Add or share a photo","Tap the question on a routine or medication task, then Add photo if you'd like. Review it, choose Use photo and answer the question. You can view, remove or share it from History. Nothing is sent without you.")
        topic("Focus mode","From Today, open Focus mode, choose tasks and turn it on. Focus reminders lead to the next unconfirmed task. Pause or turn it off any time. Calls and other apps remain available.","Open focus mode") { openTab("Focus") }
        topic("Support check-ins","On a task, open Manage > Support check-in reminder. Set an optional prompt with someone you choose. A message opens as a draft; you decide whether to send it. Live automatic delivery is not available.")
        val widgetPanel=card()
        widgetPanel.addView(text("Home screen widget",18f,ink,true))
        widgetPanel.addView(text("Touch and hold an empty area of Android Home, open Widgets, find Eden Anchor and add it. Steps may vary by launcher.",14f,muted))
        val showCounts=CheckBox(this).apply {
            text="Show daily recording counts on widget";isChecked=data.optBoolean(AnchorWidget.PROGRESS_KEY,false);setTextColor(ink);minHeight=dp(48)
        }
        showCounts.setOnCheckedChangeListener { _,checked ->
            if(!persist { it.put(AnchorWidget.PROGRESS_KEY,checked) }) render()
        }
        widgetPanel.addView(showCounts)
        widgetPanel.addView(text("Off by default. When enabled, anyone looking at your home screen can see dated counts, never names, medications, feelings or notes. The launcher may delay refreshing.",14f,muted))
        content.addView(text("Your records are private on this device. Anchor does not monitor emergencies or replace your care plan. Keep urgent contacts and backup reminders available.",14f,muted))
    }
    private fun aboutUpdates() {
        section("Updates")
        val info=InstalledAnchor.read(this)
        val status=card(fill=soft)
        status.addView(text("Updates aren't connected yet",22f,ink,true))
        status.addView(text("When they're ready, you'll see a little note here.",15f,muted))
        if(info.disposable) status.addView(text("This is a test copy. Use sample information only.",15f,muted))
        val keep=card()
        keep.addView(text("Keep Eden Anchor installed",19f,ink,true))
        keep.addView(text("If an update won't install, ask for help. Don't remove the app or clear your records.",15f,ink))
        keep.addView(text("Keep a private backup of anything important. You can make one in Settings.",14f,muted))
        content.addView(button(if(showUpdateDetails) "Show less" else "Know more",false) {
            showUpdateDetails=!showUpdateDetails;render()
        })
        if(showUpdateDetails) {
            val details=card()
            details.addView(text(info.displayVersion,18f,ink,true))
            details.addView(text(info.channel,15f,accent))
            if(info.disposable) details.addView(text("Test builds may not install over one another.",14f,muted))
            else details.addView(text("This is the private Eden Anchor app. No public release is planned.",14f,muted))
            details.addView(text("There is no official in-app update check yet.",14f,muted))
            details.addView(text("You can save a private, protected backup in Settings. Check that it restores before relying on it.",14f,muted))
        }
        content.addView(button("Back to settings",false) { openTab("Settings") })
    }
    private fun recordResponse(t:DailyTask,day:LocalDate,response:Response,nfcFingerprint:String?=null,photo:ByteArray?=null):Boolean {
        if(!t.allows(response) || (t.kind==TaskKind.CHECK_IN && response!=Response.SKIPPED)) return false
        if(day!=LocalDate.now()||PrivateStore.tasks(data).none { it.id==t.id&&it.kind==t.kind&&it.occursOn(day) }) {
            Toast.makeText(this,"This task is no longer scheduled today.",Toast.LENGTH_LONG).show();return false
        }
        if(nfcFingerprint!=null && !NfcBindings.canAssist(data,t,day,LocalDate.now(),nfcFingerprint)) {
            Toast.makeText(this,"Tag or task changed. No response recorded.",Toast.LENGTH_LONG).show();return false
        }
        if(photo!=null && !PhotoRecords.canAttach(data,t,day,LocalDate.now())) {
            Toast.makeText(this,"Photo could not be attached. Review the task and available storage.",Toast.LENGTH_LONG).show();return false
        }
        val saved=persist { copy ->
            if(nfcFingerprint!=null) require(NfcBindings.canAssist(copy,t,day,LocalDate.now(),nfcFingerprint))
            if(photo!=null) require(PhotoRecords.canAttach(copy,t,day,LocalDate.now()))
            val all=copy.optJSONObject("responses")?:JSONObject().also { copy.put("responses",it) }
            val event=JSONObject().put("status",response.name).put("time",Instant.now().toString()).put("title",t.title)
            if(nfcFingerprint!=null) event.put("method","NFC_ASSISTED")
            if(photo!=null) event.put("photoId",PhotoRecords.add(copy,photo))
            val log=copy.optJSONArray("responseLog")?:JSONArray().also{copy.put("responseLog",it)}
            log.put(JSONObject(event.toString()).put("occurrence",t.key(day)))
            all.put(t.key(day),event)
        }
        if(saved) {
            if(t.kind!=TaskKind.CHECK_IN) recentRoutineAnswer=t.key(day)
            finishReminder(t)
        }
        return saved
    }
    private fun editRoutineAnswerNote(task:DailyTask,day:LocalDate) {
        val key=task.key(day)
        if(task.kind==TaskKind.CHECK_IN || day!=LocalDate.now() || !RoutineAnswerNotes.canEdit(data,key))return
        val time=data.optJSONObject("responses")?.optJSONObject(key)?.optString("time") ?: return
        val original=RoutineAnswerNotes.read(data,key)
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8)) }
        wrap.addView(text(task.title,16f,ink,true))
        wrap.addView(text("Want to remember why things went differently? This note stays in your notebook and doesn't change your answer.",14f,muted))
        val note=edit("I had to change plans because…",original,true).apply {
            isSaveEnabled=false;filters=arrayOf(android.text.InputFilter.LengthFilter(RoutineAnswerNotes.MAX_LENGTH))
        }
        wrap.addView(note)
        val dialog=AlertDialog.Builder(this).setTitle("What happened?").setView(ScrollView(this).apply { addView(wrap) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save note",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if(persist { copy ->
                    require(day==LocalDate.now() && PrivateStore.tasks(copy).any { it.id==task.id && it.kind==task.kind && it.occursOn(day) })
                    RoutineAnswerNotes.update(copy,key,time,original,note.text.toString())
                }) { dialog.dismiss();recentRoutineAnswer=null;render() }
            }
        }
        dialog.show()
    }
    private fun finishReminder(t:DailyTask) {
        AttentionReminders.cancelForTask(this,t.id)
        getSystemService(NotificationManager::class.java).cancel(t.id,1)
        try { Reminders.schedule(this,t) } catch (_: Exception) { Toast.makeText(this,"Response saved; reminder rescheduling failed.",Toast.LENGTH_LONG).show() }
    }
    private fun respond(t:DailyTask,day:LocalDate,nfcFingerprint:String?=null,photo:ByteArray?=null) {
        if(t.kind==TaskKind.CHECK_IN) { openScheduledCheckIn(t,day);return }
        val options = Response.entries.filter(t::allows)
        val title=when { photo!=null -> "Photo ready — how did it go?"; nfcFingerprint!=null -> "Tag matched — how did it go?"; t.kind==TaskKind.MEDICATION -> "Did you take it?"; else -> "How did it go?" }
        val heading=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(22),dp(20),dp(22),dp(8)) }
        heading.addView(text(title,18f,ink,true))
        heading.addView(text(t.title,20f,ink,true))
        if(t.kind==TaskKind.MEDICATION) MedicationDetails.read(data,t.id).dose.takeIf { it.isNotBlank() }?.let { heading.addView(text("Prescribed: "+it,15f,ink)) }
        heading.addView(text(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))+" • "+localTime(t.hour,t.minute)+" • "+kindLabel(t.kind),14f,muted))
        val existing=data.optJSONObject("responses")?.optJSONObject(t.key(day))?.optString("status")
        if(!existing.isNullOrBlank()) heading.addView(text("Your earlier answer: "+statusLabel(existing),14f,muted))
        heading.addView(text("Tell me what actually happened, even if it wasn't what you planned.",14f,muted))
        val builder=AlertDialog.Builder(this).setCustomTitle(heading)
            .setItems(options.map { it.name.replace('_',' ').lowercase().replaceFirstChar { c -> c.uppercase() } }.toTypedArray()) { _,which ->
                if(recordResponse(t,day,options[which],nfcFingerprint,photo)) render()
            }.setNegativeButton("Cancel",null)
        if(nfcFingerprint==null && photo==null) builder.setNeutralButton("Add photo") { _,_ -> startPhoto(t,day) }
        builder.show()
    }
    @Suppress("DEPRECATION")
    private fun startPhoto(task:DailyTask,day:LocalDate) {
        if(!PhotoRecords.available(data)) {
            AlertDialog.Builder(this).setTitle("Photo limit reached")
                .setMessage("Up to ${PhotoRecords.MAX_PHOTOS} photo attachments can be kept. Remove an older photo from History, or record without a photo.")
                .setPositiveButton("OK",null).show();return
        }
        if(!PhotoRecords.canAttach(data,task,day,LocalDate.now())) {
            Toast.makeText(this,"Open today's schedule before adding a photo.",Toast.LENGTH_LONG).show();return
        }
        AlertDialog.Builder(this).setTitle("Add an optional photo")
            .setMessage("Anchor will keep a small private thumbnail only if you save a response. Avoid sensitive labels or other people. Your camera app may keep its own copy. Nothing is sent automatically.")
            .setNegativeButton("Cancel",null).setPositiveButton("Open camera") { _,_ ->
                pendingPhoto=task.id to day
                try { startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE),photoRequest) }
                catch (_:Exception) { pendingPhoto=null;Toast.makeText(this,"No compatible camera available. You can record manually.",Toast.LENGTH_LONG).show() }
            }.show()
    }
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode:Int,resultCode:Int,result:Intent?) {
        super.onActivityResult(requestCode,resultCode,result)
        if(requestCode==restoreNotebookRequest) {
            if(resultCode==RESULT_OK && ready) result?.data?.let { readNotebookPhrase(it) }
            return
        }
        if(requestCode==saveNotebookRequest) {
            if(resultCode==RESULT_OK && ready) result?.data?.let { notebookBackupPhrase(it) }
            return
        }
        if(requestCode==starterProfileRequest) {
            if(resultCode==RESULT_OK && ready) result?.data?.let { readStarterProfile(it) }
            return
        }
        if(requestCode==saveStarterProfileRequest) {
            val bytes=pendingStarterExport;pendingStarterExport=null
            if(resultCode==RESULT_OK) {
                val uri=result?.data
                if(bytes==null || uri?.scheme!="content") {
                    Toast.makeText(this,"Profile was not saved. Please try exporting again.",Toast.LENGTH_LONG).show()
                } else Thread({
                    val saved=runCatching {
                        contentResolver.openOutputStream(uri,"wt")?.use { it.write(bytes) } ?: error("No output")
                    }.isSuccess
                    runOnUiThread {
                        if(!isFinishing && !isDestroyed) Toast.makeText(this,if(saved)"Your profile is saved." else "Couldn't save the profile. Try another location.",Toast.LENGTH_LONG).show()
                    }
                },"anchor-profile-save").start()
            }
            return
        }
        if(requestCode==saveStarterGuideRequest) {
            if(resultCode==RESULT_OK) result?.data?.let { destination ->
                Thread({
                    val saved=runCatching { StarterGuide.save(applicationContext,destination) }.isSuccess
                    runOnUiThread {
                        if(!isFinishing && !isDestroyed) Toast.makeText(this,if(saved) "Your instructions are saved." else "Couldn't save the instructions. Try another location.",Toast.LENGTH_LONG).show()
                    }
                },"anchor-starter-guide-save").start()
            }
            return
        }
        if(requestCode==saveGuideRequest) {
            if(resultCode==RESULT_OK) result?.data?.let { destination ->
                Thread({
                    val saved=runCatching { GuideShare.save(applicationContext,destination) }.isSuccess
                    runOnUiThread {
                        if(!isFinishing && !isDestroyed)Toast.makeText(this,if(saved) "Your guide is saved." else "Couldn't save the guide. Try another location.",Toast.LENGTH_LONG).show()
                    }
                },"anchor-guide-save").start()
            }
            return
        }
        if(requestCode==memoryPhotoRequest) {
            if(resultCode==RESULT_OK && ready) result?.data?.let { importMemory(it) }
            return
        }
        if(requestCode!=photoRequest)return
        val pending=pendingPhoto;pendingPhoto=null
        if(!ready || resultCode!=RESULT_OK || pending==null)return
        val task=PrivateStore.tasks(data).find { it.id==pending.first } ?: return
        if(!PhotoRecords.canAttach(data,task,pending.second,LocalDate.now())) {
            Toast.makeText(this,"Task or day changed. No photo was saved.",Toast.LENGTH_LONG).show();return
        }
        val bitmap=runCatching {
            if(Build.VERSION.SDK_INT>=33) result?.getParcelableExtra("data",Bitmap::class.java)
            else result?.getParcelableExtra<Bitmap>("data")
        }.getOrNull()
        val bytes=bitmap?.let { runCatching { PhotoRecords.prepare(it) }.getOrNull() }
        if(bytes==null) {
            Toast.makeText(this,"Camera did not return a usable photo. You can record manually.",Toast.LENGTH_LONG).show();return
        }
        val preview=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
        if(preview==null)return
        AlertDialog.Builder(this).setTitle("Review photo")
            .setView(photoView(preview,"This is an optional photo attachment, not proof of completion. It is saved only after you record your response."))
            .setNegativeButton("Discard",null).setNeutralButton("Retake"){_,_->startPhoto(task,pending.second)}
            .setPositiveButton("Use photo"){_,_->respond(task,pending.second,photo=bytes)}.show()
    }
    private fun photoView(bitmap:Bitmap,message:String,description:String="Photo attachment"):LinearLayout {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8)) }
        wrap.addView(ImageView(this).apply {
            setImageBitmap(bitmap);scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=description
        },LinearLayout.LayoutParams(-1,dp(200)))
        wrap.addView(text(message,14f,muted))
        return wrap
    }
    private fun reviewPhoto(id:String) {
        val bitmap=PhotoRecords.read(data,id)
        val builder=AlertDialog.Builder(this).setTitle("Saved photo")
            .setNegativeButton("Close",null)
            .setNeutralButton("Remove photo") { _,_ ->
                AlertDialog.Builder(this).setTitle("Remove this photo?")
                    .setMessage("The photo will be removed from Anchor. The recorded response stays in History. Copies previously shared with another app cannot be recalled.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove") { _,_ ->
                        if(persist { PhotoRecords.remove(it,id) }) {
                            runCatching { PhotoShare.cleanup(this,all=true) };render()
                        }
                    }.show()
            }
        if(bitmap!=null) {
            builder.setView(photoView(bitmap,"Private photo attachment. Not sent automatically."))
            builder.setPositiveButton("Share photo") { _,_ -> confirmPhotoShare(id) }
        } else builder.setMessage("The photo could not be opened. You can remove the attachment without changing your response.")
        builder.show()
    }
    private fun confirmPhotoShare(id:String) {
        AlertDialog.Builder(this).setTitle("Share this photo?")
            .setMessage("Only the saved thumbnail will be shared. Choose a messaging app and recipient yourself. Other apps and recipients may keep a copy. No task names, status or private notes are added.")
            .setNegativeButton("Cancel",null).setPositiveButton("Choose app") { _,_ ->
                try {
                    val current=store.read()
                    val uri=PhotoShare.prepare(this,current,id)
                    startActivity(Intent.createChooser(PhotoShare.intent(this,uri),"Share photo"))
                } catch (_:Exception) {
                    runCatching { PhotoShare.cleanup(this,all=true) }
                    Toast.makeText(this,"Could not share the photo. Your saved record was not changed.",Toast.LENGTH_LONG).show()
                }
            }.show()
    }
    private fun checkIn() {
        val scheduled=scheduledCheckIn
        val task=scheduled?.let { pair -> PrivateStore.tasks(data).find { it.id==pair.first && it.kind==TaskKind.CHECK_IN } }
        val day=scheduled?.second
        if(scheduled!=null && (task==null || day!=LocalDate.now() || !task.occursOn(requireNotNull(day)))) {
            section("Check-in","This scheduled occurrence is no longer available today.")
            content.addView(button("Back to Today"){openTab("Today")});return
        }
        val previous=if(task!=null && day!=null) CheckInRecords.forOccurrence(data,task.key(day)) else null
        section("Check-in",if(task==null) "Take a moment. How's today going?" else task.title+" • "+localTime(task.hour,task.minute))
        // Keep urgent support directly available without a second row above the mood choices.
        checkInSupportShortcuts()
        val panel=card()
        panel.addView(text("How are you feeling right now?",20f,ink,true))
        var mood:Int?=previous?.optInt("mood")?.takeIf { it in 1..5 }
        val moods=listOf("Very low","Low","Okay","Good","Very good")
        val moodButtons=mutableListOf<Button>()
        fun chooseMood(index:Int,fromUser:Boolean=false) {
            if(fromUser && mood!=index+1) moodButtons[index].performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            mood=index+1
            moodButtons.forEachIndexed { i,item ->
                val selected=i==index
                item.isSelected=selected
                item.setTextColor(if(selected) Color.WHITE else ink)
                item.setTypeface(Typeface.DEFAULT,if(selected) Typeface.BOLD else Typeface.NORMAL)
                item.background=RippleDrawable(ColorStateList.valueOf(Color.argb(48,18,109,112)),surface(if(selected) accent else paper,12,if(selected) null else Color.rgb(177,205,201)),null)
                item.contentDescription=if(selected) "${moods[i]}, selected" else moods[i]
                val icon=AnchorIcon(if(selected) "mood-selected" else "mood",if(selected) Color.WHITE else accent,dp(28),i+1)
                icon.setBounds(0,0,dp(28),dp(28));item.setCompoundDrawables(null,icon,null,null)
            }
        }
        (if(stackRows()) listOf(0..1,2..3,4..4) else listOf(0..2,3..4)).forEach { indices ->
            val row=LinearLayout(this)
            indices.forEach { i ->
                val item=button(moods[i],false) { chooseMood(i,true) }.apply {
                    setTextColor(ink);textSize=14f;minHeight=dp(68);compoundDrawablePadding=dp(3)
                    val icon=AnchorIcon("mood",accent,dp(28),i+1);icon.setBounds(0,0,dp(28),dp(28));setCompoundDrawables(null,icon,null,null)
                }
                moodButtons.add(item)
                row.addView(item,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(3); marginStart=dp(3); bottomMargin=dp(6) })
            }
            panel.addView(row)
        }
        mood?.let { chooseMood(it-1) }
        val note=edit(WritingPrompts.checkIn(LocalDate.now().toEpochDay()),previous?.optString("note").orEmpty(),multiline=true)
        val noteLabel=text("Notes (optional)",15f,ink,true)
        val hasNote=note.text.isNotBlank()
        note.visibility=if(hasNote) View.VISIBLE else View.GONE
        noteLabel.visibility=note.visibility
        lateinit var reveal:Button
        reveal=button("Add a note (optional)",false) {
            reveal.visibility=View.GONE
            noteLabel.visibility=View.VISIBLE;note.visibility=View.VISIBLE
            note.requestFocus()
        }
        reveal.visibility=if(hasNote) View.GONE else View.VISIBLE
        panel.addView(reveal);panel.addView(noteLabel);panel.addView(note)
        panel.addView(button("Save check-in") {
            val selected=mood
            if(selected==null){Toast.makeText(this,"Choose a feeling",Toast.LENGTH_SHORT).show();return@button}
            if(task!=null && day!=LocalDate.now()) { Toast.makeText(this,"Open today's schedule to record this check-in.",Toast.LENGTH_LONG).show();return@button }
            if(persist { copy -> CheckInRecords.save(copy,selected,note.text.toString(),Instant.now(),task,day) }) {
                if(task!=null) finishReminder(task)
                Toast.makeText(this,"Thanks for checking in.",Toast.LENGTH_SHORT).show();openTab("Today")
            }
        })
        content.addView(button("Take a moment",false) { chooseGrounding() })
        if(task!=null && day!=null && previous==null) content.addView(button("Skip this check-in",false) {
            AlertDialog.Builder(this).setMessage("Skip this scheduled check-in? You can still record it later today.")
                .setNegativeButton("Cancel",null).setPositiveButton("Skip"){_,_->
                    if(day==LocalDate.now() && recordResponse(task,day,Response.SKIPPED)) openTab("Today")
                }.show()
        })
        if(task!=null) content.addView(button("Back to Today",false){openTab("Today")})
        else content.addView(button("View past check-ins",false) { openTab("Mood history") })
    }
    private fun plan() {
        section("My support plan","Let's have a plan for the days that feel harder.")
        val previous=data.optJSONObject("plan")?:JSONObject()
        val fields=listOf("warning" to "My warning signs","actions" to "What helps me","contacts" to "Who I can reach out to","supportPhone" to "Trusted contact phone")
        val prompts=listOf("What changes tell me I may need support?","What steps have I agreed to take?","Names or ways to reach people","Optional phone number")
        val labels=listOf("Edit warning signs","Edit helpful steps","Edit support people","Edit phone number")
        fun editField(i:Int) {
            val (key,label)=fields[i]
            val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(12),dp(20),0) }
            val input=edit(prompts[i],data.optJSONObject("plan")?.optString(key,"").orEmpty(),multiline=i!=3)
            if(i==3) input.inputType=InputType.TYPE_CLASS_PHONE
            wrap.addView(input)
            val dialog=AlertDialog.Builder(this).setTitle(label).setView(wrap)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val value=input.text.toString().trim()
                    if(i==3 && value.isNotBlank() && !value.matches(Regex("[+0-9 ()-]{3,32}"))) {
                        input.error="Enter a valid phone number";return@setOnClickListener
                    }
                    if(persist { copy ->
                        val saved=copy.optJSONObject("plan") ?: JSONObject()
                        saved.put(key,value);copy.put("plan",saved)
                    }) { dialog.dismiss();render() }
                }
            }
            dialog.show()
        }
        val people=SupportPeople.read(data)
        groupHeading("Support right now")
        val support=card(fill=soft)
        val immediate=flexibleRow()
        immediate.addView(button("Reach out") { quickReachOut() },flexibleSlot())
        immediate.addView(button("My safety plan",false) { openTab("My safety plan") },flexibleSlot(true,true))
        support.addView(immediate)
        support.addView(rowLink("Take a moment"){chooseGrounding()})
        groupHeading("Your people")
        val peopleTools=card()
        peopleTools.addView(rowLink("Who I can reach out to"){supportSituation=null;openTab("Support people")})
        peopleTools.addView(rowLink("My circle"){openTab("My circle")})
        peopleTools.addView(text(if(people.isEmpty()) "Add someone you trust when you're ready." else "${people.size} support people",14f,muted))
        groupHeading("Your plan")
        fields.forEachIndexed { i,(key,label) ->
            val value=previous.optString(key,"").trim()
            if(i>=2 && value.isEmpty()) return@forEachIndexed
            val panel=card()
            val row=flexibleRow()
            val heading=when(i) { 2 -> "Previously saved contact notes"; 3 -> "Previously saved phone"; else -> label }
            row.addView(text(heading,18f,ink,true),flexibleSlot())
            row.addView(button("Edit",false) { editField(i) }.apply { contentDescription=labels[i]; textSize=14f },flexibleSlot(false,true))
            panel.addView(row)
            val emptyHint=when(i) {
                0 -> "Add changes you notice when you might need extra support."
                1 -> "Add the steps that help you, including steps from your care plan."
                else -> "Not added yet"
            }
            panel.addView(text(if(value.isEmpty()) emptyHint else value,15f,if(value.isEmpty()) muted else ink))
            if(i>=2) panel.addView(text("Kept from your earlier plan. You can add this person to your support profiles.",14f,muted))
            if(i==3) supportContactButtons(panel,value)
        }
        groupHeading("Things that help")
        val personal=card()
        personal.addView(rowLink("Open My Anchors") { openTab("My Anchors") })
        personal.addView(rowLink("My resources") { resourceFavorites=false;openTab("My resources") })
        personal.addView(rowLink("Appointments & refills") { openTab("Appointments") })
        content.addView(text("Anchor does not monitor emergencies. Keep your care plan and urgent contacts accessible outside the app.",14f,muted))
    }
    private fun appointmentTime(item:NotebookAppointment):String =
        item.whenLocal.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT))
    private fun appointments() {
        section("Appointments & refills","A little space for the things coming up.")
        val items=AppointmentNotebook.read(data)
        if(items.size<AppointmentNotebook.LIMIT) content.addView(button("+ Add appointment or refill") { appointmentEditor(null) })
        else content.addView(text("Your notebook is full. Remove an old entry before adding more.",14f,muted))
        if(items.isEmpty()) {
            val panel=card()
            panel.addView(text("Nothing scheduled yet",19f,ink,true))
            panel.addView(text("Add an appointment or a refill date you've confirmed.",15f,muted))
        }
        val now=LocalDateTime.now()
        items.forEach { item ->
            val panel=card()
            panel.addView(text(item.kind.label+" • "+when(item.status) {
                AppointmentStatus.PLANNED -> if(item.whenLocal.isBefore(now)) "Past date — review" else "Coming up"
                AppointmentStatus.DONE -> "Done"
                AppointmentStatus.CANCELLED -> "Cancelled"
            },14f,accent,true))
            panel.addView(text(item.title,19f,ink,true))
            panel.addView(text(appointmentTime(item),15f,muted))
            if(item.place.isNotBlank()) panel.addView(text(item.place,15f,ink))
            if(item.note.isNotBlank()) panel.addView(text(item.note,15f,ink))
            if(item.status==AppointmentStatus.PLANNED) {
                val slot=AppointmentReminderPlan.slot(item,ZoneId.systemDefault())
                val reminder=when {
                    item.remindMinutes==null -> "No Anchor reminder"
                    NotebookBackupRestore.remindersPaused(data) -> "Reminder paused — review your schedule"
                    slot==null -> "Reminder time needs review"
                    !Instant.now().isBefore(slot.latest) -> "Reminder time has passed"
                    else -> reminderLabel(item.remindMinutes)
                }
                panel.addView(text(reminder,14f,muted,true))
                panel.addView(button("Open in my calendar",false) { calendarAppointment(item) })
                val row=flexibleRow()
                row.addView(button("Done",false) {
                    if(persist { AppointmentNotebook.write(it,item.copy(status=AppointmentStatus.DONE)) }) {refreshAppointmentReminder(item.id);render()}
                },flexibleSlot())
                row.addView(button("Cancel appointment",false) {
                    AlertDialog.Builder(this).setTitle("Mark as cancelled?")
                        .setMessage("This changes your notebook only. Contact the provider separately if needed.")
                        .setNegativeButton("Keep",null).setPositiveButton("Mark cancelled") { _,_ ->
                            if(persist { AppointmentNotebook.write(it,item.copy(status=AppointmentStatus.CANCELLED)) }) {refreshAppointmentReminder(item.id);render()}
                        }.show()
                },flexibleSlot(true,true))
                panel.addView(row)
            }
            panel.addView(button("Edit",false) { appointmentEditor(item) })
            panel.addView(button("Remove from notebook",false) {
                AlertDialog.Builder(this).setTitle("Remove this entry?")
                    .setNegativeButton("Keep",null).setPositiveButton("Remove") { _,_ ->
                        if(persist { AppointmentNotebook.remove(it,item.id) }) {refreshAppointmentReminder(item.id);render()}
                    }.show()
            })
        }
        if(items.any { it.status==AppointmentStatus.PLANNED&&it.remindMinutes!=null } &&
            (!Reminders.notificationsAvailable(this)||!Reminders.exactAvailable(this))) {
            content.addView(text("Check your reminder settings so alerts can reach you on time.",14f,warningInk))
            content.addView(button("Reminder settings",false){openTab("Reminders")})
        }
        content.addView(button("Back to my plan",false) { openTab("Plan") })
    }
    private fun calendarAppointment(item:NotebookAppointment) {
        val intent=AppointmentCalendar.intent(item,ZoneId.systemDefault())
        if(intent==null) {
            Toast.makeText(this,"This local time is ambiguous or unavailable. Set it in your calendar manually.",Toast.LENGTH_LONG).show();return
        }
        AlertDialog.Builder(this).setTitle("Open your calendar?")
            .setMessage("I'll pass only the date and time and a generic appointment title. Choose a reminder and save it there if you want. Your calendar may sync with your account. Changes here won't change that calendar event.")
            .setNegativeButton("Not now",null).setPositiveButton("Open calendar") { _,_ ->
                try { startActivity(intent) } catch (_:android.content.ActivityNotFoundException) {
                    Toast.makeText(this,"No calendar app found. You can set a reminder separately.",Toast.LENGTH_LONG).show()
                }
            }.show()
    }
    private fun reminderLabel(minutes:Int?)=when(minutes) {
        0 -> "At the appointment time";15 -> "15 minutes before";60 -> "1 hour before";1440 -> "1 day before";else -> "No reminder"
    }
    private fun refreshAppointmentReminder(id:String) {
        runCatching { AppointmentReminders.refresh(this,id) }.onFailure {
            Toast.makeText(this,"Saved, but couldn't set your appointment reminder. Check reminder settings.",Toast.LENGTH_LONG).show()
        }
    }
    private fun appointmentEditor(old:NotebookAppointment?) {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8)) }
        val kind=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,AppointmentKind.entries.map { it.label })
            setSelection((old?.kind?:AppointmentKind.CARE).ordinal)
        }
        val title=edit("Name",old?.title.orEmpty())
        val place=edit("Place or contact (optional)",old?.place.orEmpty())
        val note=edit("Questions or notes (optional)",old?.note.orEmpty(),multiline=true)
        var day:LocalDate?=old?.whenLocal?.toLocalDate()
        var time:LocalTime?=old?.whenLocal?.toLocalTime()
        val dateButton=button(day?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))?:"Choose date",false) {}
        val timeButton=button(time?.let { localTime(it.hour,it.minute) }?:"Choose time",false) {}
        dateButton.setOnClickListener {
            val initial=day?:LocalDate.now()
            DatePickerDialog(this,{ _,y,m,d ->
                day=LocalDate.of(y,m+1,d);dateButton.text=day!!.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
            },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
        }
        timeButton.setOnClickListener {
            val initial=time?:LocalTime.of(9,0)
            TimePickerDialog(this,{ _,h,m -> time=LocalTime.of(h,m);timeButton.text=localTime(h,m) },
                initial.hour,initial.minute,android.text.format.DateFormat.is24HourFormat(this)).show()
        }
        val state=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,AppointmentStatus.entries.map { it.label })
            setSelection((old?.status?:AppointmentStatus.PLANNED).ordinal)
        }
        wrap.addView(text("Kind",15f,ink,true));wrap.addView(kind);wrap.addView(title)
        wrap.addView(dateButton);wrap.addView(timeButton)
        val leadOptions=listOf<Int?>(null)+AppointmentNotebook.REMINDER_MINUTES
        val reminder=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,leadOptions.map { reminderLabel(it) })
            setSelection(leadOptions.indexOf(old?.remindMinutes).coerceAtLeast(0))
        }
        wrap.addView(text("Remind me",15f,ink,true));wrap.addView(reminder)
        wrap.addView(place);wrap.addView(note)
        if(old!=null) {wrap.addView(text("Status",15f,ink,true));wrap.addView(state)}
        wrap.addView(text("Confirm the date and time with the provider or pharmacy. If you choose a reminder, Anchor will show a private message without appointment details.",14f,muted))
        val dialog=AlertDialog.Builder(this).setTitle(if(old==null) "Add to my calendar notebook" else "Edit entry")
            .setView(ScrollView(this).apply { addView(wrap) }).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val d=day;val t=time
                if(d==null||t==null) {Toast.makeText(this,"Choose the confirmed date and time.",Toast.LENGTH_LONG).show();return@setOnClickListener}
                val item=NotebookAppointment(old?.id?:UUID.randomUUID().toString(),title.text.toString().trim(),
                    AppointmentKind.entries[kind.selectedItemPosition],LocalDateTime.of(d,t),place.text.toString().trim(),
                    note.text.toString().trim(),if(old==null) AppointmentStatus.PLANNED else AppointmentStatus.entries[state.selectedItemPosition],leadOptions[reminder.selectedItemPosition])
                if(!AppointmentNotebook.valid(item)) {title.error="Enter a name and keep notes and contact details short.";return@setOnClickListener}
                if(item.status==AppointmentStatus.PLANNED&&item.remindMinutes!=null &&
                    (old==null||old.status!=item.status||old.whenLocal!=item.whenLocal||old.remindMinutes!=item.remindMinutes)) {
                    val slot=AppointmentReminderPlan.slot(item,ZoneId.systemDefault())
                    if(slot==null||!Instant.now().isBefore(slot.due)) {
                        Toast.makeText(this,"Choose a future reminder time or choose No reminder.",Toast.LENGTH_LONG).show();return@setOnClickListener
                    }
                }
                if(persist { AppointmentNotebook.write(it,item) }) {refreshAppointmentReminder(item.id);dialog.dismiss();render()}
            }
        }
        dialog.show()
    }
    private fun safetyPlan() {
        section("My safety plan","Keep this close for the hard moments. Make it yours with your care team.")
        val help=card(fill=warningFill)
        help.addView(text("Need help right now?",19f,warningInk,true))
        help.addView(text("If there's immediate danger or a medical emergency, call 911. In the US, you can also call or text 988 for crisis support.",15f,ink))
        help.addView(button("Open phone for 911",false) { openSupportDialer("911") })
        val crisis=flexibleRow()
        crisis.addView(button("Call 988",false) { openSupportDialer("988") },flexibleSlot())
        crisis.addView(button("Text 988",false) {
            try { startActivity(Intent(Intent.ACTION_SENDTO,android.net.Uri.fromParts("smsto","988",null))) }
            catch (_:android.content.ActivityNotFoundException) {
                Toast.makeText(this,"No texting app found. You can dial 988 instead.",Toast.LENGTH_LONG).show()
            }
        },flexibleSlot(true,true))
        help.addView(crisis)
        help.addView(text("Anchor doesn't monitor emergencies or contact anyone automatically.",14f,muted))
        val support=card(fill=soft)
        support.addView(button("Reach out") { quickReachOut() })
        support.addView(button("Take a moment",false) { chooseGrounding() })
        support.addView(button("My support people",false) { supportSituation=null;openTab("Support people") })
        SafetyField.entries.forEach { field ->
            val panel=card()
            val row=flexibleRow()
            row.addView(text(field.label,18f,ink,true),flexibleSlot())
            row.addView(button("Edit",false) { editSafetyField(field) }.apply {
                contentDescription="Edit "+field.label; textSize=14f
            },flexibleSlot(false,true))
            panel.addView(row)
            val value=SafetyPlan.read(data,field)
            panel.addView(text(value.ifBlank { field.prompt },15f,if(value.isBlank()) muted else ink))
        }
        content.addView(button("Back to my plan",false) { openTab("Plan") })
    }
    private fun editSafetyField(field:SafetyField) {
        val wrap=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        val input=edit(field.prompt,SafetyPlan.read(data,field),multiline=true)
        wrap.addView(input)
        val dialog=AlertDialog.Builder(this).setTitle(field.label).setView(wrap)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value=input.text.toString()
                if(!SafetyPlan.valid(value)) {input.error="Keep this under 3,000 characters.";return@setOnClickListener}
                if(persist { SafetyPlan.write(it,field,value) }) {dialog.dismiss();render()}
            }
        }
        dialog.show()
    }
    private fun editPreferredName() {
        val wrap=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        val input=edit("Name or nickname",PreferredName.read(data).orEmpty())
        wrap.addView(input)
        val dialog=AlertDialog.Builder(this).setTitle("What should I call you?")
            .setView(wrap).setNegativeButton("Cancel",null).setNeutralButton("Clear",null)
            .setPositiveButton("Save",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value=input.text.toString()
                if(!PreferredName.valid(value)) { input.error="Use up to 32 characters on one line.";return@setOnClickListener }
                if(persist { PreferredName.write(it,value) }) {dialog.dismiss();render()}
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if(persist { PreferredName.write(it,"") }) {dialog.dismiss();render()}
            }
        }
        dialog.show()
    }
    private fun personalPreferences() {
        section("My profile")
        val settings=card(fill=soft)
        settings.addView(text("Make it yours",19f,ink,true))
        settings.addView(text("What should I call you?",15f,ink,true))
        settings.addView(button(PreferredName.read(data)?.let { "Edit name: "+it } ?: "Add a name",false) { editPreferredName() })
        settings.addView(text("Optional. It only appears inside Anchor, never in notifications or shared guides.",14f,muted))
        settings.addView(button("My friend code & requests",false){startActivity(Intent(this,CircleInviteActivity::class.java))})
        val tone=PersonalAnchors.tone(data)
        settings.addView(text("How should reminders sound?",15f,ink,true))
        settings.addView(button(tone.label,false) {
            val choices=ReminderTone.entries
            AlertDialog.Builder(this).setTitle("Choose your reminder tone")
                .setSingleChoiceItems(choices.map { it.label }.toTypedArray(),tone.ordinal) { dialog,i ->
                    if(persist { PersonalAnchors.setTone(it,choices[i]) }) { dialog.dismiss();render() }
                }.setNegativeButton("Cancel",null).show()
        })
        settings.addView(text(when(tone) {
            ReminderTone.GENTLE -> "A softer nudge, with room to breathe."
            ReminderTone.BALANCED -> "Warm and straightforward."
            ReminderTone.DIRECT -> "Clear and to the point, without judgment."
        },14f,muted))
        val daily=CheckBox(this).apply {
            text="Show a personal anchor on Today";isChecked=PersonalAnchors.previewEnabled(data);minHeight=dp(48);setTextColor(ink)
        }
        daily.setOnCheckedChangeListener { _,value ->
            persist { PersonalAnchors.setPreview(it,value) };render()
        }
        settings.addView(daily)
        settings.addView(text("Only the notes you select can appear there. They are never tied to whether you complete a task.",14f,muted))
        content.addView(button("Back to settings",false) { openTab("Settings") })
    }
    private fun myResources() {
        section("My resources","Keep the things you find helpful in one place.")
        val items=ResourceShelf.read(data)
        if(items.size<ResourceShelf.MAX_ITEMS) content.addView(button("+ Save a resource") { resourceEditor(null) })
        else content.addView(text("Your shelf is full. You can remove something before adding more.",15f,muted))
        content.addView(button(if(resourceFavorites) "Show everything" else "Show favorites",false) { resourceFavorites=!resourceFavorites;render() })
        val visible=items.filter { !resourceFavorites||it.favorite }.sortedByDescending { it.favorite }
        if(visible.isEmpty()) {
            val empty=card()
            empty.addView(text(if(resourceFavorites) "No favorites yet" else "Start your own shelf",19f,ink,true))
            empty.addView(text("A book you want to read, a helpful article, something from therapy, or a tool you want to try.",15f,muted))
        }
        visible.forEach { item ->
            val panel=card()
            panel.addView(text(item.kind.label+(if(item.favorite) " • Favorite" else ""),13f,accent,true))
            panel.addView(text(item.title,19f,ink,true))
            val url=ResourceShelf.webUri(item.url)
            if(url!=null) panel.addView(text(url.host,14f,muted))
            if(item.note.isNotBlank()) panel.addView(text(item.note,15f,ink).apply {maxLines=4;ellipsize=android.text.TextUtils.TruncateAt.END})
            if(url!=null) panel.addView(button("Open link",false) {
                AlertDialog.Builder(this).setTitle("Open this website?")
                    .setMessage("This opens "+url.host+" outside Anchor.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Open") { _,_ ->
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url.toASCIIString())).addCategory(Intent.CATEGORY_BROWSABLE))
                        } catch (_:Exception) { Toast.makeText(this,"Couldn't open this link. You can edit or copy it from your resource.",Toast.LENGTH_LONG).show() }
                    }.show()
            })
            panel.addView(button("Open resource",false) { resourceEditor(item) })
        }
        content.addView(button("Back to my plan",false) { openTab("Plan") })
    }
    private fun resourceEditor(existing:SavedResource?) {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10)) }
        val kinds=ResourceKind.entries
        val initial=existing?.kind?:ResourceKind.ARTICLE
        val selector=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,kinds.map { it.label })
            setSelection(initial.ordinal);minimumHeight=dp(48);contentDescription="Kind of resource"
        }
        wrap.addView(text("What are you saving?",15f,ink,true));wrap.addView(selector)
        val title=edit("Name of the book, article or tool",existing?.title.orEmpty())
        val url=edit("HTTPS link (optional)",existing?.url.orEmpty()).apply { inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }
        val note=edit("Author, notes, or why this matters to you",existing?.note.orEmpty(),true)
        val favorite=CheckBox(this).apply {text="Keep in my favorites";isChecked=existing?.favorite?:false;setTextColor(ink);minHeight=dp(48)}
        wrap.addView(title);wrap.addView(url);wrap.addView(note);wrap.addView(favorite)
        val builder=AlertDialog.Builder(this).setTitle(if(existing==null) "Save a resource" else "My resource")
            .setView(ScrollView(this).apply { addView(wrap) }).setNegativeButton("Cancel",null).setPositiveButton("Save",null)
        if(existing!=null) builder.setNeutralButton("Remove",null)
        val dialog=builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val item=SavedResource(existing?.id?:UUID.randomUUID().toString(),kinds.getOrElse(selector.selectedItemPosition){initial},
                    title.text.toString().trim(),url.text.toString().trim(),note.text.toString().trim(),favorite.isChecked)
                if(item.title.isBlank()||item.title.length>ResourceShelf.MAX_TITLE) {title.error="Use 1–120 characters";return@setOnClickListener}
                if(item.url.isNotEmpty()&&ResourceShelf.webUri(item.url)==null) {url.error="Use a valid https:// link, or leave it blank";return@setOnClickListener}
                if(item.note.length>ResourceShelf.MAX_NOTE) {note.error="Use up to 3000 characters";return@setOnClickListener}
                if(persist { ResourceShelf.write(it,item) }) {dialog.dismiss();resourceFavorites=false;render()}
            }
            if(existing!=null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this).setTitle("Remove this resource?")
                    .setNegativeButton("Keep it",null).setPositiveButton("Remove") { _,_ ->
                        if(persist {ResourceShelf.remove(it,existing.id)}) {dialog.dismiss();render()}
                    }.show()
            }
        }
        dialog.show()
    }
    private fun pickMemoryPhoto() {
        if(importingMemory || !MemoryPhotos.available(data))return
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type="image/*";addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },memoryPhotoRequest)
        } catch (_:Exception) {
            Toast.makeText(this,"Couldn't open your photos.",Toast.LENGTH_LONG).show()
        }
    }
    private fun importMemory(uri:android.net.Uri) {
        if(importingMemory || !MemoryPhotos.available(data))return
        importingMemory=true
        Toast.makeText(this,"Opening your photo…",Toast.LENGTH_SHORT).show()
        Thread({
            val bytes=runCatching { MemoryPhotos.preparePicked(contentResolver,uri) }.getOrNull()
            runOnUiThread {
                importingMemory=false
                if(isFinishing || isDestroyed || tab!="My Anchors")return@runOnUiThread
                if(bytes==null) {
                    Toast.makeText(this,"Couldn't open that photo. Try another one.",Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size)?:return@runOnUiThread
                val wrap=photoView(bitmap,"A small private copy is saved only if you choose Save.","Selected memory photo")
                val caption=edit("A few words about this (optional)")
                wrap.addView(caption)
                val dialog=AlertDialog.Builder(this).setTitle("Keep this memory?")
                    .setView(ScrollView(this).apply { addView(wrap) }).setNegativeButton("Not now",null).setPositiveButton("Save",null).create()
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val value=caption.text.toString().trim()
                        if(value.length>MemoryPhotos.MAX_CAPTION) { caption.error="Keep it under 100 characters";return@setOnClickListener }
                        if(persist { MemoryPhotos.add(it,bytes,value) }) { dialog.dismiss();render() }
                    }
                }
                dialog.show()
            }
        },"anchor-memory-import").start()
    }
    private fun viewMemory(memory:PhotoMemory) {
        val bitmap=MemoryPhotos.read(data,memory.id)?:return
        AlertDialog.Builder(this).setTitle("A little memory")
            .setView(photoView(bitmap,memory.caption,memory.caption.ifBlank { "Personal photo memory" }))
            .setNegativeButton("Close",null).setNeutralButton("Remove") { _,_ ->
                AlertDialog.Builder(this).setTitle("Remove this memory?")
                    .setMessage("Only the copy in Anchor will be removed.")
                    .setNegativeButton("Keep it",null).setPositiveButton("Remove"){_,_->
                        if(persist { MemoryPhotos.remove(it,memory.id) })render()
                    }.show()
            }.show()
    }
    private fun memoryPhotoImage(data:JSONObject,memory:PhotoMemory):ImageView? {
        val bitmap=MemoryPhotos.read(data,memory.id)?:return null
        return ImageView(this).apply {
            setImageBitmap(bitmap);scaleType=ImageView.ScaleType.FIT_CENTER
            contentDescription=memory.caption.ifBlank { "Personal photo memory" }
            layoutParams=LinearLayout.LayoutParams(-1,dp(180))
        }
    }
    private fun myAnchors() {
        section("My Anchors","The things that matter to you, on good days and hard days.")
        val items=PersonalAnchors.read(data)
        if(items.size<PersonalAnchors.MAX_ITEMS) content.addView(button("+ Add something personal") { personalAnchorEditor(null) })
        if(items.isEmpty()) {
            val empty=card()
            empty.addView(text("Start with something that feels like you",19f,ink,true))
            empty.addView(text("A familiar phrase, a funny memory, a note from someone you love, what you believe in, or a reminder of who you want to be.",15f,muted))
        }
        items.forEach { item ->
            val panel=card()
            panel.addView(text(item.kind.label,13f,accent,true))
            panel.addView(text(item.title,20f,ink,true))
            panel.addView(text(item.body,16f,ink))
            if(item.from.isNotBlank()) panel.addView(text("From: "+item.from,14f,muted))
            if(item.onToday) panel.addView(text("May appear on Today",13f,accent))
            panel.addView(button("Edit",false) { personalAnchorEditor(item) }.apply { contentDescription="Edit "+item.title })
        }
        val memories=card()
        memories.addView(text("Little memories",20f,ink,true))
        memories.addView(text("Keep a few photos that mean something to you. Just for you.",15f,muted))
        if(MemoryPhotos.available(data)) memories.addView(button("+ Add a photo") { pickMemoryPhoto() })
        memories.addView(CheckBox(this).apply {
            text="Show a little memory on Today";isChecked=MemoryPhotos.previewEnabled(data);setTextColor(ink);minHeight=dp(48)
            setOnCheckedChangeListener { _,checked -> if(persist { MemoryPhotos.setPreview(it,checked) })render() }
        })
        MemoryPhotos.list(data).forEachIndexed { index,memory ->
            memories.addView(button(memory.caption.ifBlank { "Photo "+(index+1) },false) { viewMemory(memory) })
        }
        content.addView(text("These are your private words and memories. Nothing is shared or sent in a notification.",14f,muted))
        content.addView(button("Back to my plan",false) { openTab("Plan") })
    }
    private fun personalAnchorEditor(existing:PersonalAnchor?) {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10)) }
        wrap.addView(text("What kind of anchor?",15f,ink,true))
        val choices=AnchorKind.entries
        val kind=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,choices.map { it.label })
            setSelection(existing?.kind?.ordinal?:0)
            contentDescription="Kind of personal anchor"
        }
        wrap.addView(kind)
        wrap.addView(text("Give it a name",15f,ink,true))
        val title=edit("A few words",existing?.title.orEmpty())
        wrap.addView(title)
        wrap.addView(text("What do you want to remember?",15f,ink,true))
        val body=edit("Write something meaningful to you",existing?.body.orEmpty(),true)
        wrap.addView(body)
        wrap.addView(text("From someone? (optional)",15f,ink,true))
        val from=edit("Their name, nickname, or leave blank",existing?.from.orEmpty())
        wrap.addView(from)
        val preview=CheckBox(this).apply {
            text="Let this appear on Today";isChecked=existing?.onToday?:false;setTextColor(ink);minHeight=dp(48)
        }
        wrap.addView(preview)
        val builder=AlertDialog.Builder(this).setTitle(if(existing==null) "Add an anchor" else "Edit your anchor")
            .setView(ScrollView(this).apply { addView(wrap) }).setNegativeButton("Cancel",null).setPositiveButton("Save",null)
        if(existing!=null) builder.setNeutralButton("Remove") { _,_ ->
            AlertDialog.Builder(this).setTitle("Remove this anchor?").setMessage("Only this personal note will be removed.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove") { _,_ ->
                    if(persist { PersonalAnchors.remove(it,existing.id) }) render()
                }.show()
        }
        val dialog=builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val item=PersonalAnchor(existing?.id?:UUID.randomUUID().toString(),choices[kind.selectedItemPosition],
                    title.text.toString().trim(),body.text.toString().trim(),from.text.toString().trim(),preview.isChecked)
                if(item.title.isBlank() || item.title.length>PersonalAnchors.MAX_TITLE) { title.error="Use 1–80 characters";return@setOnClickListener }
                if(item.body.isBlank() || item.body.length>PersonalAnchors.MAX_BODY) { body.error="Use 1–1200 characters";return@setOnClickListener }
                if(item.from.length>PersonalAnchors.MAX_FROM) { from.error="Use up to 80 characters";return@setOnClickListener }
                if(persist { PersonalAnchors.write(it,item) }) { dialog.dismiss();render() }
            }
        }
        dialog.show()
    }
    private fun checkInSupportShortcuts() {
        val row=flexibleRow()
        row.addView(button("Reach out",false) { quickReachOut() },flexibleSlot())
        row.addView(button("My safety plan",false) { openTab("My safety plan") },flexibleSlot(true,true))
        content.addView(row)
    }
    private fun chooseGrounding() {
        val cards=GroundingCard.entries
        val heading=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(24),dp(18),dp(24),dp(8))
            addView(text("Take a moment",22f,ink,true))
            addView(text("Try one if it feels right. Stop if it makes you feel worse.",16f,muted))
        }
        ChoiceSheet.show(this, AlertDialog.Builder(this).setCustomTitle(heading)
            .setItems(cards.map { it.label }.toTypedArray()) { _,i -> showGrounding(cards[i],0) }
            .setNeutralButton("Reach out") { _,_ -> quickReachOut() }
            .setNegativeButton("Not now",null))
    }
    private fun showGrounding(card:GroundingCard,index:Int) {
        val step=card.steps.getOrNull(index)?:return
        val last=index==card.steps.lastIndex
        val builder=AlertDialog.Builder(this).setTitle(step.title)
            .setMessage(step.prompt + "\n\nSkip anything. Stop whenever you want.")
            .setNegativeButton("Stop",null)
            .setPositiveButton(if(last) "Done" else "Next") { _,_ ->
                if(!last) showGrounding(card,index+1)
            }
        builder.setNeutralButton(if(index==0) "Other choices" else "Back") { _,_ ->
            if(index==0) chooseGrounding() else showGrounding(card,index-1)
        }.show()
    }
    private fun quickReachOut() {
        ChoiceSheet.show(this, AlertDialog.Builder(this).setTitle("Hey, feel like talking to someone?")
            .setItems(ReachNeed.entries.map { it.label }.toTypedArray()) { _,i ->
                chooseReachPerson(ReachNeed.entries[i],false)
            }.setNegativeButton("Not now",null))
    }
    private fun chooseReachPerson(need:ReachNeed,everyone:Boolean) {
        val people=SupportPeople.read(data)
        val matches=if(everyone) people else need.matches(people)
        if(people.isEmpty()) {
            AlertDialog.Builder(this).setTitle("You don't need the right words")
                .setMessage("You haven't added people to your plan yet. You can still reach out in your usual way, or add someone here. If you need urgent help, follow your care plan or contact emergency services.")
                .setPositiveButton("Open support plan") { _,_ -> supportSituation=null;openTab("Support people") }
                .setNegativeButton("Not now",null).show()
            return
        }
        if(matches.isEmpty()) {
            AlertDialog.Builder(this).setTitle("No one chosen for this yet")
                .setMessage("You can look at everyone you added and choose who feels right.")
                .setPositiveButton("See everyone") { _,_ -> chooseReachPerson(need,true) }
                .setNegativeButton("Back") { _,_ -> quickReachOut() }.show()
            return
        }
        val labels=matches.map { person -> listOf(person.name,person.relationship).filter { it.isNotBlank() }.joinToString(" • ") }.toMutableList()
        if(!everyone && matches.size<people.size) labels.add("See everyone")
        AlertDialog.Builder(this).setTitle(if(everyone || need.situations.isEmpty()) "Who would you like to reach out to?" else "People you chose for this")
            .setItems(labels.toTypedArray()) { _,index ->
                if(index==matches.size) chooseReachPerson(need,true)
                else confirmReachPerson(need,matches[index].id,everyone)
            }.setNegativeButton("Back") { _,_ -> quickReachOut() }.show()
    }
    private fun confirmReachPerson(need:ReachNeed,id:String,everyone:Boolean) {
        val person=SupportPeople.read(data).firstOrNull { it.id==id }?:return
        // Long personal profiles must never push contact actions into a clipped
        // platform button bar. Keep actions first and let the notes expand below.
        val wrap=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(12))
        }
        val scroll=ScrollView(this).apply { addView(wrap) }
        val dialog=AlertDialog.Builder(this).setTitle("Reach out to "+person.name).setView(scroll).create()
        if(person.relationship.isNotBlank())wrap.addView(text(person.relationship,14f,muted).apply {
            maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
        })
        if(SupportContactActions.available(person.phone)) {
            wrap.addView(button("Write a text") { dialog.dismiss();editReachMessage(need,id,everyone) })
            wrap.addView(button("Call",false) {
                dialog.dismiss()
                runCatching { SupportPeople.read(store.read()).firstOrNull { it.id==id } }.getOrNull()
                    ?.takeIf { it.phone==person.phone }?.let { openSupportDialer(it.phone) }
            })
        } else wrap.addView(text("No phone number is saved. You can contact them in your usual way.",14f,muted))
        wrap.addView(button("Choose someone else",false) { dialog.dismiss();chooseReachPerson(need,everyone) })
        val sections=listOf("Relationship" to person.relationship,"What helps" to person.strengths,
            "Keep in mind" to person.boundaries,"Availability" to person.availability)
            .filter { it.second.isNotBlank() }
        if(sections.isNotEmpty()) {
            val details=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;visibility=View.GONE }
            sections.forEach { (heading,body) ->
                details.addView(text(heading,15f,ink,true).apply { setPadding(0,dp(8),0,0) })
                details.addView(text(body,15f,ink))
            }
            var expanded=false
            lateinit var toggle:Button
            toggle=rowLink("About this person") {
                expanded=!expanded
                details.visibility=if(expanded) View.VISIBLE else View.GONE
                toggle.text=if(expanded) "Hide contact notes" else "About this person"
                toggle.contentDescription=if(expanded) "Hide contact notes, expanded" else "About this person, collapsed"
                val icon=AnchorIcon(if(expanded) "ChevronUp" else "ChevronDown",muted,dp(18))
                icon.setBounds(0,0,dp(18),dp(18));toggle.setCompoundDrawablesRelative(null,null,icon,null)
            }
            toggle.contentDescription="About this person, collapsed"
            val icon=AnchorIcon("ChevronDown",muted,dp(18))
            icon.setBounds(0,0,dp(18),dp(18));toggle.setCompoundDrawablesRelative(null,null,icon,null)
            wrap.addView(toggle)
            wrap.addView(details)
        }
        wrap.addView(button("Not now",false) { dialog.dismiss() })
        dialog.show()
    }
    private fun editReachMessage(need:ReachNeed,id:String,everyone:Boolean) {
        val person=SupportPeople.read(data).firstOrNull { it.id==id }?:return
        if(!SupportContactActions.available(person.phone)) return
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10)) }
        var index=kotlin.random.Random.nextInt(need.phrases.size)
        var suggestion=need.phrases[index]
        val body=edit("Say what's on your mind…",suggestion,true)
        wrap.addView(text("To: "+person.name+" • "+person.phone,15f,ink,true))
        wrap.addView(text("Make it your own. You can say as much or as little as you want.",14f,muted))
        need.writingIdea()?.let { wrap.addView(text(it,14f,muted)) }
        wrap.addView(body)
        fun nextSuggestion() {
            index=(index+1)%need.phrases.size
            suggestion=need.phrases[index];body.setText(suggestion)
        }
        wrap.addView(button("Try another wording",false) {
            if(body.text.toString()==suggestion || body.text.isBlank()) nextSuggestion()
            else AlertDialog.Builder(this).setTitle("Replace what you've written?")
                .setMessage("Your current words won't be saved if you replace them.")
                .setNegativeButton("Keep my words",null).setPositiveButton("Replace") { _,_ -> nextSuggestion() }.show()
        })
        wrap.addView(button("Start with a blank message",false) {
            if(body.text.toString()==suggestion || body.text.isBlank()) body.setText("")
            else AlertDialog.Builder(this).setTitle("Clear what you've written?")
                .setNegativeButton("Keep my words",null).setPositiveButton("Clear") { _,_ -> body.setText("") }.show()
        })
        val scroll=ScrollView(this).apply { addView(wrap) }
        val dialog=AlertDialog.Builder(this).setTitle("Let's find the words").setView(scroll)
            .setNegativeButton("Cancel",null).setPositiveButton("Open texting app",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val current=runCatching { SupportPeople.read(store.read()).firstOrNull { it.id==id } }.getOrNull()
                if(current==null || current.phone!=person.phone) {
                    dialog.dismiss();Toast.makeText(this,"Contact details changed. Open your support plan to review.",Toast.LENGTH_LONG).show();return@setOnClickListener
                }
                val message=SupportContactActions.message(current.phone,body.text.toString().trim())
                if(message==null) { body.error="Write a message up to 1200 characters.";return@setOnClickListener }
                try { startActivity(message);dialog.dismiss() } catch (_:android.content.ActivityNotFoundException) {
                    Toast.makeText(this,"No text messaging app available.",Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }
    private fun draftSupportMessage(number:String) {
        val message=SupportContactActions.message(number) ?: return
        try { startActivity(message) } catch (_:android.content.ActivityNotFoundException) {
            Toast.makeText(this,"No text messaging app available.",Toast.LENGTH_LONG).show()
        }
    }
    private fun openSupportDialer(number:String) {
        val dial=SupportContactActions.dial(number) ?: return
        try { startActivity(dial) } catch (_:android.content.ActivityNotFoundException) {
            Toast.makeText(this,"No phone dialer available.",Toast.LENGTH_LONG).show()
        }
    }
    private fun supportContactButtons(panel:LinearLayout,number:String) {
        if(!SupportContactActions.available(number)) return
        val actions=flexibleRow()
        actions.addView(button("Call",false) { openSupportDialer(number) },flexibleSlot())
        actions.addView(button("Write a text",false) { draftSupportMessage(number) },flexibleSlot(true,true))
        panel.addView(actions)
    }
    private fun myCircle() {
        section("My circle","You don't need a reason to say hello.")
        val invite=card(fill=soft)
        invite.addView(text("Anchor friends",21f,ink,true))
        invite.addView(text(if(BuildConfig.CIRCLE_ORIGIN.isEmpty())"Friend requests aren't available in this build. You can still send a text below." else "Invite a friend, accept a request, or send a little note.",14f,muted))
        invite.addView(button("Friends & requests"){startActivity(Intent(this,CircleInviteActivity::class.java))})
        val people=SupportPeople.read(data)
        val reminderSettings=runCatching { ConnectionReminderStore.read(data) }
        val reminders=reminderSettings.getOrDefault(emptyList())
        if(reminderSettings.isFailure)content.addView(text("Catch-up reminders couldn't be opened. Your other tools still work.",14f,warningInk))
        if(reminders.any { it.enabled } && !ConnectionReminders.notificationsAvailable(this)) {
            val status=card()
            status.addView(text("Catch-up notifications are off",16f,ink,true))
            status.addView(button("Turn on catch-up notifications",false) {
                if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),1)
                else openReminderSetting(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID,ConnectionReminders.CHANNEL))
            })
        }
        if(people.isEmpty()) {
            val empty=card(fill=soft)
            empty.addView(text("Phone contacts",20f,ink,true))
            empty.addView(text("Save someone's phone number to reach them using your regular texting app.",15f,muted))
            empty.addView(button("Add a phone contact"){supportPersonEditor(null)})
        } else {
            groupHeading("Send a text")
            content.addView(rowLink("Talk about today") { chooseEverydayConversation() })
            content.addView(text("Choose a person, then a note. Your texting app opens so you can decide whether to send it.",14f,muted))
            people.forEach { person ->
                val panel=card()
                panel.addView(text(person.name,20f,ink,true))
                if(person.relationship.isNotBlank())panel.addView(text(person.relationship,15f,muted))
                if(SupportContactActions.available(person.phone)) {
                    val actions=flexibleRow()
                    actions.addView(button("Send a little note",false){chooseCircleNote(person.id)}.apply {
                        contentDescription="Send a little note to "+person.name
                    },flexibleSlot())
                    actions.addView(button("Catch up",false){chooseEverydayConversation(person.id)}.apply {
                        contentDescription="Catch up with "+person.name
                    },flexibleSlot(true,true))
                    panel.addView(actions)
                } else {
                    panel.addView(text("No phone number saved.",14f,muted))
                    panel.addView(button("Add a phone number",false){supportPersonEditor(person)})
                }
                if(reminderSettings.isSuccess) {
                    val chosen=reminders.filter { it.personId==person.id }
                    if(chosen.isEmpty() && reminders.size<ConnectionReminderStore.LIMIT) {
                        panel.addView(rowLink("Set a catch-up reminder"){connectionReminderEditor(person.id,null)}.apply {
                            contentDescription="Set a catch-up reminder for "+person.name
                        })
                    }
                    chosen.forEach { item ->
                        panel.addView(text(if(item.enabled) localTime(item.at.hour,item.at.minute)+" • "+daysLabel(item.days) else "Catch-up reminder paused",14f,accent,true))
                        panel.addView(text(item.prompt.label,14f,muted))
                        val row=flexibleRow()
                        row.addView(button("Start conversation",false){confirmReachPerson(item.prompt,person.id,false)},flexibleSlot())
                        row.addView(button("Edit reminder",false){connectionReminderEditor(person.id,item.id)},flexibleSlot(true,true))
                        panel.addView(row)
                    }
                }
            }
            content.addView(button("+ Add someone",false){supportPersonEditor(null)})
        }
        content.addView(button("Support people",false){supportSituation=null;openTab("Support people")})
    }
    private fun connectionReminderEditor(personId:String,existingId:String?) {
        val person=SupportPeople.read(data).firstOrNull { it.id==personId }?:return
        val settings=runCatching { ConnectionReminderStore.read(data) }.getOrElse {
            Toast.makeText(this,"Couldn't open catch-up reminders.",Toast.LENGTH_SHORT).show();return
        }
        val existing=settings.firstOrNull { it.id==existingId && it.personId==personId }
        if(existingId!=null && existing==null)return
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(12)) }
        wrap.addView(text("A little time to catch up. It's just a reminder for you; nothing is sent.",15f,muted))
        val choices=listOf(ReachNeed.DAY_SHARE,ReachNeed.DAY_ASK,ReachNeed.DAY_BOTH)
        wrap.addView(text("What would you like to talk about?",15f,ink,true))
        val prompt=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,choices.map { it.label })
            setSelection(choices.indexOf(existing?.prompt?:ReachNeed.DAY_BOTH).coerceAtLeast(0))
            minimumHeight=dp(48)
        }
        wrap.addView(prompt)
        var time=existing?.at?:LocalTime.of(18,0)
        wrap.addView(text("Time",15f,ink,true))
        val timeButton=button(localTime(time.hour,time.minute),false){}
        timeButton.setOnClickListener {
            TimePickerDialog(this,{_,h,m->time=LocalTime.of(h,m);timeButton.text=localTime(h,m)},time.hour,time.minute,
                android.text.format.DateFormat.is24HourFormat(this)).show()
        }
        wrap.addView(timeButton)
        var days=existing?.days?:DailyTask.ALL_DAYS
        wrap.addView(text("Repeat on",15f,ink,true))
        val dayButton=button(daysLabel(days),false){}
        dayButton.setOnClickListener {
            val weekdays=DayOfWeek.entries
            val selected=weekdays.map { it in days }.toBooleanArray()
            val picker=AlertDialog.Builder(this).setTitle("Which days?")
                .setMultiChoiceItems(weekdays.map { it.getDisplayName(java.time.format.TextStyle.FULL,resources.configuration.locales[0]) }.toTypedArray(),selected){_,index,checked->selected[index]=checked}
                .setNegativeButton("Cancel",null).setPositiveButton("Done",null).create()
            picker.setOnShowListener {
                picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val next=weekdays.filterIndexed { index,_->selected[index] }.toSet()
                    if(next.isEmpty())Toast.makeText(this,"Choose at least one day.",Toast.LENGTH_SHORT).show()
                    else {days=next;dayButton.text=daysLabel(days);picker.dismiss()}
                }
            }
            picker.show()
        }
        wrap.addView(dayButton)
        val enabled=CheckBox(this).apply { text="Remind me";isChecked=existing?.enabled?:true;minHeight=dp(48);setTextColor(ink) }
        wrap.addView(enabled)
        wrap.addView(text("If your phone delays a reminder too long, I'll skip it. Missing one won't count against you.",14f,muted))
        val builder=AlertDialog.Builder(this).setTitle("Catch up with "+person.name)
            .setView(ScrollView(this).apply { addView(wrap) }).setNegativeButton("Cancel",null).setPositiveButton("Save",null)
        if(existing!=null)builder.setNeutralButton("Remove",null)
        val dialog=builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val reminder=ConnectionReminder(existing?.id?:UUID.randomUUID().toString(),personId,choices[prompt.selectedItemPosition],time,days,enabled.isChecked)
                if(persist { ConnectionReminderStore.write(it,reminder) }) {
                    if(runCatching { ConnectionReminders.refresh(this,reminder.id) }.isFailure)
                        Toast.makeText(this,"Saved, but the reminder couldn't be scheduled. Reopen Anchor to try again.",Toast.LENGTH_LONG).show()
                    dialog.dismiss();render()
                }
            }
            if(existing!=null)dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this).setMessage("Remove this catch-up reminder? You can still talk whenever you like.")
                    .setNegativeButton("Keep it",null).setPositiveButton("Remove"){_,_->
                        if(persist { ConnectionReminderStore.remove(it,existing.id) }) {
                            runCatching { ConnectionReminders.cancel(this,existing.id,true) }
                            dialog.dismiss();render()
                        }
                    }.show()
            }
        }
        dialog.show()
    }

    private fun chooseEverydayConversation(personId:String?=null) {
        val choices=listOf(ReachNeed.DAY_SHARE,ReachNeed.DAY_ASK,ReachNeed.DAY_BOTH)
        val person=personId?.let { id -> SupportPeople.read(data).firstOrNull { it.id==id } }
        if(personId!=null && person==null) {
            Toast.makeText(this,"That person is no longer in your circle.",Toast.LENGTH_SHORT).show()
            return
        }
        ChoiceSheet.show(this,AlertDialog.Builder(this).setTitle(person?.let { "Catch up with "+it.name } ?: "Let's catch up")
            .setItems(choices.map { it.label }.toTypedArray()) { _,i ->
                if(personId==null) chooseReachPerson(choices[i],false)
                else confirmReachPerson(choices[i],personId,false)
            }
            .setNegativeButton("Not now",null))
    }
    private fun chooseCircleNote(id:String) {
        val person=SupportPeople.read(data).firstOrNull { it.id==id } ?: return
        if(!SupportContactActions.available(person.phone))return
        val quick=QuickNotes(this)
        val saved=runCatching { quick.read() }.getOrElse { emptyList() }
        val choices=CircleSignal.entries.map { it.message }+saved
        fun openText(message:String) {
            val current=runCatching { SupportPeople.read(store.read()).firstOrNull { it.id==id } }.getOrNull()
            if(current==null || current.phone!=person.phone) {
                Toast.makeText(this,"Contact details changed. Check them and try again.",Toast.LENGTH_LONG).show()
                return
            }
            val draft=SupportContactActions.message(current.phone,message)
            if(draft!=null)try { startActivity(draft) } catch (_:android.content.ActivityNotFoundException) {
                Toast.makeText(this,"No text messaging app available.",Toast.LENGTH_LONG).show()
            }
        }
        ChoiceSheet.show(this, AlertDialog.Builder(this).setTitle("A little note to "+person.name)
            .setItems((choices+listOf("Write my own…","Manage saved notes")).toTypedArray()) { _,index ->
                when {
                    index<choices.size->openText(choices[index])
                    index==choices.size->{
                        val field=edit("What do you want to say?","").apply {
                            isSaveEnabled=false
                            filters=arrayOf(android.text.InputFilter.LengthFilter(QuickNotes.MAX_LENGTH))
                        }
                        val box=LinearLayout(this).apply {
                            orientation=LinearLayout.VERTICAL
                            setPadding(24,8,24,8)
                            addView(field)
                        }
                        val save=android.widget.CheckBox(this).apply { text="Save for next time" }
                        box.addView(save)
                        val dialog=AlertDialog.Builder(this).setTitle("A little note").setView(box)
                            .setNegativeButton("Cancel",null).setPositiveButton("Open text",null).create()
                        dialog.setOnShowListener {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                val message=field.text.toString().trim()
                                if(!QuickNotes.valid(message)){field.error="Write a little something first.";return@setOnClickListener}
                                if(save.isChecked && runCatching { quick.save(message) }.isFailure){
                                    Toast.makeText(this,"Couldn't save this note. Uncheck save to send it once, or remove an old note.",Toast.LENGTH_LONG).show()
                                    return@setOnClickListener
                                }
                                dialog.dismiss();openText(message)
                            }
                        }
                        dialog.show()
                    }
                    else->{
                        if(saved.isEmpty())Toast.makeText(this,"No saved notes yet.",Toast.LENGTH_SHORT).show()
                        else AlertDialog.Builder(this).setTitle("Remove a saved note")
                            .setItems(saved.toTypedArray()){_,i->
                                AlertDialog.Builder(this).setMessage("Remove this shortcut from your phone?")
                                    .setNegativeButton("Keep it",null).setPositiveButton("Remove"){_,_->
                                        if(runCatching { quick.remove(saved[i]) }.isFailure)
                                            Toast.makeText(this,"Couldn't remove the note. Try again.",Toast.LENGTH_LONG).show()
                                    }.show()
                            }.setNegativeButton("Done",null).show()
                    }
                }
            }.setNegativeButton("Not now",null))
    }
    private fun supportPeople() {
        section("Support people","Different people can help in different ways. Who feels right for what you need?")
        val people=SupportPeople.read(data)
        content.addView(button("+ Add support person") { supportPersonEditor(null) })
        val filter=card(fill=soft)
        filter.addView(text("What would help right now?",19f,ink,true))
        filter.addView(button(supportSituation?.label ?: "All situations",false) {
            val choices=listOf("All situations")+SupportSituation.entries.map { it.label }
            AlertDialog.Builder(this).setTitle("Choose a situation")
                .setItems(choices.toTypedArray()) { _,i ->
                    supportSituation=if(i==0) null else SupportSituation.entries[i-1];render()
                }.setNegativeButton("Cancel",null).show()
        })
        filter.addView(text("These are the people you've chosen for each situation. You can always see everyone.",13f,muted))
        val matches=SupportPeople.matching(people,supportSituation)
        if(matches.isEmpty()) {
            val empty=card()
            empty.addView(text(if(people.isEmpty()) "Who can you count on?" else "No one chosen for this yet",19f,ink,true))
            empty.addView(text(if(people.isEmpty()) "Think of someone who helps you feel supported. Add what makes them a good person to reach out to." else "It's okay. You can look at everyone or add someone else.",15f,muted))
        }
        matches.forEach { person ->
            val panel=card()
            panel.addView(text(person.name,20f,ink,true))
            if(person.relationship.isNotBlank()) panel.addView(text(person.relationship,15f,muted))
            fun detail(label:String,value:String) {
                if(value.isNotBlank()) {
                    val boundary=label.startsWith("Boundaries")
                    val block=LinearLayout(this).apply {
                        orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(7),dp(10),dp(7))
                        background=surface(if(boundary) warningFill else canvas,10)
                    }
                    block.addView(text(label,13f,if(boundary) warningInk else accent,true))
                    block.addView(text(value,15f,ink))
                    panel.addView(block,LinearLayout.LayoutParams(-1,-2).apply {topMargin=dp(6)})
                }
            }
            detail("Good for",person.situations.joinToString(" • ") { it.label })
            detail("Strengths / what helps",person.strengths)
            detail("Boundaries / when to choose someone else",person.boundaries)
            detail("Availability / preferences",person.availability)
            supportContactButtons(panel,person.phone)
            panel.addView(button("Edit profile",false) { supportPersonEditor(person) })
        }
        content.addView(button("Back to my plan",false) { openTab("Plan") })
        content.addView(text("Your notes stay private. You choose whether to place a call or send a text.",14f,muted))
        content.addView(text("Anchor does not monitor emergencies. Keep urgent contacts and your care plan available outside the app.",14f,muted))
    }
    private fun supportPersonEditor(existing:SupportPerson?) {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10));isFocusableInTouchMode=true }
        fun field(label:String,prompt:String,value:String,multi:Boolean=false):EditText {
            wrap.addView(text(label,15f,ink,true))
            return edit(prompt,value,multi).also { wrap.addView(it) }
        }
        val name=field("Name","Name or nickname",existing?.name.orEmpty())
        val relation=field("Relationship (optional)","Friend, family, therapist…",existing?.relationship.orEmpty(),true).apply {
            minLines=2;maxLines=4;setHorizontallyScrolling(false)
        }
        val phone=field("Phone (optional)","Number for text drafts",existing?.phone.orEmpty()).apply { inputType=InputType.TYPE_CLASS_PHONE }
        wrap.addView(text("What can I reach out about?",17f,ink,true))
        val selected=SupportSituation.entries.associateWith { situation ->
            CheckBox(this).apply {
                text=situation.label;isChecked=existing?.situations?.contains(situation)==true
                minHeight=dp(48);setTextColor(ink);wrap.addView(this)
            }
        }
        val strengths=field("Strengths / what helps","How do I feel supported by this person?",existing?.strengths.orEmpty(),true)
        val boundaries=field("Boundaries / limitations","When might another person be a better fit?",existing?.boundaries.orEmpty(),true)
        val availability=field("Availability / preferences","When and how do they prefer to be contacted?",existing?.availability.orEmpty(),true)
        val scroll=ScrollView(this).apply { addView(wrap) }
        val builder=AlertDialog.Builder(this).setTitle(if(existing==null) "Add support person" else "Edit support person")
            .setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null)
        if(existing!=null) builder.setNeutralButton("Remove") { _,_ ->
            AlertDialog.Builder(this).setTitle("Remove this profile?").setMessage("This removes only this person's profile from your plan.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove") { _,_ ->
                    var removedReminders=emptyList<String>()
                    if(persist { copy ->
                        removedReminders=ConnectionReminderStore.removeForPerson(copy,existing.id)
                        SupportPeople.remove(copy,existing.id);Accountability.clearForPerson(copy,existing.id)
                    }) {
                        removedReminders.forEach { id->runCatching { ConnectionReminders.cancel(this,id,true) } }
                        refreshSupportReminders();render()
                    }
                }.show()
        }
        val dialog=builder.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        wrap.requestFocus()
        dialog.setOnShowListener {
            dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            wrap.requestFocus()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n=name.text.toString().trim()
                val p=phone.text.toString().trim()
                if(n.isBlank()) { name.error="Enter a name";name.requestFocus();return@setOnClickListener }
                if(!SupportPeople.validPhone(p)) { phone.error="Enter a valid phone number";phone.requestFocus();return@setOnClickListener }
                val person=SupportPerson(existing?.id ?: UUID.randomUUID().toString(),n,relation.text.toString(),p,
                    selected.filterValues { it.isChecked }.keys,strengths.text.toString(),boundaries.text.toString(),availability.text.toString())
                if(persist { copy -> SupportPeople.write(copy,person);if(person.phone.isBlank()) Accountability.clearForPerson(copy,person.id) }) { refreshSupportReminders();dialog.dismiss();supportSituation=null;render() }
            }
        }
        dialog.show()
    }
    private fun moodHistory() {
        section("Mood over time","Look back at how you've felt. These are your check-ins, not a diagnosis.")
        val controls=LinearLayout(this)
        listOf(7,30).forEach { days ->
            val item=button("$days days",moodDays==days) { moodDays=days;render() }
            item.isSelected=moodDays==days
            controls.addView(item,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(3);marginEnd=dp(3) })
        }
        content.addView(controls)
        val checks=data.optJSONArray("checkIns")?:JSONArray()
        val samples=(0 until checks.length()).mapNotNull { i ->
            val entry=checks.optJSONObject(i) ?: return@mapNotNull null
            try { MoodSample(Instant.parse(entry.optString("time")),entry.optInt("mood")) }
            catch (_:java.time.format.DateTimeParseException) { null }
        }
        val zone=ZoneId.systemDefault()
        val days=MoodHistory.summarize(samples,LocalDate.now(zone),zone,moodDays)
        val summary=card()
        summary.addView(text("${days.sumOf { it.total }} check-ins",22f,ink,true))
        summary.addView(text("${days.count { it.total>0 }} of $moodDays days with records",15f,muted))
        if(days.none { it.total>0 }) {
            summary.addView(text("No check-ins in this period. Start whenever you're ready.",15f,muted))
            summary.addView(button("Start a check-in",false){openTab("Check-in")})
        }
        if(days.any { it.total>0 }) {
            summary.addView(button(if(moodBreakdown) "Show mood timeline" else "Show feelings breakdown",false) {
                moodBreakdown=!moodBreakdown;render()
            })
        }
        if(days.any { it.total>0 } && moodBreakdown) {
            val chart=card()
            chart.addView(text("Feelings breakdown",20f,ink,true))
            chart.addView(text("Each bar shows its share of recorded check-ins. Days without a record are not counted.",14f,muted))
            val counts=MoodHistory.breakdown(days)
            val total=counts.sum()
            counts.forEachIndexed { index,count ->
                val label=MoodHistory.labels[index]
                chart.addView(text("$label • $count "+if(count==1) "check-in" else "check-ins",15f,ink,true).apply {
                    setPadding(0,dp(6),0,dp(2))
                })
                val track=LinearLayout(this).apply {
                    background=surface(Color.rgb(208,228,224),8)
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                if(count>0)track.addView(View(this).apply { background=surface(accent,8) },
                    LinearLayout.LayoutParams(0,-1,count.toFloat()))
                if(count<total)track.addView(View(this),LinearLayout.LayoutParams(0,-1,(total-count).toFloat()))
                chart.addView(track,LinearLayout.LayoutParams(-1,dp(12)).apply { topMargin=dp(2);bottomMargin=dp(6) })
            }
        }
        if(days.any { it.total>0 } && !moodBreakdown) {
            val calendar=card()
            calendar.addView(text("Mood timeline",20f,ink,true))
            calendar.addView(text("A dot is one check-in. Numbers show repeated feelings on the same day. Blank spaces mean no record.",14f,muted))
            val labels=MoodHistory.labels
            val columns=AnchorLayout.calendarColumns(resources.configuration.screenWidthDp,resources.configuration.fontScale)
            val labelWidth=if(stackRows()) dp(96) else dp(76)
            val weeks=days.asReversed().chunked(columns).map { it.asReversed() }
            val shortDate=DateTimeFormatter.ofPattern("MMM d")
            for(week in weeks) {
                calendar.addView(text(week.first().date.format(shortDate)+" – "+week.last().date.format(shortDate),14f,accent,true).apply {
                    setPadding(0,dp(10),0,dp(4))
                })
                val headings=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
                headings.addView(text("Feeling",12f,muted,true),LinearLayout.LayoutParams(labelWidth,-2))
                for(day in week) {
                    val dateLabel=text(day.date.dayOfMonth.toString(),12f,ink,true).apply { gravity=Gravity.CENTER;contentDescription=day.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) }
                    headings.addView(dateLabel,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(1);marginEnd=dp(1) })
                }
                calendar.addView(headings)
                for(mood in 4 downTo 0) {
                    val row=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
                    row.addView(text(labels[mood],12f,ink),LinearLayout.LayoutParams(labelWidth,-2))
                    week.forEach { day ->
                        val count=day.counts[mood]
                        val cell=text(if(count==0) "" else if(count==1) "●" else if(count>99) "99+" else count.toString(),
                            if(count==1) 21f else 12f,accent,true).apply {
                            gravity=Gravity.CENTER;minHeight=dp(34)
                            if(count>1)background=surface(soft,16)
                            contentDescription=day.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))+", "+labels[mood]+": $count check-ins"
                        }
                        row.addView(cell,LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=dp(1);marginEnd=dp(1);topMargin=dp(2)})
                    }
                    calendar.addView(row)
                    calendar.addView(View(this).apply { setBackgroundColor(Color.rgb(218,232,226)) },
                        LinearLayout.LayoutParams(-1,dp(1)))
                }
                val totals=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
                totals.addView(text("Recorded",12f,muted,true),LinearLayout.LayoutParams(labelWidth,-2))
                week.forEach { day ->
                    totals.addView(text(if(day.total==0) "–" else if(day.total>99) "99+" else day.total.toString(),12f,ink,true).apply {
                        gravity=Gravity.CENTER; contentDescription=day.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))+", ${day.total} total check-ins"
                    },LinearLayout.LayoutParams(0,-2,1f))
                }
                calendar.addView(totals)
            }
        }
        val panel=card()
        panel.addView(text("Daily feelings",19f,ink,true))
        panel.addView(text("Tap a dated entry to look back at what you recorded.",14f,muted))
        val labels=MoodHistory.labels
        days.asReversed().forEach { day ->
            val date=day.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
            val row=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(0,dp(10),0,dp(8)) }
            if(day.total==0) {
                row.addView(text(date,16f,ink,true))
                row.addView(text("No check-ins",14f,muted))
            } else {
                row.addView(rowLink(date){viewMoodDay(day.date,zone)}.apply {
                    contentDescription="View check-ins for "+day.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
                    setTypeface(typeface,Typeface.BOLD)
                })
                val range=if(day.lowest==day.highest) labels[day.lowest!!-1] else labels[day.lowest!!-1]+" to "+labels[day.highest!!-1]
                row.addView(text("$range • ${day.total} recorded",14f,muted))
            }
            panel.addView(row)
            panel.addView(View(this).apply { setBackgroundColor(Color.rgb(218,232,226)) },LinearLayout.LayoutParams(-1,dp(1)))
        }
        content.addView(button("Back to History",false){openTab("History")})
    }
    private fun viewMoodDay(day:LocalDate,zone:ZoneId) {
        val entries=data.optJSONArray("checkIns")?:JSONArray()
        val selected=(0 until entries.length()).mapNotNull { index ->
            val entry=entries.optJSONObject(index)?:return@mapNotNull null
            val mood=entry.optInt("mood")
            val time=runCatching { Instant.parse(entry.optString("time")) }.getOrNull()?:return@mapNotNull null
            if(mood !in 1..5 || time.atZone(zone).toLocalDate()!=day) return@mapNotNull null
            Triple(time,mood,entry.optString("note"))
        }.sortedBy { it.first }
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(12)) }
        if(selected.isEmpty())wrap.addView(text("No check-ins recorded.",16f,muted))
        else selected.forEach { (time,mood,note) ->
            val panel=card(wrap)
            panel.addView(text(time.atZone(zone).toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),14f,muted))
            panel.addView(text(MoodHistory.labels[mood-1],20f,accent,true))
            if(note.isNotBlank())panel.addView(text(note,16f,ink))
        }
        val dialog=AlertDialog.Builder(this).setTitle(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)))
            .setView(ScrollView(this).apply { addView(wrap) }).setPositiveButton("Close",null).create()
        if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    private fun consistencySummary(moodOnly:Boolean):ConsistencySummary {
        val zone=ZoneId.systemDefault()
        fun dates(key:String,valid:(JSONObject)->Boolean):List<Instant> {
            val entries=data.optJSONArray(key)?:JSONArray()
            return (0 until entries.length()).mapNotNull { i ->
                val item=entries.optJSONObject(i)?:return@mapNotNull null
                if(!valid(item)) return@mapNotNull null
                runCatching { Instant.parse(item.optString("time")) }.getOrNull()
            }
        }
        val checkIns=dates("checkIns") { it.optInt("mood") in 1..5 }
        val responses=if(moodOnly) emptyList() else dates("responseLog") { item -> Response.entries.any { it.name==item.optString("status") } }
        return Consistency.summarize(checkIns+responses,LocalDate.now(zone),zone)
    }
    private fun consistency() {
        section("My progress","Showing up matters, whatever kind of day you're having.")
        fun streakCard(label:String,summary:ConsistencySummary) {
            val panel=card()
            panel.addView(text(label,19f,ink,true))
            val numbers=LinearLayout(this)
            listOf("Current streak" to summary.current,"Personal best" to summary.longest).forEach { (title,count) ->
                val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(8),dp(6),dp(8),dp(6));background=surface(canvas,12) }
                column.addView(text("$count days",22f,accent,true))
                column.addView(text(title,13f,muted))
                numbers.addView(column,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(3);marginEnd=dp(3) })
            }
            panel.addView(numbers)
            panel.addView(text("Last 7 days • ${summary.recent.count { it.second }} recorded",14f,muted))
            val row=LinearLayout(this)
            summary.recent.forEach { (date,recorded) ->
                val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(0,dp(6),0,dp(6)) }
                val dayLabel=date.format(DateTimeFormatter.ofPattern("EEE"))
                column.addView(text(dayLabel.take(2),12f,muted).apply { gravity=Gravity.CENTER })
                column.addView(text(if(recorded) "✓" else "·",17f,if(recorded) Color.WHITE else muted,true).apply {
                    gravity=Gravity.CENTER;background=surface(if(recorded) accent else canvas,8)
                    layoutParams=LinearLayout.LayoutParams(-1,dp(32)).apply { topMargin=dp(3) }
                })
                column.contentDescription="$dayLabel ${date.dayOfMonth}, "+if(recorded) "recorded" else "no record"
                row.addView(column,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(2);marginEnd=dp(2) })
            }
            panel.addView(row)
            panel.addView(text("${summary.totalDays} days recorded in total",14f,muted))
        }
        streakCard("Days I recorded something",consistencySummary(false))
        streakCard("Days I checked in with myself",consistencySummary(true))
        val preferences=card()
        val option=CheckBox(this).apply {
            text="Show streak on Today";isChecked=data.optBoolean("showConsistency",true);setTextColor(ink);minHeight=dp(48)
        }
        option.setOnCheckedChangeListener { _,checked ->
            if(!persist { it.put("showConsistency",checked) }) render()
        }
        preferences.addView(option)
        preferences.addView(text("Every honest answer counts, even skipped, unsure or not taken. A streak isn't a measure of medication adherence. Missing a day doesn't erase the work you've put in.",14f,muted))
        content.addView(button("Back to History",false){openTab("History")})
    }
    private fun myNotebooks() {
        val entries=JournalEntries.read(data)
        val starterPages=StarterPrompts.read(data)
        val references=starterPages.filter { it.reference }
        val custom=CustomNotebooks.read(data)
        val selectedNotebook=custom.firstOrNull { it.id==customNotebookFilter }
        if(selectedNotebook==null)customNotebookFilter=null
        if(notebookShelfSelected()) {
            section("My notebooks","Choose a notebook to read or write in.")
            val unfinished=runCatching { journalDraftStore.read() }
            unfinished.getOrNull()?.let { draft ->
                val panel=card(fill=soft)
                panel.addView(text("An unfinished page",18f,ink,true))
                panel.addView(button("Continue writing"){journalEditor(null,resumed=draft)})
            }
            if(unfinished.isFailure)content.addView(text("Your unfinished page couldn't be opened. Your saved pages are separate.",14f,warningInk))
            if(entries.size<JournalEntries.MAX_ENTRIES)content.addView(button("Write a page"){journalEditor(null)})
            val browse=flexibleRow()
            browse.addView(button("Find a page",false){notebookSearch(true)},flexibleSlot())
            browse.addView(button("All pages",false){allNotebookPages=true;render()},flexibleSlot(true,true))
            content.addView(browse,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
            if(entries.any { it.writeOnPaper })content.addView(rowLink("Write down later"){allNotebookPages=true;paperFilter=true;render()})
            fun shelfBook(parent:LinearLayout,label:String,pages:Int,index:Int,action:()->Unit) {
                val covers=listOf(soft,Color.rgb(235,233,247),Color.rgb(251,239,220),Color.rgb(232,241,227),Color.rgb(240,232,237))
                val coverColor=covers[index % covers.size]
                val cover=LinearLayout(this).apply {
                    orientation=LinearLayout.VERTICAL
                    background=surface(coverColor,12,Color.rgb(196,215,210))
                    setPadding(dp(8),dp(2),dp(6),dp(if(pages==0) 2 else 5))
                }
                val open=button(label,false,action).apply {
                    gravity=Gravity.START or Gravity.CENTER_VERTICAL
                    background=RippleDrawable(ColorStateList.valueOf(Color.argb(42,18,109,112)),surface(Color.TRANSPARENT,12),null)
                    setTextColor(ink);textSize=16f;setTypeface(typeface,Typeface.BOLD)
                    val icon=AnchorIcon("Notebooks",accent,dp(26))
                    icon.setBounds(0,0,dp(26),dp(26))
                    val arrow=AnchorIcon("Chevron",muted,dp(18));arrow.setBounds(0,0,dp(18),dp(18))
                    setCompoundDrawablesRelative(icon,null,arrow,null)
                    compoundDrawablePadding=dp(10)
                    contentDescription="$label, $pages "+if(pages==1) "page" else "pages"
                    minHeight=dp(48)
                    layoutParams=LinearLayout.LayoutParams(-1,-2)
                }
                cover.addView(open)
                // Empty covers are compact; their zero count is still announced by the open button.
                // Only populated books need a visible count. Keep the full title as a wrapping button.
                if(pages>0)cover.addView(text("$pages "+if(pages==1) "page" else "pages",13f,muted).apply {
                    setPadding(dp(52),0,dp(8),dp(2))
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setOnClickListener { action() }
                })
                parent.addView(cover,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6) })
            }
            val own=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            content.addView(own)
            groupHeading("Your notebooks",own)
            if(custom.size<CustomNotebooks.LIMIT)own.addView(button("+ New notebook",false){customNotebookEditor(null)})
            if(custom.isEmpty())own.addView(text("Make a notebook for anything that matters to you.",14f,muted))
            custom.forEachIndexed { index,n ->
                shelfBook(own,n.name,entries.count { it.notebookId==n.id }+references.count { it.notebookId==n.id },index) { customNotebookFilter=n.id;notebookFilter=null;showWritingIdeas=false;render() }
            }
            val builtIn=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            content.addView(builtIn)
            groupHeading("More notebooks",builtIn)
            NotebookKind.entries.forEachIndexed { index,kind ->
                shelfBook(builtIn,kind.label,entries.count { it.kind==kind&&it.notebookId.isBlank() }+references.count { it.kind==kind&&it.notebookId.isBlank() },index) {
                    notebookFilter=kind;customNotebookFilter=null;showWritingIdeas=false;render()
                }
            }
            if(entries.none { it.writeOnPaper })content.addView(rowLink("Write down later"){allNotebookPages=true;paperFilter=true;render()})
            content.addView(text("A digital notebook for whenever you need it. You can still write things out on paper when that helps.",14f,muted))
            return
        }
        val heading=selectedNotebook?.name ?: notebookFilter?.label ?: if(paperFilter) "Write down later" else "All pages"
        section(heading)
        if(entries.size<JournalEntries.MAX_ENTRIES)content.addView(button("+ New page"){journalEditor(null)})
        else content.addView(text("Your notebook collection is full. You can still edit or remove a page.",15f,muted))
        val inBook=selectedNotebook!=null||notebookFilter!=null
        val find=flexibleRow()
        find.addView(button(if(notebookQuery.isBlank()) "Find a page" else "Change search",false){notebookSearch(false)},flexibleSlot())
        if(notebookQuery.isNotBlank())find.addView(button("Clear search",false){notebookQuery="";render()},flexibleSlot(true,true))
        content.addView(find)
        val prompts=starterPages.filter {
            !it.reference&&(if(selectedNotebook!=null) it.notebookId==selectedNotebook.id else if(notebookFilter!=null) it.notebookId.isBlank()&&it.kind==notebookFilter else false)
        }
        if(inBook && prompts.isNotEmpty()) {
            val panel=card(fill=soft)
            panel.addView(button(if(showWritingIdeas) "Hide writing ideas" else "Writing ideas (${prompts.size})",false){showWritingIdeas=!showWritingIdeas;render()})
            if(showWritingIdeas)prompts.forEach { p ->
                panel.addView(button(p.title,false) {
                    AlertDialog.Builder(this).setTitle(p.title).setMessage(p.prompt)
                        .setNegativeButton("Close",null)
                        .setNeutralButton("Edit idea"){_,_->editStarterPrompt(p)}
                        .setPositiveButton("Write about it"){_,_->if(entries.size<JournalEntries.MAX_ENTRIES)journalEditor(null,p)}.show()
                })
            }
        }
        val scopedReferences=if(paperFilter)emptyList() else references.filter {
            if(selectedNotebook!=null)it.notebookId==selectedNotebook.id
            else notebookFilter==null||(it.notebookId.isBlank()&&it.kind==notebookFilter)
        }
        val visibleReferences=StarterPrompts.searchReferences(scopedReferences,custom,notebookQuery)
        if(visibleReferences.isNotEmpty()){
            groupHeading("Reference pages")
            visibleReferences.forEach { p->
                val tile=card()
                tile.addView(text(p.title,18f,ink,true))
                tile.addView(text(p.prompt,15f,muted).apply {maxLines=4;ellipsize=android.text.TextUtils.TruncateAt.END})
                tile.addView(button("Read reference",false){
                    val dialog=AlertDialog.Builder(this).setTitle(p.title).setMessage(p.prompt)
                        .setNegativeButton("Close",null)
                        .setNeutralButton("Edit reference"){_,_->editStarterPrompt(p)}
                        .setPositiveButton("Write about it"){_,_->if(entries.size<JournalEntries.MAX_ENTRIES)journalEditor(null,p)}.create()
                    if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    dialog.show()
                    if(!ScreenPrivacy.allows(this))dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                })
            }
        }
        val scoped=entries.filter { (if(selectedNotebook!=null) it.notebookId==selectedNotebook.id else notebookFilter==null || (it.kind==notebookFilter && it.notebookId.isBlank())) && (!paperFilter || it.writeOnPaper) }
        val visible=JournalEntries.search(scoped,custom,notebookQuery).sortedByDescending { it.created }
        val matchedCount=visible.size+visibleReferences.size
        if(notebookQuery.isNotBlank())content.addView(text("$matchedCount ${if(matchedCount==1) "page found" else "pages found"}",14f,muted))
        if(visible.isEmpty()&&visibleReferences.isEmpty()) {
            val empty=card()
            empty.addView(text(if(notebookQuery.isNotBlank()) "No pages found" else if(paperFilter) "Nothing to write down yet" else "Your first page is waiting",19f,ink,true))
            empty.addView(text(if(notebookQuery.isNotBlank()) "Try a different word, or clear your search to see every page here." else if(paperFilter) "You can mark any page to write in your paper notebook later." else "Tap New page and write whatever you want. Come back and edit it whenever you need.",15f,muted))
        }
        visible.forEach { entry ->
            val tile=card()
            tile.addView(text(if(inBook) readableTime(entry.created.toString()) else (custom.firstOrNull { it.id==entry.notebookId }?.name ?: entry.kind.label)+" • "+readableTime(entry.created.toString()),13f,accent,true))
            if(entry.title.isNotBlank())tile.addView(text(entry.title,18f,ink,true))
            tile.addView(text(entry.body,15f,ink).apply {maxLines=4;ellipsize=android.text.TextUtils.TruncateAt.END})
            if(entry.writeOnPaper) {
                tile.addView(text("Write this down later",13f,accent))
                tile.addView(button("I wrote it down",false){if(persist { JournalEntries.paper(it,entry.id,false) })render()})
            }
            tile.addView(button("Open page",false){journalEditor(entry)})
        }
        if(inBook) {
            if(starterPages.size<StarterPrompts.LIMIT){
                content.addView(button("+ Add reference page",false){editStarterPrompt(StarterPrompt(UUID.randomUUID().toString(),notebookFilter?:NotebookKind.OTHER,"","",customNotebookFilter.orEmpty(),true))})
                content.addView(button("+ Add writing idea",false){editStarterPrompt(StarterPrompt(UUID.randomUUID().toString(),notebookFilter?:NotebookKind.OTHER,"","",customNotebookFilter.orEmpty()))})
            }
            selectedNotebook?.let { n -> content.addView(button("Edit notebook name",false){customNotebookEditor(n)}) }
        }
        content.addView(button("All notebooks",false){resetNotebookView();render()})
    }
    private fun notebookSearch(fromShelf:Boolean) {
        val field=edit("Words from your page",notebookQuery).apply {
            filters=arrayOf(android.text.InputFilter.LengthFilter(200));isSaveEnabled=false
        }
        AlertDialog.Builder(this).setTitle("Find a page")
            .setView(field).setNegativeButton("Cancel",null)
            .setPositiveButton("Search"){_,_->
                if(fromShelf){resetNotebookView();allNotebookPages=true}
                notebookQuery=field.text.toString().trim()
                render()
            }.show()
    }
    private fun customNotebookEditor(existing:CustomNotebook?) {
        val name=edit("Notebook name",existing?.name.orEmpty())
        val builder=AlertDialog.Builder(this).setTitle(if(existing==null) "A notebook for you" else "Edit notebook")
            .setView(name).setNegativeButton("Cancel",null).setPositiveButton("Save",null)
        if(existing!=null) builder.setNeutralButton("Remove notebook",null)
        val dialog=builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n=CustomNotebook(existing?.id?:UUID.randomUUID().toString(),name.text.toString().trim())
                if(!CustomNotebooks.valid(n)||CustomNotebooks.read(data).any { it.id!=n.id&&it.name.equals(n.name,true) }||NotebookKind.entries.any { it.label.equals(n.name,true) }) {
                    name.error="Choose a new name, up to 100 characters";return@setOnClickListener
                }
                if(persist { CustomNotebooks.write(it,n) }) {
                    resetNotebookView();customNotebookFilter=n.id;dialog.dismiss();render()
                }
            }
            if(existing!=null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this).setTitle("Remove this notebook?")
                    .setMessage("Your writing stays in Anything else. Only the notebook name is removed.")
                    .setNegativeButton("Keep it",null).setPositiveButton("Remove") { _,_ ->
                        if(persist { CustomNotebooks.remove(it,existing.id) }) {resetNotebookView();dialog.dismiss();render()}
                    }.show()
            }
        }
        dialog.show()
    }
    private fun editStarterPrompt(p:StarterPrompt) {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10)) }
        val title=edit("Title",p.title)
        val prompt=edit(if(p.reference)"Reference text" else "Question or idea",p.prompt,true)
        val reference=CheckBox(this).apply {text="Keep as a reference page";isChecked=p.reference;minHeight=dp(48);setTextColor(ink)}
        val custom=CustomNotebooks.read(data)
        val notebooks=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("General writing idea")+custom.map { it.name })
            setSelection(custom.indexOfFirst { it.id==p.notebookId }+1)
            minimumHeight=dp(48)
        }
        wrap.addView(title);wrap.addView(prompt);wrap.addView(reference);wrap.addView(text("Notebook",15f,ink,true));wrap.addView(notebooks)
        val dialog=AlertDialog.Builder(this).setTitle(if(p.reference)"Edit reference page" else "Make this idea yours")
            .setView(ScrollView(this).apply { addView(wrap) }).setNegativeButton("Cancel",null)
            .setNeutralButton("Remove",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val t=title.text.toString().trim(); val v=prompt.text.toString().trim()
                if(t.isBlank()||t.length>JournalEntries.MAX_TITLE||v.isBlank()||v.length>2000) {
                    prompt.error="Add a title and text up to 2000 characters";return@setOnClickListener
                }
                if(persist { copy ->
                    val destination=custom.getOrNull(notebooks.selectedItemPosition-1)
                    val next=p.copy(title=t,prompt=v,kind=if(destination==null) p.kind else NotebookKind.OTHER,notebookId=destination?.id.orEmpty(),reference=reference.isChecked)
                    if(StarterPrompts.read(copy).any { it.id==p.id }) StarterPrompts.update(copy,next) else StarterPrompts.add(copy,next)
                }) {dialog.dismiss();render()}
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this).setTitle(if(p.reference)"Remove this reference page?" else "Remove this writing idea?")
                    .setNegativeButton("Keep",null).setPositiveButton("Remove") { _,_ ->
                        if(persist { StarterPrompts.remove(it,p.id) }) {dialog.dismiss();render()}
                    }.show()
            }
        }
        dialog.show()
    }
    private fun journalEditor(existing:JournalEntry?,starterPrompt:StarterPrompt?=null,resumed:JournalDraft?=null) {
        if(resumed==null) {
            val pending=runCatching { journalDraftStore.read() }
            if(pending.isFailure) {
                AlertDialog.Builder(this).setTitle("Unfinished page unavailable")
                    .setMessage("Your saved pages are separate. To open a new editor, you can remove the unavailable unfinished copy.")
                    .setNegativeButton("Keep it",null).setPositiveButton("Remove unfinished copy"){_,_->
                        if(clearJournalDraft())journalEditor(existing,starterPrompt)
                    }.show()
                return
            }
            pending.getOrNull()?.let { draft ->
                AlertDialog.Builder(this).setTitle("Pick up where you left off?")
                    .setMessage("You have an unfinished page. Continue writing, or discard it before opening another page.")
                    .setNegativeButton("Not now",null)
                    .setNeutralButton("Discard"){_,_->
                        AlertDialog.Builder(this).setTitle("Discard unfinished writing?")
                            .setMessage("Your saved pages won't change.")
                            .setNegativeButton("Keep it",null).setPositiveButton("Discard"){_,_->
                                if(clearJournalDraft())journalEditor(existing,starterPrompt)
                            }.show()
                    }
                    .setPositiveButton("Continue writing"){_,_->journalEditor(null,resumed=draft)}.show()
                return
            }
        }
        val base=resumed?.original ?: existing
        val pageId=resumed?.page?.id ?: existing?.id ?: UUID.randomUUID().toString()
        val created=resumed?.page?.created ?: existing?.created ?: Instant.now()
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10)) }
        val kinds=NotebookKind.entries
        val custom=CustomNotebooks.read(data)
        val initialKind=resumed?.page?.kind ?: existing?.kind ?: starterPrompt?.kind ?: notebookFilter ?: NotebookKind.DAILY
        val initialNotebook=if(resumed!=null)resumed.page.notebookId.takeIf { it.isNotBlank() } else existing?.notebookId?.takeIf { it.isNotBlank() } ?: starterPrompt?.notebookId?.takeIf { it.isNotBlank() } ?: if(existing==null && starterPrompt==null) customNotebookFilter else null
        val initialPosition=custom.indexOfFirst { it.id==initialNotebook }.let { if(it>=0) kinds.size+it else initialKind.ordinal }
        val selector=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,kinds.map { it.label }+custom.map { it.name })
            setSelection(initialPosition)
            minimumHeight=dp(48)
        }
        wrap.addView(text("In my notebook",15f,ink,true));wrap.addView(selector)
        val title=edit("Title (optional)",resumed?.page?.title ?: existing?.title ?: starterPrompt?.title.orEmpty()).apply { isSaveEnabled=false;filters=arrayOf(android.text.InputFilter.LengthFilter(JournalEntries.MAX_TITLE)) }
        val hintDay=LocalDate.now().toEpochDay()
        fun writingHint(position:Int)=WritingPrompts.journal(kinds.getOrNull(position) ?: NotebookKind.OTHER,hintDay)
        val body=edit(writingHint(initialPosition),resumed?.page?.body ?: existing?.body.orEmpty(),true).apply {
            minLines=10;isSaveEnabled=false;setHorizontallyScrolling(false);filters=arrayOf(android.text.InputFilter.LengthFilter(JournalEntries.MAX_BODY))
        }
        val prompt=text(starterPrompt?.prompt ?: initialKind.prompt,14f,muted)
        selector.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) {
                prompt.text=if(starterPrompt!=null && position==initialPosition) starterPrompt.prompt else kinds.getOrNull(position)?.prompt ?: "What would you like to remember?"
                body.hint=writingHint(position) // Change only the empty-field hint, never the draft.
            }
            override fun onNothingSelected(parent:AdapterView<*>?) {}
        }
        wrap.addView(title);if(starterPrompt!=null)wrap.addView(prompt);wrap.addView(body)
        val paperLater=CheckBox(this).apply {
            text="Write this in my paper journal later";isChecked=resumed?.page?.writeOnPaper?:existing?.writeOnPaper?:false;minHeight=dp(48);setTextColor(ink)
        }
        wrap.addView(paperLater)
        if(initialNotebook!=null && custom.none { it.id==initialNotebook })wrap.addView(text("That notebook is no longer available. Choose where to keep your page.",14f,warningInk))
        wrap.addView(text("Unfinished writing stays on this phone. Save the page when you want it in your notebook and backups.",14f,muted))
        val scroll=ScrollView(this).apply { addView(wrap) }
        val builder=AlertDialog.Builder(this).setTitle(if(base==null) "New page" else "Edit page")
            .setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save page",null)
        if(base!=null) builder.setNeutralButton("Delete",null)
        val dialog=builder.create()
        dialog.setCanceledOnTouchOutside(false)
        val originalTitle=title.text.toString();val originalBody=body.text.toString();val originalPaper=paperLater.isChecked
        var hadDraft=resumed!=null
        var lastDraft=resumed
        var warned=false
        val handler=Handler(Looper.getMainLooper())
        fun snapshot():JournalDraft {
            val destination=custom.getOrNull(selector.selectedItemPosition-kinds.size)
            return JournalDraft(JournalEntry(pageId,kinds.getOrElse(selector.selectedItemPosition){NotebookKind.OTHER},
                title.text.toString(),body.text.toString(),created,paperLater.isChecked,destination?.id.orEmpty()),base)
        }
        fun changed()=title.text.toString()!=originalTitle||body.text.toString()!=originalBody||paperLater.isChecked!=originalPaper||selector.selectedItemPosition!=initialPosition
        fun keepDraft():Boolean {
            if(!changed()&&!hadDraft)return true
            val current=snapshot()
            if(lastDraft==current)return true
            return try {
                journalDraftStore.write(current);lastDraft=current;hadDraft=true;warned=false;true
            }catch(_:Exception) {
                if(!warned)Toast.makeText(this,"Couldn't keep this unfinished page. Save it before leaving.",Toast.LENGTH_LONG).show()
                warned=true;false
            }
        }
        val pendingWrite=Runnable { keepDraft() }
        fun scheduleDraft() {handler.removeCallbacks(pendingWrite);handler.postDelayed(pendingWrite,400)}
        val watcher=object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){scheduleDraft()}
            override fun afterTextChanged(s:android.text.Editable?) {}
        }
        title.addTextChangedListener(watcher);body.addTextChangedListener(watcher)
        paperLater.setOnCheckedChangeListener { _,_->scheduleDraft() }
        val priorSelector=selector.onItemSelectedListener
        selector.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) {
                priorSelector?.onItemSelected(parent,view,position,id);scheduleDraft()
            }
            override fun onNothingSelected(parent:AdapterView<*>?) {}
        }
        fun leavePage() {
            if(!changed()&&!hadDraft)dialog.dismiss()
            else AlertDialog.Builder(this).setTitle("Keep this unfinished page?")
                .setMessage("You can come back to it from My notebooks. Your saved pages won't change.")
                .setNegativeButton("Keep writing",null)
                .setNeutralButton("Discard"){_,_->if(!hadDraft||clearJournalDraft()){dialog.dismiss();render()}}
                .setPositiveButton("Keep draft"){_,_->if(keepDraft()){dialog.dismiss();render()}}.show()
        }
        dialog.setOnKeyListener { _,keyCode,event ->
            if(keyCode==KeyEvent.KEYCODE_BACK && event.action==KeyEvent.ACTION_UP) {leavePage();true} else false
        }
        dialog.setOnDismissListener { handler.removeCallbacks(pendingWrite);flushJournalDraft=null }
        dialog.setOnShowListener {
            flushJournalDraft={handler.removeCallbacks(pendingWrite);keepDraft();Unit}
            dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { leavePage() }
            fun finishSaved(draft:JournalDraft) {
                if(hadDraft)clearJournalDraft()
                dialog.dismiss();resetNotebookView()
                customNotebookFilter=draft.page.notebookId.takeIf { it.isNotBlank() }
                notebookFilter=if(customNotebookFilter==null)draft.page.kind else null;render()
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val draft=snapshot().let { it.copy(page=it.page.copy(title=it.page.title.trim(),body=it.page.body.trim())) }
                if(!JournalEntries.valid(draft.page)) { body.error="Write something before saving your page.";return@setOnClickListener }
                if(!JournalDrafts.canCommit(data,draft)) {
                    AlertDialog.Builder(this).setTitle("Your saved page has changed")
                        .setMessage("Keep this writing as a new page instead? The original will stay unchanged.")
                        .setNegativeButton("Keep editing",null).setPositiveButton("Save as new page"){_,_->
                            val fresh=JournalDraft(draft.page.copy(id=UUID.randomUUID().toString(),created=Instant.now()))
                            if(persist { JournalDrafts.commit(it,fresh) })finishSaved(fresh)
                        }.show()
                    return@setOnClickListener
                }
                if(persist { JournalDrafts.commit(it,draft) })finishSaved(draft)
            }
            if(base!=null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this).setTitle("Delete this entry?")
                    .setMessage("This removes the saved journal entry and its unfinished changes from Anchor.")
                    .setNegativeButton("Keep it",null)
                    .setPositiveButton("Delete") { _,_ ->
                        if(JournalEntries.read(data).firstOrNull { it.id==base.id }!=base) {
                            Toast.makeText(this,"The saved page has changed. Keep your writing as a new page instead.",Toast.LENGTH_LONG).show()
                        }else if(persist { JournalEntries.remove(it,base.id) }) { if(hadDraft)clearJournalDraft();dialog.dismiss();render() }
                    }.show()
            }
        }
        dialog.show()
    }
    private fun clearJournalDraft():Boolean=try {
        journalDraftStore.clear();true
    }catch(_:Exception) {
        Toast.makeText(this,"Couldn't remove the unfinished copy. Your saved pages are separate.",Toast.LENGTH_LONG).show();false
    }
    private fun history() {
        section("History","Look back at your check-ins and routines.")
        content.addView(button("My notebooks",false) { openTab("My notebooks") })
        val insights=flexibleRow()
        insights.addView(button("Mood over time",false) { openTab("Mood history") },flexibleSlot())
        insights.addView(button("My progress",false) { openTab("Consistency") },flexibleSlot(true,true))
        content.addView(insights,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
        val log=data.optJSONArray("responseLog")?:JSONArray()
        val checks=data.optJSONArray("checkIns")?:JSONArray()
        val all=mutableListOf<Pair<Boolean,JSONObject>>()
        for(i in 0 until log.length()) {
            val item=log.getJSONObject(i)
            if(item.optString("status")=="COMPLETE" && item.optString("occurrence").isNotBlank() && CheckInRecords.forOccurrence(data,item.optString("occurrence"))!=null) continue
            all.add(false to item)
        }
        for(i in 0 until checks.length()) all.add(true to checks.getJSONObject(i))
        val feelings=listOf("Very low","Low","Okay","Good","Very good")
        val list=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val choices=listOf("All","Check-ins","Routine")
        val filters=mutableListOf<Button>()
        fun showEntries() {
            list.removeAllViews()
            filters.forEachIndexed { index,item ->
                val selected=historyFilter==index
                item.isSelected=selected
                item.setTextColor(if(selected) Color.WHITE else accent)
                item.background=RippleDrawable(ColorStateList.valueOf(Color.argb(48,18,109,112)),surface(if(selected) accent else paper,12,if(selected) null else Color.rgb(177,205,201)),null)
                item.contentDescription=choices[index]+if(selected) ", selected" else ""
            }
            val visible=all.filter { historyFilter==0 || (historyFilter==1 && it.first) || (historyFilter==2 && !it.first) }
            if(visible.isEmpty()) {
                val empty=card(list)
                empty.addView(text(if(all.isEmpty()) "Nothing here yet" else if(historyFilter==1) "No check-ins yet" else "No routine entries yet",20f,ink,true))
                empty.addView(text(if(historyFilter==2) "Your recorded routine answers will appear here." else if(all.isEmpty()) "Your check-ins and routine answers will appear here." else "Your check-ins will appear here when you save them.",15f,muted))
                if(historyFilter!=2)empty.addView(button("Start a check-in",false){openTab("Check-in")})
            }
            val zone=ZoneId.systemDefault()
            val groups=visible.sortedByDescending { it.second.optString("time") }.groupBy { (_,x) ->
                runCatching { Instant.parse(x.optString("time")).atZone(zone).toLocalDate() }.getOrNull()
            }
            groups.forEach { (date,items) ->
                groupHeading(date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) ?: "Other dates",list)
                val dayCard=card(list)
                items.forEachIndexed { index,(check,x) ->
                    if(index>0)dayCard.addView(View(this).apply { setBackgroundColor(Color.rgb(218,232,226)) },
                        LinearLayout.LayoutParams(-1,dp(1)).apply { topMargin=dp(8);bottomMargin=dp(8) })
                    val title=if(check) x.optString("title","Check-in") else x.optString("title")
                    dayCard.addView(text(title,17f,ink,true))
                    val time=runCatching { Instant.parse(x.optString("time")).atZone(zone).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) }.getOrElse { readableTime(x.optString("time")) }
                    val summary=flexibleRow()
                    summary.addView(text(time,13f,muted).apply { contentDescription=readableTime(x.optString("time")) },flexibleSlot())
                    summary.addView(text(if(check) feelings.getOrNull(x.optInt("mood")-1) ?: "Recorded feeling" else statusLabel(x.optString("status")),15f,accent,true),flexibleSlot(true,true))
                    dayCard.addView(summary)
                    if(!check && x.optString("method")=="NFC_ASSISTED") dayCard.addView(text("Checked in using your tag",13f,muted))
                    val photoId=x.optString("photoId")
                    if(!check && PhotoRecords.exists(data,photoId)) dayCard.addView(rowLink("View photo") { reviewPhoto(photoId) })
                    if(x.optString("note").isNotBlank()) dayCard.addView(text(x.optString("note")))
                }
            }
        }
        groupHeading("Recent entries")
        if(all.isNotEmpty()) {
            val row=LinearLayout(this).apply { orientation=if(stackRows()) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
            choices.forEachIndexed { index,label ->
                val item=button(label,false){historyFilter=index;showEntries()}
                filters.add(item)
                row.addView(item,if(stackRows()) LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(4) }
                else LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=if(index<2)dp(4) else 0 })
            }
            content.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
        } else historyFilter=0
        content.addView(list)
        showEntries()
    }
}
