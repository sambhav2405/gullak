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
                    "Home" to "Balance, Daily Safe Limit, fresh ₹500+ deposit split, and top chart.",
                    "History" to "All Bank SMS, UPI & Cash entries with instant filters (Unnamed, Cash, Credits).",
                    "Cash" to "Fast Cash spent/received keypad and Dost Udhaar / Split ledger in one tab.",
                    "Insights → Overview" to "Charts, weekly comparison, time-of-day peaks, and Category/Payee breakdown.",
                    "Insights → Plan & AI" to "Month-end prediction, Category budgets, Shift & AI Agent brief.",
                    "Insights → Hisab & Bills" to "Opening-to-closing bank reconciliation, Recurring bills & Udhaar.",
                    "Rules & Settings" to "Auto-tag habits, universal PDF statement import, alerts & themes."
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

/** Home par EK clean card: Daily Safe Limit, Month-end Pace, Forgotten 1-tap & Shift (zero duplicate cards) */
@Composable
fun HomeCoachCard(app: App) {
    val t = LocalTheme.current
    val ctx = LocalContext.current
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
    val scoped = remember(app.txs, app.trackFrom) {
        if (app.trackFrom > 0) app.txs.filter { it.time >= app.trackFrom } else app.txs
    }
    val report = remember(scoped, app.names, app.rules, app.effectiveBudget, app.limits) {
        buildAutopilotReport(scoped, app.names, app.rules, app.effectiveBudget, app.limits, now)
    }
    val shifts = remember(app.txs, app.limits) { suggestBudgetShifts(app.txs, app.limits, now) }
    val f = report.forecast
    fun show(p: Long) = if (app.hidden) "₹ ••••" else rs0(p)

    if (freshDep != null) {
        val depName = if (freshDep.party.isNotEmpty()) app.who(freshDep.party) else freshDep.note.ifEmpty { "Account" }
        Puff(Modifier.fillMaxWidth().padding(top = 12.dp), color = t.mint, padding = PaddingValues(14.dp, 12.dp)) {
            val ink = onColor(t.mint)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("${rs0(freshDep.amount)} aaye ($depName)", 15, color = ink, bold = true)
                T("Set a daily spend limit & reserve rare expenses (like Petrol)?", 12, color = ink.copy(0.85f))
                BtnRow {
                    Cta("Plan from ${rs0(freshDep.amount)}", t.hero, Modifier.weight(1.4f).fillMaxHeight()) {
                        planStartModal = freshDep.amount to freshDep
                    }
                    Cta("Skip", t.card, Modifier.weight(1f).fillMaxHeight()) { app.dismissDepositBanner(freshDep.id) }
                }
            }
        }
    }

    if (cycle != null || app.effectiveBudget > 0L || f.spentSoFar > 0L || report.forgottenToday.isNotEmpty()) {
        val over = if (cycle != null) cycle.leftToday < 0 else !f.onTrack
        val statusTxt = when {
            cycle != null && cycle.leftToday >= 0 -> "${show(cycle.leftToday)} left today"
            cycle != null -> "${show(-cycle.leftToday)} over today"
            f.budget > 0 && f.onTrack -> "On track"
            f.budget > 0 -> "Over by ${show(f.projectedMonthEnd - f.budget)}"
            else -> "Pace ${show(f.variablePacePerDay)}/d"
        }
        val mainNum = when {
            cycle != null -> "${show(cycle.dailyLimitToday)}/day"
            f.budget > 0 -> show(f.projectedMonthEnd)
            else -> "${show(f.variablePacePerDay)}/day"
        }
        val mainSub = when {
            cycle != null -> "Day ${cycle.dayNumber}/${cycle.totalDays} • ${show(cycle.remainingTotal)} pocket left"
            f.budget > 0 -> "Month-end est • Budget ${show(f.budget)}"
            else -> "Month-end est ${show(f.projectedMonthEnd)}"
        }
        val barFraction = when {
            cycle != null && cycle.dailyLimitToday > 0 -> cycle.todaySpent.toFloat() / cycle.dailyLimitToday
            f.budget > 0 -> f.spentSoFar.toFloat() / f.budget
            else -> 0f
        }

        Puff(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { app.go("autopilot") }, padding = PaddingValues(16.dp, 14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(if (cycle != null) "Daily Safe Limit" else "Monthly Pace & AI", 13, Modifier.weight(1f), color = t.dim, bold = true)
                    Box(
                        Modifier.clip(RoundedCornerShape(20.dp))
                            .background((if (over) t.accent else goodGreen).copy(0.15f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        T(statusTxt, 11, color = if (over) t.accent else goodGreen, bold = true, lines = 1)
                    }
                }

                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        T(mainNum, 26, bold = true, color = if (over) t.accent else if (cycle != null) goodGreen else t.ink, lines = 1)
                        T(mainSub, 12, color = t.dim, lines = 1)
                    }
                    if (cycle != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            T(show(f.projectedMonthEnd), 16, bold = true, color = if (f.onTrack) t.ink else t.accent, lines = 1)
                            T("month-end est", 11, color = t.dim)
                        }
                    } else f.safePerDay?.let { spd ->
                        Column(horizontalAlignment = Alignment.End) {
                            T(show(spd), 16, bold = true, color = if (spd == 0L) t.accent else goodGreen, lines = 1)
                            T("safe/day (${f.daysLeft + 1}d)", 11, color = t.dim)
                        }
                    }
                }

                if (cycle != null || f.budget > 0) {
                    AutoBar(barFraction, if (over) t.accent else t.hero, 8)
                }

                if (app.limits.isNotEmpty()) {
                    val daysDiv = (cycle?.daysLeft ?: f.daysLeft).coerceAtLeast(0) + 1
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        app.limits.entries.take(5).forEach { (cat, lim) ->
                            val startAt = if (app.pocketStart > 0) maxOf(app.pocketStart, periodStart(lim.period, now)) else periodStart(lim.period, now)
                            val used = spentIn(app.txs, cat, startAt)
                            val rem = (lim.amount - used).coerceAtLeast(0L)
                            val perDay = rem / daysDiv
                            val tag = when {
                                used > lim.amount -> "$cat Over"
                                perDay >= 100L -> "$cat ${show(perDay)}/d"
                                else -> "$cat ${show(rem)}"
                            }
                            Box(
                                Modifier.clip(RoundedCornerShape(12.dp))
                                    .background((if (used > lim.amount) t.accent else t.ink).copy(0.08f))
                                    .clickable { shifting = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                T(tag, 11, bold = true, color = if (used > lim.amount) t.accent else t.ink, lines = 1)
                            }
                        }
                    }
                }

                val riskCat = report.categoryPaces.firstOrNull { it.willOvershoot }
                if (shifts.isNotEmpty()) {
                    val s = shifts.first()
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.butter)
                            .clickable { app.shiftBudget(s.fromCategory, s.toCategory, s.amount) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        T("⇄ ${s.toCategory} rising — Tap to shift ${rs0(s.amount)} from ${s.fromCategory}", 12, color = onColor(t.butter), bold = true)
                    }
                } else if (riskCat != null && riskCat.limit != null) {
                    T("⚠ ${riskCat.category}: ${show(riskCat.spent)} / ${show(riskCat.limit)} (proj ${show(riskCat.projected)})", 12, color = t.accent, bold = true)
                }

                if (report.forgottenToday.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        T("Forgot?", 12, color = t.dim, bold = true)
                        report.forgottenToday.forEach { h ->
                            Chip("+ ${rs0(h.amount)} ${h.note}", false) { logHabitCash(app, ctx, h) }
                        }
                    }
                }

                BtnRow {
                    Cta("Plan & AI →", t.mint, Modifier.weight(1f).fillMaxHeight()) { app.go("autopilot") }
                    if (app.limits.size >= 2) {
                        Cta("⇄ Shift Budget", t.card, Modifier.weight(1f).fillMaxHeight()) { shifting = true }
                    } else {
                        Cta("Start / New ₹", t.butter, Modifier.weight(1f).fillMaxHeight()) {
                            val bal = balances(app.txs).values.sum()
                            planStartModal = (if (bal > 0) bal else 50_000L) to null
                        }
                    }
                }
            }
        }
    } else if (freshDep == null) {
        Puff(Modifier.fillMaxWidth().padding(top = 12.dp), color = t.butter, padding = PaddingValues(16.dp, 14.dp)) {
            val ink = onColor(t.butter)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Set a daily spend plan", 15, color = ink, bold = true)
                T("Enter what you have (e.g. ₹500 or ₹2,000) and Gullak sets safe daily limits automatically.", 12, color = ink.copy(0.85f))
                Cta("Start Plan from ₹500", t.hero, Modifier.fillMaxWidth()) {
                    val bal = balances(app.txs).values.sum()
                    planStartModal = (if (bal > 0) bal else 50_000L) to null
                }
            }
        }
    }

    planStartModal?.let { (initAmt, depTx) ->
        PocketPlanDialog(app = app, initialAmount = initAmt, depositTx = depTx, onClose = { planStartModal = null })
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

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("500", "1000", "2000", "5000").forEach { preset ->
                        Chip("₹$preset", amtRupees == preset, Modifier.weight(1f)) { amtRupees = preset }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(amtRupees, { amtRupees = it.filter(Char::isDigit).take(7) }, "Amount ₹", number = true, modifier = Modifier.weight(1.2f))
                    Field(saveRupees, { saveRupees = it.filter(Char::isDigit).take(6) }, "Save ₹", number = true, modifier = Modifier.weight(1f))
                }

                T("Kitne din chalana hai?", 12, color = t.dim, bold = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 10, 15, 30).forEach { d ->
                        Chip("${d}d", days == d, Modifier.weight(1f)) { days = d }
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

                BtnRow {
                    Cta("Cancel", t.card, Modifier.weight(1f).fillMaxHeight(), onClose)
                    Cta("Start Plan", t.hero, Modifier.weight(1.4f).fillMaxHeight()) {
                        if (amtPaise > 0L) {
                            val startAt = depositTx?.time ?: now
                            app.applyPocketPlan(plan, startAt, depositTx?.id ?: 0L, rares)
                            onClose()
                        }
                    }
                }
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
                T("Move unused room from one category to another:", 12, color = t.dim)
                if (donorList.isEmpty()) {
                    T("Set at least 1 category limit first.", 13, color = t.accent)
                    Cta("Close", t.card, Modifier.fillMaxWidth(), onClose)
                } else {
                    T("From category", 12, color = t.dim, bold = true)
                    ChipRow(donorList, fromCat) {
                        fromCat = it
                        if (toCat == it) toCat = cats.firstOrNull { c -> c != it }.orEmpty()
                    }
                    val avail = app.limits[fromCat]?.amount ?: 0L
                    T("Limit in $fromCat: ${rs0(avail)}", 12, color = goodGreen, bold = true)

                    T("To category", 12, color = t.dim, bold = true)
                    ChipRow(cats.filter { it != fromCat }.take(10), toCat) { toCat = it }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("50", "100", "200", "500").forEach { p ->
                            Chip("₹$p", amtRupees == p, Modifier.weight(1f)) { amtRupees = p }
                        }
                    }
                    Field(amtRupees, { amtRupees = it.filter(Char::isDigit).take(6) }, "Shift ₹", number = true)
                    val movePaise = (amtRupees.toLongOrNull() ?: 0L) * 100L
                    BtnRow {
                        Cta("Close", t.card, Modifier.weight(1f).fillMaxHeight(), onClose)
                        Cta("Shift Now", t.hero, Modifier.weight(1.4f).fillMaxHeight()) {
                            if (fromCat.isNotEmpty() && toCat.isNotEmpty() && movePaise > 0L) {
                                app.shiftBudget(fromCat, toCat, movePaise)
                                onClose()
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Insights → Overview में समय-वार खर्च */
@Composable
fun TimeOfDayCard(app: App) {
    val t = LocalTheme.current
    val now = System.currentTimeMillis()
    val scoped = remember(app.txs, app.trackFrom) {
        if (app.trackFrom > 0) app.txs.filter { it.time >= app.trackFrom } else app.txs
    }
    val report = remember(scoped, app.names, app.rules, app.effectiveBudget, app.limits) {
        buildAutopilotReport(scoped, app.names, app.rules, app.effectiveBudget, app.limits, now)
    }
    if (report.timeBuckets.all { it.amount == 0L }) return
    val bucketMax = report.timeBuckets.maxOfOrNull { it.amount }?.coerceAtLeast(1) ?: 1L
    Heading("Spending by time of day")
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
                T("Small spends (<=₹100): ${report.smallSpendCount} times = ${rs0(report.smallSpendTotal)} (~${rs0(report.smallSpendPerMonthEst)}/mo)", 12, color = t.ink, bold = true)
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
    var extraDlg by remember { mutableStateOf(false) }
    var doneMsg by remember { mutableStateOf("") }

    if (showHeader) {
        Heading("Plan & AI")
    }

    // 1. Month-End Prediction + Daily Pocket + Extra Money
    val f = report.forecast
    Puff(Modifier.fillMaxWidth().padding(top = 6.dp), padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Month-end projection", 12, color = t.dim)
                    T(rs0(f.projectedMonthEnd), 28, bold = true, color = if (f.onTrack) t.ink else t.accent, lines = 1)
                }
                Column(horizontalAlignment = Alignment.End) {
                    T(if (f.budget > 0) "Budget (+Extra)" else "Pace", 12, color = t.dim)
                    T(if (f.budget > 0) rs0(f.budget) else "${rs0(f.variablePacePerDay)}/d", 17, bold = true, lines = 1)
                }
            }
            T(
                buildString {
                    append("Spent ${rs0(f.spentSoFar)} (${f.daysElapsed}d) • ${rs0(f.variablePacePerDay)}/day")
                    if (f.fixedPaid > 0) append(" • Bills ${rs0(f.fixedPaid)}")
                },
                12, color = t.dim,
            )
            f.safePerDay?.let { spd ->
                T(
                    if (spd > 0) "Stay on track: keep within ${rs0(spd)}/day for ${f.daysLeft + 1}d"
                    else "Budget crossed — shift budgets or pause extras",
                    13, color = if (spd > 0) goodGreen else t.accent, bold = true,
                )
            }
            BtnRow(Modifier.padding(top = 4.dp)) {
                Cta("Pocket Plan", t.butter, Modifier.weight(1f).fillMaxHeight()) { openPocket = true }
                Cta("+ Extra Money", t.mint, Modifier.weight(1f).fillMaxHeight()) { extraDlg = true }
            }
            if (app.extraBudget > 0) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    T("Extra added this month: +${rs0(app.extraBudget)}", 12, color = t.dim, bold = true)
                    T("Reset", 12, Modifier.clickable { app.addExtraBudget(-app.extraBudget) }.padding(4.dp), color = t.accent, bold = true)
                }
            }
        }
    }

    // 2. Forgotten Daily Habits (1-Tap Add)
    if (report.forgottenToday.isNotEmpty()) {
        Heading("Did you forget today?")
        Puff(Modifier.fillMaxWidth(), color = t.butter, padding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val ink = onColor(t.butter)
                report.forgottenToday.forEach { h ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Sticker(h.category, 30.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            T("${h.note} (${h.category})", 14, color = ink, bold = true)
                            val hr = if (h.typicalHour == 0) "12 AM" else if (h.typicalHour < 12) "${h.typicalHour} AM" else if (h.typicalHour == 12) "12 PM" else "${h.typicalHour - 12} PM"
                            T("Usually around $hr (${h.count14d}d)", 11, color = ink.copy(0.8f))
                        }
                        Chip("+ ${rs0(h.amount)}", true) { logHabitCash(app, ctx, h) }
                    }
                }
            }
        }
    }

    // 3. Category Budgets (SINGLE authoritative home across entire app!)
    Heading("Category budgets")
    Puff(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BtnRow {
                Cta("+ Set Limit", t.butter, Modifier.weight(1f).fillMaxHeight()) { editingCat = "" }
                Cta("Auto-Suggest", t.mint, Modifier.weight(1f).fillMaxHeight()) {
                    val s = suggestCategoryLimits(scoped, app.effectiveBudget, now)
                    if (s.isEmpty()) Toast.makeText(ctx, "Spend in a few categories first to auto-suggest.", Toast.LENGTH_SHORT).show()
                    else suggestPreview = s
                }
            }
            if (app.limits.size >= 2) {
                Cta("⇄ Shift Budget Between Categories", t.card, Modifier.fillMaxWidth()) { openShift = true }
            }
            if (shifts.isNotEmpty()) {
                shifts.forEach { s ->
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(t.butter)
                            .clickable { app.shiftBudget(s.fromCategory, s.toCategory, s.amount) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        T("⇄ ${s.reason} → Shift ${rs0(s.amount)} to ${s.toCategory}", 12, color = onColor(t.butter), bold = true)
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
                                        "Spent ${rs0(c.spent)} • Proj ${rs0(c.projected)} • Tap to set"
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

    // 4. Agent Briefing + Single Shortcut to Rules
    val brief = remember(report) { formatAgentBrief(report, fmt("d MMM yyyy, hh:mm a", now)) }
    Heading("Agent & Rules")
    Puff(Modifier.fillMaxWidth(), color = t.hero, padding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Share summary with AI Agent", 15, color = t.onHero, bold = true)
            val peakTxt = report.peakHour?.let { h ->
                val lbl = if (h == 0) "12 AM" else if (h < 12) "$h AM" else if (h == 12) "12 PM" else "${h - 12} PM"
                "Peak: $lbl"
            } ?: "Track spends"
            T("$peakTxt • ${report.autoRuleCount} auto-habits • ${report.unnamedCount} unnamed", 12, color = t.onHero.copy(0.9f))
            BtnRow {
                Cta("Copy Brief", t.card, Modifier.weight(1f).fillMaxHeight()) { copyAgentBrief(ctx, brief) }
                Cta("Send to Agent", t.mint, Modifier.weight(1f).fillMaxHeight()) { shareAgentBrief(ctx, brief) }
            }
        }
    }

    Puff(Modifier.fillMaxWidth().padding(top = 10.dp), onClick = { app.go("rules") }, padding = PaddingValues(14.dp, 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sticker("Chai", 32.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                T("Auto-naming rules (${app.rules.size})", 14, bold = true)
                T("Manage learned habits or auto-tag old unnamed payments", 11, color = t.dim)
            }
            T("Open →", 13, color = t.accent, bold = true)
        }
    }

    if (openPocket) {
        val bal = balances(app.txs).values.sum()
        PocketPlanDialog(app, if (bal > 0) bal else 50_000L, null) { openPocket = false }
    }
    if (openShift) ShiftBudgetDialog(app) { openShift = false }
    if (extraDlg) {
        var amt by remember { mutableStateOf("") }
        Dialog({ extraDlg = false }) {
            Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
                Column {
                    T("Add extra budget this month", 17, bold = true)
                    T("e.g. ₹500 ghar se movie ya gift ke liye mile", 12, Modifier.padding(bottom = 8.dp), color = t.dim)
                    Field(amt, { amt = it.filter(Char::isDigit).take(6) }, "Amount in ₹", number = true)
                    BtnRow {
                        Cta("Cancel", t.card, Modifier.weight(1f).fillMaxHeight()) { extraDlg = false }
                        Cta("Add", t.hero, Modifier.weight(1.4f).fillMaxHeight()) {
                            val p = (amt.toLongOrNull() ?: 0L) * 100
                            if (p > 0) app.addExtraBudget(p)
                            extraDlg = false
                        }
                    }
                }
            }
        }
    }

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
                            Chip("₹$preset", rupees == preset, Modifier.weight(1f)) { rupees = preset }
                        }
                    }
                    Field(rupees, { rupees = it.filter(Char::isDigit).take(7) }, "Limit in ₹", number = true)
                    val value = (rupees.toLongOrNull() ?: 0) * 100
                    BtnRow {
                        if (app.limits.containsKey(cat)) {
                            Cta("Remove", t.mint, Modifier.weight(1f).fillMaxHeight()) {
                                app.setLimit(cat, null)
                                editingCat = null
                            }
                        } else {
                            Cta("Cancel", t.card, Modifier.weight(1f).fillMaxHeight()) { editingCat = null }
                        }
                        Cta("Save Budget", t.hero, Modifier.weight(1.4f).fillMaxHeight()) {
                            if (cat.isNotEmpty() && value > 0) {
                                app.setLimit(cat, Limit(value, period))
                                doneMsg = "$cat budget set to ${rs0(value)} (${periods.getValue(period)})"
                                editingCat = null
                            }
                        }
                    }
                }
            }
        }
    }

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
                    BtnRow {
                        Cta("Cancel", t.card, Modifier.weight(1f).fillMaxHeight()) { suggestPreview = null }
                        Cta("Apply All", t.hero, Modifier.weight(1.4f).fillMaxHeight()) {
                            plan.forEach { (cat, lim) -> app.setLimit(cat, lim) }
                            suggestPreview = null
                            doneMsg = "${plan.size} category budgets saved!"
                        }
                    }
                }
            }
        }
    }

    if (doneMsg.isNotEmpty()) DonePopup("Budget saved", doneMsg) { doneMsg = "" }
}
