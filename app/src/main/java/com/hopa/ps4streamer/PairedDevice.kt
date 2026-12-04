package com.hopa.ps4streamer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * One saved PS4 console entry. Deliberately does NOT store the 8-digit
 * pairing PIN: Sony's console issues a fresh one-time PIN per registration
 * attempt, so keeping an old one would be useless (and would just be a
 * secret sitting on disk for no reason).
 */
data class PairedDevice(
    val nickname: String,
    val ip: String,
    val accountIdBase64: String
)

/**
 * Minimal local store for paired-device entries. This only persists what
 * the user typed in PairingActivity — it does not perform the actual
 * chiaki registration handshake with the console (see INTEGRATION_CHIAKI.md).
 */
object PairedDeviceStore {
    private const val PREFS = "paired_devices"
    private const val KEY = "devices_json"

    fun list(context: Context): List<PairedDevice> {
        val raw = prefs(context).getString(KEY, "[]") ?: "[]"
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PairedDevice(o.getString("nickname"), o.getString("ip"), o.optString("accountId"))
        }
    }

    fun add(context: Context, device: PairedDevice) {
        val current = list(context).filterNot { it.ip == device.ip }.toMutableList()
        current.add(device)
        save(context, current)
    }

    fun remove(context: Context, ip: String) {
        save(context, list(context).filterNot { it.ip == ip })
    }

    private fun save(context: Context, devices: List<PairedDevice>) {
        val arr = JSONArray()
        devices.forEach { d ->
            arr.put(JSONObject().apply {
                put("nickname", d.nickname)
                put("ip", d.ip)
                put("accountId", d.accountIdBase64)
            })
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
