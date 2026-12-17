package com.sambhavjain.kharcha

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

@Composable
private fun CatGrid(cats: List<String>, chosen: String, pick: (String) -> Unit) {
    val t = LocalTheme.current
    cats.chunked(4).forEach { row ->
        Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            row.forEach { c ->
                Puff(Modifier.weight(1f), color = if (c == chosen) t.butter else t.card, radius = 18.dp, onClick = { pick(c) }, padding = PaddingValues(vertical = 10.dp, horizontal = 2.dp)) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Sticker(c, 34.dp)
                        T(c, 12, Modifier.padding(top = 5.dp), color = if (c == chosen) onColor(t.butter) else t.ink, lines = 1)
                    }
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * एक ही खिड़की में सब: category या शब्द पर एक tap = note, category, नाम सब save.
 * सबसे ज़्यादा इस्तेमाल वाली category आगे; बाकी और नई category "Other" के अंदर।
 */
@Composable
fun AddSheet(
    x: Tx, history: List<Tx>, cats: List<String>, payee: String,
    save: (note: String, category: String, payeeName: String) -> Unit,
    addCategory: (String) -> Unit, delete: (() -> Unit)?, skip: ((Boolean) -> Unit)? = null,
    after: (() -> Unit)? = null, addExtra: (() -> Unit)? = null
) {
    val t = LocalTheme.current
    var note by remember(x.id) { mutableStateOf(x.note) }
    var editedNote by remember(x.id) { mutableStateOf(false) }
    var name by remember(x.id) { mutableStateOf(payee) }
    var others by remember(x.id) { mutableStateOf(false) }
    var naming by remember(x.id) { mutableStateOf(false) }
    var newCat by remember(x.id) { mutableStateOf("") }
    var confirm by remember(x.id) { mutableStateOf(false) }
    val words = remember(note, editedNote, history) {
        val q = if (editedNote) note else ""
        suggest(q, x.party, history, if (q.isBlank()) 12 else 30).map { it.replaceFirstChar(Char::uppercase) }
    }
    val order = remember(history, cats) { ranked(cats.filter { it != "Other" }, history) }
    val top = if (x.amount > 0) listOf("Refund", "Loan", "Income") else order.filter { it != "Income" && it != "Refund" && it != "Loan" }.take(6) + "Loan"
    val rest = order.filter { it !in top && (x.amount > 0 || (it != "Income" && it != "Refund")) } + "Other"

    fun finish(text: String, category: String? = null) {
        val clean = text.trim()
        val (guess, n) = readNote(clean, cats, history)
        val cat = category ?: guess.ifEmpty { x.category.ifEmpty { "Other" } }
        val finalNote = if (category != null && !editedNote && x.category.isNotEmpty() && !category.equals(x.category, true) && clean.equals(x.note, true)) {
            category.lowercase()
        } else n.ifEmpty { cat }
        save(finalNote, cat, name.trim())
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(t.bg)
            .verticalScroll(rememberScrollState()).padding(18.dp, 10.dp, 18.dp, 18.dp)
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(RoundedCornerShape(4.dp)).background(t.onBg.copy(0.25f)))
        Row(Modifier.padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                T(if (x.amount < 0) "Paid" else "Received", 13, color = t.onBg.copy(0.7f))
                T(money(x.amount), 32, color = t.onBg, bold = true, lines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                if (x.party.isNotEmpty()) T(name.ifEmpty { x.party }, 13, color = t.onBg, bold = true, lines = 1)
                T(listOfNotNull(if (x.account.isEmpty()) "Cash" else "••${x.account}", whenText(x.time)).joinToString("  "), 12, color = t.onBg.copy(0.7f))
            }
        }
        val hasSkip = skip != null && x.amount < 0
        val hasExtra = addExtra != null && x.amount > 0
        if (after != null || hasSkip || hasExtra) {
            BtnRow(Modifier.padding(bottom = 10.dp)) {
                if (after != null) Cta("Live Hisab After", t.butter, Modifier.weight(1f).fillMaxHeight(), after)
                if (hasExtra) Cta("+ Extra Budget", t.mint, Modifier.weight(1f).fillMaxHeight(), addExtra!!)
                if (hasSkip) Cta(
                    if (x.skip) "Count in Budget" else "Separate Money",
                    t.mint,
                    Modifier.weight(1f).fillMaxHeight()
                ) { skip!!(!x.skip) }
            }
        }
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var reading by remember(x.id) { mutableStateOf(false) }
        fun applyGuess(g: Pair<String, String>?) {
            reading = false
            if (g == null) android.widget.Toast.makeText(ctx, "Could not tell what this is. Pick a category.", android.widget.Toast.LENGTH_LONG).show()
            else { android.widget.Toast.makeText(ctx, "Saved as ${g.first}", android.widget.Toast.LENGTH_SHORT).show(); finish(g.second, g.first) }
        }
        val camera = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicturePreview()) { bmp ->
            if (bmp != null) { reading = true; PhotoGuess.guess(ctx, bmp, false, ::applyGuess) }
        }
        val shot = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                reading = true
                runCatching {
                    val bmp = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)) { dec, info, _ ->
                        dec.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                        val big = maxOf(info.size.width, info.size.height)
                        if (big > 2000) dec.setTargetSampleSize(big / 2000 + 1)
                    }
                    PhotoGuess.guess(ctx, bmp, true, ::applyGuess)
                }.onFailure { applyGuess(null) }
            }
        }
        if (x.amount < 0) BtnRow(Modifier.padding(bottom = 10.dp)) {
            Cta(if (reading) "Reading…" else "Photo of it", t.butter, Modifier.weight(1f).fillMaxHeight()) { if (!reading) runCatching { camera.launch(null) } }
            Cta("App screenshot", t.card, Modifier.weight(1f).fillMaxHeight()) { if (!reading) shot.launch("image/*") }
        }
        Field(note, { note = it; editedNote = true }, "Add a note (optional)")
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            words.forEach { w -> Chip(w, w.equals(note, true)) { finish(w) } }
        }
        T("Tap a category to save", 12, Modifier.padding(top = 6.dp, bottom = 8.dp), color = t.onBg.copy(0.7f))
        CatGrid(top + "More", if (others) "More" else x.category) { if (it == "More") others = !others else finish(note, it) }
        AnimatedVisibility(others) {
            Column {
                CatGrid(rest, x.category) { finish(note, it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Sticker(newCat.trim().replaceFirstChar(Char::uppercase), 46.dp)
                    Spacer(Modifier.width(10.dp))
                    Field(newCat, { newCat = it.take(18) }, "Or type a new category", modifier = Modifier.weight(1f))
                }
                if (newCat.isNotBlank()) Cta("Create and save", modifier = Modifier.fillMaxWidth()) {
                    val typed = newCat.trim().replaceFirstChar(Char::uppercase)
                    val existing = cats.firstOrNull { it.equals(typed, true) }
                    if (existing == null) addCategory(typed)
                    finish(note, existing ?: typed)
                }
            }
        }
        if (naming) {
            Field(name, { name = it }, "Save ${x.party} as…")
            Cta("Save", modifier = Modifier.fillMaxWidth()) { finish(note, x.category.ifEmpty { null }) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) {
            if (x.party.isNotEmpty()) T(if (naming) "Close" else "Name this UPI", 13, Modifier.clickable { naming = !naming }.padding(vertical = 8.dp), color = t.onBg, bold = true)
            else Spacer(Modifier.width(1.dp))
            if (delete != null) T(if (confirm) "Tap again to delete" else "Delete", 13, Modifier.clickable { if (confirm) delete() else confirm = true }.padding(vertical = 8.dp), color = t.onBg.copy(0.7f))
        }
    }
}
