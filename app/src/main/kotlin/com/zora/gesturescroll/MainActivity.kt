package com.zora.gesturescroll

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.Executors
import kotlin.math.hypot

class MainActivity : ComponentActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var status: TextView
    private lateinit var landmarker: HandLandmarker
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var lastWristY: Float? = null
    private var lastActionAt = 0L
    private var trackingEnabled = false
    private var scrollSpeed = 380L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCameraAndTracker()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 41)
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFFF5F7FA.toInt())
        }
        val heading = TextView(this).apply {
            text = "Gesture Scroll"
            textSize = 28f
            setTextColor(0xFF17212B.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }
        val subtitle = TextView(this).apply {
            text = "Kontrol scroll dengan gerakan tangan"
            textSize = 14f
            setTextColor(0xFF687482.toInt())
            setPadding(0, 4, 0, 18)
        }
        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        val previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(3, 3, 3, 3)
            setBackgroundColor(0xFFFFFFFF.toInt())
            addView(previewView, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        status = TextView(this).apply {
            text = "Menyiapkan kamera..."
            textSize = 14f
            setTextColor(0xFF354252.toInt())
            setPadding(0, 16, 0, 12)
        }
        val start = Button(this).apply {
            text = "Mulai kontrol tangan"
            setOnClickListener {
                trackingEnabled = true
                status.text = "Kontrol aktif — gerakkan tangan naik/turun"
            }
        }
        val stop = Button(this).apply {
            text = "Jeda"
            setOnClickListener {
                trackingEnabled = false
                status.text = "Kontrol dijeda"
            }
        }
        val access = Button(this).apply {
            text = "Aktifkan izin scroll lintas aplikasi"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        root.addView(heading)
        root.addView(subtitle)
        root.addView(previewCard, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(status)
        root.addView(start)
        root.addView(stop)
        root.addView(access)
        setContentView(root)
    }

    private fun startCameraAndTracker() {
        try {
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setResultListener { result, _ -> onHandResult(result) }
                .setErrorListener { error -> runOnUiThread { status.text = "Deteksi tangan: ${error.message}" } }
                .build()
            landmarker = HandLandmarker.createFromOptions(this, options)
        } catch (error: Exception) {
            status.text = "Model tangan gagal dimuat: ${error.message}"
            return
        }

        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(cameraExecutor) { proxy ->
                try {
                    val plane = proxy.planes[0].buffer
                    val bitmap = Bitmap.createBitmap(proxy.width, proxy.height, Bitmap.Config.ARGB_8888)
                    bitmap.copyPixelsFromBuffer(plane)
                    val mpImage = BitmapImageBuilder(bitmap).build()
                    landmarker.detectAsync(mpImage, SystemClock.uptimeMillis())
                } catch (_: Exception) {
                } finally {
                    proxy.close()
                }
            }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
                status.text = "Kamera siap — tekan Mulai kontrol tangan"
            } catch (error: Exception) {
                status.text = "Kamera tidak dapat dimulai: ${error.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onHandResult(result: HandLandmarkerResult) {
        if (result.landmarks().isEmpty()) {
            lastWristY = null
            return
        }
        val hand = result.landmarks()[0]
        val wrist = hand[0]
        val wristY = wrist.y()
        val fist = listOf(8 to 5, 12 to 9, 16 to 13, 20 to 17).all { (tip, base) ->
            val a = hand[tip]; val b = hand[base]
            hypot((a.x() - b.x()).toDouble(), (a.y() - b.y()).toDouble()) < 0.105
        }
        if (!trackingEnabled) return
        if (fist) {
            runOnUiThread { status.text = "Kepalan tangan terdeteksi — jeda" }
            return
        }
        val previous = lastWristY
        lastWristY = wristY
        if (previous == null) return
        val delta = wristY - previous
        val now = SystemClock.elapsedRealtime()
        if (kotlin.math.abs(delta) > 0.018f && now - lastActionAt > 700) {
            lastActionAt = now
            val scrollDown = delta < 0f
            GestureAccessibilityService.instance?.scrollContent(scrollDown)
            runOnUiThread {
                status.text = if (scrollDown) "Gerakan naik — scroll ke bawah" else "Gerakan turun — scroll ke atas"
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCameraAndTracker()
        else status.text = "Izin kamera diperlukan untuk mendeteksi tangan"
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::landmarker.isInitialized) landmarker.close()
        cameraExecutor.shutdown()
    }
}
