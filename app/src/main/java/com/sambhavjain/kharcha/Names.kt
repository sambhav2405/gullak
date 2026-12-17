package com.sambhavjain.kharcha

import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

const val PHONEPE = "com.phonepe.app"

/** scan के बाद: नाम दिखाओ, फिर payment app खोलो. पैसा वही app भेजती है, Kharcha नहीं। */
@Composable
fun PayDialog(raw: String, payee: Payee, known: String?, close: () -> Unit) {
    val t = LocalTheme.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var name by remember { mutableStateOf(known ?: payee.name) }
    fun open(pkg: String?) {
        if (name.isNotBlank()) Thread { Store.get(context).setName(payee.upi, name, mccCategory(payee.mcc)) }.start()
        // QR का link जैसा है वैसा ही भेजो, वरना दुकान वाली पहचान टूट जाती है
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(raw.trim()))
        val sent = pkg != null && runCatching { context.startActivity(Intent(view).setPackage(pkg)) }.isSuccess
        if (!sent) runCatching { context.startActivity(Intent.createChooser(view, "Pay with")) }
            .onFailure { Toast.makeText(context, "No UPI app found", Toast.LENGTH_LONG).show() }
        close()
    }
    Dialog(close) {
        Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
            Column {
                T("Pay to", 13, color = t.dim)
                Field(name, { name = it }, "Name this shop or person")
                T(payee.upi, 13, color = t.dim)
                mccCategory(payee.mcc).ifEmpty { null }?.let { T("Shop type: $it", 13, color = t.dim) }
                Cta("Pay with PhonePe", modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) { open(PHONEPE) }
                Cta("Another UPI app", t.butter, Modifier.fillMaxWidth().padding(top = 10.dp)) { open(null) }
                Cta("Copy UPI ID", t.mint, Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("UPI ID", payee.upi))
                    if (name.isNotBlank()) Thread { Store.get(context).setName(payee.upi, name, mccCategory(payee.mcc)) }.start()
                    Toast.makeText(context, "Copied. Paste it in your UPI app.", Toast.LENGTH_LONG).show()
                    close()
                }
            }
        }
    }
}

/** statement मिलाने का नतीजा */
@Composable
fun ReportPopup(r: Store.Report, add: (List<Entry>) -> Unit, close: () -> Unit) {
    val t = LocalTheme.current
    fun sum(l: List<Entry>) = "${money(-l.filter { it.amount < 0 }.sumOf { it.amount })} spent"
    Dialog(close) {
        Puff(Modifier.fillMaxWidth(), color = t.card, padding = PaddingValues(20.dp)) {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                T("Statement checked", 20, bold = true)
                T("${r.total} payments in the file\n${r.matched} already in Gullak\n${r.named} UPI IDs got a name\n${r.sorted} payments sorted into categories", 14, Modifier.padding(top = 8.dp), color = t.dim)
                if (r.missed.isEmpty() && r.older.isEmpty()) T("All payments in this statement are already in Gullak.", 15, Modifier.padding(top = 12.dp), bold = true)
                else if (r.missed.isEmpty()) {
                    if (r.hasSms) T("Nothing is missing since your first bank SMS.", 15, Modifier.padding(top = 12.dp), bold = true)
                    else {
                        T("${r.older.size} payments ready to merge (${sum(r.older)})", 15, Modifier.padding(top = 12.dp), bold = true)
                        r.older.sortedByDescending { it.time }.take(6).forEach { T("${fmt("d MMM", it.time)}  ${money(it.amount)}  ${it.name}", 13, color = t.dim, lines = 1) }
                    }
                } else {
                    T("${r.missed.size} missing since your first bank SMS (${sum(r.missed)})", 15, Modifier.padding(top = 12.dp), bold = true)
                    r.missed.sortedByDescending { it.time }.take(6).forEach { T("${fmt("d MMM", it.time)}  ${money(it.amount)}  ${it.name}", 13, color = t.dim, lines = 1) }
                    Cta("Add these ${r.missed.size}", modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { add(r.missed) }
                }
                if (r.older.isNotEmpty()) {
                    if (r.hasSms) T("${r.older.size} older than your first bank SMS (${sum(r.older)})", 14, Modifier.padding(top = 14.dp))
                    val all = r.older + r.missed
                    val label = if (r.missed.isNotEmpty()) "Add all ${all.size} payments" else if (!r.hasSms) "Add ${r.older.size} payments" else "Add old history too"
                    Cta(label, t.butter, Modifier.fillMaxWidth().padding(top = 8.dp)) { add(all) }
                }
                Cta("Done", t.mint, Modifier.fillMaxWidth().padding(top = 10.dp), close)
            }
        }
    }
}

object Statement {
    /**
     * PDF, screenshot (OCR) या text file -> text, सब phone पर ही.
     * Android 15+ में PDF का असली text मिलता है; पुराने phone या scan की हुई PDF में page को तस्वीर बनाकर पढ़ते हैं।
     */
    fun read(c: Context, uri: Uri, password: String): String {
        val mime = c.contentResolver.getType(uri).orEmpty()
        return when {
            mime.startsWith("image/") -> ocr(c, listOf(loadBitmap(c, uri)))
            mime.startsWith("text/") -> requireNotNull(c.contentResolver.openInputStream(uri)) { "Cannot open this file" }.use { String(it.readBytes()) }
            else -> readPdf(c, uri, password)
        }
    }

    private fun readPdf(c: Context, uri: Uri, password: String): String {
        requireNotNull(c.contentResolver.openFileDescriptor(uri, "r")) { "Cannot open this file" }.use { file ->
            if (password.isNotEmpty()) require(Build.VERSION.SDK_INT >= 35) { "Password-protected PDFs need Android 15 or newer. Open it in a PDF app, take screenshots and share them to Gullak." }
            val renderer = if (password.isEmpty()) PdfRenderer(file) else PdfRenderer(file, LoadParams.Builder().setPassword(password).build())
            renderer.use { r ->
                if (Build.VERSION.SDK_INT >= 35) {
                    val text = (0 until r.pageCount).joinToString("\n") { i -> r.openPage(i).use { page -> page.textContents.joinToString("\n") { it.text } } }
                    if (text.count { it.isDigit() } > 20) return text
                }
                // पुराने Android या scan की हुई PDF: page -> तस्वीर -> OCR
                val pages = (0 until minOf(r.pageCount, 12)).map { i ->
                    r.openPage(i).use { page ->
                        val scale = 1800f / page.width
                        val bmp = Bitmap.createBitmap(1800, (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
                return ocr(c, pages)
            }
        }
    }

    private fun loadBitmap(c: Context, uri: Uri): Bitmap {
        val src = ImageDecoder.createSource(c.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = maxOf(info.size.width, info.size.height)
            if (big > 3000) dec.setTargetSampleSize((big / 3000) + 1)
        }
    }

    /** ML Kit का on-device text recognition. internet नहीं चाहिए, फ़ोटो बाहर नहीं जाती। */
    private fun ocr(c: Context, bitmaps: List<Bitmap>): String {
        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = bitmaps.joinToString("\n") { bmp ->
                Tasks.await(rec.process(InputImage.fromBitmap(bmp, 0))).textBlocks
                    .flatMap { it.lines }.joinToString("\n") { it.text }
            }
            require(text.isNotBlank()) { "Could not read any text from this image" }
            return text
        } finally { rec.close() }
    }
}

/**
 * PhonePe, Google Pay, Paytm, BHIM, Amazon Pay, CRED, WhatsApp, Telegram आदि के payment notifications पढ़ता है.
 * यदि SMS पहले से है तो सिर्फ़ नाम सीखता है; SMS न आए (जैसे Telegram alert / wallet) तो सुरक्षित entry जोड़ता है (बिना दोहरी एंट्री के)।
 */
class PayListener : NotificationListenerService() {
    /** payment, bank और UPI apps */
    private val payApps = setOf(
        PHONEPE,
        "com.google.android.apps.nbu.paisa.user",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "in.amazon.mShop.android.shopping",
        "com.dreamplug.androidapp",
        "money.super.payments",
        "com.fampay.in",
        "indwin.c3.shareapp",
        "com.naviapp",
        "com.upi.axispay",
        "com.freecharge.android",
        "com.mobikwik_new",
        "com.myairtelapp",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        // बैंक apps
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus",
        "com.sbi.upi",
        "com.csam.icici.bank.imobile",
        "com.snapwork.hdfc",
        "com.hdfcbank.payzapp",
        "com.bob.bobworld",
        "com.bankofbaroda.mconnect",
        "com.msf.kbank.mobile",
        "com.axis.mobile",
        "com.pnbone.mobile",
        "com.canarabank.mobility",
        "com.unionbank.ecommerce.mobile.android",
        "com.fino.paymentsbank",
        "com.idfcfirstbank.optimus",
        "com.indusind.indie",
        "in.amazonpay"
    )

    /** SMS apps: बैंक का SMS notification से भी पढ़ लो, अगर SMS receiver तक न पहुँचा हो (RCS, dual SIM, बैटरी बचत) */
    private val smsApps = setOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.miui.mms",
        "com.oneplus.mms",
        "com.coloros.mms",
        "com.vivo.message",
        "com.truecaller",
        "com.microsoft.android.smsorganizer"
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        // बैठे हुए notifications भी देख लो (service देर से जगी हो तो)
        runCatching { activeNotifications }.getOrNull()?.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // system ने बंद किया हो तो वापस जोड़ने की कोशिश
        if (Build.VERSION.SDK_INT >= 24) runCatching { requestRebind(android.content.ComponentName(this, PayListener::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        val isSms = pkg in smsApps
        if (pkg !in payApps && !isSms) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 && !isSms) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString().trim() }.orEmpty()
        val parts = (listOf(
            title,
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        ) + lines).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (parts.isEmpty()) return
        val time = sbn.postTime
        Thread {
            val store = Store.get(this)
            val added = if (isSms) {
                // SMS app: title = भेजने वाला, बाकी = संदेश
                val body = parts.filter { it != title }.joinToString("\n")
                store.take(title.ifEmpty { "SMS" }, body, time)
            } else store.takeNotification(pkg, parts.joinToString("\n"), time)
            if (added != null) Alerts.announce(this, added)
        }.start()
    }
}

/** खर्च की photo या app का screenshot -> (category, note). सब phone पर, photo रखी नहीं जाती */
object PhotoGuess {
    private val rules = listOf(
        "Chai" to listOf("tea", "coffee", "chai", "cup", "mug", "drink", "beverage", "juice", "milk", "lassi", "smoothie", "cocktail", "espresso", "latte", "cappuccino"),
        "Nashta" to listOf("snack", "samosa", "fast food", "junk food", "sandwich", "burger", "chips", "french fries", "bread", "pastry", "cookie", "biscuit", "popcorn", "noodle"),
        "Food" to listOf("dish", "food", "meal", "cuisine", "curry", "rice", "pizza", "dessert", "sweet", "bakery", "restaurant", "plate", "tableware", "lunch", "dinner", "breakfast", "thali", "recipe"),
        "Sabzi" to listOf("vegetable", "fruit", "produce", "tomato", "onion", "potato", "banana", "apple"),
        "Travel" to listOf("taxi", "car", "vehicle", "rickshaw", "bus", "train", "motorcycle", "scooter", "metro", "airplane", "road", "traffic", "bicycle"),
        "Sehat" to listOf("medicine", "pill", "tablet", "pharmacy", "syringe"),
        "Shopping" to listOf("clothing", "shoe", "footwear", "bag", "dress", "fashion", "jeans"),
    )

    /** ML Kit के labels से category. ऊपर वाली पहले जीतती है; कुछ पक्का न हो तो null */
    fun categoryFromLabels(labels: List<String>): Pair<String, String>? {
        val low = labels.map { it.lowercase() }
        for ((cat, words) in rules) {
            val hit = low.firstOrNull { l -> words.any { w -> l == w || l.contains(w) } } ?: continue
            return cat to (if (cat == "Chai" && hit.contains("coffee")) "coffee" else cat.lowercase())
        }
        return null
    }

    /** screenshot / बिल / board पर लिखे नाम (Uber, Zomato, "Chai"...) से category */
    fun categoryFromText(text: String): Pair<String, String>? {
        val cat = nameCategory(text)
        return if (cat.isEmpty()) null else cat to cat.lowercase()
    }

    /** काम background thread में, नतीजा main thread पर */
    fun guess(c: Context, bmp: Bitmap, readText: Boolean, done: (Pair<String, String>?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            val result = runCatching {
                val image = InputImage.fromBitmap(bmp, 0)
                val fromText = runCatching {
                    val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    try { categoryFromText(Tasks.await(rec.process(image)).text) } finally { rec.close() }
                }.getOrNull()
                fromText ?: if (readText) null else {
                    val labeler = com.google.mlkit.vision.label.ImageLabeling.getClient(
                        com.google.mlkit.vision.label.defaults.ImageLabelerOptions.Builder().setConfidenceThreshold(0.45f).build())
                    try { categoryFromLabels(Tasks.await(labeler.process(image)).map { it.text }) } finally { labeler.close() }
                }
            }.getOrNull()
            main.post { done(result) }
        }.start()
    }
}
