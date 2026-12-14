package com.sambhavjain.kharcha

import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*

/** notification दबाने पर छोटी खिड़की: टाइप करते ही सुझाव ("c" -> chai) */
class QuickActivity : ComponentActivity() {
    private var id by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // debug build में screenshot खुले, ताकि नकली data से जाँच हो सके
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM)
        id = intent.getLongExtra("id", 0)
        val store = Store.get(this)
        val theme = savedTheme(this)
        setContent {
            CompositionLocalProvider(LocalTheme provides theme) {
                val x = remember(id) {
                    when {
                        id == DEMO + 1 -> demoTx().copy(id = DEMO + 1, party = "sharmatea@okicici", note = "chai", category = "Chai")
                        id >= DEMO -> demoTx().copy(id = id)
                        else -> store.tx(id)
                    }
                }
                if (x == null) { LaunchedEffect(Unit) { finish() }; return@CompositionLocalProvider }
                val history = remember(id) { store.txs() }
                var cats by remember { mutableStateOf(store.categories()) }
                AddSheet(x, history, cats, findName(store.names(), x.party).orEmpty(), { note, cat, name ->
                    if (x.id < DEMO) { store.setName(x.party, name); store.edit(x.id, note, cat); val app = applicationContext; Thread { Alerts.checkBudget(app) }.start() }
                    Alerts.saved(this@QuickActivity, x.copy(note = note, category = cat))
                    finish()
                }, { if (x.id < DEMO) { store.addCategory(it); cats = store.categories() } }, null, {
                    if (x.id < DEMO) store.setSkip(x.id, it)
                    android.widget.Toast.makeText(this@QuickActivity, if (it) "Kept out of your limit" else "Counted again", android.widget.Toast.LENGTH_SHORT).show()
                    Alerts.cancel(this@QuickActivity, x.id)
                    finish()
                })
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); id = intent.getLongExtra("id", 0) }
}
