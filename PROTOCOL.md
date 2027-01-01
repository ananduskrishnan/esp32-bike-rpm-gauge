# BikeGauge BLE protocol v0.1.2

Gauge is BLE peripheral `BikeGauge` and BLE central to ELM327 at the same time.

- Service: `7f3a0001-9b1c-4d2e-a3f4-5b6c7d8e9f01`
- NAV characteristic (phone writes UTF-8 lines): `7f3a0002-9b1c-4d2e-a3f4-5b6c7d8e9f01`
- STATUS characteristic (read/notify, 1 Hz): `7f3a0003-9b1c-4d2e-a3f4-5b6c7d8e9f01`

## Phone -> gauge lines
```
NAV|MANEUVER|dist_m|road|eta_min|remaining_m|NEXT|next_dist_m|lane
NAV|CLEAR
ROUTE|BEGIN
ROUTE|lat,lon;lat,lon;...
ROUTE|END
ALERT|POLICE|800        (HAZARD / TRAFFIC / CAMERA)
CALL|name
MUSIC|title
WWARN|RAIN|12000
WEATHER|31|RAIN|12000   (temp C | condition | visibility m)
COMPASS|45|NE
LEAN|32
TIME|19:30
NIGHT|1                 (phone night state for theme=auto)
PAIR|123456             (PIN from gauge screen, or pairing token)
SET|key=value
```
MANEUVER: STRAIGHT SLIGHT_LEFT LEFT SHARP_LEFT UTURN SLIGHT_RIGHT RIGHT
SHARP_RIGHT ROUNDABOUT RAMP_LEFT RAMP_RIGHT MERGE_LEFT MERGE_RIGHT ARRIVE UNKNOWN.
lane: -1 none, 0 keep straight, 1 left lane, 2 right lane.
Unknown numeric fields are -1, never invented. Stale nav clears after 30 s.

SET keys: mode=obd2|pulse, shift, ppr=0.5|1|2, bright,
theme=auto|day|night|scheduled, nightstart=HH:MM, nightend=HH:MM,
navstyle=map|arrow|auto, arrowcolor=RRGGBB, arccolor=RRGGBB,
compass=0|1, lean=0|1, obdaddr=AA:BB:CC:DD:EE:FF (empty = forget).
Settings save in NVS on the gauge.

## Gauge -> phone
```
ST|rpm|coolant_c|engine_c|volts|obd_connected|gear
```
-999 / -1 = no data. Gear 0 = neutral, -1 = unknown.

## Pairing QR
`AA:BB:CC:DD:EE:FF|123456` (short payload keeps QR modules large; app also accepts the `bikegauge://pair?...` form)
PIN is regenerated each boot until paired; token/PIN accepted via PAIR|.

## Connectivity model (Android Auto-like)
Pair once by QR/PIN. After that: gauge advertises BLE on power-on,
companion background service auto-connects without opening the app,
settings sync, nav/alerts stream. Bluetooth handshake first; when
map/route data is heavy the app sends `SET|transport=auto` (or
`wifi`), gauge starts SoftAP `BikeGauge`, app joins and streams the
same protocol lines over TCP `192.168.4.1:8766`. Bluetooth stays
connected as fallback; `SET|transport=ble` turns WiFi off.
Transport selectable in app: Auto / Bluetooth / WiFi.
Both RPM inputs (OBD2 + ignition pulse) remain selectable in app
regardless of transport.

## HeadUnit-Revived review (2027-01-01)
https://github.com/MaurizioCasciano/HeadUnit-Revived — AGPL-3.0,
Android tablet/phone as Android Auto receiver (USB, WiFi Direct/NSD
helper, Bluetooth auto-start, QR connection). No code copied:
AGPL obligations plus real AA video projection is infeasible on
ESP32-S3 + 240x240 round display (decode, bandwidth, certification).
Borrowed concepts only: pair once, Bluetooth auto-start handshake,
WiFi for heavy data, QR pairing, session that survives app closure.

## OTA firmware update (WiFi)
Companion app Settings → Firmware update: check GitHub release
(ananduskrishnan/esp32-bike-rpm-gauge, latest .bin asset) or pick a
local .bin, then send to gauge over WiFi. Flow: app sends
`SET|transport=wifi` over BLE, gauge starts SoftAP `BikeGauge`, phone
joins it, TCP `192.168.4.1:8766`:
```
OTA|VERSION            -> OTA|VER|0.1.2
OTA|BEGIN|size|sha256hex|version -> OTA|READY   (or OTA|ERR|reason)
<raw bin bytes, exactly size>
OTA|END                -> OTA|OK|version     (or OTA|ERR|reason)
```
Gauge verifies SHA-256, writes the inactive OTA partition only, sets it
bootable and reboots. If the new image fails to boot, ESP32 OTA rollback
returns to the previous firmware; app shows version before/after and the
rollback notice. Never update while riding; keep gauge powered.
Firmware implements this handler. Guards: rejected while navigation
is active, speed > 3 km/h, or RPM > 3000 (park first); size must fit
the inactive slot (app0/app1, 3 MB each in partitions.csv); SHA-256
must match; version must parse as vX.Y.Z and not downgrade. Progress
screen on gauge (percent + bar + DO NOT POWER OFF). Boot partition
switches only after hash + image validation; new image is marked
valid after 10 s stable boot, otherwise bootloader rollback
(CONFIG_BOOTLOADER_APP_ROLLBACK_ENABLE) returns to previous slot.
BLE fallback: same BEGIN/END over BLE with OTA|DATA|base64 chunks
(slow). OTA|ABORT cancels, old firmware kept.
First OTA-capable flash must be via cable/ESP Bridge including the
new partition table (partitions.bin at 0x8000 + app at 0x10000, no
erase): the old huge_app table has only one app slot, no OTA.
