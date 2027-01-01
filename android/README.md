# BikeGauge — Android companion

Companion app for the ESP32 Bike RPM Gauge. Kotlin, single-module Gradle
project, original dark style, no Royal Enfield branding or assets.

**Status: debug APK built** (`BikeGauge.apk`, manual kotlinc/aapt2/d8
build via `build-apk.sh`, framework-only UI + ZXing core; Gradle daemon
socket is broken in the build VM). Not yet run on a phone — BLE/nav/OTA
still need hardware proof. Includes OTA firmware update UI (Settings):
check GitHub release or pick a .bin, send over WiFi with BLE fallback,
progress, version before/after, rollback notice. See PROTOCOL.md OTA.

## Build

Requirements:

- Android Studio Hedgehog (2023.1) or newer, with SDK Platform 34 and
  Build-Tools 34 installed (SDK Manager).
- JDK 17 (bundled with recent Android Studio: Settings → Build Tools →
  Gradle → Gradle JDK).
- A physical Android phone, API 26+ (Android 8.0+). BLE and notification
  listening do not work usefully in an emulator.

Pinned versions: Android Gradle Plugin 8.5.2, Kotlin 2.0.20, Gradle 8.7,
compile/target SDK 34, min SDK 26, AndroidX AppCompat 1.7.0, Core-KTX
1.13.1, ZXing Android Embedded 4.3.0, JUnit 4.13.2.

Steps:

1. Open Android Studio → **Open** → select this `android/` folder.
2. The Gradle wrapper jar/scripts are not in the repo (they are generated
   binaries). Android Studio will offer to create the wrapper / sync using
   `gradle/wrapper/gradle-wrapper.properties` (Gradle 8.7) — accept. If it
   does not, and you have Gradle installed, run once in this folder:
   `gradle wrapper --gradle-version 8.7`
3. Let Gradle sync finish (downloads AGP/Kotlin/AndroidX/ZXing).
4. Connect the phone with USB debugging on, select it, press **Run**.
   Or from a terminal: `./gradlew assembleDebug` then
   `adb install -r app/build/outputs/apk/debug/app-debug.apk`
5. Unit tests (protocol + notification parsing):
   `./gradlew testDebugUnitTest`

First-run checklist on the phone:

1. Grant Bluetooth (scan/connect), Location and Notifications when asked.
   Camera is only asked when you tap QR pairing.
2. Power the gauge. Home should go *Looking for gauge… → Connected*
   (it scans for the BLE service; after pairing it connects by address).
3. Pairing: scan the gauge QR code (accepted formats below) or tap
   **Enter PIN**. The PIN is stored and re-sent (`PAIR|pin`) on connect.
4. Google Maps / Waze source needs notification access. The default APK
   deliberately does **not** declare a notification listener: Google Play
   Protect hard-blocks sideloaded apps that do ("can request access to
   sensitive data", no Install-anyway button). The default build installs
   normally and built-in routing works fully; the Navigate tab explains
   this when Maps/Waze is selected. To enable Maps/Waze reading, build
   the opt-in variant and install it via ADB (which bypasses the block):
   `WITH_NOTIFICATION_LISTENER=1 ./build-apk.sh` then
   `adb install -r BikeGauge.apk`, then Navigate tab → pick the source →
   **Grant notification access** → enable BikeGauge. If Android greys the
   toggle out (restricted settings), long-press the BikeGauge app icon →
   App info → ⋮ → **Allow restricted settings**, then grant access.
   Alternatively, temporarily turn off Play Protect scanning
   (Play Store → profile → Play Protect → ⚙ → Scan apps with Play
   Protect off), install, then turn it back on.
5. For the OBD2 adapter: OBD2 tab → plug adapter into the car, ignition
   on → **Scan for adapters** → tap it. Its address is sent to the gauge
   (`SET|obdaddr=…`); the gauge connects to the adapter itself.
6. Battery: set BikeGauge battery usage to **Unrestricted** on phones with
   aggressive background killing (Xiaomi/Samsung especially), or the link
   service may be killed mid-ride.

## What it does

- **BLE link** (`BleLink.kt`): scans for service
  `7f3a0001-9b1c-4d2e-a3f4-5b6c7d8e9f01` or connects to the paired address,
  negotiates MTU 247, subscribes to STATUS notifications, serialises writes
  (splitting lines at MTU−3), auto-reconnects with backoff. Held by a
  foreground service (`GaugeService.kt`, connectedDevice+location type)
  with a persistent notification; optional start-on-boot.
- **Pairing**: QR scan (ZXing) + PIN fallback. Accepted QR payloads:
  `{"addr":"AA:BB:…","pin":"123456"}`,
  `bikegauge://pair?addr=AA:BB:…&pin=123456`, `AA:BB:…|123456`, or a bare
  MAC address (PIN typed after).
- **Nav sources**: Built-in / Google Maps / Waze selector. Maps/Waze are
  read from their navigation notifications
  (`NavNotificationListener.kt` + `NavTextParser.kt`) — instructions,
  distance, road, ETA, remaining distance, lane hints, and
  police/hazard/traffic/camera alerts. Only the selected source is
  forwarded. Call and now-playing titles are forwarded too (toggleable).
- **Built-in routing** (`OsrmClient.kt`, `BuiltInNav.kt`): place search via
  Nominatim (or raw `lat,lon`), optional stop, fastest/shortest choice
  among OSRM alternatives, avoid tolls/highways sent as OSRM `exclude`
  (see limits), simplified geometry sent as `ROUTE|BEGIN … ROUTE|END`,
  GPS step tracking, off-route rerouting, arrival detection.
- **Map / Arrow / Auto** nav style toggle, sent as `SET|navstyle=…`.
- **Layout editor**: round-gauge Canvas preview (`GaugePreviewView.kt`,
  sample values) with bottom-left/right field choice, arrow/arc colour
  swatches + custom hex, compass/lean toggles, lean-zero calibration.
- **OBD2 handover**: BLE scan/list (likely ELM327 adapters starred),
  select → `SET|obdaddr=…`, forget → `SET|obdaddr=` (empty).
- **Settings**: input mode (OBD2 / ignition pulse), shift RPM, pulses/rev,
  brightness, theme auto/day/night + night schedule, trip reset, spoken
  alerts (TTS: turns within 200 m, alerts, calls), auto-connect, boot
  start. Settings persist on the phone and are re-sent on every connect.
- **Compass/lean** (`Sensors.kt`): rotation-vector heading and smoothed
  roll vs. a calibrated zero, throttled, sent only on change. Assumes the
  phone is mounted upright on the bars.
- **Weather** (`Weather.kt`): Open-Meteo current temp/condition/visibility,
  sent on connect and every ~15 min when a location is known.

## Protocol

Documented in full at the top of `Protocol.kt`. Summary: one UTF-8 line
per message, `\n`-terminated, `|`-separated, written to NAV char
`7f3a0002-…`; STATUS char `7f3a0003-…` notifies
`ST|rpm|coolant|engine|volt|obd|gear`.

App → gauge lines: `NAV|MANEUVER|dist_m|road|eta_min|remaining_m|NEXT|next_dist_m|lane`,
`NAV|CLEAR`, `ROUTE|BEGIN` / `ROUTE|lat,lon;…` (chunks ≤ ~180 chars) /
`ROUTE|END`, `ALERT|POLICE|800` (also HAZARD/TRAFFIC/CAMERA), `CALL|name`,
`MUSIC|title`, `WEATHER|31|RAIN|12000` (temp °C | condition | visibility m),
`COMPASS|45|NE`, `LEAN|32`, `SET|key=value`, `PAIR|pin`.
SET keys: `mode, shift, ppr, bright, theme, nightstart, nightend, navstyle,
arrowcolor, arccolor, compass, lean, obdaddr` plus layout extensions
`bottomleft, bottomright, trip=reset` (firmware may ignore unknown keys).

Firmware notes / mismatches to close on the ESP32 side:

- The firmware currently in this repo (`include/gauge_logic.h`) parses
  only `NAV|MANEUVER|dist|road|eta` and rejects the RAMP_*/MERGE_*
  maneuvers. Extra NAV fields are harmless to it, but RAMP/MERGE lines
  will be dropped until the firmware parser is extended to this protocol,
  and `ROUTE/ALERT/CALL/MUSIC/WEATHER/COMPASS/LEAN/SET/PAIR` need
  firmware handlers.
- The firmware must buffer NAV-char writes until `\n` (long lines arrive
  split at MTU−3) and reassemble `ROUTE` chunks between BEGIN/END.
- `SET|obdaddr=` with an empty value means "forget the adapter".

## Known limits (honest list)

- **APK built, not device-tested yet** — see Status above. QR pairing
  uses a camera-app photo decoded with ZXing core (thumbnail may need
  a close, steady shot; PIN fallback always works).
- Maps/Waze notification text is not a public API. Parsing is heuristic,
  English-only, and formats change between app versions; fields it cannot
  read are sent as unknown (`-1`/`UNKNOWN`), never invented. Test with the
  exact Maps/Waze versions on the phone.
- OSRM/Nominatim/Open-Meteo are public demo services with fair-use
  limits. Requests are user-initiated only. "Shortest" is the shortest of
  the returned alternatives (the demo profile optimises duration).
  `exclude=toll,motorway` may be ignored or rejected by the demo server;
  the app retries without it and says so in the route summary.
- OSRM has no lane guidance, so built-in nav always sends `lane=-1`, and
  no traffic/alert data (alerts only come from Maps/Waze).
- Lean/compass are phone-sensor estimates; vibration and mount flex move
  them. Calibrate lean zero with the bike upright.
- Distance-to-maneuver in built-in nav is straight-line to the step point;
  remaining distance/ETA are summed step lengths (slight over-count,
  rounded). Good enough for a gauge, not survey-grade.
- Notification-listener forwarding can start the link service from the
  background; Android 12+ may refuse that start, in which case open the
  app once so the service is running before riding.

## Files

```
settings.gradle.kts, build.gradle.kts, gradle.properties
gradle/wrapper/gradle-wrapper.properties   (wrapper jar generated by Studio)
app/build.gradle.kts, app/proguard-rules.pro
app/src/main/AndroidManifest.xml
app/src/main/res/values/{strings,colors,themes}.xml
app/src/main/res/drawable/ic_launcher_foreground.xml
app/src/main/res/mipmap-anydpi-v26/ic_launcher{,_round}.xml
app/src/main/java/com/anandu/bikegauge/
  MainActivity.kt          5-section UI, permissions, QR/PIN, OBD2 picker
  Protocol.kt              wire protocol (single source of truth)
  Prefs.kt                 persisted settings -> SET| lines
  BleLink.kt               BLE scan/connect/write queue/OBD scan
  GaugeService.kt          foreground service, built-in nav, TTS, weather
  NavNotificationListener.kt  Maps/Waze/call/music forwarding
  NavTextParser.kt         notification text -> NAV/ALERT (pure, tested)
  OsrmClient.kt            Nominatim + OSRM routing
  BuiltInNav.kt            GPS progress along a route
  Sensors.kt               compass + lean
  Weather.kt               Open-Meteo -> WEATHER|
  QrPairing.kt             QR payload formats
  GaugePreviewView.kt      Canvas round-gauge preview
  Ui.kt                    dark UI helpers
  BootReceiver.kt          optional start on boot
app/src/test/java/com/anandu/bikegauge/
  ProtocolTest.kt, NavTextParserTest.kt
```
