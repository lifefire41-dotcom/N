package com.nbot.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private val BG = 0xFF0B1410.toInt()
    private val CARD = 0xFF14241B.toInt()
    private val GREEN = 0xFF22FF66.toInt()
    private val main = Handler(Looper.getMainLooper())

    private lateinit var status: TextView
    private lateinit var floatBtn: Button
    private lateinit var editor: EditText
    private lateinit var info: TextView
    private lateinit var console: TextView
    private lateinit var consoleScroll: ScrollView
    private lateinit var panels: List<View>
    private val stateListener: () -> Unit = { refresh() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val prefs get() = getSharedPreferences("nbot", Context.MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
        val crash = prefs.getString("crash", null)
        if (crash != null) {
            NLog.e("Previous crash:\n" + crash.take(900))
            prefs.edit().remove("crash").apply()
        }
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        ScriptEngine.listeners.add(stateListener)
        NLog.listener = { console.text = NLog.text(); consoleScroll.post { consoleScroll.fullScroll(View.FOCUS_DOWN) } }
        console.text = NLog.text()
        refresh()
    }

    override fun onPause() {
        saveScript()
        ScriptEngine.listeners.remove(stateListener)
        NLog.listener = null
        super.onPause()
    }

    // ---------- UI helpers ----------
    private fun round(fill: Int, stroke: Int) = GradientDrawable().apply {
        cornerRadius = dp(12).toFloat(); setColor(fill); setStroke(dp(1), stroke)
    }

    private fun btn(t: String, c: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 15f; setTextColor(Color.WHITE)
        background = round(CARD, GREEN)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) }
        setOnClickListener {
            try { c() } catch (e: Throwable) { NLog.e("${e.javaClass.simpleName}: ${e.message}") }
            main.postDelayed({ refresh() }, 700)
        }
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        v.forEach {
            it.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { topMargin = dp(8); marginStart = dp(4); marginEnd = dp(4) }
            addView(it)
        }
    }

    private fun label(t: String, sp: Float = 14f) = TextView(this).apply {
        text = t; textSize = sp; setTextColor(Color.WHITE)
    }

    private fun build() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setOnApplyWindowInsetsListener { v, ins ->
                v.setPadding(
                    ins.systemWindowInsetLeft + dp(12), ins.systemWindowInsetTop + dp(8),
                    ins.systemWindowInsetRight + dp(12), ins.systemWindowInsetBottom + dp(8)
                )
                ins
            }
        }
        val title = TextView(this).apply {
            text = "N Bot"; textSize = 28f; setTypeface(null, Typeface.BOLD_ITALIC)
            setTextColor(GREEN); gravity = Gravity.CENTER
        }
        val tabs = row(btn("Home") { show(0) }, btn("Editor") { show(1) }, btn("Console") { show(2) })

        val home = homePanel()
        val edit = editorPanel()
        val cons = consolePanel()
        panels = listOf(home, edit, cons)
        val frame = FrameLayout(this)
        panels.forEach {
            frame.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        root.addView(title)
        root.addView(tabs)
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        show(0)
    }

    private fun show(i: Int) { panels.forEachIndexed { k, p -> p.visibility = if (k == i) View.VISIBLE else View.GONE } }

    private fun homePanel(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(16)) }
        status = label("", 15f).apply { background = round(CARD, GREEN); setPadding(dp(14), dp(12), dp(14), dp(12)) }
        col.addView(status)
        col.addView(btn("1. Display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        col.addView(btn("2. Accessibility Service") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        col.addView(btn("3. Start screen capture") {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(mpm.createScreenCaptureIntent(), 100)
        })
        col.addView(btn("4. Notification permission") {
            if (Build.VERSION.SDK_INT >= 33)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        })
        floatBtn = btn("Enable Floating N") {
            if (FloatingService.instance != null) stopService(Intent(this, FloatingService::class.java))
            else if (!Settings.canDrawOverlays(this)) NLog.e("Allow 'Display over other apps' first (button 1).")
            else startForegroundService(Intent(this, FloatingService::class.java))
        }
        col.addView(floatBtn)
        col.addView(row(btn("Run Test") { runTest() }, btn("Stop Bot") { ScriptEngine.stop() }))
        col.addView(btn("Stop screen capture") { stopService(Intent(this, CaptureService::class.java)) })
        col.addView(label("\nTip: tap the green N over the game to start/stop the bot. Drag it to move.", 13f))
        return ScrollView(this).apply { addView(col) }
    }

    private fun editorPanel(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        editor = EditText(this).apply {
            setText(prefs.getString("script", Defaults.SCRIPT))
            typeface = Typeface.MONOSPACE; textSize = 13f
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            gravity = Gravity.TOP or Gravity.START
            background = round(CARD, GREEN)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { updateInfo() }
            })
        }
        info = label("", 13f).apply { setTextColor(GREEN) }
        col.addView(editor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })
        col.addView(info)
        col.addView(row(btn("Save") { saveScript(); NLog.ok("Script saved") }, btn("Clear") { editor.setText("") }))
        col.addView(row(btn("Example") { editor.setText(Defaults.SCRIPT) }, btn("Run Test") { runTest() }))
        updateInfo()
        return col
    }

    private fun consolePanel(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        console = TextView(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 12f; setTextColor(GREEN)
            setPadding(dp(10), dp(10), dp(10), dp(10)); setTextIsSelectable(true)
        }
        consoleScroll = ScrollView(this).apply { background = round(CARD, GREEN); addView(console) }
        col.addView(consoleScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })
        col.addView(btn("Clear console") { NLog.clear() })
        return col
    }

    // ---------- logic ----------
    private fun updateInfo() {
        val n = editor.text.toString().lines().count { it.isNotBlank() }
        val err = try { ScriptEngine.parse(editor.text.toString()); "Ready" } catch (e: ScriptError) { e.message ?: "error" }
        info.text = "Lines: $n | Status: $err"
    }

    private fun saveScript() { if (::editor.isInitialized) prefs.edit().putString("script", editor.text.toString()).apply() }

    private fun runTest() {
        saveScript()
        val code = editor.text.toString()
        NLog.i("Starting in 3 seconds - switch to the game now")
        main.postDelayed({ ScriptEngine.start(code) }, 3000)
    }

    private fun refresh() {
        if (!::status.isInitialized) return
        fun m(b: Boolean) = if (b) "✅" else "❌"
        status.text = "Overlay permission: ${m(Settings.canDrawOverlays(this))}\n" +
            "Accessibility: ${m(NBotAccessibilityService.instance != null)}\n" +
            "Screen capture: ${m(CaptureService.instance != null)}\n" +
            "Floating N: ${m(FloatingService.instance != null)}\n" +
            "Bot: ${if (ScriptEngine.running) "RUNNING" else "READY"}"
        floatBtn.text = if (FloatingService.instance != null) "Disable Floating N" else "Enable Floating N"
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100) {
            if (resultCode == RESULT_OK && data != null) {
                startForegroundService(
                    Intent(this, CaptureService::class.java).putExtra("code", resultCode).putExtra("data", data)
                )
            } else NLog.w("Screen capture permission denied")
        }
    }
}
