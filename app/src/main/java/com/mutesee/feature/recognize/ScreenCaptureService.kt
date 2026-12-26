package com.mutesee.feature.recognize

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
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
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.mutesee.MainActivity
import com.mutesee.R
import com.mutesee.core.ocr.ImagePrep
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Result of one floating-capture session, shared between the service and the app. */
sealed interface CaptureOutcome {
    data class Success(val paths: List<String>) : CaptureOutcome
    data object Failed : CaptureOutcome
}

/** In-process mailbox for the capture service. */
object ScreenCaptureBus {
    private val _outcome = MutableStateFlow<CaptureOutcome?>(null)
    val outcome: StateFlow<CaptureOutcome?> = _outcome.asStateFlow()

    internal fun publish(value: CaptureOutcome?) {
        _outcome.value = value
    }

    /** Takes the pending outcome, clearing it for the next session. Main thread only. */
    fun take(): CaptureOutcome? {
        val current = _outcome.value
        _outcome.value = null
        return current
    }
}

/**
 * Foreground service that keeps a MediaProjection alive while a small floating button lets
 * the user take several screenshots from anywhere. Tapping "done" returns the saved frames
 * to the app, which recognizes all of them together.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var overlay: CaptureOverlayView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private val saver = Executors.newSingleThreadExecutor()

    private var screenWidth = 0
    private var screenHeight = 0
    private var densityDpi = 0
    private val captures = ArrayList<String>()
    private var captureArmed = false
    private var saving = false
    private var finishing = false
    private var mirroring = false
    private var permissionDenied = false

    private val timeoutRunnable = Runnable {
        if (captureArmed) {
            captureArmed = false
            fallbackLatestFrame()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_OVERLAY -> startSession(intent)
            ACTION_FINISH -> finishAndReturn()
            ACTION_CANCEL -> cancelSession()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startSession(intent: Intent) {
        if (mirroring || finishing) return
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA)
        }
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopSelf()
            return
        }
        startInForeground()
        val manager = getSystemService(MediaProjectionManager::class.java)
        val mediaProjection = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull()
        if (mediaProjection == null) {
            failAndReturn()
            return
        }
        projection = mediaProjection
        mediaProjection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    if (!finishing) failAndReturn()
                }
            },
            handler,
        )
        // Let the system consent dialog dismiss before we start mirroring or show the bubble.
        handler.postDelayed({ if (!finishing) beginMirror(mediaProjection) }, CONSENT_SETTLE_MS)
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.recognize_capture_channel),
                NotificationManager.IMPORTANCE_LOW,
            )
            manager.createNotificationChannel(channel)
        }
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val finish = PendingIntent.getService(
            this,
            2,
            Intent(this, ScreenCaptureService::class.java).setAction(ACTION_FINISH),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mutesee)
            .setContentTitle(getString(R.string.recognize_overlay_notice_title))
            .setContentText(getString(R.string.recognize_overlay_notice_text))
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.recognize_overlay_done), finish)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginMirror(mediaProjection: MediaProjection) {
        val windowManager = getSystemService(WindowManager::class.java)
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds
        } else {
            val point = android.graphics.Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealSize(point)
            android.graphics.Rect(0, 0, point.x, point.y)
        }
        screenWidth = bounds.width().coerceAtLeast(1)
        screenHeight = bounds.height().coerceAtLeast(1)
        densityDpi = resources.displayMetrics.densityDpi
        val imageReader = runCatching {
            ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        }.getOrNull()
        if (imageReader == null) {
            failAndReturn()
            return
        }
        reader = imageReader
        imageReader.setOnImageAvailableListener({ source ->
            if (finishing) return@setOnImageAvailableListener
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            if (captureArmed && !saving) {
                captureArmed = false
                handler.removeCallbacks(timeoutRunnable)
                saving = true
                saveFrameAsync(image)
            } else {
                runCatching { image.close() }
            }
        }, handler)
        virtualDisplay = runCatching {
            mediaProjection.createVirtualDisplay(
                "MuteSeeCapture",
                screenWidth,
                screenHeight,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null,
                handler,
            )
        }.getOrNull()
        if (virtualDisplay == null) {
            failAndReturn()
            return
        }
        mirroring = true
        showOverlay()
    }

    private fun showOverlay() {
        if (overlay != null || finishing) return
        if (!android.provider.Settings.canDrawOverlays(this)) {
            failAndReturn()
            return
        }
        val view = CaptureOverlayView(
            context = this,
            onCapture = ::requestCapture,
            onFinish = ::finishAndReturn,
        )
        view.moveListener = ::moveOverlay
        val wm = getSystemService(WindowManager::class.java)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }
        val added = runCatching { wm.addView(view, params) }.isSuccess
        if (!added) {
            permissionDenied = true
            failAndReturn()
            return
        }
        overlay = view
        overlayParams = params
        view.setCount(captures.size)
        // Place at the saved position (or near the right edge, upper third) once measured.
        view.post {
            val prefs = getSharedPreferences(OVERLAY_PREFS, MODE_PRIVATE)
            val savedX = prefs.getInt(KEY_X, Int.MIN_VALUE)
            val savedY = prefs.getInt(KEY_Y, Int.MIN_VALUE)
            val defaultX = screenWidth - view.width - dp(10)
            val defaultY = (screenHeight * 0.30f).toInt()
            val x = if (savedX == Int.MIN_VALUE) defaultX else savedX
            val y = if (savedY == Int.MIN_VALUE) defaultY else savedY
            moveOverlay(x, y)
        }
    }

    private fun moveOverlay(x: Int, y: Int) {
        val view = overlay ?: return
        val params = overlayParams ?: return
        val wm = getSystemService(WindowManager::class.java)
        val maxX = (screenWidth - view.width).coerceAtLeast(0)
        val maxY = (screenHeight - view.height).coerceAtLeast(0)
        params.x = x.coerceIn(0, maxX)
        params.y = y.coerceIn(0, maxY)
        runCatching { wm.updateViewLayout(view, params) }
        getSharedPreferences(OVERLAY_PREFS, MODE_PRIVATE).edit()
            .putInt(KEY_X, params.x)
            .putInt(KEY_Y, params.y)
            .apply()
    }

    private fun requestCapture() {
        if (captureArmed || saving || finishing || overlay == null) return
        // Fade the bubble to fully transparent instead of hiding the window: keeping the
        // surface composed guarantees the mirrored display keeps producing frames.
        val view = overlay ?: return
        // 1/255 alpha keeps the layer "drawing" (so the forced redraw really submits a new
        // buffer) while contributing at most one colour level — invisible in the shot.
        view.alpha = 0.004f
        view.invalidate()
        handler.postDelayed({
            if (finishing) return@postDelayed
            captureArmed = true
            handler.postDelayed(timeoutRunnable, CAPTURE_TIMEOUT_MS)
            // A static screen produces no frames on its own, so force one redraw now that
            // arming is set. The pill is already invisible, so this frame is a clean shot.
            view.invalidate()
            view.requestLayout()
        }, HIDE_SETTLE_MS)
    }

    private fun saveFrameAsync(image: Image) {
        // Read every field we need before closing the Image; the copy itself runs on the
        // saver thread where the closed Image must not be touched again.
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val paddedWidth = (rowStride / pixelStride).coerceAtLeast(1)
        val srcWidth = screenWidth.coerceAtMost(paddedWidth)
        val srcHeight = image.height.coerceAtLeast(1)
        val bytes = ByteArray(buffer.remaining())
        buffer.rewind()
        buffer.get(bytes)
        runCatching { image.close() }
        saver.execute {
            val path = runCatching {
                val full = Bitmap.createBitmap(paddedWidth, srcHeight, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
                val cropped = Bitmap.createBitmap(full, 0, 0, srcWidth, srcHeight)
                if (cropped != full) full.recycle()
                val longEdge = maxOf(cropped.width, cropped.height)
                val finalBitmap = if (longEdge > ImagePrep.MaxEdge) {
                    val scale = ImagePrep.MaxEdge.toFloat() / longEdge
                    val scaled = Bitmap.createScaledBitmap(
                        cropped,
                        (cropped.width * scale).toInt().coerceAtLeast(1),
                        (cropped.height * scale).toInt().coerceAtLeast(1),
                        true,
                    )
                    if (scaled != cropped) cropped.recycle()
                    scaled
                } else {
                    cropped
                }
                val dir = File(filesDir, CAPTURE_DIR).apply { mkdirs() }
                val file = File(dir, "shot_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg")
                val saved = ImagePrep.saveJpeg(finalBitmap, file)
                finalBitmap.recycle()
                saved?.absolutePath
            }.getOrNull()
            handler.post { onFrameSaved(path) }
        }
    }

    private fun fallbackLatestFrame() {
        if (finishing) return
        val image = runCatching { reader?.acquireLatestImage() }.getOrNull()
        if (image != null) {
            saveFrameAsync(image)
        } else {
            saving = false
            showOverlayAgain()
            toast(getString(R.string.recognize_overlay_failed))
        }
    }

    private fun onFrameSaved(path: String?) {
        if (finishing) return
        saving = false
        if (path == null) {
            showOverlayAgain()
            toast(getString(R.string.recognize_overlay_failed))
            return
        }
        captures.add(path)
        showOverlayAgain()
        overlay?.flash()
    }

    private fun showOverlayAgain() {
        val view = overlay ?: return
        view.visibility = View.VISIBLE
        view.alpha = 1f
        view.setCount(captures.size)
    }

    private fun finishAndReturn() {
        if (finishing) return
        finishing = true
        val paths = captures.toList()
        teardown()
        if (paths.isNotEmpty()) ScreenCaptureBus.publish(CaptureOutcome.Success(paths))
        launchApp()
        stopSelf()
    }

    private fun cancelSession() {
        if (finishing) return
        finishing = true
        teardown()
        stopSelf()
    }

    private fun failAndReturn() {
        if (finishing) return
        finishing = true
        teardown()
        ScreenCaptureBus.publish(CaptureOutcome.Failed)
        if (permissionDenied) {
            toast(getString(R.string.recognize_overlay_permission_denied))
        }
        launchApp()
        stopSelf()
    }

    private fun launchApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        runCatching { startActivity(intent) }
    }

    private fun teardown() {
        handler.removeCallbacksAndMessages(null)
        overlay?.let { view ->
            runCatching { getSystemService(WindowManager::class.java).removeView(view) }
        }
        overlay = null
        overlayParams = null
        captureArmed = false
        saving = false
        runCatching { virtualDisplay?.release() }
        runCatching { reader?.close() }
        runCatching { projection?.stop() }
        virtualDisplay = null
        reader = null
        projection = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        saver.shutdown()
    }

    private fun toast(message: String) {
        runCatching { Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (!finishing) {
            finishing = true
            teardown()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OVERLAY = "com.mutesee.action.START_OVERLAY_CAPTURE"
        const val ACTION_FINISH = "com.mutesee.action.FINISH_OVERLAY_CAPTURE"
        const val ACTION_CANCEL = "com.mutesee.action.CANCEL_OVERLAY_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "result_data"
        private const val CHANNEL_ID = "screen_capture"
        private const val NOTIFICATION_ID = 4301
        private const val CAPTURE_TIMEOUT_MS = 900L
        private const val CONSENT_SETTLE_MS = 350L
        private const val HIDE_SETTLE_MS = 120L
        private const val CAPTURE_DIR = "recognize/captures"
        private const val OVERLAY_PREFS = "capture_overlay"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"

        fun overlayIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START_OVERLAY
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA, data)
            }
    }
}
