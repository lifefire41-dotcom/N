package com.nbot.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.DisplayMetrics
import android.view.WindowManager
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

object Defaults {
    const val SCRIPT = """// N Bot script
// Commands: tap x y [ms] | swipe x1 y1 x2 y2 [ms] | wait ms
//           waitcolor x y RRGGBB timeoutMs | ifcolor x y RRGGBB ... else ... end
//           repeat N|forever ... end | log text | stop
// x,y = pixels or % of screen (example: 87% 88%)
log Chicken Road bot started
repeat 20
  waitcolor 87% 88% 22C55E 4000
  tap 87% 88%
  wait 250
end
log Done
"""
}

class ScriptError(msg: String) : Exception(msg)
private class StopSignal : Exception()

sealed class Node {
    abstract val line: Int
    class Cmd(override val line: Int, val t: List<String>) : Node()
    class Rep(override val line: Int, val n: Int, val body: List<Node>) : Node()
    class If(override val line: Int, val t: List<String>, val a: List<Node>, val b: List<Node>) : Node()
}

object ScriptEngine {
    @Volatile var running = false
        private set
    @Volatile private var cancel = false
    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())
    val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val known = setOf("tap", "swipe", "wait", "waitcolor", "log", "stop")

    private fun notifyState() {
        main.post { listeners.forEach { try { it() } catch (_: Throwable) {} } }
    }

    // ---------- parser ----------
    fun parse(code: String): List<Node> {
        val lines = ArrayList<Pair<Int, String>>()
        code.lines().forEachIndexed { i, l ->
            val s = l.trim()
            if (s.isNotEmpty() && !s.startsWith("//") && !s.startsWith("#")) lines.add((i + 1) to s)
        }
        val pos = intArrayOf(0)
        return block(lines, pos, emptySet())
    }

    private fun expectEnd(L: List<Pair<Int, String>>, p: IntArray, ln: Int) {
        if (p[0] >= L.size || L[p[0]].second.lowercase() != "end")
            throw ScriptError("Line $ln: missing 'end'")
        p[0]++
    }

    private fun block(L: List<Pair<Int, String>>, p: IntArray, stop: Set<String>): List<Node> {
        val out = ArrayList<Node>()
        while (p[0] < L.size) {
            val (ln, s) = L[p[0]]
            val t = s.split(Regex("\\s+"))
            val h = t[0].lowercase()
            if (h in stop) return out
            p[0]++
            when (h) {
                "end", "else" -> throw ScriptError("Line $ln: '$h' has no matching start")
                "repeat" -> {
                    val arg = t.getOrNull(1)?.lowercase()
                    val n = if (arg == "forever") Int.MAX_VALUE
                    else arg?.toIntOrNull() ?: throw ScriptError("Line $ln: use 'repeat 10' or 'repeat forever'")
                    val body = block(L, p, setOf("end"))
                    expectEnd(L, p, ln)
                    out.add(Node.Rep(ln, n, body))
                }
                "ifcolor" -> {
                    val a = block(L, p, setOf("else", "end"))
                    var b: List<Node> = emptyList()
                    if (p[0] < L.size && L[p[0]].second.lowercase() == "else") {
                        p[0]++
                        b = block(L, p, setOf("end"))
                    }
                    expectEnd(L, p, ln)
                    out.add(Node.If(ln, t, a, b))
                }
                else -> {
                    if (h !in known) throw ScriptError("Line $ln: unknown command '${t[0]}'")
                    out.add(Node.Cmd(ln, t))
                }
            }
        }
        return out
    }

    // ---------- control ----------
    fun start(code: String) {
        if (running) return
        val nodes = try { parse(code) } catch (e: ScriptError) {
            NLog.e(e.message ?: "script error"); return
        }
        if (NBotAccessibilityService.instance == null) {
            NLog.e("Accessibility Service is OFF. Turn it on first (Home > Accessibility).")
            return
        }
        cancel = false
        running = true
        notifyState()
        NLog.ok("Bot started")
        val ctx = NApp.instance
        thread = Thread {
            val wl = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nbot:run")
            try {
                wl.acquire(30 * 60 * 1000L)
                exec(nodes, ctx)
                NLog.ok("Script finished")
            } catch (e: StopSignal) {
                NLog.i("Bot stopped")
            } catch (e: ScriptError) {
                NLog.e(e.message ?: "script error")
            } catch (e: Throwable) {
                NLog.e("${e.javaClass.simpleName}: ${e.message}")
            } finally {
                try { if (wl.isHeld) wl.release() } catch (_: Throwable) {}
                running = false
                notifyState()
            }
        }.also { it.name = "nbot-script"; it.start() }
    }

    fun stop() {
        cancel = true
        thread?.interrupt()
    }

    // ---------- executor ----------
    private fun chk() { if (cancel) throw StopSignal() }

    private fun sleep(ms: Long) {
        try { if (ms > 0) Thread.sleep(ms) } catch (e: InterruptedException) { throw StopSignal() }
        chk()
    }

    private fun exec(ns: List<Node>, ctx: Context) {
        for (n in ns) {
            chk()
            when (n) {
                is Node.Cmd -> cmd(n, ctx)
                is Node.Rep -> {
                    var i = 0
                    while (i < n.n) {
                        chk()
                        exec(n.body, ctx)
                        i++
                        if (n.body.isEmpty()) sleep(1)
                    }
                }
                is Node.If -> if (colorAt(n.t, n.line, ctx)) exec(n.a, ctx) else exec(n.b, ctx)
            }
        }
    }

    private fun dims(ctx: Context): Pair<Int, Int> {
        val dm = DisplayMetrics()
        (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    private fun coord(s: String, total: Int, ln: Int): Float = try {
        if (s.endsWith("%")) s.dropLast(1).toFloat() / 100f * total else s.toFloat()
    } catch (e: NumberFormatException) {
        throw ScriptError("Line $ln: bad number '$s'")
    }

    private fun hex(s: String, ln: Int): Int = try {
        s.removePrefix("#").toInt(16) and 0xFFFFFF
    } catch (e: NumberFormatException) {
        throw ScriptError("Line $ln: bad color '$s' (use RRGGBB)")
    }

    private fun near(a: Int, b: Int, tol: Int = 45): Boolean =
        abs((a shr 16 and 255) - (b shr 16 and 255)) <= tol &&
        abs((a shr 8 and 255) - (b shr 8 and 255)) <= tol &&
        abs((a and 255) - (b and 255)) <= tol

    private fun colorAt(t: List<String>, ln: Int, ctx: Context): Boolean {
        if (t.size < 4) throw ScriptError("Line $ln: usage: ${t[0]} x y RRGGBB")
        val (w, h) = dims(ctx)
        val x = coord(t[1], w, ln)
        val y = coord(t[2], h, ln)
        val want = hex(t[3], ln)
        val cap = CaptureService.instance
            ?: throw ScriptError("Line $ln: Screen capture is OFF. Press 'Start screen capture' first.")
        val got = cap.pixel(x.toInt(), y.toInt()) ?: return false
        return near(got, want)
    }

    private fun cmd(c: Node.Cmd, ctx: Context) {
        val t = c.t
        val ln = c.line
        val (w, h) = dims(ctx)
        fun a(i: Int): String = t.getOrNull(i)
            ?: throw ScriptError("Line $ln: '${t[0]}' needs more arguments")
        when (t[0].lowercase()) {
            "tap" -> {
                val svc = NBotAccessibilityService.instance ?: throw ScriptError("Accessibility Service turned off")
                val x = coord(a(1), w, ln)
                val y = coord(a(2), h, ln)
                val d = t.getOrNull(3)?.toLongOrNull() ?: 30L
                if (!svc.gesture(x, y, x, y, d)) NLog.w("Line $ln: tap not delivered")
            }
            "swipe" -> {
                val svc = NBotAccessibilityService.instance ?: throw ScriptError("Accessibility Service turned off")
                val d = t.getOrNull(5)?.toLongOrNull() ?: 200L
                if (!svc.gesture(coord(a(1), w, ln), coord(a(2), h, ln), coord(a(3), w, ln), coord(a(4), h, ln), d))
                    NLog.w("Line $ln: swipe not delivered")
            }
            "wait" -> sleep(a(1).toLongOrNull() ?: throw ScriptError("Line $ln: wait needs milliseconds"))
            "waitcolor" -> {
                val to = a(4).toLongOrNull() ?: throw ScriptError("Line $ln: waitcolor needs timeout in ms")
                val end = System.currentTimeMillis() + to
                var ok = false
                while (System.currentTimeMillis() < end) {
                    chk()
                    if (colorAt(t, ln, ctx)) { ok = true; break }
                    sleep(10)
                }
                if (!ok) NLog.w("Line $ln: waitcolor timeout")
            }
            "log" -> NLog.i(t.drop(1).joinToString(" "))
            "stop" -> throw StopSignal()
        }
    }
}
