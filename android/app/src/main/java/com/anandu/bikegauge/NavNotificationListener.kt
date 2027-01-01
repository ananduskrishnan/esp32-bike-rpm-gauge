package com.anandu.bikegauge

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Forwards navigation from Google Maps / Waze notifications to the gauge,
 * plus road alerts and (optionally) incoming-call / now-playing titles.
 *
 * The user must grant notification access in system settings
 * (Settings > Notifications > Device & app notifications > BikeGauge).
 * Only the nav source selected in the app is forwarded, so Maps and Waze
 * never fight over the gauge. Parsing lives in NavTextParser.
 */
class NavNotificationListener : NotificationListenerService() {

    private var lastNavLine = ""
    private var lastAlertKey = ""
    private var lastAlertMs = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val prefs = Prefs(this)
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val category = sbn.notification.category

        // Call / music from any app, if enabled.
        if (prefs.forwardCallMusic) {
            when {
                category == Notification.CATEGORY_CALL && title.isNotEmpty() -> {
                    GaugeService.sendLine(this, Protocol.call(title))
                    GaugeService.speak(this, "Call from $title")
                    return
                }
                category == Notification.CATEGORY_TRANSPORT && title.isNotEmpty() -> {
                    val label = if (text.isNotEmpty()) "$title - $text" else title
                    GaugeService.sendLine(this, Protocol.music(label))
                    return
                }
            }
        }

        val source = when (sbn.packageName) {
            PACKAGE_MAPS -> "maps"
            PACKAGE_WAZE -> "waze"
            else -> return
        }
        if (prefs.navSource != source) return

        val parsed = NavTextParser.parse(title, text.ifEmpty { bigText })
        parsed.nav?.let { nav ->
            val line = nav.toLine()
            if (line != lastNavLine) {
                lastNavLine = line
                GaugeService.sendLine(this, line)
                if (nav.distM in 1..200 &&
                    nav.maneuver != Protocol.Maneuver.STRAIGHT &&
                    nav.maneuver != Protocol.Maneuver.UNKNOWN) {
                    GaugeService.speak(this, spoken(nav))
                }
            }
        }
        parsed.alertType?.let { type ->
            val key = "$type|${parsed.alertDistM / 100}"
            val now = System.currentTimeMillis()
            if (key != lastAlertKey || now - lastAlertMs > 60_000) {
                lastAlertKey = key; lastAlertMs = now
                GaugeService.sendLine(this, Protocol.alert(type, parsed.alertDistM))
                GaugeService.speak(this, spokenAlert(type, parsed.alertDistM))
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val prefs = Prefs(this)
        val source = when (sbn.packageName) {
            PACKAGE_MAPS -> "maps"
            PACKAGE_WAZE -> "waze"
            else -> return
        }
        // Navigation ended in the source app: clear the gauge overlay.
        if (prefs.navSource == source && sbn.isOngoing) {
            lastNavLine = ""
            GaugeService.sendLine(this, Protocol.navClear())
        }
    }

    private fun spoken(nav: Protocol.NavUpdate): String {
        val turn = when (nav.maneuver) {
            Protocol.Maneuver.LEFT -> "Turn left"
            Protocol.Maneuver.RIGHT -> "Turn right"
            Protocol.Maneuver.SLIGHT_LEFT -> "Keep left"
            Protocol.Maneuver.SLIGHT_RIGHT -> "Keep right"
            Protocol.Maneuver.SHARP_LEFT -> "Sharp left"
            Protocol.Maneuver.SHARP_RIGHT -> "Sharp right"
            Protocol.Maneuver.UTURN -> "Make a U-turn"
            Protocol.Maneuver.ROUNDABOUT -> "At the roundabout"
            Protocol.Maneuver.RAMP_LEFT -> "Take the ramp on the left"
            Protocol.Maneuver.RAMP_RIGHT -> "Take the ramp on the right"
            Protocol.Maneuver.MERGE_LEFT -> "Merge left"
            Protocol.Maneuver.MERGE_RIGHT -> "Merge right"
            Protocol.Maneuver.ARRIVE -> "Arriving"
            else -> "Continue"
        }
        return if (nav.road.isNotEmpty()) "$turn onto ${nav.road}" else turn
    }

    private fun spokenAlert(type: String, distM: Int): String {
        val what = when (type) {
            "POLICE" -> "Police ahead"
            "CAMERA" -> "Speed camera ahead"
            "HAZARD" -> "Hazard ahead"
            "TRAFFIC" -> "Heavy traffic ahead"
            else -> "Alert ahead"
        }
        return if (distM > 0) "$what, $distM metres" else what
    }

    companion object {
        const val PACKAGE_MAPS = "com.google.android.apps.maps"
        const val PACKAGE_WAZE = "com.waze"
    }
}
