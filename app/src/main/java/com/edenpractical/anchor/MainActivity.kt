package com.edenpractical.anchor

import android.Manifest
import android.app.*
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
    private val ink = Color.rgb(24,43,47)
    private val accent = Color.rgb(18,109,112)
    private val muted = Color.rgb(71,96,99)
    private val paper = Color.rgb(255,255,255)
    private val canvas = Color.rgb(245,250,249)
    private val soft = Color.rgb(223,240,238)
    private val warningInk = Color.rgb(111,66,18)
    private val warningFill = Color.rgb(255,242,219)
    private var ready = false
    private var lastExact: Boolean? = null
    private var showRecorded = false
    private var moodDays = 7
    private var supportSituation:SupportSituation? = null
    private var scheduledCheckIn: Pair<String,LocalDate>? = null
    private val nfcScanner by lazy { NfcScanController(this) }
    private var pendingPhoto:Pair<String,LocalDate>?=null
    private val photoRequest=2201
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // QA must remain screenshot-friendly for owner visual feedback. Persistent records stay protected.
        if (packageName.endsWith(".qa")) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        store = PrivateStore(this)
        try {
            data = store.read(); ready = true; Reminders.channel(this)
            tab = savedInstanceState?.getString("anchor_tab")?.takeIf { it in listOf("Today","Check-in","History","Plan","Reminders","Help","Mood history","Support people","Consistency","Focus","Add task") } ?: requestedTab(intent) ?: "Today"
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
        scheduledCheckIn?.let { outState.putString("scheduled_task",it.first);outState.putString("scheduled_day",it.second.toString()) }
        pendingPhoto?.let { outState.putString("photo_task",it.first);outState.putString("photo_day",it.second.toString()) }
    }
    private fun requestedTab(intent: Intent): String? =
        intent.getStringExtra("anchor_tab")?.takeIf { it in listOf("Today","Check-in","History","Plan","Reminders","Focus","Add task") }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); nfcScanner.cancel(); pendingPhoto=null; setIntent(intent)
        if(ready) { requestedTab(intent)?.let { openTab(it) } ?: render() }
    }
    override fun onResume() {
        super.onResume()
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
                if (tab in listOf("Today","Reminders","Focus","Help")) render()
            }
            catch (_: Exception) { ready = false; setContentView(TextView(this).apply { text = "Records unavailable. No data was reset." }) }
        }
    }
    override fun onPause() {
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
    private fun button(label: String, primary: Boolean = true, action: () -> Unit) = Button(this).apply {
        text=label; isAllCaps=false; textSize=15f; minHeight=dp(48);minWidth=0;minimumWidth=0
        setTextColor(if(primary) Color.WHITE else accent)
        stateListAnimator=null; elevation=0f
        background=RippleDrawable(ColorStateList.valueOf(Color.argb(48,18,109,112)),surface(if(primary) accent else Color.rgb(230,243,241),12),null)
        setPadding(dp(12),dp(6),dp(12),dp(6))
        setOnClickListener { action() }
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(6) }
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
            orientation=LinearLayout.VERTICAL; background=surface(fill,18)
            setPadding(dp(14),dp(10),dp(14),dp(10))
        }
        parent.addView(view,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
        return view
    }
    private fun section(title:String, subtitle:String?=null) {
        content.addView(text(title,23f,ink,true).apply { if(Build.VERSION.SDK_INT>=28) isAccessibilityHeading=true })
        if(subtitle!=null) content.addView(text(subtitle,15f,muted))
    }
    private fun openTab(next:String) { scheduledCheckIn=null; tab=next; render() }
    private fun openScheduledCheckIn(task:DailyTask,day:LocalDate) { scheduledCheckIn=task.id to day; tab="Check-in"; render() }
    private fun kindLabel(kind:TaskKind)=when(kind) { TaskKind.ROUTINE -> "Routine"; TaskKind.MEDICATION -> "Medication"; TaskKind.CHECK_IN -> "Mood check-in" }
    private fun localTime(hour:Int,minute:Int)=LocalTime.of(hour,minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    private fun readableTime(value:String):String = try {
        Instant.parse(value).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT))
    } catch (_: Exception) { value }
    private fun statusLabel(value:String)=when(value) {
        "TAKEN" -> "Taken"; "COMPLETE" -> "Complete"; "NOT_TAKEN" -> "Not taken"
        "UNSURE" -> "Unsure"; "SKIPPED" -> "Skipped"; else -> "Unconfirmed"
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
        val parentTab=AnchorLayout.parent(tab,scheduledCheckIn!=null)
        val help=button(if(parentTab==null) "Help" else "Back",false) { openTab(parentTab ?: "Help") }.apply {
            background=surface(Color.TRANSPARENT,12);textSize=14f
            if(parentTab!=null) contentDescription="Back to "+parentTab
        }
        heading.addView(help,LinearLayout.LayoutParams(-2,-2))
        root.addView(heading)
        content = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(6),dp(14),dp(12)) }
        val scroll = ScrollView(this).apply { isFillViewport=true; addView(content) }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val nav = LinearLayout(this).apply {
            setPadding(dp(8),dp(4),dp(8),dp(4)); setBackgroundColor(paper)
        }
        listOf("Today","Check-in","History","Plan").forEach { label ->
            val selected=tab==label || (tab in listOf("Mood history","Consistency") && label=="History") || (tab=="Support people" && label=="Plan") || (tab in listOf("Focus","Add task","Reminders") && label=="Today")
            val item=button(label,selected) { openTab(label) }.apply {
                textSize=12f; minHeight=dp(56); setPadding(dp(2),dp(4),dp(2),dp(4))
                val icon=AnchorIcon(label,if(selected) accent else muted,dp(23)); icon.setBounds(0,0,dp(23),dp(23))
                setCompoundDrawables(null,icon,null,null);compoundDrawablePadding=dp(3)
                setTextColor(if(selected) accent else muted)
                if(selected) setTypeface(typeface,Typeface.BOLD)
                background=RippleDrawable(ColorStateList.valueOf(Color.argb(42,18,109,112)),surface(if(selected) soft else paper,14),null)
                isSelected=selected
                contentDescription=if(selected) "$label, selected" else label
            }
            nav.addView(item,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(2); marginEnd=dp(2) })
        }
        root.addView(nav); setContentView(root); root.requestApplyInsets()
        when(tab) { "Today" -> today(); "Check-in" -> checkIn(); "Plan" -> plan(); "Help" -> guide(); "Reminders" -> reminderSettings(); "Mood history" -> moodHistory(); "Support people" -> supportPeople(); "Consistency" -> consistency(); "Focus" -> focus(); "Add task" -> taskSetup(); else -> history() }
    }
    private fun today() {
        val day=LocalDate.now()
        val now=ZonedDateTime.now()
        section("Today",day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)))
        val tasks=PrivateStore.tasks(data).sortedWith(compareBy({it.hour},{it.minute}))
        fun status(t:DailyTask)=data.optJSONObject("responses")?.optJSONObject(t.key(day))?.optString("status") ?: "UNCONFIRMED"
        val recorded=tasks.count { status(it)!="UNCONFIRMED" }
        val dueCount=tasks.count { status(it)=="UNCONFIRMED" && !it.occurrence(day,now.zone).isAfter(now) }
        if(tasks.isNotEmpty()) {
            val progress=card(fill=soft)
            val summary=flexibleRow()
            summary.addView(text("$recorded of ${tasks.size} recorded",18f,ink,true),flexibleSlot())
            summary.addView(text(if(dueCount>0) "$dueCount to review" else "No tasks due",13f,accent,true),flexibleSlot(false,true))
            progress.addView(summary)
            progress.addView(ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
                max=tasks.size; this.progress=recorded; progressTintList=ColorStateList.valueOf(accent)
                layoutParams=LinearLayout.LayoutParams(-1,dp(7)).apply { topMargin=dp(5);bottomMargin=dp(2) }
            })
        }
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
        fun shortcuts() {
            val row=flexibleRow()
            row.addView(button("Quick check-in",false) { openTab("Check-in") },flexibleSlot())
            row.addView(button(focusLabel,false) { openTab("Focus") },flexibleSlot(true,true))
            content.addView(row,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(2);bottomMargin=dp(10) })
        }
        if(tasks.isNotEmpty()) shortcuts()
        val pending=tasks.filter { status(it)=="UNCONFIRMED" }
        val recordedTasks=tasks.filter { status(it)!="UNCONFIRMED" }
        val next=pending.firstOrNull()
        val actions=flexibleRow()
        actions.addView(text("Daily schedule",20f,ink,true),flexibleSlot())
        if(tasks.isNotEmpty()) actions.addView(button("+ Add task") { addTask() },flexibleSlot(false,true))
        content.addView(actions,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
        if(tasks.isEmpty()) {
            val empty=card()
            val introduction=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            introduction.addView(text("Start with one task",20f,ink,true))
            introduction.addView(text("Add a medication reminder, self-care task, or a mood check-in.",15f,muted))
            if(stackRows()) empty.addView(introduction) else {
                val introRow=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
                introRow.addView(introduction,LinearLayout.LayoutParams(0,-2,1f))
                introRow.addView(ImageView(this).apply {
                    setImageResource(R.drawable.anchor_calm)
                    scaleType=ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(dp(56),dp(56)).apply { marginStart=dp(6) })
                empty.addView(introRow)
            }
            empty.addView(button("+ Add your first task") { addTask() })
            empty.addView(button("Choose an example",false) { examples() })
        }
        fun taskCard(t:DailyTask,highlight:Boolean=false) {
            val state=status(t); val due=t.occurrence(day,now.zone)
            val tile=card(fill=paper)
            if(highlight) tile.background=surface(paper,18,accent)
            if(highlight) tile.addView(text(if(due.isAfter(now)) "Next up" else "Needs review",13f,if(due.isAfter(now)) accent else warningInk,true))
            val row=flexibleRow()
            val labels=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            labels.addView(text(localTime(t.hour,t.minute)+" • "+kindLabel(t.kind),14f,muted))
            labels.addView(text(t.title,18f,ink,true))
            row.addView(labels,flexibleSlot())
            row.addView(button("Manage",false) { manageTask(t) }.apply { textSize=if(stackRows()) 15f else 13f; background=surface(canvas,12) },flexibleSlot(false,true))
            tile.addView(row)
            val display=if(state=="UNCONFIRMED") { if(due.isAfter(now)) "Upcoming" else "Due • unconfirmed" } else statusLabel(state)
            if(!highlight || state!="UNCONFIRMED") tile.addView(text(display,15f,if(state in listOf("COMPLETE","TAKEN")) accent else muted,true))
            if(t.followUps) tile.addView(text("Follow-ups at 15 and 30 min",13f,muted))
            val rule=Accountability.read(data,t.id)
            val supporter=rule?.let { Accountability.recipient(data,it) }
            if(rule!=null && supporter!=null && state=="UNCONFIRMED") {
                tile.addView(text("Support prompt after ${rule.minutes} min",13f,muted))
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
                tile.addView(button(if(state=="UNCONFIRMED") "Record status" else "Correct status",highlight && !paired) { respond(t,day) })
            }
        }
        pending.forEach { t -> taskCard(t,t==next) }
        if(tasks.isNotEmpty() && pending.isEmpty()) {
            val done=card()
            done.addView(text("You're caught up on recording",18f,ink,true))
            done.addView(text("Every scheduled task has a recorded response. You can still correct any entry.",15f,muted))
        }
        if(recordedTasks.isNotEmpty()) {
            content.addView(button(if(showRecorded) "Hide recorded tasks (${recordedTasks.size})" else "Show recorded tasks (${recordedTasks.size})",false) {
                showRecorded=!showRecorded;render()
            })
            if(showRecorded) recordedTasks.forEach { taskCard(it) }
        }
        if(tasks.isEmpty()) {
            shortcuts()
            content.addView(button("Setup & help",false) { openTab("Help") })
        }
        if(data.optBoolean("showConsistency",true)) {
            val streak=consistencySummary(false)
            val label=if(streak.current==0) "Start a fresh streak" else "${streak.current} day recording streak"
            content.addView(button(label,false) { openTab("Consistency") })
        }
        if(allowed && exact) content.addView(button("Reminder settings",false) { openTab("Reminders") })
    }
    private fun focus() {
        val now=ZonedDateTime.now()
        val enabled=FocusMode.enabled(data)
        val paused=FocusMode.paused(data,now)
        val due=FocusMode.due(data,now)
        section("Focus mode","A voluntary reminder to review your chosen tasks before distractions.")
        val status=card()
        status.addView(text(if(!enabled) "Off" else if(paused) "Paused" else if(due.isEmpty()) "No chosen tasks due" else "${due.size} to review",20f,ink,true))
        status.addView(text("Focus changes the wording of your existing routine reminders. It never locks the phone, watches other apps, or sends messages.",14f,muted))
        if(enabled && !paused && due.isNotEmpty()) {
            val first=due.first()
            status.addView(text(first.title,18f,ink,true))
            status.addView(text(localTime(first.hour,first.minute)+" • Unconfirmed",14f,muted))
            status.addView(button("Review next task") {
                val freshNow=ZonedDateTime.now()
                val current=FocusMode.due(data,freshNow).firstOrNull()
                if(current!=null) respond(current,freshNow.toLocalDate()) else render()
            })
        }
        if(enabled) {
            status.addView(button(if(paused) "Resume focus" else "Pause for 30 minutes",false) {
                if(persist { if(paused) FocusMode.resume(it) else FocusMode.pause(it,ZonedDateTime.now()) }) render()
            })
        }
        status.addView(button(if(enabled) "Turn off focus" else "Turn on focus",!enabled) {
            if(persist { FocusMode.setEnabled(it,!enabled) }) render()
        })
        val choices=card()
        choices.addView(text("Which tasks matter to you?",18f,ink,true))
        choices.addView(text("Select any tasks. An honest status, including skipped or unsure, is enough to clear a focus nudge. Normal reminders are unchanged when you pause focus.",14f,muted))
        val tasks=PrivateStore.tasks(data).sortedWith(compareBy({it.hour},{it.minute}))
        if(tasks.isEmpty()) {
            choices.addView(text("Add a task to your schedule first.",15f,muted))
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
    private fun addTask() { openTab("Add task") }
    private fun taskSetup() {
        section("Add to your day","Choose what you want to remember.")
        val routine=card()
        routine.addView(text("Daily routine",19f,ink,true))
        routine.addView(text("Self-care, meals, bedtime, or anything you want to do regularly.",14f,muted))
        routine.addView(button("Add routine") { taskDialog() })
        val medication=card()
        medication.addView(text("Medication reminder",19f,ink,true))
        medication.addView(text("A reminder to follow your existing medication schedule.",14f,muted))
        medication.addView(button("Add medication") { taskDialog(suggestedKind=TaskKind.MEDICATION) })
        val check=card()
        check.addView(text("Mood check-in",19f,ink,true))
        check.addView(text("A quick moment to record how you feel.",14f,muted))
        check.addView(button("Add check-in") { taskDialog(suggested="Mood check-in",suggestedKind=TaskKind.CHECK_IN) })
        content.addView(button("Choose an example",false) { examples() })
        content.addView(button("Back to Today",false) { openTab("Today") })
    }
    private fun manageTask(t:DailyTask) {
        val options=mutableListOf("Edit schedule","Support check-in reminder")
        if(t.kind!=TaskKind.CHECK_IN) options.add("NFC tag")
        options.add("Remove future reminders")
        AlertDialog.Builder(this).setTitle(t.title).setItems(options.toTypedArray()) { _,which ->
            when(options[which]) {
                "Edit schedule" -> taskDialog(t)
                "Support check-in reminder" -> accountabilityDialog(t)
                "NFC tag" -> nfcSettings(t)
                else -> AlertDialog.Builder(this).setMessage("Remove future reminders? History stays on this device.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove") { _,_ ->
                        if(persist { copy -> PrivateStore.putTasks(copy,PrivateStore.tasks(copy).filterNot { x -> x.id==t.id });Accountability.write(copy,t.id,null);NfcBindings.remove(copy,t.id);FocusMode.select(copy,t.id,false) }) { Reminders.cancel(this,t); render() }
                    }.show()
            }
        }.setNegativeButton("Cancel",null).show()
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
        body.addView(text("If this task has no recorded response, Anchor can remind you to reach out to someone you choose.",15f,ink))
        body.addView(text("Nothing is sent automatically. You review and send the message yourself.",14f,muted))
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
        body.addView(text("Applies only to unconfirmed tasks on the same day. A recorded response stops this prompt.",14f,muted))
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
        section("Reminder settings","Make sure your phone can alert you.")
        val allowed=Reminders.notificationsAvailable(this)
        val exact=Reminders.exactAvailable(this)
        val manager=getSystemService(NotificationManager::class.java)
        val channel=manager.getNotificationChannel(Reminders.CHANNEL)
        val settings=card()
        settings.addView(text(if(allowed) "Notifications enabled" else "Notifications off",18f,ink,true))
        settings.addView(text(if(allowed) "Android allows routine reminders." else "Allow notifications to receive routine alerts.",14f,muted))
        if (!allowed) settings.addView(button("Enable notifications") {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),1)
            else openReminderSetting(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
        })
        val timing=card()
        timing.addView(text(if(exact) "Precise alarms available" else "Precise alarms unavailable",18f,ink,true))
        timing.addView(text(if(exact) "Android permits exact scheduling, but delivery still depends on the phone." else "Reminders may be delayed. Allow precise alarms if your phone offers this option.",14f,muted))
        if(!exact && Build.VERSION.SDK_INT>=31) timing.addView(button("Allow precise alarms") {
            openReminderSetting(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,android.net.Uri.parse("package:$packageName")))
        })
        val alert=card()
        alert.addView(text("Sound and vibration",18f,ink,true))
        val sound=when { channel==null -> "Unknown"; channel.sound==null || channel.importance<NotificationManager.IMPORTANCE_DEFAULT -> "Silent"; else -> "Configured" }
        val vibration=if(channel==null) "Unknown" else if(channel.shouldVibrate()) "Configured" else "Off"
        alert.addView(text("Sound: $sound",15f,ink))
        alert.addView(text("Vibration: $vibration",15f,ink))
        alert.addView(text("These are channel settings, not a guarantee you will hear or feel an alert. Do Not Disturb, volume and phone restrictions can still affect reminders.",14f,muted))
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
                ReminderTestReceipt.State.WAITING -> "Waiting for Android"
                ReminderTestReceipt.State.POST_REQUESTED -> "Test alert requested"
                ReminderTestReceipt.State.BLOCKED -> "Test blocked by notification settings"
                ReminderTestReceipt.State.ERROR -> "Test encountered an error"
            }
            test.addView(text(state,16f,if(receipt.state==ReminderTestReceipt.State.BLOCKED || receipt.state==ReminderTestReceipt.State.ERROR) warningInk else accent,true))
            test.addView(text("Scheduled for: "+readableTime(Instant.ofEpochMilli(receipt.dueAt).toString()),13f,muted))
            if(receipt.resultAt>0) test.addView(text("Result: "+readableTime(Instant.ofEpochMilli(receipt.resultAt).toString()),13f,muted))
            val explanation=when(receipt.state) {
                ReminderTestReceipt.State.WAITING -> "Android has not reported a test result yet. The phone may delay background reminders."
                ReminderTestReceipt.State.POST_REQUESTED -> "Anchor asked Android to display the test. Confirm that you actually saw, heard or felt it."
                ReminderTestReceipt.State.BLOCKED -> "Review notification permissions and the reminder channel, then test again."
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
                        .setMessage("Lock your phone or leave Anchor. A test notification is scheduled in about 15 seconds, but Android may delay it. No task or medication is changed. Check sound and vibration too, then return here for the test result.")
                        .setPositiveButton("OK",null).show()
                } else Toast.makeText(this,"Enable notifications first.",Toast.LENGTH_LONG).show()
            } catch (_: Exception) { render();Toast.makeText(this,"Couldn't schedule the test. Check your phone settings.",Toast.LENGTH_LONG).show() }
        })
        test.addView(button("Refresh scheduled reminders",false) {
            try {
                Reminders.rebuild(this)
                Toast.makeText(this,"Reminder schedule refreshed. Test delivery separately.",Toast.LENGTH_LONG).show()
            } catch (_:Exception) { Toast.makeText(this,"Could not refresh every reminder. Check phone settings and try again.",Toast.LENGTH_LONG).show() }
            render()
        })
        test.addView(text("Use a backup reminder if alerts are unreliable. Anchor cannot guarantee delivery.",14f,muted))
        content.addView(button("Back to Today",false) { openTab("Today") })
    }
    private fun taskDialog(existing: DailyTask? = null, suggested: String = "", suggestedHour: Int = 8, suggestedKind:TaskKind=TaskKind.ROUTINE) {
        val layout = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        val kind=existing?.kind ?: suggestedKind
        val name = edit(when(kind) { TaskKind.MEDICATION -> "Medication name or reminder label"; TaskKind.CHECK_IN -> "e.g. Evening check-in"; else -> "e.g. Brush teeth" },existing?.title ?: suggested)
        var hour=existing?.hour?:suggestedHour
        var minute=existing?.minute?:0
        val clock=button(localTime(hour,minute),false) {}
        clock.setOnClickListener {
            TimePickerDialog(this,{ _,h,m -> hour=h;minute=m;clock.text=localTime(h,m) },hour,minute,android.text.format.DateFormat.is24HourFormat(this)).show()
        }
        val follow=CheckBox(this).apply { text="Follow-up reminders"; isChecked=existing?.followUps?:false;setTextColor(ink);minHeight=dp(48) }
        layout.addView(text(kindLabel(kind),14f,accent,true))
        layout.addView(text("Name",15f,ink,true));layout.addView(name)
        layout.addView(text("Daily time",15f,ink,true));layout.addView(clock)
        layout.addView(text(if(kind==TaskKind.MEDICATION) "Use the time from your care plan." else "Tap the time to change it.",14f,muted))
        layout.addView(follow)
        layout.addView(text("Repeat after 15 and 30 minutes if you haven’t recorded a response.",14f,muted))
        val dialog=AlertDialog.Builder(this).setTitle(if(existing==null)"Add to your schedule" else "Edit schedule")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title=name.text.toString().trim()
            if(title.isBlank() || title.length>120) { name.error="Enter a name (1–120 characters)"; return@setOnClickListener }
            val t=DailyTask(existing?.id?:UUID.randomUUID().toString(),title,hour,minute,kind,follow.isChecked)
            if(persist { PrivateStore.putTasks(it,PrivateStore.tasks(it).filterNot{x->x.id==t.id}+t) }) {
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
    private fun guide() {
        section("Help & setup","Start with one small step. You can change everything later.")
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
        setupItem("Your schedule",if(taskCount==0) "No tasks yet" else "$taskCount scheduled",
            "Start with one routine, a medication reminder or a mood check-in.",
            if(taskCount==0) "Add a task" else "Review schedule",taskCount==0) {
            if(taskCount==0) addTask() else openTab("Today")
        }
        setupItem("Reminders",when { !notification -> "Notifications off"; !precise -> "Alerts may be delayed"; else -> "Notifications and precise alarms allowed" },
            "Open settings and test an alert with your phone locked. Check sound and vibration before relying on reminders.",
            "Reminder settings",!notification || !precise) { openTab("Reminders") }
        setupItem("Support plan",if(people==0) "Optional • no support profiles" else "$people saved support profiles",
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
        topic("Record a task or feeling","On Today, choose Record status or Correct status. Medication responses include taken, not taken, unsure and skipped. Use the status that describes what happened. A scheduled check-in saves only when you tap Save check-in. Quick check-ins are available any time.","Open check-in") { openTab("Check-in") }
        topic("Use NFC tags","For a routine or medication task, open Manage > NFC tag, pair a tag and use Scan NFC tag from Today. Scanning opens your choices. You can always record manually; a tag does not prove completion.")
        topic("Add or share a photo","On a routine or medication task, tap Record status, then Add photo. Review it, choose Use photo and record your status. View, remove or share from History. You choose the app and recipient; nothing is sent automatically.")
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
    private fun recordResponse(t:DailyTask,day:LocalDate,response:Response,nfcFingerprint:String?=null,photo:ByteArray?=null):Boolean {
        if(!t.allows(response) || (t.kind==TaskKind.CHECK_IN && response!=Response.SKIPPED)) return false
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
        if(saved) finishReminder(t)
        return saved
    }
    private fun finishReminder(t:DailyTask) {
        getSystemService(NotificationManager::class.java).cancel(t.id,1)
        try { Reminders.schedule(this,t) } catch (_: Exception) { Toast.makeText(this,"Response saved; reminder rescheduling failed.",Toast.LENGTH_LONG).show() }
    }
    private fun respond(t:DailyTask,day:LocalDate,nfcFingerprint:String?=null,photo:ByteArray?=null) {
        if(t.kind==TaskKind.CHECK_IN) { openScheduledCheckIn(t,day);return }
        val options = Response.entries.filter(t::allows)
        val title=when { photo!=null -> "Photo attached — record your response"; nfcFingerprint!=null -> "Tag matched — record your response"; else -> "Record your response" }
        val heading=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(22),dp(20),dp(22),dp(8)) }
        heading.addView(text(title,18f,ink,true))
        heading.addView(text(t.title,20f,ink,true))
        heading.addView(text(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))+" • "+localTime(t.hour,t.minute)+" • "+kindLabel(t.kind),14f,muted))
        val existing=data.optJSONObject("responses")?.optJSONObject(t.key(day))?.optString("status")
        if(!existing.isNullOrBlank()) heading.addView(text("Previously recorded: "+statusLabel(existing),14f,muted))
        heading.addView(text("Choose what actually happened.",14f,muted))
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
    private fun photoView(bitmap:Bitmap,message:String):LinearLayout {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(8)) }
        wrap.addView(ImageView(this).apply {
            setImageBitmap(bitmap);scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="Photo attachment"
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
        if(scheduled!=null && (task==null || day!=LocalDate.now())) {
            section("Check-in","This scheduled occurrence is no longer available today.")
            content.addView(button("Back to Today"){openTab("Today")});return
        }
        val previous=if(task!=null && day!=null) CheckInRecords.forOccurrence(data,task.key(day)) else null
        section("Check-in",if(task==null) "Take a moment for yourself." else task.title+" • "+localTime(task.hour,task.minute))
        val panel=card()
        panel.addView(text("How are you feeling right now?",20f,ink,true))
        var mood:Int?=previous?.optInt("mood")?.takeIf { it in 1..5 }
        val moods=listOf("Very low","Low","Okay","Good","Very good")
        val moodButtons=mutableListOf<Button>()
        fun chooseMood(index:Int) {
            mood=index+1
            moodButtons.forEachIndexed { i,item ->
                val selected=i==index
                item.isSelected=selected
                item.setTextColor(if(selected) Color.WHITE else ink)
                item.background=RippleDrawable(ColorStateList.valueOf(Color.argb(48,18,109,112)),surface(if(selected) accent else Color.rgb(230,243,241),12),null)
                item.contentDescription=if(selected) "${moods[i]}, selected" else moods[i]
                val icon=AnchorIcon("mood",if(selected) Color.WHITE else accent,dp(28),i+1);icon.setBounds(0,0,dp(28),dp(28));item.setCompoundDrawables(null,icon,null,null)
            }
        }
        (if(stackRows()) listOf(0..1,2..3,4..4) else listOf(0..2,3..4)).forEach { indices ->
            val row=LinearLayout(this)
            indices.forEach { i ->
                val item=button(moods[i],false) { chooseMood(i) }.apply {
                    setTextColor(ink);textSize=14f;minHeight=dp(76);compoundDrawablePadding=dp(4)
                    val icon=AnchorIcon("mood",accent,dp(28),i+1);icon.setBounds(0,0,dp(28),dp(28));setCompoundDrawables(null,icon,null,null)
                }
                moodButtons.add(item)
                row.addView(item,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(3); marginStart=dp(3); bottomMargin=dp(6) })
            }
            panel.addView(row)
        }
        mood?.let { chooseMood(it-1) }
        val note=edit("Anything you want to remember?",previous?.optString("note").orEmpty(),multiline=true)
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
                Toast.makeText(this,"Check-in saved",Toast.LENGTH_SHORT).show();openTab("Today")
            }
        })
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
        section("My support plan","Review your own signs, steps and trusted people.")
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
        val support=card(fill=soft)
        support.addView(text("Reach out",20f,ink,true))
        support.addView(text("Choose someone who fits what you need right now.",15f,muted))
        support.addView(button("Who I can reach out to") { supportSituation=null;openTab("Support people") })
        support.addView(text(if(people.isEmpty()) "No support profiles yet" else "${people.size} saved support profiles",14f,muted))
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
        content.addView(text("Anchor does not monitor emergencies. Keep your care plan and urgent contacts accessible outside the app.",14f,muted))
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
        actions.addView(button("Open phone dialer",false) { openSupportDialer(number) },flexibleSlot())
        actions.addView(button("Open message draft",false) { draftSupportMessage(number) },flexibleSlot(true,true))
        panel.addView(actions)
    }
    private fun supportPeople() {
        section("Support people","Choose people based on what you need and what works for you.")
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
        filter.addView(text("Your choices determine the matches. Choose All situations to see everyone.",13f,muted))
        val matches=SupportPeople.matching(people,supportSituation)
        if(matches.isEmpty()) {
            val empty=card()
            empty.addView(text(if(people.isEmpty()) "Build your support circle" else "No profiles for this situation",19f,ink,true))
            empty.addView(text(if(people.isEmpty()) "Add someone you trust and note what they can help with." else "Choose All situations to see everyone or add another profile.",15f,muted))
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
        content.addView(text("Your notes are private. Calls open the phone dialer and texts open a draft. You decide whether to call or send.",14f,muted))
        content.addView(text("Anchor does not monitor emergencies. Keep urgent contacts and your care plan available outside the app.",14f,muted))
    }
    private fun supportPersonEditor(existing:SupportPerson?) {
        val wrap=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(8),dp(20),dp(10)) }
        fun field(label:String,prompt:String,value:String,multi:Boolean=false):EditText {
            wrap.addView(text(label,15f,ink,true))
            return edit(prompt,value,multi).also { wrap.addView(it) }
        }
        val name=field("Name","Name or nickname",existing?.name.orEmpty())
        val relation=field("Relationship (optional)","Friend, family, therapist…",existing?.relationship.orEmpty())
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
                    if(persist { copy -> SupportPeople.remove(copy,existing.id);Accountability.clearForPerson(copy,existing.id) }) { refreshSupportReminders();render() }
                }.show()
        }
        val dialog=builder.create()
        dialog.setOnShowListener {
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
        section("Mood over time","Your recorded feelings, not a diagnosis.")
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
            val calendar=card()
            calendar.addView(text("Mood calendar",20f,ink,true))
            calendar.addView(text("Each number counts a recorded feeling. Blank cells are not a mood rating.",14f,muted))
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
                        val cell=text(if(count==0) "·" else if(count>99) "99+" else count.toString(),12f,if(count==0) muted else accent,true).apply {
                            gravity=Gravity.CENTER;minHeight=dp(30)
                            background=surface(if(count==0) canvas else soft,6)
                            contentDescription=day.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))+", "+labels[mood]+": $count check-ins"
                        }
                        row.addView(cell,LinearLayout.LayoutParams(0,-2,1f).apply {marginStart=dp(1);marginEnd=dp(1);topMargin=dp(2)})
                    }
                    calendar.addView(row)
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
        panel.addView(text("Left to right: Very low · Low · Okay · Good · Very good",13f,muted))
        panel.addView(text("Numbers count check-ins. Blank days mean no record.",14f,muted))
        val labels=MoodHistory.labels
        days.asReversed().forEach { day ->
            val date=day.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
            val row=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(0,dp(10),0,dp(8)) }
            row.addView(text(date,16f,ink,true))
            if(day.total==0) row.addView(text("No check-ins",14f,muted))
            else {
                val range=if(day.lowest==day.highest) labels[day.lowest!!-1] else labels[day.lowest!!-1]+" to "+labels[day.highest!!-1]
                row.addView(text("$range • ${day.total} recorded",14f,muted))
                val buckets=LinearLayout(this)
                day.counts.forEachIndexed { i,count ->
                    val cell=text(if(count==0) "·" else count.toString(),15f,if(count==0) muted else Color.WHITE,true).apply {
                        gravity=Gravity.CENTER
                        background=surface(if(count==0) canvas else accent,8)
                        minHeight=dp(32)
                        contentDescription="${labels[i]}: $count check-ins"
                    }
                    buckets.addView(cell,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(2);marginEnd=dp(2) })
                }
                row.addView(buckets)
            }
            panel.addView(row)
        }
        content.addView(button("Back to History",false){openTab("History")})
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
        section("My consistency","Showing up matters, whatever kind of day you're having.")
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
        preferences.addView(text("Every honest response counts, including skipped, unsure, or not taken. Streaks are not medication adherence scores. Missing a day doesn't erase your progress.",14f,muted))
        content.addView(button("Back to History",false){openTab("History")})
    }
    private fun history() {
        section("History","Your private record, newest first.")
        val insights=flexibleRow()
        insights.addView(button("Mood over time",false) { openTab("Mood history") },flexibleSlot())
        insights.addView(button("My consistency",false) { openTab("Consistency") },flexibleSlot(true,true))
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
        if(all.isEmpty()) {
            val empty=card()
            empty.addView(text("Nothing recorded yet",20f,ink,true))
            empty.addView(text("Your routine responses and check-ins will appear here.",15f,muted))
            empty.addView(button("Start a check-in",false){openTab("Check-in")})
        }
        all.sortedByDescending { it.second.optString("time") }.forEach { (check,x) ->
            val entry=card()
            entry.addView(text(readableTime(x.optString("time")),13f,muted))
            entry.addView(text(if(check) x.optString("title","Check-in") else x.optString("title"),19f,ink,true))
            entry.addView(text(if(check) feelings.getOrNull(x.optInt("mood")-1) ?: "Recorded feeling" else statusLabel(x.optString("status")),16f,accent,true))
            if(!check && x.optString("method")=="NFC_ASSISTED") entry.addView(text("NFC tap + self-reported response",13f,muted))
            val photoId=x.optString("photoId")
            if(!check && PhotoRecords.exists(data,photoId)) entry.addView(button("View photo",false) { reviewPhoto(photoId) })
            if(check && x.optString("note").isNotBlank()) entry.addView(text(x.optString("note")))
        }
    }
}
