package com.sambhavjain.kharcha

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private data class TourSlide(
    val sticker: String,
    val tag: String,
    val title: String,
    val desc: String,
    val tip: String,
    val demoLine: String
)

private val tourSlides = listOf(
    TourSlide(
        "Income",
        "1 / 6 • Auto Tracking",
        "SMS + Apps bina double entry ke",
        "Bank SMS, PhonePe, Paytm, GPay, BHIM aur Telegram alerts ko automatically padhta hai. Agar SMS aur Notification dono aayein to merge ho kar ek hi entry banti hai.",
        "Settings → Read PhonePe, Paytm, GPay & Telegram alerts On karein.",
        "Bank SMS + PhonePe ✓ Merged (No duplicate)"
    ),
    TourSlide(
        "Search",
        "2 / 6 • Date & Live Hisab",
        "₹40 se ₹10,000 → ₹700 tak poora hisab",
        "Insights → Date & Hisab mein kisi bhi tarikh se tarikh ya Deposit (jaise ₹10,000) ka hisab dekhein: Opening + Aaye − Rent − Kharch = Bank Balance aur gayab paise ka exact time.",
        "Kisi payment par tap → 'See what happened after this' dabayein.",
        "₹40 + ₹10,000 − ₹8,152 − ₹1,188 = ₹700 ✓"
    ),
    TourSlide(
        "Bill",
        "3 / 6 • Budget & Savings Plan",
        "Roz kitna kharch safe hai, pehle se jaanein",
        "Insights → Save & Bills mein target savings aur din set karein — Gullak roz ka safe spend batata hai. Movie ya Rent ka alag paisa mile to '+ Add extra' ya 'Separate money' use karein.",
        "Home screen par Gullak Widget laga kar bina app khole Safe/day dekhein.",
        "Safe/day: ₹111  •  Left today: ₹71  •  Save: ₹30/day"
    ),
    TourSlide(
        "Loan",
        "4 / 6 • Udhaar & Fixed Bills",
        "Dost hisab aur sirf ₹600+ monthly bills",
        "Udhaar / Dost hisab mein '+ Add Udhaar' se diya/liya likhein aur 1-tap settle karein. Recurring bills mein ab ₹20 chai repeat nahi hogi — sirf ₹600+ fixed-date Rent/EMI/Recharge dikhenge.",
        "Insights → Save & Bills → Udhaar / Recurring bills.",
        "Aunty Rent: ₹8,152 (1–5 tarikh) • Chai ₹20 ignored ✓"
    ),
    TourSlide(
        "Recharge",
        "5 / 6 • 0% Battery Pay Alert",
        "PhonePe / GPay kholte hi kharch yaad dilaye",
        "Jab aap koi UPI ya banking app kholein, turant ek notification dikhta hai ki aaj kitna kharch hua aur aaj kitna safe bacha hai — bina kisi background polling ya battery drain ke.",
        "Settings → Pay alert on opening UPI / Bank app On karein.",
        "Aaj ₹120 kharch · Safe limit ₹150/day (Bal ₹700)"
    ),
    TourSlide(
        "Shopping",
        "6 / 6 • Fresh History & 1-Year Restore",
        "Purana kachra delete karein, wapas nahi aayega",
        "Settings mein fixed date ya 30/90 din se purani history permanently delete kar sakte hain (normal sync se wapas nahi aayegi). Chahein to alag button se 1 saal ka SMS wapas bhi la sakte hain.",
        "JSON Backup se poora data (tx + rules + names) phone badalne par restore hota hai.",
        "Before 1 Dec deleted ✓  •  1-Yr Restore button safe"
    )
)

/** ऐप पहली बार खुलने पर (या Settings से) हर फीचर को एनीमेशन के साथ समझाने वाला गाइड */
@Composable
fun FeatureTour(close: () -> Unit) {
    val t = LocalTheme.current
    var page by remember { mutableIntStateOf(0) }
    val slide = tourSlides[page]

    val inf = rememberInfiniteTransition(label = "tour")
    val pulse by inf.animateFloat(0.94f, 1.08f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse")
    val progressAnim by animateFloatAsState((page + 1f) / tourSlides.size, spring(stiffness = 260f), label = "prog")
    val cardPop = remember(page) { Animatable(0.86f) }
    LaunchedEffect(page) { cardPop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 320f)) }

    Column(
        Modifier.fillMaxSize().background(t.bg).padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            T("Gullak Guide", 20, color = t.onBg, bold = true)
            T("Skip", 14, Modifier.clickable(onClick = close).padding(8.dp), color = t.accent, bold = true)
        }

        // ऊपर Animated Progress Bar
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(7.dp).clip(RoundedCornerShape(7.dp)).background(t.onBg.copy(0.12f))) {
            Box(Modifier.fillMaxWidth(progressAnim).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(t.hero))
        }

        AnimatedContent(
            targetState = slide,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                (slideInHorizontally { it / 3 } + fadeIn(tween(260))) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut(tween(180)))
            },
            label = "slide"
        ) { s ->
            Column(
                Modifier.fillMaxSize().scale(cardPop.value),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Animated Hero Visual Badge
                Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().scale(pulse)) {
                        drawCircle(t.mint.copy(0.28f), size.minDimension / 2)
                        drawCircle(t.hero.copy(0.4f), size.minDimension / 2 - 8.dp.toPx(), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                    }
                    Puff(color = t.card, radius = 99.dp, padding = PaddingValues(18.dp)) {
                        Sticker(if (s.sticker == "Search") "Study" else s.sticker, 52.dp)
                    }
                }

                Spacer(Modifier.height(18.dp))
                Puff(color = t.butter, radius = 99.dp, padding = PaddingValues(14.dp, 5.dp)) {
                    T(s.tag, 12, color = onColor(t.butter), bold = true)
                }
                T(s.title, 22, Modifier.padding(top = 12.dp), color = t.onBg, bold = true, center = true)
                T(s.desc, 14, Modifier.padding(top = 10.dp), color = t.onBg.copy(0.85f), center = true)

                Spacer(Modifier.height(16.dp))
                Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(14.dp, 12.dp)) {
                    Column {
                        T(s.demoLine, 13, color = t.accent, bold = true)
                        T(s.tip, 12, Modifier.padding(top = 4.dp), color = t.dim)
                    }
                }
            }
        }

        Column {
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.Center, Alignment.CenterVertically) {
                tourSlides.indices.forEach { i ->
                    val w by animateDpAsState(if (i == page) 24.dp else 8.dp, label = "dot")
                    Box(
                        Modifier.padding(horizontal = 3.dp).size(w, 8.dp).clip(CircleShape)
                            .background(if (i == page) t.hero else t.onBg.copy(0.22f))
                            .clickable { page = i }
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                if (page > 0) Cta("Back", t.card, Modifier.weight(1f)) { page-- }
                Cta(
                    if (page == tourSlides.lastIndex) "Start using Gullak" else "Next →",
                    t.hero,
                    Modifier.weight(1.4f)
                ) {
                    if (page == tourSlides.lastIndex) close() else page++
                }
            }
        }
    }
}
