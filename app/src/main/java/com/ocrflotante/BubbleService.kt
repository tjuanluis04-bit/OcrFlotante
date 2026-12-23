package com.ocrflotante

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.view.*
import android.widget.ImageView
import android.widget.Toast
import kotlin.math.abs

class BubbleService : Service() {
    companion object {
        var running = false
        var shot: Bitmap? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var projection: MediaProjection? = null
    private var screen: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var bubble: ImageView? = null
    private val timeout = Runnable {
        restore()
        Toast.makeText(this, "No se pudo capturar. Inténtalo otra vez.", Toast.LENGTH_SHORT).show()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    private fun metrics(): DisplayMetrics = DisplayMetrics().also { windows.defaultDisplay.getRealMetrics(it) }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        if (projection != null) return START_NOT_STICKY
        goForeground()
        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data)
        if (p == null) { stopSelf(); return START_NOT_STICKY }
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        projection = p
        val m = metrics()
        screen = p.createVirtualDisplay("ocr", m.widthPixels, m.heightPixels, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, handler)
        addBubble()
        running = true
        return START_NOT_STICKY
    }

    private fun goForeground() {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("ocr", "Burbuja OCR", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, BubbleService::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "ocr").setSmallIcon(R.drawable.ic_scan)
            .setContentTitle("Burbuja activa").setContentText("Tócala para escanear la pantalla")
            .addAction(Notification.Action.Builder(null, "Detener", stop).build()).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, note)
    }

    private fun addBubble() {
        val dp = resources.displayMetrics.density
        val size = (58 * dp).toInt()
        val pad = (14 * dp).toInt()
        val view = ImageView(this).apply {
            setImageResource(R.drawable.ic_scan)
            setPadding(pad, pad, pad, pad)
            contentDescription = "Escanear pantalla"
            elevation = 8 * dp
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF141B3C.toInt())
                setStroke((2 * dp).toInt(), 0xFFFFE45C.toInt())
            }
        }
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.START
        params.y = metrics().heightPixels / 3
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val hold = Runnable { if (!moved) stopSelf() }
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y; touchX = e.rawX; touchY = e.rawY; moved = false
                    handler.postDelayed(hold, 800)
                }
                MotionEvent.ACTION_MOVE -> {
                    val x = e.rawX - touchX
                    val y = e.rawY - touchY
                    if (abs(x) > slop || abs(y) > slop) moved = true
                    if (moved) {
                        handler.removeCallbacks(hold)
                        params.x = startX + x.toInt(); params.y = startY + y.toInt()
                        windows.updateViewLayout(v, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(hold)
                    if (moved) {
                        val width = metrics().widthPixels
                        params.x = if (params.x + size / 2 < width / 2) 0 else width - size
                        windows.updateViewLayout(v, params)
                    } else if (e.eventTime - e.downTime < 800) capture()
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(hold)
            }
            true
        }
        windows.addView(view, params)
        bubble = view
    }

    private fun capture() {
        if (reader != null) return
        bubble?.visibility = View.INVISIBLE
        val m = metrics()
        val w = m.widthPixels
        val h = m.heightPixels
        val target = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = target
        handler.postDelayed({
            if (reader === target) {
                target.setOnImageAvailableListener({ source ->
                    val image = source.acquireLatestImage()
                    if (image != null) {
                        val plane = image.planes[0]
                        val full = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
                        full.copyPixelsFromBuffer(plane.buffer)
                        image.close()
                        shot = Bitmap.createBitmap(full, 0, 0, w, h)
                        restore()
                        startActivity(Intent(this, ResultActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    }
                }, handler)
                screen?.resize(w, h, m.densityDpi)
                screen?.setSurface(target.surface)
            }
        }, 200)
        handler.postDelayed(timeout, 2500)
    }

    private fun restore() {
        handler.removeCallbacks(timeout)
        screen?.setSurface(null)
        reader?.setOnImageAvailableListener(null, null)
        reader?.close()
        reader = null
        bubble?.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        restore()
        bubble?.let { windows.removeView(it) }
        bubble = null
        screen?.release()
        projection?.stop()
        super.onDestroy()
    }
}
