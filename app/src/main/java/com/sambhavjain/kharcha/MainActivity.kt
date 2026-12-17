package com.sambhavjain.kharcha

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Loaded(val txs: List<Tx>, val rules: List<Rule>, val cats: List<String>, val names: Map<String, String>)

class MainActivity : FragmentActivity() {
    private var unlocked by mutableStateOf(true)
    private var appLockEnabled by mutableStateOf(false)
    private var wantScan by mutableStateOf(false)
    private var permitted by mutableStateOf(false)
    private var scanning by mutableStateOf(false)
    private var scanResult by mutableStateOf<Store.Scan?>(null)
    /** reminder notification से आए तो बिना नाम वाली सूची */
    private var jump by mutableStateOf(false)
    private var lastTest = 0L
    private var scanned by mutableStateOf<String?>(null)
    private var locked by mutableStateOf<Uri?>(null)
    private var report by mutableStateOf<Store.Report?>(null)
    private var importing by mutableStateOf(false)
    private var tabState by mutableStateOf("home")
    /** पिछले पन्ने: Back एक-एक करके इन पर लौटता है, खाली हो तो Home, Home पर app बंद */
    private val backStack = mutableListOf<String>()
    private var tab: String
        get() = tabState
        set(v) {
            if (v == tabState) return
            if (v == "home") backStack.clear()
            else { backStack.remove(v); backStack.add(tabState); while (backStack.size > 12) backStack.removeAt(0) }
            tabState = v
        }
    private fun goBack() {
        find = ""
        val prev = backStack.removeLastOrNull()
        tabState = prev ?: "home"
    }
    private var statsSubTab by mutableStateOf("Overview")
    private var editing by mutableStateOf<Tx?>(null)
    private var find by mutableStateOf("")
    private var trailOf by mutableStateOf<Long?>(null)
    private val trailSession = TrailSession()

    private val scanner = registerForActivityResult(ScanContract()) { result ->
        away = false
        val raw = result.contents ?: return@registerForActivityResult
        if (parseUpiQr(raw) == null) Toast.makeText(this, "That is not a UPI QR code", Toast.LENGTH_LONG).show() else scanned = raw
    }

    private val pickStatement = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        away = false
        if (uri != null) importStatement(uri, "")
    }

    private fun importStatement(uri: Uri, password: String) {
        importing = true
        Thread {
            val result = runCatching {
                val entries = parseStatement(Statement.read(this, uri, password))
                require(entries.isNotEmpty()) { "No payments or expenses found in this file" }
                Store.get(this).applyStatement(entries)
            }
            runOnUiThread {
                importing = false
                result.onSuccess { report = it }.onFailure {
                    if (it is SecurityException || it.cause is SecurityException) {
                        locked = uri
                        if (password.isNotEmpty()) Toast.makeText(this, "Wrong password", Toast.LENGTH_SHORT).show()
                    } else Toast.makeText(this, "Could not read this file: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    /** बैंक का mini statement / SMS का text (paste या share से) */
    private fun importText(text: String) {
        importing = true
        Thread {
            val result = runCatching {
                val entries = parseStatement(text)
                require(entries.isNotEmpty()) { "No payments found in this text" }
                Store.get(this).applyStatement(entries)
            }
            runOnUiThread {
                importing = false
                result.onSuccess { report = it }.onFailure { Toast.makeText(this, "Could not read this text: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun pasteStatement() {
        val clip = getSystemService(android.content.ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isBlank()) Toast.makeText(this, "Copy your bank's mini statement first, then tap again", Toast.LENGTH_LONG).show()
        else importText(text)
    }

    /** दूसरे app से Share होकर आया text / screenshot / PDF */
    private fun handleShared(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val stream = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        intent.action = Intent.ACTION_MAIN   // दोबारा न चले (rotate वगैरह पर)
        when {
            stream != null -> importStatement(stream, "")
            !text.isNullOrBlank() -> importText(text)
        }
    }

    private fun addEntries(entries: List<Entry>) {
        report = null
        Thread {
            val n = Store.get(this).addEntries(entries)
            runOnUiThread { Toast.makeText(this, "$n payments added", Toast.LENGTH_LONG).show() }
        }.start()
    }

    private fun startScan() {
        away = true
        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Scan the shop's UPI QR").setBeepEnabled(false).setOrientationLocked(false))
    }

    private fun listening() = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    private fun guardEnabled(): Boolean {
        val enabled = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return enabled.contains(packageName, ignoreCase = true) && enabled.contains("PayGuardService", ignoreCase = true)
    }
    private var asking = false
    /** permission या file चुनने वाली खिड़की खुली हो तो लौटने पर दोबारा lock न करो */
    private var away = false

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        away = false
        refresh()
        // बार-बार मना हो चुका हो (या sideload restriction) तो App info खोलो
        if (!permitted && !shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS)) {
            Toast.makeText(this, "App info: ⋮ → Allow restricted settings, then Permissions → SMS", Toast.LENGTH_LONG).show()
            startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    private val saveCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        away = false
        if (uri != null) runCatching { contentResolver.openOutputStream(uri)!!.use { it.write(Store.get(this).csv().toByteArray()) } }
            .onSuccess { Toast.makeText(this, "Exported", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, "Export failed. Choose another location.", Toast.LENGTH_LONG).show() }
    }

    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        away = false
        if (uri != null) Thread {
            val res = runCatching {
                val json = Store.get(this).exportBackupJson()
                contentResolver.openOutputStream(uri)!!.use { it.write(json.toByteArray()) }
            }
            runOnUiThread {
                res.onSuccess { Toast.makeText(this, "Full backup saved", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this, "Backup failed: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private val pickBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        away = false
        if (uri != null) Thread {
            val res = runCatching {
                val json = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                Store.get(this).importBackupJson(json)
            }
            runOnUiThread {
                res.onSuccess { r -> Toast.makeText(this, "Restored ${r.txs} payments, ${r.names} names, ${r.rules} rules", Toast.LENGTH_LONG).show() }
                    .onFailure { Toast.makeText(this, "Restore failed: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun askPermissions() {
        away = true
        val list = mutableListOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        permissions.launch(list.toTypedArray())
    }

    private fun rescan() {
        if (!permitted) return askPermissions()
        if (scanning) return
        scanning = true
        scanResult = null
        Thread {
            val from = System.currentTimeMillis()
            val r = runCatching { Store.get(this).sync(this, full = true) }.getOrDefault(Store.Scan(0, emptyList(), 0))
            // animation दिखने भर का समय
            Thread.sleep((900 - (System.currentTimeMillis() - from)).coerceAtLeast(0))
            Alerts.scanned(this, r)
            runOnUiThread { scanResult = r }
        }.start()
    }

    private fun rescanYear() {
        if (!permitted) return askPermissions()
        if (scanning) return
        scanning = true
        scanResult = null
        Thread {
            val from = System.currentTimeMillis()
            val since = from - 365L * 86_400_000L
            val r = runCatching { Store.get(this).restoreSmsRange(this, since) }.getOrDefault(Store.Scan(0, emptyList(), 0))
            Thread.sleep((900 - (System.currentTimeMillis() - from)).coerceAtLeast(0))
            Alerts.scanned(this, r)
            runOnUiThread { scanResult = r }
        }.start()
    }

    private fun sendTest() {
        val now = System.currentTimeMillis()
        if (now - lastTest < 3000) return
        lastTest = now
        Thread { Alerts.test(this) }.start()
        Toast.makeText(this, "Test notification sent", Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        permitted = checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        if (permitted) Thread {
            val store = Store.get(this)
            val found = store.sync(this).added
            store.autoSort()
            found.map { store.tx(it.id) ?: it }.filter { System.currentTimeMillis() - it.time < 86_400_000 }.forEach { Alerts.announce(this, it) }
        }.start()
    }

    private fun unlock() {
        if (!appLockEnabled) { unlocked = true; return }
        if (unlocked || asking) return
        val prompt = BiometricPrompt(this, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { asking = false; unlocked = true }
            override fun onAuthenticationError(code: Int, msg: CharSequence) {
                asking = false
                // phone पर कोई lock ही नहीं है
                if (code == BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL) unlocked = true
            }
        })
        asking = true
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Gullak").setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appLockEnabled = getSharedPreferences("p", 0).getBoolean("appLock", false)
        NavCfg.load(this)
        savedInstanceState?.let { b ->
            b.getString("tab")?.let { tabState = it }
            backStack.clear(); backStack.addAll(b.getStringArrayList("backStack").orEmpty())
        }
        unlocked = !appLockEnabled
        enableEdgeToEdge()
        refresh()
        if (!permitted && savedInstanceState == null) askPermissions()
        jump = intent.getBooleanExtra("unnamed", false)
        intent.getStringExtra("openTab")?.let { t ->
            if (t == "scan") wantScan = true else if (t.isNotEmpty()) tab = t
        }
        Reminder.schedule(this)
        setContent { Root() }
        handleShared(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tabState); outState.putStringArrayList("backStack", ArrayList(backStack))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShared(intent)
        if (intent.getBooleanExtra("unnamed", false)) jump = true
        intent.getStringExtra("openTab")?.let { t ->
            if (t == "scan") wantScan = true else if (t.isNotEmpty()) tab = t
        }
    }

    override fun onStart() {
        super.onStart(); Updater.check(this, "gullak", "Gullak.apk"); if (!away) refresh()
        // Notification access दिया हुआ है पर system ने service रोक दी हो तो फिर से जोड़ो
        if (listening() && Build.VERSION.SDK_INT >= 24) runCatching { android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(this, PayListener::class.java)) }
    }
    override fun onPostResume() { super.onPostResume(); if (appLockEnabled && !away) unlock() }
    override fun onStop() {
        super.onStop()
        if (appLockEnabled && !away && !isChangingConfigurations) { unlocked = false; asking = false }
    }

    @Composable
    private fun Root() {
        var theme by remember { mutableStateOf(savedTheme(this)) }
        val saveable = rememberSaveableStateHolder()
        LaunchedEffect(theme) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !theme.dark && theme.look != Look.BRUTAL
                isAppearanceLightNavigationBars = !theme.dark && theme.look != Look.BRUTAL
            }
        }
        CompositionLocalProvider(LocalTheme provides theme) {
            Box(Modifier.fillMaxSize().background(theme.bg).safeDrawingPadding()) {
                if (!unlocked) {
                    Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        T("Gullak", 30, color = theme.onBg, bold = true)
                        Cta("Unlock", modifier = Modifier.padding(top = 20.dp).width(200.dp)) { unlock() }
                    }
                } else saveable.SaveableStateProvider("main") {
                    Main(theme) { theme = it; saveTheme(this@MainActivity, it) }
                }
            }
        }
    }

    @Composable
    private fun Main(theme: Theme, apply: (Theme) -> Unit) {
        val store = remember { Store.get(this) }
        val version = Store.version.intValue
        // database पढ़ना पीछे, ताकि screen कभी न अटके
        val loaded by produceState<Loaded?>(null, version) {
            value = withContext(Dispatchers.IO) { Loaded(store.txs(), store.rules(), store.categories(), store.names()) }
        }
        val data = loaded ?: return
        LaunchedEffect(wantScan, unlocked) { if (wantScan && unlocked) { wantScan = false; startScan() } }
        if (jump) { jump = false; find = "?"; tab = "list" }
        val prefs = remember { getSharedPreferences("p", 0) }
        val mStart = remember { monthStart(System.currentTimeMillis()) }
        var limits by remember { mutableStateOf(parseLimits(prefs.getString("limits", "")!!)) }
        var weeklyOn by remember { mutableStateOf(prefs.getBoolean("weekly", true)) }
        var weekLimit by remember { mutableLongStateOf(prefs.getLong("weekLimit", 0)) }
        var budget by remember { mutableLongStateOf(prefs.getLong("budget", 0)) }
        var extraBudget by remember { mutableLongStateOf(prefs.getLong("extra.$mStart", 0L)) }
        var trackFrom by remember { mutableLongStateOf(prefs.getLong("trackFrom", 0L)) }
        var saveTarget by remember { mutableLongStateOf(prefs.getLong("saveTarget", 0L)) }
        var saveDays by remember { mutableIntStateOf(prefs.getInt("saveDays", 0)) }
        var savePool by remember { mutableLongStateOf(prefs.getLong("savePool", 0L)) }
        var payGuardOn by remember { mutableStateOf(prefs.getBoolean("payGuard", true)) }
        var smsFloor by remember { mutableLongStateOf(prefs.getLong("smsFloor", 0L)) }
        var retentionDays by remember { mutableIntStateOf(prefs.getInt("retentionDays", 0)) }
        var pocketAmount by remember { mutableLongStateOf(prefs.getLong("pocketAmount", 0L)) }
        var pocketDays by remember { mutableIntStateOf(prefs.getInt("pocketDays", 0)) }
        var pocketStart by remember { mutableLongStateOf(prefs.getLong("pocketStart", 0L)) }
        var pocketSave by remember { mutableLongStateOf(prefs.getLong("pocketSave", 0L)) }
        var lastPlannedDepositId by remember { mutableLongStateOf(prefs.getLong("lastPlannedDepositId", 0L)) }
        var rareCats by remember {
            mutableStateOf(
                prefs.getString("rareCats", "Petrol,Shopping")!!.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            )
        }
        var showTour by rememberSaveable { mutableStateOf(!prefs.getBoolean("tourDone", false)) }
        var hidden by remember { mutableStateOf(prefs.getBoolean("hidden", false)) }
        var alerts by remember { mutableStateOf(Alerts.alertLevels(this)) }
        var reminder by remember { mutableStateOf(prefs.getBoolean("reminder", true)) }

        fun guessUnnamed() {
            Thread {
                val n = store.smartGuessUnnamed(trackFrom)
                runOnUiThread {
                    Toast.makeText(this@MainActivity, if (n > 0) "Auto-guessed $n old payments" else "No unnamed payments to guess", Toast.LENGTH_SHORT).show()
                }
            }.start()
        }

        fun addExtra(delta: Long) {
            val next = (extraBudget + delta).coerceAtLeast(0L)
            extraBudget = next
            prefs.edit().putLong("extra.$mStart", next).apply()
            KharchaWidget.updateAll(this@MainActivity)
        }

        lateinit var app: App
        app = App(
            data.txs, data.rules, data.cats, data.names, store,
            go = { to ->
                when {
                    to == "scan" -> startScan()
                    to == "autopilot" -> { statsSubTab = "Plan & AI"; find = app.find; tab = "stats" }
                    to == "stats" -> { statsSubTab = "Overview"; find = app.find; tab = "stats" }
                    to.startsWith("trail:") -> {
                        val tid = to.removePrefix("trail:").toLongOrNull()
                        val target = data.txs.firstOrNull { it.id == tid }
                        if (target != null) { trailOf = target.id; trailSession.resetFor(target); tab = "trail" }
                    }
                    else -> { find = app.find; tab = to }
                }
            },
            edit = { editing = it }, find = find,
            budget = budget, weekLimit = weekLimit, limits = limits,
            setLimit = { name, value ->
                limits = if (value != null) limits + (name to value) else limits - name
                prefs.edit().putString("limits", writeLimits(limits)).apply()
                Thread { Alerts.checkBudget(this@MainActivity) }.start()
            },
            hidden = hidden,
            toggleHidden = { hidden = !hidden; prefs.edit().putBoolean("hidden", hidden).apply(); KharchaWidget.updateAll(this@MainActivity) },
            trackFrom = trackFrom,
            extraBudget = extraBudget,
            addExtraBudget = { addExtra(it) },
            saveTarget = saveTarget,
            saveDays = saveDays,
            savePool = savePool,
            setSavings = { target, days, pool ->
                saveTarget = target; saveDays = days; savePool = pool
                prefs.edit().putLong("saveTarget", target).putInt("saveDays", days).putLong("savePool", pool).apply()
                KharchaWidget.updateAll(this@MainActivity)
                Toast.makeText(this@MainActivity, "Savings & safe daily plan saved", Toast.LENGTH_SHORT).show()
            },
            guessOld = { guessUnnamed() },
            pocketAmount = pocketAmount,
            pocketDays = pocketDays,
            pocketStart = pocketStart,
            pocketSave = pocketSave,
            rareCats = rareCats,
            lastPlannedDepositId = lastPlannedDepositId,
            applyPocketPlan = { plan, startTime, depositId, rares ->
                val periodKey = when {
                    plan.days <= 10 -> "1W"
                    plan.days <= 18 -> "15D"
                    else -> "1M"
                }
                val newLimits = plan.allocations.associate { it.category to Limit(it.allocated, periodKey) }
                trackFrom = startTime
                pocketAmount = plan.amount
                pocketDays = plan.days
                pocketStart = startTime
                pocketSave = plan.saveTarget
                rareCats = rares
                budget = plan.spendable
                saveTarget = plan.saveTarget
                saveDays = plan.days
                savePool = plan.amount
                limits = newLimits
                if (depositId > 0L) lastPlannedDepositId = depositId
                prefs.edit()
                    .putLong("trackFrom", startTime)
                    .putLong("pocketAmount", plan.amount)
                    .putInt("pocketDays", plan.days)
                    .putLong("pocketStart", startTime)
                    .putLong("pocketSave", plan.saveTarget)
                    .putString("rareCats", rares.joinToString(","))
                    .putLong("budget", plan.spendable)
                    .putLong("saveTarget", plan.saveTarget)
                    .putInt("saveDays", plan.days)
                    .putLong("savePool", plan.amount)
                    .putString("limits", writeLimits(newLimits))
                    .putLong("lastPlannedDepositId", lastPlannedDepositId)
                    .apply()
                KharchaWidget.updateAll(this@MainActivity)
                Thread { Alerts.checkBudget(this@MainActivity) }.start()
                Toast.makeText(this@MainActivity, "Started! Safe limit: ${money(plan.dailySafe)}/day for ${plan.days} days", Toast.LENGTH_LONG).show()
            },
            shiftBudget = { fromCat, toCat, amt ->
                val updated = shiftCategoryBudget(limits, fromCat, toCat, amt)
                limits = updated
                prefs.edit().putString("limits", writeLimits(updated)).apply()
                Thread { Alerts.checkBudget(this@MainActivity) }.start()
                Toast.makeText(this@MainActivity, "Shifted ${money(amt)} from $fromCat → $toCat", Toast.LENGTH_SHORT).show()
            },
            dismissDepositBanner = { depId ->
                lastPlannedDepositId = depId
                prefs.edit().putLong("lastPlannedDepositId", depId).apply()
            }
        )

        BackHandler(tab != "home" || showTour) {
            if (showTour) {
                prefs.edit().putBoolean("tourDone", true).apply()
                showTour = false
            } else goBack()
        }
        if (showTour) {
            FeatureTour {
                prefs.edit().putBoolean("tourDone", true).apply()
                showTour = false
            }
            return
        }
        Box(Modifier.fillMaxSize()) {
            key(tab) {
                val m = Modifier.fillMaxSize().padding(horizontal = 16.dp)
                if (tab == "list") Column(m) { History(app) }
                else if (tab == "trail") Column(m) { app.txs.firstOrNull { it.id == trailOf }?.let { Trail(app, it, trailSession) } }
                else Column(m.verticalScroll(rememberScrollState())) {
                    when (tab) {
                        "home" -> Home(app)
                        "cash" -> Cash(app)
                        "stats" -> Stats(app, statsSubTab)
                        "analysis" -> Analysis(app)
                        "rules" -> Rules(app)
                        "gap" -> GapScreen(app)
                        "udhaar" -> UdhaarScreen(app)
                        "recurring" -> RecurringScreen(app)
                        "settings" -> Settings(weekLimit, theme, weeklyOn, listening(), permitted, budget, alerts, reminder, SettingsActions(
                            apply = apply, export = { away = true; saveCsv.launch("kharcha.csv") }, grant = { askPermissions() },
                            test = { sendTest() }, rescan = { rescan() },
                            setBudget = { b, a ->
                                budget = b; alerts = a
                                prefs.edit().putLong("budget", b).putString("alerts", a.joinToString(",")).apply()
                                KharchaWidget.updateAll(this@MainActivity)
                            },
                            setReminder = { reminder = it; prefs.edit().putBoolean("reminder", it).apply(); Reminder.schedule(this@MainActivity) },
                            statement = { away = true; pickStatement.launch(arrayOf("application/pdf", "image/*", "text/plain")) },
                            pasteStatement = { pasteStatement() },
                            listenerSettings = { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            setWeekLimit = { weekLimit = it; prefs.edit().putLong("weekLimit", it).apply(); Thread { Alerts.checkBudget(this@MainActivity) }.start() },
                            setWeekly = { weeklyOn = it; prefs.edit().putBoolean("weekly", it).apply(); Reminder.schedule(this@MainActivity) },
                            checkUpdate = { Updater.check(this@MainActivity, "gullak", "Gullak.apk", byHand = true) },
                            backup = { away = true; saveBackup.launch("gullak-backup-${fmt("yyyy-MM-dd", System.currentTimeMillis())}.json") },
                            restore = { away = true; pickBackup.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            trackFrom = trackFrom,
                            setTrackFrom = {
                                trackFrom = it; prefs.edit().putLong("trackFrom", it).apply()
                                KharchaWidget.updateAll(this@MainActivity)
                            },
                            guessOld = { guessUnnamed() },
                            payGuardOn = payGuardOn,
                            setPayGuard = { payGuardOn = it; prefs.edit().putBoolean("payGuard", it).apply() },
                            payGuardAccess = { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                            testPayGuard = { Thread { Alerts.payGuard(this@MainActivity) }.start(); Toast.makeText(this@MainActivity, "Pay alert sent", Toast.LENGTH_SHORT).show() },
                            isGuardEnabled = guardEnabled(),
                            smsFloor = smsFloor,
                            deleteBefore = { cut ->
                                Thread {
                                    val count = store.deleteBefore(cut)
                                    val newFloor = prefs.getLong("smsFloor", 0L)
                                    runOnUiThread {
                                        smsFloor = newFloor
                                        Toast.makeText(this@MainActivity, "Deleted $count old payments (won't re-sync)", Toast.LENGTH_LONG).show()
                                    }
                                }.start()
                            },
                            retentionDays = retentionDays,
                            setRetentionDays = { d ->
                                retentionDays = d
                                prefs.edit().putInt("retentionDays", d).apply()
                                if (d > 0) Thread {
                                    val count = store.applyRetention()
                                    val newFloor = prefs.getLong("smsFloor", 0L)
                                    runOnUiThread {
                                        smsFloor = newFloor
                                        if (count > 0) Toast.makeText(this@MainActivity, "Removed $count payments older than ${d}d", Toast.LENGTH_SHORT).show()
                                    }
                                }.start()
                            },
                            restoreYearSms = { rescanYear(); smsFloor = prefs.getLong("smsFloor", 0L) },
                            openTour = { showTour = true },
                            appLockOn = appLockEnabled,
                            setAppLock = { on ->
                                appLockEnabled = on
                                prefs.edit().putBoolean("appLock", on).apply()
                                if (!on) unlocked = true
                                Toast.makeText(this@MainActivity, if (on) "App Lock enabled" else "App Lock turned off", Toast.LENGTH_SHORT).show()
                            }))
                    }
                    Spacer(Modifier.height(120.dp))
                }
            }
            NavBar(if (tab == "analysis" || tab == "autopilot") "stats" else if (tab == "trail") "list" else tab, { find = ""; tab = it }, Modifier.align(Alignment.BottomCenter).padding(12.dp))
        }
        scanned?.let { raw -> parseUpiQr(raw)?.let { p -> PayDialog(raw, p, findName(app.names, p.upi)) { scanned = null } } }
        locked?.let { uri ->
            var password by remember { mutableStateOf("") }
            Dialog({ locked = null }) {
                Puff(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
                    Column {
                        T("This PDF is password-protected", 16, bold = true)
                        T("Enter password (e.g. Customer ID, DOB, or phone number).", 13, Modifier.padding(bottom = 8.dp), color = LocalTheme.current.dim)
                        Field(password, { password = it }, "Password", password = true)
                        Cta("Open", modifier = Modifier.fillMaxWidth()) {
                            if (password.isEmpty()) Toast.makeText(this@MainActivity, "Enter password", Toast.LENGTH_SHORT).show()
                            else { locked = null; importStatement(uri, password) }
                        }
                    }
                }
            }
        }
        if (importing) Dialog({}) { Puff(Modifier.fillMaxWidth(), padding = PaddingValues(24.dp)) { T("Reading your statement…", 17, Modifier.align(Alignment.Center), bold = true) } }
        report?.let { r -> ReportPopup(r, { addEntries(it) }) { report = null } }
        if (scanning) ScanPopup(scanResult) { scanning = false }
        editing?.let { x ->
            Dialog({ editing = null }, DialogProperties(usePlatformDefaultWidth = false)) {
                Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.BottomCenter) {
                    AddSheet(x, app.txs, app.cats, findName(app.names, x.party).orEmpty(),
                        { note, cat, name ->
                            store.setName(x.party, name)
                            val learned = store.editAndLearn(x.id, note, cat)
                            editing = null
                            if (learned != null) Toast.makeText(this@MainActivity, "Auto-learned habit: ${learned.note} (${learned.category})", Toast.LENGTH_SHORT).show()
                            Thread { Alerts.checkBudget(this@MainActivity) }.start()
                        },
                        { store.addCategory(it) }, { store.delete(x.id); editing = null },
                        { store.setSkip(x.id, it); editing = null; Toast.makeText(this@MainActivity, if (it) "Kept as separate money" else "Counted in budget again", Toast.LENGTH_SHORT).show() },
                        { trailOf = x.id; trailSession.resetFor(x); tab = "trail"; editing = null },
                        { addExtra(x.amount); editing = null; Toast.makeText(this@MainActivity, "Added ${money(x.amount)} to extra budget", Toast.LENGTH_SHORT).show() })
                }
            }
        }
    }
}
