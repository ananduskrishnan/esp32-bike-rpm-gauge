# ESP32 Bike RPM Gauge v0.1.0

Tachometer + phone navigation for 2023 Royal Enfield Scram 411.
ESP32-S3 N16R8 + GC9A01 240x240 round display, same board/wiring as the
internet radio (SCL GPIO12, SDA GPIO11, CS GPIO10, DC GPIO9, RST GPIO8,
LovyanGFX SPI2). Flashing replaces the radio firmware on that board.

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
No GPS data is shown in v0.1.0.

## Build / flash
PlatformIO: `pio run`. App-only bin flashes at 0x10000, no erase
(preserves NVS settings). See UPDATES-FIXES.txt and PROTOCOL.md.
Android companion source in `android/` (see android/README.md).
