package com.sambhavjain.kharcha

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.util.Calendar

/** Home screen widget: aaj ka kharcha, safe daily limit, bank balance, aur quick +Cash button */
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

            val txs = Store.get(context).txs()
            val todaySpent = spent(txs.filter { it.time >= maxOf(dayStart, trackFrom) })
            val monthSpent = spent(txs.filter { it.time >= effMonth })
            val balSum = balances(txs).values.sum()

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

            when {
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

            val views = RemoteViews(context.packageName, R.layout.widget_kharcha)
            views.setTextViewText(R.id.widget_bal, if (balSum > 0) "Bal ${show(balSum)}" else "Active")
            views.setTextViewText(R.id.widget_today, show(todaySpent))
            views.setTextViewText(R.id.widget_month, "Month ${show(monthSpent)}")
            views.setTextViewText(R.id.widget_right_label, rightLabel)
            views.setTextViewText(R.id.widget_right_val, rightVal)
            views.setTextViewText(R.id.widget_right_sub, rightSub)
            views.setProgressBar(R.id.widget_bar, 100, barProgress, false)

            val openApp = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val openCash = PendingIntent.getActivity(
                context, 1,
                Intent(context, MainActivity::class.java).putExtra("openTab", "cash").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openApp)
            views.setOnClickPendingIntent(R.id.widget_cash_btn, openCash)
            manager.updateAppWidget(id, views)
        }
    }
}
