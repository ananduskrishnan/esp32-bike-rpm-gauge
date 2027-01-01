package com.anandu.motogauge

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
 * App asks gauge (BLE) to start its SoftAP, phone joins MotoGauge WiFi,
 * then TCP 192.168.4.1:8766: OTA|BEGIN|size|sha256|version, raw bin bytes,
 * OTA|END. Gauge verifies hash, writes inactive OTA partition, replies
 * OTA|OK|version and reboots; bad image rolls back to previous firmware.
 */
object Ota {
    const val REPO = "ananduskrishnan/esp32-bike-rpm-gauge"
    /** Stable Drive manifest: app checks this by itself on connect. */
    const val MANIFEST_URL =
        "https://drive.google.com/uc?id=1Ez1wf_18o6z5-P8V9lIXApPou8PhOl3r&export=download"
    data class Manifest(val fwVersion: String, val fwUrl: String,
                        val fwSize: Long, val fwSha256: String,
                        val appVersion: String, val appUrl: String)

    /** Pure manifest parser (no org.json, host-testable). */
    fun parseManifest(json: String): Manifest? {
        fun str(key: String, from: Int = 0): String? =
            Regex("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"")
                .find(json, from)?.groupValues?.get(1)
        fun num(key: String, from: Int = 0): Long =
            Regex("\"" + key + "\"\\s*:\\s*(\\d+)")
                .find(json, from)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val fwAt = json.indexOf("\"firmware\"")
        if (fwAt < 0) return null
        val appAt = json.indexOf("\"app\"")
        val version = str("version", fwAt) ?: return null
        val url = str("url", fwAt) ?: return null
        return Manifest(version, url, num("size", fwAt),
            str("sha256", fwAt) ?: "",
            if (appAt >= 0) str("version", appAt) ?: "" else "",
            if (appAt >= 0) str("url", appAt) ?: "" else "")
    }

    fun fetchManifest(): Manifest? {
        var u = MANIFEST_URL
        repeat(5) {
            val conn = URL(u).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "MotoGauge")
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000; conn.readTimeout = 15000
            val code = conn.responseCode
            if (code in 300..399) {
                u = conn.getHeaderField("Location") ?: return null
                return@repeat
            }
            if (code != 200) return null
            return parseManifest(conn.inputStream.bufferedReader().readText())
        }
        return null
    }

    /** True when [latest] is newer than [current]. Pure, unit-tested. */
    fun isNewer(latest: String, current: String?): Boolean =
        current == null || AppUpdate.compareVersions(latest, current) > 0
    data class Release(val tag: String, val binName: String, val binUrl: String, val size: Long)

    fun checkLatestRelease(): Release? {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "MotoGauge")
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
        var u = url
        repeat(5) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.setRequestProperty("User-Agent", "MotoGauge")
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000; c.readTimeout = 30000
            val code = c.responseCode
            if (code in 300..399) {
                u = c.getHeaderField("Location") ?: throw Exception("redirect without location")
                return@repeat
            }
            if (code != 200) throw Exception("HTTP $code")
            return downloadFrom(c, onProgress)
        }
        throw Exception("too many redirects")
    }

    private fun downloadFrom(conn: HttpURLConnection, onProgress: (Int) -> Unit): ByteArray {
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
