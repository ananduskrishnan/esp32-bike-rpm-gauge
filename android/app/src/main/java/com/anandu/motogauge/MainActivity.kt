package com.anandu.motogauge

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.widget.ProgressBar
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

/**
 * MotoGauge companion. Five sections: Home (link + live status + pairing),
 * Navigate (source + built-in routing), Layout (preview + colours),
 * OBD2 (adapter handover), Settings.
 */
class MainActivity : Activity(), BleLink.Listener {

    private lateinit var prefs: Prefs
    private lateinit var scroll: ScrollView
    private var section = "home"
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Live-updated views on the Home section (null elsewhere).
    private var statusText: TextView? = null
    private var gaugeText: TextView? = null

    // OBD2 scan results: address -> (name, rssi)
    private val obdDevices = linkedMapOf<String, Pair<String, Int>>()
    private var obdList: LinearLayout? = null
    private var obdScanning = false

    // OTA state
    private var otaStatus: TextView? = null
    private var otaProgress: ProgressBar? = null
    private var otaRelease: Ota.Release? = null
    private var otaVersionBefore: String? = null
    // Auto-OTA + top status bar state
    private var topStatus: LinearLayout? = null
    private var autoOtaCheckedFor: String? = null
    private var autoOtaBusy = false
    private var pendingVerifyVersion: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG)
        }
        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        root.addView(topBar())
        root.addView(scroll)
        root.addView(tabBar())
        setContentView(root)

        BleLink.addListener(this)
        showSection("home")
        ensurePermissionsAndStart()
        main.post(refreshLoop)
        maybeAutoAppUpdate()
    }

    override fun onDestroy() {
        BleLink.removeListener(this)
        BleLink.stopObdScan(this)
        main.removeCallbacks(refreshLoop)
        super.onDestroy()
    }

    private val refreshLoop = object : Runnable {
        override fun run() {
            if (section == "home") updateHomeStatus()
            main.postDelayed(this, 1_000)
        }
    }

    // ---- Shell ------------------------------------------------------------
    private fun tabBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.SURFACE)
            setPadding(Ui.dp(this@MainActivity, 4), Ui.dp(this@MainActivity, 6),
                Ui.dp(this@MainActivity, 4), Ui.dp(this@MainActivity, 6))
        }
        listOf(
            "home" to "⌂\nHome", "nav" to "➤\nNavigate",
            "layout" to "◉\nLayout", "obd" to "▦\nOBD2",
            "settings" to "⚙\nSettings"
        ).forEach { (key, label) ->
            val b = Button(this).apply {
                text = label; textSize = 13f; isAllCaps = false
                setBackgroundColor(Color.TRANSPARENT)
                setTextColor(if (key == section) Ui.ACCENT else Ui.MUTED)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { showSection(key) }
            }
            b.tag = "tab_$key"
            bar.addView(b)
        }
        return bar
    }


    /** Fixed top status: transport, gauge firmware, OBD, live RPM/gear. */

    /** Automatic APK self-update: manifest check on startup, prompt,
     *  download, Android install confirm. Nothing installs silently. */
    private fun maybeAutoAppUpdate() {
        io.execute {
            try {
                val manifest = Ota.fetchManifest() ?: return@execute
                if (manifest.appVersion.isEmpty() || manifest.appUrl.isEmpty())
                    return@execute
                if (!Ota.isNewer(manifest.appVersion,
                        AppUpdate.currentVersion(this))) return@execute
                main.post {
                    AlertDialog.Builder(this)
                        .setTitle("MotoGauge app ${manifest.appVersion} available")
                        .setMessage("You have v" +
                            AppUpdate.currentVersion(this) +
                            ". Download and install the update now?")
                        .setPositiveButton("Download") { _, _ ->
                            downloadAndInstallApp(manifest.appUrl,
                                manifest.appVersion)
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (_: Exception) { /* offline: stay quiet */ }
        }
    }

    private fun downloadAndInstallApp(url: String, label: String) {
        if (AppUpdate.needsInstallPermission(this)) {
            toast("Allow installs from MotoGauge, then tap update again")
            startActivity(AppUpdate.installPermissionIntent(this)); return
        }
        toast("Downloading app update $label…")
        io.execute {
            try {
                val apk = AppUpdate.download(this, url) { pct ->
                    main.post { otaStatus?.text =
                        "Downloading app update… $pct%" } }
                main.post {
                    toast("Downloaded. Confirm install on screen.")
                    AppUpdate.promptInstall(this, apk)
                }
            } catch (e: Exception) {
                main.post { toast("App update failed: " + e.message) }
            }
        }
    }

    private fun topBar(): LinearLayout {
        val head = Ui.gradientHeader(this)
        val title = TextView(this).apply {
            text = "MotoGauge"; textSize = 20f; setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
        head.addView(title)
        topStatus = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        head.addView(topStatus)
        refreshTopBar()
        return head
    }

    private fun refreshTopBar() {
        val bar = topStatus ?: return
        bar.removeAllViews()
        val bt = BleLink.state == BleLink.State.CONNECTED
        bar.addView(Ui.pill(this,
            if (bt) "Bluetooth connected" else "Bluetooth off", bt))
        bar.addView(Ui.pill(this, "WiFi: OTA only", false))
        BleLink.lastFwVersion?.let {
            bar.addView(Ui.pill(this, "Gauge $it", true))
        }
        BleLink.lastStatus?.let { st ->
            bar.addView(Ui.pill(this,
                "RPM ${st.rpm ?: "--"} · ${st.gear}", st.obdConnected))
        }
    }

    /**
     * Automatic firmware OTA: on gauge connect, ask its version over BLE,
     * check the Drive manifest, download a newer bin by itself, prompt
     * parked confirm, send OTA, verify version after reboot reconnect.
     */
    private fun maybeAutoOta() {
        if (autoOtaBusy || BleLink.state != BleLink.State.CONNECTED) return
        GaugeService.sendLine(this, "OTA|VERSION")
        main.postDelayed({
            val current = BleLink.lastFwVersion
            if (current != null && current == autoOtaCheckedFor) return@postDelayed
            if (autoOtaBusy) return@postDelayed
            autoOtaBusy = true
            io.execute {
                try {
                    val manifest = Ota.fetchManifest()
                    if (manifest == null) return@execute
                    autoOtaCheckedFor = current
                    // Post-reboot verification of a just-sent update.
                    pendingVerifyVersion?.let { expected ->
                        if (current != null &&
                            AppUpdate.compareVersions(current, expected) >= 0) {
                            pendingVerifyVersion = null
                            main.post { toast("Gauge updated to $current ✓") }
                        }
                    }
                    if (!Ota.isNewer(manifest.fwVersion, current)) return@execute
                    val bytes = Ota.download(manifest.fwUrl) { pct ->
                        main.post { otaProgress?.progress = pct
                            otaStatus?.text =
                                "Downloading firmware ${manifest.fwVersion}… $pct%" }
                    }
                    if (manifest.fwSize > 0 && bytes.size.toLong() != manifest.fwSize)
                        throw Exception("firmware size mismatch")
                    if (manifest.fwSha256.isNotEmpty() &&
                        !Ota.sha256(bytes).equals(manifest.fwSha256, true))
                        throw Exception("firmware hash mismatch, not sending")
                    main.post {
                        AlertDialog.Builder(this)
                            .setTitle("Firmware ${manifest.fwVersion} ready")
                            .setMessage("Gauge is on ${current ?: "unknown"}. " +
                                "Update downloaded and verified. " +
                                "Park the bike, keep gauge powered, " +
                                "then tap Update. Gauge reboots; bad " +
                                "firmware rolls back automatically.")
                            .setPositiveButton("Update now") { _, _ ->
                                pendingVerifyVersion = manifest.fwVersion
                                io.execute {
                                    try { runOta(bytes, manifest.fwVersion) }
                                    catch (e: Exception) {
                                        main.post { toast(
                                            "OTA failed: " + e.message) }
                                    } finally { autoOtaBusy = false }
                                }
                            }
                            .setNegativeButton("Later") { _, _ ->
                                autoOtaBusy = false
                            }
                            .setOnCancelListener { autoOtaBusy = false }
                            .show()
                    }
                    return@execute
                } catch (e: Exception) {
                    main.post { otaStatus?.text =
                        "Auto update check failed: " + e.message }
                } finally {
                    // Dialog path clears the flag; other paths clear here
                    // only when no dialog is waiting (checked via status).
                    if (pendingVerifyVersion == null) autoOtaBusy = false
                }
            }
        }, 1200)
    }

    private fun showSection(name: String) {
        if (section == "obd" && name != "obd") stopObdScan()
        section = name
        statusText = null; gaugeText = null; obdList = null
        val content = when (name) {
            "nav" -> navSection()
            "layout" -> layoutSection()
            "obd" -> obdSection()
            "settings" -> settingsSection()
            else -> homeSection()
        }
        scroll.removeAllViews()
        scroll.addView(content)
        scroll.scrollTo(0, 0)
        // Recolour tabs.
        val root = scroll.parent as ViewGroup
        val bar = root.getChildAt(2) as ViewGroup
        for (i in 0 until bar.childCount) {
            val b = bar.getChildAt(i) as Button
            b.setTextColor(
                if (b.tag == "tab_$name") Ui.ACCENT else Ui.MUTED)
        }
    }

    // ---- Home -------------------------------------------------------------
    private fun homeSection(): LinearLayout {
        val col = Ui.column(this)
        col.addView(Ui.title(this, "MotoGauge"))
        col.addView(Ui.body(this, "ESP32 bike gauge companion", muted = true))

        val card = Ui.card(this)
        statusText = Ui.body(this, "")
        gaugeText = Ui.body(this, "", muted = true)
        card.addView(statusText)
        card.addView(gaugeText)
        col.addView(card)
        updateHomeStatus()

        col.addView(Ui.heading(this, "PAIRING"))
        col.addView(Ui.body(this,
            prefs.gaugeAddress?.let { "Paired gauge: $it" }
                ?: "No gauge paired yet. Scan the QR code on the gauge, " +
                    "or just connect — the app will find it by its BLE service.",
            muted = true))
        col.addView(Ui.button(this, "Scan pairing QR code", primary = true) {
            if (hasPermission(Manifest.permission.CAMERA)) launchQr()
            else requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        })
        col.addView(Ui.button(this, "Enter PIN") { showPinDialog() })
        col.addView(Ui.button(this,
            if (GaugeService.instance != null) "Restart link service"
            else "Connect to gauge") { ensurePermissionsAndStart() })
        col.addView(Ui.button(this, "Disconnect") {
            GaugeService.stop(this)
            main.postDelayed({ updateHomeStatus() }, 500)
        })
        if (prefs.gaugeAddress != null) {
            col.addView(Ui.button(this, "Forget paired gauge") {
                prefs.gaugeAddress = null; prefs.gaugePin = ""
                toast("Gauge forgotten")
                showSection("home")
            })
        }

        col.addView(Ui.heading(this, "TEST"))
        col.addView(Ui.body(this,
            "Send sample lines to check the gauge display.", muted = true))
        col.addView(Ui.button(this, "Test: turn left 250 m") {
            GaugeService.sendLine(this, Protocol.NavUpdate(
                Protocol.Maneuver.LEFT, 250, "Test Road", 12, 5200,
                Protocol.Maneuver.RIGHT, 900, -1).toLine())
        })
        col.addView(Ui.button(this, "Test: police alert 800 m") {
            GaugeService.sendLine(this, Protocol.alert("POLICE", 800))
        })
        col.addView(Ui.button(this, "Clear navigation") {
            GaugeService.sendLine(this, Protocol.navClear())
        })
        return col
    }

    private fun updateHomeStatus() {
        val st = statusText ?: return
        val stateLabel = when (BleLink.state) {
            BleLink.State.CONNECTED ->
                "● Bluetooth connected to gauge (WiFi only during OTA)"
            BleLink.State.SCANNING -> "◌ Looking for gauge…"
            BleLink.State.CONNECTING -> "◌ Connecting…"
            BleLink.State.BT_OFF -> "✕ Bluetooth is off"
            BleLink.State.NO_PERMISSION -> "✕ Bluetooth permission missing"
            BleLink.State.DISCONNECTED -> "✕ Disconnected — will retry"
            BleLink.State.IDLE ->
                if (GaugeService.instance != null) "◌ Link service running"
                else "○ Not connected"
        }
        st.text = stateLabel
        st.setTextColor(
            if (BleLink.state == BleLink.State.CONNECTED) Ui.ACCENT2 else Ui.TEXT)
        val s = BleLink.lastStatus
        gaugeText?.text = if (s == null) {
            "No status from gauge yet."
        } else {
            buildString {
                append("RPM ${s.rpm ?: "--"} · Gear ${s.gear}\n")
                append("Coolant ${s.coolantC?.toInt() ?: "--"}°C · " +
                    "Engine ${s.engineC?.toInt() ?: "--"}°C · " +
                    "${s.volt?.let { String.format("%.1f", it) } ?: "--"} V\n")
                append(if (s.obdConnected) "OBD2 adapter connected"
                       else "OBD2 adapter not connected")
            }
        }
    }

    override fun onState(state: BleLink.State, detail: String) {
        refreshTopBar()
        if (section == "home") updateHomeStatus()
        if (state == BleLink.State.CONNECTED) maybeAutoOta()
    }

    override fun onLine(line: String) {
        refreshTopBar()
        if (line.startsWith("OTA|VER|")) {
            val v = line.removePrefix("OTA|VER|").trim()
            pendingVerifyVersion?.let { expected ->
                if (AppUpdate.compareVersions(v, expected) >= 0) {
                    pendingVerifyVersion = null
                    toast("Gauge updated to $v ✓")
                    otaStatus?.text = "Updated and verified: gauge on $v."
                }
            }
        }
    }

    override fun onStatus(status: Protocol.GaugeStatus) {
        refreshTopBar()
        if (section == "home") updateHomeStatus()
    }

    private fun launchQr() {
        // Camera-app photo, decoded with ZXing core (no embedded scanner lib).
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_QR_PHOTO)
        } catch (_: Exception) { toast("No camera app found; use PIN entry") }
    }

    private fun handleQrText(contents: String?) {
        if (contents.isNullOrEmpty()) { toast("QR code not read — try again closer"); return }
        val pairing = QrPairing.parse(contents)
        if (pairing == null) toast("That QR code is not a MotoGauge pairing code")
        else {
            prefs.gaugeAddress = pairing.address
            if (pairing.pin.isNotEmpty()) prefs.gaugePin = pairing.pin
            toast("Paired gauge " + pairing.address)
            ensurePermissionsAndStart()
            if (pairing.pin.isEmpty()) showPinDialog()
            showSection("home")
        }
    }

    private fun decodeQrBitmap(bmp: android.graphics.Bitmap): String? {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
        return try {
            MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(
                RGBLuminanceSource(w, h, px)))).text
        } catch (_: Exception) { null }
    }

    private fun showPinDialog() {
        val input = EditText(this).apply {
            hint = "PIN shown on gauge"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(prefs.gaugePin)
        }
        AlertDialog.Builder(this)
            .setTitle("Gauge PIN")
            .setView(input)
            .setPositiveButton("Pair") { _, _ ->
                val pin = input.text.toString().trim()
                prefs.gaugePin = pin
                if (pin.isNotEmpty()) {
                    GaugeService.sendLine(this, Protocol.pair(pin))
                    toast("PIN sent to gauge")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- Navigate ---------------------------------------------------------
    private fun navSection(): LinearLayout {
        val col = Ui.column(this)
        col.addView(Ui.title(this, "Navigate"))

        col.addView(Ui.heading(this, "NAV SOURCE"))
        col.addView(Ui.radioGroup(this,
            listOf("builtin" to "Built-in", "maps" to "Google Maps",
                "waze" to "Waze"),
            prefs.navSource) { v ->
            prefs.navSource = v
            toast("Nav source: $v")
            showSection("nav")
        })
        col.addView(Ui.body(this, when (prefs.navSource) {
            "maps" -> "Start navigation in Google Maps; instructions and " +
                "alerts are read from its notifications."
            "waze" -> "Start navigation in Waze; instructions and alerts " +
                "are read from its notifications."
            else -> "Routing runs in this app (OSRM). No other nav app needed."
        }, muted = true))

        if (prefs.navSource != "builtin") {
            val granted = isNotificationListenerEnabled()
            val declared = hasNotificationListenerDeclared()
            val appName = if (prefs.navSource == "maps") "Maps" else "Waze"
            col.addView(Ui.body(this, when {
                granted -> "\u2713 Notification access granted."
                !declared -> "\u2715 Not available in this build: Google Play " +
                    "Protect blocks sideloaded apps that declare a " +
                    "notification listener, so this APK leaves it out and " +
                    "installs normally. Use Built-in navigation, or install " +
                    "the optional listener variant via ADB (see README) to " +
                    "read $appName notifications."
                else -> "\u2715 Notification access not granted \u2014 the app " +
                    "cannot read $appName instructions without it."
            }))
            if (!granted && declared) {
                col.addView(Ui.button(this, "Grant notification access",
                    primary = true) {
                    startActivity(Intent(
                        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                })
            }
        }

        col.addView(Ui.heading(this, "GAUGE NAV STYLE"))
        col.addView(Ui.radioGroup(this,
            listOf("map" to "Map", "arrow" to "Arrow", "auto" to "Auto"),
            prefs.navStyle) { v ->
            prefs.navStyle = v
            applySetting("navstyle", v)
        })
        col.addView(Ui.body(this,
            "Map = simplified route line, Arrow = big turn arrow, " +
                "Auto = map far away, arrow when the turn is near.",
            muted = true))

        if (prefs.navSource == "builtin") {
            col.addView(Ui.heading(this, "BUILT-IN ROUTE"))
            if (GaugeService.navActive) {
                col.addView(Ui.body(this,
                    GaugeService.routeSummary.ifEmpty { "Navigating…" }))
                col.addView(Ui.button(this, "Stop navigation") {
                    startService(Intent(this, GaugeService::class.java)
                        .setAction(GaugeService.ACTION_STOP_NAV))
                    main.postDelayed({ showSection("nav") }, 300)
                })
            }
            val dest = Ui.input(this, "Destination (place name or lat,lon)")
            val stop = Ui.input(this, "Add a stop (optional)")
            col.addView(dest)
            val results = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL }
            col.addView(results)
            val map = MapView(this)
            map.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 320))
            GaugeService.currentLatLon?.let {
                map.myLat = it.first; map.myLon = it.second
                map.centerOn(it.first, it.second)
            }
            map.onTapDest = { la, lo ->
                dest.setText(String.format(java.util.Locale.US, "%.5f,%.5f", la, lo))
                toast("Destination set from map")
            }
            col.addView(map)
            col.addView(Ui.body(this,
                "Tap map to set destination, drag to pan. " +
                "Search shows place suggestions as you type.", muted = true))
            var searchSeq = 0
            dest.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(t: Editable?) {
                    val q = t?.toString()?.trim() ?: ""
                    if (q.length < 3 || OsrmClient.parseLatLon(q) != null) {
                        results.removeAllViews(); return
                    }
                    val seq = ++searchSeq
                    main.postDelayed({
                        if (seq != searchSeq) return@postDelayed
                        io.execute {
                            val places = OsrmClient.searchPlaces(q)
                            main.post {
                                if (seq != searchSeq) return@post
                                results.removeAllViews()
                                places.forEach { place ->
                                    results.addView(Ui.button(this@MainActivity, place.name) {
                                        dest.setText(String.format(
                                            java.util.Locale.US, "%.5f,%.5f",
                                            place.lat, place.lon))
                                        map.destLat = place.lat
                                        map.destLon = place.lon
                                        map.centerOn(place.lat, place.lon)
                                        results.removeAllViews()
                                    })
                                }
                            }
                        }
                    }, 600)
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
            val routeCard = Ui.body(this, "Route: search or tap map, " +
                "preview, then Start navigation sends it to the gauge.",
                muted = true)
            col.addView(routeCard)
            col.addView(Ui.button(this, "Preview route on map") {
                val start = GaugeService.currentLatLon
                if (start == null) { toast("Waiting for GPS fix"); return@button }
                val q = dest.text.toString().trim()
                if (q.isEmpty()) { toast("Enter or tap a destination"); return@button }
                toast("Finding route…")
                io.execute {
                    val place = OsrmClient.searchPlace(q)
                    val route = place?.let {
                        OsrmClient.route(listOf(start, it.lat to it.lon),
                            OsrmClient.Preference.FASTEST, false, false) }
                    main.post {
                        if (place == null || route == null) {
                            toast("Route preview failed"); return@post
                        }
                        map.destLat = place.lat; map.destLon = place.lon
                        map.myLat = start.first; map.myLon = start.second
                        map.route = route.geometry; map.fitRoute()
                        routeCard.text = String.format(java.util.Locale.US,
                            "Route: %.1f km · %d min to %s. " +
                            "Tap Start navigation to send to gauge.",
                            route.distanceM / 1000,
                            (route.durationS / 60).toInt(), place.name)
                    }
                }
            })
            col.addView(stop)
            var preference = "fastest"
            col.addView(Ui.radioGroup(this,
                listOf("fastest" to "Fastest", "shortest" to "Shortest"),
                preference) { preference = it })
            var avoidTolls = false
            var avoidHighways = false
            col.addView(Ui.check(this, "Avoid tolls", false) { avoidTolls = it })
            col.addView(Ui.check(this, "Avoid highways", false) {
                avoidHighways = it
            })
            col.addView(Ui.button(this, "Start navigation", primary = true) {
                val destText = dest.text.toString().trim()
                val stopText = stop.text.toString().trim()
                if (destText.isEmpty()) { toast("Enter a destination"); return@button }
                toast("Finding destination…")
                io.execute {
                    val destPlace = OsrmClient.searchPlace(destText)
                    val stopPlace = if (stopText.isEmpty()) null
                        else OsrmClient.searchPlace(stopText)
                    main.post {
                        if (destPlace == null) {
                            toast("Destination not found")
                            return@post
                        }
                        if (stopText.isNotEmpty() && stopPlace == null) {
                            toast("Stop not found — routing without it")
                        }
                        ensurePermissionsAndStart()
                        val intent = Intent(this, GaugeService::class.java)
                            .setAction(GaugeService.ACTION_START_ROUTE)
                            .putExtra(GaugeService.EXTRA_DEST_LAT, destPlace.lat)
                            .putExtra(GaugeService.EXTRA_DEST_LON, destPlace.lon)
                            .putExtra(GaugeService.EXTRA_PREF, preference)
                            .putExtra(GaugeService.EXTRA_AVOID_TOLLS, avoidTolls)
                            .putExtra(GaugeService.EXTRA_AVOID_HIGHWAYS,
                                avoidHighways)
                        if (stopPlace != null) {
                            intent.putExtra(GaugeService.EXTRA_STOP_LAT, stopPlace.lat)
                            intent.putExtra(GaugeService.EXTRA_STOP_LON, stopPlace.lon)
                        }
                        startForegroundService(intent)
                        toast("Routing to ${destPlace.name}")
                        main.postDelayed({ showSection("nav") }, 1500)
                    }
                }
            })
            col.addView(Ui.body(this,
                "Places are searched with OpenStreetMap (Nominatim); " +
                    "routes come from the public OSRM server.",
                muted = true))
        }
        return col
    }

    private fun hasNotificationListenerDeclared(): Boolean = try {
        packageManager.getServiceInfo(
            ComponentName(this, NavNotificationListener::class.java), 0)
        true
    } catch (e: Exception) { false }

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(
            contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, NavNotificationListener::class.java)
        return flat.split(':').any {
            ComponentName.unflattenFromString(it) == me
        }
    }

    // ---- Layout -----------------------------------------------------------
    private fun layoutSection(): LinearLayout {
        val col = Ui.column(this)
        col.addView(Ui.title(this, "Layout"))

        val preview = GaugePreviewView(this)
        fun refreshPreview() {
            preview.arcColor = parseColorOr(prefs.arcColor, Ui.TEXT)
            preview.arrowColor = parseColorOr(prefs.arrowColor, Ui.ACCENT)
            preview.showCompass = prefs.showCompass
            preview.showLean = prefs.showLean
            preview.bottomLeft = prefs.bottomLeft
            preview.bottomRight = prefs.bottomRight
            preview.shiftRpm = prefs.shiftRpm
            preview.dayTheme = prefs.theme == "day" || (prefs.theme == "auto" && !GaugeService.isNightNow(prefs))
            preview.invalidate()
        }
        refreshPreview()
        col.addView(Ui.centered(this, preview, 280))
        col.addView(Ui.body(this, "Preview with sample values.", muted = true)
            .apply { gravity = Gravity.CENTER_HORIZONTAL })

        col.addView(Ui.check(this, "Show navigation in preview",
            preview.showNav) { preview.showNav = it; preview.invalidate() })
        col.addView(Ui.check(this, "Compass on gauge", prefs.showCompass) {
            prefs.showCompass = it
            applySetting("compass", if (it) "1" else "0"); refreshPreview()
        })
        col.addView(Ui.check(this, "Lean angle on gauge", prefs.showLean) {
            prefs.showLean = it
            applySetting("lean", if (it) "1" else "0"); refreshPreview()
        })
        col.addView(Ui.button(this, "Calibrate lean zero (bike upright)") {
            val svc = GaugeService.instance
            if (svc != null) { svc.calibrateLean(); toast("Lean zero set") }
            else toast("Connect to the gauge first")
        })

        col.addView(Ui.heading(this, "BOTTOM LEFT / RIGHT"))
        val fields = listOf("temp" to "Temp", "battery" to "Battery",
            "volt" to "Volt", "clock" to "Clock", "off" to "Off")
        col.addView(Ui.body(this, "Left", muted = true))
        col.addView(Ui.radioGroup(this, fields, prefs.bottomLeft) {
            prefs.bottomLeft = it; applySetting("bottomleft", it); refreshPreview()
        })
        col.addView(Ui.body(this, "Right", muted = true))
        col.addView(Ui.radioGroup(this, fields, prefs.bottomRight) {
            prefs.bottomRight = it; applySetting("bottomright", it); refreshPreview()
        })

        col.addView(Ui.heading(this, "COLOURS"))
        col.addView(Ui.body(this, "Nav arrow", muted = true))
        col.addView(swatchRow(prefs.arrowColor) { hex ->
            prefs.arrowColor = hex; applySetting("arrowcolor", hex); refreshPreview()
        })
        col.addView(Ui.body(this, "RPM arc", muted = true))
        col.addView(swatchRow(prefs.arcColor) { hex ->
            prefs.arcColor = hex; applySetting("arccolor", hex); refreshPreview()
        })
        col.addView(Ui.body(this, "Arrow hue", muted = true))
        col.addView(Ui.seek(this, 0, 360, 45) { hue ->
            val hex = hueHex(hue); prefs.arrowColor = hex
            applySetting("arrowcolor", hex); refreshPreview() })
        col.addView(Ui.body(this, "Arc hue", muted = true))
        col.addView(Ui.seek(this, 0, 360, 190) { hue ->
            val hex = hueHex(hue); prefs.arcColor = hex
            applySetting("arccolor", hex); refreshPreview() })
        val hexInput = Ui.input(this, "Advanced: custom hex RRGGBB (arrow)")
        col.addView(hexInput)
        col.addView(Ui.button(this, "Apply custom arrow colour") {
            val hex = hexInput.text.toString().trim().removePrefix("#").uppercase()
            if (hex.matches(Regex("[0-9A-F]{6}"))) {
                prefs.arrowColor = hex
                applySetting("arrowcolor", hex); refreshPreview()
                toast("Arrow colour #$hex")
            } else toast("Enter 6 hex digits, e.g. FF8800")
        })
        return col
    }

    private fun swatchRow(selected: String, onPick: (String) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(this@MainActivity, 4), 0, Ui.dp(this@MainActivity, 8))
        }
        listOf("FFC400", "FFEA00", "35D0BA", "4FC3F7", "FF5252",
            "FF8800", "B388FF", "F2F4F5").chunked(4).forEach { rowHex ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            rowHex.forEach { hex ->
                val swatch = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#$hex"))
                        if (hex == selected) setStroke(
                            Ui.dp(this@MainActivity, 3), Ui.TEXT)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        0, Ui.dp(this@MainActivity, 40), 1f
                    ).apply {
                        rightMargin = Ui.dp(this@MainActivity, 8)
                        bottomMargin = Ui.dp(this@MainActivity, 8)
                    }
                    setOnClickListener { onPick(hex); showSection("layout") }
                }
                row.addView(swatch)
            }
            box.addView(row)
        }
        return box
    }

    private fun hueHex(hue: Int): String {
        val c = Color.HSVToColor(floatArrayOf(hue.toFloat(), 1f, 1f))
        return String.format("%06X", c and 0xFFFFFF)
    }
    private fun parseColorOr(hex: String, fallback: Int): Int = try {
        Color.parseColor("#$hex")
    } catch (_: Exception) { fallback }

    // ---- OBD2 -------------------------------------------------------------
    private fun obdSection(): LinearLayout {
        val col = Ui.column(this)
        col.addView(Ui.title(this, "OBD2 adapter"))
        col.addView(Ui.body(this,
            "Pick your ELM327 BLE adapter here; its address is handed to " +
                "the gauge, which connects to it directly.", muted = true))
        col.addView(Ui.body(this,
            prefs.obdAddress?.let {
                "Selected: ${prefs.obdName.ifEmpty { "adapter" }} ($it)"
            } ?: "No adapter selected."))
        if (prefs.obdAddress != null) {
            col.addView(Ui.button(this, "Forget adapter") {
                prefs.obdAddress = null; prefs.obdName = ""
                applySetting("obdaddr", "")
                toast("Adapter forgotten")
                showSection("obd")
            })
        }
        col.addView(Ui.button(this,
            if (obdScanning) "Stop scan" else "Scan for adapters",
            primary = !obdScanning) {
            if (obdScanning) stopObdScan() else startObdScan()
            showSection("obd")
        })
        obdList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        col.addView(obdList)
        renderObdList()
        return col
    }

    private fun startObdScan() {
        if (!ensureBlePermissions()) return
        obdDevices.clear()
        obdScanning = true
        BleLink.startObdScan(this,
            onDevice = { name, address, rssi ->
                val prev = obdDevices[address]
                if (prev == null || rssi > prev.second) {
                    obdDevices[address] = name to rssi
                    if (section == "obd") renderObdList()
                }
            },
            onError = { msg -> toast(msg); obdScanning = false }
        )
        main.postDelayed({ if (obdScanning) { stopObdScan()
            if (section == "obd") showSection("obd") } }, 20_000)
    }

    private fun stopObdScan() {
        obdScanning = false
        BleLink.stopObdScan(this)
    }

    private fun renderObdList() {
        val list = obdList ?: return
        list.removeAllViews()
        if (obdDevices.isEmpty()) {
            list.addView(Ui.body(this,
                if (obdScanning) "Scanning… plug the adapter into the car " +
                    "and switch ignition on."
                else "No devices yet. Tap Scan.", muted = true))
            return
        }
        // Likely ELM327 adapters first, then strongest signal.
        val sorted = obdDevices.entries.sortedWith(
            compareByDescending<Map.Entry<String, Pair<String, Int>>> {
                isLikelyObd(it.value.first)
            }.thenByDescending { it.value.second })
        for ((address, nameRssi) in sorted) {
            val (name, rssi) = nameRssi
            val label = buildString {
                if (isLikelyObd(name)) append("★ ")
                append("$name\n$address · $rssi dBm")
                if (address == prefs.obdAddress) append(" · selected")
            }
            list.addView(Ui.button(this, label,
                primary = address == prefs.obdAddress) {
                prefs.obdAddress = address; prefs.obdName = name
                applySetting("obdaddr", address)
                toast("Adapter handed to gauge: $name")
                stopObdScan()
                showSection("obd")
            })
        }
    }

    private fun isLikelyObd(name: String): Boolean {
        val n = name.uppercase()
        return listOf("OBD", "ELM", "V-LINK", "VLINK", "VGATE", "ICAR",
            "KONNWEI", "CARISTA", "LELINK").any { it in n }
    }

    // ---- Settings ---------------------------------------------------------
    private fun settingsSection(): LinearLayout {
        val col = Ui.column(this)
        col.addView(Ui.title(this, "Settings"))

        col.addView(Ui.heading(this, "RPM INPUT"))
        col.addView(Ui.radioGroup(this,
            listOf("obd2" to "OBD2", "pulse" to "Ignition pulse"),
            prefs.inputMode) {
            prefs.inputMode = it; applySetting("mode", it)
        })

        col.addView(Ui.heading(this, "SHIFT LIGHT"))
        val shiftLabel = Ui.body(this, "Shift RPM: ${prefs.shiftRpm}")
        col.addView(shiftLabel)
        col.addView(Ui.seek(this, 3000, 10000, prefs.shiftRpm) {
            prefs.shiftRpm = it; shiftLabel.text = "Shift RPM: $it"
            applySetting("shift", it.toString())
        })

        col.addView(Ui.heading(this, "IGNITION PULSE"))
        val ppr = Ui.input(this, "Pulses per revolution",
            Prefs.trimFloat(prefs.pulsesPerRev), decimal = true)
        col.addView(ppr)
        col.addView(Ui.button(this, "Apply pulses/rev") {
            val v = ppr.text.toString().toFloatOrNull()
            if (v != null && v > 0) {
                prefs.pulsesPerRev = v
                applySetting("ppr", Prefs.trimFloat(v))
                toast("Pulses/rev: ${Prefs.trimFloat(v)}")
            } else toast("Enter a number above 0")
        })

        col.addView(Ui.heading(this, "DISPLAY"))
        val brightLabel = Ui.body(this, "Brightness: ${prefs.brightness}%")
        col.addView(brightLabel)
        col.addView(Ui.seek(this, 10, 100, prefs.brightness) {
            prefs.brightness = it; brightLabel.text = "Brightness: $it%"
            applySetting("bright", it.toString())
        })
        col.addView(Ui.body(this, "Theme", muted = true))
        col.addView(Ui.radioGroup(this,
            listOf("auto" to "Auto", "day" to "Day", "night" to "Night", "glass" to "Glass"),
            prefs.theme) {
            prefs.theme = it; applySetting("theme", it)
        })
        col.addView(Ui.body(this,
            "Auto switches by the schedule below (gauge clock).",
            muted = true))
        val nightStart = Ui.input(this, "Night starts (HH:MM)", prefs.nightStart)
        val nightEnd = Ui.input(this, "Night ends (HH:MM)", prefs.nightEnd)
        col.addView(nightStart)
        col.addView(nightEnd)
        col.addView(Ui.button(this, "Apply schedule") {
            val re = Regex("""([01]\d|2[0-3]):[0-5]\d""")
            val s = nightStart.text.toString().trim()
            val e = nightEnd.text.toString().trim()
            if (re.matches(s) && re.matches(e)) {
                prefs.nightStart = s; prefs.nightEnd = e
                applySetting("nightstart", s); applySetting("nightend", e)
                toast("Night $s – $e")
            } else toast("Use HH:MM, e.g. 19:00")
        })

        col.addView(Ui.heading(this, "TRIP"))
        col.addView(Ui.button(this, "Reset trip on gauge") {
            GaugeService.sendLine(this, Protocol.set("trip", "reset"))
            toast("Trip reset sent")
        })

        col.addView(Ui.heading(this, "FIRMWARE UPDATE (OTA)"))
        otaStatus = Ui.body(this,
            "Automatic: on connect the app checks for new firmware, " +
            "downloads it, and asks you to confirm while parked. " +
            "Gauge: " + (BleLink.lastFwVersion ?: "connect to see version") +
            ". Bad firmware rolls back automatically.",
            muted = true)
        col.addView(otaStatus)
        otaProgress = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
        }
        col.addView(otaProgress)
        col.addView(Ui.button(this, "Check for firmware update now") {
            otaStatus?.text = "Checking update manifest…"; maybeAutoOta()
            io.execute {
                try {
                    GaugeService.sendLine(this, Protocol.set("transport", "wifi"))
                    Thread.sleep(1500)
                    otaVersionBefore = Ota.queryVersion()
                    val rel = Ota.checkLatestRelease()
                    otaRelease = rel
                    main.post {
                        otaStatus?.text = when {
                            rel == null -> "No firmware .bin in latest GitHub release. " +
                                "Gauge version: " + (otaVersionBefore ?: "unknown (join MotoGauge WiFi)")
                            else -> "Gauge: " + (otaVersionBefore ?: "unknown") +
                                " · Latest: " + rel.tag + " (" + rel.binName +
                                ", " + (rel.size / 1024) + " KB). Tap Download and update."
                        }
                    }
                } catch (e: Exception) {
                    main.post { otaStatus?.text = "Check failed: " + e.message }
                }
            }
        })
        col.addView(Ui.button(this, "Download and update from GitHub", primary = true) {
            val rel = otaRelease
            if (rel == null) { toast("Check GitHub first"); return@button }
            io.execute {
                try {
                    val bytes = Ota.download(rel.binUrl) { pct ->
                        main.post { otaProgress?.progress = pct
                            otaStatus?.text = "Downloading… $pct%" } }
                    runOta(bytes, rel.tag)
                } catch (e: Exception) {
                    main.post { otaStatus?.text = "OTA failed: " + e.message +
                        " Old firmware kept." }
                }
            }
        })
        col.addView(Ui.button(this, "Pick firmware .bin file") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_BIN)
        })

        col.addView(Ui.heading(this, "APP UPDATE"))
        val appStatus = Ui.body(this, "MotoGauge app v" +
            AppUpdate.currentVersion(this) +
            ". Update downloads the APK and Android asks you to confirm " +
            "install. Nothing installs silently.", muted = true)
        col.addView(appStatus)
        fun downloadAndInstall(url: String, label: String) {
            if (AppUpdate.needsInstallPermission(this)) {
                toast("Allow installs from MotoGauge, then tap again")
                startActivity(AppUpdate.installPermissionIntent(this)); return
            }
            appStatus.text = "Downloading $label…"
            io.execute {
                try {
                    val apk = AppUpdate.download(this, url) { pct ->
                        main.post { appStatus.text = "Downloading… $pct%" } }
                    main.post {
                        appStatus.text = "Downloaded. Confirm install on screen."
                        AppUpdate.promptInstall(this, apk)
                    }
                } catch (e: Exception) {
                    main.post { appStatus.text = "App update failed: " + e.message }
                }
            }
        }
        col.addView(Ui.button(this, "Check for app update") {
            appStatus.text = "Checking GitHub release…"
            io.execute {
                try {
                    val rel = AppUpdate.checkLatestRelease()
                    main.post {
                        when {
                            rel == null -> appStatus.text =
                                "No APK in latest GitHub release yet. " +
                                "Use Drive download below."
                            AppUpdate.compareVersions(rel.tag,
                                AppUpdate.currentVersion(this)) > 0 -> {
                                appStatus.text = "Update " + rel.tag +
                                    " available (" + (rel.size / 1024) + " KB)."
                                downloadAndInstall(rel.apkUrl, rel.tag)
                            }
                            else -> appStatus.text = "App is up to date (" +
                                AppUpdate.currentVersion(this) + ")."
                        }
                    }
                } catch (e: Exception) {
                    main.post { appStatus.text = "Check failed: " + e.message +
                        " Use Drive download below." }
                }
            }
        })
        col.addView(Ui.button(this, "Download latest app from Drive") {
            downloadAndInstall(AppUpdate.DRIVE_APK_URL, "Drive APK")
        })

        col.addView(Ui.heading(this, "PHONE"))
        col.addView(Ui.check(this, "Auto-connect to gauge",
            prefs.autoConnect) { prefs.autoConnect = it })
        col.addView(Ui.check(this, "Start link service on boot",
            prefs.startOnBoot) { prefs.startOnBoot = it })
        col.addView(Ui.check(this, "Spoken alerts and turns",
            prefs.spokenAlerts) { prefs.spokenAlerts = it })
        col.addView(Ui.check(this, "Forward calls and music to gauge",
            prefs.forwardCallMusic) { prefs.forwardCallMusic = it })
        col.addView(Ui.button(this, "Resend all settings to gauge") {
            GaugeService.sendLine(this, prefs.allSetLines().first())
            prefs.allSetLines().drop(1).forEach {
                GaugeService.sendLine(this, it)
            }
            toast("Settings sent")
        })
        col.addView(Ui.body(this,
            "Settings are stored on the phone and re-sent to the gauge " +
                "every time it connects.", muted = true))
        return col
    }

    // ---- Helpers ----------------------------------------------------------
    private fun applySetting(key: String, value: String) {
        // Stored in Prefs already; send now if the link is up, otherwise the
        // service mirrors everything on the next connect.
        if (BleLink.state == BleLink.State.CONNECTED) {
            BleLink.send(Protocol.set(key, value))
        }
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun hasPermission(p: String): Boolean =
        checkSelfPermission(p) ==
            PackageManager.PERMISSION_GRANTED

    private fun neededPermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
        }
        list += Manifest.permission.ACCESS_FINE_LOCATION
        if (Build.VERSION.SDK_INT >= 33) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list.filter { !hasPermission(it) }.toTypedArray()
    }

    private fun ensureBlePermissions(): Boolean {
        val missing = neededPermissions()
        if (missing.isEmpty()) return true
        requestPermissions(missing, REQ_PERMISSIONS)
        return false
    }

    private fun ensurePermissionsAndStart() {
        if (ensureBlePermissions()) GaugeService.start(this)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQ_PERMISSIONS -> {
                if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                    GaugeService.start(this)
                } else {
                    toast("Bluetooth/location permission is needed to reach " +
                        "the gauge")
                }
            }
            REQ_CAMERA -> {
                if (hasPermission(Manifest.permission.CAMERA)) launchQr()
                else toast("Camera permission is needed for QR pairing; " +
                    "PIN entry still works")
            }
        }
    }

    @Deprecated("framework result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_QR_PHOTO -> {
                @Suppress("DEPRECATION")
                val bmp = data?.extras?.get("data") as? android.graphics.Bitmap
                handleQrText(bmp?.let { decodeQrBitmap(it) })
            }
            REQ_PICK_BIN -> {
                val uri: Uri = data?.data ?: return
                otaStatus?.text = "Reading firmware file…"
                io.execute {
                    try {
                        val bytes = contentResolver.openInputStream(uri)
                            ?.let { Ota.readAll(it) }
                            ?: throw Exception("Could not open file")
                        val name = uri.lastPathSegment ?: "firmware.bin"
                        runOta(bytes, name.removeSuffix(".bin"))
                    } catch (e: Exception) {
                        main.post { otaStatus?.text = "OTA failed: " + e.message }
                    }
                }
            }
        }
    }

    private fun runOta(bytes: ByteArray, versionIn: String) {
        val version = Regex("""v?\d+\.\d+\.\d+""").find(versionIn)?.value
            ?.let { if (it.startsWith("v")) it else "v$it" } ?: "v0.0.0"
        // Ask gauge to start WiFi AP over BLE first.
        GaugeService.sendLine(this, Protocol.set("transport", "wifi"))
        main.post { otaStatus?.text =
            "Join WiFi network MotoGauge on this phone, keep gauge powered. Sending…" }
        Thread.sleep(2500)
        otaVersionBefore = Ota.queryVersion()
        val after = try { Ota.sendFirmware(bytes, version) { pct ->
            main.post {
                otaProgress?.progress = pct
                otaStatus?.text = "Sending firmware… $pct%"
            }
        } } catch (e: Exception) {
            // WiFi unreachable: BLE fallback (slow, base64 chunks).
            main.post { otaStatus?.text =
                "WiFi failed, BLE fallback (slow). Parked only…" }
            OtaSender.sendBle(bytes, version) { pct, what ->
                main.post { otaProgress?.progress = pct
                    otaStatus?.text = "$what $pct%" } }
            version
        }
        main.post {
            otaProgress?.progress = 100
            otaStatus?.text = "Updated: " + (otaVersionBefore ?: "?") + " -> " +
                after.ifEmpty { version } +
                ". Gauge reboots; if new firmware fails to boot it rolls back automatically."
        }
    }

    companion object {
        private const val REQ_PERMISSIONS = 100
        private const val REQ_CAMERA = 101
        private const val REQ_QR_PHOTO = 102
        private const val REQ_PICK_BIN = 103
    }
}
