package com.edenpractical.anchor

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.*
import android.provider.Settings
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
    private val ink = Color.rgb(34,55,49)
    private var ready = false
    private var lastExact: Boolean? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        store = PrivateStore(this)
        try {
            data = store.read(); ready = true; Reminders.channel(this)
            tab = requestedTab(intent) ?: if(data.optBoolean("guideSeen")) "Today" else "Help"
            render()
        }
        catch (_: Exception) { setContentView(TextView(this).apply { text = "Your records could not be opened. No data was reset. Please seek help before reinstalling."; setPadding(24,48,24,24) }) }
    }
    private fun requestedTab(intent: Intent): String? =
        intent.getStringExtra("anchor_tab")?.takeIf { it in listOf("Today","Check-in","Plan") }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent)
        if(ready) { requestedTab(intent)?.let { tab=it }; render() }
    }
    override fun onResume() {
        super.onResume()
        if (ready) {
            try {
                data = store.read()
                val exact=Reminders.exactAvailable(this)
                if(lastExact != exact) {
                    Reminders.rebuild(this)
                    lastExact=exact
                }
                render()
            }
            catch (_: Exception) { ready = false; setContentView(TextView(this).apply { text = "Records unavailable. No data was reset." }) }
        }
    }
    private fun dp(n: Int) = (n*resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float = 16f): TextView = TextView(this).apply {
        text = value; textSize = size; setTextColor(ink); setPadding(0,dp(7),0,dp(7))
    }
    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setOnClickListener { action() }
    }
    private fun edit(hint: String, initial: String = "") = EditText(this).apply { this.hint=hint; setText(initial) }
    private fun persist(change: (JSONObject) -> Unit): Boolean {
        return try {
            val copy = JSONObject(data.toString()); change(copy); store.write(copy); data = copy; true
        } catch (_: Exception) { Toast.makeText(this,"Couldn't save. Nothing was confirmed.",Toast.LENGTH_LONG).show(); false }
    }
    private fun render() {
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(16),dp(16),dp(8)); setBackgroundColor(Color.rgb(243,246,243)) }
        root.setOnApplyWindowInsetsListener { view,insets ->
            if(Build.VERSION.SDK_INT >= 30) {
                val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(dp(16)+bars.left,dp(16)+bars.top,dp(16)+bars.right,dp(8)+bars.bottom)
            }
            insets
        }
        val heading=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        heading.addView(text("Eden Anchor",28f),LinearLayout.LayoutParams(0,-2,1f))
        heading.addView(button("Help") { tab="Help";render() })
        root.addView(heading)
        val nav = LinearLayout(this)
        listOf("Today","Check-in","Plan","History").forEach { label ->
            nav.addView(button(label) { tab=label; render() }, LinearLayout.LayoutParams(0,-2,1f))
        }
        root.addView(nav)
        content = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f)); setContentView(root)
        root.requestApplyInsets()
        when(tab) { "Today" -> today(); "Check-in" -> checkIn(); "Plan" -> plan(); "Help" -> guide(); else -> history() }
    }
    private fun today() {
        content.addView(text(LocalDate.now().format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL)),22f))
        content.addView(text("Your schedule. One step at a time."))
        val allowed = Reminders.notificationsAvailable(this)
        content.addView(text(if (allowed) "Notifications enabled (delivery not guaranteed)." else "Notifications off — reminders may not appear."))
        if (!allowed) content.addView(button("Enable notifications") {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),1)
            else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
        })
        if (!Reminders.exactAvailable(this) && Build.VERSION.SDK_INT >= 31) {
            content.addView(text("Exact alarms unavailable. Reminders may be delayed."))
            content.addView(button("Allow precise alarms") {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,android.net.Uri.parse("package:$packageName")))
            })
        }
        content.addView(button("Test a reminder") {
            try {
                if(Reminders.scheduleTest(this)) {
                    AlertDialog.Builder(this).setTitle("Test reminder scheduled")
                        .setMessage("Lock your phone or leave Anchor. A test notification is scheduled in about 15 seconds, but Android may delay it. No task or medication is changed. Check sound and vibration too.")
                        .setPositiveButton("OK",null).show()
                } else Toast.makeText(this,"Enable notifications first.",Toast.LENGTH_LONG).show()
            } catch (_: Exception) { Toast.makeText(this,"Couldn't schedule the test. Check your phone settings.",Toast.LENGTH_LONG).show() }
        })
        content.addView(button("Add a daily task or medication reminder") { taskDialog() })
        content.addView(button("Choose a routine example") { examples() })
        val tasks = PrivateStore.tasks(data).sortedWith(compareBy({it.hour},{it.minute}))
        if (tasks.isEmpty()) content.addView(text("Add the schedule you want to follow. Use the medication schedule provided by your care team."))
        val day = LocalDate.now()
        val completed=tasks.count { t -> data.optJSONObject("responses")?.optJSONObject(t.key(day))?.optString("status") in listOf("COMPLETE","TAKEN") }
        content.addView(text("$completed of ${tasks.size} daily tasks marked complete or taken"))
        tasks.forEach { t ->
            val status = data.optJSONObject("responses")?.optJSONObject(t.key(day))?.optString("status") ?: "UNCONFIRMED"
            content.addView(text(LocalTime.of(t.hour,t.minute).format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))+"  "+t.title,20f))
            val due = t.occurrence(day,ZoneId.systemDefault())
            val display = if(status=="UNCONFIRMED") {
                if(due.isAfter(ZonedDateTime.now())) "upcoming" else "due — unconfirmed"
            } else status.replace('_',' ').lowercase()
            content.addView(text((if(t.kind==TaskKind.MEDICATION) "Medication • " else "Routine • ") + display))
            if(t.followUps)content.addView(text("Follow-up check-ins: 15 and 30 minutes after due time."))
            content.addView(button("Record or correct response") { respond(t,day) })
            val row = LinearLayout(this)
            row.addView(button("Edit") { taskDialog(t) },LinearLayout.LayoutParams(0,-2,1f))
            row.addView(button("Remove") {
                AlertDialog.Builder(this).setMessage("Remove future reminders? History stays on this device.").setNegativeButton("Cancel",null)
                    .setPositiveButton("Remove") { _,_ -> if(persist { PrivateStore.putTasks(it,PrivateStore.tasks(it).filterNot { x -> x.id==t.id }) }) { Reminders.cancel(this,t); render() } }.show()
            },LinearLayout.LayoutParams(0,-2,1f))
            content.addView(row)
        }
    }
    private fun taskDialog(existing: DailyTask? = null, suggested: String = "", suggestedHour: Int = 8) {
        val layout = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),0,dp(20),0) }
        val name = edit("Task name",existing?.title ?: suggested)
        val med = CheckBox(this).apply { text="Medication reminder"; isChecked=existing?.kind==TaskKind.MEDICATION; isEnabled=existing==null }
        val clock=TimePicker(this).apply { setIs24HourView(true); hour=existing?.hour?:suggestedHour; minute=existing?.minute?:0 }
        val follow=CheckBox(this).apply { text="Repeat unconfirmed reminder after 15 and 30 minutes"; isChecked=existing?.followUps?:false }
        layout.addView(name);layout.addView(med);layout.addView(clock);layout.addView(follow)
        val dialog=AlertDialog.Builder(this).setTitle(if(existing==null)"Daily schedule" else "Edit schedule").setView(layout)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title=name.text.toString().trim()
            if(title.isBlank() || title.length>120) { name.error="Enter a name (1–120 characters)"; return@setOnClickListener }
            val t=DailyTask(existing?.id?:UUID.randomUUID().toString(),title,clock.hour,clock.minute,if(med.isChecked)TaskKind.MEDICATION else TaskKind.ROUTINE,follow.isChecked)
            if(persist { PrivateStore.putTasks(it,PrivateStore.tasks(it).filterNot{x->x.id==t.id}+t) }) {
                try { Reminders.schedule(this,t) } catch (_: Exception) { Toast.makeText(this,"Saved, but reminder setup failed. Reopen Anchor to retry.",Toast.LENGTH_LONG).show() }
                dialog.dismiss();render()
            }
        } };dialog.show()
    }
    private fun examples() {
        val suggestions=listOf("Morning check-in" to 8,"Drink water" to 9,"Lunch" to 12,"Afternoon check-in" to 15,"Evening reflection" to 20,"Prepare for tomorrow" to 21)
        AlertDialog.Builder(this).setTitle("Choose an example")
            .setItems(suggestions.map{it.first}.toTypedArray()){_,index->
                val example=suggestions[index];taskDialog(suggested=example.first,suggestedHour=example.second)
            }.setNegativeButton("Cancel",null).show()
    }
    private fun guide() {
        content.addView(text("Start with one small step",24f))
        content.addView(text("Anchor is your private place to organize your day. You can change or remove tasks any time. Nothing is automatically sent to anyone."))
        content.addView(button("Go to my schedule") {
            if(persist{it.put("guideSeen",true)}) {tab="Today";render()}
        })
        content.addView(text("1. Set up your schedule",20f))
        content.addView(text("On Today, add a daily task or select a routine example. Choose a time that works for you. Use your care team's instructions for medication reminders."))
        content.addView(text("2. Turn on reminders",20f))
        content.addView(text("Today shows notification and precise-alarm settings. If a permission is off, follow its button. Tap Test a reminder and lock your screen to check it before relying on it. Phone settings can delay or silence alarms."))
        content.addView(text("3. Record and reflect",20f))
        content.addView(text("Tap Record or correct response. Medication responses include taken, not taken, unsure and skipped. Don't guess if you're unsure. Check-in and History let you record and review your day."))
        content.addView(text("4. Create your support plan",20f))
        content.addView(text("Plan saves your own warning signs and agreed actions. Add an optional trusted phone number to open a text draft when you want a check-in. You choose whether to send it."))
        content.addView(text("5. Add the home screen shortcut",20f))
        content.addView(text("Touch and hold an empty area of your Android home screen, open Widgets, find Eden Anchor, then add it. The widget opens Today, Check-in or Plan without showing private records. Steps may vary by launcher."))
        content.addView(button("Go to my schedule") {
            if(persist{it.put("guideSeen",true)}) {tab="Today";render()}
        })
        content.addView(text("You can reopen these instructions from Help. Anchor is not an emergency monitoring service."))
    }
    private fun respond(t:DailyTask,day:LocalDate) {
        val options = Response.entries.filter(t::allows)
        AlertDialog.Builder(this).setTitle("Record your response")
            .setItems(options.map { it.name.replace('_',' ').lowercase().replaceFirstChar { c -> c.uppercase() } }.toTypedArray()) { _,which ->
                val response=options[which]
                if(persist { copy ->
                    val all=copy.optJSONObject("responses")?:JSONObject().also { copy.put("responses",it) }
                    val event=JSONObject().put("status",response.name).put("time",Instant.now().toString()).put("title",t.title)
                    val log=copy.optJSONArray("responseLog")?:JSONArray().also{copy.put("responseLog",it)}
                    log.put(JSONObject(event.toString()).put("occurrence",t.key(day)))
                    all.put(t.key(day),event)
                }) {
                    getSystemService(NotificationManager::class.java).cancel(t.id,1)
                    try { Reminders.schedule(this,t) } catch (_: Exception) { Toast.makeText(this,"Response saved; reminder rescheduling failed.",Toast.LENGTH_LONG).show() }
                    render()
                }
            }.setNegativeButton("Cancel",null).show()
    }
    private fun checkIn() {
        content.addView(text("How are you feeling right now?",24f))
        var mood:Int?=null
        val options=RadioGroup(this).apply { orientation=RadioGroup.VERTICAL }
        listOf("Very low","Low","Okay","Good","Very good").forEachIndexed { i,label ->
            options.addView(RadioButton(this).apply { id=View.generateViewId();text=label;setOnClickListener{mood=i+1} })
        }
        content.addView(options)
        val note=edit("Optional notes");content.addView(note)
        content.addView(button("Save check-in") {
            val selected=mood
            if(selected==null){Toast.makeText(this,"Choose a feeling",Toast.LENGTH_SHORT).show();return@button}
            if(persist{ copy -> val arr=copy.optJSONArray("checkIns")?:JSONArray().also{copy.put("checkIns",it)}
                arr.put(JSONObject().put("mood",selected).put("note",note.text.toString()).put("time",Instant.now().toString())) }) {
                Toast.makeText(this,"Check-in saved",Toast.LENGTH_SHORT).show();render()
            }
        })
    }
    private fun plan() {
        content.addView(text("My personal support plan",24f))
        content.addView(text("Use the plan agreed with your care team. Keep urgent contacts accessible outside this app too."))
        val fields=listOf("warning" to "My warning signs","actions" to "What helps me","contacts" to "Who I can reach out to","supportPhone" to "Optional trusted contact phone number")
        val previous=data.optJSONObject("plan")?:JSONObject()
        val inputs=fields.map{(key,label)->content.addView(text(label)); edit(label,previous.optString(key,"")).also{content.addView(it)}}
        content.addView(button("Save my plan") { if(persist{copy->copy.put("plan",JSONObject().apply{fields.forEachIndexed{i,pair->put(pair.first,inputs[i].text.toString())}})}) Toast.makeText(this,"Plan saved",Toast.LENGTH_SHORT).show() })
        content.addView(button("Ask my support person to check in") {
            val number=data.optJSONObject("plan")?.optString("supportPhone","")?.trim().orEmpty()
            if(number.isBlank() || !number.matches(Regex("[+0-9 ()-]{3,32}"))) {
                Toast.makeText(this,"Save a valid support phone number first.",Toast.LENGTH_LONG).show()
            } else {
                val message=Intent(Intent.ACTION_SENDTO,android.net.Uri.fromParts("smsto",number,null))
                    .putExtra("sms_body","Could you check in with me when you have a moment?")
                try { startActivity(message) } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(this,"No text messaging app available.",Toast.LENGTH_LONG).show()
                }
            }
        })
        content.addView(text("This opens a draft for you to review and send. Anchor does not monitor emergencies or contact anyone automatically."))
    }
    private fun history() {
        content.addView(text("Private history",24f))
        val log=data.optJSONArray("responseLog")?:JSONArray()
        for(i in log.length()-1 downTo 0) { val x=log.getJSONObject(i);content.addView(text(x.optString("title")+" • "+x.optString("status")+"\n"+x.optString("time"))) }
        val checks=data.optJSONArray("checkIns")?:JSONArray()
        for(i in checks.length()-1 downTo 0){ val x=checks.getJSONObject(i);content.addView(text("Check-in "+x.optInt("mood")+"/5 • "+x.optString("time")+"\n"+x.optString("note"))) }
        if(log.length()+checks.length()==0)content.addView(text("No entries yet."))
    }
}
