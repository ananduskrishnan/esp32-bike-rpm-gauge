package com.anandu.bikegauge

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Current weather from Open-Meteo (no API key) for the WEATHER| line:
 * WEATHER|temp_c|CONDITION|visibility_m.
 * Blocking: call off the UI thread, at most every ~15 minutes.
 */
object Weather {
    fun fetchLine(lat: Double, lon: Double): String? {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,weather_code&hourly=visibility" +
                "&forecast_days=1&timezone=auto",
            lat, lon
        )
        var conn: HttpURLConnection? = null
        val body = try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 15_000
                setRequestProperty("User-Agent", "BikeGauge-Android/0.1")
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                .use { it.readText() }
        } catch (_: Exception) {
            return null
        } finally {
            conn?.disconnect()
        }
        return try {
            val root = JSONObject(body)
            val current = root.getJSONObject("current")
            val temp = current.optDouble("temperature_2m", Double.NaN)
            if (temp.isNaN()) return null
            val code = current.optInt("weather_code", 0)
            var visibility = -1
            val hourly = root.optJSONObject("hourly")
            val vis = hourly?.optJSONArray("visibility")
            if (vis != null && vis.length() > 0) {
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                visibility = vis.optDouble(hour.coerceAtMost(vis.length() - 1), -1.0)
                    .roundToInt()
            }
            Protocol.weather(temp.roundToInt(), conditionForCode(code), visibility)
        } catch (_: Exception) {
            null
        }
    }

    /** WMO weather codes -> protocol condition. */
    fun conditionForCode(code: Int): String = when (code) {
        0 -> "CLEAR"
        1, 2, 3 -> "CLOUD"
        45, 48 -> "FOG"
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> "RAIN"
        71, 73, 75, 77, 85, 86 -> "SNOW"
        95, 96, 99 -> "STORM"
        else -> "CLOUD"
    }
}
