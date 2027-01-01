package com.anandu.motogauge

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app APK self-update (no silent install: Android always shows its
 * install prompt and the user confirms).
 * Source 1: latest GitHub release asset MotoGauge.apk (needs a release
 * with the APK attached; uploading that asset is a manual GitHub step).
 * Source 2 (fallback): stable Drive direct-download link, always current.
 */
object AppUpdate {
    const val DRIVE_APK_URL =
        "https://drive.usercontent.google.com/download?id=191YXrcK-H70L0k-KAUD1RCP8yLwzOovq&export=download&confirm=t"
    data class Release(val tag: String, val apkUrl: String, val size: Long)

    fun currentVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    } catch (e: Exception) { "0" }

    /** >0 if a newer than b. Pure, unit-tested. */
    fun compareVersions(a: String, b: String): Int {
        fun parts(s: String) = s.trim().removePrefix("v").removePrefix("V")
            .split('.').map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun checkLatestRelease(): Release? {
        val conn = URL("https://api.github.com/repos/${Ota.REPO}/releases/latest")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "MotoGauge")
        conn.connectTimeout = 15000; conn.readTimeout = 15000
        if (conn.responseCode != 200) return null
        val o = JSONObject(conn.inputStream.bufferedReader().readText())
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk", true)) return Release(
                o.optString("tag_name", "?"),
                a.optString("browser_download_url"), a.optLong("size"))
        }
        return null
    }

    fun download(ctx: Context, url: String, onProgress: (Int) -> Unit): File {
        var u = url
        repeat(5) {
            val conn = URL(u).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "MotoGauge")
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000; conn.readTimeout = 30000
            val code = conn.responseCode
            if (code in 300..399) {
                u = conn.getHeaderField("Location") ?: throw Exception("redirect without location")
                return@repeat
            }
            if (code != 200) throw Exception("HTTP $code")
            val total = conn.contentLengthLong
            val out = File(ctx.cacheDir, "MotoGauge-update.apk")
            conn.inputStream.use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(16384); var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        os.write(buf, 0, n); done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
            // sanity: APK is a zip
            val head = ByteArray(2); out.inputStream().use { it.read(head) }
            if (out.length() < 100000 || head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte())
                throw Exception("download is not an APK (${out.length()} bytes)")
            return out
        }
        throw Exception("too many redirects")
    }

    /** True if user must first allow installs from this app. */
    fun needsInstallPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:" + ctx.packageName))

    /** Hands APK to Android package installer; user confirms on screen. */
    fun promptInstall(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("MotoGauge.apk", 0, apk.length()).use { os ->
                    input.copyTo(os); session.fsync(os)
                }
            }
            val intent = Intent(ctx, InstallReceiver::class.java)
                .setAction("com.anandu.motogauge.INSTALL_STATUS")
            val pi = PendingIntent.getBroadcast(ctx, sessionId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pi.intentSender)
        }
    }
}
