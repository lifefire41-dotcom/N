package com.nbot.app

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

class CaptureService : Service() {
    companion object {
        @Volatile var instance: CaptureService? = null
    }

    private var proj: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var last: Image? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    private fun dataOf(i: Intent?): Intent? =
        if (Build.VERSION.SDK_INT >= 33) i?.getParcelableExtra("data", Intent::class.java)
        else i?.getParcelableExtra("data")

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val n = Notification.Builder(this, NApp.CH)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("N Bot")
                .setContentText("Screen capture is running")
                .build()
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else startForeground(2, n)

            val code = intent?.getIntExtra("code", 0) ?: 0
            val data = dataOf(intent)
            if (data == null) { stopSelf(); return START_NOT_STICKY }

            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = mpm.getMediaProjection(code, data)
            proj = p
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    NLog.w("Screen capture stopped")
                    cleanup()
                    stopSelf()
                }
            }, Handler(Looper.getMainLooper()))

            val dm = DisplayMetrics()
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
            val w = dm.widthPixels
            val h = dm.heightPixels
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            reader = r
            vd = p.createVirtualDisplay(
                "nbot", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                r.surface, null, null
            )
            instance = this
            NLog.ok("Screen capture ready (${w}x$h)")
        } catch (e: Throwable) {
            NLog.e("Capture error: ${e.javaClass.simpleName}: ${e.message}")
            cleanup()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Returns 0xRRGGBB of the newest frame at (x,y) or null. */
    @Synchronized
    fun pixel(x: Int, y: Int): Int? {
        try {
            reader?.acquireLatestImage()?.let { last?.close(); last = it }
            val img = last ?: return null
            if (x < 0 || y < 0 || x >= img.width || y >= img.height) return null
            val pl = img.planes[0]
            val off = y * pl.rowStride + x * pl.pixelStride
            val b = pl.buffer
            val r = b.get(off).toInt() and 0xFF
            val g = b.get(off + 1).toInt() and 0xFF
            val bl = b.get(off + 2).toInt() and 0xFF
            return (r shl 16) or (g shl 8) or bl
        } catch (e: Throwable) {
            return null
        }
    }

    @Synchronized
    private fun cleanup() {
        instance = null
        try { vd?.release() } catch (_: Throwable) {}
        vd = null
        try { last?.close() } catch (_: Throwable) {}
        last = null
        try { reader?.close() } catch (_: Throwable) {}
        reader = null
        val p = proj
        proj = null
        try { p?.stop() } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }
}
