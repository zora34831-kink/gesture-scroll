package com.zora.gesturescroll

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestStart() else status.text = "Status: izin kamera belum diberikan"
    }
    private val audioPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceRecognition() else voiceStatus.text = "Mikrofon: izin belum diberikan"
    }
    private lateinit var status: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var accessibilityStatus: TextView
    private lateinit var voiceStatus: TextView
    private lateinit var voiceButton: Button
    private var speechRecognizer: SpeechRecognizer? = null
    private var voiceActive = false
    private val handler = Handler(Looper.getMainLooper())
    private val restartListening = Runnable { if (voiceActive) listenAgain() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 30, 24, 24)
            setBackgroundColor(0xFFF4F6F8.toInt())
        }
        val title = TextView(this).apply {
            text = "Gesture Scroll"
            textSize = 29f
            setTextColor(0xFF17212B.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        val subtitle = TextView(this).apply {
            text = "Kontrol video dengan gerakan tangan atau perintah suara."
            textSize = 14f
            setTextColor(0xFF687482.toInt())
            setPadding(0, 6, 0, 22)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFFFFFFFF.toInt())
                cornerRadius = 28f
                setStroke(1, 0xFFE1E6EB.toInt())
            }
        }
        status = makeStatus("Status: belum aktif")
        overlayStatus = makeStatus("Izin jendela mengambang: periksa")
        accessibilityStatus = makeStatus("Izin aksesibilitas: periksa")
        voiceStatus = makeStatus("Voice Scroll: mati")
        panel.addView(status)
        panel.addView(overlayStatus)
        panel.addView(accessibilityStatus)
        panel.addView(voiceStatus)

        val start = makeButton("Aktifkan kontrol tangan") { requestStart() }
        val stop = makeButton("Matikan kontrol tangan") {
            stopService(Intent(this, HandTrackingService::class.java))
            refreshStatus()
        }
        val overlay = makeButton("Izinkan gelembung mengambang") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else refreshStatus()
        }
        val accessibility = makeButton("Aktifkan izin scroll lintas aplikasi") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        voiceButton = makeButton("Mulai Voice Scroll") { toggleVoiceRecognition() }.apply {
            setCompoundDrawablesWithIntrinsicBounds(android.R.drawable.ic_btn_speak_now, 0, 0, 0)
            compoundDrawablePadding = 10
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(panel, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        addSpace(root, 18)
        root.addView(start)
        root.addView(stop)
        root.addView(overlay)
        root.addView(accessibility)
        root.addView(voiceButton)
        addSpace(root, 14)
        val instructions = TextView(this).apply {
            text = "Cara pakai\n1. Izinkan kamera dan gelembung mengambang.\n2. Aktifkan layanan Gesture Scroll di menu Aksesibilitas.\n3. Tekan Aktifkan kontrol tangan. Telapak terbuka untuk mengaktifkan deteksi; gerakkan tangan naik/turun untuk mengganti video. Kepalkan tangan untuk jeda.\n\nVoice Scroll\nTekan tombol mikrofon, lalu ucapkan “Atas” untuk video sebelumnya atau “Bawah” untuk video berikutnya. Tekan tombol lagi untuk berhenti mendengarkan."
            textSize = 13f
            setTextColor(0xFF596675.toInt())
            setLineSpacing(5f, 1f)
        }
        root.addView(instructions)
        setContentView(root)
    }

    private fun makeStatus(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(0xFF44515F.toInt())
        setPadding(0, 0, 0, 10)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setOnClickListener { action() }
    }

    private fun addSpace(parent: LinearLayout, dp: Int) {
        parent.addView(TextView(this), LinearLayout.LayoutParams(1, (dp * resources.displayMetrics.density).toInt()))
    }

    private fun requestStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, HandTrackingService::class.java))
        status.text = "Status: kamera sedang diaktifkan"
    }

    private fun toggleVoiceRecognition() {
        if (voiceActive) {
            stopVoiceRecognition()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatus.text = "Voice Scroll: pengenalan suara tidak tersedia di perangkat"
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startVoiceRecognition()
    }

    private fun startVoiceRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatus.text = "Voice Scroll: pengenalan suara tidak tersedia"
            return
        }
        voiceActive = true
        voiceButton.text = "■  Hentikan Voice Scroll"
        voiceStatus.text = "Voice Scroll: mendengarkan perintah Atas/Bawah"
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { voiceStatus.text = "Mikrofon aktif · ucapkan Atas atau Bawah" }
                override fun onBeginningOfSpeech() { voiceStatus.text = "Mendengarkan..." }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() { scheduleListening() }
                override fun onError(error: Int) {
                    if (voiceActive && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) scheduleListening()
                    else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) stopVoiceRecognition()
                }
                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.lowercase(Locale("id", "ID")).orEmpty()
                    when {
                        spoken.contains("atas") -> {
                            GestureAccessibilityService.instance?.scrollContent(swipeUp = false)
                            voiceStatus.text = "Perintah diterima: video sebelumnya"
                        }
                        spoken.contains("bawah") -> {
                            GestureAccessibilityService.instance?.scrollContent(swipeUp = true)
                            voiceStatus.text = "Perintah diterima: video berikutnya"
                        }
                        spoken.isNotBlank() -> voiceStatus.text = "Tidak dikenali: $spoken"
                    }
                    scheduleListening()
                }
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        listenAgain()
    }

    private fun scheduleListening() {
        handler.removeCallbacks(restartListening)
        if (voiceActive) handler.postDelayed(restartListening, 350L)
    }

    private fun listenAgain() {
        if (!voiceActive) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        try {
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            scheduleListening()
        }
    }

    private fun stopVoiceRecognition() {
        voiceActive = false
        handler.removeCallbacks(restartListening)
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) { }
        speechRecognizer = null
        voiceButton.text = "Mulai Voice Scroll"
        voiceStatus.text = "Voice Scroll: mati"
    }

    private fun refreshStatus() {
        status.text = if (HandTrackingService.instance != null) "Status: layanan aktif" else "Status: belum aktif"
        overlayStatus.text = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))
            "Izin jendela mengambang: aktif" else "Izin jendela mengambang: belum aktif"
        accessibilityStatus.text = if (GestureAccessibilityService.instance != null)
            "Izin aksesibilitas: aktif" else "Izin aksesibilitas: belum aktif"
    }

    override fun onDestroy() {
        stopVoiceRecognition()
        super.onDestroy()
    }
}
