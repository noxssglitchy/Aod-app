package com.example.lyricaod

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock

/** Shared state between the listener service and the AOD screen. */
object State {
    // AOD screen bookkeeping
    @Volatile var active = false
    @Volatile var endedAt = 0L
    @Volatile var suppressNextOff = false
    @Volatile var notifListener: ((String) -> Unit)? = null

    // Now playing
    @Volatile var title = ""
    @Volatile var artist = ""
    @Volatile var durationMs = 0L
    @Volatile var playing = false
    @Volatile var posMs = 0L
    @Volatile var posAt = 0L
    @Volatile var speed = 1f

    // Lyrics: list of (timeMs, text)
    @Volatile var lyrics: List<Pair<Long, String>>? = null
    @Volatile var lyricsStatus = ""          // "", "loading", "none", "ok"
    @Volatile private var fetchKey = ""

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    fun positionNow(): Long =
        if (playing) posMs + ((SystemClock.elapsedRealtime() - posAt) * speed).toLong() else posMs

    @Synchronized
    fun setTrack(t: String, a: String, d: Long) {
        durationMs = d
        if (t == title && a == artist) return
        title = t
        artist = a
        lyrics = null
        if (t.isEmpty()) {
            lyricsStatus = ""
            return
        }
        lyricsStatus = "loading"
        val key = "$a|$t"
        fetchKey = key
        Thread {
            val res = try { Lyrics.fetch(t, a, d) } catch (e: Exception) { null }
            if (fetchKey == key) {
                lyrics = res
                lyricsStatus = if (res.isNullOrEmpty()) "none" else "ok"
            }
        }.start()
    }
}

fun Context.reg(rx: BroadcastReceiver, f: IntentFilter): Intent? =
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED)
    else registerReceiver(rx, f)
