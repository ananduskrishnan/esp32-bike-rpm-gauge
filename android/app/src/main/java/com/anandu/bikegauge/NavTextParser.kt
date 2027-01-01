package com.anandu.bikegauge

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Best-effort parsing of Google Maps / Waze navigation notification text.
 *
 * These apps do not offer a public nav API, so this reads the same text the
 * rider would see. Formats vary by app version, language and region; the
 * parser is written for English notifications and fails soft (UNKNOWN /
 * -1 fields) rather than guessing. Examples it understands:
 *
 *   Maps title: "250 m · Turn left onto MG Road"
 *               "1.2 km · Slight right onto NH 66"
 *               "Turn right onto Beach Rd"        (distance in text)
 *   Maps text:  "12 min · 5.2 km · 14:30 ETA"   /  "250 m to next turn"
 *   Waze title: "Turn left on MG Road" / "In 300 m, turn right"
 *   Waze text:  "5.2 km · 12 min"  /  "Police reported ahead"
 *   Alerts:     "Police ahead", "Speed camera in 800 m", "Hazard on road",
 *               "Heavy traffic ahead"
 */
object NavTextParser {

    data class Parsed(
        val nav: Protocol.NavUpdate? = null,
        val alertType: String? = null,
        val alertDistM: Int = -1
    )

    private val distRegex =
        Regex("""(\d+(?:[.,]\d+)?)\s*(km|mi|m|ft)\b""", RegexOption.IGNORE_CASE)
    private val etaRegex =
        Regex("""(\d+)\s*(?:h|hr|hours?)\s*(\d+)?\s*(?:min)?|(\d+)\s*min""",
            RegexOption.IGNORE_CASE)

    fun parseDistanceM(text: String): Int {
        val m = distRegex.find(text) ?: return -1
        val value = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return -1
        val meters = when (m.groupValues[2].lowercase(Locale.US)) {
            "km" -> value * 1000
            "mi" -> value * 1609.34
            "ft" -> value * 0.3048
            else -> value
        }
        return meters.roundToInt()
    }

    fun parseEtaMin(text: String): Int {
        val m = etaRegex.find(text) ?: return -1
        val hours = m.groupValues[1].toIntOrNull()
        if (hours != null) return hours * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
        return m.groupValues[3].toIntOrNull() ?: -1
    }

    /** Remaining distance is the largest distance mentioned in the ETA line. */
    fun parseRemainingM(text: String): Int =
        distRegex.findAll(text).mapNotNull { m ->
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
            when (m.groupValues[2].lowercase(Locale.US)) {
                "km" -> v * 1000; "mi" -> v * 1609.34; "ft" -> v * 0.3048; else -> v
            }
        }.maxOrNull()?.roundToInt() ?: -1

    fun maneuverFromText(text: String): Protocol.Maneuver {
        val t = " " + text.lowercase(Locale.US) + " "
        return when {
            "arriv" in t || "destination" in t && "reach" in t -> Protocol.Maneuver.ARRIVE
            "u-turn" in t || "uturn" in t || "u turn" in t -> Protocol.Maneuver.UTURN
            "roundabout" in t || "rotary" in t -> Protocol.Maneuver.ROUNDABOUT
            "merge" in t && "left" in t -> Protocol.Maneuver.MERGE_LEFT
            "merge" in t && "right" in t -> Protocol.Maneuver.MERGE_RIGHT
            "merge" in t -> Protocol.Maneuver.MERGE_RIGHT
            ("ramp" in t || "exit" in t) && "left" in t -> Protocol.Maneuver.RAMP_LEFT
            ("ramp" in t || "exit" in t) && "right" in t -> Protocol.Maneuver.RAMP_RIGHT
            "sharp left" in t -> Protocol.Maneuver.SHARP_LEFT
            "sharp right" in t -> Protocol.Maneuver.SHARP_RIGHT
            "slight left" in t || "keep left" in t || "bear left" in t ->
                Protocol.Maneuver.SLIGHT_LEFT
            "slight right" in t || "keep right" in t || "bear right" in t ->
                Protocol.Maneuver.SLIGHT_RIGHT
            "turn left" in t || " left onto" in t || " left on " in t ||
                " left at" in t -> Protocol.Maneuver.LEFT
            "turn right" in t || " right onto" in t || " right on " in t ||
                " right at" in t -> Protocol.Maneuver.RIGHT
            " head " in t || "continue" in t || "straight" in t ||
                "stay on" in t -> Protocol.Maneuver.STRAIGHT
            else -> Protocol.Maneuver.UNKNOWN
        }
    }

    fun laneFromText(text: String): Int {
        val t = text.lowercase(Locale.US)
        return when {
            "keep left" in t || "use the left" in t || "left lane" in t ||
                "left 2 lanes" in t || "left two lanes" in t -> 1
            "keep right" in t || "use the right" in t || "right lane" in t ||
                "right 2 lanes" in t || "right two lanes" in t -> 2
            "keep straight" in t || "middle lane" in t -> 0
            else -> -1
        }
    }

    /** Road name after onto/on/toward, up to a separator. Empty if none. */
    fun roadFromText(text: String): String {
        val m = Regex(
            """\b(?:onto|on|toward|towards)\s+(.+?)(?:\s*[·•|]\s*|\s+then\s+|$)""",
            RegexOption.IGNORE_CASE
        ).find(text) ?: return ""
        return Protocol.sanitize(m.groupValues[1], 48)
    }

    fun alertFromText(text: String): Pair<String, Int>? {
        val t = text.lowercase(Locale.US)
        val type = when {
            "police" in t -> "POLICE"
            "speed camera" in t || "camera" in t && ("ahead" in t || "reported" in t) ->
                "CAMERA"
            "hazard" in t || "accident" in t || "object on road" in t ||
                "vehicle stopped" in t || "pothole" in t -> "HAZARD"
            "traffic" in t && ("heavy" in t || "ahead" in t || "jam" in t ||
                "slow" in t) -> "TRAFFIC"
            else -> return null
        }
        return type to parseDistanceM(text)
    }

    /**
     * Parse one notification. [title] is the instruction line, [text] the
     * secondary line (ETA / remaining). Either may be empty.
     */
    fun parse(title: String, text: String): Parsed {
        val combined = "$title $text"
        val alert = alertFromText(combined)
        val maneuver = maneuverFromText(title.ifEmpty { text })
        // An alert with no recognisable maneuver is not a nav instruction,
        // even when it carries a distance ("Speed camera in 500 m").
        val looksLikeNav = maneuver != Protocol.Maneuver.UNKNOWN ||
            (alert == null && distRegex.containsMatchIn(title))
        if (!looksLikeNav) {
            return Parsed(alertType = alert?.first, alertDistM = alert?.second ?: -1)
        }
        // Distance to the maneuver: prefer the title's first distance; the
        // text line usually carries remaining distance instead.
        var dist = parseDistanceM(title)
        if (dist < 0 && maneuver == Protocol.Maneuver.ARRIVE) dist = parseRemainingM(text)
        val nav = Protocol.NavUpdate(
            maneuver = maneuver,
            distM = dist,
            road = roadFromText(title),
            etaMin = parseEtaMin(text),
            remainingM = parseRemainingM(text),
            lane = laneFromText(combined)
        )
        return Parsed(nav = nav, alertType = alert?.first,
            alertDistM = alert?.second ?: -1)
    }
}
