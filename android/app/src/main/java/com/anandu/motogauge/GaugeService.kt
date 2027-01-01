package com.anandu.motogauge

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Foreground service: holds the BLE link to the gauge, feeds it compass /
 * lean / weather, runs built-in (OSRM) navigation from GPS, and speaks
 * alerts. Started from the app (and optionally on boot); stopping it drops
 * the BLE connection.
 */
class GaugeService : Service(), BleLink.Listener, LocationListener {

    private lateinit var prefs: Prefs
    private var sensors: Sensors? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var builtInNav: BuiltInNav? = null
    private var routeGeometry: List<Pair<Double, Double>> = emptyList()
    private var lastRouteSentMs = 0L
    private var routeDest: Pair<Double, Double>? = null
    private var routeStop: Pair<Double, Double>? = null
    private var routePref = OsrmClient.Preference.FASTEST
    private var avoidTolls = false
    private var avoidHighways = false
    private var lastRouteMs = 0L
    private var lastNavSentMs = 0L
    private var lastNavLine = ""
    private var lastWeatherMs = 0L
    private var lastLocation: Location? = null
    private var spokenForStep = ""

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        instance = this
        createChannel()
        startForegroundCompat(buildNotification("Starting…"))
        BleLink.addListener(this)
        sensors = Sensors(this, prefs,
            onCompass = { BleLink.send(Protocol.compass(it)) },
            onLean = { BleLink.send(Protocol.lean(it)) }).also { it.start() }
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale.getDefault()
        }
        requestLocationUpdates()
        connectGauge()
        scheduleWeather()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_SEND -> intent.getStringExtra(EXTRA_LINE)?.let { BleLink.send(it) }
            ACTION_SPEAK -> intent.getStringExtra(EXTRA_LINE)?.let { speak(it) }
            ACTION_START_ROUTE -> {
                routeDest = intent.getDoubleExtra(EXTRA_DEST_LAT, 0.0) to
                    intent.getDoubleExtra(EXTRA_DEST_LON, 0.0)
                routeStop = if (intent.hasExtra(EXTRA_STOP_LAT)) {
                    intent.getDoubleExtra(EXTRA_STOP_LAT, 0.0) to
                        intent.getDoubleExtra(EXTRA_STOP_LON, 0.0)
                } else null
                routePref = if (intent.getStringExtra(EXTRA_PREF) == "shortest")
                    OsrmClient.Preference.SHORTEST else OsrmClient.Preference.FASTEST
                avoidTolls = intent.getBooleanExtra(EXTRA_AVOID_TOLLS, false)
                avoidHighways = intent.getBooleanExtra(EXTRA_AVOID_HIGHWAYS, false)
                navActive = true
                routeSummary = "Routing…"
                computeRoute()
            }
            ACTION_STOP_NAV -> stopNavigation(sendClear = true)
            else -> connectGauge()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        BleLink.removeListener(this)
        sensors?.stop()
        tts?.stop(); tts?.shutdown()
        try {
            (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(this)
        } catch (_: Exception) {}
        BleLink.disconnect()
        if (instance === this) instance = null
        navActive = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun connectGauge() {
        if (prefs.autoConnect || prefs.gaugeAddress != null) {
            BleLink.connect(this, prefs.gaugeAddress)
        }
    }

    // ---- BleLink.Listener -------------------------------------------------
    override fun onState(state: BleLink.State, detail: String) {
        val text = when (state) {
            BleLink.State.CONNECTED -> "Gauge connected"
            BleLink.State.SCANNING -> "Looking for gauge…"
            BleLink.State.CONNECTING -> "Connecting to gauge…"
            BleLink.State.BT_OFF -> "Bluetooth is off"
            BleLink.State.NO_PERMISSION -> "Bluetooth permission missing"
            BleLink.State.DISCONNECTED -> "Gauge disconnected — retrying"
            BleLink.State.IDLE -> "Idle"
        }
        updateNotification(text)
        if (state == BleLink.State.CONNECTED) {
            // Pair first (if a PIN is stored), then mirror all settings.
            if (prefs.gaugePin.isNotEmpty()) BleLink.send(Protocol.pair(prefs.gaugePin))
            BleLink.sendAll(prefs.allSetLines())
            sendTimeAndNight()
            main.removeCallbacks(timeLoop)
            main.postDelayed(timeLoop, 60_000)
            lastLocation?.let { maybeWeather(it, force = true) }
        }
    }


    private val timeLoop = object : Runnable {
        override fun run() {
            if (BleLink.state == BleLink.State.CONNECTED) sendTimeAndNight()
            main.postDelayed(this, 60_000)
        }
    }

    /** Gauge Auto theme needs phone local time; without it firmware
     *  defaults dark, which inverted day/night. Asia/Kuwait phone zone. */
    private fun sendTimeAndNight() {
        val cal = java.util.Calendar.getInstance(
            java.util.TimeZone.getTimeZone("Asia/Kuwait"))
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val m = cal.get(java.util.Calendar.MINUTE)
        BleLink.send(String.format(java.util.Locale.US, "TIME|%02d:%02d", h, m))
        BleLink.send("NIGHT|" + if (isNightNow(prefs)) "1" else "0")
    }

    override fun onStatus(status: Protocol.GaugeStatus) {
        // UI reads BleLink.lastStatus directly; nothing to do here.
    }

    // ---- Location / built-in nav -----------------------------------------
    @SuppressLint("MissingPermission")
    private fun requestLocationUpdates() {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, 2_000L, 5f, this, Looper.getMainLooper())
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER, 5_000L, 10f, this, Looper.getMainLooper())
            }
            lastLocation = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        } catch (_: SecurityException) {
            // Location permission not granted yet; UI prompts for it.
        }
    }

    override fun onLocationChanged(location: Location) {
        lastLocation = location
        currentLatLon = location.latitude to location.longitude
        maybeWeather(location)
        val nav = builtInNav ?: return
        val update = nav.onLocation(location) ?: return
        sendNav(update)
        if (nav.finished) {
            speak("You have arrived")
            stopNavigation(sendClear = false)
        } else if (nav.needsReroute &&
            System.currentTimeMillis() - lastRouteMs > 30_000) {
            routeSummary = "Rerouting…"
            computeRoute()
        }
    }

    @Deprecated("Required on old API levels")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun computeRoute() {
        val dest = routeDest ?: return
        val start = lastLocation?.let { it.latitude to it.longitude }
        if (start == null) {
            routeSummary = "Waiting for GPS fix…"
            main.postDelayed({ if (navActive) computeRoute() }, 5_000)
            return
        }
        lastRouteMs = System.currentTimeMillis()
        io.execute {
            val waypoints = listOfNotNull(start, routeStop, dest)
            val route = OsrmClient.route(waypoints, routePref, avoidTolls, avoidHighways)
            main.post {
                if (!navActive) return@post
                if (route == null) {
                    routeSummary = "Routing failed — check connection"
                    speak("Routing failed")
                    return@post
                }
                builtInNav = BuiltInNav(route)
                lastNavLine = ""
                routeSummary = buildString {
                    append("${(route.distanceM / 1000).round1()} km · ")
                    append("${(route.durationS / 60).roundToInt()} min")
                    if (route.summary.isNotEmpty()) append(" · ${route.summary}")
                    if (route.excludeIgnored)
                        append(" · avoid options ignored by routing server")
                }
                routeGeometry = route.geometry
                BleLink.sendAll(Protocol.routeLines(route.geometry))
                lastRouteSentMs = System.currentTimeMillis()
                lastLocation?.let { loc ->
                    builtInNav?.onLocation(loc)?.let { sendNav(it, true) }
                }
            }
        }
    }

    private fun stopNavigation(sendClear: Boolean) {
        builtInNav = null
        routeGeometry = emptyList()
        navActive = false
        routeSummary = ""
        lastNavLine = ""
        if (sendClear) BleLink.send(Protocol.navClear())
    }

    /** Dedupe + throttle NAV sends; speak turns once when close. */
    fun sendNav(update: Protocol.NavUpdate, forceIn: Boolean = false) {
        var force = forceIn
        val line = update.toLine()
        val now = System.currentTimeMillis()
        // Keepalive: resend route + NAV every 10 s even if unchanged, so
        // gauge stale-clear (30 s) never drops nav/map while stationary,
        // and route geometry recovers after a BLE reconnect.
        if (routeGeometry.isNotEmpty() && now - lastRouteSentMs > 10_000) {
            BleLink.sendAll(Protocol.routeLines(routeGeometry))
            lastRouteSentMs = now
            force = true
        }
        if (!force && line == lastNavLine && now - lastNavSentMs < 10_000) return
        if (!force && now - lastNavSentMs < 1_000 && update.distM > 300) return
        lastNavLine = line
        lastNavSentMs = now
        lastNavUpdate = update
        BleLink.send(line)
        val speakKey = "${update.maneuver}|${update.road}"
        if (update.distM in 1..200 && speakKey != spokenForStep &&
            update.maneuver != Protocol.Maneuver.STRAIGHT) {
            spokenForStep = speakKey
            speak(spokenInstruction(update))
        }
    }

    private fun spokenInstruction(u: Protocol.NavUpdate): String {
        val turn = when (u.maneuver) {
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
        return if (u.road.isNotEmpty()) "$turn onto ${u.road}" else turn
    }

    // ---- Weather ----------------------------------------------------------
    private fun scheduleWeather() {
        main.postDelayed({
            lastLocation?.let { maybeWeather(it) }
            if (instance === this) scheduleWeather()
        }, 15 * 60_000L)
    }

    private fun maybeWeather(loc: Location, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastWeatherMs < 15 * 60_000L) return
        lastWeatherMs = now
        io.execute {
            Weather.fetchLine(loc.latitude, loc.longitude)?.let { BleLink.send(it) }
        }
    }

    // ---- TTS --------------------------------------------------------------
    fun speak(text: String) {
        if (!prefs.spokenAlerts || !ttsReady) return
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "motogauge-${System.nanoTime()}")
    }

    fun calibrateLean() = sensors?.calibrateLeanZero()

    // ---- Notification -----------------------------------------------------
    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "MotoGauge link",
                    NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("MotoGauge")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun startForegroundCompat(notification: Notification) {
        // Android 14 enforces per-type permission checks (location type
        // needs location permission, connectedDevice needs Bluetooth
        // connect). Degrade the type instead of crashing if one is missing.
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startForeground(
                    NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
                return
            } catch (_: Exception) { /* try narrower type below */ }
            try {
                startForeground(
                    NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
                return
            } catch (_: Exception) { /* fall through */ }
        }
        startForeground(NOTIF_ID, notification)
    }

    private fun Double.round1(): String =
        String.format(Locale.US, "%.1f", this)

    companion object {
        private const val CHANNEL_ID = "motogauge_link"
        private const val NOTIF_ID = 41

        const val ACTION_START = "com.anandu.motogauge.START"
        const val ACTION_STOP = "com.anandu.motogauge.STOP"
        const val ACTION_SEND = "com.anandu.motogauge.SEND"
        const val ACTION_SPEAK = "com.anandu.motogauge.SPEAK"
        const val ACTION_START_ROUTE = "com.anandu.motogauge.START_ROUTE"
        const val ACTION_STOP_NAV = "com.anandu.motogauge.STOP_NAV"
        const val EXTRA_LINE = "line"
        const val EXTRA_DEST_LAT = "dest_lat"
        const val EXTRA_DEST_LON = "dest_lon"
        const val EXTRA_STOP_LAT = "stop_lat"
        const val EXTRA_STOP_LON = "stop_lon"
        const val EXTRA_PREF = "pref"
        const val EXTRA_AVOID_TOLLS = "avoid_tolls"
        const val EXTRA_AVOID_HIGHWAYS = "avoid_highways"

        @Volatile var instance: GaugeService? = null
            private set
        @Volatile var navActive = false
            private set
        @Volatile var routeSummary = ""
        @Volatile var currentLatLon: Pair<Double, Double>? = null
            private set
        @Volatile var lastNavUpdate: Protocol.NavUpdate? = null
            private set

        fun start(context: Context) {
            val intent = Intent(context, GaugeService::class.java)
                .setAction(ACTION_START)
            // Background FGS starts can be refused (Android 12+); never let
            // that crash the caller (e.g. the notification listener).
            try {
                context.startForegroundService(intent)
            } catch (_: Exception) { /* user can start it from the app */ }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, GaugeService::class.java).setAction(ACTION_STOP))
        }

        /** Send a line to the gauge, starting the service if needed. */
        /** Scheduled night check in Asia/Kuwait local time. Pure-ish. */
        fun isNightNow(prefs: Prefs): Boolean {
            fun mins(t: String): Int {
                val parts = t.split(":")
                return (parts.getOrNull(0)?.toIntOrNull() ?: 19) * 60 +
                    (parts.getOrNull(1)?.toIntOrNull() ?: 0)
            }
            val cal = java.util.Calendar.getInstance(
                java.util.TimeZone.getTimeZone("Asia/Kuwait"))
            val now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 +
                cal.get(java.util.Calendar.MINUTE)
            val start = mins(prefs.nightStart); val end = mins(prefs.nightEnd)
            return if (start <= end) now >= start && now < end
                   else now >= start || now < end
        }

        fun sendLine(context: Context, line: String) {
            if (instance != null) BleLink.send(line)
            else {
                val intent = Intent(context, GaugeService::class.java)
                    .setAction(ACTION_SEND).putExtra(EXTRA_LINE, line)
                try {
                    context.startForegroundService(intent)
                } catch (_: Exception) { BleLink.send(line) }
            }
        }

        fun speak(context: Context, text: String) {
            val svc = instance
            if (svc != null) svc.speak(text)
            else if (Prefs(context).spokenAlerts) {
                val intent = Intent(context, GaugeService::class.java)
                    .setAction(ACTION_SPEAK).putExtra(EXTRA_LINE, text)
                try {
                    context.startForegroundService(intent)
                } catch (_: Exception) { /* speech is best-effort */ }
            }
        }
    }
}
