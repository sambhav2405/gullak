package com.sambhavjain.kharcha

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

/** App की private storage में SQLite. कुछ भी phone से बाहर नहीं जाता। */
class Store private constructor(c: Context) : SQLiteOpenHelper(c, "kharcha.db", null, 9) {
    private val appContext = c.applicationContext
    private val prefs = appContext.getSharedPreferences("p", 0)
    companion object {
        @Volatile private var inst: Store? = null
        fun get(c: Context) = inst ?: synchronized(this) { inst ?: Store(c.applicationContext).also { inst = it } }
        /** बदलते ही UI दोबारा पढ़ता है */
        val version = mutableIntStateOf(0)
        val builtIn = listOf("Food", "Nashta", "Chai", "Canteen", "Sabzi", "Grocery", "Travel", "Petrol", "Bill", "Recharge", "Shopping", "Sehat", "Study", "Fun", "Family", "Friends", "Loan", "Refund", "Income", "Other")
        /** bulk scan के बीच हर row पर UI को न जगाओ */
        @Volatile private var quiet = false
    }

    // पढ़ने वाले लिखने वाले का इंतज़ार न करें (वरना screen अटकती है)
    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }

    private fun changed() {
        if (!quiet) Handler(Looper.getMainLooper()).post {
            version.intValue++
            runCatching { KharchaWidget.updateAll(appContext) }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE tx(id INTEGER PRIMARY KEY, time INTEGER, amount INTEGER, account TEXT, party TEXT, ref TEXT, balance INTEGER, note TEXT, category TEXT, source TEXT, dedup TEXT UNIQUE, skip INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE rule(id INTEGER PRIMARY KEY, amount INTEGER, party TEXT, account TEXT, note TEXT, category TEXT)")
        db.execSQL("CREATE TABLE cat(name TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE gone(dedup TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE payee(upi TEXT PRIMARY KEY, name TEXT, category TEXT)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        // पुरानी table पहले (v2 से) बनी हो या अभी, column एक बार जुड़े
        // "dost" पहले गलती से Nashta में जाता था
        if (old < 5) db.execSQL("UPDATE tx SET category='Friends' WHERE category='Nashta' AND lower(note) LIKE '%dost%'")
        if (old in 2..3) db.execSQL("ALTER TABLE payee ADD COLUMN category TEXT")
        if (old < 3) db.execSQL("CREATE TABLE IF NOT EXISTS gone(dedup TEXT PRIMARY KEY)")
        if (old < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS payee(upi TEXT PRIMARY KEY, name TEXT, category TEXT)")
            for (table in listOf("tx", "rule")) db.execSQL("UPDATE $table SET category='Income' WHERE category='कमाई'")
            db.execSQL("UPDATE tx SET note='Missed payment' WHERE note='छूटा हुआ'")
            db.execSQL("UPDATE tx SET note='Cash received' WHERE note='cash मिला'")
        }
        if (old < 8) db.execSQL("ALTER TABLE tx ADD COLUMN skip INTEGER DEFAULT 0")
        if (old < 7) {
            db.execSQL("UPDATE tx SET category='Loan' WHERE category='Udhaar'")
            db.execSQL("UPDATE rule SET category='Loan' WHERE category='Udhaar'")
        }
        // पहले दुकान का नाम note में भर जाता था; वह अब सिर्फ़ शीर्षक में दिखता है
        if (old in 2..5) db.execSQL("UPDATE tx SET note='' WHERE note!='' AND (lower(note)=lower(party) OR source='statement' OR EXISTS(SELECT 1 FROM payee p WHERE lower(p.upi)=lower(tx.party) AND lower(p.name)=lower(tx.note)))")
        if (old < 9) prefs.edit().remove("synced").apply()
    }

    /** keys छोटे अक्षरों में */
    fun names(): Map<String, String> = readableDatabase.rawQuery("SELECT upi,name FROM payee", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0).lowercase(), c.getString(1)) }
    }
    private fun payeeCategory(party: String): String = readableDatabase.rawQuery("SELECT category FROM payee WHERE lower(upi)=lower(?)", arrayOf(party))
        .use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }

    fun setName(upi: String, name: String, category: String = "") {
        if (upi.isEmpty()) return
        val keep = category.ifEmpty { payeeCategory(upi) }
        writableDatabase.delete("payee", "lower(upi)=lower(?)", arrayOf(upi))
        if (name.isNotBlank() && !name.trim().equals(upi, true))
            writableDatabase.insert("payee", null, ContentValues().apply { put("upi", upi); put("name", name.trim()); put("category", keep) })
        changed()
    }

    /** payment app की notification से नाम. SMS अभी न आया हो तो थोड़ी देर याद रखो। */
    @Synchronized fun learn(amount: Long, name: String, time: Long) {
        val tx = matchAlert(query("WHERE amount=? AND time BETWEEN ? AND ?", "$amount", "${time - 600_000}", "${time + 600_000}"), names(), amount, time)
        if (tx != null) setName(tx.party, name)
        else prefs.edit().putString("alert", "$amount|$time|$name").apply()
    }

    private fun applyWaiting(t: Tx) {
        val (amount, time, name) = prefs.getString("alert", null)?.split('|', limit = 3) ?: return
        if (matchAlert(listOf(t), names(), amount.toLong(), time.toLong()) == null) return
        setName(t.party, name)
        prefs.edit().remove("alert").apply()
    }

    /**
     * जिनकी category खाली या Other है, उन्हें दुकान के नाम (या पहले आपकी चुनी category) से बाँटो.
     * आपकी चुनी हुई category कभी नहीं बदलती।
     */
    @Synchronized fun autoSort(): Int {
        val names = names()
        var sorted = 0
        quiet = true
        try {
            for (t in txs()) {
                if (t.amount >= 0 || t.party.isEmpty() || (t.category.isNotEmpty() && t.category != "Other")) continue
                val name = findName(names, t.party) ?: t.party
                val cat = payeeCategory(t.party).ifEmpty { nameCategory(name) }
                if (cat.isEmpty() || cat == "Other") continue
                update(t.id) { put("category", cat) }
                sorted++
            }
        } finally { quiet = false; if (sorted > 0) changed() }
        return sorted
    }

    /** आपने category चुनी तो इस UPI के अगले payments में वही लगे */
    private fun rememberCategory(party: String, category: String) {
        if (party.isEmpty() || category in listOf("", "Other", "Loan", "Refund")) return
        val name = findName(names(), party) ?: return
        writableDatabase.delete("payee", "lower(upi)=lower(?)", arrayOf(party))
        writableDatabase.insert("payee", null, ContentValues().apply { put("upi", party); put("name", name); put("category", category) })
    }

    class Report(val total: Int, val matched: Int, val named: Int, val missed: List<Entry>, val older: List<Entry>, val sorted: Int, val hasSms: Boolean = true)

    /** statement के UTR को SMS के Ref से मिलाओ: UPI id को नाम दो और छूटे payments बताओ. आपका रखा नाम नहीं बदलता। */
    @Synchronized fun applyStatement(entries: List<Entry>): Report {
        val byRef = entries.associateBy { it.ref to (it.amount >= 0) }
        val known = names().toMutableMap()
        val txs = txs()
        var named = 0
        quiet = true
        try {
            for (t in txs) {
                val sign = t.amount >= 0
                val e = byRef[t.ref to sign] ?: byRef["${t.ref}-REV" to sign] ?: byRef["CRA-${t.ref}" to sign] ?: continue
                val patch = ContentValues()
                if (t.party.isEmpty() && e.name.isNotEmpty()) {
                    patch.put("party", e.name)
                    named++
                } else if (t.source == "statement" && '@' !in t.party && ' ' !in t.party && '@' !in e.name && ' ' in e.name) {
                    patch.put("party", e.name)
                    named++
                } else if (t.party.isNotEmpty() && '@' in t.party && findName(known, t.party) == null &&
                    '@' !in e.name && !t.party.startsWith(e.name, true) && !e.name.startsWith("ATM ", true) && e.name != "UPI Reversal"
                ) {
                    setName(t.party, e.name); known[t.party.lowercase()] = e.name; named++
                }
                val sameAcc = t.account.isEmpty() || e.account.isEmpty() || sameAccount(t.account, e.account)
                if (t.balance == null && e.balance != null && sameAcc) patch.put("balance", e.balance)
                if (e.account.length > t.account.length && (t.account.isEmpty() || sameAccount(t.account, e.account))) patch.put("account", e.account)
                if (patch.size() > 0) writableDatabase.update("tx", patch, "id=?", arrayOf("${t.id}"))
            }
        } finally { quiet = false; changed() }
        val sorted = autoSort()
        val missing = notInApp(entries, txs)
        // पहले SMS से पुरानी entries "छूटी हुई" नहीं, बस पुराना इतिहास हैं
        val smsTxs = txs.filter { it.source == "sms" }
        val since = smsTxs.minOfOrNull { it.time } ?: Long.MAX_VALUE
        return Report(entries.size, entries.size - missing.size, named, missing.filter { it.time >= since }, missing.filter { it.time < since }, sorted, smsTxs.isNotEmpty())
    }

    fun addEntries(entries: List<Entry>): Int {
        val upiByName = names().entries.associate { it.value.lowercase() to it.key }
        val fullAccounts = txs().map { it.account }.filter { it.length >= 4 }.distinct()
        var added = 0
        quiet = true
        try {
            for (e in entries) {
                val acc = if (e.account.length in 1..3) fullAccounts.filter { it.endsWith(e.account) }.singleOrNull() ?: e.account else e.account
                val party = upiByName[e.name.lowercase()] ?: e.name
                val guess = nameCategory(e.name).ifEmpty { "Other" }
                val cat = when {
                    e.amount > 0 && (e.name.contains("refund", true) || e.name.contains("reversal", true)) -> "Refund"
                    e.amount > 0 -> "Income"
                    else -> payeeCategory(party).ifEmpty { guess }
                }
                val t = Tx(time = e.time, amount = e.amount, account = acc, party = party, ref = e.ref,
                    balance = e.balance, category = cat, source = "statement")
                if (add(t, "$acc:${e.amount}:${e.ref}") != null) added++
            }
        } finally { quiet = false; changed() }
        autoSort()
        return added
    }

    /** नई से पुरानी */
    fun txs(): List<Tx> = query("ORDER BY time DESC, id DESC")

    private fun query(tail: String, vararg args: String): List<Tx> = readableDatabase.rawQuery("SELECT id,time,amount,account,party,ref,balance,note,category,source,skip FROM tx $tail", args).use { c ->
        buildList {
            while (c.moveToNext()) add(Tx(c.getLong(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4), c.getString(5),
                if (c.isNull(6)) null else c.getLong(6), c.getString(7), c.getString(8), c.getString(9), c.getInt(10) == 1))
        }
    }
    fun tx(id: Long) = query("WHERE id=?", "$id").firstOrNull()

    private fun update(id: Long, block: ContentValues.() -> Unit) {
        writableDatabase.update("tx", ContentValues().apply(block), "id=?", arrayOf("$id")); changed()
    }

    /** जुड़ा तो Tx, पहले से था तो null. rule अपने-आप लगता है। */
    @Synchronized fun add(t: Tx, dedup: String? = null): Tx? {
        if (dedup != null) {
            if (isGone(dedup)) return null
            val old = query("WHERE dedup=?", dedup).firstOrNull()
                ?: if (t.source == "sms" && t.ref.isNotEmpty()) query("WHERE ref=? AND amount=? AND source='statement'", t.ref, "${t.amount}").firstOrNull() else null
            if (old != null) {
                // statement से पहले जुड़ा था; अब SMS आया तो balance और UPI id भर दो
                if (old.source == "statement" && t.source == "sms") {
                    writableDatabase.update("tx", ContentValues().apply {
                        t.balance?.let { put("balance", it) }; put("party", t.party.ifEmpty { old.party }); put("source", "sms")
                        if (t.account.isNotEmpty() && old.account.length < t.account.length) put("account", t.account)
                    }, "id=?", arrayOf("${old.id}"))
                    if (old.party.isNotEmpty() && t.party.isNotEmpty() && findName(names(), t.party) == null) setName(t.party, old.party)
                    changed()
                }
                return null
            }
            // यदि notification से 10 मिनट के भीतर वही रकम पहले जुड़ चुकी है, तो SMS से merge करो (डबल एंट्री नहीं)
            if (t.source == "sms") {
                val notifMatch = query(
                    "WHERE amount=? AND time BETWEEN ? AND ? AND source='notif' ORDER BY abs(time - ?) ASC LIMIT 1",
                    "${t.amount}", "${t.time - 600_000}", "${t.time + 600_000}", "${t.time}"
                ).firstOrNull()
                if (notifMatch != null) {
                    val mergedParty = if (t.party.isNotEmpty()) t.party else notifMatch.party
                    if (notifMatch.party.isNotEmpty() && t.party.isNotEmpty() && '@' in t.party && findName(names(), t.party) == null) {
                        setName(t.party, notifMatch.party)
                    }
                    writableDatabase.update("tx", ContentValues().apply {
                        put("account", t.account.ifEmpty { notifMatch.account })
                        put("party", mergedParty)
                        put("ref", t.ref.ifEmpty { notifMatch.ref })
                        if (t.balance != null) put("balance", t.balance)
                        put("source", "sms")
                        put("dedup", dedup)
                    }, "id=?", arrayOf("${notifMatch.id}"))
                    changed()
                    return null
                }
            }
        }
        var x = t
        val recent = query("ORDER BY time DESC LIMIT 150")
        val allNames = names()
        if (x.note.isEmpty()) {
            val learned = smartHabitMatch(recent, rules(), allNames, x)
            x = when {
                learned != null -> x.copy(note = learned.first, category = learned.second)
                x.amount > 0 && x.category.isEmpty() -> x.copy(category = "Income")
                else -> x.copy(category = x.category.ifEmpty { payeeCategory(x.party) })
            }
        }
        if (x.amount < 0 && x.party.isNotEmpty() && x.category.isEmpty()) {
            val name = findName(allNames, x.party) ?: x.party
            val cat = nameCategory(name)
            if (cat.isNotEmpty()) x = x.copy(category = cat)
        }
        val id = writableDatabase.insertWithOnConflict("tx", null, ContentValues().apply {
            put("time", x.time); put("amount", x.amount); put("account", x.account); put("party", x.party); put("ref", x.ref)
            put("balance", x.balance); put("note", x.note); put("category", x.category); put("source", x.source); put("dedup", dedup)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        if (id < 0) return null
        applyWaiting(x.copy(id = id))
        changed()
        return x.copy(id = id)
    }

    private fun autoLearnFrom(tx: Tx): Rule? {
        val r = learnHabitRule(query("ORDER BY time DESC LIMIT 200"), rules(), tx) ?: return null
        addRule(r)
        return r
    }

    fun setNote(id: Long, text: String): Tx? {
        val (cat, note) = readNote(text, categories(), txs().filter { it.id != id })
        update(id) { put("note", note); put("category", cat) }
        return tx(id)?.also { autoLearnFrom(it) }
    }
    fun clearTag(id: Long): Tx? {
        update(id) { put("note", ""); put("category", "Other") }
        return tx(id)
    }

    fun edit(id: Long, note: String, category: String) {
        editAndLearn(id, note, category)
    }
    fun editAndLearn(id: Long, note: String, category: String): Rule? {
        update(id) { put("note", note.trim()); put("category", category) }
        val updated = tx(id) ?: return null
        if (updated.amount < 0) rememberCategory(updated.party, category)
        return autoLearnFrom(updated)
    }
    fun setSkip(id: Long, skip: Boolean) = update(id) { put("skip", if (skip) 1 else 0) }
    fun delete(id: Long) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO gone SELECT dedup FROM tx WHERE id=? AND dedup IS NOT NULL", arrayOf(id))
        writableDatabase.delete("tx", "id=?", arrayOf("$id")); changed()
    }
    private fun isGone(dedup: String) = readableDatabase.rawQuery("SELECT 1 FROM gone WHERE dedup=?", arrayOf(dedup)).use { it.moveToFirst() }

    fun rules(): List<Rule> = readableDatabase.rawQuery("SELECT id,amount,party,account,note,category FROM rule ORDER BY id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(Rule(c.getLong(0), if (c.isNull(1)) null else c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5))) }
    }
    fun addRule(r: Rule) {
        writableDatabase.insert("rule", null, ContentValues().apply { put("amount", r.amount); put("party", r.party); put("account", r.account); put("note", r.note); put("category", r.category) })
        // पुराने बिना नाम वाले payments पर भी
        for (t in txs().filter { it.note.isEmpty() }) if (matchRule(listOf(r), t) != null) update(t.id) { put("note", r.note); put("category", r.category) }
        changed()
    }
    fun deleteRule(id: Long) { writableDatabase.delete("rule", "id=?", arrayOf("$id")); changed() }

    fun categories(): List<String> = (builtIn + readableDatabase.rawQuery("SELECT name FROM cat ORDER BY name", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }).distinctBy { it.lowercase() }
    fun addCategory(name: String) {
        val n = name.trim()
        if (n.isEmpty() || categories().any { it.equals(n, true) }) return
        writableDatabase.insert("cat", null, ContentValues().apply { put("name", n) }); changed()
    }

    fun take(sender: String, body: String, time: Long): Tx? {
        val raw = parseSms(sender, body) ?: return null
        val acc = if (raw.account.isNotEmpty()) raw.account
        else query("WHERE source='sms' AND length(account)>=4").map { it.account }.distinct().singleOrNull().orEmpty()
        val s = if (acc == raw.account) raw else raw.copy(account = acc)
        return add(Tx(time = time, amount = s.amount, account = s.account, party = s.party, ref = s.ref, balance = s.balance), dedupKey(s, body))
    }

    /**
     * PhonePe / Paytm / GPay / Telegram / Bank app notification को पढ़ो.
     * अगर 10 मिनट के भीतर वही रकम SMS/Statement से पहले से है, तो सिर्फ़ नाम सीखता है (दोहरी एंट्री नहीं होती)।
     */
    @Synchronized fun takeNotification(pkg: String, rawText: String, time: Long): Tx? {
        parseSms(pkg, rawText)?.let {
            return take(pkg, rawText, time)
        }
        val (amount, who) = parseAppAlert(rawText) ?: return null
        val nearby = query(
            "WHERE amount=? AND time BETWEEN ? AND ? ORDER BY abs(time - ?) ASC",
            "$amount", "${time - 600_000}", "${time + 600_000}", "$time"
        )
        if (nearby.isNotEmpty()) {
            val match = nearby.firstOrNull { it.party.isNotEmpty() && findName(names(), it.party) == null }
            if (match != null && who.isNotBlank() && who != "Money received") setName(match.party, who)
            return null
        }
        val acc = query("WHERE source='sms' AND length(account)>=4").map { it.account }.distinct().singleOrNull().orEmpty()
        val dedup = "n:$amount:${time / 120_000L}"
        val cat = if (amount > 0) "Income" else nameCategory(who)
        return add(Tx(time = time, amount = amount, account = acc, party = who, category = cat, source = "notif"), dedup)
    }

    /** पुराने बिना नाम वाले payments को पहले सीखे हुए habits से, फिर रकम व समय से समझदार अंदाज़ा देता है */
    @Synchronized fun smartGuessUnnamed(sinceTime: Long = 0L): Int {
        val known = names()
        val allRules = rules()
        val allTxs = txs()
        var updated = 0
        quiet = true
        try {
            for (t in allTxs) {
                if (t.time < sinceTime || t.note.isNotEmpty()) continue
                val learned = smartHabitMatch(allTxs, allRules, known, t)
                val (cat, note) = if (learned != null && learned.first.isNotEmpty()) learned.second to learned.first else {
                    val partyLabel = if (t.party.isNotEmpty()) (findName(known, t.party) ?: t.party) else ""
                    guessOldPayment(t.amount, t.time, partyLabel)
                }
                val finalCat = if (t.category.isNotEmpty() && t.category != "Other") t.category else cat
                if (finalCat.isNotEmpty() || note.isNotEmpty()) {
                    writableDatabase.update("tx", ContentValues().apply {
                        put("category", finalCat)
                        if (t.note.isEmpty()) put("note", note)
                    }, "id=?", arrayOf("${t.id}"))
                    updated++
                }
            }
        } finally {
            quiet = false
            if (updated > 0) changed()
        }
        return updated
    }

    data class Scan(val bank: Int, val added: List<Tx>, val latest: Long)

    /** तय तारीख से पहले की पुरानी history हटाओ और `gone` + `smsFloor` में बंद करो ताकि normal sync से वापस न आए */
    @Synchronized fun deleteBefore(cutoffMillis: Long): Int {
        val rows = readableDatabase.rawQuery("SELECT COUNT(*) FROM tx WHERE time < ?", arrayOf("$cutoffMillis")).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        writableDatabase.execSQL("INSERT OR IGNORE INTO gone SELECT dedup FROM tx WHERE time < ? AND dedup IS NOT NULL", arrayOf(cutoffMillis))
        writableDatabase.delete("tx", "time < ?", arrayOf("$cutoffMillis"))
        val prevFloor = prefs.getLong("smsFloor", 0L)
        if (cutoffMillis > prevFloor) prefs.edit().putLong("smsFloor", cutoffMillis).apply()
        if (rows > 0) changed()
        return rows
    }

    /** तय महीनों/दिनों के बाद अपने-आप पुरानी history साफ़ करो */
    fun applyRetention(now: Long = System.currentTimeMillis()): Int {
        val days = prefs.getInt("retentionDays", 0)
        if (days <= 0) return 0
        return deleteBefore(now - days * 86_400_000L)
    }

    /**
     * Inbox पढ़ो. पहली बार या full=true पर पूरा (smsFloor के बाद), वरना पिछले 7 दिन.
     * पहले से delete किया गया या smsFloor से पुराना data normal sync में वापस नहीं आता।
     */
    @Synchronized fun sync(c: Context, full: Boolean = false): Scan {
        applyRetention()
        val p = c.getSharedPreferences("p", 0)
        val last = p.getLong("synced", 0)
        val floor = p.getLong("smsFloor", 0L)
        val now = System.currentTimeMillis()
        val rawSince = if (full || last == 0L) 0L else minOf(last, now - 7 * 86_400_000L)
        val since = maxOf(rawSince, floor)
        return scanSmsSince(c, since, now, last == 0L)
    }

    /** यूज़र खुद चाहे तो पिछले 1 साल (या पूरा) SMS इनबॉक्स फिर से मँगवा सकता है */
    @Synchronized fun restoreSmsRange(c: Context, sinceTime: Long): Scan {
        val now = System.currentTimeMillis()
        prefs.edit().putLong("smsFloor", sinceTime).apply()
        // केवल इनबॉक्स में इस अवधि में मिलने वाले bank SMS के dedup keys को 'gone' से हटाओ
        quiet = true
        try {
            c.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"), "date>=?", arrayOf("$sinceTime"), "date ASC")?.use { q ->
                while (q.moveToNext()) {
                    val from = q.getString(0) ?: continue
                    val body = q.getString(1) ?: continue
                    val parsed = parseSms(from, body) ?: continue
                    val fullAcc = if (parsed.account.isNotEmpty()) parsed
                    else {
                        val single = query("WHERE source='sms' AND length(account)>=4").map { it.account }.distinct().singleOrNull().orEmpty()
                        parsed.copy(account = single)
                    }
                    writableDatabase.delete("gone", "dedup=?", arrayOf(dedupKey(fullAcc, body)))
                    writableDatabase.delete("gone", "dedup=?", arrayOf(dedupKey(parsed, body)))
                }
            }
        } finally { quiet = false }
        return scanSmsSince(c, sinceTime, now, false)
    }

    private fun scanSmsSince(c: Context, since: Long, now: Long, firstRun: Boolean): Scan {
        var bank = 0
        var latest = 0L
        val found = mutableListOf<Tx>()
        quiet = true
        try { c.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"), "date>?",
            arrayOf("$since"), "date ASC")?.use { q ->
            while (q.moveToNext()) {
                val from = q.getString(0) ?: continue
                val body = q.getString(1) ?: continue
                if (parseSms(from, body) == null) continue
                bank++
                latest = q.getLong(2)
                take(from, body, latest)?.let { found += it }
            }
            val smsAccs = query("WHERE source='sms' AND length(account)>=4").map { it.account }.distinct()
            if (smsAccs.size == 1) {
                writableDatabase.execSQL("UPDATE tx SET account=? WHERE source='sms' AND account=''", arrayOf(smsAccs[0]))
            }
        } ?: return Scan(0, emptyList(), 0)
        } finally { quiet = false; if (found.isNotEmpty()) changed() }
        prefs.edit().putLong("synced", now).apply()
        return Scan(bank, if (firstRun) emptyList() else found, latest)
    }

    fun csv(): String {
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        // = + - @ से शुरू होने वाला text spreadsheet में formula न बने
        fun q(s: String) = "\"" + (if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s).replace("\"", "\"\"") + "\""
        fun r(p: Long) = "%.2f".format(Locale.US, p / 100.0)
        return "date,amount,account,party,category,note,balance\n" + txs().joinToString("\n") {
            listOf(f.format(it.time), r(it.amount), q(it.account), q(it.party), q(it.category), q(it.note), it.balance?.let(::r).orEmpty()).joinToString(",")
        }
    }

    data class RestoreReport(val txs: Int, val names: Int, val rules: Int)

    fun exportBackupJson(): String {
        val root = JSONObject().put("version", 1).put("exportedAt", System.currentTimeMillis())
        val txArr = JSONArray()
        readableDatabase.rawQuery("SELECT time,amount,account,party,ref,balance,note,category,source,dedup,skip FROM tx", null).use { c ->
            while (c.moveToNext()) {
                txArr.put(JSONObject().apply {
                    put("time", c.getLong(0))
                    put("amount", c.getLong(1))
                    put("account", c.getString(2))
                    put("party", c.getString(3))
                    put("ref", c.getString(4))
                    if (!c.isNull(5)) put("balance", c.getLong(5))
                    put("note", c.getString(6))
                    put("category", c.getString(7))
                    put("source", c.getString(8))
                    if (!c.isNull(9)) put("dedup", c.getString(9))
                    put("skip", c.getInt(10))
                })
            }
        }
        val ruleArr = JSONArray()
        for (r in rules()) ruleArr.put(JSONObject().apply {
            if (r.amount != null) put("amount", r.amount)
            put("party", r.party); put("account", r.account); put("note", r.note); put("category", r.category)
        })
        val catArr = JSONArray()
        readableDatabase.rawQuery("SELECT name FROM cat", null).use { c -> while (c.moveToNext()) catArr.put(c.getString(0)) }
        val payeeArr = JSONArray()
        readableDatabase.rawQuery("SELECT upi,name,category FROM payee", null).use { c ->
            while (c.moveToNext()) payeeArr.put(JSONObject().put("upi", c.getString(0)).put("name", c.getString(1)).put("category", c.getString(2) ?: ""))
        }
        val goneArr = JSONArray()
        readableDatabase.rawQuery("SELECT dedup FROM gone", null).use { c -> while (c.moveToNext()) goneArr.put(c.getString(0)) }
        val prefObj = JSONObject().apply {
            put("limits", prefs.getString("limits", ""))
            put("budget", prefs.getLong("budget", 0))
            put("alerts", prefs.getString("alerts", "80,100"))
            put("weekLimit", prefs.getLong("weekLimit", 0))
            put("weekly", prefs.getBoolean("weekly", true))
            put("reminder", prefs.getBoolean("reminder", true))
            put("theme", prefs.getString("theme", "mithai"))
            put("hidden", prefs.getBoolean("hidden", false))
            put("trackFrom", prefs.getLong("trackFrom", 0L))
            put("saveTarget", prefs.getLong("saveTarget", 0L))
            put("saveDays", prefs.getInt("saveDays", 0))
            put("savePool", prefs.getLong("savePool", 0L))
            put("payGuard", prefs.getBoolean("payGuard", true))
            put("smsFloor", prefs.getLong("smsFloor", 0L))
            put("retentionDays", prefs.getInt("retentionDays", 0))
        }
        return root.put("tx", txArr).put("rule", ruleArr).put("cat", catArr).put("payee", payeeArr).put("gone", goneArr).put("prefs", prefObj).toString()
    }

    @Synchronized fun importBackupJson(raw: String): RestoreReport {
        val root = JSONObject(raw)
        var txsAdded = 0
        var namesAdded = 0
        var rulesAdded = 0
        val db = writableDatabase
        quiet = true
        db.beginTransaction()
        try {
            root.optJSONArray("cat")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i).trim()
                    if (name.isNotEmpty()) db.insertWithOnConflict("cat", null, ContentValues().apply { put("name", name) }, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            root.optJSONArray("payee")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val upi = o.optString("upi")
                    val name = o.optString("name")
                    if (upi.isNotEmpty() && name.isNotEmpty()) {
                        val row = db.insertWithOnConflict("payee", null, ContentValues().apply {
                            put("upi", upi); put("name", name); put("category", o.optString("category", ""))
                        }, SQLiteDatabase.CONFLICT_IGNORE)
                        if (row >= 0) namesAdded++
                    }
                }
            }
            root.optJSONArray("gone")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val d = arr.optString(i)
                    if (d.isNotEmpty()) db.insertWithOnConflict("gone", null, ContentValues().apply { put("dedup", d) }, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            val existingRules = rules().map { "${it.amount}|${it.party}|${it.account}|${it.note}|${it.category}" }.toMutableSet()
            root.optJSONArray("rule")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val amt = if (o.has("amount") && !o.isNull("amount")) o.getLong("amount") else null
                    val party = o.optString("party", "")
                    val acc = o.optString("account", "")
                    val note = o.optString("note", "")
                    val cat = o.optString("category", "")
                    val sig = "$amt|$party|$acc|$note|$cat"
                    if (note.isNotEmpty() && sig !in existingRules) {
                        db.insert("rule", null, ContentValues().apply {
                            put("amount", amt); put("party", party); put("account", acc); put("note", note); put("category", cat)
                        })
                        existingRules += sig
                        rulesAdded++
                    }
                }
            }
            root.optJSONArray("tx")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val time = o.getLong("time")
                    val amount = o.getLong("amount")
                    val acc = o.optString("account", "")
                    val party = o.optString("party", "")
                    val ref = o.optString("ref", "")
                    val bal = if (o.has("balance") && !o.isNull("balance")) o.getLong("balance") else null
                    val note = o.optString("note", "")
                    val cat = o.optString("category", "")
                    val src = o.optString("source", "sms")
                    val dedup = if (o.has("dedup") && !o.isNull("dedup")) o.getString("dedup") else null
                    val skip = o.optInt("skip", 0)
                    if (dedup == null) {
                        val dup = db.rawQuery("SELECT 1 FROM tx WHERE time=? AND amount=? AND note=? AND source=? LIMIT 1",
                            arrayOf("$time", "$amount", note, src)).use { it.moveToFirst() }
                        if (dup) continue
                    }
                    val row = db.insertWithOnConflict("tx", null, ContentValues().apply {
                        put("time", time); put("amount", amount); put("account", acc); put("party", party); put("ref", ref)
                        put("balance", bal); put("note", note); put("category", cat); put("source", src); put("dedup", dedup); put("skip", skip)
                    }, SQLiteDatabase.CONFLICT_IGNORE)
                    if (row >= 0) txsAdded++
                }
            }
            root.optJSONObject("prefs")?.let { p ->
                prefs.edit().apply {
                    if (p.has("limits")) putString("limits", p.optString("limits", ""))
                    if (p.has("budget")) putLong("budget", p.optLong("budget", 0))
                    if (p.has("alerts")) putString("alerts", p.optString("alerts", "80,100"))
                    if (p.has("weekLimit")) putLong("weekLimit", p.optLong("weekLimit", 0))
                    if (p.has("weekly")) putBoolean("weekly", p.optBoolean("weekly", true))
                    if (p.has("reminder")) putBoolean("reminder", p.optBoolean("reminder", true))
                    if (p.has("theme")) putString("theme", p.optString("theme", "mithai"))
                    if (p.has("hidden")) putBoolean("hidden", p.optBoolean("hidden", false))
                    if (p.has("trackFrom")) putLong("trackFrom", p.optLong("trackFrom", 0L))
                    if (p.has("saveTarget")) putLong("saveTarget", p.optLong("saveTarget", 0L))
                    if (p.has("saveDays")) putInt("saveDays", p.optInt("saveDays", 0))
                    if (p.has("savePool")) putLong("savePool", p.optLong("savePool", 0L))
                    if (p.has("payGuard")) putBoolean("payGuard", p.optBoolean("payGuard", true))
                    if (p.has("smsFloor")) putLong("smsFloor", p.optLong("smsFloor", 0L))
                    if (p.has("retentionDays")) putInt("retentionDays", p.optInt("retentionDays", 0))
                }.apply()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            quiet = false
            changed()
        }
        return RestoreReport(txsAdded, namesAdded, rulesAdded)
    }
}
