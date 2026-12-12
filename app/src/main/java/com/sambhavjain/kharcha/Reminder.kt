package com.sambhavjain.kharcha

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.util.Calendar

/** रोज़ 8:45 PM का एक अलार्म. कोई service या बार-बार जाँच नहीं। */
object Reminder {
    fun schedule(c: Context) {
        val now = System.currentTimeMillis()
        set(c, "daily", "reminder", nextAt(now, 20, 45))
        set(c, "weekly", "weekly", nextSunday(now, 20))
    }

    private fun set(c: Context, action: String, pref: String, at: Long) {
        val alarms = c.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(c, 0, Intent(c, DailyReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (!c.getSharedPreferences("p", 0).getBoolean(pref, true)) return alarms.cancel(pending)
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    fun check(c: Context) {
        val store = Store.get(c)
        if (c.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) store.sync(c)
        val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val open = store.txs().filter { it.time >= start && it.open }
        if (open.isNotEmpty()) Alerts.daily(c, open.size, -open.sumOf { it.amount })
    }
}

/** अलार्म बजने पर जाँच; phone restart, app update या समय बदलने पर अलार्म दोबारा लगाओ */
class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        Thread {
            try {
                if (i.action == "daily") Reminder.check(c)
                if (i.action == "weekly") Alerts.weeklyReport(c)
                Reminder.schedule(c)
            } finally { pending.finish() }
        }.start()
    }
}
