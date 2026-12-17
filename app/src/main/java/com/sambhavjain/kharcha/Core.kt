package com.sambhavjain.kharcha

/* शुद्ध logic: कोई Android import नहीं, ताकि test हो सके। पैसे हमेशा paise (Long) में। */

data class Sms(val amount: Long, val account: String, val party: String, val ref: String, val balance: Long?)

data class Tx(
    val id: Long = 0, val time: Long, val amount: Long, val account: String, val party: String = "",
    val ref: String = "", val balance: Long? = null, val note: String = "", val category: String = "", val source: String = "sms", val skip: Boolean = false
)

data class Rule(val id: Long = 0, val amount: Long? = null, val party: String = "", val account: String = "", val note: String, val category: String)

data class Gap(val account: String, val time: Long, val expected: Long, val actual: Long) {
    /** धनात्मक = इतनी debit छूटी, ऋणात्मक = इतनी credit छूटी */
    val missing get() = expected - actual
}

private const val MONEY = """(?:Rs\.?|INR|₹)\s*[:\-]?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
private val amountRe = Regex(MONEY, RegexOption.IGNORE_CASE)
private val balanceRe = Regex("""(?:Avl\.?\s*Bal|Avbl\.?\s*Bal|Total\s*Bal|Clear\s*Bal|Available\s*Balance|Balance|Bal)\s*(?:is|amt|amount)?\s*[:\-]?\s*$MONEY""", RegexOption.IGNORE_CASE)
private val accountRe = Regex("""(?:A/?\s*C|Acct?|Account|Card)\.?\s*(?:No\.?)?\s*[:\-]?\s*(?:ending(?:\s+with|\s+in)?\s*[:\-]?\s*)?[Xx*.\s]*(\d{3,})""", RegexOption.IGNORE_CASE)
private val account2Re = Regex("""(?:ending|ends)\s*(?:with|in)?\s*[:\-]?\s*[Xx*]*(\d{4})\b|\b[Xx*]{2,}(\d{3,4})\b""", RegexOption.IGNORE_CASE)
private val bankCueRe = Regex("""\bUPI\b|\bNEFT\b|\bIMPS\b|\bRTGS\b|\bbank\b|\ba/?c\b|\baccount\b|\bVPA\b""", RegexOption.IGNORE_CASE)
private val vpaRe = Regex("""[A-Za-z0-9._\-]{2,}@[A-Za-z][A-Za-z0-9]{1,}""")
private val upiNarrRe = Regex("""UPI/(?:P2A|P2M|P2P|CR|DR)?/?\d{6,}/([A-Za-z][A-Za-z0-9 &._\-]{1,30})""", RegexOption.IGNORE_CASE)
private val refRe = Regex("""(?:Ref|UTR|RRN|UPI)(?:\s*No)?\.?\s*[:\-]?\s*(\d{6,})""", RegexOption.IGNORE_CASE)
private val debitRe = Regex("""\bDr\.?\s+from\s+(?:your\s+)?A/?C|\bdebited\b|\bwithdraw(?:n|al)\b|\bspent\b|\bsent\b|\bpaid\b|\btransferred\b""", RegexOption.IGNORE_CASE)
private val creditRe = Regex("""\bCr\.?\s+to\s+(?:your\s+)?A/?C|\bcredited\b|\bcredit\s+(?:of|alert|received)\b|\bdeposited\b|\breceived\b|\brefunded\b|\bcr\b(?=\.?\s*(?:rs|inr|₹|[0-9]))""", RegexOption.IGNORE_CASE)
private val junkRe = Regex("""\bOTP\b|one[\s-]*time|will\s+(?:shortly\s+)?be\s+(?:auto[\s-]*)?(?:debited|deducted|charged|paid)|has\s+requested|requesting|\bfailed\b|\bdeclined\b|\boffer\b|\bloan\b""", RegexOption.IGNORE_CASE)
private val toRe = Regex("""(?:[Cc]r\.?\s+[Tt]o|\b[Tt]o\b|\b[Aa]t\b)\s+(?![Aa]/?\s*[Cc]\b)([A-Za-z0-9._\-]+@[A-Za-z0-9]+|[A-Z][A-Za-z0-9 &.\-]{2,30}?)(?=\.\s|\s+Ref|\s+Avl|\s+[Oo]n\s|\s+UPI\b|\s*\(|,|$)""")
private val byRe = Regex("""(?:\b[Bb]y\b|\b[Ff]rom\b)\s+(?:VPA\s+)?(?![Aa]/?\s*[Cc]\b|[Yy]our|UPI\b)([A-Za-z0-9._\-]+@[A-Za-z0-9]+|[A-Z][A-Za-z0-9 &\-]{2,30}?)(?=\.?\s|,|\(|$)""")
private val bareAmtRe = Regex("""(?:debited|credited|sent|paid|received|withdrawn)\s+(?:by|for|with|of)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
private val iciciToRe = Regex(""";\s*([A-Z][A-Za-z0-9 &.\-]{2,30}?)\s+credited""")
private val yourAccountRe = Regex("""\byour\s+(?:account|a/\s*c)\b""", RegexOption.IGNORE_CASE)

fun paise(s: String): Long? = s.replace(",", "").trim().toBigDecimalOrNull()?.movePointRight(2)?.toLong()

/** बैंक का payment SMS हो तो पढ़ो, वरना null. निजी number से आया SMS कभी नहीं गिना जाता। */
fun parseSms(sender: String, body: String): Sms? {
    if (sender.none { it.isLetter() }) return null
    if (junkRe.containsMatchIn(body)) return null
    val foundAcc = (accountRe.find(body)?.groupValues?.get(1) ?: account2Re.find(body)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } })?.takeLast(4)
    val ref = refRe.find(body)?.groupValues?.get(1).orEmpty()
    val bal = balanceRe.find(body)
    val account = foundAcc ?: if ((yourAccountRe.containsMatchIn(body) || bankCueRe.containsMatchIn(body)) && (ref.isNotEmpty() || bal != null || creditRe.containsMatchIn(body))) "" else return null
    val d = debitRe.find(body)
    val c = creditRe.find(body)
    val debit = when {
        d == null && c == null -> return null
        d == null -> false
        c == null -> true
        else -> d.range.first < c.range.first
    }
    val amount = amountRe.findAll(body).firstOrNull { bal == null || it.range.first !in bal.range }?.let { paise(it.groupValues[1]) }
        ?: bareAmtRe.find(body)?.let { paise(it.groupValues[1]) }
        ?: return null
    if (amount <= 0) return null
    val party = ((if (debit) toRe else byRe).find(body)?.groupValues?.get(1)
        ?: if (debit) iciciToRe.find(body)?.groupValues?.get(1) else null
        ?: vpaRe.find(body)?.value
        ?: upiNarrRe.find(body)?.groupValues?.get(1))?.trim().orEmpty()
    return Sms(if (debit) -amount else amount, account, party, ref, bal?.let { paise(it.groupValues[1]) })
}

/** एक ही SMS दोबारा (live + inbox) न जुड़े */
fun dedupKey(s: Sms, body: String) = if (s.ref.isNotEmpty()) "${s.account}:${s.amount}:${s.ref}" else "b:${body.trim().hashCode()}:${body.length}"

private val inOrder = compareBy<Tx>({ it.time }, { it.id })

/** हर account में पिछले SMS balance + बीच के लेन-देन = नया balance होना चाहिए */
fun findGaps(txs: List<Tx>): List<Gap> = txs.filter { it.account.isNotEmpty() }.groupBy { it.account }.flatMap { (acc, list) ->
    val out = mutableListOf<Gap>()
    var last: Long? = null
    var since = 0L
    for (t in list.sortedWith(inOrder)) {
        since += t.amount
        val b = t.balance ?: continue
        val prev = last
        if (prev != null && prev + since != b) out += Gap(acc, t.time, prev + since, b)
        last = b
        since = 0
    }
    out
}

fun balances(txs: List<Tx>): Map<String, Long> = txs.filter { it.balance != null }.groupBy { it.account }
    .mapValues { (_, l) -> l.maxWith(inOrder).balance!! }.toSortedMap()

/** सबसे ख़ास rule जीतता है (किसे > रकम > account) */
fun matchRule(rules: List<Rule>, t: Tx): Rule? = rules.filter { r ->
    t.amount < 0 && (r.amount != null || r.party.isNotBlank()) &&
        (r.amount == null || r.amount == -t.amount) &&
        (r.party.isBlank() || t.party.contains(r.party.trim(), true)) &&
        (r.account.isBlank() || r.account == t.account)
}.maxByOrNull { (if (it.party.isNotBlank()) 4 else 0) + (if (it.amount != null) 2 else 0) + (if (it.account.isNotBlank()) 1 else 0) }

val defaultWords = linkedMapOf(
    "chai" to "Chai", "dost" to "Friends", "friend" to "Friends", "nashta" to "Nashta", "poha" to "Nashta", "samosa" to "Nashta", "chole bhature" to "Nashta",
    "coffee" to "Chai", "canteen" to "Canteen", "khana" to "Food", "dinner" to "Food", "lunch" to "Food",
    "sabzi" to "Sabzi", "fruit" to "Sabzi", "kirana" to "Grocery", "doodh" to "Grocery", "petrol" to "Petrol", "diesel" to "Petrol",
    "auto" to "Travel", "metro" to "Travel", "bus" to "Travel", "recharge" to "Recharge", "bijli" to "Bill", "kiraya" to "Bill",
    "dawai" to "Sehat", "udhaar" to "Loan", "loan" to "Loan", "refund" to "Refund", "ghumna" to "Travel", "trip" to "Travel", "party" to "Fun", "juice" to "Chai", "lassi" to "Chai", "ice cream" to "Food", "momos" to "Nashta", "pizza" to "Food", "burger" to "Food", "mess" to "Canteen", "rent" to "Bill", "laundry" to "Bill", "salon" to "Shopping", "gift" to "Shopping", "mummy" to "Family", "papa" to "Family", "ghar" to "Family", "gym" to "Sehat", "cricket" to "Fun", "copy pen" to "Study", "fees" to "Study", "movie" to "Fun", "kapde" to "Shopping"
)

/** सबसे ज़्यादा बार इस्तेमाल हुई category पहले (हाल वाली नहीं) */
fun ranked(categories: List<String>, history: List<Tx>): List<String> {
    val uses = history.groupingBy { it.category }.eachCount()
    return categories.sortedByDescending { uses[it] ?: 0 }
}

/** अगली बार hour:minute कब होगा */
fun nextAt(now: Long, hour: Int, minute: Int): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = now
    set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, minute); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    if (timeInMillis <= now) add(java.util.Calendar.DATE, 1)
}.timeInMillis

/** इसी UPI को इतनी ही रकम पहले दी थी तो वही नाम अपने-आप। history नई से पुरानी। */
fun usual(history: List<Tx>, t: Tx): Tx? = if (t.amount >= 0 || t.party.isEmpty()) null
    else history.firstOrNull { it.party == t.party && it.amount == t.amount && it.note.isNotEmpty() && it.category != "Loan" && it.category != "Refund" }

/**
 * "nashta chole bhature" -> (Nashta, chole bhature). पहला शब्द category हो तो वही,
 * वरना पुराने नोट या जाने-पहचाने शब्द से अंदाज़ा। 1-2 अक्षर पूरे शब्द में बदलते हैं ("c" -> chai).
 */
fun readNote(text: String, categories: List<String>, history: List<Tx>): Pair<String, String> {
    var note = text.trim().replace(Regex("\\s+"), " ")
    if (note.isEmpty()) return "" to ""
    if (note.length <= 2) suggest(note, "", history, 1).firstOrNull()?.let { note = it }
    val first = note.substringBefore(' ')
    categories.firstOrNull { it.equals(first, true) }?.let { c ->
        return c to note.substringAfter(' ', "").ifEmpty { c.lowercase() }
    }
    val cat = history.firstOrNull { it.note.equals(note, true) && it.category.isNotEmpty() }?.category
        ?: defaultWords.entries.firstOrNull { note.contains(it.key, true) }?.value ?: "Other"
    return cat to note
}

/** popup में दिखने वाले शब्द, इसी क्रम में */
val quickWords = listOf("dost", "chai", "nashta", "khana", "loan", "ghumna", "movie", "poha", "samosa", "chole bhature", "coffee", "dinner", "lunch",
    "auto", "bus", "metro", "petrol", "recharge", "kirana", "sabzi", "doodh", "fruit", "dawai", "juice", "lassi", "ice cream", "momos", "pizza", "burger",
    "party", "trip", "canteen", "mess", "kapde", "copy pen", "fees", "gift", "salon", "laundry", "rent", "bijli", "mummy", "papa", "ghar", "gym", "cricket")

/** आपके सबसे ज़्यादा लिखे शब्द पहले, फिर तय सूची. दुकानों के नाम कभी सुझाव नहीं बनते। */
fun suggest(typed: String, party: String, history: List<Tx>, limit: Int = 5): List<String> {
    val used = history.filter { it.note.isNotBlank() && it.note.length <= 24 && it.amount < 0 && it.source != "statement" && it.source != "gap" }
    fun ranked(l: List<Tx>) = l.groupingBy { it.note.lowercase() }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    val all = (ranked(used.filter { party.isNotEmpty() && it.party == party }) + ranked(used) + quickWords).distinct()
    val q = typed.trim().lowercase()
    return all.filter { w -> q.isEmpty() || w.startsWith(q) || w.split(' ').any { it.startsWith(q) } }.take(limit)
}

/** उधार खर्च नहीं है; refund आया तो उतना खर्च घट जाता है */
fun spent(txs: List<Tx>): Long = (-txs.filter { it.amount < 0 && it.category != "Loan" && !it.skip }.sumOf { it.amount } -
    txs.filter { it.amount > 0 && it.category == "Refund" }.sumOf { it.amount }).coerceAtLeast(0)

/** असली कमाई: refund और लौटा हुआ उधार इसमें नहीं */
fun earned(txs: List<Tx>): Long = txs.filter { it.amount > 0 && it.category != "Refund" && it.category != "Loan" }.sumOf { it.amount }

/** जिसका अभी न नोट है न category, वही "नाम बाकी" */
val Tx.open: Boolean get() = amount < 0 && note.isEmpty() && (category.isEmpty() || category == "Other") && source != "statement"

/* ---------- UPI id से नाम ---------- */

/** QR के अंदर लिखी जानकारी: upi://pay?pa=..&pn=..&mc=.. */
data class Payee(val upi: String, val name: String, val mcc: String)

fun parseUpiQr(raw: String): Payee? {
    if (!raw.trim().startsWith("upi://pay", true)) return null
    val q = raw.substringAfter('?', "").split('&').mapNotNull {
        val k = it.substringBefore('=').lowercase()
        runCatching { k to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8").trim() }.getOrNull()
    }.toMap()
    val upi = q["pa"]?.takeIf { '@' in it } ?: return null
    return Payee(upi, q["pn"].orEmpty(), q["mc"].orEmpty())
}

/** दुकान का merchant code -> category */
fun mccCategory(mcc: String): String = when (mcc) {
    "5411", "5422", "5451", "5499" -> "Grocery"
    "5441", "5462", "5811", "5812", "5813", "5814" -> "Food"
    "5541", "5542" -> "Petrol"
    "5912", "8011", "8021", "8062", "8099" -> "Sehat"
    "4111", "4121", "4131", "4112" -> "Travel"
    "4814", "4899" -> "Recharge"
    "4900" -> "Bill"
    "5311", "5621", "5651", "5661", "5691" -> "Shopping"
    "5942", "5943", "8211", "8220", "8299" -> "Study"
    "7832", "7922", "7996" -> "Fun"
    else -> ""
}

/** names की keys छोटे अक्षरों में। bank कभी UPI id काट देता है, इसलिए लंबे prefix को भी मानो। */
fun findName(names: Map<String, String>, party: String): String? {
    val p = party.lowercase()
    if (p.isEmpty()) return null
    names[p]?.let { return it }
    if (p.length < 8 || '@' !in p) return null
    return names.entries.filter { it.key.startsWith(p) }.map { it.value }.distinct().singleOrNull()
}

data class Entry(val ref: String, val name: String, val amount: Long, val time: Long, val account: String, val balance: Long? = null)

private val dateLine = Regex("""^([A-Z][a-z]{2,8}) (\d{1,2}), (\d{4})""")
private val clock = Regex("""\b(\d{1,2}:\d{2})(?::\d{2})?\s*([ap]m)\b""", RegexOption.IGNORE_CASE)
private val entryLine = Regex("""^(.*?)\s*\b(DEBIT|CREDIT)\b\s*(?:₹|INR|Rs\.?)\s*([0-9][0-9,]*(?:\.\d{1,2})?)""")
private val utrLine = Regex("""UTR(?:\s*No\.?)?\s*[:.\-]?\s*(\d{12})\b""", RegexOption.IGNORE_CASE)
private val paidBy = Regex("""(?:Paid by|Credited to|Debited from)\s*[Xx*]*(\d{4})""", RegexOption.IGNORE_CASE)
private val prefix = Regex("""^.*?(?:Paid to|Received from|Payment to|Money sent to|Transfer to)(?:\s+|$)""", RegexOption.IGNORE_CASE)
private val detailLine = Regex("""^(?:Transaction ID|UTR|Paid by|Credited to|Debited from)""", RegexOption.IGNORE_CASE)

/** PhonePe statement का text -> entries. UTR वही है जो bank SMS में Ref है। */
private val monthMap = mapOf(
    "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
    "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12
)
private val stmtMoneyRe = Regex("""(?:₹|INR|Rs\.?)\s*([0-9][0-9,]*(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
private val gpayDateRe = Regex("""^(\d{1,2})\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*,?\s+(\d{4})\b""", RegexOption.IGNORE_CASE)
private val dateRangeRe = Regex("""\d{4}\s*[-–]\s*\d{1,2}\s+[A-Za-z]""")
private val gpayTitleRe = Regex("""^(Paid\s+to|Sent\s+to|Payment\s+to|Transferred\s+to|Paid\s+for|Received\s+from|Refund\s+from|Cashback\s+from|Reward\s+from)\b(.*)$""", RegexOption.IGNORE_CASE)
private val gpayRefRe = Regex("""UPI\s*Transaction\s*ID\s*[:.\-]?\s*([A-Za-z0-9]{6,})\b""", RegexOption.IGNORE_CASE)
private val gpayRefHeadRe = Regex("""UPI\s*Transaction\s*ID\s*[:.\-]?\s*$""", RegexOption.IGNORE_CASE)
private val gpayAccRe = Regex("""(?:Paid\s+by|Paid\s+to|Credited\s+to|Debited\s+from)\s+.*?(\d{4})\b""", RegexOption.IGNORE_CASE)
private val gpayNoiseRe = Regex("""^(?:Note:|Powered\s+by|Page\s+\d+\s+of\s+\d+|Transaction\s+statement|Date\s*&\s*time|Sent$|Received$|received\.\s+Any\s+payments)""", RegexOption.IGNORE_CASE)

private val paytmPeriodRe = Regex("""(\d{1,2})\s+([A-Za-z]{3,9})\s*['’]?\s*(\d{2,4})\s*[-–]\s*(\d{1,2})\s+([A-Za-z]{3,9})\s*['’]?\s*(\d{2,4})""", RegexOption.IGNORE_CASE)
private val paytmDateRe = Regex("""^(\d{1,2})\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*(?:\s*,?\s*['’]?(\d{2,4}))?(?:\s+(\d{1,2}:\d{2}(?::\d{2})?\s*[ap]m))?$""", RegexOption.IGNORE_CASE)
private val paytmTitleRe = Regex("""^(Paid\s+to|Money\s+sent\s+to|Sent\s+to|Transfer\s+to|Payment\s+to|Paid\s+for|Recharge\s+of|Bill\s+Payment(?:\s+for)?|Received\s+from|Money\s+received\s+from|Refund\s+from|Cashback\s+(?:from|received))\b(.*)$""", RegexOption.IGNORE_CASE)
private val paytmRefRe = Regex("""(?:UPI\s*Ref\s*No|Ref\s*No|UTR)\s*[:.\-]?\s*([A-Za-z0-9]{6,})\b""", RegexOption.IGNORE_CASE)
private val paytmRefHeadRe = Regex("""(?:UPI\s*Ref\s*No|Ref\s*No|UTR)\s*[:.\-]?\s*$""", RegexOption.IGNORE_CASE)
private val paytmOrderRe = Regex("""Order\s*ID\s*[:.\-]?\s*([A-Za-z0-9]{6,})\b""", RegexOption.IGNORE_CASE)
private val paytmSignedAmtRe = Regex("""([+-])\s*(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)\s*$""", RegexOption.IGNORE_CASE)
private val paytmPlainAmtRe = Regex("""^(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)$""", RegexOption.IGNORE_CASE)
private val paytmAccRe = Regex("""(?:-\s*|[Xx*]+)(\d{2,4})\s*$""")
private val paytmStopRe = Regex("""^(?:UPI\s*ID|UPI\s*Ref\s*No|Ref\s*No|Order\s*ID|Transaction\s*ID|Note\s*:|Tag\s*:|Page\s+\d+\s+of\s+\d+|Powered\s+by|For\s+any\s+queries|Contact\s+Us|Passbook\s+Payments|All\s+payments\s+done|Date\s*&|Transaction\s+Details)""", RegexOption.IGNORE_CASE)

private val bobHeaderRe = Regex("""WITHDRAWAL\s*\(DR\).*?DEPOSIT\s*\(CR\)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val bobAccRe = Regex("""(?:SAVINGS|CURRENT|OD|CC)?\s*ACCOUNT\s*[-:]?\s*[Xx*]*(\d{4,})""", RegexOption.IGNORE_CASE)
private val bobDateStartRe = Regex("""^(\d{2}-\d{2}-\d{4})(?:\s+(.*))?$""")
private val bobRowEndRe = Regex("""^(.*?)\s*([0-9][0-9,]*\.\d{2})\s+(Cr|Dr)\s*$""", RegexOption.IGNORE_CASE)
private val bobAmtEndRe = Regex("""^(.*?)\s*([0-9][0-9,]*\.\d{2})\s*$""")
private val bobFooterRe = Regex("""^(?:Page\s+\d+\s*\||https?://.*bankofbaroda|Customer\s+Care|Cyber\s+Crime\s+Helpline|ABBREVIATIONS|Account\s+Related\s+Other\s+Information)""", RegexOption.IGNORE_CASE)
private val bobUpiRe = Regex("""^UPI/(\d{6,})/(\d{2}:\d{2}:\d{2})/(.*)$""", RegexOption.IGNORE_CASE)
private val bobNeftRe = Regex("""^(?:NEFT|IMPS|RTGS)[-/\s]+([A-Za-z0-9]{4,})[-/\s]+(.+)$""", RegexOption.IGNORE_CASE)
private val bobCraRe = Regex("""^CRA/(\d{6,})/(\d{2}-\d{2}-\d{4})$""", RegexOption.IGNORE_CASE)
private val bobAtmRe = Regex("""^ATM/CASH/([^/]+)/.*$""", RegexOption.IGNORE_CASE)

private fun cleanName(s: String) = s.replace(Regex("""\s+"""), " ").trim(' ', ',').take(40)

fun parseStatement(text: String): List<Entry> = when {
    looksLikeMiniStatement(text) -> parseMiniStatement(text).ifEmpty { parseAnyStatement(text) }
    bobHeaderRe.containsMatchIn(text) -> parseBobStatement(text).ifEmpty { parseAnyStatement(text) }
    gpayRefRe.containsMatchIn(text) || gpayRefHeadRe.containsMatchIn(text) -> parseGPayStatement(text)
    paytmRefRe.containsMatchIn(text) || paytmRefHeadRe.containsMatchIn(text) ||
        text.contains("Passbook Payments History", true) || text.contains("Paytm Statement", true) -> parsePaytmStatement(text)
    else -> parsePhonePeStatement(text)
        .ifEmpty { parseGPayStatement(text) }
        .ifEmpty { parsePaytmStatement(text) }
        .ifEmpty { parseBobStatement(text) }
        .ifEmpty { parseAnyStatement(text) }
}

private fun parseStatementTime(format: java.text.SimpleDateFormat, date: String, time: String): Long =
    runCatching { format.parse("$date ${time.replace("pm", "PM").replace("am", "AM")}")!!.time }.getOrDefault(0L)

private fun parseGPayStatement(text: String): List<Entry> {
    val format = java.text.SimpleDateFormat("d MMM yyyy h:mm a", java.util.Locale.ENGLISH)
    val out = mutableListOf<Entry>()
    var date = ""
    var time = "12:00 pm"
    var name = ""
    var amount = 0L
    var ref = ""
    var account = ""
    var isDebit = true
    var inRow = false
    var sawTitle = false
    var sawRef = false
    var expectRef = false
    var wrapping = false
    fun flush() {
        if (ref.isNotEmpty() && amount != 0L && name.isNotEmpty()) {
            val at = parseStatementTime(format, date, time)
            if (at > 0) out += Entry(ref, cleanName(name), amount, at, account)
        }
        date = ""; time = "12:00 pm"; name = ""; amount = 0; ref = ""; account = ""
        isDebit = true; inRow = false; sawTitle = false; sawRef = false; expectRef = false; wrapping = false
    }
    for (raw in text.lines()) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        val d = if (!dateRangeRe.containsMatchIn(line)) gpayDateRe.find(line) else null
        if (d != null) {
            flush()
            date = "${d.groupValues[1]} ${d.groupValues[2].take(3)} ${d.groupValues[3]}"
            inRow = true
            clock.find(line)?.let { time = "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }
            continue
        }
        if (!inRow) continue
        if (expectRef) {
            expectRef = false
            val idMatch = Regex("""^([A-Za-z0-9]{6,})\b""").find(line)
            if (idMatch != null) { ref = idMatch.groupValues[1]; continue }
        }
        val c = clock.find(line)
        if (c != null && !sawTitle) {
            time = "${c.groupValues[1]} ${c.groupValues[2].lowercase()}"
            if (line.replace(clock, "").trim().isEmpty()) continue
        }
        val rm = gpayRefRe.find(line)
        if (rm != null) {
            ref = rm.groupValues[1]; sawRef = true; wrapping = false; continue
        }
        if (gpayRefHeadRe.containsMatchIn(line)) {
            sawRef = true; expectRef = true; wrapping = false; continue
        }
        if (gpayNoiseRe.containsMatchIn(line)) {
            wrapping = false; continue
        }
        if (!sawTitle && !sawRef) {
            val t = gpayTitleRe.find(line)
            if (t != null) {
                val verb = t.groupValues[1].lowercase()
                isDebit = !verb.startsWith("received") && !verb.startsWith("refund") && !verb.startsWith("cashback") && !verb.startsWith("reward")
                var rest = t.groupValues[2]
                stmtMoneyRe.find(rest)?.let { m ->
                    paise(m.groupValues[1])?.let { p -> amount = if (isDebit) -p else p }
                    rest = rest.removeRange(m.range)
                }
                name = rest.trim()
                sawTitle = true
                wrapping = amount == 0L
                continue
            }
        }
        if (sawRef || (sawTitle && line.startsWith("Paid by", true))) {
            val am = gpayAccRe.find(line)
            if (am != null) {
                account = am.groupValues[1]; wrapping = false
                stmtMoneyRe.find(line)?.let { m ->
                    if (amount == 0L) paise(m.groupValues[1])?.let { p -> amount = if (isDebit) -p else p }
                }
                continue
            }
        }
        if (sawTitle && amount == 0L) {
            val m = stmtMoneyRe.find(line)
            if (m != null && line.replace(m.value, "").trim().isEmpty()) {
                paise(m.groupValues[1])?.let { p -> amount = if (isDebit) -p else p }
                wrapping = false
                continue
            }
        }
        if (wrapping) {
            val m = stmtMoneyRe.find(line)
            if (m != null && amount == 0L) {
                paise(m.groupValues[1])?.let { p -> amount = if (isDebit) -p else p }
                val part = line.removeRange(m.range).trim()
                if (part.isNotEmpty()) name = "$name $part".trim()
                wrapping = false
            } else {
                name = "$name $line".trim()
            }
        }
    }
    flush()
    return out.distinctBy { it.ref }
}

private fun parsePaytmStatement(text: String): List<Entry> {
    val format = java.text.SimpleDateFormat("d MMM yyyy h:mm a", java.util.Locale.ENGLISH)
    val period = paytmPeriodRe.find(text)
    val endMonth = period?.let { monthMap[it.groupValues[5].take(3).lowercase()] } ?: 12
    val endDay = period?.groupValues?.get(4)?.toIntOrNull() ?: 31
    var curYear = period?.groupValues?.get(6)?.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        ?: java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    val endMD = endMonth * 100 + endDay
    var prevMD = -1

    val out = mutableListOf<Entry>()
    var date = ""
    var time = "12:00 pm"
    var name = ""
    var amount = 0L
    var ref = ""
    var account = ""
    var isDebit = true
    var inRow = false
    var sawTitle = false
    var sawRef = false
    var inNote = false
    var expectRef = false
    var wrapping = false
    fun flush() {
        if (ref.isNotEmpty() && amount != 0L && name.isNotEmpty()) {
            val at = parseStatementTime(format, date, time)
            if (at > 0) out += Entry(ref, cleanName(name), amount, at, account)
        }
        date = ""; time = "12:00 pm"; name = ""; amount = 0; ref = ""; account = ""
        isDebit = true; inRow = false; sawTitle = false; sawRef = false; inNote = false; expectRef = false; wrapping = false
    }
    val hasHistoryBanner = text.contains("Passbook Payments History", true)
    var started = !hasHistoryBanner
    for (raw in text.lines()) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        if (!started) {
            if (line.contains("Passbook Payments History", true)) started = true
            continue
        }
        val d = if (!wrapping) paytmDateRe.find(line) else null
        if (d != null) {
            flush()
            val day = d.groupValues[1].toInt()
            val monStr = d.groupValues[2].take(3)
            val mon = monthMap[monStr.lowercase()] ?: 1
            val explicitYr = d.groupValues[3].toIntOrNull()?.let { if (it < 100) 2000 + it else it }
            val yr = explicitYr ?: run {
                val md = mon * 100 + day
                if (prevMD == -1) { if (md > endMD + 5) curYear-- }
                else if (md > prevMD + 5) curYear--
                prevMD = md
                curYear
            }
            date = "$day $monStr $yr"
            if (d.groupValues[4].isNotEmpty()) {
                clock.find(d.groupValues[4])?.let { time = "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }
            }
            inRow = true
            continue
        }
        if (!inRow) continue
        if (expectRef) {
            expectRef = false
            val idMatch = Regex("""^([A-Za-z0-9]{6,})\b""").find(line)
            if (idMatch != null) { ref = idMatch.groupValues[1]; continue }
        }
        val c = if (!sawTitle) clock.find(line) else null
        if (c != null && line.replace(clock, "").trim().isEmpty()) {
            time = "${c.groupValues[1]} ${c.groupValues[2].lowercase()}"
            continue
        }
        val rm = paytmRefRe.find(line)
        if (rm != null) {
            ref = rm.groupValues[1]; sawRef = true; wrapping = false; inNote = false; continue
        }
        if (paytmRefHeadRe.containsMatchIn(line)) {
            sawRef = true; expectRef = true; wrapping = false; inNote = false; continue
        }
        if (ref.isEmpty()) {
            val om = paytmOrderRe.find(line)
            if (om != null) {
                ref = om.groupValues[1]; sawRef = true; wrapping = false; inNote = false; continue
            }
        }
        if (line.startsWith("Note:", true)) {
            inNote = true; wrapping = false; continue
        }
        if (line.startsWith("Tag:", true) || line.startsWith("#")) {
            inNote = false; wrapping = false; continue
        }
        if (paytmStopRe.containsMatchIn(line)) {
            wrapping = false; inNote = false; continue
        }
        if (!sawTitle && !sawRef) {
            val t = paytmTitleRe.find(line)
            if (t != null) {
                val verb = t.groupValues[1].lowercase()
                isDebit = !verb.startsWith("received") && !verb.startsWith("money received") && !verb.startsWith("refund") && !verb.startsWith("cashback")
                val rest = t.groupValues[2].trim()
                name = if (rest.isEmpty() && verb.startsWith("cashback")) "Cashback" else rest
                sawTitle = true
                wrapping = !verb.startsWith("cashback") || rest.isNotEmpty()
                continue
            }
        }
        if (wrapping) {
            name = "$name $line".trim()
            continue
        }
        if (inNote) continue
        var lineForAcc = line
        val sm = paytmSignedAmtRe.find(line)
        if (sm != null && amount == 0L) {
            paise(sm.groupValues[2])?.let { p -> amount = if (sm.groupValues[1] == "-") -p else p }
            lineForAcc = line.substring(0, sm.range.first).trim()
        } else if (sawTitle && amount == 0L) {
            val pm = paytmPlainAmtRe.find(line)
            if (pm != null) {
                paise(pm.groupValues[1])?.let { p -> amount = if (isDebit) -p else p }
                lineForAcc = ""
            }
        }
        if ((sawRef || sawTitle) && lineForAcc.isNotEmpty()) {
            paytmAccRe.find(lineForAcc)?.let { account = it.groupValues[1] }
        }
    }
    flush()
    return out.distinctBy { it.ref }
}

private fun parsePhonePeStatement(text: String): List<Entry> {
    val format = java.text.SimpleDateFormat("MMM d yyyy h:mm a", java.util.Locale.ENGLISH)
    val out = mutableListOf<Entry>()
    var date = ""
    var time = "12:00 pm"
    var name = ""
    var amount = 0L
    var ref = ""
    var account = ""
    // लंबा नाम रकम वाली line के नीचे लिखा होता है
    var wrapping = false
    fun flush() {
        if (ref.isNotEmpty() && amount != 0L && name.isNotEmpty()) {
            val at = runCatching { format.parse("$date ${time.replace("pm", "PM").replace("am", "AM")}")!!.time }.getOrDefault(0L)
            if (at > 0) out += Entry(ref, name.take(40), amount, at, account)
        }
        name = ""; amount = 0; ref = ""; account = ""; wrapping = false
    }
    for (raw in text.lines()) {
        val line = raw.trim()
        val d = dateLine.find(line)
        if (d != null) { flush(); date = "${d.groupValues[1].take(3)} ${d.groupValues[2]} ${d.groupValues[3]}"; time = "12:00 pm" }
        clock.find(line)?.let { time = "${it.groupValues[1]} ${it.groupValues[2].lowercase()}" }
        if (detailLine.containsMatchIn(line)) wrapping = false
        else if (wrapping && line.isNotEmpty()) name = "$name $line".trim()
        val e = entryLine.find(line)
        if (e != null) {
            name = e.groupValues[1].replace(dateLine, "").replace(clock, "").replace(prefix, "").trim(' ', ',')
            val p = paise(e.groupValues[3]) ?: 0
            amount = if (e.groupValues[2] == "DEBIT") -p else p
            wrapping = true
        }
        utrLine.find(line)?.let { ref = it.groupValues[1] }
        paidBy.find(line)?.let { account = it.groupValues[1] }
    }
    flush()
    return out.distinctBy { it.ref }
}

private data class BobRow(
    val date: String, val exactTime: Long?, val ref: String, val name: String,
    val amount: Long, val account: String, val balance: Long
)

/** Bank of Baroda statement का text -> entries. running balance से DR/CR तय होता है। */
private fun parseBobStatement(text: String): List<Entry> {
    val account = bobAccRe.find(text)?.groupValues?.get(1)?.takeLast(4).orEmpty()
    val dateFmt = java.text.SimpleDateFormat("dd-MM-yyyy HH:mm:ss", java.util.Locale.ENGLISH)
    val rows = mutableListOf<BobRow>()
    var inTable = false
    var prevBal: Long? = null
    var curDate = ""
    val parts = mutableListOf<String>()

    fun finishRow(bal: Long) {
        val joinedAll = parts.joinToString(" ").trim()
        if (joinedAll.equals("Opening Balance", true)) {
            prevBal = bal
            return
        }
        if (joinedAll.equals("Closing Balance", true) || parts.isEmpty()) return
        val last = parts.last().trimEnd()
        val amtMatch = bobAmtEndRe.find(last) ?: return
        val amt = paise(amtMatch.groupValues[2]) ?: return
        if (amt <= 0) return
        val head = amtMatch.groupValues[1].trimEnd()
        if (head.isEmpty()) parts.removeAt(parts.lastIndex) else parts[parts.lastIndex] = head

        val narration = buildString {
            for (p in parts) {
                if (isEmpty()) append(p)
                else {
                    val cur = toString()
                    val codeWrap = cur.startsWith("UPI/", true) || cur.startsWith("ATM/", true) || cur.startsWith("CRA/", true)
                    if (codeWrap || endsWith(' ')) append(p.trimStart())
                    else append(' ').append(p.trimStart())
                }
            }
        }.trim().replace(Regex("""\s+"""), " ")
        if (narration.isEmpty()) return

        val signed = when {
            prevBal != null && prevBal!! - amt == bal -> -amt
            prevBal != null && prevBal!! + amt == bal -> amt
            narration.contains("REVERSAL", true) || narration.startsWith("CRA/", true) || narration.contains("Int.Pd", true) -> amt
            else -> -amt
        }
        prevBal = bal

        var clock = ""
        val ref: String
        val name: String
        val upi = bobUpiRe.matchEntire(narration)
        if (upi != null) {
            val r = upi.groupValues[1]
            clock = upi.groupValues[2]
            val tail = upi.groupValues[3]
            if (tail.startsWith("REVERSAL", true)) {
                ref = "$r-REV"
                name = "UPI Reversal"
            } else if (tail.startsWith("UPI/", true)) {
                ref = r
                name = tail.substring(4).substringBefore('/').trim().take(40).ifEmpty { "UPI" }
            } else {
                ref = r
                name = tail.substringBefore('/').trim().take(40).ifEmpty { "UPI" }
            }
        } else {
            val cra = bobCraRe.matchEntire(narration)
            val neft = bobNeftRe.matchEntire(narration)
            val atm = bobAtmRe.matchEntire(narration)
            when {
                cra != null -> { ref = "CRA-${cra.groupValues[1]}"; name = "Refund / Reversal" }
                neft != null -> { ref = neft.groupValues[1]; name = cleanName(neft.groupValues[2]) }
                atm != null -> { ref = "ATM-${atm.groupValues[1]}-$curDate-$bal"; name = "ATM Cash" }
                narration.contains("Int.Pd", true) -> { ref = "BOB-$curDate-$bal-${rows.size}"; name = "Bank Interest" }
                else -> { ref = "BOB-$curDate-$bal-${rows.size}"; name = cleanName(narration) }
            }
        }

        val exact = if (clock.isNotEmpty()) runCatching { dateFmt.parse("$curDate $clock")!!.time }.getOrNull() else null
        rows += BobRow(curDate, exact, ref, name, signed, account, bal)
    }

    for (raw in text.lines()) {
        val line = raw.trimStart()
        val trimmed = line.trim()
        if (trimmed.isEmpty()) continue
        if (trimmed.equals("BALANCE", true) || bobHeaderRe.containsMatchIn(trimmed) || trimmed.contains("Opening Balance", true)) {
            inTable = true
            if (trimmed.equals("BALANCE", true)) continue
        }
        if (!inTable) continue
        if (curDate.isEmpty()) {
            if (bobFooterRe.containsMatchIn(trimmed)) {
                inTable = false
                continue
            }
            val dm = bobDateStartRe.find(line.trimEnd { it == '\r' }) ?: continue
            curDate = dm.groupValues[1]
            val rest = dm.groupValues[2]
            if (rest.isNotBlank()) {
                val end = bobRowEndRe.find(rest)
                if (end != null) {
                    if (end.groupValues[1].isNotBlank()) parts += end.groupValues[1]
                    val b = paise(end.groupValues[2])?.let { if (end.groupValues[3].equals("Dr", true)) -it else it }
                    if (b != null) finishRow(b)
                    curDate = ""
                    parts.clear()
                } else {
                    parts += rest
                }
            }
        } else {
            if (bobFooterRe.containsMatchIn(trimmed)) {
                curDate = ""
                parts.clear()
                inTable = false
                continue
            }
            val end = bobRowEndRe.find(line)
            if (end != null) {
                if (end.groupValues[1].isNotBlank()) parts += end.groupValues[1]
                val b = paise(end.groupValues[2])?.let { if (end.groupValues[3].equals("Dr", true)) -it else it }
                if (b != null) finishRow(b)
                curDate = ""
                parts.clear()
            } else {
                parts += line
            }
        }
    }

    if (rows.isEmpty()) return emptyList()
    val out = ArrayList<Entry>(rows.size)
    val resolved = LongArray(rows.size)
    for (i in rows.indices) {
        val r = rows[i]
        val dayStart = runCatching { dateFmt.parse("${r.date} 00:00:00")!!.time }.getOrDefault(0L)
        if (dayStart <= 0L) continue
        var t = r.exactTime
        if (t != null) {
            if (r.ref.endsWith("-REV") && i > 0 && rows[i - 1].date == r.date && resolved[i - 1] >= t) {
                t = resolved[i - 1] + 1000L
            }
        } else {
            val prevT = if (i > 0 && rows[i - 1].date == r.date && resolved[i - 1] > 0L) resolved[i - 1] else null
            val nextT = ((i + 1) until rows.size).firstOrNull { rows[it].date == r.date && rows[it].exactTime != null }?.let { rows[it].exactTime }
            t = when {
                prevT != null && nextT != null -> if (nextT > prevT + 2000L) (prevT + nextT) / 2 else prevT + 1000L
                prevT != null -> minOf(prevT + 60_000L, dayStart + 86_399_000L)
                nextT != null -> maxOf(dayStart + 60_000L, nextT - 60_000L)
                else -> dayStart + 12 * 3600_000L
            }
        }
        resolved[i] = t
        out += Entry(r.ref, r.name, r.amount, t, r.account, r.balance)
    }
    return out.distinctBy { it.ref to (it.amount >= 0) }
}

/* ---------- किसी भी बैंक, ATM या UPI ऐप की PDF के लिए universal parser ---------- */

private val anyDmyNumRe = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{2,4})\b""")
private val anyDmyAlphaRe = Regex("""\b(\d{1,2})[\s,/-]+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*[\s,/-]+['’]?(\d{2,4})\b""", RegexOption.IGNORE_CASE)
private val anyMdyAlphaRe = Regex("""\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\s+(\d{1,2}),?\s+(\d{4})\b""", RegexOption.IGNORE_CASE)
private val anyYmdIsoRe = Regex("""\b(\d{4})[-/](\d{1,2})[-/](\d{1,2})\b""")
private val anyClock24Re = Regex("""\b(\d{1,2}:\d{2}(?::\d{2})?)\b(?!\s*[ap]m\b)""", RegexOption.IGNORE_CASE)
private val anyRangeRe = Regex("""(?:\d{1,2}[-/. ]\w{2,9}[-/. ]\d{2,4}\s*(?:to|[-–])\s*\d{1,2}[-/. ]\w{2,9}[-/. ]\d{2,4}|\bStatement\s+Period\b|\bFrom\s+Date\b)""", RegexOption.IGNORE_CASE)
private val anyNoiseLineRe = Regex("""^(?:Page\s+\d+\s*(?:of|\|)\s*\d+|Total\s+(?:Withdrawal|Deposit|Debit|Credit|Sent|Received|Amount|Due)|Statement\s+(?:Summary|Period)|Account\s+Summary|Summary\s+of|Minimum\s+(?:Amount\s+)?Due|Credit\s+Limit|Avail(?:able)?\.?\s*(?:Credit|Bal(?:ance)?)|Avl\.?\s*Bal|Customer\s+Care|Cyber\s+Crime|ABBREVIATIONS|https?://|Toll\s+Free)""", RegexOption.IGNORE_CASE)
private val anyBalRowRe = Regex("""\b(?:Opening\s+Balance|Closing\s+Balance|Brought\s+Forward|Carried\s+Forward|Balance\s+[BC]/F|^[BC]/F\b)""", RegexOption.IGNORE_CASE)
private val anyAccRe = Regex("""(?:A/?C|Acct?|Account|Card|Savings|Current)\s*(?:No\.?)?\s*[:\-]?\s*[Xx*.\s]*(\d{4,})\b""", RegexOption.IGNORE_CASE)
private val anyMoneyRe = Regex("""(?:(Dr|Cr|Debit|Credit)\s*)?([+-])?\s*(?:(₹|Rs\.?|INR)\s*)?(?<![\d.])(?![0-9]{8,}(?![\d.,]))([0-9][0-9,]*(?:\.[0-9]{2})?)(?![\d.])(?!\s*[ap]m\b)(?:\s*\(?\b(Dr|Cr|Debit|Credit)\b\)?)?""", RegexOption.IGNORE_CASE)
private val anyRefExtractors = listOf(
    Regex("""\bUPI/(\d{6,})/""", RegexOption.IGNORE_CASE),
    Regex("""(?:UTR|Ref(?:\s*No)?|RRN|Transaction\s*ID|Txn\s*(?:ID|No)|Order\s*ID)\s*[:.\-#/]?\s*([A-Za-z0-9]{4,})\b""", RegexOption.IGNORE_CASE),
    Regex("""\b(?:NEFT|IMPS|RTGS)[-/\s*]+([A-Za-z0-9]{6,})\b""", RegexOption.IGNORE_CASE),
    Regex("""\bChq\.?\s*(?:No\.?)?\s*[:.\-]?\s*(\d{5,})\b""", RegexOption.IGNORE_CASE)
)
private val anyCreditRe = Regex("""\b(?:received|credited|credit|deposit(?:ed)?|refund|reversal|cashback|reward|interest|int\.?\s*pd|salary|dividend|reimbursement|payment\s+received|neft\s+cr|imps\s+cr|by\s+transfer|by\s+cash)\b|\bCR/|/CR\b|\bCRA/""", RegexOption.IGNORE_CASE)
private val anyDebitRe = Regex("""\b(?:paid|sent|debited|debit|withdrawn?|withdrawal|wdl|purchase|pur|spent|atm|pos|emi|charge|charges|fee|bill\s+payment|recharge|to\s+transfer)\b|\bDR/|/DR\b""", RegexOption.IGNORE_CASE)

private data class FlexDate(val time: Long, val key: String, val range: IntRange)
private data class MoneyTok(val amount: Long, val sign: Int, val drCr: Int, val hasCurrency: Boolean, val range: IntRange)
private data class AnyRow(
    val dayTime: Long, val dateKey: String, val exactTime: Long?, val ref: String, val name: String,
    val amt: Long, val dirHint: Int, val bal: Long?, val isCreditCue: Boolean, val isDebitCue: Boolean
)

private fun parseFlexDateAt(line: String, startOnly: Boolean): FlexDate? {
    fun build(yRaw: Int, m: Int, d: Int, range: IntRange): FlexDate? {
        val y = if (yRaw < 100) 2000 + yRaw else yRaw
        if (m !in 1..12 || d !in 1..31 || y !in 2000..2099) return null
        val c = java.util.Calendar.getInstance().apply {
            clear(); isLenient = false
            set(y, m - 1, d, 0, 0, 0)
        }
        val t = runCatching { c.timeInMillis }.getOrNull() ?: return null
        return FlexDate(t, "%04d%02d%02d".format(java.util.Locale.US, y, m, d), range)
    }
    fun check(rx: Regex, pick: (MatchResult) -> FlexDate?): FlexDate? {
        val m = rx.find(line) ?: return null
        if (startOnly && m.range.first != 0) return null
        return pick(m)
    }
    check(anyDmyAlphaRe) { m ->
        val mon = monthMap[m.groupValues[2].take(3).lowercase()] ?: return@check null
        build(m.groupValues[3].toInt(), mon, m.groupValues[1].toInt(), m.range)
    }?.let { return it }
    check(anyMdyAlphaRe) { m ->
        val mon = monthMap[m.groupValues[1].take(3).lowercase()] ?: return@check null
        build(m.groupValues[3].toInt(), mon, m.groupValues[2].toInt(), m.range)
    }?.let { return it }
    check(anyYmdIsoRe) { m ->
        build(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt(), m.range)
    }?.let { return it }
    check(anyDmyNumRe) { m ->
        build(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt(), m.range)
    }?.let { return it }
    return null
}

private fun extractClockMillis(s: String, dayTime: Long): Pair<Long?, IntRange?> {
    clock.find(s)?.let { m ->
        val fmt = java.text.SimpleDateFormat("yyyyMMdd h:mm a", java.util.Locale.ENGLISH)
        val dayStr = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ENGLISH).format(dayTime)
        val t = runCatching { fmt.parse("$dayStr ${m.groupValues[1]} ${m.groupValues[2].uppercase()}")!!.time }.getOrNull()
        if (t != null) return t to m.range
    }
    anyClock24Re.find(s)?.let { m ->
        val parts = m.groupValues[1].split(':').mapNotNull { it.toIntOrNull() }
        if (parts.size >= 2 && parts[0] in 0..23 && parts[1] in 0..59) {
            val sec = parts.getOrElse(2) { 0 }.coerceIn(0, 59)
            return (dayTime + ((parts[0] * 3600L + parts[1] * 60L + sec) * 1000L)) to m.range
        }
    }
    return null to null
}

private fun extractMoneyTokens(s: String): List<MoneyTok> = anyMoneyRe.findAll(s).mapNotNull { m ->
    val preTag = m.groupValues[1]
    val signStr = m.groupValues[2]
    val cur = m.groupValues[3]
    val num = m.groupValues[4]
    val postTag = m.groupValues[5]
    val hasDec = '.' in num
    val tag = postTag.ifEmpty { preTag }
    if (cur.isEmpty() && !hasDec && tag.isEmpty()) return@mapNotNull null
    if (cur.isEmpty() && !hasDec && num.replace(",", "").length >= 8) return@mapNotNull null   // UPI / UTR number, रकम नहीं
    val p = paise(num) ?: return@mapNotNull null
    val sign = when (signStr) { "-" -> -1; "+" -> 1; else -> 0 }
    val drCr = when {
        tag.startsWith("d", true) -> -1
        tag.startsWith("c", true) -> 1
        else -> 0
    }
    MoneyTok(p, sign, drCr, cur.isNotEmpty(), m.range)
}.toList()

private fun cleanAnyNarration(raw: String): String {
    var s = raw.trim()
    val upi = Regex("""UPI/\d{6,}/(?:\d{2}:\d{2}:\d{2}/)?(?:UPI/)?([^/\s]+(?:@[^/\s]+)?)""", RegexOption.IGNORE_CASE).find(s)
    if (upi != null) return upi.groupValues[1].take(40)
    val xfer = Regex("""\b(?:NEFT|IMPS|RTGS)[-/\s*]+(?:[A-Za-z0-9]{4,}[-/\s*]+)?(.+)$""", RegexOption.IGNORE_CASE).find(s)
    if (xfer != null) s = xfer.groupValues[1]
    s = s.replace(Regex("""^(?:Paid\s+to|Sent\s+to|Payment\s+to|Transfer\s+to|Money\s+sent\s+to|Received\s+from|Refund\s+from|Cashback\s+from|TO\s+TRANSFER[-/\s]*|BY\s+TRANSFER[-/\s]*)\s*""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""(?:UTR|Ref(?:\s*No)?|RRN|Transaction\s*ID|Txn\s*(?:ID|No)|Order\s*ID)\s*[:.\-#/]?\s*[A-Za-z0-9]{4,}\b""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""\b(?:DR|CR|DEBIT|CREDIT)\b""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""\s+\d{6,}$"""), "")
    val cleaned = cleanName(s.trim(' ', '-', '/', ':', ',', '|'))
    return cleaned.ifEmpty { "Bank Transaction" }
}

private fun parseAnyStatement(text: String): List<Entry> =
    parseAnyMultiRow(text).ifEmpty { parseSingleReceipt(text) }

private fun parseAnyMultiRow(text: String): List<Entry> {
    val account = anyAccRe.find(text)?.groupValues?.get(1)?.takeLast(4).orEmpty()
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val chunks = mutableListOf<Pair<FlexDate, MutableList<String>>>()
    var curDate: FlexDate? = null
    var curLines = mutableListOf<String>()

    fun flushChunk() {
        val d = curDate ?: return
        if (curLines.isNotEmpty()) chunks += d to curLines
        curDate = null
        curLines = mutableListOf()
    }

    for (line in lines) {
        if (anyRangeRe.containsMatchIn(line)) {
            flushChunk()
            continue
        }
        if (anyNoiseLineRe.containsMatchIn(line)) {
            if (curDate != null && curLines.any { extractMoneyTokens(it).isNotEmpty() }) flushChunk()
            continue
        }
        val d = parseFlexDateAt(line, startOnly = true)
        if (d != null) {
            val rest = line.removeRange(d.range).trim()
            val curHasMoney = curLines.any { extractMoneyTokens(it).isNotEmpty() }
            if (curDate != null && !curHasMoney && curLines.isEmpty() && rest.isEmpty()) {
                continue
            }
            if (curDate != null && !curHasMoney && rest.isEmpty() && curLines.lastOrNull()?.endsWith("to", true) == true) {
                curLines += line
                continue
            }
            flushChunk()
            curDate = d
            val afterVal = parseFlexDateAt(rest, startOnly = true)?.let { vd -> rest.removeRange(vd.range).trim() } ?: rest
            if (afterVal.isNotEmpty()) curLines += afterVal
        } else if (curDate != null) {
            curLines += line
        }
    }
    flushChunk()
    if (chunks.isEmpty()) return emptyList()

    var openingBal: Long? = null
    val rows = mutableListOf<AnyRow>()

    for ((idx, pair) in chunks.withIndex()) {
        val (d, rawParts) = pair
        val joined = rawParts.joinToString(" ").replace(Regex("""\s+"""), " ").trim()
        if (anyBalRowRe.containsMatchIn(joined)) {
            val toks = extractMoneyTokens(joined)
            val b = toks.lastOrNull()?.let { if (it.drCr < 0) -it.amount else it.amount }
            if (joined.contains("Opening", true) || joined.contains("Brought", true) || joined.contains("B/F", true)) {
                if (openingBal == null && b != null) openingBal = b
            }
            continue
        }

        val (exactTime, clockRange) = extractClockMillis(joined, d.time)
        val noClock = if (clockRange != null) joined.removeRange(clockRange).replace(Regex("""\s+"""), " ").trim() else joined

        val balHint = Regex("""(?:Avail(?:able)?\.?\s*Bal(?:ance)?|Avl\.?\s*Bal|Balance|Bal)\s*[:\-]?\s*([+-]?\s*(?:₹|Rs\.?|INR)?\s*[0-9][0-9,]*(?:\.\d{2})?(?:\s*(?:Cr|Dr))?)\s*$""", RegexOption.IGNORE_CASE).find(noClock)
        val balFromHint = balHint?.let { extractMoneyTokens(it.groupValues[1]).lastOrNull() }?.let { if (it.drCr < 0) -it.amount else it.amount }
        val body = if (balHint != null) noClock.removeRange(balHint.range).trim() else noClock
        val allTokens = extractMoneyTokens(body)
        if (allTokens.isEmpty()) continue

        val tailTokens = mutableListOf<MoneyTok>()
        var endCursor = body.length
        for (tok in allTokens.asReversed()) {
            val gap = body.substring(tok.range.last + 1, endCursor).trim()
            if (gap.isEmpty() || gap.all { it == '-' || it == '|' || it == '/' || it == '(' || it == ')' }) {
                tailTokens.add(0, tok)
                endCursor = tok.range.first
            } else break
        }
        val cols = if (tailTokens.isNotEmpty()) tailTokens else allTokens.filter { it.hasCurrency || it.drCr != 0 || it.sign != 0 }
        if (cols.isEmpty()) continue
        val firstColStart = if (tailTokens.isNotEmpty()) tailTokens.first().range.first else body.length

        var amt = 0L
        var dirHint = 0
        var rowBal: Long? = balFromHint

        when {
            cols.size >= 3 -> {
                val w = cols[cols.size - 3]
                val dep = cols[cols.size - 2]
                val b = cols.last()
                if (rowBal == null) rowBal = if (b.drCr < 0) -b.amount else b.amount
                if (w.amount > 0 && dep.amount == 0L) { amt = w.amount; dirHint = -1 }
                else if (dep.amount > 0 && w.amount == 0L) { amt = dep.amount; dirHint = 1 }
                else if (w.amount > 0) { amt = w.amount; dirHint = w.drCr }
                else if (dep.amount > 0) { amt = dep.amount; dirHint = dep.drCr }
            }
            cols.size == 2 && balFromHint == null -> {
                val a = cols[0]
                val b = cols[1]
                if (a.amount == 0L && b.amount > 0L && b.drCr == 0) {
                    amt = b.amount; dirHint = 1
                } else if (b.amount == 0L && a.amount > 0L && a.drCr == 0) {
                    amt = a.amount; dirHint = -1
                } else {
                    amt = a.amount
                    dirHint = if (a.sign != 0) a.sign else a.drCr
                    rowBal = if (b.drCr < 0) -b.amount else b.amount
                }
            }
            else -> {
                val a = cols.first()
                amt = a.amount
                dirHint = if (a.sign != 0) a.sign else a.drCr
            }
        }
        if (amt <= 0L) continue

        val narrRaw = body.substring(0, firstColStart).let {
            if (tailTokens.isEmpty()) it.replace(anyMoneyRe, " ") else it
        }
        val name = if (narrRaw.contains("ATM", true) && !narrRaw.contains("PAYTM", true)) "ATM Cash" else cleanAnyNarration(narrRaw)
        val extractedRef = anyRefExtractors.firstNotNullOfOrNull { rx -> rx.find(noClock)?.groupValues?.get(1) }
        val ref = extractedRef ?: "PDF-${d.key}-$amt-$idx"

        rows += AnyRow(
            d.time, d.key, exactTime, ref, name, amt, dirHint, rowBal,
            anyCreditRe.containsMatchIn(noClock), anyDebitRe.containsMatchIn(noClock)
        )
    }

    if (rows.isEmpty()) return emptyList()

    var fwdMatches = 0
    var revMatches = 0
    for (i in 1 until rows.size) {
        val prevB = rows[i - 1].bal ?: continue
        val curB = rows[i].bal ?: continue
        if (prevB - rows[i].amt == curB || prevB + rows[i].amt == curB) fwdMatches++
        if (prevB - rows[i - 1].amt == curB || prevB + rows[i - 1].amt == curB) revMatches++
    }
    val reverse = revMatches > fwdMatches || (revMatches > 0 && rows.first().dayTime > rows.last().dayTime && fwdMatches == 0)

    val signedAmounts = LongArray(rows.size)
    if (reverse) {
        for (i in rows.indices) {
            val r = rows[i]
            val nextB = if (i + 1 < rows.size) rows[i + 1].bal else openingBal
            val dir = when {
                r.bal != null && nextB != null && nextB - r.amt == r.bal -> -1
                r.bal != null && nextB != null && nextB + r.amt == r.bal -> 1
                r.dirHint != 0 -> r.dirHint
                r.isCreditCue && !r.isDebitCue -> 1
                else -> -1
            }
            signedAmounts[i] = if (dir > 0) r.amt else -r.amt
        }
    } else {
        var prevB = openingBal
        for (i in rows.indices) {
            val r = rows[i]
            val dir = when {
                prevB != null && r.bal != null && prevB!! - r.amt == r.bal -> -1
                prevB != null && r.bal != null && prevB!! + r.amt == r.bal -> 1
                r.dirHint != 0 -> r.dirHint
                r.isCreditCue && !r.isDebitCue -> 1
                else -> -1
            }
            if (r.bal != null) prevB = r.bal
            signedAmounts[i] = if (dir > 0) r.amt else -r.amt
        }
    }

    val resolvedTimes = LongArray(rows.size)
    for (i in rows.indices) {
        val r = rows[i]
        var t = r.exactTime
        if (t == null) {
            val prevT = if (i > 0 && rows[i - 1].dateKey == r.dateKey) resolvedTimes[i - 1] else null
            val nextT = ((i + 1) until rows.size).firstOrNull { rows[it].dateKey == r.dateKey && rows[it].exactTime != null }?.let { rows[it].exactTime }
            t = when {
                prevT != null && nextT != null -> if (nextT > prevT + 2000L) (prevT + nextT) / 2 else prevT + 1000L
                prevT != null -> if (reverse) maxOf(r.dayTime + 60_000L, prevT - 60_000L) else minOf(prevT + 60_000L, r.dayTime + 86_399_000L)
                nextT != null -> if (reverse) minOf(nextT + 60_000L, r.dayTime + 86_399_000L) else maxOf(r.dayTime + 60_000L, nextT - 60_000L)
                else -> r.dayTime + 12 * 3600_000L
            }
        }
        resolvedTimes[i] = t
    }

    return rows.indices.map { i ->
        val r = rows[i]
        Entry(r.ref, r.name, signedAmounts[i], resolvedTimes[i], account, r.bal)
    }.distinctBy { it.ref to (it.amount >= 0) }
}

private val receiptCueRe = Regex("""(?:₹|Rs\.?|INR|\b(?:Withdrawal|Dispensed|Amount\s*Paid|Total\s*Paid|Grand\s*Total|Paid|Debited|Credited|ATM|Invoice|Receipt)\b)""", RegexOption.IGNORE_CASE)
private val receiptAmtLabelRe = Regex("""\b(?:Withdrawal|Dispensed|Total\s*Paid|Amount\s*Paid|Grand\s*Total|Net\s*(?:Amount|Payable)|Total\s*Amount|Debited|Credited|Received|Paid|Amount|Total)\b""", RegexOption.IGNORE_CASE)
private val receiptSkipLineRe = Regex("""\b(?:Avail\.?\s*Bal|Avl\.?\s*Bal|Available\s*Balance|Closing\s*Balance|Opening\s*Balance|Sub\s*Total|Subtotal|CGST|SGST|IGST|GST|Tax|Discount|MRP|Saving)\b""", RegexOption.IGNORE_CASE)
private val receiptMerchantRe = Regex("""^(?:Merchant|Payee|Paid\s+to|Sent\s+to|Transferred\s+to|Billed\s+by|Shop|Store|Vendor|From)\s*[:\-]\s*(.+)$""", RegexOption.IGNORE_CASE)
private val receiptGenericHeaderRe = Regex("""^(?:Tax\s+Invoice|Invoice|Receipt|Payment\s+Receipt|Customer\s+Advice|ATM\s+Advice|Mini\s+Statement|Transaction\s+Receipt|Date|Time|Card|A/C|Account)""", RegexOption.IGNORE_CASE)

private fun parseSingleReceipt(text: String): List<Entry> {
    if (!receiptCueRe.containsMatchIn(text)) return emptyList()
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val date = lines.firstOrNull { it.contains("Date", true) }?.let { parseFlexDateAt(it, startOnly = false) }
        ?: lines.firstNotNullOfOrNull { if (!anyRangeRe.containsMatchIn(it)) parseFlexDateAt(it, startOnly = false) else null }
        ?: return emptyList()
    val time = lines.firstOrNull { it.contains("Time", true) }?.let { extractClockMillis(it, date.time).first }
        ?: lines.firstNotNullOfOrNull { extractClockMillis(it, date.time).first }
        ?: (date.time + 12 * 3600_000L)

    var bal: Long? = null
    val candidates = mutableListOf<Pair<Int, MoneyTok>>()
    for (line in lines) {
        val toks = extractMoneyTokens(line).filter { it.amount > 0 }
        if (toks.isEmpty()) continue
        if (Regex("""\b(?:Avail\.?\s*Bal|Avl\.?\s*Bal|Available\s*Balance|Balance)\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)) {
            if (bal == null) bal = toks.last().let { if (it.drCr < 0) -it.amount else it.amount }
            continue
        }
        if (receiptSkipLineRe.containsMatchIn(line)) continue
        val score = (if (receiptAmtLabelRe.containsMatchIn(line)) 4 else 0) + (if (toks.last().hasCurrency) 2 else 0)
        toks.forEach { candidates += score to it }
    }
    val chosen = candidates.maxWithOrNull(compareBy<Pair<Int, MoneyTok>> { it.first }.thenBy { it.second.amount })?.second ?: return emptyList()
    val isCredit = chosen.sign > 0 || chosen.drCr > 0 || (anyCreditRe.containsMatchIn(text) && !anyDebitRe.containsMatchIn(text))
    val amount = if (isCredit) chosen.amount else -chosen.amount

    val account = anyAccRe.find(text)?.groupValues?.get(1)?.takeLast(4).orEmpty()
    val ref = anyRefExtractors.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) } ?: "RCPT-${date.key}-${chosen.amount}"
    val name = when {
        text.contains("ATM", true) && !text.contains("PAYTM", true) -> "ATM Cash"
        else -> lines.firstNotNullOfOrNull { receiptMerchantRe.find(it)?.groupValues?.get(1)?.trim() }?.let(::cleanName)
            ?: lines.firstOrNull { l -> l.length in 3..40 && l.any(Char::isLetter) && !receiptGenericHeaderRe.containsMatchIn(l) && parseFlexDateAt(l, false) == null && extractMoneyTokens(l).isEmpty() }?.let(::cleanName)
            ?: "PDF Expense"
    }
    return listOf(Entry(ref, name, amount, time, account, bal))
}

/* ---------- Mini statement: "1. ₹ 28.00 Credited for , UPI/793099434528/18:13:57/UPI/7413913352 2026-12-13" ----------
 * Bank of Baroda (WhatsApp / chatbot / SMS), और ऐसे ही "रकम + Credited/Debited + narration + तारीख" वाली सूचियाँ.
 * Screenshot का OCR text भी चलता है: ₹ चिन्ह बिगड़ सकता है, तारीख़ दो लाइन में टूट सकती है. */
private const val MINI_CUR = """\S{0,3}?"""
private const val MINI_DIR = """(?:Credited|Debited|Credit|Debit|Cr|Dr)"""
private val miniStartRe = Regex("""(?<!\d)\d{1,2}\s*[.)]\s*$MINI_CUR\s*[0-9][0-9,]*\.\d{1,2}\s*/?-?\s*$MINI_DIR\b""", RegexOption.IGNORE_CASE)
private val miniItemRe = Regex(
    """(?<!\d)(\d{1,2})\s*[.)]\s*$MINI_CUR\s*([0-9][0-9,]*\.\d{1,2})\s*/?-?\s*($MINI_DIR)\b\s*(?:for|to|by|from)?\s*[,:\-]?\s*(.*?)\s*(\d{4}[-/]\d{2}[-/]\d{2}|\d{2}[-/]\d{2}[-/]\d{4})(?=\s+\d{1,2}\s*[.)]\s*$MINI_CUR\s*[0-9][0-9,]*\.\d{1,2}\s*/?-?\s*$MINI_DIR\b|\s*$)""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)
private val miniBalRe = Regex("""(?:Available|Avl\.?|Effective|Current|Closing|Ledger)\s*Bal(?:ance)?\s*(?:is|:|-)?\s*$MINI_CUR\s*([0-9][0-9,]*(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
private val miniAccRe = Regex("""(?:ending\s+with|ending|ends\s+with|a/?c(?:count)?(?:\s*no\.?)?|acct?)\s*[:\-]?\s*[Xx*.\s]*(\d{4})\b""", RegexOption.IGNORE_CASE)

private fun miniClean(text: String): String = text
    .replace('\u00a0', ' ')
    .replace(Regex("""\s+"""), " ")
    .replace(Regex("""(\d)\s*-\s+(\d)"""), "$1-$2")      // "2026- 12-13" -> "2026-12-13"
    .replace(Regex("""(\d)\s+-(\d)"""), "$1-$2")
    .replace(Regex("""\s*/\s*(?=[A-Za-z0-9])"""), "/")   // narration जो "UPI/ 4523" में टूटा हो
    .trim()

fun looksLikeMiniStatement(text: String): Boolean = miniStartRe.findAll(miniClean(text)).take(2).count() >= 1 &&
    Regex("""(?:Credited|Debited|\bCr\b|\bDr\b)""", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
    !bobHeaderRe.containsMatchIn(text)

fun parseMiniStatement(text: String): List<Entry> {
    val flat = miniClean(text)
    val account = miniAccRe.find(flat)?.groupValues?.get(1).orEmpty()
    val topBalance = miniBalRe.find(flat)?.let { paise(it.groupValues[1]) }
    class Row(val amount: Long, val ref: String, val name: String, val time: Long, val dateOnly: Boolean)
    val rows = mutableListOf<Row>()
    for (m in miniItemRe.findAll(flat)) {
        val amt = paise(m.groupValues[2]) ?: continue
        if (amt <= 0) continue
        val credit = m.groupValues[3].startsWith("cr", true)
        val narration = m.groupValues[4].trim().trim(',', ' ')
        val dateRaw = m.groupValues[5].replace('/', '-')
        val iso = Regex("""(\d{4})-(\d{2})-(\d{2})""").matchEntire(dateRaw)
        val dmy = Regex("""(\d{2})-(\d{2})-(\d{4})""").matchEntire(dateRaw)
        val (y, mo, d) = when {
            iso != null -> Triple(iso.groupValues[1], iso.groupValues[2], iso.groupValues[3])
            dmy != null -> Triple(dmy.groupValues[3], dmy.groupValues[2], dmy.groupValues[1])
            else -> continue
        }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ENGLISH)
        val dayStart = runCatching { fmt.parse("$y-$mo-$d 00:00:00")!!.time }.getOrNull() ?: continue

        var ref = ""
        var name = ""
        var clockStr = ""
        val upi = Regex("""^UPI/(?:(?:CR|DR)/)?(\d{6,})/(?:(\d{2}:\d{2}:\d{2})/)?(.*)$""", RegexOption.IGNORE_CASE).matchEntire(narration)
        if (upi != null) {
            ref = upi.groupValues[1]
            clockStr = upi.groupValues[2]
            val tail = upi.groupValues[3]
            name = when {
                tail.startsWith("REVERSAL", true) -> { ref = "$ref-REV"; "UPI Reversal" }
                tail.startsWith("UPI/", true) -> tail.substring(4).substringBefore('/')
                else -> tail.substringBefore('/')
            }.trim().take(40).ifEmpty { "UPI" }
        } else {
            val neft = bobNeftRe.matchEntire(narration)
            val cra = bobCraRe.matchEntire(narration)
            when {
                neft != null -> { ref = neft.groupValues[1]; name = cleanName(neft.groupValues[2]) }
                cra != null -> { ref = "CRA-${cra.groupValues[1]}"; name = "Refund / Reversal" }
                narration.startsWith("ATM", true) -> name = "ATM Cash"
                narration.contains("Int.Pd", true) || narration.contains("interest", true) -> name = "Bank Interest"
                else -> name = cleanName(narration).ifEmpty { "Bank transaction" }
            }
        }
        val exact = if (clockStr.isNotEmpty()) runCatching { fmt.parse("$y-$mo-$d $clockStr")!!.time }.getOrNull() else null
        rows += Row(if (credit) amt else -amt, ref, name, exact ?: (dayStart + 12 * 3600_000L), exact == null)
    }
    if (rows.isEmpty()) return emptyList()
    // बैंक सबसे नई entry ऊपर रखता है; उल्टा क्रम हो तो पलट दो
    val newestFirst = rows.first().time >= rows.last().time
    val ordered = if (newestFirst) rows else rows.reversed()
    val n = ordered.size
    var running = topBalance
    val out = ArrayList<Entry>(n)
    for ((i, r) in ordered.withIndex()) {
        // बिना घड़ी वाली entries का क्रम बना रहे
        val t = if (r.dateOnly) r.time + (n - i) * 60_000L else r.time
        val ref = r.ref.ifEmpty { "MINI-${t}-${r.amount}" }
        out += Entry(ref, r.name, r.amount, t, account, running)
        running = running?.minus(r.amount)
    }
    return out.distinctBy { it.ref to (it.amount >= 0) }
}

/** statement की वो entries जो app में नहीं हैं (UTR से, या उसी रकम की 10 मिनट के अंदर वाली entry से मिलान) */
fun notInApp(entries: List<Entry>, txs: List<Tx>): List<Entry> {
    val refSigns = txs.filter { it.ref.isNotEmpty() }.map { it.ref to (it.amount >= 0) }.toSet()
    val loose = txs.filter { it.ref.isEmpty() }.toMutableList()
    return entries.filter { e ->
        val sign = e.amount >= 0
        val baseRef = e.ref.removeSuffix("-REV").removePrefix("CRA-")
        if ((e.ref to sign) in refSigns || (baseRef != e.ref && (baseRef to sign) in refSigns)) return@filter false
        val same = loose.firstOrNull {
            it.amount == e.amount && (
                Math.abs(it.time - e.time) <= 600_000 ||
                (e.balance != null && it.balance == e.balance && Math.abs(it.time - e.time) <= 86_400_000)
            )
        }
        if (same != null) loose.remove(same)
        same == null
    }
}

private val alertPatterns = listOf(
    true to Regex("""(?:you\s+)?(?:paid|sent|transferred|debited)\s+(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)\s+(?:to|at)\s+(.+)""", RegexOption.IGNORE_CASE),
    true to Regex("""(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)\s+(?:paid|sent|debited)\s+(?:to|at|via)\s+(.+)""", RegexOption.IGNORE_CASE),
    true to Regex("""(?:paid|sent)\s+to\s+(.+?)\s+(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE),
    false to Regex("""(?:you\s+)?(?:received|credited|got|refund\s+of|cashback\s+of)\s+(?:with\s+)?(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)\s+(?:from|by|in)\s+(.+)""", RegexOption.IGNORE_CASE),
    false to Regex("""(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)\s+(?:received|credited)\s+(?:from|in)\s+(.+)""", RegexOption.IGNORE_CASE),
    false to Regex("""received\s+(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE),
)

private const val ALERT_AMT = """(?:Rs\.?|₹|INR)\s*([0-9][0-9,]*(?:\.\d{1,2})?)"""
/** (debit?, regex, रकम का group, नाम का group; 0 = नाम नहीं), ऊपर के सख़्त patterns के बाद आज़माए जाते हैं */
private val looseAlerts = listOf(
    Triple(false, Regex("""^(?:.*?[:\-]\s*)?([A-Za-z][A-Za-z0-9 .&'_@\-]{1,40}?)\s+(?:has\s+)?(?:just\s+)?(?:paid|sent)\s+you\s+$ALERT_AMT""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)), 2 to 1),
    Triple(false, Regex("""(?:payment|money|amount)\s+(?:of\s+)?$ALERT_AMT\s+(?:has\s+been\s+|was\s+)?(?:received|credited)(?:\s+(?:from|by)\s+(.+))?""", RegexOption.IGNORE_CASE), 1 to 2),
    Triple(false, Regex("""$ALERT_AMT\s+(?:has\s+been\s+|was\s+|is\s+)?(?:credited|deposited|received)(?:\s+(?:from|by)\s+(.+))?""", RegexOption.IGNORE_CASE), 1 to 2),
    Triple(false, Regex("""(?:credited|deposited)\s+(?:with\s+)?$ALERT_AMT(?:.*?\s+(?:from|by)\s+(.+))?""", RegexOption.IGNORE_CASE), 1 to 2),
    Triple(true, Regex("""payment\s+(?:of\s+)?$ALERT_AMT\s+(?:to|at|for)\s+(.+?)\s+(?:is\s+|was\s+)?(?:successful|completed|done)""", RegexOption.IGNORE_CASE), 1 to 2),
    Triple(true, Regex("""payment\s+(?:of\s+)?$ALERT_AMT\s+(?:is\s+)?(?:successful|completed|done)""", RegexOption.IGNORE_CASE), 1 to 0),
    Triple(true, Regex("""$ALERT_AMT\s+(?:has\s+been\s+|was\s+)?(?:debited|deducted|spent|withdrawn)(?:\s+(?:to|at|for)\s+(.+))?""", RegexOption.IGNORE_CASE), 1 to 2),
    Triple(true, Regex("""(?:you\s+)?(?:have\s+)?(?:paid|sent)\s+$ALERT_AMT(?!\s+(?:to|at)\b)""", RegexOption.IGNORE_CASE), 1 to 0),
)

/** ऑफ़र, मांगे गए पैसे, असफल या बाकी payments असली लेन-देन नहीं हैं */
private val alertJunkRe = Regex("""\b(?:requested|requesting|collect\s+request|requests?\s+you|failed|declined|unsuccessful|pending|otp|offer|won|claim|expires?|expiring|apply\s+now|get\s+(?:up\s*to|flat|upto)|will\s+be\s+(?:debited|credited|deducted)|due\s+(?:on|date|by)|minimum\s+due|reminder|autopay)\b""", RegexOption.IGNORE_CASE)

private val alertNameSplit = Regex("""\s+(?:successfully|successful|via|using|on|is|from\s+your|into|credited|debited|received|to\s+your|in\s+your|a/c|ac|account)\b|[.!|\n]""", RegexOption.IGNORE_CASE)

/** payment app की notification -> (रकम paise में, भुगतान ऋणात्मक) और नाम */
fun parseAppAlert(text: String): Pair<Long, String>? {
    if (alertJunkRe.containsMatchIn(text)) return null
    for ((idx, pair) in alertPatterns.withIndex()) {
        val (debit, rx) = pair
        val m = rx.find(text) ?: continue
        val amtRaw = if (idx == 2) m.groupValues[2] else m.groupValues[1]
        val whoRaw = when (idx) {
            2 -> m.groupValues[1]
            5 -> "Money received"
            else -> m.groupValues[2]
        }
        val amount = paise(amtRaw.trimEnd('.')) ?: continue
        val name = whoRaw.split(alertNameSplit)[0].trim()
        if (amount > 0 && name.length >= 2) return (if (debit) -amount else amount) to name.take(40)
    }
    for ((debit, rx, groups) in looseAlerts) {
        val m = rx.find(text) ?: continue
        val amount = paise(m.groupValues[groups.first].trimEnd('.')) ?: continue
        if (amount <= 0) continue
        val who = if (groups.second == 0) "" else m.groupValues.getOrNull(groups.second).orEmpty().split(alertNameSplit)[0].trim()
        val name = who.takeIf { it.length >= 2 } ?: if (debit) "Payment" else "Money received"
        return (if (debit) -amount else amount) to name.take(40)
    }
    return null
}

/** एक ही रकम का, 10 मिनट के अंदर, बिना नाम वाला ठीक एक payment हो तभी जोड़ो */
fun matchAlert(txs: List<Tx>, names: Map<String, String>, amount: Long, time: Long): Tx? =
    txs.filter { it.amount == amount && it.party.isNotEmpty() && Math.abs(it.time - time) <= 600_000 && findName(names, it.party) == null }.singleOrNull()

/* ---------- दुकान के नाम से category. ऊपर वाला पहले जीतता है ---------- */
private val shopWords = listOf(
    "Petrol" to "petrol\\w*|petroleum|petro point|fuel\\w*|filling station|service station|hpcl|bpcl|indian ?oil|iocl",
    "Sehat" to "medical\\w*|medicos?|medicine\\w*|pharma\\w*|chemist\\w*|hospital|clinic|diagnostic\\w*|dental|doctor|dr|health ?care|path ?lab\\w*|optical\\w*",
    "Recharge" to "recharge\\w*|airtel|jio|vodafone|vi prepaid|bsnl|broadband",
    "Bill" to "electricity|vidyut|jvvnl|discom|gas agency|indane|water supply|insurance",
    "Study" to "stationer\\w*|stationar\\w*|book\\w*|photo ?stat|xerox|print\\w*|college|university|school|academy|coaching|classes|institute|library|made ?easy\\w*",
    "Travel" to "irctc|railway\\w*|metro|uber|ola|rapido|auto|cab|taxi|travels?|roadways|rsrtc|bus|parking|toll|fastag",
    "Fun" to "cinema\\w*|cinepolis|pvr|inox|movie\\w*|bookmyshow|gaming|game zone|netflix|spotify|hotstar",
    "Chai" to "chai\\w*|chay|tea|tea ?stall|coffee|juice\\w*|lassi|shake\\w*",
    "Canteen" to "canteen|mess|tiffin",
    "Nashta" to "puchka|pani ?puri|golgapp?a|nashta|poha|samosa|kachori\\w*|kurkure|chips|namkeen|biscuits?|maggi|chh?ole|upma|idli|dosa|vada ?pav|chaat|chat bhandar|bhature|paratha\\w*|momos?|sandwich\\w*",
    "Food" to "restaurant\\w*|resturant|\\w*cafe|treat house|bekary|bekery|bite|pav bhaji|burger|bargar|mawa|hotel|dhaba|bhojanalay\\w*|food\\w*|kitchen|cafe|caf\\u00e9|pizza\\w*|burger\\w*|biryani|sweets?|misthan|mishthan|bakery|bakers?|dairy|ice ?cream|kulfi|zomato|swiggy|dominos|chinese|rasoi|bhoj",
    "Sabzi" to "sabz?i\\w*|sabji|vegetable\\w*|fruit\\w*",
    "Shopping" to "garment\\w*|cloth\\w*|fashion\\w*|collection\\w*|textile\\w*|boutique|shoe\\w*|footwear|amazon|flipkart|meesho|myntra|electronics?|mobile\\w*|jewell?er\\w*|cosmetic\\w*|gift\\w*|hardware|furniture|emporium|salo+n|saloon|parlou?r",
    "Grocery" to "kirana|kiryana|grocer\\w*|general store|departmental|super ?market|super ?marts?|mart|provision\\w*|traders?|trading|milk|store|stores|bhandar|blinkit|zepto|bigbasket|dmart",
).map { it.first to Regex("\\b(?:${it.second})\\b", RegexOption.IGNORE_CASE) }

/** "Sharma Kirana Store" -> Grocery. पहचान न हो तो "" (अंदाज़ा नहीं लगाते) */
fun nameCategory(name: String): String {
    // UPI id में शब्द . _ - से जुड़े होते हैं
    val words = name.substringBefore('@').replace(Regex("[._\\-]+"), " ")
    return shopWords.firstOrNull { it.second.containsMatchIn(words) }?.first.orEmpty()
}

/* ---------- गोलियों को पास-पास, बीच में जमाना ---------- */
data class Circle(val x: Float, val y: Float, val r: Float)

/** बड़ी से छोटी radius दो; हर गोली पहले वाली दो गोलियों को छूती हुई, बीच के सबसे पास बैठती है */
fun packCircles(radii: List<Float>, gap: Float): List<Circle> {
    val placed = mutableListOf<Circle>()
    fun free(x: Float, y: Float, r: Float) = placed.none { kotlin.math.hypot(x - it.x, y - it.y) < r + it.r + gap - 0.01f }
    for (r in radii) {
        if (placed.isEmpty()) { placed += Circle(0f, 0f, r); continue }
        if (placed.size == 1) { placed += Circle(placed[0].r + r + gap, 0f, r); continue }
        val spots = mutableListOf<Circle>()
        for (i in placed.indices) for (j in i + 1 until placed.size) {
            val a = placed[i]
            val b = placed[j]
            val ra = a.r + r + gap
            val rb = b.r + r + gap
            val d = kotlin.math.hypot(b.x - a.x, b.y - a.y)
            if (d > ra + rb || d == 0f) continue
            val along = (ra * ra - rb * rb + d * d) / (2 * d)
            val off = kotlin.math.sqrt((ra * ra - along * along).coerceAtLeast(0f))
            val mx = a.x + along * (b.x - a.x) / d
            val my = a.y + along * (b.y - a.y) / d
            for (side in listOf(1f, -1f)) {
                val x = mx + side * off * (b.y - a.y) / d
                val y = my - side * off * (b.x - a.x) / d
                if (free(x, y, r)) spots += Circle(x, y, r)
            }
        }
        // चौड़ा गुच्छा बने, लंबा नहीं
        val cx = placed.sumOf { (it.x * it.r * it.r).toDouble() } / placed.sumOf { (it.r * it.r).toDouble() }
        placed += spots.minByOrNull { (it.x - cx) * (it.x - cx) + 2.2 * it.y * it.y }
            ?: Circle(placed.maxOf { it.x + it.r } + r + gap, 0f, r)
    }
    return placed
}

/* ---------- बचत: limit, महीने का अंदाज़ा, हफ़्ते की report ---------- */

/** limit की अवधि. सब calendar के हिसाब से: हफ़्ता सोमवार से, 15 दिन = 1–15 और 16–आख़िर */
val periods = linkedMapOf("1W" to "1 week", "15D" to "15 days", "1M" to "1 month", "2M" to "2 months", "3M" to "3 months", "6M" to "6 months", "1Y" to "1 year")

data class Limit(val amount: Long, val period: String = "1M")

/** "Chai=400:1W;Food=3000" */
fun parseLimits(s: String): Map<String, Limit> = s.split(';').mapNotNull {
    val value = it.substringAfter('=', "")
    val rupees = value.substringBefore(':').toLongOrNull()
    if (rupees == null || rupees <= 0) null
    else it.substringBefore('=') to Limit(rupees * 100, value.substringAfter(':', "1M").takeIf { p -> p in periods } ?: "1M")
}.toMap()

fun writeLimits(m: Map<String, Limit>) = m.entries.joinToString(";") { "${it.key}=${it.value.amount / 100}:${it.value.period}" }

fun periodStart(period: String, now: Long): Long {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = now
    c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0); c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0)
    if (period == "1W") {
        c.add(java.util.Calendar.DATE, -((c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7))
        return c.timeInMillis
    }
    if (period == "15D") {
        c.set(java.util.Calendar.DAY_OF_MONTH, if (c.get(java.util.Calendar.DAY_OF_MONTH) > 15) 16 else 1)
        return c.timeInMillis
    }
    val months = when (period) { "2M" -> 2; "3M" -> 3; "6M" -> 6; "1Y" -> 12; else -> 1 }
    c.set(java.util.Calendar.DAY_OF_MONTH, 1)
    c.set(java.util.Calendar.MONTH, c.get(java.util.Calendar.MONTH) / months * months)
    return c.timeInMillis
}

val groups = linkedMapOf(
    "Food & drinks" to listOf("Food", "Nashta", "Chai", "Canteen", "Sabzi", "Grocery"),
    "Living" to listOf("Bill", "Recharge", "Sehat", "Study", "Family"),
    "Travel" to listOf("Travel", "Petrol"),
    "Fun & shopping" to listOf("Shopping", "Fun", "Friends"),
)
fun groupOf(category: String) = groups.entries.firstOrNull { category in it.value }?.key ?: "Other"

/** category -> खर्च, [from, to) के बीच. Loan खर्च नहीं है। */
fun categorySpend(txs: List<Tx>, from: Long, to: Long): Map<String, Long> =
    txs.filter { it.time >= from && it.time < to && it.amount < 0 && it.category != "Loan" && !it.skip }
        .groupBy { it.category.ifEmpty { "Other" } }.mapValues { e -> -e.value.sumOf { it.amount } }

/** महीने के 1–7, 8–14, 15–21, 22–28, 29– वाले हफ़्ते */
fun monthWeeks(txs: List<Tx>, from: Long, to: Long): List<Long> {
    val out = mutableListOf<Long>()
    var a = from
    while (a < to) {
        val b = minOf(to, java.util.Calendar.getInstance().apply { timeInMillis = a; add(java.util.Calendar.DATE, 7) }.timeInMillis)
        out += spent(txs.filter { it.time >= a && it.time < b })
        a = b
    }
    return out
}

data class PlanLine(val category: String, val usual: Long, val plan: Long)

/**
 * आम महीने के खर्च से budget का प्लान: ज़रूरी चीज़ें जैसी हैं वैसी, बाकी budget के हिसाब से घटें या बढ़ें
 * (ज़्यादा से ज़्यादा 70% कटौती और 25% बढ़त).
 */
fun makePlan(usual: Map<String, Long>, budget: Long): List<PlanLine> {
    val lines = usual.filter { it.value > 0 }.entries.sortedByDescending { it.value }
    val fixed = lines.filter { it.key in needs }.sumOf { it.value }
    val wants = lines.filter { it.key !in needs }.sumOf { it.value }
    val factor = if (budget <= 0) 0.9 else if (wants == 0L) 1.0 else ((budget - fixed).toDouble() / wants).coerceIn(0.3, 1.25)
    return lines.map { PlanLine(it.key, it.value, if (it.key in needs) it.value else (it.value * factor).toLong() / 1000 * 1000) }
}

fun spentIn(txs: List<Tx>, category: String, from: Long): Long =
    -txs.filter { it.time >= from && it.amount < 0 && it.category == category && !it.skip }.sumOf { it.amount }

/** projected = इसी रफ़्तार से महीने का कुल; perDay = budget में रहने के लिए आज से रोज़ कितना (budget न हो तो null) */
data class Forecast(val projected: Long, val perDay: Long?, val daysLeft: Int)

fun forecast(spentSoFar: Long, budget: Long, day: Int, days: Int): Forecast {
    val left = days - day + 1
    return Forecast(spentSoFar * days / day, if (budget > 0) (budget - spentSoFar).coerceAtLeast(0) / left else null, left)
}

/** इन पर कटौती की सलाह नहीं देते */
private val needs = setOf("Bill", "Sehat", "Family", "Other", "Loan", "Refund", "Income", "Study")

data class Weekly(val now: Long, val before: Long, val rose: String?, val roseBy: Long, val cut: String?, val cutSaves: Long)

/** पिछले 7 दिन बनाम उससे पहले के 7 दिन. cut = सबसे बड़ा "चाहत" वाला खर्च, आधा करने पर महीने की बचत */
fun weekly(txs: List<Tx>, at: Long): Weekly {
    val week = 7 * 86_400_000L
    val current = txs.filter { it.time > at - week && it.time <= at }
    val previous = txs.filter { it.time > at - 2 * week && it.time <= at - week }
    fun by(l: List<Tx>) = l.filter { it.amount < 0 && !it.skip && it.category.isNotEmpty() && it.category !in needs }.groupBy { it.category }.mapValues { e -> -e.value.sumOf { it.amount } }
    val a = by(current)
    val b = by(previous)
    val rose = a.map { it.key to it.value - (b[it.key] ?: 0) }.filter { it.second > 0 }.maxByOrNull { it.second }
    val cut = a.maxByOrNull { it.value }
    return Weekly(spent(current), spent(previous), rose?.first, rose?.second ?: 0, cut?.key, (cut?.value ?: 0) * 30 / 7 / 2)
}

/** अगला रविवार hour:00 */
fun nextSunday(now: Long, hour: Int): Long {
    var t = nextAt(now, hour, 0)
    val c = java.util.Calendar.getInstance()
    while (true) {
        c.timeInMillis = t
        if (c.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.SUNDAY) return t
        t = nextAt(t, hour, 0)
    }
}

/* ---------- किसी payment के बाद पैसा कहाँ गया ---------- */
data class Step(val tx: Tx, val left: Long)

/** उसी account के बाद वाले लेन-देन, पुराने से नए. left = उस रकम में से कितना बचा (खर्च घटाकर, 0 से नीचे नहीं) */
fun trail(txs: List<Tx>, start: Tx): List<Step> {
    var left = Math.abs(start.amount)
    return txs.filter { it.account == start.account && (it.time > start.time || (it.time == start.time && it.id > start.id)) }
        .sortedWith(compareBy<Tx>({ it.time }, { it.id }))
        .map { if (it.amount < 0) left = (left + it.amount).coerceAtLeast(0); Step(it, left) }
}

data class CatSlice(val category: String, val amount: Long, val count: Int)
data class TrailStep(val tx: Tx, val excluded: Boolean, val runningNet: Long, val runningLeft: Long)
data class TrailSummary(
    val added: Long, val addedCount: Int,
    val deducted: Long, val deductedCount: Int,
    val net: Long, val poolLeft: Long,
    val categories: List<CatSlice>,
    val steps: List<TrailStep>
)

fun sameAccount(a: String, b: String): Boolean =
    a == b || (a.isNotEmpty() && b.isNotEmpty() && ((a.length < 4 && b.endsWith(a)) || (b.length < 4 && a.endsWith(b))))

/** चुने transaction से ठीक पहले उस account में कितना balance था (bank SMS के balance से हिसाब) */
fun previousBalance(txs: List<Tx>, start: Tx): Long? {
    if (start.balance != null) return (start.balance - start.amount).coerceAtLeast(0L)
    val ordered = txs.filter { sameAccount(it.account, start.account) }.sortedWith(inOrder)
    val idx = ordered.indexOfFirst { it.id == start.id && it.time == start.time }
    if (idx < 0) return null
    val beforeAnchor = ordered.take(idx).lastOrNull { it.balance != null }
    if (beforeAnchor != null) {
        val anchorIdx = ordered.indexOf(beforeAnchor)
        val delta = ordered.subList(anchorIdx + 1, idx).sumOf { it.amount }
        return (beforeAnchor.balance!! + delta).coerceAtLeast(0L)
    }
    val afterAnchor = ordered.drop(idx + 1).firstOrNull { it.balance != null } ?: return null
    val afterIdx = ordered.indexOf(afterAnchor)
    val delta = ordered.subList(idx, afterIdx + 1).sumOf { it.amount }
    return (afterAnchor.balance!! - delta).coerceAtLeast(0L)
}

fun trailCategory(tx: Tx): String = tx.category.ifEmpty { nameCategory(tx.party).ifEmpty { "Other" } }

fun summarizeTrail(start: Tx, after: List<Tx>, excluded: Set<Long>, openingBalance: Long = 0L): TrailSummary {
    var added = 0L
    var addedCount = 0
    var deducted = 0L
    var deductedCount = 0
    val catTotals = linkedMapOf<String, Pair<Long, Int>>()
    val out = ArrayList<TrailStep>(after.size)
    val base = when {
        start.amount > 0 -> openingBalance + start.amount
        openingBalance > 0 -> (openingBalance + start.amount).coerceAtLeast(0L)
        else -> 0L
    }
    val trackLeft = start.amount > 0 || openingBalance > 0
    for (tx in after.sortedWith(inOrder)) {
        val isEx = tx.id in excluded
        if (!isEx) {
            if (tx.amount > 0) {
                added += tx.amount
                addedCount++
            } else if (tx.amount < 0) {
                val spend = -tx.amount
                deducted += spend
                deductedCount++
                val cat = trailCategory(tx)
                val prev = catTotals[cat]
                catTotals[cat] = ((prev?.first ?: 0L) + spend) to ((prev?.second ?: 0) + 1)
            }
        }
        val net = added - deducted
        val left = if (trackLeft) (base + net).coerceAtLeast(0L) else 0L
        out += TrailStep(tx, isEx, net, left)
    }
    val cats = catTotals.entries.map { CatSlice(it.key, it.value.first, it.value.second) }.sortedByDescending { it.amount }
    val finalNet = added - deducted
    val finalLeft = if (trackLeft) (base + finalNet).coerceAtLeast(0L) else 0L
    return TrailSummary(added, addedCount, deducted, deductedCount, finalNet, finalLeft, cats, out)
}

data class TrailGap(
    val fromTime: Long, val toTime: Long,
    val prevBal: Long, val recordedDelta: Long,
    val expectedBal: Long, val actualBal: Long, val missing: Long
)

/** start के बाद हर SMS balance के बीच कहाँ कितने रुपये का हिसाब गायब है, कब से कब के बीच */
fun findTrailGaps(txs: List<Tx>, start: Tx): List<TrailGap> {
    val ordered = txs.filter { sameAccount(it.account, start.account) }.sortedWith(inOrder)
    val startIdx = ordered.indexOfFirst { it.id == start.id && it.time == start.time }
    if (startIdx < 0) return emptyList()
    val anchor = ordered.take(startIdx + 1).lastOrNull { it.balance != null }
    var lastBal = anchor?.balance
    var lastTime = anchor?.time ?: start.time
    var since = 0L
    val begin = if (anchor != null) ordered.indexOf(anchor) + 1 else startIdx
    val out = mutableListOf<TrailGap>()
    for (i in begin until ordered.size) {
        val t = ordered[i]
        since += t.amount
        val b = t.balance ?: continue
        val prev = lastBal
        if (prev != null && prev + since != b && (t.time > start.time || (t.time == start.time && t.id > start.id))) {
            out += TrailGap(lastTime, t.time, prev, since, prev + since, b, prev + since - b)
        }
        lastBal = b
        lastTime = t.time
        since = 0L
    }
    return out
}

fun latestAccountBalance(txs: List<Tx>, start: Tx): Pair<Long, Long>? =
    txs.filter { sameAccount(it.account, start.account) && it.balance != null && (it.time >= start.time) }
        .maxWithOrNull(inOrder)?.let { it.balance!! to it.time }

/* ---------- उधार / दोस्त हिसाब ---------- */
data class FriendLedger(
    val key: String,
    val title: String,
    val given: Long,
    val gotBack: Long,
    val netDue: Long,
    val txs: List<Tx>
)

private fun personKey(tx: Tx, names: Map<String, String>): Pair<String, String>? {
    val named = if (tx.party.isNotEmpty()) findName(names, tx.party) ?: tx.party else ""
    val raw = named.ifBlank { tx.note }.trim()
    if (raw.isEmpty()) return null
    return raw.lowercase() to raw
}

/**
 * उधार (Loan) और उस व्यक्ति से वापस आए पैसों का पूरा हिसाब:
 * जिस व्यक्ति को Loan दिया (या जिससे Loan वापस मिला), उसके नाम/UPI के सभी Loan लेन-देन
 * और उसी व्यक्ति से आए हुए credits मिलाकर "कितना दिया, कितना वापस आया, कितना बाकी" बताता है।
 */
fun udhaarLedger(txs: List<Tx>, names: Map<String, String>): List<FriendLedger> {
    val loanKeys = mutableSetOf<String>()
    val titles = mutableMapOf<String, String>()
    for (tx in txs) {
        if (tx.category == "Loan") {
            val (k, t) = personKey(tx, names) ?: continue
            loanKeys += k
            titles.putIfAbsent(k, t)
        }
    }
    if (loanKeys.isEmpty()) return emptyList()
    val grouped = linkedMapOf<String, MutableList<Tx>>()
    for (k in loanKeys) grouped[k] = mutableListOf()
    for (tx in txs.sortedByDescending { it.time }) {
        val (k, t) = personKey(tx, names) ?: continue
        if (k !in loanKeys) continue
        if (tx.category == "Loan" || tx.amount > 0) {
            grouped.getValue(k) += tx
            if (tx.party.isNotEmpty() && findName(names, tx.party) != null) titles[k] = t
        }
    }
    return grouped.entries.mapNotNull { (k, list) ->
        if (list.isEmpty()) null else {
            val given = -list.filter { it.amount < 0 }.sumOf { it.amount }
            val gotBack = list.filter { it.amount > 0 }.sumOf { it.amount }
            FriendLedger(k, titles[k] ?: k, given, gotBack, given - gotBack, list)
        }
    }.sortedWith(compareByDescending<FriendLedger> { Math.abs(it.netDue) }.thenByDescending { it.given })
}

/* ---------- हर महीने दोहराने वाले बिल / रिचार्ज / किराया ---------- */
data class RecurringItem(
    val key: String,
    val title: String,
    val category: String,
    val amount: Long,
    val intervalDays: Int,
    val lastTime: Long,
    val nextDueTime: Long,
    val count: Int,
    val dayWindow: String = ""
)

fun detectRecurring(txs: List<Tx>, names: Map<String, String>, now: Long, minAmount: Long = 60_000L): List<RecurringItem> {
    val dayMs = 86_400_000L
    val spends = txs.filter { it.amount < 0 && -it.amount >= minAmount && !it.skip && it.category != "Loan" }
    val byKey = spends.groupBy { tx ->
        val who = if (tx.party.isNotEmpty()) findName(names, tx.party) ?: tx.party else ""
        who.ifBlank { tx.note }.trim().lowercase()
    }.filterKeys { it.isNotEmpty() }

    val out = mutableListOf<RecurringItem>()
    val cal = java.util.Calendar.getInstance()
    for ((k, group) in byKey) {
        if (group.size < 2) continue
        val sorted = group.sortedBy { it.time }
        val gaps = mutableListOf<Double>()
        for (i in 1 until sorted.size) {
            val d = (sorted[i].time - sorted[i - 1].time).toDouble() / dayMs
            if (d in 22.0..38.0 || d in 12.0..17.0) gaps += d
        }
        if (gaps.isEmpty()) continue
        val avgGap = gaps.average()
        val typical = sorted.map { -it.amount }.sorted()[sorted.size / 2]
        if (typical < minAmount) continue
        val amounts = sorted.map { -it.amount }.filter { a -> Math.abs(a - typical) <= typical * 0.25 + 1000 }
        if (amounts.size < 2) continue

        val doms = sorted.map { tx -> cal.timeInMillis = tx.time; cal.get(java.util.Calendar.DAY_OF_MONTH) }
        val minDom = doms.min()
        val maxDom = doms.max()
        val window = if (maxDom - minDom <= 8) {
            if (minDom == maxDom) "$minDom tarikh" else "$minDom–$maxDom tarikh"
        } else ""

        val last = sorted.last()
        val interval = Math.round(avgGap).toInt().coerceAtLeast(14)
        val title = if (last.party.isNotEmpty()) (findName(names, last.party) ?: last.party) else last.note
        val cat = last.category.ifEmpty { nameCategory(title).ifEmpty { "Bill" } }
        var next = last.time + interval * dayMs
        while (next < now - 15 * dayMs) next += interval * dayMs
        out += RecurringItem(k, title, cat, typical, interval, last.time, next, sorted.size, window)
    }
    return out.sortedBy { it.nextDueTime }
}

/* ---------- बचत और रोज़ की Safe Limit ---------- */
data class SavingsPlan(
    val pool: Long,
    val saveTarget: Long,
    val spendable: Long,
    val days: Int,
    val safePerDay: Long,
    val todaySpent: Long,
    val leftToday: Long,
    val savePerDay: Long
)

fun savingsPlan(available: Long, saveTarget: Long, days: Int, todaySpent: Long): SavingsPlan {
    val d = days.coerceAtLeast(1)
    val safeTarget = saveTarget.coerceAtLeast(0L)
    val spendable = (available - safeTarget).coerceAtLeast(0L)
    val safePerDay = spendable / d
    val leftToday = (safePerDay - todaySpent).coerceAtLeast(0L)
    val savePerDay = safeTarget / d
    return SavingsPlan(available.coerceAtLeast(0L), safeTarget, spendable, d, safePerDay, todaySpent, leftToday, savePerDay)
}

/** पुराने बिना नाम वाले खर्चों का समझदार अंदाज़ा (Chai, Nashta, Khana, Shopping) */
fun guessOldPayment(amount: Long, timeMillis: Long, partyOrName: String): Pair<String, String> {
    if (amount > 0) return "Income" to "Money received"
    val fromName = nameCategory(partyOrName)
    if (fromName.isNotEmpty()) return fromName to fromName
    val absAmt = -amount
    val hour = java.util.Calendar.getInstance().apply { timeInMillis = timeMillis }.get(java.util.Calendar.HOUR_OF_DAY)
    val teaHour = hour in 6..11 || hour in 16..20
    return when {
        absAmt <= 35_00L -> "Chai" to (if (teaHour) "Chai / Snack" else "Chai")
        absAmt <= 120_00L -> if (teaHour) "Nashta" to "Nashta / Snack" else "Food" to "Food / Travel"
        absAmt <= 450_00L -> "Food" to "Khana / Order"
        absAmt <= 1_500_00L -> "Shopping" to "Shopping / Bill"
        else -> "Other" to "Payment"
    }
}

/* ---------- तारीख से तारीख का पूरा हिसाब (Opening -> +In -> -Rent/Skip -> -Spent -> Closing vs Bank) ---------- */
data class RangeAccountReport(
    val opening: Long?,
    val received: Long,
    val rentOrFixed: Long,
    val loanNet: Long,
    val otherSpent: Long,
    val expectedClosing: Long?,
    val bankClosing: Long?,
    val gap: Long,
    val categories: List<CatSlice>,
    val count: Int
)

fun summarizeRange(txs: List<Tx>, from: Long, to: Long, account: String = ""): RangeAccountReport {
    val scoped = txs.filter { account.isEmpty() || sameAccount(it.account, account) }.sortedWith(inOrder)
    val inside = scoped.filter { it.time >= from && it.time < to }
    val firstIn = inside.firstOrNull()
    val opening = if (account.isNotEmpty() && firstIn != null) previousBalance(scoped, firstIn) else null
    val received = inside.filter { it.amount > 0 && it.category != "Loan" }.sumOf { it.amount }
    val loanCredits = inside.filter { it.amount > 0 && it.category == "Loan" }.sumOf { it.amount }
    val loanDebits = -inside.filter { it.amount < 0 && it.category == "Loan" }.sumOf { it.amount }
    val rentOrFixed = -inside.filter { it.amount < 0 && it.skip && it.category != "Loan" }.sumOf { it.amount }
    val otherSpent = -inside.filter { it.amount < 0 && !it.skip && it.category != "Loan" }.sumOf { it.amount }
    val netChange = inside.sumOf { it.amount }
    val expectedClosing = opening?.let { (it + netChange).coerceAtLeast(0L) }
    val bankClosing = if (account.isNotEmpty()) inside.lastOrNull { it.balance != null }?.balance else null
    val gap = if (expectedClosing != null && bankClosing != null) expectedClosing - bankClosing else 0L
    val cats = inside.filter { it.amount < 0 && !it.skip && it.category != "Loan" }
        .groupBy { trailCategory(it) }
        .map { (k, l) -> CatSlice(k, -l.sumOf { it.amount }, l.size) }
        .sortedByDescending { it.amount }
    return RangeAccountReport(
        opening, received + loanCredits, rentOrFixed, loanDebits - loanCredits, otherSpent,
        expectedClosing, bankClosing, gap, cats, inside.size
    )
}

/* ---------- Autonomous Habits, Time-of-Day Tracker & Smart Month-End Prediction ---------- */

data class TimeBucket(val id: String, val label: String, val hours: String, val amount: Long, val count: Int, val topCategory: String)

data class ForgottenHabit(val category: String, val note: String, val amount: Long, val party: String, val typicalHour: Int, val count14d: Int)

data class CategoryPace(
    val category: String,
    val spent: Long,
    val limit: Long?,
    val period: String,
    val projected: Long,
    val safePerDay: Long?,
    val willOvershoot: Boolean
)

data class SmartForecast(
    val spentSoFar: Long,
    val fixedPaid: Long,
    val variablePacePerDay: Long,
    val upcomingBills: Long,
    val projectedMonthEnd: Long,
    val naiveLinear: Long,
    val safePerDay: Long?,
    val budget: Long,
    val daysElapsed: Int,
    val daysLeft: Int,
    val onTrack: Boolean
)

data class MerchantStat(val party: String, val displayName: String, val total: Long, val count: Int, val topCategory: String)

data class AutopilotReport(
    val generatedAt: Long,
    val forecast: SmartForecast,
    val categoryPaces: List<CategoryPace>,
    val timeBuckets: List<TimeBucket>,
    val peakHour: Int?,
    val peakHourAmount: Long,
    val weekdayAvgPerDay: Long,
    val weekendAvgPerDay: Long,
    val topMerchants: List<MerchantStat>,
    val smallSpendCount: Int,
    val smallSpendTotal: Long,
    val smallSpendPerMonthEst: Long,
    val forgottenToday: List<ForgottenHabit>,
    val autoRuleCount: Int,
    val unnamedCount: Int
)

val nonHabitCats = setOf("", "Other", "Loan", "Refund", "Income")
private val fixedCats = setOf("Bill", "Study", "Family", "Sehat")

/**
 * Baar-baar ek hi dukaan ya ek jaisi chhoti rakam ko ek hi category/note dene par khud naya auto-rule seekhta hai:
 * - Same party + same amount >= 2 baar confirmed => exact amount rule
 * - Same party + ±35%+₹5 band >= 3 baar confirmed (aur koi conflicting category nahi) => shop rule
 */
fun learnHabitRule(history: List<Tx>, existingRules: List<Rule>, tx: Tx): Rule? {
    if (tx.amount >= 0 || tx.party.isBlank() || tx.note.isBlank() || tx.category in nonHabitCats) return null
    val absAmt = -tx.amount
    val tol = absAmt * 35L / 100L + 500L
    val atParty = history.filter { it.id != tx.id && it.amount < 0 && it.party.equals(tx.party.trim(), ignoreCase = true) }

    val sameAmtConflict = atParty.any { -it.amount == absAmt && it.category.isNotEmpty() && !it.category.equals(tx.category, true) }
    val exactMatches = atParty.filter { -it.amount == absAmt && it.category.equals(tx.category, true) }
    val alreadyExact = existingRules.any {
        it.party.equals(tx.party.trim(), ignoreCase = true) && it.amount == absAmt && it.category.equals(tx.category, true)
    }

    val bestNote = (listOf(tx.note) + exactMatches.map { it.note }.filter { it.isNotBlank() })
        .groupingBy { it.trim().lowercase() }.eachCount().maxByOrNull { it.value }?.key
        ?.let { lower -> (listOf(tx.note) + exactMatches.map { it.note }).firstOrNull { it.trim().equals(lower, true) } ?: tx.note }
        ?: tx.note

    val bandMatches = atParty.filter { Math.abs(-it.amount - absAmt) <= tol && it.category.equals(tx.category, true) }
    val bandConflict = atParty.any {
        Math.abs(-it.amount - absAmt) <= tol && it.category.isNotEmpty() && !it.category.equals(tx.category, true)
    }
    val alreadyPartyWide = existingRules.any {
        it.party.equals(tx.party.trim(), ignoreCase = true) && it.amount == null && it.category.equals(tx.category, true)
    }

    if (bandMatches.size >= 2 && !bandConflict && !alreadyPartyWide) {
        return Rule(amount = null, party = tx.party.trim(), note = bestNote.trim(), category = tx.category)
    }
    if (exactMatches.isNotEmpty() && !sameAmtConflict && !alreadyExact) {
        return Rule(amount = absAmt, party = tx.party.trim(), note = bestNote.trim(), category = tx.category)
    }
    return null
}

/**
 * Naye payment par pehle Rule, phir exact usual, phir same dukaan + similar amount,
 * aur aakhir me chhoti recurring rakam + same time-of-day (±2h, >=3 baar) se smart auto-tag nikaalta hai.
 */
fun smartHabitMatch(history: List<Tx>, rules: List<Rule>, names: Map<String, String>, tx: Tx): Pair<String, String>? {
    if (tx.amount >= 0) return null
    matchRule(rules, tx)?.let { return it.note to it.category }
    usual(history, tx)?.let { return it.note to it.category }

    val absAmt = -tx.amount
    if (tx.party.isNotBlank()) {
        val tol = absAmt * 35L / 100L + 500L
        val shopHits = history.filter {
            it.amount < 0 && it.party.equals(tx.party, ignoreCase = true) &&
                it.note.isNotBlank() && it.category !in nonHabitCats &&
                Math.abs(-it.amount - absAmt) <= tol
        }
        if (shopHits.size >= 2) {
            val topCat = shopHits.groupingBy { it.category }.eachCount().maxByOrNull { it.value }
            if (topCat != null && topCat.value * 2 > shopHits.size) {
                val topNote = shopHits.firstOrNull { it.category == topCat.key }?.note ?: topCat.key.lowercase()
                return topNote to topCat.key
            }
        }
    }

    // Chhota daily spend (e.g. ₹10-₹100) same hour window (±2h) me 3+ baar same category raha ho
    if (absAmt <= 10_000L) {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = tx.time }
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val timeHits = history.filter {
            if (it.amount >= 0 || -it.amount != absAmt || it.category in nonHabitCats || it.note.isBlank()) return@filter false
            val oh = java.util.Calendar.getInstance().apply { timeInMillis = it.time }.get(java.util.Calendar.HOUR_OF_DAY)
            val diff = Math.abs(h - oh)
            minOf(diff, 24 - diff) <= 2
        }
        if (timeHits.size >= 3) {
            val topCat = timeHits.groupingBy { it.category }.eachCount().maxByOrNull { it.value }
            if (topCat != null && topCat.value * 3 >= timeHits.size * 2) {
                val topNote = timeHits.firstOrNull { it.category == topCat.key }?.note ?: topCat.key.lowercase()
                return topNote to topCat.key
            }
        }
    }

    if (tx.party.isNotBlank()) {
        val name = findName(names, tx.party) ?: tx.party
        val nc = nameCategory(name)
        if (nc.isNotEmpty()) return "" to nc
    }
    return null
}

/** Roz/lagbhag roz ke chhote kharche (<=₹500) jo pichle 14 din me 3+ alag dino par hue par aaj abhi tak add nahi hue. */
fun detectForgottenHabits(txs: List<Tx>, now: Long): List<ForgottenHabit> {
    val dayMs = 86_400_000L
    val cal = java.util.Calendar.getInstance().apply {
        timeInMillis = now
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }
    val todayStart = cal.timeInMillis
    val currentHour = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY)
    val recent = txs.filter { it.amount < 0 && -it.amount <= 50_000L && !it.skip && it.category !in (nonHabitCats + "Bill") && it.time in (now - 14 * dayMs)..now }
    val todayCats = txs.filter { it.time >= todayStart && it.amount < 0 && !it.skip }.map { it.category }.toSet()

    val out = mutableListOf<ForgottenHabit>()
    for ((cat, list) in recent.groupBy { it.category }) {
        if (cat in todayCats) continue
        val dayCount = list.map { (it.time / dayMs) }.distinct().size
        if (dayCount < 3) continue
        val hours = list.map { java.util.Calendar.getInstance().apply { timeInMillis = it.time }.get(java.util.Calendar.HOUR_OF_DAY) }.sorted()
        val typicalHour = hours[hours.size / 2]
        if (dayCount < 5 && currentHour < (typicalHour - 1).coerceAtLeast(8)) continue
        val amts = list.map { -it.amount }.sorted()
        val medAmt = amts[amts.size / 2]
        val topNote = list.mapNotNull { it.note.takeIf(String::isNotBlank) }
            .groupingBy { it.lowercase() }.eachCount().maxByOrNull { it.value }?.key
            ?.replaceFirstChar(Char::uppercase) ?: cat
        val topParty = list.mapNotNull { it.party.takeIf(String::isNotBlank) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        out += ForgottenHabit(cat, topNote, medAmt, topParty, typicalHour, dayCount)
    }
    return out.sortedByDescending { it.count14d }.take(3)
}

fun timeOfDayBuckets(txs: List<Tx>): List<TimeBucket> {
    val spends = txs.filter { it.amount < 0 && !it.skip && it.category != "Loan" }
    val cal = java.util.Calendar.getInstance()
    val defs = listOf(
        Triple("morning", "Morning", "6 AM – 12 PM") to (6..11),
        Triple("afternoon", "Afternoon", "12 PM – 5 PM") to (12..16),
        Triple("evening", "Evening", "5 PM – 9 PM") to (17..20),
        Triple("night", "Night", "9 PM – 6 AM") to (21..23)
    )
    return defs.map { (meta, range) ->
        val items = spends.filter {
            cal.timeInMillis = it.time
            val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
            if (meta.first == "night") (h >= 21 || h <= 5) else h in range
        }
        val topCat = items.groupBy { it.category.ifEmpty { "Other" } }
            .maxByOrNull { (_, l) -> -l.sumOf { it.amount } }?.key.orEmpty()
        TimeBucket(meta.first, meta.second, meta.third, -items.sumOf { it.amount }, items.size, topCat)
    }
}

private fun isFixedLike(tx: Tx): Boolean =
    tx.skip || (tx.category in fixedCats && -tx.amount >= 50_000L)

/** Weighted month-end forecast: fixed/one-off bills ko variable daily pace se alag ginta hai. */
fun smartMonthForecast(txs: List<Tx>, names: Map<String, String>, budget: Long, now: Long): SmartForecast {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val daysInMonth = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
    val day = cal.get(java.util.Calendar.DAY_OF_MONTH).coerceAtLeast(1)
    val daysLeft = (daysInMonth - day).coerceAtLeast(0)
    val remInclToday = (daysLeft + 1).coerceAtLeast(1)

    val mStart = CalendarStartOfMonth(now)
    val mEnd = java.util.Calendar.getInstance().apply {
        timeInMillis = mStart
        add(java.util.Calendar.MONTH, 1)
    }.timeInMillis

    val monthTxs = txs.filter { it.time >= mStart && it.time <= now }
    val monthTotal = spent(monthTxs)
    val monthSpends = monthTxs.filter { it.amount < 0 && it.category != "Loan" && !it.skip }
    val fixedPaid = -monthSpends.filter(::isFixedLike).sumOf { it.amount }
    val varMonth = (monthTotal - fixedPaid).coerceAtLeast(0L)

    val weekAgo = maxOf(mStart, now - 6 * 86_400_000L)
    val weekDays = (((now - weekAgo) / 86_400_000L).toInt() + 1).coerceIn(1, 7)
    val var7 = spent(txs.filter { it.time >= weekAgo && it.time <= now && !isFixedLike(it) })

    val rateMonth = varMonth.toDouble() / day
    val rate7 = var7.toDouble() / weekDays
    val varPace = if (day >= 3) (0.55 * rateMonth + 0.45 * rate7).toLong() else rateMonth.toLong()

    val upcomingBills = detectRecurring(txs, names, now, 50_000L)
        .filter { it.nextDueTime in (now + 1) until mEnd }
        .sumOf { it.amount }

    val projected = (monthTotal + varPace * daysLeft + upcomingBills).coerceAtLeast(monthTotal)
    val naive = if (day > 0) monthTotal * daysInMonth / day else monthTotal
    val safePerDay = if (budget > 0) (budget - monthTotal - upcomingBills).coerceAtLeast(0L) / remInclToday else null
    return SmartForecast(
        spentSoFar = monthTotal,
        fixedPaid = fixedPaid,
        variablePacePerDay = varPace,
        upcomingBills = upcomingBills,
        projectedMonthEnd = projected,
        naiveLinear = naive,
        safePerDay = safePerDay,
        budget = budget,
        daysElapsed = day,
        daysLeft = daysLeft,
        onTrack = budget <= 0 || projected <= budget
    )
}

private fun CalendarStartOfMonth(now: Long): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = now
    set(java.util.Calendar.DAY_OF_MONTH, 1)
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis

/** Category limits ko auto-suggest karta hai: pichle kharch ya monthly budget ke hisaab se (₹100 round). */
fun suggestCategoryLimits(txs: List<Tx>, budget: Long, now: Long): Map<String, Limit> {
    val mStart = CalendarStartOfMonth(now)
    val pastStart = java.util.Calendar.getInstance().apply {
        timeInMillis = mStart
        add(java.util.Calendar.MONTH, -2)
    }.timeInMillis
    val recentByCat = txs.filter { it.time >= pastStart && it.time <= now && it.amount < 0 && !it.skip && it.category !in nonHabitCats }
        .groupBy { it.category }
        .mapValues { (_, list) ->
            val months = list.map {
                val c = java.util.Calendar.getInstance().apply { timeInMillis = it.time }
                c.get(java.util.Calendar.YEAR) * 12 + c.get(java.util.Calendar.MONTH)
            }.distinct().size.coerceAtLeast(1)
            -list.sumOf { it.amount } / months
        }.filterValues { it >= 5_000L }

    if (recentByCat.isEmpty()) return emptyMap()
    val planLines = makePlan(recentByCat, budget)
    return planLines.filter { it.plan >= 10_000L }.take(8).associate { line ->
        val rounded = ((line.plan + 5_000L) / 10_000L).coerceAtLeast(1L) * 10_000L
        line.category to Limit(rounded, "1M")
    }
}

fun buildAutopilotReport(
    txs: List<Tx>,
    names: Map<String, String>,
    rules: List<Rule>,
    budget: Long,
    limits: Map<String, Limit>,
    now: Long
): AutopilotReport {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val mStart = CalendarStartOfMonth(now)
    val daysElapsed = cal.get(java.util.Calendar.DAY_OF_MONTH).coerceAtLeast(1)
    val daysInMonth = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
    val forecast = smartMonthForecast(txs, names, budget, now)

    val monthSpends = txs.filter { it.time >= mStart && it.time <= now && it.amount < 0 && !it.skip && it.category != "Loan" }
    val catSet = (monthSpends.map { it.category.ifEmpty { "Other" } } + limits.keys).distinct()
    val paces = catSet.map { cat ->
        val lim = limits[cat]
        val pStart = if (lim != null) periodStart(lim.period, now) else mStart
        val pSpent = spentIn(txs, cat, pStart)
        val mCatSpent = spentIn(txs, cat, mStart)
        val nonFixedCat = -monthSpends.filter { it.category.ifEmpty { "Other" } == cat && !isFixedLike(it) }.sumOf { it.amount }
        val fixedCat = (mCatSpent - nonFixedCat).coerceAtLeast(0L)
        val projected = fixedCat + nonFixedCat * daysInMonth / daysElapsed
        val safeDay = lim?.let { (it.amount - pSpent).coerceAtLeast(0L) / forecast.daysLeft.coerceAtLeast(1).coerceAtLeast(1) }
        val overshoot = lim != null && (pSpent > lim.amount || (lim.period == "1M" && projected > lim.amount))
        CategoryPace(cat, pSpent, lim?.amount, lim?.period ?: "1M", projected, safeDay, overshoot)
    }.sortedWith(compareByDescending<CategoryPace> { it.limit != null }.thenByDescending { it.spent })

    val recent30 = txs.filter { it.time >= now - 30 * 86_400_000L && it.time <= now }
    val buckets = timeOfDayBuckets(monthSpends.ifEmpty { recent30 })
    val hourMap = (monthSpends.ifEmpty { recent30 }).filter { it.amount < 0 && !it.skip && it.category != "Loan" }.groupBy {
        java.util.Calendar.getInstance().apply { timeInMillis = it.time }.get(java.util.Calendar.HOUR_OF_DAY)
    }.mapValues { (_, l) -> -l.sumOf { it.amount } }
    val peak = hourMap.maxByOrNull { it.value }

    var wdSum = 0L; var weSum = 0L
    val wdDays = HashSet<Long>(); val weDays = HashSet<Long>()
    for (tx in (monthSpends.ifEmpty { recent30 }).filter { it.amount < 0 && !it.skip && it.category != "Loan" }) {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = tx.time }
        val dow = c.get(java.util.Calendar.DAY_OF_WEEK)
        val dk = tx.time / 86_400_000L
        if (dow == java.util.Calendar.SATURDAY || dow == java.util.Calendar.SUNDAY) { weSum += -tx.amount; weDays += dk }
        else { wdSum += -tx.amount; wdDays += dk }
    }
    val wdAvg = if (wdDays.isEmpty()) 0L else wdSum / wdDays.size
    val weAvg = if (weDays.isEmpty()) 0L else weSum / weDays.size

    val topMerchants = monthSpends.filter { it.party.isNotBlank() }.groupBy { it.party }.map { (party, list) ->
        val topCat = list.groupingBy { it.category.ifEmpty { "Other" } }.eachCount().maxByOrNull { it.value }?.key ?: "Other"
        MerchantStat(party, findName(names, party) ?: party, -list.sumOf { it.amount }, list.size, topCat)
    }.sortedByDescending { it.total }.take(5)

    val smalls = monthSpends.filter { -it.amount <= 10_000L }
    val smallTotal = -smalls.sumOf { it.amount }
    val smallEst = smallTotal * daysInMonth / daysElapsed

    return AutopilotReport(
        generatedAt = now,
        forecast = forecast,
        categoryPaces = paces,
        timeBuckets = buckets,
        peakHour = peak?.key,
        peakHourAmount = peak?.value ?: 0L,
        weekdayAvgPerDay = wdAvg,
        weekendAvgPerDay = weAvg,
        topMerchants = topMerchants,
        smallSpendCount = smalls.size,
        smallSpendTotal = smallTotal,
        smallSpendPerMonthEst = smallEst,
        forgottenToday = detectForgottenHabits(txs, now),
        autoRuleCount = rules.size,
        unnamedCount = txs.count { it.time >= mStart && it.open }
    )
}

/** User & personal AI agent ke liye compact structured briefing text + JSON metrics. */
fun formatAgentBrief(r: AutopilotReport, dateLabel: String): String = buildString {
    fun rs(p: Long) = "₹" + (Math.abs(p) / 100)
    val f = r.forecast
    appendLine("GULLAK AUTOPILOT BRIEF ($dateLabel)")
    appendLine("Month Spent: ${rs(f.spentSoFar)} (Day ${f.daysElapsed}, ${f.daysLeft}d left)")
    appendLine("Smart Month-End Prediction: ${rs(f.projectedMonthEnd)}" +
        if (f.budget > 0) " vs Budget ${rs(f.budget)} (${if (f.onTrack) "ON TRACK" else "OVER BY ${rs(f.projectedMonthEnd - f.budget)}"})" else "")
    f.safePerDay?.let { appendLine("Safe Daily Spend Left: ${rs(it)}/day | Variable Pace: ${rs(f.variablePacePerDay)}/day") }
    if (f.upcomingBills > 0) appendLine("Expected Recurring Bills Left This Month: ${rs(f.upcomingBills)}")
    appendLine()
    appendLine("TIME-OF-DAY SPENDING:")
    r.timeBuckets.forEach { b ->
        val top = if (b.topCategory.isNotEmpty()) " (${b.topCategory})" else ""
        appendLine("- ${b.label} (${b.hours}): ${rs(b.amount)} across ${b.count} tx$top")
    }
    r.peakHour?.let { h ->
        val ampm = if (h == 0) "12 AM" else if (h < 12) "$h AM" else if (h == 12) "12 PM" else "${h - 12} PM"
        appendLine("- Peak Hour: $ampm (${rs(r.peakHourAmount)}) | Weekday avg ${rs(r.weekdayAvgPerDay)}/d vs Weekend ${rs(r.weekendAvgPerDay)}/d")
    }
    if (r.categoryPaces.isNotEmpty()) {
        appendLine()
        appendLine("CATEGORIES (DECIDED BUDGETS & PACE):")
        r.categoryPaces.take(8).forEach { c ->
            val limStr = c.limit?.let { " / Limit ${rs(it)}" } ?: ""
            val risk = if (c.willOvershoot) " [RISK: proj ${rs(c.projected)}]" else " [proj ${rs(c.projected)}]"
            appendLine("- ${c.category}: ${rs(c.spent)}$limStr$risk")
        }
    }
    if (r.topMerchants.isNotEmpty()) {
        appendLine()
        appendLine("TOP MERCHANTS / SHOPS:")
        r.topMerchants.forEach { m -> appendLine("- ${m.displayName}: ${rs(m.total)} (${m.count}x, ${m.topCategory})") }
    }
    if (r.smallSpendCount > 0) {
        appendLine()
        appendLine("SMALL IMPULSE SPENDS (<=₹100): ${r.smallSpendCount}x = ${rs(r.smallSpendTotal)} (~${rs(r.smallSpendPerMonthEst)}/mo)")
    }
    if (r.forgottenToday.isNotEmpty()) {
        appendLine()
        appendLine("POSSIBLE FORGOTTEN TODAY: " + r.forgottenToday.joinToString { "${it.note} ~${rs(it.amount)}" })
    }
}

/* ---------- Payday / Pocket Cycle Splitter, Rare-Category Reserve & Budget Shifting ---------- */

data class PocketAllocation(
    val category: String,
    val allocated: Long,
    val perDay: Long,
    val frequencyDays: Int,
    val rare: Boolean
)

data class PocketPlan(
    val amount: Long,
    val saveTarget: Long,
    val spendable: Long,
    val days: Int,
    val dailySafe: Long,
    val allocations: List<PocketAllocation>
)

data class ShiftSuggestion(val fromCategory: String, val toCategory: String, val amount: Long, val reason: String)

data class CyclePace(
    val totalSpendable: Long,
    val spentInCycle: Long,
    val todaySpent: Long,
    val remainingTotal: Long,
    val dailyLimitToday: Long,
    val leftToday: Long,
    val dayNumber: Int,
    val totalDays: Int,
    val daysLeft: Int
)

private val defaultDailyStarter = listOf("Food" to 38, "Chai" to 22, "Nashta" to 18, "Travel" to 14, "Shopping" to 8)

/** History ke hisaab se jo categories bahut kam dino me dikhti hain (jaise Petrol), unhe auto-rare maanta hai. */
fun detectRareCategories(history: List<Tx>, candidates: List<String>, now: Long): Set<String> {
    val windowStart = now - 60 * 86_400_000L
    val recent = history.filter { it.amount < 0 && !it.skip && it.category !in nonHabitCats && it.time >= windowStart }
    if (recent.size < 5) return setOf("Petrol", "Shopping")
    val byCat = recent.groupBy { it.category }
    val out = mutableSetOf<String>()
    for (c in candidates) {
        if (c in nonHabitCats || c == "Bill") continue
        val list = byCat[c].orEmpty()
        val freqDays = list.map { it.time / 86_400_000L }.distinct().size
        if (freqDays <= 1 && (c == "Petrol" || c == "Shopping" || c == "Fun" || c == "Sehat" || list.isNotEmpty())) {
            out += c
        }
    }
    return out
}

/**
 * Jab ₹500 ya ₹5000 aayein: total paison aur dino ke hisaab se daily safe budget aur
 * frequency-weighted category allocations nikaalta hai (Petrol jaise rare kharche ko kam reserve milta hai).
 */
fun allocatePocketPlan(
    amount: Long,
    saveTarget: Long,
    days: Int,
    history: List<Tx>,
    categories: List<String>,
    rareCategories: Set<String>,
    now: Long
): PocketPlan {
    val d = days.coerceIn(1, 365)
    val safeSave = saveTarget.coerceIn(0L, amount.coerceAtLeast(0L))
    val spendable = (amount - safeSave).coerceAtLeast(0L)
    val dailySafe = spendable / d

    val windowStart = now - 60 * 86_400_000L
    val recent = history.filter { it.amount < 0 && !it.skip && it.category !in (nonHabitCats + "Bill") && it.time >= windowStart }
    val byCat = recent.groupBy { it.category }

    val scored = if (byCat.size >= 2) {
        val totalRecent = recent.sumOf { -it.amount }.coerceAtLeast(1L)
        val poolCats = (byCat.keys + rareCategories.filter { it in categories }).distinct()
            .filter { it !in (nonHabitCats + "Bill") }
        poolCats.map { cat ->
            val list = byCat[cat].orEmpty()
            val freqDays = list.map { it.time / 86_400_000L }.distinct().size
            val catTotal = -list.sumOf { it.amount }
            val isRare = cat in rareCategories
            // Frequent daily categories get strong weight; rare categories get small 6% reserve max
            val rawWeight = if (isRare) 0.6 else (freqDays * 2.0 + (catTotal.toDouble() / totalRecent) * 10.0).coerceAtLeast(1.0)
            Triple(cat, rawWeight, freqDays to isRare)
        }.sortedByDescending { it.second }.take(6)
    } else {
        defaultDailyStarter.map { (cat, w) ->
            val isRare = cat in rareCategories
            Triple(cat, if (isRare) w * 0.25 else w.toDouble(), 0 to isRare)
        }
    }

    if (spendable <= 0L || scored.isEmpty()) {
        return PocketPlan(amount, safeSave, spendable, d, dailySafe, emptyList())
    }

    val weightSum = scored.sumOf { it.second }.coerceAtLeast(0.01)
    val unit = if (spendable <= 200_000L) 1_000L else 5_000L // ₹10 ya ₹50 ke multiples
    val rawAllocs = scored.map { (cat, w, meta) ->
        val raw = (spendable * (w / weightSum)).toLong()
        val rounded = ((raw + unit / 2) / unit) * unit
        Triple(cat, rounded.coerceAtLeast(if (spendable >= unit * scored.size) unit else 0L), meta)
    }.toMutableList()

    // Adjust highest-weight frequent category so sum equals spendable closely
    val diff = spendable - rawAllocs.sumOf { it.second }
    val adjustIdx = rawAllocs.indexOfFirst { !it.third.second }.takeIf { it >= 0 } ?: 0
    if (rawAllocs.isNotEmpty()) {
        val cur = rawAllocs[adjustIdx]
        rawAllocs[adjustIdx] = cur.copy(second = (cur.second + diff).coerceAtLeast(0L))
    }

    val allocs = rawAllocs.filter { it.second > 0L }.map { (cat, alloc, meta) ->
        PocketAllocation(cat, alloc, alloc / d, meta.first, meta.second)
    }
    return PocketPlan(amount, safeSave, spendable, d, dailySafe, allocs)
}

/** Ek category (e.g. Petrol) se unused budget doosri badhti category (e.g. Food) me shift karta hai. */
fun shiftCategoryBudget(
    limits: Map<String, Limit>,
    fromCategory: String,
    toCategory: String,
    shiftAmount: Long,
    defaultPeriod: String = "1M"
): Map<String, Limit> {
    if (fromCategory == toCategory || shiftAmount <= 0L) return limits
    val fromLim = limits[fromCategory] ?: return limits
    val moved = minOf(shiftAmount, fromLim.amount).coerceAtLeast(0L)
    if (moved <= 0L) return limits
    val out = limits.toMutableMap()
    val remFrom = fromLim.amount - moved
    if (remFrom >= 1_000L) out[fromCategory] = fromLim.copy(amount = remFrom) else out.remove(fromCategory)
    val toLim = out[toCategory]
    out[toCategory] = if (toLim != null) toLim.copy(amount = toLim.amount + moved) else Limit(moved, defaultPeriod)
    return out
}

/** Jab kisi category me kharch zyada ho raha ho aur rare/doosri category me limit bachi ho to shift suggest karta hai. */
fun suggestBudgetShifts(txs: List<Tx>, limits: Map<String, Limit>, now: Long): List<ShiftSuggestion> {
    if (limits.size < 2) return emptyList()
    val usage = limits.mapValues { (cat, lim) -> spentIn(txs, cat, periodStart(lim.period, now)) }
    val needy = limits.entries
        .map { (cat, lim) -> Triple(cat, lim.amount, usage[cat] ?: 0L) }
        .filter { (_, lim, used) -> used * 10 >= lim * 9 }
        .sortedByDescending { (_, lim, used) -> used - lim }
    val donors = limits.entries
        .map { (cat, lim) -> Triple(cat, lim.amount, usage[cat] ?: 0L) }
        .filter { (_, lim, used) -> lim - used >= 2_000L && used * 2 <= lim }
        .sortedByDescending { (_, lim, used) -> lim - used }

    if (needy.isEmpty() || donors.isEmpty()) return emptyList()
    val out = mutableListOf<ShiftSuggestion>()
    for ((toCat, toLim, toUsed) in needy.take(2)) {
        val donor = donors.firstOrNull { it.first != toCat } ?: continue
        val avail = donor.second - donor.third
        val need = ((toUsed - toLim).coerceAtLeast(5_000L) + 4_999L) / 5_000L * 5_000L
        val move = minOf(need, (avail / 2_500L) * 2_500L).coerceAtLeast(minOf(2_500L, avail))
        if (move > 0L) {
            out += ShiftSuggestion(donor.first, toCat, move, "${donor.first} has ₹${avail / 100} unused")
        }
    }
    return out
}

/** Naya paisa (e.g. ₹500+) aaya ho jo abhi ke active cycle ke baad ho, to usse fresh planning ke liye pakadta hai. */
fun detectFreshDeposit(txs: List<Tx>, trackFrom: Long, lastPlannedDepositId: Long, now: Long, minAmount: Long = 20_000L): Tx? {
    val recentFloor = if (trackFrom > 0L) trackFrom else now - 3 * 86_400_000L
    return txs.filter {
        it.id != lastPlannedDepositId &&
            it.time >= recentFloor &&
            it.amount >= minAmount &&
            it.category !in listOf("Refund", "Loan")
    }.maxByOrNull { it.time }
}

/** Active pocket cycle (start + N days) me aaj kitna safe bacha hai — pichle dino ke spend se auto-adjust hota hai. */
fun cycleDailyPace(
    txs: List<Tx>,
    spendableTotal: Long,
    cycleStart: Long,
    totalDays: Int,
    now: Long
): CyclePace {
    val d = totalDays.coerceAtLeast(1)
    val calToday = java.util.Calendar.getInstance().apply {
        timeInMillis = now
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val calStartDay = java.util.Calendar.getInstance().apply {
        timeInMillis = cycleStart
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    val spentInCycle = spent(txs.filter { it.time >= cycleStart && it.time <= now })
    val todaySpent = spent(txs.filter { it.time >= maxOf(calToday, cycleStart) && it.time <= now })
    val daysElapsed = ((calToday - calStartDay) / 86_400_000L).toInt().coerceAtLeast(0)
    val dayNumber = (daysElapsed + 1).coerceIn(1, d)
    val remInclToday = (d - daysElapsed).coerceAtLeast(1)

    val spentBeforeToday = (spentInCycle - todaySpent).coerceAtLeast(0L)
    val poolAtStartOfToday = (spendableTotal - spentBeforeToday).coerceAtLeast(0L)
    val dailyLimitToday = poolAtStartOfToday / remInclToday
    val remainingTotal = (spendableTotal - spentInCycle).coerceAtLeast(0L)
    val leftToday = dailyLimitToday - todaySpent
    return CyclePace(
        totalSpendable = spendableTotal,
        spentInCycle = spentInCycle,
        todaySpent = todaySpent,
        remainingTotal = remainingTotal,
        dailyLimitToday = dailyLimitToday,
        leftToday = leftToday,
        dayNumber = dayNumber,
        totalDays = d,
        daysLeft = (remInclToday - 1).coerceAtLeast(0)
    )
}
