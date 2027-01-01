package com.anandu.motogauge

import java.util.Locale
import java.util.UUID

/**
 * Wire protocol between this app and the ESP32 gauge firmware.
 *
 * BLE peripheral advertised name: "MotoGauge"
 *   Service      7f3a0001-9b1c-4d2e-a3f4-5b6c7d8e9f01
 *   NAV char     7f3a0002-9b1c-4d2e-a3f4-5b6c7d8e9f01  (write, UTF-8 lines)
 *   STATUS char  7f3a0003-9b1c-4d2e-a3f4-5b6c7d8e9f01  (read / notify)
 *
 * Every message is one UTF-8 line terminated by '\n'. A line may be split
 * across several BLE writes at the negotiated MTU; the firmware must buffer
 * bytes until '\n' before parsing. Field separator is '|', so free-text
 * fields (road, name, title) are sanitised: '|' and newlines become spaces.
 *
 * App -> gauge:
 *   NAV|MANEUVER|dist_m|road|eta_min|remaining_m|NEXT_MANEUVER|next_dist_m|lane
 *       MANEUVER: STRAIGHT SLIGHT_LEFT LEFT SHARP_LEFT UTURN SLIGHT_RIGHT
 *                 RIGHT SHARP_RIGHT ROUNDABOUT RAMP_LEFT RAMP_RIGHT
 *                 MERGE_LEFT MERGE_RIGHT ARRIVE UNKNOWN
 *       dist_m / eta_min / remaining_m / next_dist_m: -1 = unknown
 *       lane: -1 none, 0 keep straight, 1 keep/take left, 2 keep/take right
 *   NAV|CLEAR
 *   ROUTE|BEGIN                     start of simplified route geometry
 *   ROUTE|lat,lon;lat,lon;...       one chunk, <= ~180 chars, repeat as needed
 *   ROUTE|END                       end of geometry (gauge may then draw map)
 *   ALERT|POLICE|800                type: POLICE HAZARD TRAFFIC CAMERA, dist m (-1 unknown)
 *   CALL|name
 *   MUSIC|title
 *   WEATHER|31|RAIN|12000           temp C | CLEAR CLOUD RAIN STORM SNOW FOG | visibility m
 *   COMPASS|45|NE                   heading degrees | cardinal
 *   LEAN|32                         lean angle degrees, + = right
 *   SET|key=value                   one setting per line, keys:
 *       mode=obd2|pulse  shift=6500  ppr=1  bright=100 (0-100)
 *       theme=auto|day|night  nightstart=19:00  nightend=06:00
 *       navstyle=map|arrow|auto  arrowcolor=RRGGBB  arccolor=RRGGBB
 *       compass=0|1  lean=0|1  obdaddr=AA:BB:CC:DD:EE:FF (empty = forget)
 *       bottomleft=temp|battery|volt|clock|off    (layout extension)
 *       bottomright=temp|battery|volt|clock|off   (layout extension)
 *       trip=reset                                (extension)
 *   PAIR|pin
 *
 * Gauge -> app (STATUS notify):
 *   ST|rpm|coolant_c|engine_c|volt|obd_connected(0/1)|gear
 *       numeric fields may be "--" or empty when unknown; gear may be "N".
 */
object Protocol {
    const val DEVICE_NAME = "MotoGauge"
    const val LEGACY_DEVICE_NAME = "BikeGauge"  // pre-rename firmware
    val SERVICE_UUID: UUID = UUID.fromString("7f3a0001-9b1c-4d2e-a3f4-5b6c7d8e9f01")
    val NAV_CHAR_UUID: UUID = UUID.fromString("7f3a0002-9b1c-4d2e-a3f4-5b6c7d8e9f01")
    val STATUS_CHAR_UUID: UUID = UUID.fromString("7f3a0003-9b1c-4d2e-a3f4-5b6c7d8e9f01")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    enum class Maneuver {
        STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, UTURN,
        SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, ROUNDABOUT,
        RAMP_LEFT, RAMP_RIGHT, MERGE_LEFT, MERGE_RIGHT, ARRIVE, UNKNOWN;

        companion object {
            fun fromName(name: String?): Maneuver =
                entries.firstOrNull { it.name == name?.trim()?.uppercase(Locale.US) } ?: UNKNOWN
        }
    }

    data class NavUpdate(
        val maneuver: Maneuver,
        val distM: Int = -1,
        val road: String = "",
        val etaMin: Int = -1,
        val remainingM: Int = -1,
        val nextManeuver: Maneuver = Maneuver.UNKNOWN,
        val nextDistM: Int = -1,
        val lane: Int = -1
    ) {
        fun toLine(): String = listOf(
            "NAV", maneuver.name, distM.toString(), sanitize(road, 48),
            etaMin.toString(), remainingM.toString(), nextManeuver.name,
            nextDistM.toString(), lane.toString()
        ).joinToString("|")
    }

    data class GaugeStatus(
        val rpm: Int? = null,
        val coolantC: Float? = null,
        val engineC: Float? = null,
        val volt: Float? = null,
        val obdConnected: Boolean = false,
        val gear: String = "--",
        val raw: String = ""
    )

    fun parseStatus(line: String): GaugeStatus? {
        val f = line.trim().split('|')
        if (f.size < 2 || f[0] != "ST") return null
        fun num(i: Int): Float? =
            f.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() && it != "--" }?.toFloatOrNull()
        return GaugeStatus(
            rpm = num(1)?.toInt(),
            coolantC = num(2),
            engineC = num(3),
            volt = num(4),
            obdConnected = f.getOrNull(5)?.trim() == "1",
            gear = f.getOrNull(6)?.trim()?.ifEmpty { "--" } ?: "--",
            raw = line.trim()
        )
    }

    /** Free text must never break the '|' framing. */
    fun sanitize(text: String, maxLen: Int = 64): String =
        text.replace('|', ' ').replace('\n', ' ').replace('\r', ' ')
            .replace(Regex("\\s+"), " ").trim().take(maxLen)

    fun navClear() = "NAV|CLEAR"
    fun alert(type: String, distM: Int) =
        "ALERT|${type.uppercase(Locale.US)}|${if (distM < 0) -1 else distM}"
    fun call(name: String) = "CALL|${sanitize(name, 40)}"
    fun music(title: String) = "MUSIC|${sanitize(title, 64)}"
    fun weather(tempC: Int, condition: String, visibilityM: Int) =
        "WEATHER|$tempC|${condition.uppercase(Locale.US)}|$visibilityM"
    fun compass(headingDeg: Int): String {
        val h = ((headingDeg % 360) + 360) % 360
        val card = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(h + 22) / 45 % 8]
        return "COMPASS|$h|$card"
    }
    fun lean(deg: Int) = "LEAN|$deg"
    fun pair(pin: String) = "PAIR|${sanitize(pin, 16)}"
    fun set(key: String, value: String) = "SET|$key=${sanitize(value, 64)}"

    /**
     * Route geometry as BEGIN / chunk lines / END. Points are (lat, lon),
     * formatted to 5 decimals (~1 m). Each chunk line stays short enough for
     * a single small-MTU write after BLE-layer splitting.
     */
    fun routeLines(points: List<Pair<Double, Double>>): List<String> {
        if (points.isEmpty()) return listOf("ROUTE|BEGIN", "ROUTE|END")
        val lines = mutableListOf("ROUTE|BEGIN")
        val sb = StringBuilder("ROUTE|")
        for ((lat, lon) in points) {
            val p = String.format(Locale.US, "%.5f,%.5f", lat, lon)
            val extra = if (sb.length > 6) 1 else 0
            if (sb.length + extra + p.length > 180) {
                lines.add(sb.toString())
                sb.setLength(0); sb.append("ROUTE|")
            }
            if (sb.length > 6) sb.append(';')
            sb.append(p)
        }
        if (sb.length > 6) lines.add(sb.toString())
        lines.add("ROUTE|END")
        return lines
    }
}
