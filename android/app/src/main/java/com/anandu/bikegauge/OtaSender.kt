package com.anandu.bikegauge

import android.util.Base64
import java.security.MessageDigest

/**
 * BLE fallback OTA sender (WiFi raw-byte path is Ota.kt). Small
 * chunks. Protocol: OTA|BEGIN|size|sha256|version, OTA|DATA|base64,
 * OTA|END. Gauge verifies size + SHA256 + version, writes the inactive
 * slot only, and reboots; a failed hash/image keeps the old firmware.
 * Caller must warn: parked only, never while riding / navigating.
 */
object OtaSender {
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun sendBle(bytes: ByteArray, version: String,
                onProgress: (Int, String) -> Unit): String {
        val sha = sha256Hex(bytes)
        if (BleLink.state != BleLink.State.CONNECTED)
            return "Gauge not connected (WiFi and BLE both unavailable)."
        BleLink.sendOta("OTA|BEGIN|${bytes.size}|$sha|$version")
        Thread.sleep(1000)  // gauge checks parked/size/hash/version
        val chunk = 180
        var off = 0
        while (off < bytes.size) {
            while (BleLink.queueDepth() > 40) Thread.sleep(50)
            val end = minOf(off + chunk, bytes.size)
            val b64 = Base64.encodeToString(
                bytes.copyOfRange(off, end), Base64.NO_WRAP)
            BleLink.sendOta("OTA|DATA|$b64")
            off = end
            if (off % (chunk * 50) == 0)
                onProgress(off * 100 / bytes.size, "BLE update (slow)…")
        }
        BleLink.sendOta("OTA|END")
        return "Update sent over BLE. Watch gauge: REBOOTING = success, " +
            "FAILED = old firmware kept."
    }
}
