package com.stepbridge.companion

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.DayOfWeek
import java.time.ZonedDateTime

object ReminderScheduler {
    const val PREFS = "stepbridge"
    const val WALKING = "reminder_walking"
    const val SYNC = "reminder_sync"
    private const val CHANNEL_ID = "stepbridge_reminders"
    private const val ACTION = "com.stepbridge.companion.REMINDER"

    fun scheduleAll(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(WALKING, true)) scheduleNext(context, "walking", 17, 25)
        else cancel(context, "walking")
        if (prefs.getBoolean(SYNC, true)) scheduleNext(context, "sync", 18, 5)
        else cancel(context, "sync")
    }

    fun scheduleNext(context: Context, kind: String, hour: Int, minute: Int) {
        val now = ZonedDateTime.now()
        var next = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        while (!next.isAfter(now) || next.dayOfWeek !in setOf(
                DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY
            )) {
            next = next.plusDays(1).withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        }
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION).putExtra("kind", kind)
        val pending = PendingIntent.getBroadcast(
            context, if (kind == "walking") 525 else 605, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
    }

    fun cancel(context: Context, kind: String) {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION).putExtra("kind", kind)
        val pending = PendingIntent.getBroadcast(
            context, if (kind == "walking") 525 else 605, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
    }

    fun show(context: Context, kind: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "StepBridge reminders", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val title: String
        val message: String
        if (kind == "walking") {
            title = "Time for your walk 🚶"
            message = "A little movement is enough. Take a comfortable walk if it fits your day."
        } else {
            title = "Update your StepBridge activity"
            message = "Open StepBridge and refresh your steps and distance when convenient."
        }
        val openApp = PendingIntent.getActivity(
            context, 700, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(if (kind == "walking") 525 else 605, notification)
        } catch (_: SecurityException) {
            // Notifications are disabled until the user grants Android notification permission.
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra("kind") ?: return
        val prefs = context.getSharedPreferences(ReminderScheduler.PREFS, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(if (kind == "walking") ReminderScheduler.WALKING else ReminderScheduler.SYNC, true)
        if (!enabled) return
        ReminderScheduler.show(context, kind)
        if (kind == "walking") ReminderScheduler.scheduleNext(context, kind, 17, 25)
        else ReminderScheduler.scheduleNext(context, kind, 18, 5)
    }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.scheduleAll(context)
    }
}
