package com.barmo.vr.screen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * Foreground service that holds the user-approved MediaProjection and publishes frames.
 * Required by Android: a visible notification while capturing.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var lastFrame = 0L
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        beginCapture(code, data)
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen capture", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("BARMO VR is mirroring your screen")
            .setContentText("Stop it from the Phone screen window.")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun beginCapture(code: Int, data: Intent) {
        val t = thread ?: HandlerThread("barmo-capture").also { it.start(); thread = it }
        val handler = Handler(t.looper)
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        if (proj == null) {
            stopSelf()
            return
        }
        projection = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val w = (((dm.widthPixels * 0.5f).toInt()) and 1.inv()).coerceAtLeast(2)
        val h = (((dm.heightPixels * 0.5f).toInt()) and 1.inv()).coerceAtLeast(2)

        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        display = proj.createVirtualDisplay(
            "barmo-mirror", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
        )
        running = true
        r.setOnImageAvailableListener({ rd ->
            val img = rd.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.uptimeMillis()
                if (now - lastFrame < 100) return@setOnImageAvailableListener
                lastFrame = now
                val plane = img.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * w
                val paddedW = w + rowPadding / pixelStride
                val bmp = Bitmap.createBitmap(paddedW, h, Bitmap.Config.ARGB_8888)
                if (buffer.remaining() >= rowStride * h) {
                    bmp.copyPixelsFromBuffer(buffer)
                } else {
                    // Some devices omit trailing padding on the last row; copy safely row by row.
                    val bytes = ByteArray(rowStride * h)
                    buffer.get(bytes, 0, minOf(buffer.remaining(), bytes.size))
                    bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(bytes))
                }
                val cropped = if (paddedW != w) {
                    Bitmap.createBitmap(bmp, 0, 0, w, h).also { bmp.recycle() }
                } else bmp
                mainHandler.post { frameListener?.invoke(cropped) }
            } catch (_: Exception) {
                // skip a malformed frame
            } finally {
                img.close()
            }
        }, handler)
    }

    override fun onDestroy() {
        running = false
        display?.release(); display = null
        reader?.close(); reader = null
        projection?.stop(); projection = null
        thread?.quitSafely(); thread = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL = "barmo_capture"
        private const val NOTIF_ID = 42

        @Volatile var frameListener: ((Bitmap) -> Unit)? = null
        @Volatile var running = false

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ScreenCaptureService::class.java))
        }
    }
}
