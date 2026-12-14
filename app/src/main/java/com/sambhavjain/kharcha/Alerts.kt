package com.sambhavjain.kharcha

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Telephony
import java.text.NumberFormat
import java.util.Locale

private const val CHANNEL = "pay"
const val DEMO = 999_999L
fun demoTx() = Tx(id = DEMO, time = System.currentTimeMillis(), amount = -2000, account = "0000", party = "sample@upi", balance = 95000)

fun money(p: Long): String {
    val f = NumberFormat.getNumberInstance(Locale("en", "IN"))
    f.minimumFractionDigits = if (p % 100 == 0L) 0 else 2
    f.maximumFractionDigits = 2
    return "₹" + f.format(Math.abs(p) / 100.0)
}

object Alerts {
    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java).also {
        it.createNotificationChannel(NotificationChannel(CHANNEL, "Payments", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun base(c: Context) = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setColor(0xFFFF7D68.toInt())
        .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
        .setPublicVersion(Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle("Gullak").setContentText("New update").build())

    private fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun quick(c: Context, id: Long) = PendingIntent.getActivity(c, id.toInt(),
        Intent(c, QuickActivity::class.java).setAction("quick.$id").putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun payment(c: Context, t: Tx) {
        if (!allowed(c)) return
        val name = findName(Store.get(c).names(), t.party) ?: t.party
        val dir = if (t.amount < 0) "paid" else "received"
        val who = if (name.isEmpty()) "" else (if (t.amount < 0) " to " else " from ") + name
        val left = t.balance?.let { " Balance ${money(it)}" }.orEmpty()
        val b = base(c).setContentTitle("${money(t.amount)} $dir$who").setContentIntent(quick(c, t.id))
        if (t.note.isNotEmpty()) {
            val tagText = if (t.category.isNotEmpty() && !t.note.equals(t.category, true)) "${t.note} (${t.category})" else t.note
            b.setContentText("Auto-tagged: $tagText.$left")
            val icon = Icon.createWithResource(c, R.drawable.ic_note)
            b.addAction(Notification.Action.Builder(icon, "Change", quick(c, t.id)).build())
            val alt = suggest("", t.party, Store.get(c).txs(), 6)
                .firstOrNull { !it.equals(t.note, true) && !it.equals(t.category, true) }
                ?.replaceFirstChar(Char::uppercase)
            if (alt != null) {
                val piAlt = PendingIntent.getBroadcast(
                    c, (t.id * 10 + 1).toInt(),
                    Intent(c, NoteReceiver::class.java).setAction("note.${t.id}.alt").putExtra("id", t.id).putExtra("word", alt),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                b.addAction(Notification.Action.Builder(icon, alt, piAlt).build())
            }
            val piClear = PendingIntent.getBroadcast(
                c, (t.id * 10 + 2).toInt(),
                Intent(c, NoteReceiver::class.java).setAction("note.${t.id}.clear").putExtra("id", t.id).putExtra("clear", true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(Notification.Action.Builder(icon, "Clear", piClear).build())
        }
        else if (t.amount > 0) {
            b.setContentText("Account ••${t.account}.$left")
            val icon = Icon.createWithResource(c, R.drawable.ic_note)
            listOf("Refund", "Loan").forEachIndexed { i, label ->
                val send = PendingIntent.getBroadcast(c, i, Intent(c, NoteReceiver::class.java).setAction("note.${t.id}.$i").putExtra("id", t.id).putExtra("word", label),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                b.addAction(Notification.Action.Builder(icon, label, send).build())
            }
            b.addAction(Notification.Action.Builder(icon, "More…", quick(c, t.id)).build())
        }
        else {
            b.setContentText((if (t.category.isNotEmpty() && t.category != "Other") "Sorted into ${t.category}. Add a word?" else "What was it?") + left)
            val words = suggest("", t.party, Store.get(c).txs(), 2)
            val icon = Icon.createWithResource(c, R.drawable.ic_note)
            words.forEachIndexed { i, w ->
                val label = w.replaceFirstChar(Char::uppercase)
                val send = PendingIntent.getBroadcast(c, (t.id * 10 + i).toInt(), Intent(c, NoteReceiver::class.java).setAction("note.${t.id}.$i").putExtra("id", t.id).putExtra("word", label),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                b.addAction(Notification.Action.Builder(icon, label, send).build())
            }
            // बाकी सारे शब्द और category छोटी खिड़की में, app खोले बिना
            b.addAction(Notification.Action.Builder(icon, "More…", quick(c, t.id)).build())
        }
        nm(c).notify(t.id.toInt(), b.build())
    }

    fun saved(c: Context, t: Tx) {
        if (!allowed(c)) return
        nm(c).notify(t.id.toInt(), base(c).setContentTitle("Saved: ${t.note}").setContentText("${money(t.amount)}, ${t.category}")
            .setOnlyAlertOnce(true).setTimeoutAfter(4000).setContentIntent(quick(c, t.id)).build())
    }

    fun cancel(c: Context, id: Long) = nm(c).cancel(id.toInt())

    /** अभी जुड़े payment से पहले वाला balance मेल नहीं खाता? */
    private fun checkGap(c: Context, t: Tx) {
        if (!allowed(c) || t.balance == null) return
        val g = findGaps(Store.get(c).txs()).firstOrNull { it.account == t.account && it.time == t.time } ?: return
        val open = PendingIntent.getActivity(c, -1, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm(c).notify(-t.id.toInt(), base(c).setContentTitle("A payment is missing")
            .setContentText("Account ••${g.account}: ${money(g.missing)} ${if (g.missing > 0) "spend" else "credit"} has no SMS.").setContentIntent(open).build())
    }

    fun announce(c: Context, t: Tx) { payment(c, t); checkGap(c, t); checkBudget(c) }

    fun alertLevels(c: Context): Set<Int> = c.getSharedPreferences("p", 0).getString("alerts", "80,100")!!.split(',').mapNotNull { it.toIntOrNull() }.toSet()

    /** चुने हुए हर % पर महीने में एक बार */
    fun checkBudget(c: Context) {
        checkLimits(c)
        checkWeek(c)
        val prefs = c.getSharedPreferences("p", 0)
        val mStart = monthStart(System.currentTimeMillis())
        val baseBudget = prefs.getLong("budget", 0)
        val extra = prefs.getLong("extra.$mStart", 0)
        val budget = if (baseBudget > 0) baseBudget + extra else 0L
        if (budget <= 0 || !allowed(c)) return
        val trackFrom = prefs.getLong("trackFrom", 0L)
        val start = maxOf(mStart, trackFrom)
        val spent = total(Store.get(c).txs().filter { it.time >= start })
        val fresh = alertLevels(c).filter { spent * 100 >= budget * it && !prefs.getBoolean("warned.$mStart.$budget.$it", false) }
        if (fresh.isEmpty()) return
        prefs.edit().apply { fresh.forEach { putBoolean("warned.$mStart.$budget.$it", true) } }.apply()
        nm(c).notify(-2, base(c).setContentTitle(if (spent >= budget) "Monthly budget crossed" else "${fresh.max()}% of budget used")
            .setContentText("${money(spent)} of ${money(budget)} spent this month.").build())
    }

    /** Banking/UPI app kholne par 0-battery reminder: aaj kitna kharch hua & aaj kitna safe hai */
    fun payGuard(c: Context) {
        if (!allowed(c)) return
        val prefs = c.getSharedPreferences("p", 0)
        val txs = Store.get(c).txs()
        val now = System.currentTimeMillis()
        val dayStart = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val mStart = monthStart(now)
        val trackFrom = prefs.getLong("trackFrom", 0L)
        val effMonthStart = maxOf(mStart, trackFrom)

        val todaySpent = spent(txs.filter { it.time >= maxOf(dayStart, trackFrom) })
        val monthSpent = spent(txs.filter { it.time >= effMonthStart })
        val balSum = balances(txs).values.sum()
        val baseBudget = prefs.getLong("budget", 0L)
        val extra = prefs.getLong("extra.$mStart", 0L)
        val effBudget = if (baseBudget > 0) baseBudget + extra else 0L

        val saveTarget = prefs.getLong("saveTarget", 0L)
        val saveDays = prefs.getInt("saveDays", 0)
        val savePoolPref = prefs.getLong("savePool", 0L)

        val pocketAmount = prefs.getLong("pocketAmount", 0L)
        val pocketDays = prefs.getInt("pocketDays", 0)
        val pocketStart = prefs.getLong("pocketStart", 0L)
        val pocketSave = prefs.getLong("pocketSave", 0L)

        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val dailyInfo = when {
            pocketAmount > 0 && pocketDays > 0 && pocketStart > 0 -> {
                val p = cycleDailyPace(txs, (pocketAmount - pocketSave).coerceAtLeast(0L), pocketStart, pocketDays, now)
                "Safe today ${money(p.dailyLimitToday)} (${money(p.leftToday.coerceAtLeast(0L))} left • Day ${p.dayNumber}/${p.totalDays})"
            }
            saveDays > 0 -> {
                val pool = if (savePoolPref > 0) savePoolPref else balSum
                val p = savingsPlan(pool, saveTarget, saveDays, todaySpent)
                "Safe/day ${money(p.safePerDay)} (${money(p.leftToday)} left today)"
            }
            effBudget > 0 -> {
                val f = forecast(monthSpent, effBudget, cal.get(java.util.Calendar.DAY_OF_MONTH), cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH))
                val perDay = f.perDay ?: 0L
                "Budget left ${money((effBudget - monthSpent).coerceAtLeast(0L))} • ~${money(perDay)}/day"
            }
            balSum > 0 -> "Bank balance ${money(balSum)}"
            else -> "Month spent ${money(monthSpent)}"
        }

        val title = "Aaj ${money(todaySpent)} kharch · Sambhal ke!"
        val body = buildString {
            append(dailyInfo)
            if (effBudget > 0 && saveDays > 0) append(" • Month ${money(monthSpent)}/${money(effBudget)}")
            if (balSum > 0 && saveDays > 0) append(" • Bal ${money(balSum)}")
        }
        val open = PendingIntent.getActivity(c, -9, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm(c).notify(-9, base(c).setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body)).setContentIntent(open).setTimeoutAfter(45_000).build())
    }

    /** category की limit के 80% और 100% पर महीने में एक-एक बार */
    private fun checkLimits(c: Context) {
        val prefs = c.getSharedPreferences("p", 0)
        val limits = parseLimits(prefs.getString("limits", "")!!)
        if (limits.isEmpty() || !allowed(c)) return
        val txs = Store.get(c).txs()
        limits.entries.forEachIndexed { i, (name, l) ->
            val limit = l.amount
            val start = periodStart(l.period, System.currentTimeMillis())
            val used = spentIn(txs, name, start)
            val level = if (used >= limit) 100 else if (used * 5 >= limit * 4) 80 else return@forEachIndexed
            val key = "limit.$start.$name.$limit."
            if (prefs.getBoolean(key + level, false)) return@forEachIndexed
            prefs.edit().putBoolean(key + level, true).putBoolean(key + 80, true).apply()
            nm(c).notify(-100 - i, base(c).setContentTitle(if (level == 100) "$name limit crossed" else "$name limit almost used")
                .setContentText("${money(used)} of ${money(limit)} for ${periods.getValue(l.period)}.").build())
        }
    }

    private fun checkWeek(c: Context) {
        val prefs = c.getSharedPreferences("p", 0)
        val limit = prefs.getLong("weekLimit", 0)
        if (limit <= 0 || !allowed(c)) return
        val start = periodStart("1W", System.currentTimeMillis())
        val used = spent(Store.get(c).txs().filter { it.time >= start })
        val level = if (used >= limit) 100 else if (used * 5 >= limit * 4) 80 else return
        val key = "week.$start.$limit."
        if (prefs.getBoolean(key + level, false)) return
        prefs.edit().putBoolean(key + level, true).putBoolean(key + 80, true).apply()
        nm(c).notify(-6, base(c).setContentTitle(if (level == 100) "Weekly limit crossed" else "Weekly limit almost used")
            .setContentText("${money(used)} of ${money(limit)} this week.").build())
    }

    fun weeklyReport(c: Context) {
        if (!allowed(c)) return
        val w = weekly(Store.get(c).txs(), System.currentTimeMillis())
        if (w.now == 0L) return
        val compare = if (w.before == 0L) "" else ", ${money(Math.abs(w.now - w.before))} ${if (w.now >= w.before) "more" else "less"} than last week"
        val tips = listOfNotNull(w.rose?.let { "$it up ${money(w.roseBy)}." }, w.cut?.let { "Halving $it saves about ${money(w.cutSaves / 100 * 100)} a month." }).joinToString(" ")
        val open = PendingIntent.getActivity(c, -5, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm(c).notify(-5, base(c).setContentTitle("This week ${money(w.now)}$compare").setContentText(tips)
            .setStyle(Notification.BigTextStyle().bigText(tips)).setContentIntent(open).build())
    }

    fun scanned(c: Context, r: Store.Scan) {
        if (!allowed(c)) return
        nm(c).notify(-4, base(c).setContentTitle("SMS scan complete").setContentText("${r.bank} bank SMS found, ${r.added.size} new.").setTimeoutAfter(60_000).build())
    }

    fun daily(c: Context, count: Int, amount: Long) {
        if (!allowed(c)) return
        val open = PendingIntent.getActivity(c, -3, Intent(c, MainActivity::class.java).putExtra("unnamed", true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm(c).notify(-3, base(c).setContentTitle("${money(amount)} has no note today")
            .setContentText("$count ${if (count == 1) "payment is" else "payments are"} not written down yet. Tap to fill.").setContentIntent(open).build())
    }

    /** नमूना notifications (untagged + auto-tagged Change demo), कोई data save नहीं होता */
    fun test(c: Context) {
        payment(c, demoTx())
        if (!allowed(c)) return
        payment(c, Tx(id = DEMO + 1, time = System.currentTimeMillis(), amount = -2000, account = "0000", party = "sharmatea@okicici", note = "chai", category = "Chai", balance = 93000))
    }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(i) ?: return
        val pending = goAsync()
        Thread {
            try {
                parts.groupBy { it.originatingAddress.orEmpty() }.forEach { (from, list) ->
                    Store.get(c).take(from, list.joinToString("") { it.messageBody.orEmpty() }, System.currentTimeMillis())?.let { Alerts.announce(c, it) }
                }
            } finally { pending.finish() }
        }.start()
    }
}

class NoteReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getLongExtra("id", 0)
        val clear = i.getBooleanExtra("clear", false)
        val text = i.getStringExtra("word").orEmpty()
        if (!clear && text.isEmpty()) return
        val pending = goAsync()
        Thread {
            try {
                if (clear) {
                    val cleared = if (id >= DEMO) demoTx().copy(id = id, note = "", category = "") else Store.get(c).clearTag(id)
                    if (cleared != null) Alerts.payment(c, cleared) else Alerts.cancel(c, id)
                } else {
                    val t = if (id >= DEMO) demoTx().copy(id = id, note = text, category = readNote(text, Store.builtIn, emptyList()).first) else Store.get(c).setNote(id, text)
                    if (t == null) Alerts.cancel(c, id) else { Alerts.saved(c, t); if (id < DEMO) Alerts.checkBudget(c) }
                }
            } finally { pending.finish() }
        }.start()
    }
}
