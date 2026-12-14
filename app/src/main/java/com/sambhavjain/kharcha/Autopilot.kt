package com.sambhavjain.kharcha

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

private val goodGreen = Color(0xFF12996B)

private fun copyAgentBrief(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Gullak Autopilot Brief", text))
    Toast.makeText(ctx, "Agent brief copied — paste into your AI agent!", Toast.LENGTH_SHORT).show()
}

private fun shareAgentBrief(ctx: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, "Send Gullak brief to Agent"))
}

private fun rs0(p: Long) = money(p / 100 * 100)

private fun logHabitCash(app: App, ctx: Context, h: ForgottenHabit) {
    val store = app.store ?: return
    Thread {
        store.add(Tx(time = System.currentTimeMillis(), amount = -h.amount, account = "", party = h.party, note = h.note, category = h.category, source = "cash"), null)
        Alerts.checkBudget(ctx)
    }.start()
    Toast.makeText(ctx, "Logged ${rs0(h.amount)} ${h.note}", Toast.LENGTH_SHORT).show()
}

@Composable
private fun AutoBar(fraction: Float, color: Color, height: Int = 8) =
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(height.dp)).background(LocalTheme.current.ink.copy(0.1f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(height.dp)).background(color))
    }

/** Plain explanation of every tab so first-time users never feel confused. */
@Composable
fun MenuGuideDialog(onClose: () -> Unit) {
    val t = LocalTheme.current
    Dialog(onClose) {
        Puff(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                T("Gullak Menu Guide", 18, bold = true)
                T("Har menu ka kya kaam hai — bilkul simple:", 12, color = t.dim)
                listOf(
                    "Home" to "Balance, aaj kitna safe hai, naya paisa (₹500+) aane par split aur bhoola kharcha 1-tap add.",
                    "History" to "Aapke saare Bank SMS, UPI aur Cash entries — search karein ya tap karke category badlein.",
                    "Cash" to "Haath ke cash kharch ya dost ka udhaar (lena/dena) 2 second me likhein.",
                    "Insights → Autopilot" to "Kis time (Morning/Evening/Night) zyada kharch hota hai, Month-end prediction, Category budgets aur Shift.",
                    "Insights → Date & Hisab" to "Ek date se doosri date tak opening se closing bank balance ka poora hisab.",
                    "Rules" to "Baar-baar aane wale stall/payment ko auto-tag karne ke liye (2–3 baar tick par khud banta hai).",
                    "Settings (⚙)" to "PDF statement import, Monthly budget, UPI Pay alert, Backup aur App updates."
                ).forEach { (name, why) ->
                    Column {
                        T(name, 13, bold = true, color = t.accent)
                        T(why, 12, color = t.ink)
                    }
                }
                Cta("Samajh gaya", modifier = Modifier.fillMaxWidth(), onClick = onClose)
            }
        }
    }
}

/** Jab naya paisa (e.g. ₹500) aaye ya starting krni ho: dynamic Daily Limit + per-category breakdown + Shift. */
@Composable
fun DailyPocketCard(app: App) {
    val t = LocalTheme.current
    val now = System.currentTimeMillis()
    var planStartModal by remember { mutableStateOf<Pair<Long, Tx?>?>(null) }
    var shifting by remember { mutableStateOf(false) }

    val freshDep = remember(app.txs, app.trackFrom, app.lastPlannedDepositId) {
        detectFreshDeposit(app.txs, app.trackFrom, app.lastPlannedDepositId, now)
    }
    val hasPocket = app.pocketAmount > 0L && app.pocketDays > 0 && app.pocketStart > 0L
    val cycle = remember(app.txs, app.pocketAmount, app.pocketSave, app.pocketStart, app.pocketDays) {
        if (!hasPocket) null
        else cycleDailyPace(app.txs, (app.pocketAmount - app.pocketSave).coerceAtLeast(0L), app.pocketStart, app.pocketDays, now)
    }
    val shifts = remember(app.txs, app.limits) { suggestBudgetShifts(app.txs, app.limits, now) }
    fun show(p: Long) = if (app.hidden) "₹ ••••" else rs0(p)

    // 1. Naya deposit banner (jab ₹200+ credit aaye aur abhi plan nahi bana)
    if (freshDep != null) {
        val depName = if (freshDep.party.isNotEmpty()) app.who(freshDep.party) else freshDep.note.ifEmpty { "Account" }
        Puff(Modifier.fillMaxWidth().padding(top = 12.dp), color = t.mint, padding = PaddingValues(14.dp, 12.dp)) {
            val ink = onColor(t.mint)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("${rs0(freshDep.amount)} aaye ($depName)!", 15, color = ink, bold = true)
                T("Aaj se naya kharch plan aur daily limit shuru karein? Rare kharch (jaise Petrol) kam rakh kar split hoga.", 12, color = ink.copy(0.85f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Cta("Plan from ${rs0(freshDep.amount)}", t.hero, Modifier.weight(1f)) {
                        planStartModal = freshDep.amount to freshDep
                    }
                    Cta("Skip", t.card) { app.dismissDepositBanner(freshDep.id) }
                }
            }
        }
    }

    // 2. Active Daily Pocket Card OR Starter CTA (when starting from scratch)
    if (cycle != null) {
        Puff(Modifier.fillMaxWidth().padding(top = 12.dp), padding = PaddingValues(16.dp, 14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Aaj kitna safe hai • Day ${cycle.dayNumber}/${cycle.totalDays}", 12, color = t.dim, bold = true)
                        T(show(cycle.dailyLimitToday) + "/day", 24, bold = true, color = if (cycle.leftToday < 0) t.accent else goodGreen)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        T(
                            if (cycle.leftToday >= 0) "${show(cycle.leftToday)} left today"
                            else "${show(-cycle.leftToday)} over today",
                            13, bold = true, color = if (cycle.leftToday >= 0) goodGreen else t.accent,
                        )
                        T("${show(cycle.remainingTotal)} total left", 11, color = t.dim)
                    }
                }
                AutoBar(
                    if (cycle.dailyLimitToday > 0) cycle.todaySpent.toFloat() / cycle.dailyLimitToday else 0f,
                    if (cycle.leftToday < 0) t.accent else t.hero,
                    9,
                )
                if (app.limits.isNotEmpty()) {
                    val daysDiv = cycle.daysLeft.coerceAtLeast(1) + 1
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        app.limits.entries.take(5).forEach { (cat, lim) ->
                            val used = spentIn(app.txs, cat, maxOf(app.pocketStart, periodStart(lim.period, now)))
                            val rem = (lim.amount - used).coerceAtLeast(0L)
                            val perDay = rem / daysDiv
                            val rareMark = if (cat in app.rareCats) " (rare)" else ""
                            Box(
                                Modifier.clip(RoundedCornerShape(12.dp))
                                    .background((if (used > lim.amount) t.accent else t.ink).copy(0.08f))
                                    .clickable { shifting = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                T("$cat: ${show(perDay)}/d$rareMark", 11, bold = true, color = if (used > lim.amount) t.accent else t.ink)
                            }
                        }
                    }
                }
                if (shifts.isNotEmpty()) {
                    val s = shifts.first()
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.butter)
                            .clickable { app.shiftBudget(s.fromCategory, s.toCategory, s.amount) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        T("⇄ ${s.toCategory} badh gaya? Tap to shift ${rs0(s.amount)} from ${s.fromCategory}", 12, color = onColor(t.butter), bold = true)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Cta("New ₹ arrived", t.mint, Modifier.weight(1f)) {
                        val bal = balances(app.txs).values.sum()
                        planStartModal = (if (bal > 0) bal else 50_000L) to null
                    }
                    if (app.limits.size >= 2) Cta("⇄ Shift", t.card) { shifting = true }
                }
            }
        }
    } else if (freshDep == null && app.effectiveBudget == 0L) {
        Puff(Modifier.fillMaxWidth().padding(top = 12.dp), color = t.butter, padding = PaddingValues(16.dp, 13.dp)) {
            val ink = onColor(t.butter)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                T("Nayi shuruwat? Jab paisa aaye tab se track karein", 15, color = ink, bold = true)
                T("Jaise ₹500 ya ₹2,000 aayein to bata dein — Gullak daily limit aur har category ka hisab khud set karega.", 12, color = ink.copy(0.85f))
                Cta("Start plan from ₹500 / ₹…", t.hero, Modifier.fillMaxWidth()) {
                    val bal = balances(app.txs).values.sum()
                    planStartModal = (if (bal > 0) bal else 50_000L) to null
                }
            }
        }
    }

    planStartModal?.let { (initAmt, depTx) ->
        PocketPlanDialog(
            app = app,
            initialAmount = initAmt,
            depositTx = depTx,
            onClose = { planStartModal = null },
        )
    }
    if (shifting) ShiftBudgetDialog(app) { shifting = false }
}

/** Interactive Payday / Deposit Splitter: amount, days, rare categories (Petrol), live /day preview & apply. */
@Composable
fun PocketPlanDialog(app: App, initialAmount: Long, depositTx: Tx?, onClose: () -> Unit) {
    val t = LocalTheme.current
    val now = System.currentTimeMillis()
    var amtRupees by remember { mutableStateOf(((initialAmount.coerceAtLeast(10_000L)) / 100).toString()) }
    var saveRupees by remember { mutableStateOf("0") }
    var days by remember { mutableIntStateOf(10) }
    val autoRares = remember(app.txs, app.cats) {
        if (app.rareCats.isNotEmpty()) app.rareCats else detectRareCategories(app.txs, app.cats, now)
    }
    var rares by remember { mutableStateOf(autoRares) }

    val amtPaise = (amtRupees.toLongOrNull() ?: 0L) * 100L
    val savePaise = (saveRupees.toLongOrNull() ?: 0L) * 100L
    val plan = remember(amtPaise, savePaise, days, rares, app.txs, app.cats) {
        allocatePocketPlan(amtPaise, savePaise, days, app.txs, app.cats, rares, now)
    }
    val selectable = remember(app.cats) {
        app.cats.filter { it !in nonHabitCats && it != "Bill" }.take(10)
    }

    Dialog(onClose) {
        Puff(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Start Pocket Plan", 18, bold = true)
                T("Jis din paisa aaye tab se track & daily limit banayein:", 12, color = t.dim)

                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("500", "1000", "2000", "5000").forEach { preset ->
                        Chip("₹$preset", amtRupees == preset) { amtRupees = preset }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(amtRupees, { amtRupees = it.filter(Char::isDigit).take(7) }, "Amount ₹", number = true, modifier = Modifier.weight(1.2f))
                    Field(saveRupees, { saveRupees = it.filter(Char::isDigit).take(6) }, "Save ₹", number = true, modifier = Modifier.weight(1f))
                }

                T("Kitne din chalana hai?", 12, color = t.dim, bold = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 10, 15, 30).forEach { d ->
                        Chip("${d}d", days == d) { days = d }
                    }
                }

                T("Rare kharche tap karein (kam reserve milega):", 12, color = t.dim, bold = true)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    selectable.forEach { cat ->
                        Chip(cat, cat in rares) {
                            rares = if (cat in rares) rares - cat else rares + cat
                        }
                    }
                }

                if (amtPaise > 0L) {
                    Puff(Modifier.fillMaxWidth(), color = t.mint, padding = PaddingValues(12.dp)) {
                        val ink = onColor(t.mint)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            T("Daily Safe Limit: ${rs0(plan.dailySafe)} / day (${plan.days} days)", 14, color = ink, bold = true)
                            plan.allocations.forEach { a ->
                                val tag = if (a.rare) " [Rare]" else ""
                                T("• ${a.category}$tag: ${rs0(a.allocated)} (${rs0(a.perDay)}/day)", 12, color = ink)
                            }
                        }
                    }
                }

                Cta("Start Plan from Today", t.hero, Modifier.fillMaxWidth()) {
                    if (amtPaise > 0L) {
                        val startAt = depositTx?.time ?: now
                        app.applyPocketPlan(plan, startAt, depositTx?.id ?: 0L, rares)
                        onClose()
                    }
                }
                Cta("Cancel", t.card, Modifier.fillMaxWidth(), onClose)
            }
        }
    }
}

/** Ek category (e.g. Petrol) se unused budget doosri badhti category (e.g. Food) me shift karein. */
@Composable
fun ShiftBudgetDialog(app: App, onClose: () -> Unit) {
    val t = LocalTheme.current
    val cats = remember(app.limits, app.cats) {
        (app.limits.keys + app.cats.filter { it !in nonHabitCats }).distinct()
    }
    val donorList = remember(app.limits) { app.limits.keys.toList() }
    var fromCat by remember { mutableStateOf(donorList.firstOrNull { it in app.rareCats } ?: donorList.firstOrNull().orEmpty()) }
    var toCat by remember { mutableStateOf(cats.firstOrNull { it != fromCat } ?: "") }
    var amtRupees by remember { mutableStateOf("50") }

    Dialog(onClose) {
        Puff(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Shift category budget", 18, bold = true)
                T("Agar kisi ek category me kharch zyada badhe to kam-use category se paisa transfer karein:", 12, color = t.dim)
                if (donorList.isEmpty()) {
                    T("Pehle kam se kam 1 category limit set karein.", 13, color = t.accent)
                } else {
                    T("Kis category se nikalein? (From)", 12, color = t.dim, bold = true)
                    ChipRow(donorList, fromCat) {
                        fromCat = it
                        if (toCat == it) toCat = cats.firstOrNull { c -> c != it }.orEmpty()
                    }
                    val avail = app.limits[fromCat]?.amount ?: 0L
                    T("Available in $fromCat: ${rs0(avail)}", 12, color = goodGreen, bold = true)

                    T("Kis category me dalein? (To)", 12, color = t.dim, bold = true)
                    ChipRow(cats.filter { it != fromCat }.take(10), toCat) { toCat = it }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("50", "100", "200", "500").forEach { p ->
                            Chip("₹$p", amtRupees == p) { amtRupees = p }
                        }
                    }
                    Field(amtRupees, { amtRupees = it.filter(Char::isDigit).take(6) }, "Shift ₹", number = true)
                    val movePaise = (amtRupees.toLongOrNull() ?: 0L) * 100L
                    Cta("Shift budget now", t.hero, Modifier.fillMaxWidth()) {
                        if (fromCat.isNotEmpty() && toCat.isNotEmpty() && movePaise > 0L) {
                            app.shiftBudget(fromCat, toCat, movePaise)
                            onClose()
                        }
                    }
                }
                Cta("Close", t.card, Modifier.fillMaxWidth(), onClose)
            }
        }
    }
}

/** Home par compact Autonomous AI summary: month-end forecast, peak time, category alerts & 1-tap forgotten habits. */
@Composable
fun AutopilotCard(app: App) {
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    val scoped = remember(app.txs, app.trackFrom) {
        if (app.trackFrom > 0) app.txs.filter { it.time >= app.trackFrom } else app.txs
    }
    val report = remember(scoped, app.names, app.rules, app.effectiveBudget, app.limits) {
        buildAutopilotReport(scoped, app.names, app.rules, app.effectiveBudget, app.limits, now)
    }
    if (report.forecast.spentSoFar == 0L && report.timeBuckets.all { it.amount == 0L } && report.forgottenToday.isEmpty()) return

    val f = report.forecast
    val topBucket = report.timeBuckets.maxByOrNull { it.amount }
    val riskCat = report.categoryPaces.firstOrNull { it.willOvershoot }
    fun show(p: Long) = if (app.hidden) "₹ ••••" else rs0(p)

    Puff(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { app.go("autopilot") }, padding = PaddingValues(16.dp, 14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("Autopilot • Month-end", 13, Modifier.weight(1f), color = t.dim, bold = true)
                Box(
                    Modifier.clip(RoundedCornerShape(20.dp))
                        .background((if (f.onTrack) goodGreen else t.accent).copy(0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    T(
                        if (f.budget <= 0) "Pace ${show(f.variablePacePerDay)}/d"
                        else if (f.onTrack) "On track"
                        else "Over by ${show(f.projectedMonthEnd - f.budget)}",
                        11,
                        color = if (f.onTrack) goodGreen else t.accent,
                        bold = true,
                    )
                }
            }

            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    T(show(f.projectedMonthEnd), 24, bold = true, color = if (f.onTrack) t.ink else t.accent)
                    T(
                        buildString {
                            append("Predicted by month-end")
                            if (f.upcomingBills > 0) append(" (incl. ${show(f.upcomingBills)} bills)")
                        },
                        11, color = t.dim,
                    )
                }
                f.safePerDay?.let { spd ->
                    Column(horizontalAlignment = Alignment.End) {
                        T(show(spd), 17, bold = true, color = if (spd == 0L) t.accent else goodGreen)
                        T("safe/day (${f.daysLeft + 1}d left)", 11, color = t.dim)
                    }
                }
            }

            if (topBucket != null && topBucket.amount > 0) {
                val topNote = if (topBucket.topCategory.isNotEmpty()) " • mostly ${topBucket.topCategory}" else ""
                T("Peak spend: ${topBucket.label} (${topBucket.hours}) ${show(topBucket.amount)}$topNote", 12, color = t.ink)
            }
            if (riskCat != null && riskCat.limit != null) {
                T(
                    "⚠ ${riskCat.category}: ${show(riskCat.spent)} / ${show(riskCat.limit)} (proj ${show(riskCat.projected)})",
                    12, color = t.accent, bold = true,
                )
            }

            if (report.forgottenToday.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T("Forgot?", 12, color = t.dim, bold = true)
                    report.forgottenToday.forEach { h ->
                        Box(
                            Modifier.clip(RoundedCornerShape(16.dp)).background(t.butter)
                                .clickable { logHabitCash(app, ctx, h) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            T("+ ${rs0(h.amount)} ${h.note}", 12, color = onColor(t.butter), bold = true)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Cta("Categories & AI →", t.mint, Modifier.weight(1f)) { app.go("autopilot") }
                Cta("Copy for Agent", t.card) {
                    copyAgentBrief(ctx, formatAgentBrief(report, fmt("d MMM yyyy", now)))
                }
            }
        }
    }
}

@Composable
fun AutopilotScreen(app: App, showHeader: Boolean = true) {
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    val scoped = remember(app.txs, app.trackFrom) {
        if (app.trackFrom > 0) app.txs.filter { it.time >= app.trackFrom } else app.txs
    }
    val report = remember(scoped, app.names, app.rules, app.effectiveBudget, app.limits) {
        buildAutopilotReport(scoped, app.names, app.rules, app.effectiveBudget, app.limits, now)
    }
    val shifts = remember(app.txs, app.limits) { suggestBudgetShifts(app.txs, app.limits, now) }
    var editingCat by remember { mutableStateOf<String?>(null) }
    var suggestPreview by remember { mutableStateOf<Map<String, Limit>?>(null) }
    var openPocket by remember { mutableStateOf(false) }
    var openShift by remember { mutableStateOf(false) }
    var doneMsg by remember { mutableStateOf("") }

    if (showHeader) {
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Heading("Gullak Autopilot")
                T("Autonomous spend tracker, time patterns, daily pocket & prediction", 12, color = t.dim)
            }
        }
    }

    // 1. Agent & Productivity Briefing + New Money Pocket button
    val brief = remember(report) { formatAgentBrief(report, fmt("d MMM yyyy, hh:mm a", now)) }
    Puff(Modifier.fillMaxWidth().padding(top = 10.dp), color = t.hero, padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Agent Briefing & Pocket", 16, color = t.onHero, bold = true)
            val peakTxt = report.peakHour?.let { h ->
                val lbl = if (h == 0) "12 AM" else if (h < 12) "$h AM" else if (h == 12) "12 PM" else "${h - 12} PM"
                "Peak hour: $lbl (${rs0(report.peakHourAmount)})"
            } ?: "Track spends to detect peak hour"
            T(
                "$peakTxt • ${report.autoRuleCount} auto-habits • ${report.unnamedCount} unnamed",
                12, color = t.onHero.copy(0.9f),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Cta("Copy Brief", t.card, Modifier.weight(1f)) { copyAgentBrief(ctx, brief) }
                Cta("Send to Agent", t.mint, Modifier.weight(1f)) { shareAgentBrief(ctx, brief) }
            }
            Cta("New ₹ Arrived / Pocket Splitter", t.butter, Modifier.fillMaxWidth()) { openPocket = true }
        }
    }

    // 2. Forgotten Daily Habits (1-Tap Add)
    if (report.forgottenToday.isNotEmpty()) {
        Heading("Did you forget today?")
        Puff(Modifier.fillMaxWidth(), color = t.butter, padding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val ink = onColor(t.butter)
                T("You usually spend on these almost daily, but none is logged today:", 12, color = ink)
                report.forgottenToday.forEach { h ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Sticker(h.category, 30.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            T("${h.note} (${h.category})", 14, color = ink, bold = true)
                            val hr = if (h.typicalHour == 0) "12 AM" else if (h.typicalHour < 12) "${h.typicalHour} AM" else if (h.typicalHour == 12) "12 PM" else "${h.typicalHour - 12} PM"
                            T("Seen ${h.count14d}d recently around $hr", 11, color = ink.copy(0.8f))
                        }
                        Chip("+ ${rs0(h.amount)}", true) { logHabitCash(app, ctx, h) }
                    }
                }
            }
        }
    }

    // 3. Smart Month-End Prediction
    val f = report.forecast
    Heading("Month-end prediction")
    Puff(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Projected total", 12, color = t.dim)
                    T(rs0(f.projectedMonthEnd), 28, bold = true, color = if (f.onTrack) t.ink else t.accent)
                }
                if (f.budget > 0) Column(horizontalAlignment = Alignment.End) {
                    T("Budget", 12, color = t.dim)
                    T(rs0(f.budget), 18, bold = true)
                }
            }
            T(
                buildString {
                    append("Spent so far: ${rs0(f.spentSoFar)} (${f.daysElapsed}d)")
                    if (f.fixedPaid > 0) append(" • Fixed bills: ${rs0(f.fixedPaid)}")
                },
                12, color = t.dim,
            )
            T(
                "Weighted daily pace: ${rs0(f.variablePacePerDay)}/day • ${f.daysLeft} days left",
                12, color = t.ink, bold = true,
            )
            if (f.upcomingBills > 0) T("Upcoming bills before month-end: ${rs0(f.upcomingBills)}", 12, color = t.accent)
            f.safePerDay?.let { spd ->
                T(
                    if (spd > 0) "Stay on budget: spend at most ${rs0(spd)}/day from today."
                    else "Budget crossed — shift budgets or pause discretionary spend.",
                    13, color = if (spd > 0) goodGreen else t.accent, bold = true,
                )
            }
            if (Math.abs(f.naiveLinear - f.projectedMonthEnd) >= 50_000L) {
                T("Fixed/one-off spends separated from daily pace (simple average would show ${rs0(f.naiveLinear)}).", 11, color = t.dim)
            }
        }
    }

    // 4. Category Budgets (Decide + Auto-suggest + Shift between categories)
    Heading("Category budgets")
    Puff(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Cta("+ Set budget", t.butter, Modifier.weight(1f)) { editingCat = "" }
                Cta("Auto-suggest", t.mint) {
                    val s = suggestCategoryLimits(scoped, app.effectiveBudget, now)
                    if (s.isEmpty()) Toast.makeText(ctx, "Spend in a few categories first to auto-suggest.", Toast.LENGTH_SHORT).show()
                    else suggestPreview = s
                }
                if (app.limits.size >= 2) Cta("⇄ Shift", t.card) { openShift = true }
            }
            if (shifts.isNotEmpty()) {
                shifts.forEach { s ->
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.butter)
                            .clickable { app.shiftBudget(s.fromCategory, s.toCategory, s.amount) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        T("⇄ ${s.reason} → Tap to shift ${rs0(s.amount)} to ${s.toCategory}", 12, color = onColor(t.butter), bold = true)
                    }
                }
            }
            if (report.categoryPaces.isEmpty()) {
                T("No spending in categories yet.", 13, color = t.dim)
            } else {
                val daysDiv = (if (app.pocketDays > 0) app.pocketDays else f.daysLeft + 1).coerceAtLeast(1)
                report.categoryPaces.forEach { c ->
                    Puff(
                        Modifier.fillMaxWidth(),
                        onClick = { editingCat = c.category },
                        radius = 14.dp,
                        padding = PaddingValues(12.dp, 10.dp),
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Sticker(c.category, 28.dp)
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    T(c.category + if (c.category in app.rareCats) " (rare)" else "", 14, bold = true)
                                    val sub = if (c.limit != null) {
                                        val rem = (c.limit - c.spent).coerceAtLeast(0L)
                                        val tail = if (c.willOvershoot) "OVER • proj ${rs0(c.projected)}" else "safe ${rs0(rem / daysDiv)}/d"
                                        "${rs0(c.spent)} / ${rs0(c.limit)} • $tail"
                                    } else {
                                        "Spent ${rs0(c.spent)} • Proj ${rs0(c.projected)} • Tap to set limit"
                                    }
                                    T(sub, 11, color = if (c.willOvershoot) t.accent else t.dim, bold = c.willOvershoot)
                                }
                                T(if (c.limit != null) "${c.spent * 100 / c.limit.coerceAtLeast(1)}%" else "Set", 13,
                                    color = if (c.willOvershoot) t.accent else goodGreen, bold = true)
                            }
                            c.limit?.let { lim ->
                                Spacer(Modifier.height(6.dp))
                                AutoBar(c.spent.toFloat() / lim.coerceAtLeast(1), if (c.willOvershoot) t.accent else catColor(c.category), 7)
                            }
                        }
                    }
                }
            }
        }
    }

    // 5. Kis Time Kya Kharcha (Time of Day + Merchants + Impulse)
    Heading("When & where you spend")
    val bucketMax = report.timeBuckets.maxOfOrNull { it.amount }?.coerceAtLeast(1) ?: 1L
    Puff(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            report.timeBuckets.forEach { b ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T("${b.label} (${b.hours})", 13, Modifier.weight(1f), bold = true)
                        T("${rs0(b.amount)} (${b.count}x)", 13, bold = true)
                    }
                    Spacer(Modifier.height(4.dp))
                    AutoBar(b.amount.toFloat() / bucketMax, if (b.amount == bucketMax && b.amount > 0) t.accent else t.hero, 8)
                    if (b.topCategory.isNotEmpty()) T("Mostly ${b.topCategory}", 11, color = t.dim)
                }
            }
            if (report.weekdayAvgPerDay > 0 || report.weekendAvgPerDay > 0) {
                T("Weekday avg ${rs0(report.weekdayAvgPerDay)}/day  •  Weekend avg ${rs0(report.weekendAvgPerDay)}/day", 12, color = t.dim)
            }
            if (report.smallSpendCount > 0) {
                T("Small spends (<=₹100): ${report.smallSpendCount} times = ${rs0(report.smallSpendTotal)} (~${rs0(report.smallSpendPerMonthEst)}/month)",
                    12, color = t.ink, bold = true)
            }
        }
    }

    if (report.topMerchants.isNotEmpty()) {
        Heading("Top shops & payees")
        report.topMerchants.forEach { m ->
            Puff(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                onClick = { app.find = m.party; app.go("list") },
                padding = PaddingValues(14.dp, 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Sticker(m.topCategory, 32.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        T(m.displayName, 14, bold = true, lines = 1)
                        T("${m.count} payments • Mostly ${m.topCategory}", 11, color = t.dim)
                    }
                    T(rs0(m.total), 15, bold = true)
                }
            }
        }
    }

    // 6. Auto-learned habits card
    Heading("Auto-learned habits (${app.rules.size})")
    Puff(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T(
                "Tag the same shop or payment 2–3 times (like Chai at a stall) and Gullak learns a rule automatically for future & unnamed payments.",
                12, color = t.dim,
            )
            Cta("Auto-tag unnamed payments now", t.mint, Modifier.fillMaxWidth()) { app.guessOld() }
            app.rules.take(6).forEach { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Sticker(r.category, 26.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        T("Always \"${r.note}\" (${r.category})", 13, bold = true, lines = 1)
                        T(listOfNotNull(r.amount?.let { money(it) }, r.party.ifEmpty { null }?.let { app.who(it) }).joinToString(" • "), 11, color = t.dim, lines = 1)
                    }
                    T("Remove", 12, Modifier.clickable { app.store?.deleteRule(r.id) }.padding(6.dp), color = t.accent, bold = true)
                }
            }
        }
    }

    if (openPocket) {
        val bal = balances(app.txs).values.sum()
        PocketPlanDialog(app, if (bal > 0) bal else 50_000L, null) { openPocket = false }
    }
    if (openShift) ShiftBudgetDialog(app) { openShift = false }

    // Dialog: Edit Category Limit
    editingCat?.let { start ->
        var cat by remember { mutableStateOf(start.ifEmpty { ranked(app.cats.filter { it !in nonHabitCats }, app.txs).firstOrNull() ?: "Chai" }) }
        var period by remember { mutableStateOf(app.limits[start]?.period ?: "1M") }
        var rupees by remember { mutableStateOf(app.limits[start]?.let { (it.amount / 100).toString() }.orEmpty()) }
        Dialog({ editingCat = null }) {
            Puff(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
                Column {
                    T("Category budget", 18, bold = true)
                    ChipRow(ranked(app.cats.filter { it !in listOf("Income", "Refund", "Loan") }, app.txs), cat) { cat = it }
                    ChipRow(listOf("1W", "15D", "1M").map { periods.getValue(it) }, periods.getValue(period)) { label ->
                        period = periods.entries.first { it.value == label }.key
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("500", "1000", "2000", "5000").forEach { preset ->
                            Chip("₹$preset", rupees == preset) { rupees = preset }
                        }
                    }
                    Field(rupees, { rupees = it.filter(Char::isDigit).take(7) }, "Limit in ₹", number = true)
                    val value = (rupees.toLongOrNull() ?: 0) * 100
                    Cta("Save budget", modifier = Modifier.fillMaxWidth()) {
                        if (cat.isNotEmpty() && value > 0) {
                            app.setLimit(cat, Limit(value, period))
                            doneMsg = "$cat budget set to ${rs0(value)} (${periods.getValue(period)})"
                            editingCat = null
                        }
                    }
                    if (app.limits.containsKey(cat)) {
                        Cta("Remove budget", t.mint, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            app.setLimit(cat, null)
                            editingCat = null
                        }
                    }
                }
            }
        }
    }

    // Dialog: Preview Auto-suggested category budgets
    suggestPreview?.let { plan ->
        Dialog({ suggestPreview = null }) {
            Puff(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T("Suggested monthly budgets", 17, bold = true)
                    T("Based on your recent spending & monthly plan:", 12, color = t.dim)
                    plan.forEach { (cat, lim) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Sticker(cat, 24.dp)
                            T(cat, 14, Modifier.weight(1f).padding(horizontal = 8.dp), bold = true)
                            T(rs0(lim.amount), 14, bold = true)
                        }
                    }
                    Cta("Apply all budgets", t.hero, Modifier.fillMaxWidth()) {
                        plan.forEach { (cat, lim) -> app.setLimit(cat, lim) }
                        suggestPreview = null
                        doneMsg = "${plan.size} category budgets saved!"
                    }
                    Cta("Cancel", t.card, Modifier.fillMaxWidth()) { suggestPreview = null }
                }
            }
        }
    }

    if (doneMsg.isNotEmpty()) DonePopup("Budget saved", doneMsg) { doneMsg = "" }
}
