package com.sambhavjain.kharcha

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

class TrailSession {
    var startId by mutableStateOf<Long?>(null)
    var span by mutableStateOf("Till now")
    var scope by mutableStateOf("This account")
    var excluded by mutableStateOf(setOf<Long>())
    var catFilter by mutableStateOf("All")
    var customPrev by mutableStateOf<Long?>(null)
    var includePrev by mutableStateOf(true)
    var manualTxs by mutableStateOf(listOf<Tx>())
    var nextManualId by mutableLongStateOf(-1L)

    fun resetFor(tx: Tx) {
        if (startId == tx.id) return
        startId = tx.id
        span = "Till now"
        scope = "This account"
        excluded = emptySet()
        catFilter = "All"
        customPrev = null
        includePrev = true
        manualTxs = emptyList()
        nextManualId = -1L
    }
}

private fun signedMoney(p: Long) = if (p > 0) "+${money(p)}" else if (p < 0) "−${money(-p)}" else money(0)

/** चुने payment के बाद जुड़े-घटे पैसे, पहले का balance (+/- toggle), गायब हिसाब का समय, manual +/- live hisab, category graph */
@Composable
fun Trail(app: App, start: Tx, s: TrailSession = remember(start.id) { TrailSession().also { it.resetFor(start) } }) {
    val t = LocalTheme.current
    LaunchedEffect(start.id) { s.resetFor(start) }

    var editingPrev by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var manualCredit by remember { mutableStateOf(false) }
    var manualAmtText by remember { mutableStateOf("") }
    var manualNote by remember { mutableStateOf("") }
    var manualCat by remember { mutableStateOf("Auto") }

    val detectedPrev = remember(app.txs, start) { previousBalance(app.txs, start) }
    val latestBal = remember(app.txs, start) { latestAccountBalance(app.txs, start) }
    val trailGaps = remember(app.txs, start) { findTrailGaps(app.txs, start) }

    val prevValue = s.customPrev ?: detectedPrev ?: 0L
    val opening = if (s.includePrev) prevValue else 0L

    val multiAccount = remember(app.txs) { app.txs.map { it.account }.filter { it.isNotEmpty() }.distinct().size > 1 || app.txs.any { it.account.isEmpty() } }
    val afterAll = remember(app.txs, start, s.scope) {
        app.txs.filter {
            (s.scope == "All accounts" || sameAccount(it.account, start.account)) &&
                (it.time > start.time || (it.time == start.time && it.id > start.id))
        }.sortedWith(compareBy<Tx>({ it.time }, { it.id }))
    }
    val days = when (s.span) { "7 days" -> 7; "30 days" -> 30; else -> null }
    val inSpan = remember(afterAll, days, start.time, s.manualTxs) {
        val base = if (days == null) afterAll else afterAll.filter { it.time <= start.time + days * 86_400_000L }
        base + s.manualTxs
    }
    val summary = remember(start, inSpan, s.excluded, opening) { summarizeTrail(start, inSpan, s.excluded, opening) }
    val activeExcluded = remember(inSpan, s.excluded) { inSpan.count { it.id in s.excluded } }
    val visibleSteps = remember(summary, s.catFilter) {
        when (s.catFilter) {
            "All" -> summary.steps
            "Credits (+)" -> summary.steps.filter { it.tx.amount > 0 }
            else -> summary.steps.filter { it.tx.amount < 0 && trailCategory(it.tx) == s.catFilter }
        }
    }
    val amount = Math.abs(start.amount)
    val green = if (t.dark) t.mint else Color(0xFF0E7C58)
    val trackBalance = start.amount > 0 || opening > 0
    val totalIn = (if (s.includePrev) opening else 0L) + (if (start.amount > 0) start.amount else 0L) + summary.added

    if (editingPrev) {
        var input by remember { mutableStateOf(if (prevValue > 0) (prevValue / 100.0).toString().removeSuffix(".0") else "") }
        Dialog({ editingPrev = false }) {
            Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
                Column {
                    T("Balance before this payment", 17, bold = true)
                    if (detectedPrev != null) T("Detected from bank SMS: ${money(detectedPrev)}", 12, Modifier.padding(top = 4.dp, bottom = 8.dp), color = t.dim)
                    else T("Enter how much you already had just before this.", 12, Modifier.padding(top = 4.dp, bottom = 8.dp), color = t.dim)
                    Field(input, { input = it }, "Amount in ₹, e.g. 40.88", number = true)
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        if (s.customPrev != null) Cta("Auto", t.butter, Modifier.weight(1f)) {
                            s.customPrev = null
                            s.includePrev = (detectedPrev ?: 0L) > 0L
                            editingPrev = false
                        }
                        Cta("Save", modifier = Modifier.weight(1f)) {
                            val p = paise(input) ?: 0L
                            s.customPrev = p.coerceAtLeast(0L)
                            s.includePrev = p > 0L
                            editingPrev = false
                        }
                    }
                }
            }
        }
    }

    Heading("After ${money(amount)} ${if (start.amount > 0) "received" else "paid"}")
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Puff(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                Column {
                    val startLabel = listOf(
                        fmt("d MMM yyyy, h:mm a", start.time),
                        start.note.ifEmpty { app.who(start.party) },
                        if (start.account.isEmpty()) "Cash" else "••${start.account}"
                    ).filter { it.isNotEmpty() }.joinToString("  •  ")
                    T(startLabel, 12, color = t.dim)

                    // पहले से खाते में कितने थे — एक tap से जोड़ो या हटाओ
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(t.ink.copy(0.05f))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).clickable { editingPrev = true }) {
                            T(
                                if (detectedPrev != null && s.customPrev == null) "Balance before this (SMS)" else "Balance before this",
                                11, color = t.dim
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                T(money(prevValue), 16, bold = true, color = if (s.includePrev) t.ink else t.dim)
                                T("  Edit", 11, color = t.accent, bold = true)
                            }
                        }
                        Puff(
                            color = if (s.includePrev) t.mint else t.card,
                            radius = 99.dp,
                            onClick = { s.includePrev = !s.includePrev },
                            padding = PaddingValues(12.dp, 6.dp)
                        ) {
                            T(
                                if (s.includePrev) "Included ✓" else "Add to total",
                                12,
                                color = if (s.includePrev) onColor(t.mint) else t.ink,
                                bold = true
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
                        Puff(Modifier.weight(1f), color = t.mint, padding = PaddingValues(12.dp, 10.dp)) {
                            val ink = onColor(t.mint)
                            Column {
                                T("Added after (+)", 12, color = ink.copy(0.8f))
                                T("+${money(summary.added)}", 19, color = ink, bold = true, lines = 1)
                                T("${summary.addedCount} ${if (summary.addedCount == 1) "credit" else "credits"}", 11, color = ink.copy(0.75f))
                            }
                        }
                        Puff(Modifier.weight(1f), color = t.hero, padding = PaddingValues(12.dp, 10.dp)) {
                            Column {
                                T("Spent after (−)", 12, color = t.onHero.copy(0.85f))
                                T("−${money(summary.deducted)}", 19, color = t.onHero, bold = true, lines = 1)
                                T("${summary.deductedCount} ${if (summary.deductedCount == 1) "debit" else "debits"}", 11, color = t.onHero.copy(0.8f))
                            }
                        }
                    }

                    // लाइव हिसाब समीकरण
                    val formula = buildString {
                        if (s.includePrev && opening > 0) append("${money(opening)} + ")
                        append(if (start.amount >= 0) money(amount) else "−${money(amount)}")
                        if (summary.added > 0) append(" + ${money(summary.added)}")
                        if (summary.deducted > 0) append(" − ${money(summary.deducted)}")
                        if (trackBalance) append(" = ${money(summary.poolLeft)}")
                    }
                    T(formula, 12, Modifier.padding(top = 10.dp), color = t.dim)

                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Column {
                            T(if (start.amount > 0) "Total available (${money(totalIn)})" else "Net change after", 12, color = t.dim)
                            T(signedMoney(summary.net), 16, color = if (summary.net > 0) green else t.ink, bold = true)
                        }
                        if (trackBalance) Column(horizontalAlignment = Alignment.End) {
                            T("Hisab balance", 12, color = t.dim)
                            T(money(summary.poolLeft), 20, bold = true)
                        }
                    }

                    // असली Bank Balance vs Hisab और कितना गायब है
                    if (latestBal != null && s.span == "Till now" && s.scope == "This account") {
                        val (bankBal, bankTime) = latestBal
                        val diff = summary.poolLeft - bankBal
                        Column(
                            Modifier.fillMaxWidth().padding(top = 10.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (diff == 0L) t.mint.copy(0.22f) else t.butter.copy(0.32f))
                                .padding(12.dp, 9.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                T("Bank balance (${fmt("d MMM", bankTime)})", 12, color = t.dim)
                                T(money(bankBal), 15, bold = true)
                            }
                            if (trackBalance) {
                                val gapText = when {
                                    diff == 0L -> "✓ Poora hisab mil gaya! ₹0 gayab"
                                    diff > 0 -> "⚠ ${money(diff)} ka hisab gayab hai (unrecorded kharcha)"
                                    else -> "⚠ ${money(-diff)} extra aaye jo record me nahi hain"
                                }
                                T(gapText, 12, Modifier.padding(top = 4.dp), color = if (diff == 0L) green else t.accent, bold = true)
                            }
                        }
                    }

                    if (activeExcluded > 0 || s.manualTxs.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            val notes = buildList {
                                if (activeExcluded > 0) add("$activeExcluded hidden")
                                if (s.manualTxs.isNotEmpty()) add("${s.manualTxs.size} typed")
                            }.joinToString(" • ")
                            T(notes, 12, color = t.accent, bold = true)
                            Puff(color = t.butter, radius = 99.dp, onClick = { s.excluded = emptySet(); s.manualTxs = emptyList() }, padding = PaddingValues(12.dp, 5.dp)) {
                                T("Reset all", 12, color = onColor(t.butter), bold = true)
                            }
                        }
                    }
                }
            }

            // गायब हिसाब कब से कब के बीच हुआ
            if (trailGaps.isNotEmpty() && s.scope == "This account") {
                Puff(Modifier.fillMaxWidth().padding(top = 10.dp), color = t.butter, padding = PaddingValues(14.dp, 12.dp)) {
                    val ink = onColor(t.butter)
                    Column {
                        T("Gayab hisab (Missing between SMS)", 14, color = ink, bold = true)
                        T("Total missing: ${signedMoney(-trailGaps.sumOf { it.missing })}", 12, Modifier.padding(bottom = 6.dp), color = ink.copy(0.8f))
                        trailGaps.forEach { g ->
                            Column(
                                Modifier.fillMaxWidth().padding(top = 6.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ink.copy(0.08f))
                                    .padding(10.dp, 8.dp)
                            ) {
                                T("${money(Math.abs(g.missing))} ${if (g.missing > 0) "gayab (missing spend)" else "extra (missing credit)"}", 13, color = ink, bold = true)
                                T("${fmt("d MMM, h:mm a", g.fromTime)}  →  ${fmt("d MMM, h:mm a", g.toTime)}", 12, color = ink)
                                T("Bal ${money(g.prevBal)} ${signedMoney(g.recordedDelta)} = ${money(g.expectedBal)}, bank says ${money(g.actualBal)}", 11, color = ink.copy(0.75f))
                            }
                        }
                    }
                }
            }

            // हाथ से अन्य +/- एंट्री जोड़कर लाइव हिसाब और ग्राफ देखने के लिए
            Puff(Modifier.fillMaxWidth().padding(top = 10.dp), padding = PaddingValues(14.dp, 12.dp)) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().clickable { addOpen = !addOpen },
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            T("Add other +/- entry (live hisab)", 14, bold = true)
                            T("Type extra cash/expenses to add or subtract live", 11, color = t.dim)
                        }
                        T(if (addOpen) "Close" else "+ Add / − Sub", 13, color = t.accent, bold = true)
                    }
                    if (addOpen) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                            Chip("− Subtract (Spent)", !manualCredit) { manualCredit = false }
                            Chip("+ Add (Received)", manualCredit) { manualCredit = true }
                        }
                        Field(manualAmtText, { manualAmtText = it }, "Amount in ₹, e.g. 1600", number = true)
                        Field(manualNote, { manualNote = it }, if (manualCredit) "Reason (e.g. dost se mile)" else "What was it? (e.g. khana, auto)")
                        if (!manualCredit) {
                            val quickCats = listOf("Auto") + ranked(app.cats.filter { it != "Income" && it != "Refund" }, app.txs).take(7)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
                                quickCats.forEach { c -> Chip(c, manualCat == c) { manualCat = c } }
                            }
                        }
                        Cta(if (manualCredit) "+ Add to balance" else "− Subtract from balance", if (manualCredit) t.mint else t.hero, Modifier.fillMaxWidth()) {
                            val p = paise(manualAmtText)
                            if (p != null && p > 0) {
                                val cleanNote = manualNote.trim()
                                val cat = when {
                                    manualCredit -> "Income"
                                    manualCat != "Auto" -> manualCat
                                    cleanNote.isNotEmpty() -> readNote(cleanNote, app.cats, app.txs).first.ifEmpty { "Other" }
                                    else -> "Other"
                                }
                                val label = cleanNote.ifEmpty { if (manualCredit) "Added manually" else cat }
                                val id = s.nextManualId--
                                val at = (inSpan.maxOfOrNull { it.time } ?: start.time) + 1L
                                s.manualTxs = s.manualTxs + Tx(id = id, time = at, amount = if (manualCredit) p else -p, account = start.account, note = label, category = cat, source = "manual_calc")
                                manualAmtText = ""
                                manualNote = ""
                                manualCat = "Auto"
                            }
                        }
                    }
                }
            }

            ChipRow(listOf("7 days", "30 days", "Till now"), s.span) { s.span = it }
            if (multiAccount) ChipRow(listOf("This account", "All accounts"), s.scope) { s.scope = it }
        }

        if (summary.categories.isNotEmpty()) {
            item {
                val series = summary.categories.map { it.category to it.amount }
                val totalSpend = summary.deducted.coerceAtLeast(1L)
                val top = summary.categories.first().amount.coerceAtLeast(1L)
                val most = summary.categories.first()
                val least = summary.categories.last()
                Puff(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), padding = PaddingValues(16.dp)) {
                    Column {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            T("Where it went (by category)", 16, bold = true)
                            if (s.catFilter != "All") T("Show all", 12, Modifier.clickable { s.catFilter = "All" }, color = t.accent, bold = true)
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(t.ink.copy(0.05f)).padding(10.dp, 8.dp)) {
                                T("Sabse jyada", 11, color = t.dim)
                                T("${most.category}: ${money(most.amount)}", 13, bold = true, lines = 1)
                            }
                            if (summary.categories.size >= 2) {
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(t.ink.copy(0.05f)).padding(10.dp, 8.dp)) {
                                    T("Sabse kam", 11, color = t.dim)
                                    T("${least.category}: ${money(least.amount)}", 13, bold = true, lines = 1)
                                }
                            }
                        }
                        Donut(series, money(summary.deducted))
                        summary.categories.forEach { slice ->
                            val pct = (slice.amount * 100f / totalSpend).toInt().coerceIn(0, 100)
                            val picked = s.catFilter == slice.category
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (picked) t.ink.copy(0.08f) else Color.Transparent)
                                    .clickable { s.catFilter = if (picked) "All" else slice.category }
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Sticker(slice.category, 28.dp)
                                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                        T(slice.category, 14, bold = true, lines = 1)
                                        T("${slice.count} ${if (slice.count == 1) "payment" else "payments"} • $pct%", 11, color = t.dim)
                                    }
                                    T(money(slice.amount), 14, bold = true)
                                }
                                Box(Modifier.fillMaxWidth().padding(top = 5.dp).height(7.dp).clip(RoundedCornerShape(7.dp)).background(t.ink.copy(0.08f))) {
                                    Box(Modifier.fillMaxWidth((slice.amount.toFloat() / top).coerceIn(0.04f, 1f)).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(catColor(slice.category)))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (inSpan.isNotEmpty()) {
            item {
                val filterChips = buildList {
                    add("All")
                    if (summary.addedCount > 0) add("Credits (+)")
                    addAll(summary.categories.map { it.category })
                }
                if (filterChips.size > 1) ChipRow(filterChips, if (s.catFilter in filterChips) s.catFilter else "All") { s.catFilter = it }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp, start = 4.dp, end = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    T("Detailed history (${visibleSteps.size})", 15, color = t.onBg, bold = true)
                    T("Tap Remove to test without it", 11, color = t.onBg.copy(0.75f))
                }
            }
        }

        items(visibleSteps, key = { it.tx.id }) { step ->
            val x = step.tx
            val isManual = x.id < 0
            val cat = trailCategory(x)
            val title = x.note.ifEmpty { app.who(x.party).ifEmpty { if (x.amount > 0) "Money received" else "Payment" } }
            val partyDetail = app.who(x.party).takeIf { x.party.isNotEmpty() && it != title }
            val meta = listOfNotNull(
                if (x.amount < 0) cat else "Income / Credit",
                if (isManual) "Typed manually" else fmt("d MMM yyyy, h:mm a", x.time),
                if (x.account.isEmpty()) "Cash" else "••${x.account}",
                "not counted".takeIf { x.skip }
            ).joinToString(" • ")

            Puff(
                Modifier.fillMaxWidth().padding(bottom = 10.dp).alpha(if (step.excluded) 0.48f else 1f),
                onClick = if (isManual) null else { { app.edit(x) } },
                padding = PaddingValues(12.dp, 11.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Sticker(if (x.amount > 0 && x.category.isEmpty()) "Income" else cat, 40.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            T(title, 15, bold = true, lines = 1)
                            if (partyDetail != null) T(partyDetail, 12, color = t.dim, lines = 1)
                            T(meta, 11, color = t.dim, lines = 2)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            T((if (x.amount > 0) "+" else "−") + money(x.amount), 16, color = if (x.amount > 0) green else t.ink, bold = true)
                            Spacer(Modifier.height(6.dp))
                            Puff(
                                color = if (step.excluded) t.mint else t.bg,
                                radius = 99.dp,
                                onClick = {
                                    if (isManual) s.manualTxs = s.manualTxs.filterNot { it.id == x.id }
                                    else s.excluded = if (step.excluded) s.excluded - x.id else s.excluded + x.id
                                },
                                padding = PaddingValues(10.dp, 4.dp)
                            ) {
                                T(if (isManual) "Delete" else if (step.excluded) "Restore" else "Remove", 11, color = if (step.excluded) onColor(t.mint) else t.accent, bold = true)
                            }
                        }
                    }
                    if (!step.excluded) {
                        val trailInfo = buildString {
                            append("After this: net ${signedMoney(step.runningNet)}")
                            if (trackBalance) append("  •  balance ${money(step.runningLeft)}")
                        }
                        T(trailInfo, 11, Modifier.padding(top = 6.dp, start = 52.dp), color = t.dim)
                    } else {
                        T("Excluded from total & graph", 11, Modifier.padding(top = 6.dp, start = 52.dp), color = t.accent, bold = true)
                    }
                }
            }
        }

        if (visibleSteps.isEmpty()) item { Puff(Modifier.fillMaxWidth()) { T("Nothing after this yet.") } }
        item { Spacer(Modifier.height(110.dp)) }
    }
}
