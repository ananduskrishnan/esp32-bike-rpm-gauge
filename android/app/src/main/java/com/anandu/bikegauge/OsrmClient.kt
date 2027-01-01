package com.anandu.bikegauge

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.*

/**
 * Built-in routing against the public OSRM demo server plus Nominatim
 * place search. No API key. Both are community services with fair-use
 * limits: requests are user-initiated (route / reroute), never polled.
 *
 * Notes / limits (also in README):
 *  - "Fastest" / "shortest" pick between the alternatives OSRM returns;
 *    the demo profile itself always optimises duration, so shortest is an
 *    approximation among returned alternatives.
 *  - avoid tolls/highways is sent as OSRM `exclude=toll,motorway`. The
 *    public demo server may ignore or reject it; on rejection the request
 *    is retried without exclude and [Route.excludeIgnored] is set so the
 *    UI can say so instead of silently pretending.
 */
object OsrmClient {
    private const val OSRM = "https://router.project-osrm.org/route/v1/driving"
    private const val NOMINATIM = "https://nominatim.openstreetmap.org/search"
    private const val USER_AGENT = "BikeGauge-Android/0.1 (ESP32 bike gauge companion)"

    data class Place(val name: String, val lat: Double, val lon: Double)

    data class Step(
        val maneuver: Protocol.Maneuver,
        val road: String,
        val lat: Double,
        val lon: Double,
        val distanceM: Double,   // length of this step
        val durationS: Double
    )

    data class Route(
        val steps: List<Step>,
        val geometry: List<Pair<Double, Double>>,  // simplified lat/lon
        val distanceM: Double,
        val durationS: Double,
        val summary: String,
        val excludeIgnored: Boolean = false
    )

    enum class Preference { FASTEST, SHORTEST }

    /** Place search; also accepts a raw "lat,lon" string. Blocking: call off UI thread. */
    fun searchPlace(query: String): Place? {
        parseLatLon(query)?.let { return Place(query.trim(), it.first, it.second) }
        val url = "$NOMINATIM?format=jsonv2&limit=1&q=" + Uri.encode(query)
        val body = httpGet(url) ?: return null
        val arr = JSONArray(body)
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return Place(
            name = o.optString("display_name", query).take(80),
            lat = o.getDouble("lat"), lon = o.getDouble("lon")
        )
    }

    fun parseLatLon(text: String): Pair<Double, Double>? {
        val parts = text.trim().split(',', ' ').filter { it.isNotEmpty() }
        if (parts.size != 2) return null
        val lat = parts[0].toDoubleOrNull() ?: return null
        val lon = parts[1].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return lat to lon
    }

    /**
     * Route through [waypoints] (lat,lon; first = start, last = destination,
     * anything between is a stop). Blocking: call off UI thread.
     */
    fun route(
        waypoints: List<Pair<Double, Double>>,
        preference: Preference,
        avoidTolls: Boolean,
        avoidHighways: Boolean
    ): Route? {
        require(waypoints.size >= 2)
        val coords = waypoints.joinToString(";") {
            String.format(Locale.US, "%.6f,%.6f", it.second, it.first)
        }
        val exclude = listOfNotNull(
            if (avoidTolls) "toll" else null,
            if (avoidHighways) "motorway" else null
        ).joinToString(",")
        fun buildUrl(withExclude: Boolean) = buildString {
            append("$OSRM/$coords?overview=simplified&geometries=geojson")
            append("&steps=true&alternatives=3")
            if (withExclude && exclude.isNotEmpty()) append("&exclude=$exclude")
        }
        var excludeIgnored = false
        var body = httpGet(buildUrl(true))
        if (body == null && exclude.isNotEmpty()) {
            body = httpGet(buildUrl(false))
            excludeIgnored = body != null
        }
        if (body == null) return null
        val root = JSONObject(body)
        if (root.optString("code") != "Ok") return null
        val routes = root.optJSONArray("routes") ?: return null
        if (routes.length() == 0) return null

        var best: JSONObject? = null
        for (i in 0 until routes.length()) {
            val r = routes.getJSONObject(i)
            val b = best
            if (b == null) { best = r; continue }
            val better = when (preference) {
                Preference.FASTEST -> r.optDouble("duration") < b.optDouble("duration")
                Preference.SHORTEST -> r.optDouble("distance") < b.optDouble("distance")
            }
            if (better) best = r
        }
        val r = best ?: return null

        val steps = mutableListOf<Step>()
        val legs = r.optJSONArray("legs") ?: JSONArray()
        for (li in 0 until legs.length()) {
            val legSteps = legs.getJSONObject(li).optJSONArray("steps") ?: continue
            for (si in 0 until legSteps.length()) {
                val s = legSteps.getJSONObject(si)
                val man = s.optJSONObject("maneuver") ?: continue
                val loc = man.optJSONArray("location") ?: continue
                steps.add(
                    Step(
                        maneuver = osrmManeuver(
                            man.optString("type"), man.optString("modifier")
                        ),
                        road = s.optString("name", ""),
                        lat = loc.optDouble(1), lon = loc.optDouble(0),
                        distanceM = s.optDouble("distance"),
                        durationS = s.optDouble("duration")
                    )
                )
            }
        }
        val geomCoords = r.optJSONObject("geometry")?.optJSONArray("coordinates")
        val geometry = mutableListOf<Pair<Double, Double>>()
        if (geomCoords != null) {
            for (i in 0 until geomCoords.length()) {
                val c = geomCoords.getJSONArray(i)
                geometry.add(c.optDouble(1) to c.optDouble(0))
            }
        }
        return Route(
            steps = steps,
            geometry = decimate(geometry, 140),
            distanceM = r.optDouble("distance"),
            durationS = r.optDouble("duration"),
            summary = legs.optJSONObject(0)?.optString("summary", "") ?: "",
            excludeIgnored = excludeIgnored
        )
    }

    /** OSRM maneuver type+modifier -> protocol maneuver. */
    fun osrmManeuver(type: String, modifier: String): Protocol.Maneuver {
        val m = modifier.lowercase(Locale.US)
        return when (type.lowercase(Locale.US)) {
            "arrive" -> Protocol.Maneuver.ARRIVE
            "roundabout", "rotary", "roundabout turn" -> Protocol.Maneuver.ROUNDABOUT
            "merge" -> if ("left" in m) Protocol.Maneuver.MERGE_LEFT
                       else Protocol.Maneuver.MERGE_RIGHT
            "on ramp", "off ramp" ->
                if ("left" in m) Protocol.Maneuver.RAMP_LEFT
                else Protocol.Maneuver.RAMP_RIGHT
            "fork" -> if ("left" in m) Protocol.Maneuver.SLIGHT_LEFT
                      else Protocol.Maneuver.SLIGHT_RIGHT
            "end of road" -> if ("left" in m) Protocol.Maneuver.LEFT
                             else Protocol.Maneuver.RIGHT
            else -> when (m) {  // turn, continue, depart, new name, ...
                "uturn" -> Protocol.Maneuver.UTURN
                "sharp left" -> Protocol.Maneuver.SHARP_LEFT
                "left" -> Protocol.Maneuver.LEFT
                "slight left" -> Protocol.Maneuver.SLIGHT_LEFT
                "straight" -> Protocol.Maneuver.STRAIGHT
                "slight right" -> Protocol.Maneuver.SLIGHT_RIGHT
                "right" -> Protocol.Maneuver.RIGHT
                "sharp right" -> Protocol.Maneuver.SHARP_RIGHT
                else -> Protocol.Maneuver.STRAIGHT
            }
        }
    }

    /** Keep at most [max] points, always keeping first and last. */
    fun decimate(
        points: List<Pair<Double, Double>>, max: Int
    ): List<Pair<Double, Double>> {
        if (points.size <= max) return points
        val out = ArrayList<Pair<Double, Double>>(max)
        val step = (points.size - 1).toDouble() / (max - 1)
        for (i in 0 until max) out.add(points[(i * step).roundToInt()])
        return out
    }

    fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                .use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
