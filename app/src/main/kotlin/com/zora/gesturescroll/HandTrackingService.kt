package com.zora.gesturescroll

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

class HandTrackingService : LifecycleService() {
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var landmarker: HandLandmarker? = null
    private var windowManager: WindowManager? = null
    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var enabled = true
    private var armed = false
    private var lastSwipeAt = 0L
    private var candidatePose = 0
    private var poseFrames = 0
    private var neutralFrames = 0
    private var poseLatched = false
    private var cameraBound = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        createLandmarker()
        startCamera()
        if (Settings.canDrawOverlays(this)) showBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_TOGGLE -> {
                enabled = !enabled
                armed = false
                resetGestureState()
                updateBubble()
            }
        }
        return Service.START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Gesture Scroll", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Gesture Scroll aktif")
            .setContentText("Kamera tangan berjalan. Ketuk gelembung untuk jeda atau lanjut.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun createLandmarker() {
        try {
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(1)
                .build()
            landmarker = HandLandmarker.createFromOptions(this, options)
        } catch (error: Exception) {
            stopSelf()
        }
    }

    private fun startCamera() {
        val detector = landmarker ?: return
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { proxy ->
                    try {
                        if (!enabled) {
                            resetGestureState()
                            return@setAnalyzer
                        }
                        val plane = proxy.planes[0]
                        val paddedWidth = plane.rowStride / 4
                        val padded = Bitmap.createBitmap(paddedWidth, proxy.height, Bitmap.Config.ARGB_8888)
                        val buffer = plane.buffer
                        buffer.rewind()
                        padded.copyPixelsFromBuffer(buffer)
                        val cropped = Bitmap.createBitmap(padded, 0, 0, proxy.width, proxy.height)
                        if (cropped !== padded) padded.recycle()
                        val matrix = Matrix().apply { postRotate(proxy.imageInfo.rotationDegrees.toFloat()) }
                        val upright = if (proxy.imageInfo.rotationDegrees != 0) {
                            Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true).also {
                                if (it !== cropped) cropped.recycle()
                            }
                        } else cropped
                        val mpImage = BitmapImageBuilder(upright).build()
                        try {
                            handleResult(detector.detect(mpImage))
                        } finally {
                            mpImage.close()
                            upright.recycle()
                        }
                    } catch (_: Exception) {
                        resetGestureState()
                    } finally {
                        proxy.close()
                    }
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                cameraBound = true
            } catch (_: Exception) {
                stopSelf()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun resetGestureState() {
        candidatePose = 0
        poseFrames = 0
        neutralFrames = 0
        poseLatched = false
    }

    private fun handleResult(result: HandLandmarkerResult) {
        if (!enabled) return

        if (result.landmarks().isEmpty()) {
            neutralFrames++
            poseFrames = 0
            candidatePose = 0
            if (neutralFrames >= 5) {
                poseLatched = false
                updateBubbleText("GS · READY")
            }
            return
        }

        neutralFrames = 0
        val hand = result.landmarks()[0]
        val wrist = hand[0]
        val fingerPairs = listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18)
        val extended = fingerPairs.map { (tip, joint) ->
            val tipPoint = hand[tip]
            val jointPoint = hand[joint]
            hypot((tipPoint.x() - wrist.x()).toDouble(), (tipPoint.y() - wrist.y()).toDouble()) >
                hypot((jointPoint.x() - wrist.x()).toDouble(), (jointPoint.y() - wrist.y()).toDouble()) * 1.12
        }

        // Only accept the two requested signs:
        // ☝️ index finger = previous video (swipe down)
        // ✌️ index + middle fingers = next video (swipe up)
        val thumbTip = hand[4]
        val thumbJoint = hand[3]
        val thumbMcp = hand[2]
        val thumbUp = thumbTip.y() < thumbJoint.y() &&
            hypot((thumbTip.x() - wrist.x()).toDouble(), (thumbTip.y() - wrist.y()).toDouble()) >
            hypot((thumbJoint.x() - wrist.x()).toDouble(), (thumbJoint.y() - wrist.y()).toDouble()) * 1.18 &&
            thumbTip.y() < thumbMcp.y()

        val pose = when {
            thumbUp && !extended[0] && !extended[1] && !extended[2] && !extended[3] -> 3
            extended[0] && !extended[1] && !extended[2] && !extended[3] -> 1
            extended[0] && extended[1] && !extended[2] && !extended[3] -> 2
            else -> 0
        }

        if (pose == 0) {
            candidatePose = 0
            poseFrames = 0
            neutralFrames++
            if (neutralFrames >= 4) {
                poseLatched = false
                updateBubbleText("GS · READY")
            }
            return
        }

        neutralFrames = 0
        if (pose == candidatePose) {
            poseFrames++
        } else {
            candidatePose = pose
            poseFrames = 1
        }

        val label = when (pose) {
            3 -> "GS · 👍 LIKE"
            2 -> "GS · ✌ NEXT"
            else -> "GS · ☝ PREV"
        }
        if (poseFrames < 6) {
            updateBubbleText("GS · READY")
            return
        }

        if (!poseLatched && SystemClock.elapsedRealtime() - lastSwipeAt >= 850L) {
            val accessibility = GestureAccessibilityService.instance
            if (accessibility == null) {
                updateBubbleText("GS · NO ACCESS")
            } else {
                // 👍 performs a double tap; ☝/✌ navigate to previous/next video.
                val dispatched = when (pose) {
                    3 -> accessibility.likeContent()
                    2 -> accessibility.scrollContent(swipeUp = true)
                    else -> accessibility.scrollContent(swipeUp = false)
                }
                updateBubbleText(if (dispatched) label else "GS · ERROR")
            }
            lastSwipeAt = SystemClock.elapsedRealtime()
            poseLatched = true
        } else if (poseLatched) {
            updateBubbleText(label)
        }
    }

    private fun showBubble() {
        if (bubble != null || !Settings.canDrawOverlays(this)) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = TextView(this).apply {
            text = "GS · ON"
            textSize = 12f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                setColor(0xE51B2733.toInt())
                cornerRadius = 48f
                setStroke(1, 0x66FFFFFF)
            }
            elevation = 12f
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 18
            y = 180
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) + abs(dy) > 8) dragged = true
                    params.x = (startX - dx).coerceAtLeast(0)
                    params.y = (startY + dy).coerceAtLeast(0)
                    windowManager?.updateViewLayout(view, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        enabled = !enabled
                        resetGestureState()
                        updateBubble()
                    }
                    true
                }
                else -> false
            }
        }
        try {
            windowManager?.addView(view, params)
            bubble = view
            bubbleParams = params
            updateBubble()
        } catch (_: Exception) { }
    }

    private fun updateBubble() {
        updateBubbleText(if (enabled) "GS · ON" else "GS · OFF")
    }

    private fun updateBubbleText(value: String) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            if (bubble?.text?.toString() != value) bubble?.text = value
        } else {
            android.os.Handler(mainLooper).post {
                if (bubble?.text?.toString() != value) bubble?.text = value
            }
        }
    }

    override fun onDestroy() {
        try {
            bubble?.let { windowManager?.removeView(it) }
        } catch (_: Exception) { }
        bubble = null
        cameraExecutor.shutdown()
        landmarker?.close()
        super.onDestroy()
        if (instance === this) instance = null
    }

    override fun onBind(intent: Intent): IBinder? = super.onBind(intent)

    companion object {
        const val ACTION_STOP = "com.zora.gesturescroll.STOP"
        const val ACTION_TOGGLE = "com.zora.gesturescroll.TOGGLE"
        private const val CHANNEL_ID = "gesture_scroll_camera"
        private const val NOTIFICATION_ID = 7301
        @Volatile var instance: HandTrackingService? = null
            private set
    }
}
