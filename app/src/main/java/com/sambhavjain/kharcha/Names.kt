package com.sambhavjain.kharcha

import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
    /** PDF के अंदर का text, phone पर ही. Android 15 से पहले यह सुविधा नहीं है। */
    fun read(c: Context, uri: Uri, password: String): String {
        require(Build.VERSION.SDK_INT >= 35) { "Needs Android 15 or newer" }
        requireNotNull(c.contentResolver.openFileDescriptor(uri, "r")) { "Cannot open this file" }.use { file ->
            val renderer = if (password.isEmpty()) PdfRenderer(file) else PdfRenderer(file, LoadParams.Builder().setPassword(password).build())
            renderer.use { r ->
                return (0 until r.pageCount).joinToString("\n") { i -> r.openPage(i).use { page -> page.textContents.joinToString("\n") { it.text } } }
            }
        }
    }
}

/**
 * PhonePe, Google Pay, Paytm, BHIM, Amazon Pay, CRED, WhatsApp, Telegram आदि के payment notifications पढ़ता है.
 * यदि SMS पहले से है तो सिर्फ़ नाम सीखता है; SMS न आए (जैसे Telegram alert / wallet) तो सुरक्षित entry जोड़ता है (बिना दोहरी एंट्री के)।
 */
class PayListener : NotificationListenerService() {
    private val apps = setOf(
        PHONEPE,
        "com.google.android.apps.nbu.paisa.user",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "in.amazon.mShop.android.shopping",
        "com.dreamplug.androidapp",
        "money.super.payments",
        "com.whatsapp",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "com.fampay.in",
        "indwin.c3.shareapp",
        "com.naviapp",
        "com.sbi.lotusintouch",
        "com.csam.icici.bank.imobile",
        "com.snapwork.hdfc",
        "com.bob.bobworld"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in apps) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = sbn.notification.extras
        val parts = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
        ).map { it.toString().trim() }.filter { it.isNotEmpty() }.distinct()
        if (parts.isEmpty()) return
        val combined = parts.joinToString("\n")
        val time = sbn.postTime
        Thread {
            val store = Store.get(this)
            val added = store.takeNotification(sbn.packageName, combined, time)
            if (added != null) Alerts.announce(this, added)
        }.start()
    }
}
