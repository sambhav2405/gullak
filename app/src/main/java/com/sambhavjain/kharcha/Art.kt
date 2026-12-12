package com.sambhavjain.kharcha

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private class Part(d: String, val color: Long, val stroke: Float = 0f) {
    val path = PathParser().parsePathString(d).toPath()
}

private val white = 0xFFFFFFFF
private val stickers: Map<String, Pair<Long, List<Part>>> = mapOf(
    "Chai" to (0xFFFFB26B to listOf(Part("M13 19h18v9a9 9 0 0 1 -18 0z", white), Part("M31 21h2a5 5 0 0 1 0 10h-3", white, 3f),
        Part("M17 8c-3 3 3 4 0 7M25 8c-3 3 3 4 0 7", 0xFF7A3D12, 2.6f), Part("M15 22h14", 0xFFA65A24, 4f))),
    "Nashta" to (0xFFFFD23F to listOf(Part("M8 23h28c0 8-6 13-14 13S8 31 8 23z", white), Part("M10 19a7 7 0 1 0 14 0a7 7 0 1 0 -14 0z", 0xFFD9822B),
        Part("M20 18a8 8 0 1 0 16 0a8 8 0 1 0 -16 0z", 0xFFF0A63C))),
    "Sabzi" to (0xFF67D98B to listOf(Part("M11 33C9 17 21 9 35 10c1 15-9 27-24 23z", white), Part("M11 34c5-9 11-14 19-19", 0xFF1D8A48, 3f))),
    "Travel" to (0xFF6CB8FF to listOf(Part("M8 29V17c0-4 3-7 8-7h9c7 0 11 7 11 15v4z", white), Part("M14 15h8v7h-9zM25 15c4 0 6 3 7 7h-7z", 0xFF2B6FB3),
        Part("M10.5 31a4.5 4.5 0 1 0 9 0a4.5 4.5 0 1 0 -9 0zM25.5 31a4.5 4.5 0 1 0 9 0a4.5 4.5 0 1 0 -9 0z", 0xFF1C2B3A))),
    "Bill" to (0xFFB79BFF to listOf(Part("M25 6L11 25h9l-2 14 15-21h-9z", white))),
    "Shopping" to (0xFFFF8FB8 to listOf(Part("M10 16h24l-2 21H12z", white), Part("M16 20v-6a6 6 0 0 1 12 0v6", 0xFFA8285C, 3f))),
    "Sehat" to (0xFFFF8A80 to listOf(Part("M18 10h8v8h8v8h-8v8h-8v-8h-8v-8h8z", white))),
    "Income" to (0xFF35D6A6 to listOf(Part("M7 13h30v20H7z", white), Part("M16 23a6 6 0 1 0 12 0a6 6 0 1 0 -12 0z", 0xFF148A68))),
    "Food" to (0xFFFF9F43 to listOf(Part("M9 24a13 13 0 1 0 26 0a13 13 0 1 0 -26 0z", white), Part("M16 24a6 6 0 1 0 12 0a6 6 0 1 0 -12 0z", 0xFFE0701C))),
    "Canteen" to (0xFFF4A259 to listOf(Part("M9 20c0-8 26-8 26 0zM9 29h26c0 8-26 8-26 0z", white), Part("M8 24.5h28", 0xFF8A4B14, 4f))),
    "Grocery" to (0xFF8BC34A to listOf(Part("M9 19h26l-4 17H13z", white), Part("M15 19l5-10M29 19l-5-10", white, 3f))),
    "Petrol" to (0xFF546E7A to listOf(Part("M11 9h16v28H11z", white), Part("M14 13h10v8H14z", 0xFF546E7A), Part("M27 18h4v12a3 3 0 0 0 6 0V16l-5-5", white, 3f))),
    "Recharge" to (0xFF4DB6FF to listOf(Part("M14 8h16v28H14z", white), Part("M19 31h6", 0xFF1565A0, 3f), Part("M23 12l-6 10h5l-1 8 6-11h-5z", 0xFF1565A0))),
    "Study" to (0xFF7986CB to listOf(Part("M8 12c6-3 10-2 14 1c4-3 8-4 14-1v21c-6-3-10-2-14 1c-4-3-8-4-14-1z", white), Part("M22 14v19", 0xFF3F51B5, 2.4f))),
    "Fun" to (0xFFE573C7 to listOf(Part("M8 14h28v6a3 3 0 0 0 0 6v6H8v-6a3 3 0 0 0 0-6z", white), Part("M19 18v10l9-5z", 0xFFB0247F))),
    "Family" to (0xFFFF7A7A to listOf(Part("M22 36C6 26 8 11 16 11c3 0 5 2 6 4c1-2 3-4 6-4c8 0 10 15-6 25z", white))),
    "Refund" to (0xFF42A5F5 to listOf(Part("M13 20a10 10 0 1 1 1 10", white, 4f), Part("M9 13v10h10", white, 4f))),
    "Loan" to (0xFF26A69A to listOf(Part("M9 17h23M26 11l6 6-6 6M35 29H12M18 23l-6 6 6 6", white, 4f))),
    "Friends" to (0xFFFFB74D to listOf(Part("M11 17a5 5 0 1 0 10 0a5 5 0 1 0 -10 0zM24 17a5 5 0 1 0 10 0a5 5 0 1 0 -10 0zM7 35c0-13 18-13 18 0zM22 35c0-3-1-6-2-8c6-6 17-3 17 8z", white))),
    "Gym" to (0xFF90A4AE to listOf(Part("M10 15v14M15 12v20M29 12v20M34 15v14M15 22h14", white, 4f))),
    "Gift" to (0xFFBA68C8 to listOf(Part("M9 18h26v6H9zM11 24h22v13H11z", white), Part("M22 18v19M22 18c-10-2-8-12 0-4c8-8 10 2 0 4", 0xFF7B1FA2, 2.6f))),
    "Home" to (0xFFA1887F to listOf(Part("M8 21L22 9l14 12h-4v15H12V21z", white), Part("M19 26h6v10h-6z", 0xFF6D4C41))),
    "Pet" to (0xFFBCAAA4 to listOf(Part("M14 30c0-6 4-9 8-9s8 3 8 9c0 5-5 4-8 4s-8 1-8-4zM9 19a3.500 4 0 1 0 7 0a3.500 4 0 1 0 -7 0zM28 19a3.500 4 0 1 0 7 0a3.500 4 0 1 0 -7 0zM15.500 12a3 3.500 0 1 0 6 0a3 3.500 0 1 0 -6 0zM22.500 12a3 3.500 0 1 0 6 0a3 3.500 0 1 0 -6 0z", white))),
    "Star" to (0xFFFFC107 to listOf(Part("M22 8l4 9 10 1-7.500 7 2 10-8.500-5-8.500 5 2-10-7.500-7 10-1z", white))),
    "Tag" to (0xFF4DB6AC to listOf(Part("M9 9h13l14 14-13 13L9 22z", white), Part("M13 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", 0xFF00796B))),
    "Other" to (0xFFB9B2C9 to listOf(Part("M9 22a4 4 0 1 0 8 0a4 4 0 1 0 -8 0zM18 22a4 4 0 1 0 8 0a4 4 0 1 0 -8 0zM27 22a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", white))),
)
private val extra = listOf(0xFF4DD0E1, 0xFFCE93D8, 0xFF9CCC65, 0xFFFF8A65, 0xFF8C9EFF, 0xFFF06292)

/** नई category के नाम से icon अपने-आप */
private val hints = listOf(
    "gym|fitness|sport|cricket" to "Gym", "gift|birthday|shaadi|donat" to "Gift", "rent|room|hostel|ghar|home" to "Home", "pet|dog|cat food" to "Pet",
    "food|khana|hotel|restaurant|pizza|zomato|swiggy" to "Food", "chai|tea|coffee|juice|drink" to "Chai", "petrol|diesel|fuel|bike|car" to "Petrol",
    "train|bus|cab|uber|ola|trip|ride" to "Travel", "book|course|class|college|school|exam|fees|stationery" to "Study", "movie|game|fun|party|netflix" to "Fun",
    "doctor|medicine|health|hospital|dawai" to "Sehat", "mobile|phone|internet|wifi|data" to "Recharge", "cloth|shop|amazon|flipkart|shoe" to "Shopping",
    "mom|dad|papa|mummy|bhai|family" to "Family", "milk|grocery|ration|kirana" to "Grocery", "bill|emi|electric|water|gas" to "Bill",
).map { Regex("\\b(?:${it.first})", RegexOption.IGNORE_CASE) to it.second }

private fun iconKey(name: String): String = when {
    name in stickers -> name
    name.isEmpty() -> "Other"
    else -> hints.firstOrNull { it.first.containsMatchIn(name) }?.second ?: if (Math.floorMod(name.hashCode(), 2) == 0) "Star" else "Tag"
}

fun catColor(name: String): Color {
    val key = iconKey(name)
    // keyword से न मिले तो हर नाम का अपना रंग
    return Color(if (key == "Star" || key == "Tag") extra[Math.floorMod(name.hashCode() / 2, extra.size)] else stickers.getValue(key).first)
}

@Composable
fun Sticker(category: String, size: Dp = 44.dp) {
    val parts = stickers.getValue(iconKey(category)).second
    Canvas(Modifier.size(size)) {
        val s = this.size.width / 44f
        scale(s, s, androidx.compose.ui.geometry.Offset.Zero) {
            drawRoundRect(catColor(category), size = androidx.compose.ui.geometry.Size(44f, 44f), cornerRadius = CornerRadius(15f))
            parts.forEach {
                if (it.stroke > 0) drawPath(it.path, Color(it.color), style = Stroke(it.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                else drawPath(it.path, Color(it.color))
            }
        }
    }
}

private val icons = mapOf(
    "home" to "M4 11l8-7 8 7v9h-5v-6H9v6H4z",
    "list" to "M9 7h11M9 12h11M9 17h11M4 7h.1M4 12h.1M4 17h.1",
    "cash" to "M3 8a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2-2zM9.4 12a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0z",
    "stats" to "M6 20v-8M12 20V4M18 20v-5",
    "rules" to "M13 3L5 13h6l-1 8 9-11h-6z",
    "plus" to "M12 5v14M5 12h14",
    "find" to "M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0zM16 16l4 4",
    "gear" to "M4 7h9M19 7h1M4 17h1M11 17h9M13 7a3 3 0 1 0 6 0a3 3 0 1 0 -6 0zM5 17a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z",
    "back" to "M15 5l-7 7 7 7",
    "eye" to "M2.5 12C5 7.5 8 5.5 12 5.5s7 2 9.5 6.5c-2.5 4.5-5.5 6.5-9.5 6.5S5 16.500 2.500 12zM9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z",
)
private val iconPaths = icons.mapValues { PathParser().parsePathString(it.value).toPath() }

@Composable
fun Ico(name: String, color: Color, size: Dp = 23.dp) {
    Canvas(Modifier.size(size)) {
        val s = this.size.width / 24f
        scale(s, s, androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(iconPaths.getValue(name), color, style = Stroke(2.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
