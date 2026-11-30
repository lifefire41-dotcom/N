package com.nbot.app

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

class FloatingService : Service() {
    companion object {
        @Volatile var instance: FloatingService? = null
    }

    private var wm: WindowManager? = null
    private var btn: TextView? = null
    private val bg = GradientDrawable()
    private val listener: () -> Unit = { update() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val n = Notification.Builder(this, NApp.CH)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("N Bot")
                .setContentText("Floating N button is active")
                .build()
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(3, n)

            if (!Settings.canDrawOverlays(this)) {
                NLog.e("Overlay permission missing (Display over other apps)")
                stopSelf()
                return START_NOT_STICKY
            }
            if (btn == null) show()
            instance = this
        } catch (e: Throwable) {
            NLog.e("Floating button error: ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun show() {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = w
        val d = resources.displayMetrics.density
        val size = (58 * d).toInt()
        bg.shape = GradientDrawable.OVAL
        bg.setStroke((2 * d).toInt(), Color.WHITE)
        val tv = TextView(this).apply {
            text = "N"
            textSize = 26f
            setTypeface(null, Typeface.BOLD_ITALIC)
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            background = bg
            alpha = 0.92f
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = (12 * d).toInt(); y = (300 * d).toInt() }

        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        tv.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx
                    val dy = e.rawY - sy
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    if (moved) {
                        lp.x = ox + dx.toInt(); lp.y = oy + dy.toInt()
                        try { w.updateViewLayout(v, lp) } catch (_: Throwable) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moved) toggle(); true }
                else -> false
            }
        }
        btn = tv
        w.addView(tv, lp)
        ScriptEngine.listeners.add(listener)
        update()
    }

    private fun toggle() {
        if (ScriptEngine.running) ScriptEngine.stop()
        else ScriptEngine.start(
            getSharedPreferences("nbot", MODE_PRIVATE).getString("script", Defaults.SCRIPT) ?: Defaults.SCRIPT
        )
    }

    private fun update() {
        val r = ScriptEngine.running
        btn?.text = if (r) "■" else "N"
        bg.setColor(if (r) 0xFFFF4D4D.toInt() else 0xFF22FF66.toInt())
    }

    override fun onDestroy() {
        ScriptEngine.listeners.remove(listener)
        try { btn?.let { wm?.removeView(it) } } catch (_: Throwable) {}
        btn = null
        instance = null
        super.onDestroy()
    }
}
