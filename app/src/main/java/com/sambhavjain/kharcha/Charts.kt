package com.sambhavjain.kharcha

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.sqrt

/** label से रकम (paise, धनात्मक) */
typealias Series = List<Pair<String, Long>>

private fun Modifier.says(data: Series) = semantics { contentDescription = data.joinToString { "${it.first} ${money(it.second)}" } }

@Composable
private fun Labels(data: Series, color: Color) = Row(Modifier.fillMaxWidth()) {
    data.forEach { T(it.first, 11, Modifier.weight(1f), color = color, center = true, lines = 1) }
}

/** category के हिसाब से मिठाई जैसी गोलियाँ: क्षेत्रफल = खर्च, आपस में सटी हुई और बीच में */
@Composable
fun Bubbles(data: Series, onPick: (String) -> Unit) {
    val shown = data.sortedByDescending { it.second }.take(7)
    if (shown.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val top = max(1L, shown.first().second)
        // बहुत छोटी गोली भी पढ़ी जा सके
        val circles = packCircles(shown.map { 100f * max(0.36f, sqrt(it.second.toFloat() / top)) }, 5f)
        val left = circles.minOf { it.x - it.r }
        val up = circles.minOf { it.y - it.r }
        val wide = circles.maxOf { it.x + it.r } - left
        val tall = circles.maxOf { it.y + it.r } - up
        val k = minOf(maxWidth.value / wide, 300f / tall)
        val inset = (maxWidth.value - wide * k) / 2
        Box(Modifier.fillMaxWidth().height((tall * k).dp + 8.dp)) {
            shown.zip(circles).forEach { (item, c) ->
                val (name, v) = item
                val size = 2 * c.r * k
                Puff(Modifier.offset((inset + (c.x - c.r - left) * k).dp, ((c.y - c.r - up) * k).dp).size(size.dp),
                    color = catColor(name), radius = 200.dp, onClick = { onPick(name) }, padding = PaddingValues(2.dp)) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (size >= 62) {
                            T(name, if (size < 80) 10 else 12, color = onColor(catColor(name)), lines = 1)
                            T(money(v), (size / 7).toInt().coerceIn(11, 22), color = onColor(catColor(name)), bold = true, lines = 1)
                        } else Sticker(name, (size * 0.62f).dp)
                    }
                }
            }
        }
    }
}

/** 3D मीनार */
@Composable
fun Towers(data: Series) {
    val t = LocalTheme.current
    Column(Modifier.says(data)) {
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val top = max(1L, data.maxOfOrNull { it.second } ?: 1L)
            val slot = size.width / max(1, data.size)
            val side = minOf(8.dp.toPx(), slot * 0.2f)
            val w = slot * 0.62f
            data.forEachIndexed { i, (_, v) ->
                val h = 6.dp.toPx() + v.toFloat() / top * (size.height - 20.dp.toPx())
                val x = i * slot + slot * 0.1f
                val y = size.height - h
                val main = if (i == data.lastIndex) t.hero else t.butter
                drawRect(main, Offset(x, y), Size(w, h))
                drawPath(Path().apply { moveTo(x + w, y); lineTo(x + w + side, y - side); lineTo(x + w + side, size.height - side); lineTo(x + w, size.height); close() }, main)
                drawPath(Path().apply { moveTo(x + w, y); lineTo(x + w + side, y - side); lineTo(x + w + side, size.height - side); lineTo(x + w, size.height); close() }, Color.Black.copy(0.28f))
                val lid = Path().apply { moveTo(x, y); lineTo(x + side, y - side); lineTo(x + w + side, y - side); lineTo(x + w, y); close() }
                drawPath(lid, main); drawPath(lid, Color.White.copy(0.4f))
            }
        }
        Labels(data, t.dim)
    }
}

/** मुलायम लकीर */
@Composable
fun Wave(data: Series) {
    val t = LocalTheme.current
    Column(Modifier.says(data)) {
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            if (data.isEmpty()) return@Canvas
            val top = max(1L, data.maxOf { it.second })
            val slot = size.width / data.size
            val pad = 10.dp.toPx()
            val pts = data.mapIndexed { i, p -> Offset(slot * (i + 0.5f), size.height - pad - p.second.toFloat() / top * (size.height - 2 * pad)) }
            val line = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) { val mid = (pts[i - 1].x + pts[i].x) / 2; cubicTo(mid, pts[i - 1].y, mid, pts[i].y, pts[i].x, pts[i].y) }
            }
            val fill = Path().apply { addPath(line); lineTo(pts.last().x, size.height); lineTo(pts[0].x, size.height); close() }
            drawPath(fill, Brush.verticalGradient(listOf(t.accent.copy(0.55f), Color.Transparent)))
            drawPath(line, t.accent, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(t.card, 7.dp.toPx(), pts.last()); drawCircle(t.accent, 7.dp.toPx(), pts.last(), style = Stroke(3.dp.toPx()))
        }
        Labels(data, t.dim)
    }
}

/** गोल सिरों वाले खंभे */
@Composable
fun Pills(data: Series) {
    val t = LocalTheme.current
    val top = max(1L, data.maxOfOrNull { it.second } ?: 1L)
    Column(Modifier.says(data)) {
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val slot = size.width / max(1, data.size)
            val w = slot * 0.7f
            data.forEachIndexed { i, (_, v) ->
                val h = maxOf(w.coerceAtMost(size.height), v.toFloat() / top * size.height)
                val color = if (i == data.lastIndex) t.ink else if (v > top * 2 / 3) t.hero else if (v > top / 3) t.butter else t.mint
                drawRoundRect(color, Offset(i * slot + slot * 0.15f, size.height - h), Size(w, h), CornerRadius(w / 2))
            }
        }
        Labels(data, t.dim)
    }
}

@Composable
fun Donut(data: Series, total: String) {
    val t = LocalTheme.current
    Box(Modifier.fillMaxWidth().height(210.dp).says(data), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(196.dp)) {
            val sum = max(1L, data.sumOf { it.second }).toFloat()
            var at = -90f
            data.forEach { (n, v) ->
                val sweep = v / sum * 360f
                drawArc(catColor(n), at, (sweep - 2f).coerceAtLeast(1f), false, Offset(20.dp.toPx(), 20.dp.toPx()), Size(size.width - 40.dp.toPx(), size.height - 40.dp.toPx()), style = Stroke(40.dp.toPx()))
                at += sweep
            }
        }
        T(total, 24, color = t.ink, heavy = true)
    }
}

/** महीने के हर दिन का खर्च, घड़ी की तरह */
@Composable
fun MonthClock(days: List<Long>, today: Int, total: String) {
    val t = LocalTheme.current
    Box(Modifier.fillMaxWidth().height(280.dp).says(days.mapIndexed { i, v -> "${i + 1}" to v }.filter { it.second > 0 }), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(270.dp)) {
            val top = max(1L, days.maxOrNull() ?: 1L)
            val inner = size.width * 0.31f
            val room = size.width / 2 - inner
            val w = 9.dp.toPx()
            days.forEachIndexed { i, v ->
                val h = if (v > 0) (v.toFloat() / top * room).coerceAtLeast(w) else w / 2
                val color = when { v == 0L -> t.ink.copy(0.14f); i == today -> t.ink; v > top * 2 / 3 -> t.hero; v > top / 3 -> t.butter; else -> t.mint }
                rotate(i * 360f / days.size) { drawRoundRect(color, Offset(center.x - w / 2, center.y - inner - h), Size(w, h), CornerRadius(w / 2)) }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T("Spent this month", 13, color = t.dim)
            T(total, 30, bold = true)
        }
    }
}

/** रंगीन नक्शा: बड़ा डिब्बा = बड़ा खर्च */
@Composable
fun Treemap(data: Series, onPick: (String) -> Unit) {
    fun split(items: Series): Pair<Series, Series> {
        val half = items.sumOf { it.second } / 2
        var run = 0L
        var n = 0
        while (n < items.size - 1 && run + items[n].second / 2 <= half) { run += items[n].second; n++ }
        n = n.coerceAtLeast(1)
        return items.take(n) to items.drop(n)
    }
    @Composable
    fun Node(items: Series, horizontal: Boolean, m: Modifier) {
        if (items.size == 1) {
            val (name, v) = items[0]
            Puff(m.padding(3.dp), color = catColor(name), radius = 8.dp, onClick = { onPick(name) }, padding = PaddingValues(6.dp)) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    T(name, 12, color = onColor(catColor(name)), bold = true, lines = 1)
                    T(money(v), 15, color = onColor(catColor(name)), heavy = true, lines = 1)
                }
            }
            return
        }
        val (a, b) = split(items)
        val wa = max(1L, a.sumOf { it.second }).toFloat()
        val wb = max(1L, b.sumOf { it.second }).toFloat()
        // बहुत पतले डिब्बे न बनें
        val fa = (wa / (wa + wb)).coerceIn(0.3f, 0.7f)
        if (horizontal) Row(m) { Node(a, false, Modifier.weight(fa).fillMaxHeight()); Node(b, false, Modifier.weight(1 - fa).fillMaxHeight()) }
        else Column(m) { Node(a, true, Modifier.weight(fa).fillMaxWidth()); Node(b, true, Modifier.weight(1 - fa).fillMaxWidth()) }
    }
    if (data.isNotEmpty()) Node(data.take(6), true, Modifier.fillMaxWidth().height(250.dp))
}
