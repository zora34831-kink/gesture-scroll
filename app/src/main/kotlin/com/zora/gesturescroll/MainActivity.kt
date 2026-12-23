package com.zora.gesturescroll

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var accessibilityStatus: TextView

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
            text = "Kontrol scroll di aplikasi lain dengan gerakan tangan."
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
        panel.addView(status)
        panel.addView(overlayStatus)
        panel.addView(accessibilityStatus)

        val start = makeButton("Aktifkan kontrol tangan") { requestStart() }
        val stop = makeButton("Matikan kontrol") {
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

        root.addView(title)
        root.addView(subtitle)
        root.addView(panel, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        addSpace(root, 18)
        root.addView(start)
        root.addView(stop)
        root.addView(overlay)
        root.addView(accessibility)
        addSpace(root, 14)
        val instructions = TextView(this).apply {
            text = "Cara pakai\n1. Izinkan kamera dan gelembung mengambang.\n2. Aktifkan layanan Gesture Scroll di menu Aksesibilitas.\n3. Tekan Aktifkan kontrol tangan.\n4. Pindah ke aplikasi lain. Tunjukkan telapak tangan terbuka, lalu gerakkan tangan naik/turun. Kepalkan tangan untuk jeda.\n\nGelembung GS dapat digeser dan diketuk untuk menjeda atau melanjutkan."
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
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(this, HandTrackingService::class.java)
        ContextCompat.startForegroundService(this, intent)
        status.text = "Status: kamera sedang diaktifkan"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CAMERA && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            requestStart()
        } else {
            status.text = "Status: izin kamera belum diberikan"
        }
    }

    private fun refreshStatus() {
        status.text = if (HandTrackingService.instance != null) "Status: layanan aktif" else "Status: belum aktif"
        overlayStatus.text = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))
            "Izin jendela mengambang: aktif" else "Izin jendela mengambang: belum aktif"
        accessibilityStatus.text = if (GestureAccessibilityService.instance != null)
            "Izin aksesibilitas: aktif" else "Izin aksesibilitas: belum aktif"
    }

    companion object {
        private const val REQUEST_CAMERA = 41
    }
}
