package com.sambhavjain.kharcha

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

/** असली घर की screen, नमूना data के साथ, चुनी theme में */
@Composable
private fun ThemeSample(theme: Theme, modifier: Modifier) {
    val sample = remember { sampleApp() }
    CompositionLocalProvider(LocalTheme provides theme) {
        Box(modifier.clip(RoundedCornerShape(30.dp)).background(theme.bg).border(3.dp, LocalContentBorder, RoundedCornerShape(30.dp))) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 90.dp)) { Home(sample) }
            NavBar("home", {}, Modifier.align(Alignment.BottomCenter).padding(10.dp))
        }
    }
}

private val LocalContentBorder = Color(0x55808080)

/** SMS scan: चलते समय घूमता घेरा, पूरा होने पर उछलता हुआ tick. result null = अभी चल रहा है */
@Composable
fun ScanPopup(result: Store.Scan?, close: () -> Unit) {
    val t = LocalTheme.current
    Dialog({ if (result != null) close() }) {
        Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(24.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val spin by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
                val pop by animateFloatAsState(if (result == null) 0.8f else 1f, spring(dampingRatio = 0.35f, stiffness = 300f), label = "pop")
                Canvas(Modifier.size(96.dp).scale(pop)) {
                    val w = 10.dp.toPx()
                    if (result == null) {
                        drawCircle(t.ink.copy(0.1f), size.minDimension / 2 - w, style = Stroke(w))
                        drawArc(t.hero, spin, 100f, false, Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w), style = Stroke(w, cap = StrokeCap.Round))
                    } else {
                        drawCircle(t.mint)
                        drawPath(Path().apply { moveTo(size.width * .28f, size.height * .52f); lineTo(size.width * .44f, size.height * .67f); lineTo(size.width * .73f, size.height * .36f) },
                            onColor(t.mint), style = Stroke(w, cap = StrokeCap.Round))
                    }
                }
                T(if (result == null) "Reading your bank SMS…" else "Scan complete", 20, Modifier.padding(top = 16.dp), bold = true, center = true)
                if (result != null) {
                    T("${result.bank} bank SMS found\n${result.added.size} new added" + if (result.latest > 0) "\nLatest: ${fmt("d MMM, h:mm a", result.latest)}" else "",
                        14, Modifier.padding(top = 8.dp, bottom = 16.dp), color = t.dim, center = true)
                    Cta("Done", modifier = Modifier.fillMaxWidth(), onClick = close)
                }
            }
        }
    }
}

@Composable
private fun BudgetCard(budget: Long, alerts: Set<Int>, set: (Long, Set<Int>) -> Unit) {
    val t = LocalTheme.current
    var limit by remember { mutableStateOf(if (budget > 0) (budget / 100).toString() else "") }
    var custom by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    val rupees = limit.toLongOrNull() ?: 0
    if (done) DonePopup(if (rupees > 0) "Budget saved" else "Budget turned off",
        if (rupees > 0) "${money(rupees * 100)} a month" + if (alerts.isEmpty()) "" else "\nAlerts at " + alerts.sorted().joinToString { "$it%" } else "You will get no budget alerts.") { done = false }
    Puff(Modifier.fillMaxWidth()) {
        Column {
            T("The most you want to spend in one month. Home shows how much is left, and you get a notification when spending reaches a level you pick below.", 13, Modifier.padding(bottom = 10.dp), color = t.dim)
            Field(limit, { limit = it.filter(Char::isDigit).take(8) }, "Monthly budget in ₹, e.g. 8000", number = true)
            T("Notify me at", 14, Modifier.padding(top = 4.dp), bold = true)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                (listOf(50, 70, 80, 90, 100) + alerts).distinct().sorted().forEach { p ->
                    Chip("$p%", p in alerts) { set(rupees * 100, if (p in alerts) alerts - p else alerts + p) }
                }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), verticalAlignment = Alignment.CenterVertically) {
                Field(custom, { custom = it.filter(Char::isDigit).take(3) }, "Other %, e.g. 65", number = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Cta("Add", t.butter, Modifier.padding(bottom = 8.dp).fillMaxHeight()) { custom.toIntOrNull()?.takeIf { it in 1..200 }?.let { set(rupees * 100, alerts + it); custom = "" } }
            }
            if (rupees > 0 && alerts.isNotEmpty()) T("With ${money(rupees * 100)}: " + alerts.sorted().joinToString(", ") { "$it% at ${money(rupees * it)}" }, 13, Modifier.padding(vertical = 8.dp), bold = true)
            Cta(if (rupees * 100 == budget) (if (budget > 0) "Budget saved" else "Budget is off") else "Save budget", modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { set(rupees * 100, alerts); done = true }
        }
    }
}

class SettingsActions(
    val apply: (Theme) -> Unit, val export: () -> Unit, val grant: () -> Unit, val test: () -> Unit, val rescan: () -> Unit,
    val setBudget: (Long, Set<Int>) -> Unit, val setReminder: (Boolean) -> Unit,
    val statement: () -> Unit, val pasteStatement: () -> Unit = {}, val listenerSettings: () -> Unit, val setWeekly: (Boolean) -> Unit, val setWeekLimit: (Long) -> Unit,
    val checkUpdate: () -> Unit = {}, val backup: () -> Unit = {}, val restore: () -> Unit = {},
    val trackFrom: Long = 0L, val setTrackFrom: (Long) -> Unit = {}, val guessOld: () -> Unit = {},
    val payGuardOn: Boolean = false, val setPayGuard: (Boolean) -> Unit = {}, val payGuardAccess: () -> Unit = {}, val testPayGuard: () -> Unit = {},
    val isGuardEnabled: Boolean = false,
    val smsFloor: Long = 0L, val deleteBefore: (Long) -> Unit = {}, val retentionDays: Int = 0, val setRetentionDays: (Int) -> Unit = {},
    val restoreYearSms: () -> Unit = {}, val openTour: () -> Unit = {},
    val appLockOn: Boolean = false, val setAppLock: (Boolean) -> Unit = {}
)

@Composable
fun Settings(weekLimit: Long, current: Theme, weeklyOn: Boolean, listening: Boolean, permitted: Boolean, budget: Long, alerts: Set<Int>, reminder: Boolean, act: SettingsActions) {
    val t = LocalTheme.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var preview by remember { mutableStateOf<Theme?>(null) }
    preview?.let { p ->
        androidx.activity.compose.BackHandler { preview = null }
        Heading(p.title)
        ThemeSample(p, Modifier.fillMaxWidth().height(520.dp))
        T("Scroll to explore. This is sample data.", 12, Modifier.padding(vertical = 8.dp), color = t.onBg)
        BtnRow {
            Cta("Back", t.card, Modifier.weight(1f).fillMaxHeight()) { preview = null }
            Cta(if (p.id == current.id) "In use" else "Apply", t.hero, Modifier.weight(1f).fillMaxHeight()) { act.apply(p); preview = null }
        }
        return
    }
    Heading("Feature guide")
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), color = t.mint, onClick = act.openTour) {
        val ink = onColor(t.mint)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Watch animated feature guide", 15, color = ink, bold = true)
                T("Kaun sa feature kis kaam aata hai — step by step dekhein", 12, color = ink.copy(0.8f))
            }
            T("Play ▶", 14, color = ink, bold = true)
        }
    }
    var pendingDeleteCutoff by remember { mutableStateOf<Long?>(null) }
    var showLayers by remember { mutableStateOf(false) }
    if (showLayers) Dialog({ showLayers = false }) {
        Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                T("How Gullak catches payments", 18, bold = true)
                T("Banks often send no SMS for small payments (under about ₹500). So Gullak watches 4 places:", 13, color = t.dim)
                T("1  Bank SMS: the main source. Money in and out.", 14)
                T("2  Payment app alerts (GPay, PhonePe, Paytm, BHIM): turn on Notification access.", 14)
                T("3  SMS app alerts: catches SMS that skipped the inbox.", 14)
                T("4  Mini statement: Share your bank's statement (PDF, screenshot or text) to Gullak. It adds only what is missing, matched by UPI reference.", 14)
                T("A balance gap on the Home screen tells you when something is missing.", 13, color = t.dim)
                Cta("Got it", modifier = Modifier.fillMaxWidth()) { showLayers = false }
            }
        }
    }
    var confirmYearRestore by remember { mutableStateOf(false) }

    Heading("SMS & Statements")
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Import a bank statement: PDF, screenshot or text, from any bank.", 13, color = t.dim)
            Cta("Import PDF / Screenshot / Photo", t.butter, Modifier.fillMaxWidth(), act.statement)
            Cta("Paste mini statement text", t.card, Modifier.fillMaxWidth(), act.pasteStatement)
            val ctxP = LocalContext.current
            var keep by remember { mutableStateOf(Receipts.keepDays(ctxP)) }
            Cta("Keep photo after reading: " + when (keep) { 0 -> "No, delete"; 7 -> "7 days"; 30 -> "30 days"; else -> "Always" }, t.card, Modifier.fillMaxWidth()) {
                keep = when (keep) { 0 -> 7; 7 -> 30; 30 -> -1; else -> 0 }; Receipts.setKeepDays(ctxP, keep)
            }
            Cta("? Why some payments are missed", t.card, Modifier.fillMaxWidth()) { showLayers = true }
            BtnRow {
                Cta("Scan SMS", t.mint, Modifier.weight(1f).fillMaxHeight(), act.rescan)
                Cta("Restore 1-Yr", t.card, Modifier.weight(1f).fillMaxHeight()) { confirmYearRestore = true }
            }
            if (!permitted) Cta("Allow SMS Access", t.hero, Modifier.fillMaxWidth(), act.grant)
        }
    }
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = act.listenerSettings) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Read PhonePe, Paytm, GPay & Telegram alerts", 15, bold = true)
                T("Captures shop names & missed app payments without creating duplicate entries when bank SMS arrives.", 12, color = t.dim)
            }
            T(if (listening) "On" else "Off", 14, color = t.accent, bold = true)
        }
    }
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = act.payGuardAccess) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Pay alert on opening UPI / Bank app", 15, bold = true)
                    T("Shows today's spend & daily safe limit when PhonePe/GPay/Bank opens (0% background battery).", 12, color = t.dim)
                }
                T(if (act.isGuardEnabled) "On" else "Setup", 14, color = t.accent, bold = true)
            }
            BtnRow {
                Cta(if (act.payGuardOn) "Alerts Active ✓" else "Alerts Paused", if (act.payGuardOn) t.mint else t.card, Modifier.weight(1f).fillMaxHeight()) { act.setPayGuard(!act.payGuardOn) }
                Cta("Test Alert", t.butter, Modifier.weight(1f).fillMaxHeight()) { act.testPayGuard() }
            }
        }
    }
    Heading("Start fresh & clean old history")
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T(
                if (act.trackFrom > 0L) "Tracking budget & limits since ${fmt("d MMM yyyy", act.trackFrom)}. Older SMS are still kept in History."
                else "Start counting budgets fresh from today or any custom date.",
                13, color = t.dim
            )
            BtnRow {
                Cta("Track Today", t.mint, Modifier.weight(1f).fillMaxHeight()) {
                    val cal = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                    }
                    act.setTrackFrom(cal.timeInMillis)
                }
                Cta("Pick Date", t.butter, Modifier.weight(1f).fillMaxHeight()) {
                    val c = java.util.Calendar.getInstance().apply { if (act.trackFrom > 0) timeInMillis = act.trackFrom }
                    android.app.DatePickerDialog(context, { _, y, m, d ->
                        val picked = java.util.Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
                        act.setTrackFrom(picked)
                    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                }
            }
            if (act.trackFrom > 0L) Cta("Show all history in budget again", t.card, Modifier.fillMaxWidth()) { act.setTrackFrom(0L) }
        }
    }
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column {
            T("Delete old history (won't come back on sync)", 15, bold = true)
            T(
                if (act.smsFloor > 0L) "Locked before ${fmt("d MMM yyyy", act.smsFloor)} — normal sync keeps it deleted."
                else "Permanently remove older entries without re-syncing them.",
                12, Modifier.padding(top = 3.dp, bottom = 10.dp), color = t.dim
            )
            val mStart = monthStart(System.currentTimeMillis())
            BtnRow {
                Cta("Before ${fmt("d MMM", mStart)}", t.butter, Modifier.weight(1f).fillMaxHeight()) { pendingDeleteCutoff = mStart }
                Cta("Pick Date", t.card, Modifier.weight(1f).fillMaxHeight()) {
                    val c = java.util.Calendar.getInstance()
                    android.app.DatePickerDialog(context, { _, y, m, d ->
                        pendingDeleteCutoff = java.util.Calendar.getInstance().apply { set(y, m, d, 0, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
                    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
                }
            }
            T("Auto-delete older than:", 12, Modifier.padding(top = 10.dp), bold = true)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(6.dp)) {
                listOf(0 to "Keep all", 30 to "30d", 90 to "90d", 180 to "180d").forEach { (d, label) ->
                    Chip(label, act.retentionDays == d, Modifier.weight(1f)) { act.setRetentionDays(d) }
                }
            }
        }
    }
    pendingDeleteCutoff?.let { cut ->
        androidx.compose.ui.window.Dialog({ pendingDeleteCutoff = null }) {
            Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
                Column {
                    T("Delete history before ${fmt("d MMM yyyy", cut)}?", 17, bold = true)
                    T("Is date se purane saare transactions delete ho jayenge aur regular SMS sync mein wapas nahi aayenge.", 13, Modifier.padding(vertical = 8.dp), color = t.dim)
                    BtnRow {
                        Cta("Cancel", t.card, Modifier.weight(1f).fillMaxHeight()) { pendingDeleteCutoff = null }
                        Cta("Delete", t.hero, Modifier.weight(1f).fillMaxHeight()) { act.deleteBefore(cut); pendingDeleteCutoff = null }
                    }
                }
            }
        }
    }
    if (confirmYearRestore) {
        androidx.compose.ui.window.Dialog({ confirmYearRestore = false }) {
            Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
                Column {
                    T("Bring back 1-year SMS?", 17, bold = true)
                    T("Aapke phone ke SMS inbox se pichle 1 saal ke bank SMS wapas import kiye jayenge.", 13, Modifier.padding(vertical = 8.dp), color = t.dim)
                    BtnRow {
                        Cta("Cancel", t.card, Modifier.weight(1f).fillMaxHeight()) { confirmYearRestore = false }
                        Cta("Bring back", t.mint, Modifier.weight(1f).fillMaxHeight()) { confirmYearRestore = false; act.restoreYearSms() }
                    }
                }
            }
        }
    }
    Heading("Monthly budget")
    BudgetCard(budget, alerts, act.setBudget)
    Heading("Weekly limit")
    Puff(Modifier.fillMaxWidth()) {
        var rupees by remember { mutableStateOf(if (weekLimit > 0) (weekLimit / 100).toString() else "") }
        var done by remember { mutableStateOf(false) }
        Column {
            T("Your target for Monday to Sunday. Payments marked “not counted” are left out.", 13, Modifier.padding(bottom = 10.dp), color = t.dim)
            Field(rupees, { rupees = it.filter(Char::isDigit).take(7) }, "e.g. 2000 (empty = off)", number = true)
            Cta("Save weekly limit", modifier = Modifier.fillMaxWidth()) { act.setWeekLimit((rupees.toLongOrNull() ?: 0) * 100); done = true }
        }
        if (done) DonePopup(if (weekLimit > 0) "Weekly limit saved" else "Weekly limit off", if (weekLimit > 0) "${money(weekLimit)} a week\nAlerts at 80% and 100%" else "No weekly alerts.") { done = false }
    }
    Heading("Notifications")
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { act.setReminder(!reminder) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("Daily reminder at 8:45 PM", 15, bold = true); T("Only when today has payments without a note", 12, color = t.dim) }
            T(if (reminder) "On" else "Off", 14, color = t.accent, bold = true)
        }
    }
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { act.setWeekly(!weeklyOn) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("Weekly report on Sunday 8 PM", 15, bold = true); T("What went up and where you can save", 12, color = t.dim) }
            T(if (weeklyOn) "On" else "Off", 14, color = t.accent, bold = true)
        }
    }
    Cta("Send test notification", t.mint, Modifier.fillMaxWidth(), act.test)
    Heading("Look")
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        val ctx = LocalContext.current
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            T("Bottom bar", 15, bold = true)
            NavCfg.order.forEachIndexed { i, key ->
                val label = NavCfg.names.first { it.first == key }.second
                val on = key !in NavCfg.hidden
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(label, 15, Modifier.weight(1f), color = if (on) t.ink else t.dim)
                    Cta("▲", t.card, Modifier.padding(end = 6.dp)) {
                        if (i > 0) { NavCfg.order = NavCfg.order.toMutableList().also { java.util.Collections.swap(it, i, i - 1) }; NavCfg.save(ctx) }
                    }
                    Cta(if (on) "Shown" else "Hidden", if (on) t.mint else t.card) {
                        val shownCount = NavCfg.order.count { it !in NavCfg.hidden }
                        if (!on) NavCfg.hidden = NavCfg.hidden - key else if (shownCount > 3) NavCfg.hidden = NavCfg.hidden + key
                        NavCfg.save(ctx)
                    }
                }
            }
            Cta(if (NavCfg.labels) "Names under icons: On" else "Names under icons: Off", t.butter, Modifier.fillMaxWidth()) { NavCfg.labels = !NavCfg.labels; NavCfg.save(ctx) }
        }
    }
    Heading("Theme")
    themes.forEach { theme ->
        Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { preview = theme }, padding = PaddingValues(14.dp, 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(theme.bg).border(2.dp, LocalContentBorder, RoundedCornerShape(14.dp)).padding(8.dp)) {
                    listOf(theme.hero, theme.mint, theme.butter).forEach { Box(Modifier.padding(horizontal = 2.dp).size(14.dp, 28.dp).clip(RoundedCornerShape(8.dp)).background(it)) }
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { T(theme.title, 17, bold = true); T(theme.line, 12, color = t.dim) }
                T(if (theme.id == current.id) "On" else "Preview", 13, color = t.accent, bold = true)
            }
        }
    }
    Heading("About")
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        val ctx = LocalContext.current
        val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty() }
        fun open(url: String, action: String = android.content.Intent.ACTION_VIEW) =
            runCatching { ctx.startActivity(android.content.Intent(action, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Gullak  v$version", 18, bold = true)
            T("Made by Sambhav Jain", 14, color = t.dim)
            Cta("Email: jainsambhav877@gmail.com", t.card, Modifier.fillMaxWidth()) { open("mailto:jainsambhav877@gmail.com", android.content.Intent.ACTION_SENDTO) }
            Cta("All my apps (website)", t.card, Modifier.fillMaxWidth()) { open("https://sambhav2405.github.io/apps/") }
            Cta("Source code", t.card, Modifier.fillMaxWidth()) { open("https://github.com/sambhav2405/gullak") }
            Cta("Check for update", t.butter, Modifier.fillMaxWidth(), act.checkUpdate)
            T("Free, no ads, your data stays on this phone. Thanks to ML Kit (on-device text reading) and ZXing (QR).", 12, color = t.dim)
        }
    }
    Heading("Privacy, lock & data")
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { act.setAppLock(!act.appLockOn) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("App Lock (Fingerprint / PIN)", 15, bold = true)
                T("Ask device lock every time Gullak opens", 12, color = t.dim)
            }
            T(if (act.appLockOn) "On" else "Off", 14, color = t.accent, bold = true)
        }
    }
    Puff(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        T("Internet is used only to check GitHub releases for app updates. Cloud backup is off. Your notes, UPI names, categories and rules stay through app updates.", 13)
    }
    BtnRow(Modifier.padding(bottom = 10.dp)) {
        Cta("Backup (JSON)", t.mint, Modifier.weight(1f).fillMaxHeight(), act.backup)
        Cta("Restore", t.card, Modifier.weight(1f).fillMaxHeight(), act.restore)
    }
    BtnRow {
        Cta("Export CSV", t.card, Modifier.weight(1f).fillMaxHeight(), act.export)
        Cta("Check Update", t.butter, Modifier.weight(1f).fillMaxHeight(), act.checkUpdate)
    }
    T("The exported file is not encrypted. Keep it somewhere safe.", 12, Modifier.padding(top = 8.dp), color = t.onBg)
}
