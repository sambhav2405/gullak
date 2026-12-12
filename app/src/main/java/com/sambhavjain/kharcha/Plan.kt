package com.sambhavjain.kharcha

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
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
import java.util.Calendar

private fun rs(p: Long) = money(p / 100 * 100)
private val good = Color(0xFF12996B)

/** save होने पर उछलता tick */
@Composable
fun DonePopup(title: String, detail: String, close: () -> Unit) {
    val t = LocalTheme.current
    val pop = remember { Animatable(0.3f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 300f)) }
    Dialog(close) {
        Puff(Modifier.fillMaxWidth(), padding = PaddingValues(24.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(84.dp).scale(pop.value)) {
                    drawCircle(t.mint)
                    drawPath(Path().apply { moveTo(size.width * .28f, size.height * .52f); lineTo(size.width * .44f, size.height * .67f); lineTo(size.width * .73f, size.height * .36f) },
                        onColor(t.mint), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                }
                T(title, 20, Modifier.padding(top = 14.dp), bold = true, center = true)
                T(detail, 14, Modifier.padding(top = 6.dp, bottom = 16.dp), color = t.dim, center = true)
                Cta("OK", modifier = Modifier.fillMaxWidth(), onClick = close)
            }
        }
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, height: Int = 9) =
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(height.dp)).background(LocalTheme.current.ink.copy(0.1f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(height.dp)).background(color))
    }

/** गोल घेरा: plan का कितना खर्च हुआ */
@Composable
private fun Ring(used: Long, total: Long, size: Int, center: String, below: String) {
    val t = LocalTheme.current
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width * 0.11f
            val box = Size(this.size.width - w, this.size.height - w)
            drawArc(t.ink.copy(0.1f), 0f, 360f, false, Offset(w / 2, w / 2), box, style = Stroke(w))
            val part = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
            drawArc(if (used > total && total > 0) t.accent else t.hero, -90f, 360f * part, false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { T(center, size / 8, bold = true); T(below, 11, color = t.dim) }
    }
}

/** महीने का plan एक नज़र में */
@Composable
private fun PlanHeader(spentNow: Long, budget: Long) {
    val t = LocalTheme.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Ring(spentNow, budget, 112, if (budget > 0) "${spentNow * 100 / budget}%" else rs(spentNow), if (budget > 0) "used" else "spent")
        Column(Modifier.padding(start = 16.dp)) {
            if (budget <= 0) { T("No monthly plan yet", 15, bold = true); T("Set it in Settings", 12, color = t.dim) }
            else {
                T("Plan ${rs(budget)}", 13, color = t.dim)
                T("Spent ${rs(spentNow)}", 17, bold = true)
                T(if (spentNow > budget) "${rs(spentNow - budget)} over" else "${rs(budget - spentNow)} left", 17, color = if (spentNow > budget) t.accent else good, bold = true)
            }
        }
    }
}

@Composable
private fun LimitRow(app: App, name: String, limit: Limit) {
    val t = LocalTheme.current
    val used = spentIn(app.txs, name, periodStart(limit.period, System.currentTimeMillis()))
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sticker(name, 26.dp)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                T(name, 14, bold = true, lines = 1)
                T(periods.getValue(limit.period), 11, color = t.dim)
            }
            T("${rs(used)} / ${rs(limit.amount)}", 13, color = if (used > limit.amount) t.accent else t.ink, bold = true)
        }
        Box(Modifier.padding(top = 5.dp)) { Bar(used.toFloat() / limit.amount, if (used * 5 >= limit.amount * 4) t.accent else catColor(name), 8) }
    }
}

/** घर पर: महीने का अंदाज़ा और category limit */
@Composable
fun PlanCard(app: App) {
    val t = LocalTheme.current
    val from = monthStart(System.currentTimeMillis())
    val cal = Calendar.getInstance()
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val spentNow = total(app.txs.filter { it.time >= from })
    val f = forecast(spentNow, app.budget, day, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
    if (spentNow == 0L && app.limits.isEmpty() && app.weekLimit == 0L) return
    val week = spent(app.txs.filter { it.time >= periodStart("1W", System.currentTimeMillis()) })
    Puff(Modifier.fillMaxWidth().padding(top = 14.dp), onClick = { app.go("analysis") }, padding = PaddingValues(16.dp, 13.dp)) {
        Column {
            if (day >= 3 && !app.hidden) Row {
                Column(Modifier.weight(1f)) { T("Month end", 12, color = t.dim); T(rs(f.projected), 18, color = if (app.budget in 1 until f.projected) t.accent else t.ink, bold = true) }
                f.perDay?.let { Column(horizontalAlignment = Alignment.End) { T("Per day left", 12, color = t.dim); T(rs(it), 18, color = if (it == 0L) t.accent else good, bold = true) } }
            }
            if (app.weekLimit > 0 && !app.hidden) {
                Row(Modifier.padding(top = 8.dp, bottom = 5.dp)) {
                    T("This week", 14, Modifier.weight(1f), bold = true)
                    T("${rs(week)} / ${rs(app.weekLimit)}", 14, color = if (week > app.weekLimit) t.accent else t.ink, bold = true)
                }
                Bar(week.toFloat() / app.weekLimit, if (week * 5 >= app.weekLimit * 4) t.accent else t.hero)
                T(if (week > app.weekLimit) "${rs(week - app.weekLimit)} over this week" else "${rs(app.weekLimit - week)} left this week", 12, Modifier.padding(top = 4.dp), color = t.dim)
            }
            app.limits.entries.take(4).forEach { (name, limit) -> LimitRow(app, name, limit) }
        }
    }
}

/** Insights के ऊपर: इस महीने का plan और पूरा analysis */
@Composable
fun PlanSummary(app: App) {
    val spentNow = total(app.txs.filter { it.time >= monthStart(System.currentTimeMillis()) })
    Puff(Modifier.fillMaxWidth(), onClick = { app.go("analysis") }) {
        Column {
            PlanHeader(spentNow, app.budget)
            Cta("Open full analysis", modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) { app.go("analysis") }
        }
    }
}

/** इस हफ़्ते बनाम पिछला, कम से कम लिखा हुआ; फिर category limit */
@Composable
fun SavingsSection(app: App) {
    val t = LocalTheme.current
    val w = remember(app.txs) { weekly(app.txs, System.currentTimeMillis()) }
    var editing by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf("") }

    Heading("This week")
    Puff(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(rs(w.now), 30, Modifier.weight(1f), bold = true)
                if (w.before > 0) {
                    val up = w.now > w.before
                    Box(Modifier.clip(RoundedCornerShape(20.dp)).background((if (up) t.accent else good).copy(0.16f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        T((if (up) "▲ " else "▼ ") + rs(Math.abs(w.now - w.before)), 14, color = if (up) t.accent else good, bold = true)
                    }
                }
            }
            val top = maxOf(w.now, w.before, 1L)
            listOf("This" to w.now, "Last" to w.before).forEach { (label, v) ->
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(label, 12, Modifier.width(36.dp), color = t.dim)
                    Box(Modifier.weight(1f)) { Bar(v.toFloat() / top, if (label == "This") t.hero else t.ink.copy(0.35f), 12) }
                }
            }
            listOfNotNull(w.rose?.let { Triple(it, "went up", "+${rs(w.roseBy)}") }, w.cut?.let { Triple(it, "halve it, save monthly", rs(w.cutSaves)) }).forEach { (name, what, value) ->
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Sticker(name, 32.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) { T(name, 14, bold = true); T(what, 11, color = t.dim) }
                    T(value, 15, bold = true)
                }
            }
        }
    }

    Heading("Category limits")
    Puff(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp, 12.dp)) {
        Column {
            app.limits.forEach { (name, limit) ->
                Puff(Modifier.fillMaxWidth().padding(top = 8.dp), onClick = { editing = name }, radius = 16.dp, padding = PaddingValues(10.dp, 0.dp, 10.dp, 10.dp)) {
                    LimitRow(app, name, limit)
                }
            }
            Cta("Add a limit", t.butter, Modifier.fillMaxWidth().padding(top = 12.dp)) { editing = "" }
        }
    }

    editing?.let { start ->
        var name by remember { mutableStateOf(start) }
        var period by remember { mutableStateOf(app.limits[start]?.period ?: "1M") }
        var rupees by remember { mutableStateOf(app.limits[start]?.let { (it.amount / 100).toString() }.orEmpty()) }
        Dialog({ editing = null }) {
            Puff(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
                Column {
                    T("Category limit", 18, bold = true)
                    ChipRow(ranked(app.cats.filter { it !in listOf("Income", "Refund", "Loan") }, app.txs), name) { name = it }
                    ChipRow(periods.values.toList(), periods.getValue(period)) { label -> period = periods.entries.first { it.value == label }.key }
                    Field(rupees, { rupees = it.filter(Char::isDigit).take(7) }, "Limit in ₹", number = true)
                    val value = (rupees.toLongOrNull() ?: 0) * 100
                    Cta("Save limit", modifier = Modifier.fillMaxWidth()) {
                        if (name.isNotEmpty() && value > 0) {
                            app.setLimit(name, Limit(value, period)); editing = null
                            saved = "$name: ${rs(value)} for ${periods.getValue(period)}"
                        }
                    }
                    if (start.isNotEmpty()) Cta("Remove limit", t.mint, Modifier.fillMaxWidth().padding(top = 8.dp)) { app.setLimit(start, null); editing = null }
                    if (name.isEmpty() || value == 0L) T("Pick a category and enter an amount.", 12, Modifier.padding(top = 8.dp), color = t.dim)
                }
            }
        }
    }
    if (saved.isNotEmpty()) DonePopup("Limit saved", saved) { saved = "" }
}

/** पूरा analysis: महीना चुनो, plan, खाना/रहना, हर हफ़्ता, क्या बढ़ा क्या घटा, और बना-बनाया plan */
@Composable
fun Analysis(app: App) {
    val t = LocalTheme.current
    var back by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    fun start(monthsAgo: Int) = Calendar.getInstance().apply { timeInMillis = monthStart(System.currentTimeMillis()); add(Calendar.MONTH, -monthsAgo) }.timeInMillis
    val from = start(back)
    val to = start(back - 1)
    val now = categorySpend(app.txs, from, to)
    val spentNow = spent(app.txs.filter { it.time >= from && it.time < to })
    // आम महीना: पिछले 3 महीनों में से जिनमें खर्च है उनका औसत
    val past = (1..3).map { categorySpend(app.txs, start(back + it), start(back + it - 1)) }.filter { it.isNotEmpty() }
    val usual = if (past.isEmpty()) emptyMap() else past.flatMap { it.keys }.distinct().associateWith { c -> past.sumOf { it[c] ?: 0 } / past.size }

    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Chip("‹", false) { back++ }
        T(fmt("MMMM yyyy", from), 20, Modifier.weight(1f), color = t.onBg, bold = true, center = true)
        Chip("›", false) { if (back > 0) back-- }
    }
    Puff(Modifier.fillMaxWidth().padding(top = 12.dp)) { PlanHeader(spentNow, app.budget) }
    if (now.isEmpty()) { Heading("No spending in this month"); return }

    Heading("Where it goes")
    Puff(Modifier.fillMaxWidth()) {
        Column {
            val sum = now.values.sum().coerceAtLeast(1)
            now.entries.groupBy { groupOf(it.key) }.mapValues { e -> e.value.sumOf { it.value } }.entries.sortedByDescending { it.value }.forEach { (group, v) ->
                Row(Modifier.padding(top = 6.dp)) { T(group, 14, Modifier.weight(1f), bold = true); T("${rs(v)}  ${v * 100 / sum}%", 13, bold = true) }
                Box(Modifier.padding(top = 4.dp, bottom = 6.dp)) { Bar(v.toFloat() / sum, t.hero, 10) }
            }
        }
    }

    Heading("Week by week")
    Puff(Modifier.fillMaxWidth()) {
        val weeks = monthWeeks(app.txs, from, to)
        val top = weeks.maxOrNull()?.coerceAtLeast(1) ?: 1
        Column {
            weeks.forEachIndexed { i, v ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    T("${i * 7 + 1}–${if (i == weeks.lastIndex) Calendar.getInstance().apply { timeInMillis = from }.getActualMaximum(Calendar.DAY_OF_MONTH) else i * 7 + 7}", 12, Modifier.width(48.dp), color = t.dim)
                    Box(Modifier.weight(1f)) { Bar(v.toFloat() / top, if (v == top) t.accent else t.hero, 14) }
                    T(rs(v), 13, Modifier.width(76.dp).padding(start = 8.dp), bold = true)
                }
            }
        }
    }

    Heading("Categories")
    Puff(Modifier.fillMaxWidth()) {
        Column {
            val top = now.values.max().coerceAtLeast(1)
            now.entries.sortedByDescending { it.value }.forEach { (name, v) ->
                val normal = usual[name] ?: 0
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Sticker(name, 30.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        T(name, 13, bold = true, lines = 1)
                        Box(Modifier.padding(top = 4.dp)) { Bar(v.toFloat() / top, catColor(name), 7) }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        T(rs(v), 14, bold = true)
                        if (normal > 0 && v != normal) T((if (v > normal) "▲ " else "▼ ") + rs(Math.abs(v - normal)), 11, color = if (v > normal) t.accent else good, bold = true)
                    }
                }
            }
            if (usual.isNotEmpty()) T("▲▼ against your usual month", 11, Modifier.padding(top = 6.dp), color = t.dim)
        }
    }

    Heading("Suggested plan")
    val base = usual.ifEmpty { now }
    val plan = makePlan(base, app.budget).filter { it.category != "Other" }
    Puff(Modifier.fillMaxWidth()) {
        Column {
            plan.take(8).forEach { line ->
                val change = line.plan - line.usual
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Sticker(line.category, 30.dp)
                    T(line.category, 14, Modifier.weight(1f).padding(horizontal = 10.dp), bold = true, lines = 1)
                    T(rs(line.plan), 15, bold = true)
                    T(if (change < -999) "cut ${rs(-change)}" else if (change > 999) "room ${rs(change)}" else "keep", 11,
                        Modifier.width(78.dp).padding(start = 8.dp), color = if (change < -999) t.accent else good, bold = true)
                }
            }
            Cta("Use as monthly limits", t.butter, Modifier.fillMaxWidth().padding(top = 10.dp)) {
                plan.take(8).filter { it.plan >= 100 }.forEach { app.setLimit(it.category, Limit(it.plan, "1M")) }
                done = true
            }
        }
    }
    if (done) DonePopup("Plan saved", "Monthly limits are set. Change any of them in Insights.") { done = false }
}
