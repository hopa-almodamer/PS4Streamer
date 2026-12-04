package com.hopa.ps4streamer

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Hosts the actual Remote Play video once a real engine is wired in
 * (see INTEGRATION_CHIAKI.md — this class intentionally does not try to
 * reimplement Sony's protocol itself).
 *
 * What this file DOES give you, fully working:
 *   - a SurfaceView sized for the stream
 *   - our PS4 Streamer image/text overlay drawn in the same window, so it
 *     composites into the video the same way it does in OverlayService
 *
 * What it does NOT give you:
 *   - the connection itself. That single call is marked below. Everything
 *     above and below that line is ours and is real; that one line depends
 *     on whatever class chiaki-ng's android/ module exposes in the source
 *     you clone, so confirm the exact name there before wiring it in.
 */
class RemotePlayActivity : AppCompatActivity(), SurfaceHolder.Callback {

    private lateinit var root: FrameLayout
    private lateinit var videoSurface: SurfaceView
    private lateinit var overlayImage: ImageView
    private lateinit var overlayText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        root = FrameLayout(this)
        videoSurface = SurfaceView(this).apply {
            holder.addCallback(this@RemotePlayActivity)
        }
        root.addView(videoSurface, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)

        overlayImage = ImageView(this).apply { visibility = android.view.View.GONE }
        root.addView(
            overlayImage,
            FrameLayout.LayoutParams(400, 400, Gravity.CENTER)
        )

        overlayText = TextView(this).apply {
            textSize = 18f
            setTextColor(android.graphics.Color.WHITE)
            setShadowLayer(6f, 0f, 2f, 0x99000000.toInt())
            visibility = android.view.View.GONE
        }
        root.addView(
            overlayText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        setContentView(root)

        intent.getStringExtra(EXTRA_OVERLAY_TEXT)?.takeIf { it.isNotBlank() }?.let {
            overlayText.text = it
            overlayText.visibility = android.view.View.VISIBLE
        }
        intent.getStringExtra(EXTRA_OVERLAY_IMAGE_PATH)?.let { path ->
            BitmapFactory.decodeFile(path)?.let { bmp ->
                overlayImage.setImageBitmap(bmp)
                overlayImage.visibility = android.view.View.VISIBLE
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        // TODO CHIAKI: this is the one real integration point.
        // Once you've cloned chiaki-ng and confirmed the class name in its
        // android/ module (look for whatever starts a Session against
        // `holder.surface`), start it here, e.g. something shaped like:
        //
        //   session = ChiakiSession(host, registeredHostKey, holder.surface)
        //   session.connect()
        //
        // Nothing above this line needs to change regardless of what that
        // call ends up looking like — the surface and overlays are ready
        // before this callback ever fires.
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // TODO CHIAKI: stop/release the session here, e.g. session.disconnect()
    }

    companion object {
        const val EXTRA_OVERLAY_TEXT = "overlay_text"
        const val EXTRA_OVERLAY_IMAGE_PATH = "overlay_image_path"
    }
}
