package com.example.lyricaod

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

class MainActivity : Activity() {

    private lateinit var status: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun pkg() = Uri.parse("package:$packageName")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(40), dp(20), dp(40))
        }
        val sv = ScrollView(this)
        sv.addView(col)
        setContentView(sv)

        col.addView(TextView(this).apply { text = "Lyric AOD"; textSize = 28f })
        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(12), 0, dp(12))
        }
        col.addView(status)

        col.addView(Switch(this).apply {
            text = "Enabled"
            isChecked = State.prefs(this@MainActivity).getBoolean("enabled", true)
            setOnCheckedChangeListener { _, on ->
                State.prefs(this@MainActivity).edit().putBoolean("enabled", on).apply()
            }
        })

        col.addView(TextView(this).apply {
            textSize = 13f
            setPadding(0, dp(12), 0, dp(4))
            text = "Setup. On Android 13+, first open App info (button 1), tap the three dots " +
                "top-right and choose \"Allow restricted settings\", then do button 2."
        })

        add(col, "1. App info (allow restricted settings)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg()))
        }
        add(col, "2. Notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        add(col, "3. Display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg()))
        }
        add(col, "4. Full-screen notifications") {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivity(Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", pkg()))
            } else {
                Toast.makeText(this, "Not needed on this Android version", Toast.LENGTH_SHORT).show()
            }
        }
        add(col, "5. Allow notifications") {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
            }
        }
        add(col, "6. Battery: unrestricted") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg()))
        }
        add(col, "Pick a picture") {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }, 11)
        }
        add(col, "Use the built-in eclipse") {
            File(filesDir, "bg.jpg").delete()
            Toast.makeText(this, "Eclipse restored", Toast.LENGTH_SHORT).show()
        }
        add(col, "Test now (play music first)") {
            startActivity(Intent(this, AodActivity::class.java))
        }
    }

    private fun add(col: LinearLayout, label: String, action: () -> Unit) {
        col.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        })
    }

    override fun onResume() {
        super.onResume()
        val listeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        val nl = listeners.contains(packageName)
        val ov = Settings.canDrawOverlays(this)
        val bat = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        fun ok(b: Boolean) = if (b) "✅" else "❌"
        status.text = "Notification access: ${ok(nl)}\nDisplay over apps: ${ok(ov)}\nBattery unrestricted: ${ok(bat)}"
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == 11 && resultCode == RESULT_OK && uri != null) {
            try {
                saveImage(uri)
                Toast.makeText(this, "Picture saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Couldn't load that picture", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveImage(uri: Uri) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var s = 1
        while (opts.outWidth / s > 2000 || opts.outHeight / s > 2000) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        val bmp: Bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, o2)
        } ?: return
        FileOutputStream(File(filesDir, "bg.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }
}
