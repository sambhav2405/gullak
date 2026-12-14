package com.sambhavjain.kharcha

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.util.Calendar

/** Home screen widget: aaj ka kharcha, safe limit, bank balance, udhaar, last spend aur Scan/Cash/Hisab shortcuts */
class KharchaWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) render(context, manager, id)
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, KharchaWidget::class.java))
            if (ids.isEmpty()) return
            for (id in ids) render(context, manager, id)
        }

        private fun render(context: Context, manager: AppWidgetManager, id: Int) {
            val prefs = context.getSharedPreferences("p", 0)
            val hidden = prefs.getBoolean("hidden", false)
            val trackFrom = prefs.getLong("trackFrom", 0L)
            val now = System.currentTimeMillis()
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val dayStart = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val mStart = monthStart(now)
            val effMonth = maxOf(mStart, trackFrom)

            val store = Store.get(context)
            val txs = store.txs()
            val names = store.names()
            val todaySpent = spent(txs.filter { it.time >= maxOf(dayStart, trackFrom) })
            val monthSpent = spent(txs.filter { it.time >= effMonth })
            val balSum = balances(txs).values.sum()
            val udhaarDue = udhaarLedger(txs, names).filter { it.netDue > 0 }.sumOf { it.netDue }
            val unnamed = txs.count { it.time >= trackFrom && it.open }

            val baseBudget = prefs.getLong("budget", 0L)
            val extraBudget = prefs.getLong("extra.$mStart", 0L)
            val effBudget = if (baseBudget > 0) baseBudget + extraBudget else 0L

            val saveTarget = prefs.getLong("saveTarget", 0L)
            val saveDays = prefs.getInt("saveDays", 0)
            val savePoolPref = prefs.getLong("savePool", 0L)

            fun show(p: Long) = if (hidden) "₹ ••••" else money(p)

            var rightLabel = "Safe / day"
            var rightVal = "Set plan"
            var rightSub = "Tap to plan"
            var barProgress = 0

            val pocketAmount = prefs.getLong("pocketAmount", 0L)
            val pocketDays = prefs.getInt("pocketDays", 0)
            val pocketStart = prefs.getLong("pocketStart", 0L)
            val pocketSave = prefs.getLong("pocketSave", 0L)

            when {
                pocketAmount > 0 && pocketDays > 0 && pocketStart > 0 -> {
                    val p = cycleDailyPace(txs, (pocketAmount - pocketSave).coerceAtLeast(0L), pocketStart, pocketDays, now)
                    rightLabel = "Safe today (D${p.dayNumber}/${p.totalDays})"
                    rightVal = show(p.dailyLimitToday)
                    rightSub = if (p.leftToday >= 0) "Left ${show(p.leftToday)}" else "Over ${show(-p.leftToday)}"
                    barProgress = if (p.dailyLimitToday > 0) ((todaySpent * 100 / p.dailyLimitToday).toInt().coerceIn(0, 100)) else 0
                }
                saveDays > 0 -> {
                    val pool = if (savePoolPref > 0) savePoolPref else balSum
                    val p = savingsPlan(pool, saveTarget, saveDays, todaySpent)
                    rightVal = show(p.safePerDay)
                    rightSub = "Left today ${show(p.leftToday)}"
                    barProgress = if (p.safePerDay > 0) ((todaySpent * 100 / p.safePerDay).toInt().coerceIn(0, 100)) else 0
                }
                effBudget > 0 -> {
                    val f = forecast(monthSpent, effBudget, cal.get(Calendar.DAY_OF_MONTH), cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    rightLabel = if (monthSpent > effBudget) "Over budget" else "Left / day"
                    rightVal = if (monthSpent > effBudget) show(monthSpent - effBudget) else show(f.perDay ?: 0L)
                    rightSub = if (monthSpent > effBudget) "Plan ${show(effBudget)}" else "Left ${show(effBudget - monthSpent)}"
                    barProgress = ((monthSpent * 100 / effBudget).toInt().coerceIn(0, 100))
                }
                else -> {
                    val topCat = categorySpend(txs, effMonth, now + 1).entries.maxByOrNull { it.value }
                    if (topCat != null) {
                        rightLabel = "Top spend"
                        rightVal = topCat.key
                        rightSub = show(topCat.value)
                    }
                }
            }

            val lastTx = txs.firstOrNull { it.time >= trackFrom }
            val lastText = buildString {
                if (unnamed > 0) append("$unnamed unnamed • ")
                if (lastTx != null) {
                    val who = lastTx.note.ifEmpty { findName(names, lastTx.party) ?: lastTx.party }.ifEmpty { if (lastTx.amount > 0) "Credit" else "Spend" }
                    val sign = if (lastTx.amount > 0) "+" else "−"
                    append("Last: $sign${show(lastTx.amount)} $who")
                } else {
                    append("Ready — SMS & app alerts active")
                }
            }

            val views = RemoteViews(context.packageName, R.layout.widget_kharcha)
            views.setTextViewText(R.id.widget_bal, if (balSum > 0) "Bal ${show(balSum)}" else "Active")
            if (udhaarDue > 0) {
                views.setViewVisibility(R.id.widget_udhaar, View.VISIBLE)
                views.setTextViewText(R.id.widget_udhaar, "Lena ${show(udhaarDue)}")
            } else {
                views.setViewVisibility(R.id.widget_udhaar, View.GONE)
            }
            views.setTextViewText(R.id.widget_today, show(todaySpent))
            views.setTextViewText(R.id.widget_month, "Today • Month ${show(monthSpent)}")
            views.setTextViewText(R.id.widget_right_val, rightVal)
            views.setTextViewText(R.id.widget_right_sub, "$rightLabel • $rightSub")
            views.setTextViewText(R.id.widget_last, lastText)
            views.setProgressBar(R.id.widget_bar, 100, barProgress, false)

            fun act(req: Int, tab: String?): PendingIntent {
                val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (tab != null) i.putExtra("openTab", tab)
                return PendingIntent.getActivity(context, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            views.setOnClickPendingIntent(R.id.widget_root, act(0, null))
            views.setOnClickPendingIntent(R.id.widget_scan_btn, act(1, "scan"))
            views.setOnClickPendingIntent(R.id.widget_cash_btn, act(2, "cash"))
            views.setOnClickPendingIntent(R.id.widget_hisab_btn, act(3, "stats"))
            manager.updateAppWidget(id, views)
        }
    }
}
