package org.quicknotes.pocket

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.net.toUri
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import java.time.*

object Alerts {
    private const val NORMAL = "reminders"
    private const val ALARM = "alarms"
    fun enabled(c: Context): Boolean = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    fun exact(c: Context) = c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    private fun pending(c: Context, id: Long, op: String, time: Long = 0L): PendingIntent {
        val intent = Intent(c,ReminderReceiver::class.java).setAction(op)
            .setData("quicknotes://task/$id".toUri()).putExtra("time",time)
        return PendingIntent.getBroadcast(c,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    fun cancel(c: Context, id: Long) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c,id,"fire"))
        c.getSystemService(NotificationManager::class.java).cancel(id.toString(),1)
    }
    fun sync(c: Context,e: Entry) {
        if (e.due == 0L || e.done || (e.fired && e.repeatDays == 0)) {
            if (!e.fired || e.done) cancel(c,e.id)
            return
        }
        if (!e.fired) c.getSystemService(NotificationManager::class.java).cancel(e.id.toString(),1)
        val am = c.getSystemService(AlarmManager::class.java)
        val time = e.nextAlert()
        val intent = pending(c,e.id,"fire",time)
        if (exact(c)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,intent)
                return
            } catch (_: SecurityException) { /* Access changed while scheduling. */ }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,intent)
    }

    fun notify(c: Context,e: Entry): Boolean {
        val manager = c.getSystemService(NotificationManager::class.java)
        val channel = if (e.alarm) ALARM else NORMAL
        val options = NotificationChannel(channel,if (e.alarm) "Alarms" else "Reminders",
            NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            if (e.alarm) setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
        manager.createNotificationChannel(options)
        if (!enabled(c) || manager.getNotificationChannel(channel).importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(c,0, Intent(c,MainActivity::class.java)
            .setData("quicknotes://task/${e.id}".toUri()).putExtra("task",e.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(c,channel)
            .setSmallIcon(R.drawable.ic_wave).setContentTitle(if (e.alarm) "Task alarm" else "Reminder")
            .setContentText(e.text).setStyle(NotificationCompat.BigTextStyle().bigText(e.text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(if (e.alarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open).setAutoCancel(true)
            .addAction(0,"Complete",pending(c,e.id,"complete",e.due))
            .addAction(0,"Snooze 10 min",pending(c,e.id,"snooze",e.due)).build()
        return try { manager.notify(e.id.toString(),1,notification); true } catch (_: SecurityException) { false }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> if (intent.data != null) return
            "fire", "snooze", "complete" -> if (intent.data?.host != "task") return
            else -> return
        }
        val result = goAsync()
        val app = context.applicationContext as QuickNotes
        CoroutineScope(Dispatchers.IO).launch {
            try { handle(app,intent) }
            finally { result.finish() }
        }
    }

    internal suspend fun handle(app: QuickNotes, intent: Intent) {
        val book = app.notebook
        book.load()
        val id = intent.data?.lastPathSegment?.toLongOrNull()
        if (id == null) {
            book.entries.value.filter { it.due > 0 }.forEach { Alerts.sync(app,it) }
            return
        }
        val e = book.entries.value.find { it.id == id && !it.done && it.due > 0 } ?: return
        val time = intent.getLongExtra("time",0)
        val now = System.currentTimeMillis()
        when (intent.action) {
            "fire" -> {
                if (e.fired && e.repeatDays==0) return
                if (!e.fired && time != e.nextAlert()) return
                if (e.fired && time<=e.due) return
                if (time > now + 1000) { Alerts.sync(app,e); return }
                val current = if (e.fired) e.copy(due=time) else e
                if (Alerts.notify(app,current)) book.save(current.copy(fired=true,snooze=0))
            }
            "complete", "snooze" -> if (e.due == time) {
                Alerts.cancel(app,id)
                book.save(if (intent.action == "snooze") e.copy(snooze=now+600000,fired=false)
                    else e.toggle(now))
            }
        }
    }
}

fun Entry.nextAlert(): Long = when {
    snooze>0 -> snooze
    fired && repeatDays>0 -> toggle().due
    else -> due
}

fun Entry.toggle(now: Long = System.currentTimeMillis()): Entry {
    if (repeatDays <= 0 || due <= 0 || done) return copy(done=!done, fired=false, snooze=0)
    var next = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
    do { next = next.plusDays(repeatDays.toLong()) } while (next.toInstant().toEpochMilli() <= now)
    return copy(due=next.toInstant().toEpochMilli(),fired=false,snooze=0)
}
