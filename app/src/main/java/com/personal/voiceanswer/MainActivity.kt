package com.personal.voiceanswer

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private lateinit var stepPerms: Button
    private lateinit var stepA11y: Button
    private lateinit var stepBattery: Button
    private lateinit var stepNotif: Button
    private lateinit var statusText: TextView
    private lateinit var answerEdit: EditText
    private lateinit var rejectEdit: EditText
    private lateinit var phraseMsg: TextView
    private lateinit var testBtn: Button
    private lateinit var testOut: TextView
    private lateinit var logText: TextView
    private var testListener: PhraseListener? = null

    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(28), px(20), px(28))
        }
        val scroll = ScrollView(this).apply { addView(col); isFillViewport = true }
        // Keep content out from under status / navigation bars on Android 15 edge-to-edge
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)

        col.addView(text("VoiceAnswer", 26f, bold = true))
        col.addView(text("Answer calls hands-free by voice. 100% offline.", 14f, Color.GRAY))
        statusText = text("", 15f, bold = true).also { it.setPadding(0, px(12), 0, px(4)) }
        col.addView(statusText)

        // ---- Setup checklist
        col.addView(header("Setup"))
        stepPerms = button { requestPerms() }
        stepA11y = button { openAccessibility() }
        stepNotif = button { openNotificationAccess() }
        stepBattery = button { requestBattery() }
        col.addView(stepPerms); col.addView(stepA11y); col.addView(stepNotif); col.addView(stepBattery)
        col.addView(button("5. Allow auto-start (Xiaomi / Oppo / Vivo / Realme / Huawei / Samsung)") { openAutostart() })
        col.addView(text(
            "Can't switch on VoiceAnswer in Accessibility (greyed out / \"Restricted setting\")? " +
                "Open App info → ⋮ menu (top right) → \"Allow restricted settings\", then try again. Same for notification access.",
            13f, Color.DKGRAY
        ))
        col.addView(button("Open App info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        // ---- Options
        col.addView(header("Voice commands"))
        col.addView(CheckBox(this).apply {
            text = "Enabled (listen while the phone rings)"
            isChecked = Prefs.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setEnabled(this@MainActivity, v); refresh() }
        })
        col.addView(CheckBox(this).apply {
            text = "Also allow rejecting calls by voice"
            isChecked = Prefs.rejectEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setRejectEnabled(this@MainActivity, v) }
        })

        col.addView(text("Language", 14f, bold = true).also { it.setPadding(0, px(10), 0, 0) })
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        Lang.entries.forEach { l ->
            group.addView(RadioButton(this).apply {
                id = View.generateViewId(); text = l.label; tag = l
                isChecked = Prefs.lang(this@MainActivity) == l
                isEnabled = ModelManager.isBundled(this@MainActivity, l)
            })
        }
        group.setOnCheckedChangeListener { g, id ->
            val l = g.findViewById<RadioButton>(id).tag as Lang
            Prefs.setLang(this, l)
            loadPhrases()
            prepareModel(l)
        }
        col.addView(group)

        col.addView(text("Phrase to ANSWER", 14f, bold = true).also { it.setPadding(0, px(10), 0, 0) })
        answerEdit = EditText(this).apply { isSingleLine = true }
        col.addView(answerEdit)
        col.addView(text("Phrase to REJECT", 14f, bold = true))
        rejectEdit = EditText(this).apply { isSingleLine = true }
        col.addView(rejectEdit)
        phraseMsg = text("", 13f, Color.DKGRAY)
        col.addView(phraseMsg)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Save phrases") { savePhrases() }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(button("Reset") {
            val l = Prefs.lang(this); Prefs.setPhrases(this, l, l.defaultAnswer, l.defaultReject); loadPhrases()
            phraseMsg.text = "Reset to defaults."
        }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(row)

        // ---- Test
        col.addView(header("Test without a call"))
        col.addView(text("Tap Start and say one of your phrases. Nothing is answered during the test.", 13f, Color.DKGRAY))
        testBtn = button("Start test") { toggleTest() }
        col.addView(testBtn)
        testOut = text("", 16f, bold = true)
        col.addView(testOut)

        // ---- Diagnostics
        col.addView(header("Activity log"))
        logText = text("", 11f, Color.DKGRAY).also { it.typeface = Typeface.MONOSPACE; it.setTextIsSelectable(true) }
        col.addView(logText)
        col.addView(button("Clear log") { EventLog.clear(this); refresh() })

        loadPhrases()
        prepareModel(Prefs.lang(this))
    }

    override fun onResume() {
        super.onResume()
        CallAutoAnswerService.instance?.registerCallListener() // in case phone permission was just granted
        refresh()
    }

    override fun onPause() {
        super.onPause()
        stopTest()
    }

    // ------------------------------------------------------------------ state

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun requiredPerms(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.ANSWER_PHONE_CALLS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private fun permsOk() = requiredPerms().all(::granted)

    private fun a11yOk(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, CallAutoAnswerService::class.java)
        return TextUtils.SimpleStringSplitter(':').apply { setString(enabled) }
            .any { ComponentName.unflattenFromString(it) == me }
    }

    private fun batteryOk() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun refresh() {
        val p = permsOk(); val a = a11yOk(); val b = batteryOk(); val n = CallNotificationListener.hasAccess(this)
        stepPerms.text = "${mark(p)} 1. Allow microphone, phone & call permissions"
        stepA11y.text = "${mark(a)} 2. Turn on VoiceAnswer in Accessibility"
        stepNotif.text = "${mark(n)} 3. Allow notification access (turns on the speaker)"
        stepBattery.text = "${mark(b)} 4. Allow running in background (battery)"
        val ready = p && a && Prefs.enabled(this)
        statusText.text = when {
            !Prefs.enabled(this) -> "⏸  Turned off"
            ready && b && n -> "✅  Ready — say your phrase when the phone rings"
            ready && !n -> "⚠️  Answers calls, but finish step 3 so the speaker turns on"
            ready -> "⚠️  Works, but finish step 4 so Android doesn't stop it"
            else -> "❌  Finish the setup steps below"
        }
        statusText.setTextColor(if (ready) Color.rgb(30, 142, 62) else Color.rgb(200, 60, 40))
        logText.text = EventLog.read(this).lines().reversed().joinToString("\n").ifBlank { "(empty)" }
    }

    private fun mark(ok: Boolean) = if (ok) "✅" else "⬜"

    // ------------------------------------------------------------------ actions

    private fun requestPerms() {
        val missing = requiredPerms().filterNot(::granted)
        if (missing.isEmpty()) { toastLike("All permissions already granted"); return }
        requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        CallAutoAnswerService.instance?.registerCallListener()
        if (!permsOk()) {
            toastLike("Some permissions were denied. If no popup appears, allow them in App info → Permissions.")
        }
        refresh()
    }

    private fun openAccessibility() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openNotificationAccess() {
        val cn = ComponentName(this, CallNotificationListener::class.java)
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString()))
                return
            } catch (_: Exception) {}
        }
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    @SuppressLint("BatteryLife")
    private fun requestBattery() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openAutostart() {
        val candidates = listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            "com.asus.mobilemanager" to "com.asus.mobilemanager.entry.FunctionActivity",
            "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity",
        )
        for ((pkg, cls) in candidates) {
            val i = Intent().setComponent(ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(i); return } catch (_: Exception) {}
        }
        toastLike("No auto-start screen on this phone (usually not needed). Opening App info instead.")
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun loadPhrases() {
        val l = Prefs.lang(this)
        answerEdit.setText(Prefs.answerPhrase(this, l))
        rejectEdit.setText(Prefs.rejectPhrase(this, l))
    }

    private fun prepareModel(l: Lang) {
        if (ModelManager.isReady(this, l)) return
        phraseMsg.text = "Preparing ${l.label} speech model (first time only)…"
        Thread {
            val msg = try { ModelManager.ensure(this, l); "${l.label} model ready." } catch (e: Exception) { "Model error: ${e.message}" }
            runOnUiThread { phraseMsg.text = msg; refresh() }
        }.start()
    }

    private fun savePhrases() {
        val l = Prefs.lang(this)
        val a = normalizePhrase(answerEdit.text.toString())
        val r = normalizePhrase(rejectEdit.text.toString())
        if (a.isEmpty() || r.isEmpty()) { phraseMsg.text = "Phrases can't be empty."; return }
        if (a == r) { phraseMsg.text = "Answer and reject phrases must be different."; return }
        if (a.split(' ').size < 2 || r.split(' ').size < 2) {
            phraseMsg.text = "Use at least 2 words (3–4 is best) so normal talk doesn't trigger it."; return
        }
        phraseMsg.text = "Checking words…"
        Thread {
            val missing = try {
                (ModelManager.missingWords(this, l, a) + ModelManager.missingWords(this, l, r)).distinct()
            } catch (e: Exception) { listOf("(error: ${e.message})") }
            runOnUiThread {
                if (missing.isEmpty()) {
                    Prefs.setPhrases(this, l, a, r)
                    answerEdit.setText(a); rejectEdit.setText(r)
                    phraseMsg.text = "✅ Saved."
                } else {
                    phraseMsg.text = "❌ Not saved. The ${l.label} model doesn't know: ${missing.joinToString(", ")}. " +
                        "Try different words" + if (l == Lang.TE) " (Telugu script, e.g. ఫోన్, కాల్)." else "."
                }
            }
        }.start()
    }

    private fun toggleTest() = if (testListener != null) stopTest() else startTest()

    private fun startTest() {
        if (!granted(Manifest.permission.RECORD_AUDIO)) { requestPerms(); return }
        val l = Prefs.lang(this)
        val phrases = linkedMapOf(
            Prefs.answerPhrase(this, l) to CallAction.ANSWER,
            Prefs.rejectPhrase(this, l) to CallAction.REJECT,
        )
        testOut.setTextColor(Color.DKGRAY)
        testOut.text = "Loading model…"
        testBtn.text = "Stop test"
        testListener = PhraseListener(
            this, l, phrases,
            onHeard = { testOut.text = "Heard: \"$it\" (not a match — keep trying)" },
            onMatch = { action ->
                testOut.setTextColor(Color.rgb(30, 142, 62))
                testOut.text = if (action == CallAction.ANSWER) "✅ ANSWER phrase recognised!" else "✅ REJECT phrase recognised!"
                testListener = null; testBtn.text = "Start test"; refresh()
            },
            onError = { testOut.text = "❌ $it"; testListener = null; testBtn.text = "Start test" },
        ).also { it.start() }
        testOut.postDelayed({ if (testListener != null) testOut.text = "Listening… say your phrase" }, 1500)
    }

    private fun stopTest() {
        testListener?.stop(); testListener = null
        if (::testBtn.isInitialized) testBtn.text = "Start test"
    }

    // ------------------------------------------------------------------ view helpers

    private fun text(s: String, size: Float, color: Int = Color.BLACK, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, px(2), 0, px(2))
    }

    private fun header(s: String) = text(s, 18f, Color.rgb(30, 142, 62), bold = true).apply {
        setPadding(0, px(22), 0, px(6))
    }

    private fun button(label: String = "", onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setOnClickListener { onClick() }
    }

    private fun toastLike(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()
}
