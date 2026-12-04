package com.hopa.ps4streamer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.InternalAudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.generic.GenericStream

/**
 * Captures the whole device screen (MediaProjection) and pushes it to an
 * RTMP endpoint (TikTok LIVE), while a small floating window -- added via
 * WindowManager TYPE_APPLICATION_OVERLAY -- carries an optional image and/or
 * text. Because MediaProjection captures the full screen composite, that
 * floating window rides along inside the stream with no extra encoder work.
 *
 * Audio source classes (MicrophoneSource / InternalAudioSource /
 * MixAudioSource) and the GenericStream/ScreenSource API are confirmed from
 * RootEncoder's own docs and source tree. The ONE thing not independently
 * confirmed here is InternalAudioSource/MixAudioSource's exact constructor
 * signature for the pulled 2.4.5 tag -- check it with "Go to Declaration" in
 * Android Studio right after your first Gradle sync; it's a one-line fix if
 * it differs.
 */
class OverlayService : Service(), ConnectChecker {

    private lateinit var stream: GenericStream
    private var windowManager: WindowManager? = null
    private var overlayRoot: android.view.View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverything()
                return START_NOT_STICKY
            }
            ACTION_START -> startFromIntent(intent)
        }
        return START_NOT_STICKY
    }

    private fun startFromIntent(intent: Intent) {
        startForeground(NOTIF_ID, buildNotification())

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData: Intent = intent.getParcelableExtra(EXTRA_RESULT_DATA) ?: return
        val width = intent.getIntExtra(EXTRA_WIDTH, 1280)
        val height = intent.getIntExtra(EXTRA_HEIGHT, 720)
        val bitrate = intent.getIntExtra(EXTRA_BITRATE, 2_500_000)
        val rtmpUrl = intent.getStringExtra(EXTRA_RTMP_URL).orEmpty()
        val streamKey = intent.getStringExtra(EXTRA_STREAM_KEY).orEmpty()
        val audioMode = intent.getStringExtra(EXTRA_AUDIO_MODE) ?: "mic"

        val videoSource = ScreenSource(applicationContext, resultCode, resultData)
        val audioSource = when {
            audioMode == "system" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                InternalAudioSource(applicationContext, resultCode, resultData)
            audioMode == "both" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                MixAudioSource(applicationContext, resultCode, resultData)
            else -> MicrophoneSource()
        }

        stream = GenericStream(applicationContext, this, videoSource, audioSource)

        val fullUrl = if (streamKey.isNotEmpty() && !rtmpUrl.endsWith(streamKey)) {
            rtmpUrl.trimEnd('/') + "/" + streamKey
        } else rtmpUrl

        val prepared = try {
            stream.prepareVideo(width, height, bitrate) && stream.prepareAudio(44_100, true, 128_000)
        } catch (e: IllegalArgumentException) {
            false
        }
        if (prepared) stream.startStream(fullUrl)

        showOverlayWindow(intent)
    }

    private fun showOverlayWindow(intent: Intent) {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val view = LayoutInflater.from(this).inflate(R.layout.overlay_view, null)
        val imageView = view.findViewById<ImageView>(R.id.floatingImage)
        val textView = view.findViewById<TextView>(R.id.floatingText)

        intent.getStringExtra(EXTRA_OVERLAY_IMAGE_URI)?.let { uriStr ->
            try {
                contentResolver.openInputStream(Uri.parse(uriStr))?.use { s ->
                    imageView.setImageBitmap(android.graphics.BitmapFactory.decodeStream(s))
                    imageView.visibility = android.view.View.VISIBLE
                }
            } catch (_: Exception) {
                // Uri no longer readable (permission lost / file moved) -- overlay just skips the image.
            }
        }

        if (intent.getBooleanExtra(EXTRA_OVERLAY_TEXT_ON, false)) {
            val text = intent.getStringExtra(EXTRA_OVERLAY_TEXT).orEmpty()
            if (text.isNotBlank()) {
                textView.text = text
                textView.visibility = android.view.View.VISIBLE
                val params = textView.layoutParams as android.widget.FrameLayout.LayoutParams
                params.gravity = when (intent.getStringExtra(EXTRA_OVERLAY_POSITION)) {
                    "center" -> Gravity.CENTER
                    "bottom" -> Gravity.BOTTOM
                    else -> Gravity.TOP
                }
                textView.layoutParams = params
            }
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        wm.addView(view, lp)
        overlayRoot = view
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
        val stopIntent = Intent(this, OverlayService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(0, getString(R.string.btn_stop), stopPending)
            .setOngoing(true)
            .build()
    }

    private fun stopEverything() {
        if (::stream.isInitialized && stream.isStreaming) {
            stream.stopStream()
        }
        if (::stream.isInitialized) stream.release()
        overlayRoot?.let { windowManager?.removeView(it) }
        overlayRoot = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }

    // --- ConnectChecker callbacks: wired to logging only. Surface these in
    // the UI (e.g. via a broadcast back to MainActivity) if you want the
    // status dot to reflect real connection drops, not just "service is running".
    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() {}
    override fun onConnectionFailed(reason: String) { stopEverything() }
    override fun onNewBitrate(bitrate: Long) {}
    override fun onDisconnect() {}
    override fun onAuthError() { stopEverything() }
    override fun onAuthSuccess() {}

    companion object {
        const val ACTION_START = "com.hopa.ps4streamer.action.START"
        const val ACTION_STOP = "com.hopa.ps4streamer.action.STOP"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_RTMP_URL = "rtmp_url"
        const val EXTRA_STREAM_KEY = "stream_key"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_BITRATE = "bitrate"
        /** "mic" | "system" | "both" -- see MainActivity.selectedAudioMode() */
        const val EXTRA_AUDIO_MODE = "audio_mode"
        const val EXTRA_OVERLAY_TEXT_ON = "overlay_text_on"
        const val EXTRA_OVERLAY_TEXT = "overlay_text"
        const val EXTRA_OVERLAY_POSITION = "overlay_position"
        const val EXTRA_OVERLAY_IMAGE_URI = "overlay_image_uri"

        private const val CHANNEL_ID = "ps4_streamer_live"
        private const val NOTIF_ID = 42
    }
}
