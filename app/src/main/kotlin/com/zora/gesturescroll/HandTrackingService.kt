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
    private var previousY: Float? = null
    private var anchorY: Float? = null
    private var lastSwipeAt = 0L
    private var openFrames = 0
    private var closedFrames = 0
    private var candidateDirection = 0
    private var candidateFrames = 0
    private var gestureLatched = false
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
                previousY = null
                anchorY = null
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
                            previousY = null
                            anchorY = null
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
                        previousY = null
                        anchorY = null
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

    private fun handleResult(result: HandLandmarkerResult) {
        if (!enabled) return

        if (result.landmarks().isEmpty()) {
            openFrames = 0
            candidateFrames = 0
            closedFrames++
            if (closedFrames >= 6) {
                armed = false
                previousY = null
                anchorY = null
                gestureLatched = false
                updateBubbleText("GS · PAUSE")
            }
            return
        }

        val hand = result.landmarks()[0]
        val wrist = hand[0]
        val wristY = wrist.y()
        val fingerPairs = listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18)
        val extended = fingerPairs.count { (tip, joint) ->
            val tipPoint = hand[tip]
            val jointPoint = hand[joint]
            hypot((tipPoint.x() - wrist.x()).toDouble(), (tipPoint.y() - wrist.y()).toDouble()) >
                hypot((jointPoint.x() - wrist.x()).toDouble(), (jointPoint.y() - wrist.y()).toDouble()) * 1.12
        }

        // Hysteresis: ignore ambiguous two-finger frames and require several
        // consecutive frames before arming/disarming the gesture detector.
        if (extended <= 1) {
            closedFrames++
            openFrames = 0
            candidateFrames = 0
            if (closedFrames >= 5) {
                armed = false
                previousY = null
                anchorY = null
                gestureLatched = false
                updateBubbleText("GS · PAUSE")
            }
            return
        }

        if (extended == 2) {
            // Keep the last stable state instead of flickering READY/PAUSE.
            return
        }

        closedFrames = 0
        openFrames++
        if (openFrames < 4) {
            updateBubbleText("GS · READY")
            return
        }

        val oldFiltered = previousY
        val filteredY = if (oldFiltered == null) wristY else oldFiltered * 0.72f + wristY * 0.28f
        previousY = filteredY

        if (!armed) {
            armed = true
            anchorY = filteredY
            gestureLatched = false
            candidateFrames = 0
            updateBubbleText("GS · ON")
            return
        }

        val anchor = anchorY ?: filteredY.also { anchorY = it }
        val movement = filteredY - anchor
        val magnitude = abs(movement)

        // A completed swipe must return near its starting point before another
        // swipe can fire. This prevents repeated commands while the hand stays
        // at the top or bottom of the camera frame.
        if (gestureLatched) {
            if (magnitude < 0.025f) {
                gestureLatched = false
                candidateFrames = 0
                candidateDirection = 0
            }
            updateBubbleText("GS · ON")
            return
        }

        if (magnitude < 0.065f) {
            candidateFrames = 0
            candidateDirection = 0
            updateBubbleText("GS · ON")
            return
        }

        val direction = if (movement < 0f) -1 else 1
        if (direction == candidateDirection) {
            candidateFrames++
        } else {
            candidateDirection = direction
            candidateFrames = 1
        }

        val now = SystemClock.elapsedRealtime()
        if (candidateFrames >= 3 && now - lastSwipeAt >= 900L) {
            val accessibility = GestureAccessibilityService.instance
            if (accessibility == null) {
                updateBubbleText("GS · NO ACCESS")
            } else {
                val dispatched = accessibility.scrollContent(swipeUp = direction < 0)
                updateBubbleText(if (dispatched) "GS · SWIPE" else "GS · ERROR")
            }
            lastSwipeAt = now
            gestureLatched = true
            candidateFrames = 0
        } else {
            updateBubbleText("GS · ON")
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
                        armed = false
                        previousY = null
                        anchorY = null
                        openFrames = 0
                        closedFrames = 0
                        candidateFrames = 0
                        gestureLatched = false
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
