package com.anandu.motogauge

import android.content.Context
import android.content.SharedPreferences

/** All user settings, persisted locally and mirrored to the gauge via SET| lines. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("motogauge", Context.MODE_PRIVATE)

    var gaugeAddress: String?
        get() = sp.getString("gauge_addr", null)
        set(v) = sp.edit().putString("gauge_addr", v).apply()
    var gaugePin: String
        get() = sp.getString("gauge_pin", "") ?: ""
        set(v) = sp.edit().putString("gauge_pin", v).apply()
    var autoConnect: Boolean
        get() = sp.getBoolean("auto_connect", true)
        set(v) = sp.edit().putBoolean("auto_connect", v).apply()
    var startOnBoot: Boolean
        get() = sp.getBoolean("start_on_boot", false)
        set(v) = sp.edit().putBoolean("start_on_boot", v).apply()

    /** builtin | maps | waze */
    var navSource: String
        get() = sp.getString("nav_source", "builtin") ?: "builtin"
        set(v) = sp.edit().putString("nav_source", v).apply()
    /** map | arrow | auto */
    var navStyle: String
        get() = sp.getString("nav_style", "auto") ?: "auto"
        set(v) = sp.edit().putString("nav_style", v).apply()

    /** obd2 | pulse */
    var inputMode: String
        get() = sp.getString("mode", "obd2") ?: "obd2"
        set(v) = sp.edit().putString("mode", v).apply()
    var shiftRpm: Int
        get() = sp.getInt("shift", 6500)
        set(v) = sp.edit().putInt("shift", v).apply()
    var pulsesPerRev: Float
        get() = sp.getFloat("ppr", 1f)
        set(v) = sp.edit().putFloat("ppr", v).apply()
    var brightness: Int
        get() = sp.getInt("bright", 100)
        set(v) = sp.edit().putInt("bright", v).apply()
    /** auto | day | night (auto uses the schedule below on the gauge) */
    var theme: String
        get() = sp.getString("theme", "auto") ?: "auto"
        set(v) = sp.edit().putString("theme", v).apply()
    var nightStart: String
        get() = sp.getString("night_start", "19:00") ?: "19:00"
        set(v) = sp.edit().putString("night_start", v).apply()
    var nightEnd: String
        get() = sp.getString("night_end", "06:00") ?: "06:00"
        set(v) = sp.edit().putString("night_end", v).apply()

    var arrowColor: String  // RRGGBB
        get() = sp.getString("arrow_color", "FFC400") ?: "FFC400"
        set(v) = sp.edit().putString("arrow_color", v).apply()
    var arcColor: String    // RRGGBB
        get() = sp.getString("arc_color", "F2F4F5") ?: "F2F4F5"
        set(v) = sp.edit().putString("arc_color", v).apply()
    var showCompass: Boolean
        get() = sp.getBoolean("compass", true)
        set(v) = sp.edit().putBoolean("compass", v).apply()
    var showLean: Boolean
        get() = sp.getBoolean("lean", true)
        set(v) = sp.edit().putBoolean("lean", v).apply()
    var bottomLeft: String
        get() = sp.getString("bottom_left", "temp") ?: "temp"
        set(v) = sp.edit().putString("bottom_left", v).apply()
    var bottomRight: String
        get() = sp.getString("bottom_right", "battery") ?: "battery"
        set(v) = sp.edit().putString("bottom_right", v).apply()

    var obdAddress: String?
        get() = sp.getString("obd_addr", null)
        set(v) = sp.edit().putString("obd_addr", v).apply()
    var obdName: String
        get() = sp.getString("obd_name", "") ?: ""
        set(v) = sp.edit().putString("obd_name", v).apply()

    var spokenAlerts: Boolean
        get() = sp.getBoolean("spoken", true)
        set(v) = sp.edit().putBoolean("spoken", v).apply()
    var forwardCallMusic: Boolean
        get() = sp.getBoolean("call_music", true)
        set(v) = sp.edit().putBoolean("call_music", v).apply()
    var leanZeroOffset: Float
        get() = sp.getFloat("lean_zero", 0f)
        set(v) = sp.edit().putFloat("lean_zero", v).apply()

    /** Every SET| line that mirrors local settings onto the gauge. */
    fun allSetLines(): List<String> = listOf(
        Protocol.set("mode", inputMode),
        Protocol.set("shift", shiftRpm.toString()),
        Protocol.set("ppr", trimFloat(pulsesPerRev)),
        Protocol.set("bright", brightness.toString()),
        Protocol.set("theme", theme),
        Protocol.set("nightstart", nightStart),
        Protocol.set("nightend", nightEnd),
        Protocol.set("navstyle", navStyle),
        Protocol.set("arrowcolor", arrowColor),
        Protocol.set("arccolor", arcColor),
        Protocol.set("compass", if (showCompass) "1" else "0"),
        Protocol.set("lean", if (showLean) "1" else "0"),
        Protocol.set("bottomleft", bottomLeft),
        Protocol.set("bottomright", bottomRight)
    ) + listOfNotNull(obdAddress?.let { Protocol.set("obdaddr", it) })

    companion object {
        fun trimFloat(v: Float): String =
            if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
    }
}
