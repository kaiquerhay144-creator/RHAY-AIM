package com.rhay.aim

import android.app.*
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.*

class AimOverlayService : Service() {
    private var overlay: AimView? = null
    private var controlView: View? = null
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private lateinit var wm: WindowManager
    private var cueX = -1f
    private var cueY = -1f
    private var aimAngle = -18f
    private var screenW = 0
    private var screenH = 0

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val channel = "rhay_aim_capture"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "RHAY AIM", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, channel).setContentTitle("RHAY AIM ativo")
                .setContentText("Analisando a mesa do jogo").setSmallIcon(android.R.drawable.ic_menu_compass).build()
        else Notification.Builder(this).setContentTitle("RHAY AIM ativo")
            .setSmallIcon(android.R.drawable.ic_menu_compass).build()
        startForeground(7, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (resultCode == Activity.RESULT_OK && data != null && projection == null) {
            showOverlay()
            startCapture(resultCode, data)
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val metrics = resources.displayMetrics
        screenW = metrics.widthPixels
        screenH = metrics.heightPixels
        reader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        projection = (getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager)
            .getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, android.os.Handler(mainLooper))
        reader?.setOnImageAvailableListener({ source ->
            var image: Image? = null
            try {
                image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val paddedW = rowStride / pixelStride
                val padded = Bitmap.createBitmap(paddedW, screenH, Bitmap.Config.ARGB_8888)
                val buffer = plane.buffer
                buffer.rewind()
                padded.copyPixelsFromBuffer(buffer)
                val frame = Bitmap.createBitmap(padded, 0, 0, screenW, screenH)
                padded.recycle()
                val point = findCueBall(frame)
                frame.recycle()
                if (point != null) {
                    cueX = point.first
                    cueY = point.second
                } else {
                    cueX = -1f
                    cueY = -1f
                }
                overlay?.invalidate()
            } catch (_: Exception) {
            } finally {
                image?.close()
            }
        }, android.os.Handler(mainLooper))
        virtualDisplay = projection?.createVirtualDisplay(
            "RhayAimCapture", screenW, screenH, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, null)
    }

    // Busca componentes claros e aproximadamente circulares, como a bola branca.
    private fun findCueBall(bitmap: Bitmap): Pair<Float, Float>? {
        val step = 2
        val w = bitmap.width / step
        val h = bitmap.height / step
        if (w < 10 || h < 10) return null
        val pixels = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = bitmap.getPixel(x * step, y * step)
            val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
            val bright = r > 205 && g > 205 && b > 195 &&
                abs(r - g) < 38 && abs(g - b) < 48
            pixels[y * w + x] = if (bright) 1 else 0
        }
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var bestArea = 0
        var bestX = -1f
        var bestY = -1f
        for (i in pixels.indices) {
            if (pixels[i] == 0 || seen[i]) continue
            var head = 0; var tail = 0
            queue[tail++] = i; seen[i] = true
            var area = 0; var sx = 0L; var sy = 0L
            var minX = w; var maxX = 0; var minY = h; var maxY = 0
            while (head < tail) {
                val p = queue[head++]; val x = p % w; val y = p / w
                area++; sx += x; sy += y
                minX = min(minX, x); maxX = max(maxX, x)
                minY = min(minY, y); maxY = max(maxY, y)
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx; val ny = y + dy
                    if (nx in 0 until w && ny in 0 until h) {
                        val ni = ny * w + nx
                        if (pixels[ni] == 1 && !seen[ni] && tail < queue.size) {
                            seen[ni] = true; queue[tail++] = ni
                        }
                    }
                }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            val ratio = bw.toFloat() / bh.coerceAtLeast(1)
            if (area in 35..1800 && ratio in 0.65f..1.45f && area > bestArea) {
                bestArea = area
                bestX = (sx.toFloat() / area) * step
                bestY = (sy.toFloat() / area) * step
            }
        }
        return if (bestArea > 0) Pair(bestX, bestY) else null
    }

    private fun showOverlay() {
        if (overlay != null) return
        overlay = AimView()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(overlay, params)
        showControls()
    }

    private fun showControls() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 10, 18, 8)
            setBackgroundColor(Color.argb(225, 18, 20, 28))
        }
        val label = TextView(this).apply {
            text = "RHAY AIM • ÂNGULO"
            textSize = 12f; setTextColor(Color.WHITE)
        }
        val slider = SeekBar(this).apply {
            max = 359
            progress = 342
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    aimAngle = value.toFloat()
                    this@AimOverlayService.overlay?.invalidate()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        panel.addView(label); panel.addView(slider)
        controlView = panel
        val p = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.72f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = 90 }
        wm.addView(panel, p)
    }

    private inner class AimView : View(this) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 55, 75); strokeWidth = 5f; style = Paint.Style.STROKE
        }
        private val ball = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.FILL
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(255, 55, 75); strokeWidth = 4f; style = Paint.Style.STROKE
        }
        private val status = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 30f
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (cueX >= 0 && cueY >= 0) {
                val rad = Math.toRadians(aimAngle.toDouble())
                val ex = cueX + cos(rad).toFloat() * width * 0.75f
                val ey = cueY + sin(rad).toFloat() * width * 0.75f
                canvas.drawLine(cueX, cueY, ex, ey, line)
                canvas.drawCircle(cueX, cueY, 18f, ball)
                canvas.drawCircle(cueX, cueY, 24f, ring)
            } else {
                canvas.drawText("RHAY AIM: procurando bola branca...", 24f, height * 0.82f, status)
            }
        }
    }

    override fun onDestroy() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { reader?.setOnImageAvailableListener(null, null); reader?.close() } catch (_: Exception) {}
        reader = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        try { overlay?.let { wm.removeView(it) } } catch (_: Exception) {}
        overlay = null
        try { controlView?.let { wm.removeView(it) } } catch (_: Exception) {}
        controlView = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
