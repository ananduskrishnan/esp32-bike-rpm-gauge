package com.anandu.motogauge

import android.net.Uri
import org.json.JSONObject

/**
 * QR payloads the gauge may show on its pairing screen. All of these are
 * accepted so the firmware can choose the simplest to render:
 *   {"addr":"AA:BB:CC:DD:EE:FF","pin":"123456"}
 *   motogauge://pair?addr=AA:BB:CC:DD:EE:FF&pin=123456
 *   AA:BB:CC:DD:EE:FF|123456
 *   AA:BB:CC:DD:EE:FF            (PIN typed by hand afterwards)
 */
object QrPairing {
    data class Pairing(val address: String, val pin: String)

    private val macRegex =
        Regex("""(?i)\b([0-9a-f]{2}(:[0-9a-f]{2}){5})\b""")

    fun parse(payload: String): Pairing? {
        val s = payload.trim()
        if (s.isEmpty()) return null

        if (s.startsWith("{")) {
            try {
                val o = JSONObject(s)
                val addr = o.optString("addr", o.optString("address", ""))
                val pin = o.optString("pin", "")
                normalizeMac(addr)?.let { return Pairing(it, pin) }
            } catch (_: Exception) { /* fall through to regex */ }
        }
        if (s.startsWith("motogauge://", ignoreCase = true) ||
            s.startsWith("bikegauge://", ignoreCase = true)) {  // legacy scheme
            try {
                val uri = Uri.parse(s)
                val addr = uri.getQueryParameter("addr")
                    ?: uri.getQueryParameter("address") ?: ""
                val pin = uri.getQueryParameter("pin") ?: ""
                normalizeMac(addr)?.let { return Pairing(it, pin) }
            } catch (_: Exception) { /* fall through */ }
        }
        val mac = macRegex.find(s)?.groupValues?.get(1) ?: return null
        val rest = s.replace(mac, "").trim('|', ' ', ';', ',')
        val pin = rest.takeIf { it.all { c -> c.isDigit() } && it.length in 4..8 } ?: ""
        return normalizeMac(mac)?.let { Pairing(it, pin) }
    }

    fun normalizeMac(addr: String): String? {
        val m = macRegex.find(addr.trim()) ?: return null
        return m.groupValues[1].uppercase()
    }
}
