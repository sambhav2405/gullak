package com.sambhavjain.kharcha

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** card की बनावट */
enum class Look { CLAY, CHUNKY, BRUTAL, KEY, GLOSS }
/** घर का मुख्य chart */
enum class Viz { BUBBLES, TOWERS, TREEMAP, CLOCK }

data class Theme(
    val id: String, val title: String, val line: String, val look: Look, val viz: Viz,
    val bg: Color, val ink: Color, val dim: Color, val card: Color, val onBg: Color = ink,
    val hero: Color, val onHero: Color, val mint: Color, val butter: Color, val accent: Color,
    val nav: Color, val onNav: Color, val navOn: Color, val onNavOn: Color,
    val radius: Dp = 28.dp, val dark: Boolean = false, val dial: Boolean = false, val font: FontFamily = FontFamily.SansSerif,
)

private fun c(v: Long) = Color(0xFF000000 or v)

val themes = listOf(
    Theme("mithai", "Mithai", "Soft clay, floating bar", Look.CLAY, Viz.BUBBLES,
        bg = c(0xFFF0E2), ink = c(0x452640), dim = c(0x8D6680), card = c(0xFFF8F0), hero = c(0xFF7D68), onHero = Color.White,
        mint = c(0x8FE0C4), butter = c(0xFFD56B), accent = c(0xE8533C), nav = c(0x452640), onNav = c(0xD9BFD3), navOn = c(0xFF7D68), onNavOn = Color.White),
    Theme("toffee", "Toffee", "3D buttons and dial menu", Look.CHUNKY, Viz.TOWERS,
        bg = c(0xFFDFE6), ink = c(0x4A1030), dim = c(0x97496B), card = Color.White, hero = c(0xFF4F6D), onHero = Color.White,
        mint = c(0x35D6A6), butter = c(0xFFC53D), accent = c(0xFF2F55), nav = Color.White, onNav = c(0x4A1030), navOn = c(0xFFDFE6), onNavOn = c(0xFF2F55), radius = 20.dp, dial = true),
    Theme("dhamaka", "Dhamaka", "Neo-brutal with a spend map", Look.BRUTAL, Viz.TREEMAP,
        bg = c(0x2F47FF), ink = c(0x0C0C14), dim = c(0x40405A), card = c(0xFFFDF4), onBg = Color.White, hero = c(0xFFE03D), onHero = c(0x0C0C14),
        mint = c(0x4DF0A4), butter = c(0xFF8FD8), accent = c(0xFF5436), nav = c(0xFFE03D), onNav = c(0x0C0C14), navOn = c(0x0C0C14), onNavOn = c(0xFFE03D), radius = 12.dp),
    Theme("raat", "Raat", "True black, saves battery", Look.KEY, Viz.CLOCK,
        bg = Color.Black, ink = Color.White, dim = c(0xA39DB5), card = c(0x15121D), hero = c(0xFF6A5C), onHero = c(0x240300),
        mint = c(0x4FF0B0), butter = c(0xFFD23F), accent = c(0xFF6A5C), nav = c(0x15121D), onNav = c(0xA39DB5), navOn = Color.White, onNavOn = Color.Black, radius = 24.dp, dark = true),
    Theme("pudina", "Pudina", "Fresh mint and glossy bubbles", Look.GLOSS, Viz.BUBBLES,
        bg = c(0xDDF7EA), ink = c(0x0F3B2E), dim = c(0x4E7D6C), card = c(0xF6FFFA), hero = c(0x12A877), onHero = Color.White,
        mint = c(0xB9F27C), butter = c(0xFFE27A), accent = c(0x0C8C62), nav = c(0x0F3B2E), onNav = c(0xBFE5D5), navOn = c(0xB9F27C), onNavOn = c(0x0F3B2E)),
    Theme("samundar", "Samundar", "Deep ocean blue", Look.GLOSS, Viz.CLOCK,
        bg = c(0x061A33), ink = c(0xEAF6FF), dim = c(0x8FB4D4), card = c(0x0D2A4C), hero = c(0x1FB6FF), onHero = c(0x00213A),
        mint = c(0x3EE6C4), butter = c(0xFFB35C), accent = c(0x4FD1FF), nav = c(0x0D2A4C), onNav = c(0x8FB4D4), navOn = c(0x4FD1FF), onNavOn = c(0x00213A), dark = true),
    Theme("angoor", "Angoor", "Purple 3D with lime", Look.CHUNKY, Viz.TOWERS,
        bg = c(0xEDE4FF), ink = c(0x26104F), dim = c(0x6B539B), card = Color.White, hero = c(0x7C3AED), onHero = Color.White,
        mint = c(0xC8F53C), butter = c(0xFFB224), accent = c(0x7C3AED), nav = Color.White, onNav = c(0x26104F), navOn = c(0xEDE4FF), onNavOn = c(0x7C3AED), radius = 22.dp, dial = true),
)

val LocalTheme = staticCompositionLocalOf { themes[0] }

fun savedTheme(c: Context): Theme = c.getSharedPreferences("p", 0).getString("theme", "mithai").let { id -> themes.firstOrNull { it.id == id } ?: themes[0] }
fun saveTheme(c: Context, t: Theme) = c.getSharedPreferences("p", 0).edit().putString("theme", t.id).apply()

private fun Color.shade(f: Float) = Color.Black.copy(alpha = f).compositeOver(this)

/** theme के हिसाब से उभरा हुआ डिब्बा; दबाने पर सच में दबता है */
@Composable
fun Puff(
    modifier: Modifier = Modifier, color: Color = LocalTheme.current.card, radius: Dp = LocalTheme.current.radius,
    onClick: (() -> Unit)? = null, padding: PaddingValues = PaddingValues(16.dp), content: @Composable BoxScope.() -> Unit
) {
    val t = LocalTheme.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(radius)
    val edge = if (t.look == Look.CHUNKY) 6.dp else if (t.look == Look.KEY) 5.dp else 0.dp
    val drop = if (pressed) 3.dp else 0.dp
    var m = modifier
    if (t.look == Look.CLAY || t.look == Look.GLOSS) {
        if (pressed) m = m.scale(0.96f)
        m = m.shadow(10.dp, shape, ambientColor = color.shade(0.5f), spotColor = color.shade(0.55f))
    }
    if (t.look == Look.BRUTAL) m = m.padding(end = 5.dp, bottom = 5.dp).offset(drop, drop).drawBehind {
        val s = (5.dp - drop).toPx()
        drawRoundRect(t.ink, Offset(s, s), size, CornerRadius(radius.toPx()))
    }
    if (edge > 0.dp) {
        val under = if (t.look == Look.KEY && color == t.card) Color(0xFF2A2438) else color.shade(0.3f)
        m = m.padding(bottom = edge).offset(y = drop).drawBehind {
            drawRoundRect(under, Offset(0f, (edge - drop).toPx()), size, CornerRadius(radius.toPx()))
        }
    }
    m = m.clip(shape).background(color)
    if (t.look == Look.CLAY) m = m.background(Brush.verticalGradient(0f to Color.White.copy(0.5f), 0.22f to Color.Transparent, 0.78f to Color.Transparent, 1f to Color.Black.copy(0.1f)))
    if (t.look == Look.GLOSS) m = m.background(Brush.verticalGradient(0f to Color.White.copy(if (t.dark) 0.14f else 0.55f), 0.5f to Color.Transparent))
    if (t.look == Look.BRUTAL) m = m.border(BorderStroke(3.dp, t.ink), shape)
    if (onClick != null) m = m.clickable(source, null, onClick = onClick)
    Box(m.padding(padding), content = content)
}

/** रंग के ऊपर पढ़ा जा सके ऐसा text रंग */
fun onColor(c: Color): Color = if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue > 0.6f) Color(0xFF241026) else Color.White

@Composable
fun T(
    text: String, size: Int = 14, modifier: Modifier = Modifier, color: Color = Color.Unspecified, bold: Boolean = false,
    heavy: Boolean = false, lines: Int = Int.MAX_VALUE, center: Boolean = false
) {
    val t = LocalTheme.current
    Text(
        text, modifier, color = if (color == Color.Unspecified) t.ink else color, fontSize = size.sp, lineHeight = (size * 1.3f).sp, fontFamily = t.font,
        fontWeight = if (heavy) FontWeight.Bold else if (bold) FontWeight.SemiBold else FontWeight.Normal, maxLines = lines,
        textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else null,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
    )
}

@Composable
fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTheme.current
    Puff(modifier.defaultMinSize(minHeight = 36.dp), color = if (on) t.ink else t.card, radius = 99.dp, onClick = onClick, padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
        T(text, 13, Modifier.align(Alignment.Center), color = if (on) t.card else t.ink, bold = on, lines = 1, center = true)
    }
}

@Composable
fun Cta(text: String, color: Color = LocalTheme.current.hero, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTheme.current
    val ink = when (color) {
        t.hero -> t.onHero
        t.card -> t.ink
        else -> onColor(color)
    }
    Puff(modifier.defaultMinSize(minHeight = 48.dp), color = color, onClick = onClick, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        T(text, 14, Modifier.align(Alignment.Center), color = ink, bold = true, lines = 2, center = true)
    }
}

/** बगल-बगल के बटन हमेशा बराबर ऊँचाई और एक जैसी दूरी में */
@Composable
fun BtnRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}
