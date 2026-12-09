package com.personal.voiceanswer

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat

class MainActivity : Activity() {

    // ------------------------------------------------------------------ palette (light / dark)
    private val dark get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val cBg get() = if (dark) 0xFF0B1220.toInt() else 0xFFF3F6F9.toInt()
    private val cCard get() = if (dark) 0xFF131C2E.toInt() else Color.WHITE
    private val cText get() = if (dark) 0xFFE5E7EB.toInt() else 0xFF111827.toInt()
    private val cSub get() = if (dark) 0xFF94A3B8.toInt() else 0xFF6B7280.toInt()
    private val cLine get() = if (dark) 0xFF243047.toInt() else 0xFFE5E7EB.toInt()
    private val cField get() = if (dark) 0xFF0F172A.toInt() else 0xFFF3F4F6.toInt()
    private val cGreen get() = if (dark) 0xFF34D399.toInt() else 0xFF0E9F6E.toInt()
    private val cAmber = 0xFFF59E0B.toInt()
    private val cRed = 0xFFEF4444.toInt()
    private val gradA = 0xFF0EA5E9.toInt()
    private val gradB = 0xFF10B981.toInt()

    // ------------------------------------------------------------------ views
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var masterSwitch: Switch
    private val stepRows = mutableListOf<StepRow>()
    private lateinit var langChips: List<TextView>
    private lateinit var answerEdit: EditText
    private lateinit var rejectEdit: EditText
    private lateinit var phraseMsg: TextView
    private lateinit var micButton: FrameLayout
    private lateinit var micIcon: ImageView
    private lateinit var testOut: TextView
    private lateinit var logText: TextView
    private lateinit var logToggle: TextView
    private var logExpanded = false
    private var testListener: PhraseListener? = null

    private class StepRow(val badge: TextView, val title: TextView, val sub: TextView, val check: () -> Boolean?)

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun pxf(v: Int) = v * resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = cBg

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(12), px(16), px(32))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(cBg); addView(col); isFillViewport = true
        }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(scroll)

        col.addView(buildHero())
        col.addView(buildSetupCard())
        col.addView(buildVoiceCard())
        col.addView(buildTestCard())
        col.addView(buildLogCard())
        col.addView(label(versionLine(), 12f, cSub).apply { gravity = Gravity.CENTER; setPadding(0, px(16), 0, 0) })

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

    // ================================================================== sections

    private fun buildHero(): View {
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(20), px(20), px(18))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(gradA, gradB)).apply {
                cornerRadius = pxf(24)
            }
            elevation = pxf(2)
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_fg)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
        }, LinearLayout.LayoutParams(px(56), px(56)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), 0, 0, 0) }
        titles.addView(label("AirPick", 26f, Color.WHITE, bold = true))
        titles.addView(label("Answer calls with your voice · 100% offline", 13f, 0xE6FFFFFF.toInt()))
        top.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        hero.addView(top)

        val statusBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14), px(12), px(10), px(12))
            background = rounded(0x26FFFFFF, 16)
        }
        val st = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        statusTitle = label("", 16f, Color.WHITE, bold = true)
        statusSub = label("", 12.5f, 0xE6FFFFFF.toInt())
        st.addView(statusTitle); st.addView(statusSub)
        statusBox.addView(st, LinearLayout.LayoutParams(0, -2, 1f))
        masterSwitch = Switch(this).apply {
            isChecked = Prefs.enabled(this@MainActivity)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(0xFF065F46.toInt(), 0x55FFFFFF)
            )
            setOnCheckedChangeListener { _, v -> Prefs.setEnabled(this@MainActivity, v); refresh() }
        }
        statusBox.addView(masterSwitch)
        hero.addView(statusBox, lp(top = 16))
        return hero
    }

    private fun buildSetupCard(): View {
        val card = card("Setup", "One-time. Tap any step that isn't green.")
        card.addView(step("Permissions", "Microphone, phone and call control", { permsOk() }) { requestPerms() })
        card.addView(step("Accessibility", "Answers calls if the normal way is blocked", { a11yOk() }) { openAccessibility() })
        card.addView(step("Notification access", "Turns on the speaker after answering", { CallNotificationListener.hasAccess(this) }) { openNotificationAccess() })
        card.addView(step("Run in background", "Stops Android from putting AirPick to sleep", { batteryOk() }) { requestBattery() })
        card.addView(step("Auto-start", "Xiaomi, Oppo, Vivo, Realme, Huawei, Samsung", { null }) { openAutostart() })

        val hint = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(12), px(14), px(12))
            background = rounded(if (dark) 0x22F59E0B else 0x14F59E0B, 14)
        }
        hint.addView(label("Toggle greyed out or \"Restricted setting\"?", 13.5f, cText, bold = true))
        hint.addView(label("Open App info → ⋮ (top right) → Allow restricted settings, then try the step again.", 13f, cSub))
        hint.addView(link("Open App info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        card.addView(hint, lp(top = 12))
        return card
    }

    private fun buildVoiceCard(): View {
        val card = card("Voice commands", "Say these while the phone is ringing.")

        card.addView(fieldLabel("Language"))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        langChips = Lang.entries.map { l ->
            TextView(this).apply {
                text = l.label; textSize = 14f; gravity = Gravity.CENTER; tag = l
                setPadding(px(16), px(10), px(16), px(10))
                isEnabled = ModelManager.isBundled(this@MainActivity, l)
                setOnClickListener {
                    Prefs.setLang(this@MainActivity, l); styleChips(); loadPhrases(); prepareModel(l)
                }
            }.also { chips.addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(8) }) }
        }
        card.addView(chips)
        styleChips()

        card.addView(fieldLabel("To answer, say"))
        answerEdit = field().also { card.addView(it) }
        card.addView(fieldLabel("To reject, say"))
        rejectEdit = field().also { card.addView(it) }

        val rejectRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        rejectRow.addView(label("Allow rejecting calls by voice", 14f, cText), LinearLayout.LayoutParams(0, -2, 1f))
        rejectRow.addView(Switch(this).apply {
            isChecked = Prefs.rejectEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setRejectEnabled(this@MainActivity, v) }
        })
        card.addView(rejectRow, lp(top = 10))

        phraseMsg = label("", 13f, cSub).also { card.addView(it, lp(top = 6)) }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(primaryButton("Save phrases") { savePhrases() }, LinearLayout.LayoutParams(0, px(48), 1f).apply { marginEnd = px(10) })
        row.addView(secondaryButton("Reset") {
            val l = Prefs.lang(this); Prefs.setPhrases(this, l, l.defaultAnswer, l.defaultReject); loadPhrases()
            phraseMsg.setTextColor(cSub); phraseMsg.text = "Reset to the default phrases."
        }, LinearLayout.LayoutParams(px(110), px(48)))
        card.addView(row, lp(top = 8))
        card.addView(label("Tip: 3–4 words work best. Very short phrases can trigger by accident.", 12f, cSub), lp(top = 10))
        return card
    }

    private fun buildTestCard(): View {
        val card = card("Try it", "Practice your phrase. Nothing is answered during a test.")
        val center = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        micButton = FrameLayout(this).apply {
            background = ripple(GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(gradA, gradB)).apply {
                shape = GradientDrawable.OVAL
            })
            elevation = pxf(4)
            isClickable = true
            setOnClickListener { toggleTest() }
        }
        micIcon = ImageView(this).apply { setImageResource(R.drawable.ic_mic) }
        micButton.addView(micIcon, FrameLayout.LayoutParams(px(40), px(40), Gravity.CENTER))
        center.addView(micButton, LinearLayout.LayoutParams(px(88), px(88)).apply { topMargin = px(6) })
        testOut = label("Tap the microphone and say your phrase", 14f, cSub).apply {
            gravity = Gravity.CENTER; setPadding(px(8), px(14), px(8), 0)
        }
        center.addView(testOut, LinearLayout.LayoutParams(-1, -2))
        card.addView(center)
        return card
    }

    private fun buildLogCard(): View {
        val card = card("Activity", "What happened on recent calls. Useful if something doesn't work.")
        logText = label("", 11.5f, cSub).apply {
            typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
            setPadding(px(12), px(10), px(12), px(10)); background = rounded(cField, 12)
        }
        card.addView(logText)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        logToggle = link("Show all") { logExpanded = !logExpanded; refresh() }
        row.addView(logToggle, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(link("Clear") { EventLog.clear(this); refresh() })
        card.addView(row)
        return card
    }

    // ================================================================== state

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
        stepRows.forEachIndexed { i, r ->
            when (r.check()) {
                true -> { r.badge.text = "✓"; r.badge.setTextColor(Color.WHITE); r.badge.background = circle(cGreen) }
                false -> { r.badge.text = "${i + 1}"; r.badge.setTextColor(cAmber); r.badge.background = ring(cAmber) }
                null -> { r.badge.text = "${i + 1}"; r.badge.setTextColor(cSub); r.badge.background = ring(cLine) }
            }
        }
        val p = permsOk(); val a = a11yOk(); val b = batteryOk(); val n = CallNotificationListener.hasAccess(this)
        val on = Prefs.enabled(this)
        masterSwitch.isChecked = on
        val (title, sub) = when {
            !on -> "Paused" to "Turn on to listen when your phone rings"
            !p || !a -> "Setup needed" to "Finish the steps below to start"
            !n -> "Almost ready" to "Allow notification access so the speaker turns on"
            !b -> "Almost ready" to "Allow running in background so it stays reliable"
            else -> "Ready" to "Say \"${Prefs.answerPhrase(this)}\" when the phone rings"
        }
        statusTitle.text = (if (title == "Ready") "● " else "○ ") + title
        statusSub.text = sub

        val lines = EventLog.read(this).lines().filter { it.isNotBlank() }.reversed()
        logText.text = (if (logExpanded) lines else lines.take(6)).joinToString("\n").ifBlank { "No activity yet." }
        logToggle.text = if (logExpanded) "Show less" else "Show all (${lines.size})"
        logToggle.visibility = if (lines.size > 6) View.VISIBLE else View.INVISIBLE
    }

    private fun versionLine(): String = try {
        "AirPick ${packageManager.getPackageInfo(packageName, 0).versionName} · works offline · no data leaves your phone"
    } catch (_: Exception) { "AirPick" }

    // ================================================================== actions

    private fun requestPerms() {
        val missing = requiredPerms().filterNot(::granted)
        if (missing.isEmpty()) { toast("All permissions are already allowed"); return }
        requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        CallAutoAnswerService.instance?.registerCallListener()
        if (!permsOk()) toast("Some permissions were denied. If no popup appears, allow them in App info → Permissions.")
        refresh()
    }

    private fun openAccessibility() {
        toast("Find AirPick under \"Installed apps\" or \"Downloaded apps\" and turn it on")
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
        if (batteryOk()) { toast("Already allowed"); return }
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
        toast("No auto-start screen on this phone (usually not needed). Opening App info instead.")
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun loadPhrases() {
        val l = Prefs.lang(this)
        answerEdit.setText(Prefs.answerPhrase(this, l))
        rejectEdit.setText(Prefs.rejectPhrase(this, l))
    }

    private fun prepareModel(l: Lang) {
        if (ModelManager.isReady(this, l)) return
        phraseMsg.setTextColor(cSub)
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
        fun err(s: String) { phraseMsg.setTextColor(cRed); phraseMsg.text = s }
        if (a.isEmpty() || r.isEmpty()) return err("Phrases can't be empty.")
        if (a == r) return err("Answer and reject phrases must be different.")
        if (a.split(' ').size < 2 || r.split(' ').size < 2) return err("Use at least 2 words (3–4 is best).")
        phraseMsg.setTextColor(cSub); phraseMsg.text = "Checking words…"
        Thread {
            val missing = try {
                (ModelManager.missingWords(this, l, a) + ModelManager.missingWords(this, l, r)).distinct()
            } catch (e: Exception) { listOf("(error: ${e.message})") }
            runOnUiThread {
                if (missing.isEmpty()) {
                    Prefs.setPhrases(this, l, a, r)
                    answerEdit.setText(a); rejectEdit.setText(r)
                    phraseMsg.setTextColor(cGreen); phraseMsg.text = "✓ Saved"
                    refresh()
                } else {
                    err("Not saved — the ${l.label} model doesn't know: ${missing.joinToString(", ")}. Try other words" +
                        if (l == Lang.TE) " (Telugu script, e.g. ఫోన్, కాల్)." else ".")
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
        testOut.setTextColor(cSub); testOut.text = "Getting ready…"
        micIcon.setImageResource(R.drawable.ic_stop); micButton.alpha = 0.85f
        testListener = PhraseListener(
            this, l, phrases,
            onHeard = { testOut.setTextColor(cSub); testOut.text = "Heard \"$it\" — not a match, try again" },
            onMatch = { action ->
                testOut.setTextColor(cGreen)
                testOut.text = if (action == CallAction.ANSWER) "✓ Answer phrase recognised" else "✓ Reject phrase recognised"
                testListener = null; resetMic()
            },
            onError = { testOut.setTextColor(cRed); testOut.text = it; testListener = null; resetMic() },
        ).also { it.start() }
        testOut.postDelayed({ if (testListener != null) testOut.text = "Listening… say your phrase" }, 1200)
    }

    private fun stopTest() {
        testListener?.stop(); testListener = null
        if (::micIcon.isInitialized) resetMic()
    }

    private fun resetMic() { micIcon.setImageResource(R.drawable.ic_mic); micButton.alpha = 1f }

    // ================================================================== tiny UI kit

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(top) }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply { setColor(color); cornerRadius = pxf(radiusDp) }
    private fun circle(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    private fun ring(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(px(2), color) }
    private fun ripple(content: Drawable) = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, null)

    private fun label(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun card(title: String, subtitle: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(18), px(18), px(18), px(18))
        background = rounded(cCard, 20).apply { if (!dark) setStroke(1, cLine) }
        layoutParams = lp(top = 14)
        addView(label(title, 18f, cText, bold = true))
        addView(label(subtitle, 13f, cSub).apply { setPadding(0, px(2), 0, px(10)) })
    }

    private fun step(title: String, subtitle: String, check: () -> Boolean?, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4), px(10), px(4), px(10))
            background = RippleDrawable(ColorStateList.valueOf(0x220E9F6E), null, rounded(Color.WHITE, 12))
            isClickable = true; setOnClickListener { onClick() }
        }
        val badge = label("", 14f, cSub, bold = true).apply { gravity = Gravity.CENTER }
        row.addView(badge, LinearLayout.LayoutParams(px(30), px(30)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), 0, px(8), 0) }
        val t = label(title, 15.5f, cText, bold = true)
        val s = label(subtitle, 12.5f, cSub)
        texts.addView(t); texts.addView(s)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label("›", 22f, cSub))
        stepRows += StepRow(badge, t, s, check)
        return row
    }

    private fun fieldLabel(s: String) = label(s, 13f, cSub, bold = true).apply { setPadding(0, px(12), 0, px(6)) }

    private fun field() = EditText(this).apply {
        isSingleLine = true; textSize = 16f; setTextColor(cText); setHintTextColor(cSub)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setPadding(px(14), px(12), px(14), px(12))
        background = rounded(cField, 12)
        layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun styleChips() {
        val cur = Prefs.lang(this)
        langChips.forEach { chip ->
            val sel = chip.tag == cur
            chip.setTextColor(if (sel) Color.WHITE else cText)
            chip.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            chip.background = if (sel) rounded(cGreen, 22) else rounded(cField, 22)
            chip.alpha = if (chip.isEnabled) 1f else 0.4f
        }
    }

    private fun primaryButton(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = ripple(rounded(cGreen, 14)); isClickable = true
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 15f; gravity = Gravity.CENTER; setTextColor(cText)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = RippleDrawable(ColorStateList.valueOf(0x22000000), rounded(cField, 14), null); isClickable = true
        setOnClickListener { onClick() }
    }

    private fun link(text: String, onClick: () -> Unit) = label(text, 14f, cGreen, bold = true).apply {
        setPadding(0, px(10), px(8), px(2)); isClickable = true; setOnClickListener { onClick() }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
