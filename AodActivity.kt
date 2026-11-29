package com.example.lyricaod

import android.app.Activity
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import java.io.File
import kotlin.math.min
import kotlin.random.Random

class AodActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var backdrop: BackdropView
    private lateinit var clock: TextClock
    private lateinit var battery: TextView
    private lateinit var notif: TextView
    private lateinit var info: TextView
    private val lines = ArrayList<TextView>()

    private var blanked = false
    private var batteryPct = 100
    private var charging = false
    private var startAt = 0L
    private var stoppedAt = 0L
    private var nearSince = 0L
    private var notifHideAt = 0L
    private var lastDown = 0L
    private var lastTrack = ""
    private var lastLy: Any? = null
    private var lastIdx = -2
    private var sensors: SensorManager? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------- lifecycle ----------

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        State.active = true
        startAt = SystemClock.elapsedRealtime()

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        val lp = window.attributes
        lp.screenBrightness = 0.08f
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        window.attributes = lp
        hideBars()
        buildUi()

        try { getSystemService(NotificationManager::class.java).cancel(7) } catch (e: Exception) {}

        reg(screenRx, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        val sticky = reg(batRx, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) readBattery(sticky)

        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensors?.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let {
            sensors?.registerListener(proxListener, it, SensorManager.SENSOR_DELAY_NORMAL)
        }

        State.notifListener = { msg -> runOnUiThread { showNotif(msg) } }
        main.post(tick)
        main.postDelayed(shift, 60000)
    }

    override fun onDestroy() {
        super.onDestroy()
        State.active = false
        State.endedAt = SystemClock.elapsedRealtime()
        State.notifListener = null
        main.removeCallbacksAndMessages(null)
        try { unregisterReceiver(screenRx) } catch (e: Exception) {}
        try { unregisterReceiver(batRx) } catch (e: Exception) {}
        try { sensors?.unregisterListener(proxListener) } catch (e: Exception) {}
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() { exitByUser() }

    // ---------- exiting ----------

    private fun endNow() {
        State.endedAt = SystemClock.elapsedRealtime()
        finish()
    }

    private fun exitByUser() {
        State.suppressNextOff = true
        endNow()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastDown < 350) {      // double tap
                exitByUser()
                return true
            }
            lastDown = now
            if (blanked) unblank()
        }
        return super.dispatchTouchEvent(ev)
    }

    private val screenRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> endNow()                 // system timeout / power button
                Intent.ACTION_USER_PRESENT -> {                      // fingerprint unlock
                    State.suppressNextOff = false
                    endNow()
                }
            }
        }
    }

    // ---------- UI ----------

    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }

    private fun loadBg(): Bitmap? = try {
        val f = File(filesDir, "bg.jpg")
        if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    } catch (e: Exception) {
        null
    }

    private fun lineView(size: Float, a: Float, bold: Boolean) = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
        alpha = a
        gravity = Gravity.CENTER
        setPadding(dp(28), dp(4), dp(28), dp(4))
        maxLines = 3
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun buildUi() {
        val mp = ViewGroup.LayoutParams.MATCH_PARENT
        val wc = ViewGroup.LayoutParams.WRAP_CONTENT

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        backdrop = BackdropView(this, loadBg())
        root.addView(backdrop, FrameLayout.LayoutParams(mp, mp))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(70), 0, dp(40))
        }
        root.addView(content, FrameLayout.LayoutParams(mp, mp))

        clock = TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 60f
            setTextColor(0xFFE0E0E0.toInt())
            gravity = Gravity.CENTER
        }
        content.addView(clock, LinearLayout.LayoutParams(wc, wc))

        battery = TextView(this).apply {
            textSize = 16f
            setTextColor(0xFFAAAAAA.toInt())
            gravity = Gravity.CENTER
        }
        content.addView(battery, LinearLayout.LayoutParams(wc, wc))

        content.addView(View(this), LinearLayout.LayoutParams(mp, 0, 1f))

        val sizes = floatArrayOf(15f, 18f, 26f, 18f, 15f)
        val alphas = floatArrayOf(0.3f, 0.55f, 1f, 0.55f, 0.3f)
        for (k in 0 until 5) {
            val t = lineView(sizes[k], alphas[k], k == 2)
            lines.add(t)
            content.addView(t, LinearLayout.LayoutParams(mp, wc))
        }

        content.addView(View(this), LinearLayout.LayoutParams(mp, 0, 1f))

        notif = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFF1A1A1A.toInt())
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
        }
        val nlp = LinearLayout.LayoutParams(mp, wc)
        nlp.setMargins(dp(16), 0, dp(16), dp(10))
        content.addView(notif, nlp)

        info = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF777777.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
        }
        content.addView(info, LinearLayout.LayoutParams(mp, wc))

        setContentView(root)
    }

    private fun showNotif(msg: String) {
        if (blanked) return
        notif.text = msg
        notif.visibility = View.VISIBLE
        notifHideAt = SystemClock.elapsedRealtime() + 6000
    }

    // ---------- battery, proximity ----------

    private val batRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { readBattery(i) }
    }

    private fun readBattery(i: Intent) {
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (lvl >= 0 && sc > 0) batteryPct = lvl * 100 / sc
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        battery.text = "$batteryPct%" + if (charging) "  ⚡" else ""
    }

    private val proxListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val near = e.values[0] < min(5f, e.sensor.maximumRange)
            if (near) {
                if (nearSince == 0L) nearSince = SystemClock.elapsedRealtime()
            } else {
                nearSince = 0L
            }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    // ---------- blank / wake ----------

    private fun setBrightness(v: Float) {
        val lp = window.attributes
        lp.screenBrightness = v
        window.attributes = lp
    }

    private fun blank() {
        if (blanked) return
        blanked = true
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        content.visibility = View.INVISIBLE
        backdrop.visibility = View.INVISIBLE
        setBrightness(0.01f)
    }

    private fun unblank() {
        if (nearSince != 0L) return
        blanked = false
        startAt = SystemClock.elapsedRealtime()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        content.visibility = View.VISIBLE
        backdrop.visibility = View.VISIBLE
        setBrightness(0.08f)
        lastIdx = -2
    }

    // ---------- timers ----------

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            main.postDelayed(this, 150)
        }
    }

    private val shift = object : Runnable {
        override fun run() {
            content.translationX = Random.nextInt(-dp(10), dp(10) + 1).toFloat()
            content.translationY = Random.nextInt(-dp(10), dp(10) + 1).toFloat()
            main.postDelayed(this, 60000)
        }
    }

    private fun onTick() {
        val now = SystemClock.elapsedRealtime()

        // music stopped for 20 s -> leave
        if (!State.playing) {
            if (stoppedAt == 0L) stoppedAt = now
            else if (now - stoppedAt > 20000) {
                endNow()
                return
            }
        } else {
            stoppedAt = 0L
        }

        // 5 min normally, 5 s when battery < 15% and not charging; or in pocket
        val limit = if (!charging && batteryPct < 15) 5000L else 300000L
        if (!blanked && (now - startAt >= limit || (nearSince != 0L && now - nearSince > 2000))) {
            blank()
        }

        if (notifHideAt != 0L && now >= notifHideAt) {
            notif.visibility = View.GONE
            notifHideAt = 0L
        }

        if (!blanked) updateLyrics()
    }

    // ---------- lyrics wheel ----------

    private fun setOnly(msg: String) {
        for (k in 0 until 5) {
            val want = if (k == 2) msg else ""
            if (lines[k].text.toString() != want) lines[k].text = want
        }
    }

    private fun updateLyrics() {
        val key = State.title + "|" + State.artist
        val ly = State.lyrics
        if (key != lastTrack || ly !== lastLy) {
            lastTrack = key
            lastLy = ly
            lastIdx = -2
            info.text = if (State.title.isEmpty()) "" else
                State.title + (if (State.artist.isNotEmpty()) "  —  " + State.artist else "")
        }
        if (ly == null || ly.isEmpty()) {
            setOnly(
                when (State.lyricsStatus) {
                    "loading" -> "…"
                    "none" -> "no synced lyrics found"
                    else -> ""
                }
            )
            return
        }
        val pos = State.positionNow() + 150
        var lo = 0
        var hi = ly.size - 1
        var idx = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (ly[mid].first <= pos) {
                idx = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (idx == lastIdx) return
        lastIdx = idx
        for (k in 0 until 5) {
            val j = idx - 2 + k
            lines[k].text = if (j in ly.indices) ly[j].second.ifEmpty { "♪" } else ""
        }
    }
}
