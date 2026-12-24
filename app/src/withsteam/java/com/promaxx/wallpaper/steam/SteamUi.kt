package com.promaxx.wallpaper.steam

// Minimal login screen: shows the QR code Steam asks you to scan, then a box to
// paste a Workshop URL/ID. Plain Views built in code (no XML, no Compose) to keep the APK small.
// Needs: com.google.zxing:core, androidx.appcompat, androidx.lifecycle:lifecycle-runtime-ktx.
// Not compiled/run yet.

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch

fun qrBitmap(text: String, size: Int = 640): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

class SteamLoginActivity : AppCompatActivity() {
    private lateinit var qr: ImageView
    private lateinit var status: TextView
    private lateinit var idBox: EditText
    private lateinit var download: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        status = TextView(this)
        qr = ImageView(this).apply { adjustViewBounds = true }
        idBox = EditText(this).apply { hint = "Workshop URL or ID"; setSingleLine() }
        download = Button(this).apply { text = "Download"; isEnabled = false }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(status); addView(qr); addView(idBox); addView(download)
        })

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        download.setOnClickListener {
            val id = parseWorkshopId(idBox.text.toString())
            if (id == null) Toast.makeText(this, "Not a Workshop URL or ID", Toast.LENGTH_SHORT).show()
            else DownloadService.start(this, id)
        }

        val steam = (application as WallpaperApp).steam
        steam.start()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                steam.state.collect { render(it) }
            }
        }
    }

    private fun render(s: SteamLoginState) {
        qr.visibility = View.GONE
        download.isEnabled = false
        when (s) {
            SteamLoginState.Idle, SteamLoginState.Connecting -> status.text = "Connecting to Steam…"
            is SteamLoginState.ShowQr -> {
                status.text = "Scan with the Steam mobile app (Steam Guard → scan QR)"
                qr.setImageBitmap(qrBitmap(s.url)); qr.visibility = View.VISIBLE
            }
            is SteamLoginState.LoggedIn -> {
                status.text = "Signed in as ${s.accountName}"; download.isEnabled = true
            }
            is SteamLoginState.Failed -> status.text = s.message
        }
    }
}
