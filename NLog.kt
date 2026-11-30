package com.nbot.app

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NLog {
    private val lines = ArrayList<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val main = Handler(Looper.getMainLooper())
    @Volatile var listener: (() -> Unit)? = null

    @Synchronized
    private fun add(level: String, msg: String) {
        lines.add("[${fmt.format(Date())}] $level: $msg")
        if (lines.size > 300) lines.removeAt(0)
        main.post { try { listener?.invoke() } catch (_: Throwable) {} }
    }

    fun i(m: String) = add("INFO", m)
    fun ok(m: String) = add("SUCCESS", m)
    fun w(m: String) = add("WARNING", m)
    fun e(m: String) = add("ERROR", m)

    @Synchronized fun text(): String = lines.joinToString("\n")
    @Synchronized fun clear() { lines.clear(); main.post { listener?.invoke() } }
}
