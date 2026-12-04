package com.hopa.ps4streamer

import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.hopa.ps4streamer.databinding.ActivityMainBinding

/**
 * PS4 Streamer — by Hopa
 *
 * This screen only collects settings and asks the user for two permissions:
 *   1) "draw over other apps" — so the image/text overlay can float on top
 *      of PS Remote Play and get baked into the captured video.
 *   2) screen-capture consent — the standard MediaProjection system dialog.
 *
 * All actual encoding/streaming happens in [OverlayService], because both
 * screen capture and RTMP publishing must keep running while this Activity
 * is not on screen (the user switches to PS Remote Play to actually play).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var pendingImageUri: Uri? = null
    private var isStreaming = false

    private val projectionManager by lazy {
        getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    }

    // Standard screen-capture consent dialog.
    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            launchStreamingService(result.resultCode, result.data!!)
        } else {
            toast(getString(R.string.need_capture_permission))
        }
    }

    // "Draw over other apps" settings screen.
    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (!canDrawOverlays()) toast(getString(R.string.need_overlay_permission))
    }

    // Image picker for the overlay.
    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            // Needed because we may read this Uri again later from the service process.
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some providers (e.g. some camera rolls) don't support persistable grants;
                // the Uri is still readable for this immediate session, which is enough here.
            }
            pendingImageUri = uri
            binding.overlayPreview.setImageURI(uri)
            binding.overlayPreview.visibility = android.view.View.VISIBLE
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no-op: notification is optional, foreground service still starts without it */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        binding.editModeSwitch.setOnCheckedChangeListener { _, checked ->
            binding.editPanel.visibility = if (checked) android.view.View.VISIBLE else android.view.View.GONE
        }

        binding.pickImageBtn.setOnClickListener { pickImageLauncher.launch("image/*") }

        binding.startStopBtn.setOnClickListener {
            if (isStreaming) stopStreaming() else beginStartFlow()
        }

        binding.openRemotePlayBtn.setOnClickListener { openRemotePlay() }
        binding.manageDevicesBtn.setOnClickListener {
            startActivity(Intent(this, PairingActivity::class.java))
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            binding.audioSystem.isEnabled = false
            binding.audioBoth.isEnabled = false
            binding.audioMic.isChecked = true
            toast(getString(R.string.audio_needs_api29))
        }
    }

    private fun beginStartFlow() {
        val rtmpUrl = binding.rtmpUrlInput.text.toString().trim()
        val streamKey = binding.streamKeyInput.text.toString().trim()
        if (rtmpUrl.isEmpty() || streamKey.isEmpty()) {
            toast("أدخل رابط RTMP ومفتاح البث أولاً")
            return
        }
        if (!canDrawOverlays()) {
            toast(getString(R.string.need_overlay_permission))
            overlayPermissionLauncher.launch(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
            return
        }
        captureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun launchStreamingService(resultCode: Int, data: Intent) {
        val useHighQuality = binding.q1080.isChecked
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START
            putExtra(OverlayService.EXTRA_RESULT_CODE, resultCode)
            putExtra(OverlayService.EXTRA_RESULT_DATA, data)
            putExtra(OverlayService.EXTRA_RTMP_URL, binding.rtmpUrlInput.text.toString().trim())
            putExtra(OverlayService.EXTRA_STREAM_KEY, binding.streamKeyInput.text.toString().trim())
            putExtra(OverlayService.EXTRA_WIDTH, if (useHighQuality) 1920 else 1280)
            putExtra(OverlayService.EXTRA_HEIGHT, if (useHighQuality) 1080 else 720)
            putExtra(OverlayService.EXTRA_BITRATE, if (useHighQuality) 4_500_000 else 2_500_000)
            putExtra(OverlayService.EXTRA_AUDIO_MODE, selectedAudioMode())
            putExtra(OverlayService.EXTRA_OVERLAY_TEXT_ON, binding.textOverlaySwitch.isChecked)
            putExtra(OverlayService.EXTRA_OVERLAY_TEXT, binding.overlayTextInput.text.toString())
            putExtra(OverlayService.EXTRA_OVERLAY_POSITION, selectedPosition())
            pendingImageUri?.let { putExtra(OverlayService.EXTRA_OVERLAY_IMAGE_URI, it.toString()) }
        }
        androidx.core.content.ContextCompat.startForegroundService(this, intent)
        isStreaming = true
        updateStatusUi(live = true)
    }

    private fun stopStreaming() {
        startService(Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_STOP
        })
        isStreaming = false
        updateStatusUi(live = false)
    }

    private fun updateStatusUi(live: Boolean) {
        binding.statusText.text = getString(if (live) R.string.status_live else R.string.status_offline)
        binding.statusDot.setBackgroundResource(if (live) R.drawable.dot_online else R.drawable.dot_offline)
        binding.startStopBtn.text = getString(if (live) R.string.btn_stop else R.string.btn_start)
    }

    private fun selectedAudioMode(): String = when (binding.audioGroup.checkedRadioButtonId) {
        R.id.audioSystem -> "system"
        R.id.audioBoth -> "both"
        else -> "mic"
    }

    private fun selectedPosition(): String = when (binding.positionGroup.checkedRadioButtonId) {
        R.id.posCenter -> "center"
        R.id.posBottom -> "bottom"
        else -> "top"
    }

    private fun canDrawOverlays(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    private fun openRemotePlay() {
        val pkg = getString(R.string.remote_play_package)
        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
