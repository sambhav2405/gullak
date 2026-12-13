package com.sambhavjain.kharcha

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.util.Calendar

/** Home screen widget: aaj ka kharcha, mahine ka kharcha, aur budget / bank balance bina app khole */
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
            val budget = prefs.getLong("budget", 0L)
            val txs = Store.get(context).txs()
            val now = System.currentTimeMillis()
            val dayStart = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val monthStart = Calendar.getInstance().apply {
                timeInMillis = dayStart
                set(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis

            val todaySpent = spent(txs.filter { it.time >= dayStart })
            val monthSpent = spent(txs.filter { it.time >= monthStart })
            val balSum = balances(txs).values.sum()

            fun show(p: Long) = if (hidden) "₹ ••••" else money(p)
            val sub = buildString {
                append("Month ${show(monthSpent)}")
                if (budget > 0) {
                    append(if (monthSpent > budget) "  •  ${show(monthSpent - budget)} over" else "  •  ${show(budget - monthSpent)} left")
                } else if (balSum > 0) {
                    append("  •  Bal ${show(balSum)}")
                }
            }

            val views = RemoteViews(context.packageName, R.layout.widget_kharcha)
            views.setTextViewText(R.id.widget_today, show(todaySpent))
            views.setTextViewText(R.id.widget_sub, sub)
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            manager.updateAppWidget(id, views)
        }
    }
}
