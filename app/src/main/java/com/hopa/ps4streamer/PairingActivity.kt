package com.hopa.ps4streamer

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.hopa.ps4streamer.databinding.ActivityPairingBinding

/**
 * Lets the user save a PS4's IP / nickname / PSN account id locally so they
 * don't have to retype it every time.
 *
 * What this screen does NOT do: send chiaki's actual registration request
 * to the console (the RUDP handshake that exchanges the one-time PIN for a
 * long-lived RP-Key). That call belongs next to wherever chiaki-ng's engine
 * ends up wired in — see RemotePlayActivity's `TODO CHIAKI` and
 * INTEGRATION_CHIAKI.md. Saving the entry here just means the user types it
 * once instead of every session.
 */
class PairingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPairingBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPairingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.savePairingBtn.setOnClickListener { saveDevice() }
        refreshList()
    }

    private fun saveDevice() {
        val ip = binding.ipInput.text.toString().trim()
        val pin = binding.pinInput.text.toString().trim()
        val nickname = binding.nicknameInput.text.toString().trim().ifEmpty { ip }
        val accountId = binding.accountIdInput.text.toString().trim()

        if (ip.isEmpty() || pin.length != 8) {
            Toast.makeText(this, getString(R.string.pairing_fill_required), Toast.LENGTH_SHORT).show()
            return
        }

        // TODO CHIAKI: this is the second (and last) real integration point,
        // alongside RemotePlayActivity.surfaceCreated(). Once chiaki-ng's
        // android module is wired in, call its registration function here
        // with (ip, pin, accountId) and only call PairedDeviceStore.add(...)
        // after it reports success. Right now we just save what was typed —
        // the PIN itself is intentionally never persisted (see PairedDevice.kt).
        PairedDeviceStore.add(this, PairedDevice(nickname, ip, accountId))

        binding.pinInput.text?.clear()
        Toast.makeText(this, getString(R.string.pairing_saved_toast), Toast.LENGTH_LONG).show()
        refreshList()
    }

    private fun refreshList() {
        val container = binding.devicesList
        container.removeAllViews()
        val devices = PairedDeviceStore.list(this)

        if (devices.isEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(R.string.pairing_empty)
                setTextColor(resources.getColor(R.color.text_muted, theme))
                gravity = Gravity.CENTER
                setPadding(0, 24, 0, 0)
            })
            return
        }

        devices.forEach { device -> container.addView(buildDeviceRow(device)) }
    }

    private fun buildDeviceRow(device: PairedDevice): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_surface_rounded)
            setPadding(24, 20, 24, 20)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = 10
            layoutParams = lp
        }

        row.addView(TextView(this).apply {
            text = "${device.nickname}\n${device.ip}"
            setTextColor(resources.getColor(R.color.text_main, theme))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        row.addView(Button(this).apply {
            text = getString(R.string.pairing_use_btn)
            isAllCaps = false
            setOnClickListener {
                // Real use would launch RemotePlayActivity with this device's
                // ip/accountId once the chiaki engine is wired in.
                startActivity(Intent(this@PairingActivity, RemotePlayActivity::class.java))
            }
        })

        row.addView(Button(this).apply {
            text = getString(R.string.pairing_delete_btn)
            isAllCaps = false
            setOnClickListener {
                PairedDeviceStore.remove(this@PairingActivity, device.ip)
                refreshList()
            }
        })

        return row
    }
}
