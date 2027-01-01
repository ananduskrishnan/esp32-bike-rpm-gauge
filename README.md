# ESP32 MotoGauge v0.1.3

Tachometer + phone navigation for 2023 Royal Enfield Scram 411.
ESP32-S3 N16R8 + GC9A01 240x240 round display, same board/wiring as the
internet radio (SCL GPIO12, SDA GPIO11, CS GPIO10, DC GPIO9, RST GPIO8,
LovyanGFX SPI2). Flashing replaces the radio firmware on that board.
Renamed from BikeGauge to MotoGauge in v0.1.3 (BLE/WiFi/app name);
settings migrate from the legacy NVS namespace, app re-pair once.

## Controls
BOOT button (GPIO0): short press next screen
(Tach -> Temps -> Battery -> Weather), long press home.
Navigation appears automatically when active on the phone.
Call / music / engine-temp / weather warnings and
police/hazard/traffic/camera alerts interrupt, then return.

## RPM inputs (chosen in Android app, no web app)
1. OBD2: BLE ELM327. App scans adapters and hands the address to the
   gauge (`SET|obdaddr=`); gauge connects itself and reconnects.
   RPM 010C priority, speed 010D, coolant 0105, oil temp 015C, ATRV.
2. Ignition pulse on GPIO4 through an optocoupler ONLY:
   coil/injector trigger -> resistor -> optocoupler LED;
   optocoupler transistor pulls GPIO4 to GND (internal pull-up).
   NEVER connect a coil terminal or injector wire directly to GPIO4.
   Pulses/rev 0.5 / 1 / 2 selectable in app, calibrate at known idle
   (Scram 411 idle 1300 +/- 100 rpm).

## Day / night
Day: light high-contrast theme for sunlight. Night: dim dark theme,
softer arrows. Auto (phone/time), manual day/night, or scheduled —
selectable in app, saved on gauge.

## GPS later
UART1 reserved: module TX -> GPIO17, module RX -> GPIO18.
No GPS data is shown in v0.1.2.

## Build / flash
PlatformIO: `pio run`. App-only bin flashes at 0x10000, no erase
(preserves NVS settings). See UPDATES-FIXES.txt and PROTOCOL.md.
Android companion source in `android/` (see android/README.md).

## OTA firmware update
Companion app Settings -> Firmware update sends the .bin over WiFi
(gauge SoftAP, raw bytes) with BLE base64 fallback. Gauge verifies
size, SHA-256 and version (no downgrade), rejects updates while
navigating/moving, writes the inactive slot only (dual 3 MB slots,
partitions.csv), shows progress, reboots, and rolls back if the new
image does not reach 10 s stable boot. Parked only, keep power on.
First OTA-capable flash must include the new partition table via
cable/ESP Bridge (partitions.bin at 0x8000 + app at 0x10000, no
erase) because the old huge_app table had a single app slot.

## Full pinout / wiring table

| Function | ESP32-S3 pin | Connect to | Notes |
|---|---|---|---|
| Display SCL (SPI clock) | GPIO12 | GC9A01 SCL | SPI2, LovyanGFX |
| Display SDA (MOSI) | GPIO11 | GC9A01 SDA | write-only, no MISO |
| Display CS | GPIO10 | GC9A01 CS | |
| Display DC | GPIO9 | GC9A01 DC | |
| Display RST | GPIO8 | GC9A01 RST | |
| Display VCC | 3V3 | GC9A01 VCC | module has no BLK pin, backlight tied to VCC; brightness is software colour scaling |
| Display GND | GND | GC9A01 GND | common ground |
| BOOT button | GPIO0 | onboard BOOT | short = next screen, long = home. NOTE: BOOT reported dead on this board in radio use; serial `n`/`h`/`p` fallback included, external glove button can wire GPIO0->GND later |
| Ignition pulse in | GPIO4 | optocoupler transistor collector | emitter -> GND, internal pull-up. Input side: coil/injector trigger -> series resistor -> optocoupler LED -> GND. NEVER direct coil/injector to GPIO |
| GPS RX (reserved) | GPIO17 | GPS module TX | UART1, module not fitted in v0.1.2 |
| GPS TX (reserved) | GPIO18 | GPS module RX | UART1, reserved only |
| Onboard RGB LED | GPIO48 | onboard | unused by gauge firmware |
| USB / Serial | native USB + UART0 | PC / ESP Bridge | Serial 115200, flash app-only 0x10000 no erase |
| Power in (bench/car test) | USB 5V | USB-C | |
| Power in (bike, later) | 5V pin | 12V->5V buck converter | fused, ignition-switched; do NOT feed 12V to 5V/3V3 pins |

Reserved / do not use: GPIO0 (BOOT/strapping), GPIO3/45/46 (strapping),
GPIO19/20 (native USB), GPIO26-32 (flash/PSRAM on N16R8 module),
GPIO43/44 (UART0 serial). Free for future use (verify on exact board
before wiring): GPIO1, 2, 5, 6, 7, 13, 14, 15, 16, 21, 38, 39, 40, 41, 42, 47.

## Roadmap / future hardware
- Cheaper dedicated board later: firmware is portable via
  `include/board_config.h` profiles (1 = current ESP32-S3 N16R8,
  2 = planned cheaper ESP32 classic). Pin map is configurable there;
  verify strapping/USB pins on the exact board before first flash.
- Ignition pulse RPM is a first-class input (optocoupler, GPIO4),
  not a fallback: OBD2 for car test, pulse for the Scram if its
  diagnostic connector does not give standard RPM.
- Navigation transports BOTH now: Bluetooth + WiFi, Android
  Auto-like. Pair once QR/PIN, auto-reconnect on power-on without
  opening app, BLE handshake first, WiFi SoftAP/TCP for heavier
  map data, BLE fallback. Selectable Auto/Bluetooth/WiFi in app.
  Same protocol lines over either carrier (PROTOCOL.md).
- GPS module later on reserved UART pins; phone stays nav source.
