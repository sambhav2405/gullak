package com.sambhavjain.kharcha

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import java.util.Calendar

/**
 * Battery-friendly guard: Windows change event ONLY on banking/UPI apps declared in pay_guard_config.xml.
 * Zero polling, zero background loop.
 */
class PayGuardService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val now = System.currentTimeMillis()
        val prefs = getSharedPreferences("p", 0)
        if (!prefs.getBoolean("payGuard", true)) return
        val lastPkg = prefs.getString("lastGuardPkg", "")
        val lastAt = prefs.getLong("lastGuardAt", 0L)
        if (pkg == lastPkg && now - lastAt < 15 * 60_000L) return
        if (now - lastAt < 120_000L) return
        prefs.edit().putString("lastGuardPkg", pkg).putLong("lastGuardAt", now).apply()

        val ctx = applicationContext
        Thread { Alerts.payGuard(ctx) }.start()
    }

    override fun onInterrupt() {}
}
