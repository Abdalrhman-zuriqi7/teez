package com.tarkeex.app.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.tarkeex.app.MainActivity
import com.tarkeex.app.R
import com.tarkeex.app.data.FocusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object SessionNotifications {
    const val CHANNEL_ID = "tarkeex_session"
    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "جلسات التركيز", NotificationManager.IMPORTANCE_DEFAULT)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    fun schedule(context: Context, endTime: Long) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(context, 41, Intent(context, SessionAlarmReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endTime, intent)
    }
    fun cancel(context: Context) {
        val intent = PendingIntent.getBroadcast(context, 41, Intent(context, SessionAlarmReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).cancel(intent)
    }
    fun showEnded(context: Context) {
        createChannel(context)
        val open = PendingIntent.getActivity(context, 42, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("انتهت جلسة التركيز 🎉")
            .setContentText("أحسنت! يمكنك استخدام تطبيقاتك الآن.")
            .setContentIntent(open).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(42, notification)
    }
}

class SessionAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = FocusStore(context)
                val settings = store.settings.first()
                if (settings.sessionEndTime > 0L && settings.sessionEndTime <= System.currentTimeMillis()) {
                    store.endSession()
                    SessionNotifications.showEnded(context)
                } else if (settings.sessionEndTime > System.currentTimeMillis()) {
                    SessionNotifications.schedule(context, settings.sessionEndTime)
                }
            } finally { pending.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = FocusStore(context).settings.first()
                if (settings.sessionEndTime > System.currentTimeMillis()) {
                    SessionNotifications.schedule(context, settings.sessionEndTime)
                } else if (settings.sessionEndTime > 0L) {
                    FocusStore(context).endSession()
                    SessionNotifications.showEnded(context)
                }
            } finally { pending.finish() }
        }
    }
}
