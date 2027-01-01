package com.anandu.bikegauge

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.MessageDigest

/**
 * Firmware OTA over WiFi (see PROTOCOL.md "OTA firmware update").
 * App asks gauge (BLE) to start its SoftAP, phone joins BikeGauge WiFi,
 * then TCP 192.168.4.1:8766: OTA|BEGIN|size|sha256|version, raw bin bytes,
 * OTA|END. Gauge verifies hash, writes inactive OTA partition, replies
 * OTA|OK|version and reboots; bad image rolls back to previous firmware.
 */
object Ota {
    const val REPO = "ananduskrishnan/esp32-bike-rpm-gauge"
    data class Release(val tag: String, val binName: String, val binUrl: String, val size: Long)

    fun checkLatestRelease(): Release? {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "BikeGauge")
        conn.connectTimeout = 15000; conn.readTimeout = 15000
        if (conn.responseCode != 200) return null
        val body = conn.inputStream.bufferedReader().readText()
        val o = JSONObject(body)
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val name = a.optString("name")
            if (name.endsWith(".bin", true)) return Release(
                o.optString("tag_name", "?"), name,
                a.optString("browser_download_url"), a.optLong("size"))
        }
        return null
    }

    fun download(url: String, onProgress: (Int) -> Unit): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "BikeGauge")
        conn.connectTimeout = 15000; conn.readTimeout = 30000
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16384); var done = 0L
            while (true) {
                val n = input.read(buf); if (n < 0) break
                out.write(buf, 0, n); done += n
                if (total > 0) onProgress((done * 100 / total).toInt())
            }
            return out.toByteArray()
        }
    }

    fun readAll(input: InputStream): ByteArray = input.use { it.readBytes() }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** Query running firmware version over WiFi TCP. Null if unreachable. */
    fun queryVersion(host: String = "192.168.4.1", port: Int = 8766): String? =
        try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 4000); s.soTimeout = 4000
                s.getOutputStream().write("OTA|VERSION\n".toByteArray())
                val line = BufferedReader(InputStreamReader(s.getInputStream())).readLine()
                line?.takeIf { it.startsWith("OTA|VER|") }?.removePrefix("OTA|VER|")?.trim()
            }
        } catch (_: Exception) { null }

    /**
     * Send bin to gauge. onProgress 0..100 (send), result string for UI.
     * Throws with plain message on failure; gauge keeps old firmware then.
     */
    fun sendFirmware(bytes: ByteArray, version: String,
                     host: String = "192.168.4.1", port: Int = 8766,
                     onProgress: (Int) -> Unit): String {
        require(bytes.size > 1024) { "File too small to be firmware" }
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 6000); s.soTimeout = 30000
            val out = s.getOutputStream()
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            out.write("OTA|BEGIN|${bytes.size}|${sha256(bytes)}|$version\n".toByteArray())
            out.flush()
            val ready = reader.readLine() ?: throw Exception("Gauge did not answer OTA start")
            if (!ready.startsWith("OTA|READY")) throw Exception("Gauge refused update: $ready")
            var sent = 0
            while (sent < bytes.size) {
                val n = minOf(4096, bytes.size - sent)
                out.write(bytes, sent, n); sent += n
                onProgress(sent * 100 / bytes.size)
            }
            out.write("\nOTA|END\n".toByteArray()); out.flush()
            val reply = reader.readLine() ?: throw Exception("No reply after sending; check gauge screen")
            if (reply.startsWith("OTA|OK")) return reply.removePrefix("OTA|OK|").trim()
            throw Exception("Update failed on gauge: $reply. Old firmware kept.")
        }
    }
}
