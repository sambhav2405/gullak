package com.sambhavjain.kharcha

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** screens को जो data और काम चाहिए. preview में नकली data के साथ वही screen चलती है। */
class App(
    val txs: List<Tx>, val rules: List<Rule>, val cats: List<String>, val names: Map<String, String>, val store: Store?,
    val go: (String) -> Unit = {}, val edit: (Tx) -> Unit = {}, var find: String = "",
    val budget: Long = 0, val hidden: Boolean = false, val toggleHidden: () -> Unit = {},
    val weekLimit: Long = 0, val limits: Map<String, Limit> = emptyMap(), val setLimit: (String, Limit?) -> Unit = { _, _ -> },
    val trackFrom: Long = 0L, val extraBudget: Long = 0L, val addExtraBudget: (Long) -> Unit = {},
    val saveTarget: Long = 0L, val saveDays: Int = 0, val savePool: Long = 0L, val setSavings: (Long, Int, Long) -> Unit = { _, _, _ -> },
    val guessOld: () -> Unit = {},
    val pocketAmount: Long = 0L, val pocketDays: Int = 0, val pocketStart: Long = 0L, val pocketSave: Long = 0L,
    val rareCats: Set<String> = emptySet(), val lastPlannedDepositId: Long = 0L,
    val applyPocketPlan: (PocketPlan, Long, Long, Set<String>) -> Unit = { _, _, _, _ -> },
    val shiftBudget: (String, String, Long) -> Unit = { _, _, _ -> },
    val dismissDepositBanner: (Long) -> Unit = {}
) {
    val effectiveBudget: Long get() = if (budget > 0) budget + extraBudget else 0L
    /** UPI id का रखा हुआ नाम, न हो तो id ही */
    fun who(party: String) = findName(names, party) ?: party
}

fun sampleApp(): App {
    val now = System.currentTimeMillis()
    val h = 3_600_000L
    fun t(i: Long, ago: Long, rupees: Long, note: String, cat: String, bal: Long? = null) = Tx(i, now - ago * h, rupees * 100, "1234", balance = bal?.times(100), note = note, category = cat)
    return App(listOf(t(1, 1, -80, "Chole bhature", "Nashta", 950), t(2, 2, -20, "Chai", "Chai"), t(3, 3, -60, "Auto", "Travel"), t(4, 26, -145, "Tamatar", "Sabzi"),
        t(5, 50, -920, "Bijli", "Bill"), t(6, 74, -210, "Copy pen", "Shopping"), t(7, 98, -340, "Doodh", "Sabzi"), t(8, 150, -180, "Poha", "Nashta")),
        emptyList(), Store.builtIn, emptyMap(), null, budget = 500_000)
}

private fun startOfDay(time: Long) = Calendar.getInstance().apply {
    timeInMillis = time; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun shift(time: Long, field: Int, by: Int) = Calendar.getInstance().apply { timeInMillis = time; add(field, by) }.timeInMillis
fun monthStart(time: Long) = Calendar.getInstance().apply { timeInMillis = startOfDay(time); set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
fun fmt(p: String, time: Long): String = SimpleDateFormat(p, Locale.ENGLISH).format(time)
fun whenText(time: Long): String {
    val today = startOfDay(System.currentTimeMillis())
    return when {
        time >= today -> "Today " + fmt("h:mm a", time)
        time >= shift(today, Calendar.DATE, -1) -> "Yesterday " + fmt("h:mm a", time)
        else -> fmt("d MMM", time)
    }
}

private fun spends(txs: List<Tx>) = txs.filter { it.amount < 0 && it.category != "Loan" && !it.skip }
fun total(txs: List<Tx>) = spent(txs)
private fun byCategory(txs: List<Tx>): Series = spends(txs).groupBy { it.category.ifEmpty { "Other" } }.map { it.key to total(it.value) }.sortedByDescending { it.second }

/** [from, from+1 step) के टुकड़ों में खर्च */
private fun buckets(txs: List<Tx>, from: Long, field: Int, count: Int, label: String, step: Int = 1): Series = (0 until count).map { i ->
    val a = shift(from, field, i * step)
    val b = shift(from, field, (i + 1) * step)
    fmt(label, a) to total(txs.filter { it.time >= a && it.time < b })
}
private fun week(txs: List<Tx>) = buckets(txs, shift(startOfDay(System.currentTimeMillis()), Calendar.DATE, -6), Calendar.DATE, 7, "EE")

@Composable
fun Heading(text: String) = T(text, 19, Modifier.padding(top = 20.dp, bottom = 10.dp), color = LocalTheme.current.onBg, bold = true)

@Composable
fun Field(value: String, onValue: (String) -> Unit, hint: String, number: Boolean = false, modifier: Modifier = Modifier, password: Boolean = false) {
    val t = LocalTheme.current
    OutlinedTextField(
        value, onValue, modifier.fillMaxWidth().padding(bottom = 8.dp), singleLine = true,
        placeholder = { T(hint, 14, color = t.dim) }, shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                number -> KeyboardType.Decimal
                password -> KeyboardType.Password
                else -> KeyboardType.Text
            },
            capitalization = if (number || password) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            autoCorrectEnabled = !password
        ),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = t.card, unfocusedContainerColor = t.card, focusedTextColor = t.ink,
            unfocusedTextColor = t.ink, cursorColor = t.accent, focusedBorderColor = t.accent, unfocusedBorderColor = t.ink.copy(0.15f))
    )
}

@Composable
fun ChipRow(items: List<String>, selected: String, onPick: (String) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp, horizontal = 2.dp), Arrangement.spacedBy(8.dp)) {
        items.forEach { Chip(it, it == selected) { onPick(it) } }
    }

@Composable
fun TxRow(app: App, x: Tx) {
    val t = LocalTheme.current
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { app.edit(x) }, padding = PaddingValues(12.dp, 11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sticker(x.category, 40.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                T(x.note.ifEmpty { app.who(x.party).ifEmpty { if (x.amount > 0) "Money received" else "Tap to name" } }, 15, bold = true, lines = 1)
                T(listOfNotNull(whenText(x.time), app.who(x.party).ifEmpty { null }.takeIf { x.note.isNotEmpty() }, if (x.account.isEmpty()) "Cash" else "••${x.account}", "not counted".takeIf { x.skip }).joinToString("  "), 12, color = t.dim, lines = 1)
            }
            T((if (x.amount > 0) "+" else "−") + money(x.amount), 16, color = if (x.amount > 0) (if (t.dark) t.mint else Color(0xFF0E7C58)) else t.ink, bold = true)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) =
    Puff(modifier, color = color, padding = PaddingValues(14.dp, 12.dp)) {
        val ink = if (color == LocalTheme.current.card) LocalTheme.current.ink else onColor(color)
        Column { T(label, 12, color = ink, lines = 1); T(value, 18, color = ink, bold = true, lines = 1) }
    }

@Composable
private fun IconPuff(icon: String, label: String, onClick: () -> Unit) =
    Puff(Modifier.semantics { contentDescription = label }, radius = 14.dp, onClick = onClick, padding = PaddingValues(11.dp)) { Ico(icon, LocalTheme.current.ink, 21.dp) }

@Composable
private fun Meter(fraction: Float, color: Color, track: Color) =
    Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(9.dp)).background(track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(9.dp)).background(color))
    }

@Composable
fun Home(app: App) {
    val t = LocalTheme.current
    val now = System.currentTimeMillis()
    val effMonth = maxOf(monthStart(now), app.trackFrom)
    val effDay = maxOf(startOfDay(now), app.trackFrom)
    val month = app.txs.filter { it.time >= effMonth }
    val spent = total(month)
    val today = total(app.txs.filter { it.time >= effDay })
    val bal = balances(app.txs)
    val balSum = bal.values.sum()
    val gaps = findGaps(app.txs.filter { it.time >= app.trackFrom })
    val cats = byCategory(month)
    val effBudget = app.effectiveBudget
    fun show(p: Long) = if (app.hidden) "₹ ••••" else money(p)

    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val dailyText = when {
        app.saveDays > 0 -> {
            val pool = if (app.savePool > 0) app.savePool else balSum
            val p = savingsPlan(pool, app.saveTarget, app.saveDays, today)
            "Safe today ${show(p.leftToday)} / ${show(p.safePerDay)}"
        }
        effBudget > 0 -> {
            val f = forecast(spent, effBudget, cal.get(Calendar.DAY_OF_MONTH), cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            "Safe/day ${show(f.perDay ?: 0L)}"
        }
        else -> null
    }

    var showGuide by remember { mutableStateOf(false) }

    Row(Modifier.padding(top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T("Gullak", 24, color = t.onBg, bold = true)
            T(if (app.trackFrom > 0) "Fresh since ${fmt("d MMM", app.trackFrom)}" else "Daily kharcha & pocket coach", 12, color = t.onBg.copy(0.75f))
        }
        Chip("Guide ?", false) { showGuide = true }
        Spacer(Modifier.width(6.dp))
        IconPuff("eye", if (app.hidden) "Show amounts" else "Hide amounts", app.toggleHidden)
        Spacer(Modifier.width(6.dp))
        IconPuff("find", "Search") { app.go("list") }
        Spacer(Modifier.width(6.dp))
        IconPuff("gear", "Settings") { app.go("settings") }
    }
    if (showGuide) MenuGuideDialog { showGuide = false }

    Puff(Modifier.fillMaxWidth(), color = t.hero, padding = PaddingValues(20.dp, 16.dp)) {
        Column {
            T(if (bal.isEmpty()) "Spent today" else "Total balance", 13, color = t.onHero.copy(0.9f))
            T(show(if (bal.isEmpty()) today else balSum), 40, color = t.onHero, bold = true, lines = 1)
            T(
                buildString {
                    if (bal.size > 1) append(bal.entries.joinToString("  ") { "••${it.key} ${show(it.value)}" })
                    else append("Today ${show(today)}  •  Month ${show(spent)}")
                    if (dailyText != null) append("  •  $dailyText")
                },
                12, color = t.onHero
            )
        }
    }

    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
        Cta("Scan QR & pay", t.mint, Modifier.weight(1f)) { app.go("scan") }
        Cta("+ Cash / Udhaar", t.card, Modifier.weight(1f)) { app.go("cash") }
    }

    DailyPocketCard(app)
    AutopilotCard(app)

    if (effBudget > 0) Puff(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { app.go("stats") }, padding = PaddingValues(16.dp, 12.dp)) {
        Column {
            Row(Modifier.padding(bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                T(if (app.extraBudget > 0) "Pocket budget (+${show(app.extraBudget)})" else "Monthly budget", 13, Modifier.weight(1f), bold = true)
                T(if (spent > effBudget) "${show(spent - effBudget)} over" else "${show(effBudget - spent)} left", 13, color = if (spent > effBudget) t.accent else t.dim, bold = true)
            }
            Meter(spent.toFloat() / effBudget, if (spent > effBudget) t.accent else t.hero, t.ink.copy(0.1f))
        }
    }

    // एक बार में सिर्फ़ सबसे ज़रूरी alert (Home पर भीड़ न लगे)
    val unnamed = app.txs.count { it.time >= app.trackFrom && it.open }
    val dueSoon = remember(app.txs, app.names) { detectRecurring(app.txs, app.names, now).firstOrNull { it.nextDueTime - now <= 5 * 86_400_000L } }
    when {
        gaps.isNotEmpty() -> {
            val g = gaps.last()
            Puff(Modifier.fillMaxWidth().padding(top = 12.dp), color = t.butter, onClick = { app.go("gap") }, padding = PaddingValues(16.dp, 12.dp)) {
                T("⚠ ${money(g.missing)} ${if (g.missing > 0) "payment" else "credit"} missing in ••${g.account} (Tap)", 13, color = onColor(t.butter), bold = true)
            }
        }
        unnamed > 0 -> Puff(Modifier.fillMaxWidth().padding(top = 12.dp), color = t.mint, padding = PaddingValues(14.dp, 10.dp)) {
            val ink = onColor(t.mint)
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("$unnamed unnamed", 14, Modifier.weight(1f), color = ink, bold = true)
                Chip("Auto-guess", false) { app.guessOld() }
                Spacer(Modifier.width(6.dp))
                Chip("Review", true) { app.find = "?"; app.go("list") }
            }
        }
        dueSoon != null -> Puff(Modifier.fillMaxWidth().padding(top = 12.dp), color = t.butter, onClick = { app.go("recurring") }, padding = PaddingValues(16.dp, 12.dp)) {
            T("Upcoming: ${dueSoon.title} (${show(dueSoon.amount)}) around ${fmt("d MMM", dueSoon.nextDueTime)}", 13, color = onColor(t.butter), bold = true)
        }
    }

    val pick: (String) -> Unit = { app.find = it; app.go("list") }
    if (cats.isEmpty()) {
        Puff(Modifier.fillMaxWidth().padding(top = 14.dp)) { T("No spending in this period yet. SMS & app notifications appear automatically.", 14) }
    } else {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T("Where it went", 18, color = t.onBg, bold = true)
            T("Full insights →", 13, Modifier.clickable { app.go("stats") }.padding(4.dp), color = t.accent, bold = true)
        }
        when (t.viz) {
            Viz.BUBBLES -> Bubbles(cats, pick)
            Viz.TREEMAP -> Treemap(cats, pick)
            Viz.TOWERS -> Puff(Modifier.fillMaxWidth()) { Towers(week(app.txs)) }
            Viz.CLOCK -> {
                val days = LongArray(cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                spends(month).forEach { x -> val d = Calendar.getInstance().apply { timeInMillis = x.time }.get(Calendar.DAY_OF_MONTH) - 1; if (d in days.indices) days[d] -= x.amount }
                MonthClock(days.toList(), cal.get(Calendar.DAY_OF_MONTH) - 1, show(spent))
            }
        }
    }

    if (app.txs.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T("Recent", 18, color = t.onBg, bold = true)
            T("See all (${app.txs.size}) →", 13, Modifier.clickable { app.find = ""; app.go("list") }.padding(4.dp), color = t.accent, bold = true)
        }
        app.txs.take(4).forEach { TxRow(app, it) }
    }
}

@Composable
fun History(app: App) {
    val t = LocalTheme.current
    var q by rememberSaveable { mutableStateOf(app.find) }
    val found = remember(q, app.txs, app.names) {
        if (q == "?") app.txs.filter { it.open }
        else q.replace(Regex("(?<=\\d),(?=\\d)"), "").trim().split(' ').filter { it.isNotEmpty() }.let { words ->
            app.txs.filter { x ->
                val hay = "${x.note} ${x.category} ${x.party} ${app.who(x.party)} ${if (x.account.isEmpty()) "cash" else "••" + x.account} ${Math.abs(x.amount) / 100} ${if (x.amount > 0) "received" else "paid"} ${fmt("d MMMM yyyy", x.time)}"
                words.all { hay.contains(it, true) }
            }
        }
    }
    Heading("History")
    Field(q, { q = it; app.find = it }, "Search: chole bhature, chai, October")
    T("${found.size} payments, spent ${money(total(found))}", 13, Modifier.padding(start = 4.dp, bottom = 10.dp), color = t.onBg)
    LazyColumn(Modifier.fillMaxSize()) {
        items(found, key = { it.id }) { TxRow(app, it) }
        if (found.isEmpty()) item { Puff(Modifier.fillMaxWidth()) { T("Nothing found. Try another word.") } }
        item { Spacer(Modifier.height(110.dp)) }
    }
}

/** नाम, गिनती और रकम वाली एक पंक्ति */
@Composable
private fun Group(title: String, sub: String, amount: Long, share: Float, icon: String, onClick: () -> Unit) {
    val t = LocalTheme.current
    Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = onClick, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sticker(icon, 40.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                T(title, 15, bold = true, lines = 1)
                if (sub.isNotEmpty()) T(sub, 12, color = t.dim, lines = 1)
                Box(Modifier.padding(top = 5.dp)) { Meter(share, catColor(icon), Color.Transparent) }
            }
            T(money(amount), 15, bold = true)
        }
    }
}

@Composable
fun Stats(app: App) {
    val t = LocalTheme.current
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    var subTab by rememberSaveable { mutableStateOf("Summary") }
    var period by rememberSaveable { mutableStateOf(if (app.trackFrom > 0) "Since start" else "Month") }
    var view by rememberSaveable { mutableStateOf("Category") }
    var from by rememberSaveable { mutableLongStateOf(shift(startOfDay(now), Calendar.DATE, -6)) }
    var to by rememberSaveable { mutableLongStateOf(startOfDay(now)) }
    val green = if (t.dark) t.mint else Color(0xFF0E7C58)

    Heading("Insights & Plan")
    ChipRow(listOf("Summary", "Autopilot", "Date & Hisab", "Save & Bills"), subTab) { subTab = it }
    Spacer(Modifier.height(6.dp))

    fun open(word: String) { app.find = word; app.go("list") }

    if (subTab == "Autopilot") {
        AutopilotScreen(app, showHeader = false)
    } else if (subTab == "Summary") {
        val periodOptions = buildList {
            if (app.trackFrom > 0) add("Since start")
            addAll(listOf("7 days", "Month", "Year"))
        }
        ChipRow(periodOptions, if (period in periodOptions) period else "Month") { period = it }
        val (start, end) = when (period) {
            "Since start" -> app.trackFrom to now + 1
            "7 days" -> shift(startOfDay(now), Calendar.DATE, -6) to now + 1
            "Month" -> monthStart(now) to now + 1
            else -> shift(monthStart(now), Calendar.MONTH, -11) to now + 1
        }
        val inside = app.txs.filter { it.time >= start && it.time < end }
        val spent = total(inside)
        val series = when (period) {
            "7 days" -> week(app.txs)
            "Month" -> buckets(app.txs, shift(startOfDay(now), Calendar.DATE, -34), Calendar.DATE, 5, "d MMM", 7)
            "Year" -> buckets(app.txs, start, Calendar.MONTH, 12, "MMMMM")
            else -> {
                val days = ((end - start) / 86_400_000L).toInt().coerceAtLeast(1)
                val step = (days + 6) / 7
                buckets(inside, start, Calendar.DATE, (days + step - 1) / step, "d/M", step)
            }
        }
        Puff(Modifier.fillMaxWidth().padding(top = 6.dp), padding = PaddingValues(18.dp)) {
            Column {
                T("Spent ($period)", 13, color = t.dim)
                T(money(spent), 34, bold = true, lines = 1)
                T("Received ${money(earned(inside))}", 13, color = t.dim)
                val outside = -inside.filter { it.skip && it.amount < 0 }.sumOf { it.amount }
                if (outside > 0) T("Separate money (Rent/Special): ${money(outside)}", 12, color = t.dim)
                Spacer(Modifier.height(10.dp))
                when (t.viz) { Viz.BUBBLES -> Wave(series); Viz.TOWERS -> Towers(series); else -> Pills(series) }
            }
        }
        val days = ((minOf(end, now) - start) / 86_400_000L + 1).coerceAtLeast(1)
        val biggest = spends(inside).maxOfOrNull { -it.amount } ?: 0
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
            Stat("Per day", money(spent / days / 100 * 100), t.mint, Modifier.weight(1f))
            Stat("Biggest", money(biggest), t.butter, Modifier.weight(1f))
        }

        Heading("Where it went")
        ChipRow(listOf("Category", "Paid to"), view) { view = it }
        val cats = byCategory(inside)
        if (view == "Category") {
            if (cats.isEmpty()) Puff(Modifier.fillMaxWidth()) { T("No spending in this period.") }
            else {
                val top = cats.first().second.coerceAtLeast(1)
                cats.forEach { (name, v) -> Group(name, "", v, v.toFloat() / top, name) { open(name) } }
            }
        } else {
            val groups = spends(inside).filter { it.party.isNotEmpty() }.groupBy { it.party }.map { it.key to it.value }.sortedByDescending { total(it.second) }
            val top = groups.firstOrNull()?.let { total(it.second) }?.coerceAtLeast(1) ?: 1
            if (groups.isEmpty()) Puff(Modifier.fillMaxWidth()) { T("No UPI recipients in this period.") }
            groups.take(30).forEach { (party, list) ->
                Group(app.who(party), "${list.size} payments", total(list), total(list).toFloat() / top, list.first().category) { open(party) }
            }
        }
    } else if (subTab == "Date & Hisab") {
        val lastBig = remember(app.txs) { app.txs.firstOrNull { it.amount >= 100_000L } }
        var rangeMode by rememberSaveable { mutableStateOf(if (lastBig != null) "Deposit" else "Custom") }
        val accounts = remember(app.txs) { app.txs.map { it.account }.filter { it.isNotEmpty() }.distinct() }
        var pickedAcc by rememberSaveable { mutableStateOf(accounts.firstOrNull().orEmpty()) }

        val presets = buildList {
            if (lastBig != null) add("Deposit")
            add("7 days"); add("Month"); add("Custom")
        }
        ChipRow(presets, if (rangeMode in presets) rangeMode else "Custom") { rangeMode = it }
        if (accounts.size > 1) ChipRow(listOf("All") + accounts, pickedAcc.ifEmpty { "All" }) { pickedAcc = if (it == "All") "" else it }

        if (rangeMode == "Custom") Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(10.dp)) {
            fun choose(v: Long, set: (Long) -> Unit) {
                val c = Calendar.getInstance().apply { timeInMillis = v }
                DatePickerDialog(context, { _, y, m, d -> set(startOfDay(Calendar.getInstance().apply { set(y, m, d) }.timeInMillis)) },
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
            }
            Chip("From " + fmt("d MMM yy", from), false) { choose(from) { from = it; if (to < it) to = it } }
            Chip("To " + fmt("d MMM yy", to), false) { choose(to) { to = it; if (from > it) from = it } }
        }

        val (rStart, rEnd) = when (rangeMode) {
            "Deposit" -> (lastBig?.time ?: monthStart(now)) to now + 1
            "7 days" -> shift(startOfDay(now), Calendar.DATE, -6) to now + 1
            "Month" -> monthStart(now) to now + 1
            else -> from to shift(to, Calendar.DATE, 1)
        }
        val rep = remember(app.txs, rStart, rEnd, pickedAcc) { summarizeRange(app.txs, rStart, rEnd, pickedAcc) }

        Puff(Modifier.fillMaxWidth().padding(top = 6.dp), padding = PaddingValues(16.dp)) {
            Column {
                T("${fmt("d MMM", rStart)} → ${fmt("d MMM", minOf(now, rEnd - 1))} (${rep.count} entries)", 13, color = t.dim)
                Spacer(Modifier.height(8.dp))
                if (rep.opening != null) T("Opening balance: ${money(rep.opening)}", 14, bold = true)
                T("+ Money received: ${money(rep.received)}", 14, color = green, bold = true)
                if (rep.rentOrFixed > 0) T("− Fixed / Separate (Rent, etc.): ${money(rep.rentOrFixed)}", 14, color = t.dim)
                if (rep.loanNet != 0L) T("Udhaar net: ${if (rep.loanNet > 0) "−${money(rep.loanNet)} given" else "+${money(-rep.loanNet)} got back"}", 14, color = t.dim)
                T("− Daily spending: ${money(rep.otherSpent)}", 16, bold = true)
                if (rep.expectedClosing != null && rep.bankClosing != null) {
                    Spacer(Modifier.height(8.dp))
                    T("Calculated left: ${money(rep.expectedClosing)}  •  Bank says: ${money(rep.bankClosing)}", 13, bold = true)
                    if (rep.gap != 0L) {
                        T("⚠ ${money(Math.abs(rep.gap))} ${if (rep.gap > 0) "missing (no SMS)" else "extra unrecorded"}", 13, color = t.accent, bold = true)
                    } else {
                        T("✓ Poora hisab mil gaya!", 13, color = green, bold = true)
                    }
                }
                if (lastBig != null) Cta("Open live Hisab / Exclude entries", t.butter, Modifier.fillMaxWidth().padding(top = 10.dp)) { app.go("trail:${lastBig.id}") }
            }
        }
        Heading("Category in this range")
        if (rep.categories.isEmpty()) Puff(Modifier.fillMaxWidth()) { T("No spending in this date range.") }
        else {
            val top = rep.categories.first().amount.coerceAtLeast(1)
            rep.categories.forEach { c -> Group(c.category, "${c.count} payments", c.amount, c.amount.toFloat() / top, c.category) { open(c.category) } }
        }
    } else {
        // Save & Bills tab: Savings Runway Planner, Monthly + Extra Pocket Money, Udhaar & Recurring
        val balSum = remember(app.txs) { balances(app.txs).values.sum() }
        val today = total(app.txs.filter { it.time >= maxOf(startOfDay(now), app.trackFrom) })
        var poolTxt by remember(app.savePool, balSum) { mutableStateOf(((if (app.savePool > 0) app.savePool else balSum) / 100).takeIf { it > 0 }?.toString().orEmpty()) }
        var targetTxt by remember(app.saveTarget) { mutableStateOf((app.saveTarget / 100).takeIf { it > 0 }?.toString().orEmpty()) }
        var daysTxt by remember(app.saveDays) { mutableStateOf(if (app.saveDays > 0) app.saveDays.toString() else "15") }
        var extraDlg by remember { mutableStateOf(false) }

        val livePool = (poolTxt.toLongOrNull() ?: 0L) * 100
        val liveTarget = (targetTxt.toLongOrNull() ?: 0L) * 100
        val liveDays = (daysTxt.toIntOrNull() ?: 0).coerceAtLeast(1)
        val plan = savingsPlan(livePool, liveTarget, liveDays, today)

        Heading("Savings & Safe Daily Spend")
        Puff(Modifier.fillMaxWidth(), color = t.mint, padding = PaddingValues(16.dp)) {
            val ink = onColor(t.mint)
            Column {
                T("Roz kitna kharch karein / kitna bachayein", 15, color = ink, bold = true)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    Stat("Safe / day", money(plan.safePerDay), t.card, Modifier.weight(1f))
                    Stat("Left today", money(plan.leftToday), t.butter, Modifier.weight(1f))
                }
                if (liveTarget > 0) T("Roz ki bachat target: ${money(plan.savePerDay)}/day (${money(liveTarget)} in ${plan.days}d)", 12, Modifier.padding(top = 8.dp), color = ink, bold = true)
            }
        }
        Spacer(Modifier.height(10.dp))
        Puff(Modifier.fillMaxWidth()) {
            Column {
                Field(poolTxt, { poolTxt = it.filter(Char::isDigit).take(8) }, "Available balance in ₹ (e.g. 2500)", number = true)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Field(targetTxt, { targetTxt = it.filter(Char::isDigit).take(7) }, "Save target ₹ (e.g. 500)", number = true, modifier = Modifier.weight(1.3f))
                    Field(daysTxt, { daysTxt = it.filter(Char::isDigit).take(3) }, "Days (e.g. 18)", number = true, modifier = Modifier.weight(1f))
                }
                Cta("Save daily plan", modifier = Modifier.fillMaxWidth()) {
                    app.setSavings(liveTarget, daysTxt.toIntOrNull()?.coerceIn(1, 365) ?: 15, livePool)
                }
            }
        }

        Heading("Budget + Extra Money")
        Puff(Modifier.fillMaxWidth()) {
            Column {
                val baseB = app.budget
                val extraB = app.extraBudget
                T(
                    if (baseB > 0) "Monthly: ${money(baseB)} + Extra: ${money(extraB)} = ${money(app.effectiveBudget)}"
                    else "Monthly budget off — set in Settings (e.g. ₹2,000)",
                    14, bold = true
                )
                T("Movie/special ka alag paisa mile to '+ Extra' me jodein, ya payment par 'Separate money' dabaein.", 12, Modifier.padding(top = 4.dp), color = t.dim)
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                    Cta("+ Add extra (Movie/Gift)", t.butter, Modifier.weight(1f)) { extraDlg = true }
                    if (extraB > 0) Cta("Reset", t.card) { app.addExtraBudget(-extraB) }
                }
            }
        }

        if (extraDlg) {
            var amt by remember { mutableStateOf("") }
            Dialog({ extraDlg = false }) {
                Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
                    Column {
                        T("Add extra budget this month", 17, bold = true)
                        T("e.g. ₹500 ghar se movie ke liye mile", 12, Modifier.padding(bottom = 8.dp), color = t.dim)
                        Field(amt, { amt = it.filter(Char::isDigit).take(6) }, "Amount in ₹", number = true)
                        Cta("Add to this month", modifier = Modifier.fillMaxWidth()) {
                            val p = (amt.toLongOrNull() ?: 0L) * 100
                            if (p > 0) app.addExtraBudget(p)
                            extraDlg = false
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
            Puff(Modifier.weight(1f), color = t.mint, onClick = { app.go("udhaar") }, padding = PaddingValues(14.dp, 12.dp)) {
                val ink = onColor(t.mint)
                Column { T("Udhaar / Split", 14, color = ink, bold = true); T("Add / settle friend", 11, color = ink.copy(0.75f)) }
            }
            Puff(Modifier.weight(1f), color = t.butter, onClick = { app.go("recurring") }, padding = PaddingValues(14.dp, 12.dp)) {
                val ink = onColor(t.butter)
                Column { T("Recurring bills", 14, color = ink, bold = true); T("₹600+ monthly", 11, color = ink.copy(0.75f)) }
            }
        }
        SavingsSection(app)
    }
}

@Composable
fun Cash(app: App) {
    val t = LocalTheme.current
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var cat by rememberSaveable { mutableStateOf("Chai") }
    var income by rememberSaveable { mutableStateOf(false) }
    Heading("Add cash")
    ChipRow(listOf("Spent", "Received"), if (income) "Received" else "Spent") { income = it == "Received" }
    Puff(Modifier.fillMaxWidth().padding(vertical = 8.dp)) { T("₹" + amount.ifEmpty { "0" }, 44, Modifier.align(Alignment.Center), bold = true) }
    if (!income) ChipRow(ranked(app.cats.filter { it != "Income" && it != "Refund" }, app.txs), cat) { cat = it }
    Field(note, { note = it }, "What was it? e.g. samosa")
    listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "⌫")).forEach { row ->
        Row(Modifier.padding(bottom = 9.dp), Arrangement.spacedBy(10.dp)) {
            row.forEach { k ->
                Puff(Modifier.weight(1f), onClick = {
                    amount = when {
                        k == "⌫" -> amount.dropLast(1)
                        k == "." && ('.' in amount) -> amount
                        amount.length >= 9 || Regex("\\.\\d\\d$").containsMatchIn(amount) -> amount
                        else -> amount + k
                    }
                }, padding = PaddingValues(10.dp)) { T(k, 21, Modifier.align(Alignment.Center), bold = true) }
            }
        }
    }
    Cta("Add cash", modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        val p = paise(amount)
        if (p != null && p > 0) {
            app.store?.add(Tx(time = System.currentTimeMillis(), amount = if (income) p else -p, account = "",
                note = note.trim().ifEmpty { if (income) "Cash received" else cat }, category = if (income) "Income" else cat, source = "cash"))
            amount = ""; note = ""; app.go("list")
        }
    }
    if (amount.isEmpty()) T("Enter an amount first.", 12, Modifier.padding(top = 8.dp), color = t.onBg)
}

/** SMS से मिली सारी UPI ids, नई पहले. खोजकर चुनो, हाथ से लिखने की ज़रूरत नहीं। */
@Composable
private fun PartyPicker(app: App, close: () -> Unit, pick: (String) -> Unit) {
    val t = LocalTheme.current
    var q by remember { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf("Latest") }
    val latest = remember(app.txs) { spends(app.txs).filter { it.party.isNotEmpty() }.sortedByDescending { it.time }.groupBy { it.party }.toList() }
    val all = if (order == "Latest") latest else latest.sortedByDescending { it.second.size }
    val found = all.filter { (party, _) -> q.isBlank() || party.contains(q.trim(), true) || app.who(party).contains(q.trim(), true) }
    Dialog(close) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(RoundedCornerShape(26.dp)).background(t.bg).padding(16.dp)) {
            T("Choose who you paid", 18, Modifier.padding(bottom = 10.dp), color = t.onBg, bold = true)
            Field(q, { q = it }, "Search UPI id or name")
            ChipRow(listOf("Latest", "Most paid"), order) { order = it }
            LazyColumn {
                items(found, key = { it.first }) { (party, list) ->
                    Puff(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = { pick(party) }, padding = PaddingValues(12.dp, 10.dp)) {
                        Column {
                            T(app.who(party), 14, bold = true, lines = 1)
                            if (app.who(party) != party) T(party, 11, color = t.dim, lines = 1)
                            T("${list.size} ${if (list.size == 1) "time" else "times"}, last ${money(list.first().amount)} on ${fmt("d MMM", list.first().time)}", 12, color = t.dim, lines = 1)
                        }
                    }
                }
                if (found.isEmpty()) item { T("No UPI ids found yet.", 13, color = t.onBg) }
            }
        }
    }
}

@Composable
fun Rules(app: App) {
    val t = LocalTheme.current
    var amount by rememberSaveable { mutableStateOf("") }
    var party by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    Heading("Auto-name rules")
    T("Ek hi shop/rakam 2–3 baar tag karo to rule khud banta hai, ya neeche manually set karein.", 12, Modifier.padding(bottom = 10.dp), color = t.dim)
    app.rules.forEach { r ->
        Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), padding = PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sticker(r.category, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    T("Always “${r.note}”", 15, bold = true, lines = 1)
                    T(listOfNotNull(r.amount?.let { money(it) }, r.party.ifEmpty { null }?.let { app.who(it) }, r.account.ifEmpty { null }?.let { "••$it" }).joinToString("  "), 12, color = t.dim)
                }
                T("Remove", 13, Modifier.clickable { app.store?.deleteRule(r.id) }.padding(10.dp), color = t.accent, bold = true)
            }
        }
    }
    Puff(Modifier.fillMaxWidth()) {
        Column {
            T("New rule", 16, Modifier.padding(bottom = 10.dp), bold = true)
            Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { picking = true }, radius = 16.dp, padding = PaddingValues(16.dp, 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(if (party.isEmpty()) "UPI ID: choose from your SMS" else app.who(party), 14, Modifier.weight(1f), color = if (party.isEmpty()) t.dim else t.ink, lines = 1)
                    if (party.isNotEmpty()) T("Clear", 13, Modifier.clickable { party = "" }, color = t.accent, bold = true)
                }
            }
            Field(amount, { amount = it }, "Amount (optional), e.g. 10", number = true)
            Field(note, { note = it }, "Name it, e.g. Chai")
            if (error.isNotEmpty()) T(error, 13, Modifier.padding(bottom = 8.dp), color = t.accent, bold = true)
            Cta("Create rule", t.butter, Modifier.fillMaxWidth()) {
                val p = amount.ifBlank { null }?.let { paise(it) }
                error = when {
                    amount.isNotBlank() && (p == null || p <= 0) -> "Amount must be a number."
                    p == null && party.isBlank() -> "Choose a UPI ID or set an amount."
                    note.isBlank() -> "Give it a name, e.g. Chai."
                    else -> ""
                }
                if (error.isEmpty()) {
                    val (cat, n) = readNote(note, app.cats, app.txs)
                    app.store?.addRule(Rule(amount = p, party = party, note = n, category = cat))
                    amount = ""; party = ""; note = ""
                }
            }
        }
    }
    if (picking) PartyPicker(app, { picking = false }) { party = it; picking = false }
}

@Composable
fun GapScreen(app: App) {
    val t = LocalTheme.current
    val gaps = findGaps(app.txs)
    Heading("Missing payments")
    if (gaps.isEmpty()) Puff(Modifier.fillMaxWidth()) { T("Everything adds up.") }
    gaps.asReversed().forEach { g ->
        Puff(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Column {
                T("••${g.account}, before ${fmt("d MMM h:mm a", g.time)}", 13, color = t.dim)
                T("Balance should be ${money(g.expected)}", 15)
                T("The SMS says ${money(g.actual)}", 15, bold = true)
                Cta("Add ${money(g.missing)} ${if (g.missing > 0) "spend" else "credit"}", modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    app.store?.add(Tx(time = g.time - 1, amount = -g.missing, account = g.account, note = "Missed payment",
                        category = if (g.missing > 0) "Other" else "Income", source = "gap"))
                }
            }
        }
    }
}

@Composable
fun UdhaarScreen(app: App) {
    val t = LocalTheme.current
    val ledgers = remember(app.txs, app.names) { udhaarLedger(app.txs, app.names) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val totalGiven = ledgers.sumOf { it.given }
    val totalGot = ledgers.sumOf { it.gotBack }
    val netDue = totalGiven - totalGot
    val green = if (t.dark) t.mint else Color(0xFF0E7C58)

    Heading("Udhaar / Dost hisab")
    Cta("+ Add Udhaar / Friend entry", t.hero, Modifier.fillMaxWidth().padding(bottom = 12.dp)) { adding = true }

    if (adding) {
        var gave by remember { mutableStateOf(true) }
        var friend by remember { mutableStateOf("") }
        var amt by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        val knownNames = remember(app.names) { app.names.values.distinct().take(6) }
        Dialog({ adding = false }) {
            Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
                Column {
                    T("Add Udhaar entry", 18, bold = true)
                    ChipRow(listOf("Maine diya (Lent)", "Wapas mila / Liya"), if (gave) "Maine diya (Lent)" else "Wapas mila / Liya") {
                        gave = it.startsWith("Maine")
                    }
                    Field(friend, { friend = it }, "Friend name (e.g. Rahul)")
                    if (knownNames.isNotEmpty()) ChipRow(knownNames, friend) { friend = it }
                    Field(amt, { amt = it }, "Amount in ₹", number = true)
                    Field(note, { note = it }, "Reason (optional)")
                    Cta("Save Udhaar", modifier = Modifier.fillMaxWidth()) {
                        val p = paise(amt)
                        val cleanFriend = friend.trim()
                        if (p != null && p > 0 && cleanFriend.isNotEmpty()) {
                            app.store?.add(
                                Tx(
                                    time = System.currentTimeMillis(),
                                    amount = if (gave) -p else p,
                                    account = "",
                                    party = cleanFriend,
                                    note = note.trim().ifEmpty { if (gave) "$cleanFriend ko diya" else "$cleanFriend se mila" },
                                    category = "Loan",
                                    source = "cash"
                                )
                            )
                            adding = false
                        }
                    }
                }
            }
        }
    }

    Puff(Modifier.fillMaxWidth().padding(bottom = 12.dp), padding = PaddingValues(16.dp)) {
        Column {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Stat("Diya (Given)", money(totalGiven), t.butter, Modifier.weight(1f))
                Stat("Wapas aaya", money(totalGot), t.mint, Modifier.weight(1f))
            }
            T(
                when {
                    netDue > 0 -> "Kul baki lena hai: ${money(netDue)}"
                    netDue < 0 -> "Kul aapko dena hai: ${money(-netDue)}"
                    else -> "Sab hisab barabar hai ✓"
                },
                16, Modifier.padding(top = 12.dp), color = if (netDue == 0L) green else t.ink, bold = true
            )
            T("Tip: Kisi bhi payment par tap karke 'Loan' category chunein — us dost se aaye credits yahan auto-judege.", 11, Modifier.padding(top = 4.dp), color = t.dim)
        }
    }

    if (ledgers.isEmpty()) Puff(Modifier.fillMaxWidth()) { T("Abhi koi Loan/Udhaar entry nahi hai.") }
    ledgers.forEach { f ->
        val isOpen = expanded == f.key
        Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { expanded = if (isOpen) null else f.key }, padding = PaddingValues(14.dp, 12.dp)) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Sticker("Loan", 38.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        T(f.title, 15, bold = true, lines = 1)
                        T("Diya ${money(f.given)}  •  Wapas ${money(f.gotBack)}", 12, color = t.dim, lines = 1)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        T(
                            when {
                                f.netDue > 0 -> "${money(f.netDue)} baki"
                                f.netDue < 0 -> "Give ${money(-f.netDue)}"
                                else -> "Settled ✓"
                            },
                            15,
                            color = if (f.netDue > 0) t.accent else green,
                            bold = true
                        )
                        T("${f.txs.size} entries", 11, color = t.dim)
                    }
                }
                if (isOpen) {
                    Spacer(Modifier.height(10.dp))
                    f.txs.forEach { tx -> TxRow(app, tx) }
                    if (f.netDue > 0) Cta("Mark ${money(f.netDue)} settled (cash received)", t.mint, Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        app.store?.add(Tx(time = System.currentTimeMillis(), amount = f.netDue, account = "", party = f.txs.firstOrNull { it.party.isNotEmpty() }?.party.orEmpty(),
                            note = "${f.title} settled", category = "Loan", source = "cash"))
                    }
                }
            }
        }
    }
}

@Composable
fun RecurringScreen(app: App) {
    val t = LocalTheme.current
    val now = System.currentTimeMillis()
    var minRupees by rememberSaveable { mutableLongStateOf(600L) }
    val items = remember(app.txs, app.names, minRupees) { detectRecurring(app.txs, app.names, now, minRupees * 100L) }
    val monthlyEst = items.sumOf { if (it.intervalDays <= 16) it.amount * 2 else it.amount }

    Heading("Recurring bills & repeats")
    ChipRow(listOf("₹300+", "₹600+", "₹1000+"), "₹$minRupees+") {
        minRupees = it.removePrefix("₹").removeSuffix("+").toLongOrNull() ?: 600L
    }
    Puff(Modifier.fillMaxWidth().padding(bottom = 12.dp), padding = PaddingValues(16.dp)) {
        Column {
            T("Estimated monthly fixed cost", 12, color = t.dim)
            T(money(monthlyEst), 28, bold = true)
            T("${items.size} recurring bill(s) >= ₹$minRupees (chai/chote spends ignored)", 12, color = t.dim)
        }
    }

    if (items.isEmpty()) Puff(Modifier.fillMaxWidth()) { T("Abhi ₹$minRupees+ ke 2+ mahine repeat hone wale bills/rent detect nahi hue hain.") }
    items.forEach { item ->
        val daysLeft = ((item.nextDueTime - now) / 86_400_000L).toInt()
        val dueLabel = when {
            daysLeft < 0 -> "Expected ${-daysLeft}d ago (~${fmt("d MMM", item.nextDueTime)})"
            daysLeft == 0 -> "Expected today"
            daysLeft <= 5 -> "Due in $daysLeft day(s) (${fmt("d MMM", item.nextDueTime)})"
            else -> "Next ~${fmt("d MMM", item.nextDueTime)}"
        }
        Puff(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { app.find = item.title; app.go("list") }, padding = PaddingValues(14.dp, 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sticker(item.category, 38.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    T(item.title, 15, bold = true, lines = 1)
                    val meta = buildString {
                        if (item.dayWindow.isNotEmpty()) append("${item.dayWindow}  •  ")
                        append("Every ~${item.intervalDays}d  •  ${item.count}×")
                    }
                    T(meta, 11, color = t.dim, lines = 1)
                    T(dueLabel, 12, color = if (daysLeft in 0..5) t.accent else t.dim, bold = daysLeft in 0..5)
                }
                T(money(item.amount), 15, bold = true)
            }
        }
    }
}

/** नीचे की nav. dial वाली theme में बीच का बटन घूमने वाला menu खोलता है। */
@Composable
fun NavBar(current: String, go: (String) -> Unit, modifier: Modifier = Modifier) {
    val t = LocalTheme.current
    var open by remember { mutableStateOf(false) }
    val all = listOf("home" to "Home", "list" to "History", "cash" to "Cash", "stats" to "Insights", "rules" to "Rules")
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (t.dial && open) Puff(Modifier.padding(bottom = 10.dp), color = t.butter, radius = 60.dp, padding = PaddingValues(18.dp, 14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                listOf(Triple("cash", "Cash", 26), Triple("list", "Search", 0), Triple("rules", "Rule", 0), Triple("settings", "Theme", 26)).forEach { (key, label, down) ->
                    Puff(Modifier.padding(horizontal = 4.dp).offset(y = down.dp).size(64.dp), color = t.card, radius = 40.dp, onClick = { open = false; go(key) }, padding = PaddingValues(2.dp)) {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Ico(if (key == "list") "find" else if (key == "settings") "gear" else key, t.ink)
                            T(label, 11, bold = true)
                        }
                    }
                }
            }
        }
        Puff(Modifier.fillMaxWidth(), color = t.nav, radius = if (t.look == Look.BRUTAL) 16.dp else 36.dp, padding = PaddingValues(6.dp, 8.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceAround, Alignment.CenterVertically) {
                val tabs = if (t.dial) listOf(all[0], all[1], "dial" to "", all[3], all[4]) else all
                tabs.forEach { (key, label) ->
                    if (key == "dial") Puff(Modifier.size(62.dp).semantics { contentDescription = "Menu" }, color = t.hero, radius = 40.dp, onClick = { open = !open }, padding = PaddingValues(0.dp)) {
                        Box(Modifier.align(Alignment.Center).rotate(if (open) 45f else 0f)) { Ico("plus", t.onHero, 32.dp) }
                    } else {
                        val on = key == current
                        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) t.navOn else Color.Transparent)
                            .clickable { open = false; go(key) }.widthIn(min = 58.dp).padding(vertical = 7.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Ico(key, if (on) t.onNavOn else t.onNav, 22.dp)
                            T(label, 11, color = if (on) t.onNavOn else t.onNav, bold = true, lines = 1)
                        }
                    }
                }
            }
        }
    }
}
