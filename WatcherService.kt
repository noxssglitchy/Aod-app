package com.example.lyricaod

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Runs as long as notification access is on. Watches what music is playing,
 * and starts the AOD screen when the display turns off while music plays.
 */
class WatcherService : NotificationListenerService() {

    private val main = Handler(Looper.getMainLooper())
    private val controllers = ArrayList<MediaController>()
    private var msm: MediaSessionManager? = null
    private var receiverOn = false

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list ?: emptyList()) }

    private val ctrlCb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) { refresh() }
        override fun onMetadataChanged(metadata: MediaMetadata?) { refresh() }
        override fun onSessionDestroyed() { refresh() }
    }

    private val screenRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_USER_PRESENT -> State.suppressNextOff = false
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val cn = ComponentName(this, WatcherService::class.java)
            val m = getSystemService(MediaSessionManager::class.java)
            msm = m
            m.addOnActiveSessionsChangedListener(sessionsListener, cn, main)
            attach(m.getActiveSessions(cn))
        } catch (e: SecurityException) {
            // notification access not granted yet
        }
        if (!receiverOn) {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            reg(screenRx, f)
            receiverOn = true
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        try { msm?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) {}
        for (c in controllers) try { c.unregisterCallback(ctrlCb) } catch (e: Exception) {}
        controllers.clear()
        if (receiverOn) {
            try { unregisterReceiver(screenRx) } catch (e: Exception) {}
            receiverOn = false
        }
    }

    private fun attach(list: List<MediaController>) {
        for (c in controllers) try { c.unregisterCallback(ctrlCb) } catch (e: Exception) {}
        controllers.clear()
        controllers.addAll(list)
        for (c in controllers) c.registerCallback(ctrlCb, main)
        refresh()
    }

    private fun refresh() {
        val c = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.firstOrNull()
        if (c == null) {
            State.playing = false
            return
        }
        val st = c.playbackState
        val md = c.metadata
        State.playing = st?.state == PlaybackState.STATE_PLAYING
        if (st != null) {
            State.posMs = if (st.position < 0) 0L else st.position
            State.posAt = if (st.lastPositionUpdateTime > 0) st.lastPositionUpdateTime else SystemClock.elapsedRealtime()
            State.speed = if (st.playbackSpeed == 0f) 1f else st.playbackSpeed
        }
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        State.setTrack(title, artist, dur)
    }

    private fun onScreenOff() {
        if (!State.prefs(this).getBoolean("enabled", true)) return
        if (State.suppressNextOff) {
            State.suppressNextOff = false
            return
        }
        if (State.active || SystemClock.elapsedRealtime() - State.endedAt < 3000) return
        refresh()
        if (!State.playing) return
        main.postDelayed({ launch() }, 600)
    }

    private fun launch() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isInteractive || State.active || !State.playing) return
        val intent = Intent(this, AodActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try { startActivity(intent) } catch (e: Exception) {}

        // Fallback that works on newer Android: a full-screen-intent notification.
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel("aod", "Lyric AOD", NotificationManager.IMPORTANCE_HIGH)
            )
            val pi = PendingIntent.getActivity(
                this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(this, "aod")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Lyric AOD")
                .setCategory(Notification.CATEGORY_ALARM)
                .setFullScreenIntent(pi, true)
                .setAutoCancel(true)
                .setTimeoutAfter(5000)
                .build()
            nm.notify(7, n)
        } catch (e: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val n = sbn.notification
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (n.category == Notification.CATEGORY_TRANSPORT) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (title.isEmpty() && text.isEmpty()) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (e: Exception) {
            sbn.packageName
        }
        State.notifListener?.invoke("$app\n$title\n$text".trim())
    }
}
