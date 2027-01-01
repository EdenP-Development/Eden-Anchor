package com.edenpractical.anchor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.job.JobParameters
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/** Receive-only, explicitly opted-in periodic check. No health records or note contents in alerts. */
internal object CircleNoteAlerts {
    private const val CHANNEL="circle_little_notes"
    internal const val JOB=46019
    private const val TAG="circle-note"
    private val lock=Any()
    private fun prefs(c:Context)=c.getSharedPreferences("circle_note_alerts",Context.MODE_PRIVATE)
    fun enabled(c:Context)=prefs(c).getBoolean("enabled",false)
    fun allConnections(c:Context)=enabled(c)&&prefs(c).getBoolean("allConnections",false)
    fun canCheck(c:Context,count:Int)=enabled(c)&&count>0&&(count==1||allConnections(c))
    fun notificationsAvailable(c:Context):Boolean {
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Little notes",NotificationManager.IMPORTANCE_DEFAULT))
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE &&
            (Build.VERSION.SDK_INT<33||c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
    }
    fun disable(c:Context) = synchronized(lock) {
        prefs(c).edit().putBoolean("enabled",false).remove("allConnections").commit()
        c.getSystemService(JobScheduler::class.java).cancel(JOB)
        c.getSystemService(NotificationManager::class.java).cancel(TAG,1)
    }
    fun enable(c:Context,allConnections:Boolean=false):Boolean = synchronized(lock) {
        if(BuildConfig.CIRCLE_ORIGIN.isEmpty()||!notificationsAvailable(c))return@synchronized false
        if(!prefs(c).edit().putBoolean("enabled",true).putBoolean("allConnections",allConnections).commit())return@synchronized false
        val scheduler=c.getSystemService(JobScheduler::class.java)
        val success=runCatching {
            scheduler.getPendingJob(JOB)!=null || scheduler.schedule(
                JobInfo.Builder(JOB,ComponentName(c,CircleNoteCheckService::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                    .setPeriodic(15*60*1000L).build()
            )==JobScheduler.RESULT_SUCCESS
        }.getOrDefault(false)
        if(!success)disable(c)
        success
    }
    fun show(c:Context,stillRunning:()->Boolean) = synchronized(lock) {
        if(!stillRunning()||!enabled(c)||!notificationsAvailable(c))return@synchronized
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return@synchronized
        val open=PendingIntent.getActivity(c,JOB,Intent(c,CircleInviteActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val note=Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.anchor_notification)
            .setContentTitle("Eden Anchor").setContentText("A little note for you ❤️")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open).build()
        c.getSystemService(NotificationManager::class.java).notify(TAG,1,note)
    }
}

/** JobScheduler may delay checks; never use this as an urgent or guaranteed alert. */
class CircleNoteCheckService:JobService() {
    @Volatile private var active:Any?=null
    private var thread:Thread?=null
    private val main=Handler(Looper.getMainLooper())
    override fun onStartJob(params:JobParameters):Boolean {
        if(!CircleNoteAlerts.enabled(this)||BuildConfig.CIRCLE_ORIGIN.isEmpty()||
            !CircleNoteAlerts.notificationsAvailable(this))return false
        val token=Any()
        active=token
        val allowed={active===token&&CircleNoteAlerts.enabled(this)}
        thread=Thread {
            try {
                val store=CircleLocalStore(this)
                val scopedAllowed={
                    allowed()&&CircleNoteAlerts.canCheck(this,store.pairs(System.currentTimeMillis()).size)
                }
                if(scopedAllowed()&&store.pairs(System.currentTimeMillis()).any { !it.incomingPaused }){
                    val transport=CircleHttpsTransport(BuildConfig.CIRCLE_ORIGIN)
                    val controller=CircleConnectionController(store,CirclePairingClient(transport))
                    CircleSignalClient(store,transport).pollOneVerified(scopedAllowed,controller::refresh) { item->
                        CircleNoteAlerts.show(this) {
                            scopedAllowed()&&store.pairs(System.currentTimeMillis()).any {
                                it.pairId==item.pairId&&it.revision==item.revision&&!it.incomingPaused
                            }
                        }
                    }
                }
            } catch(_:Exception) { /* Next periodic check or manual refresh. */ }
            finally {
                main.post { if(active===token){active=null;thread=null;jobFinished(params,false)} }
            }
        }.also { it.start() }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {
        active=null;thread?.interrupt();thread=null
        return false
    }
    override fun onDestroy() {
        active=null;thread?.interrupt();thread=null;super.onDestroy()
    }
}
