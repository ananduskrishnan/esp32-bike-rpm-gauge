// ESP32 Bike RPM Gauge v0.1.0 - wiring + constants
#pragma once

#define FW_NAME "Bike RPM Gauge"
#define FW_VERSION "v0.1.0"

// GC9A01 round display: same proven wiring as RKFM radio / MicroRadar-S3.
// Module has no BLK pin (backlight tied to VCC), so brightness is
// software colour scaling, not backlight PWM.
#define PIN_DISP_SCLK 12
#define PIN_DISP_MOSI 11
#define PIN_DISP_CS   10
#define PIN_DISP_DC    9
#define PIN_DISP_RST   8
#define DISPLAY_INVERT 0
#define DISPLAY_BGR    0
#define DISPLAY_SPI_FREQ 10000000

// Ignition pulse input. MUST be fed through an optocoupler (see README):
// coil/injector trigger -> resistor -> optocoupler LED; optocoupler
// transistor pulls GPIO4 to GND, internal pull-up holds it high.
// NEVER connect a coil terminal or injector wire directly to GPIO4.
#define PIN_PULSE 4

// GPS module later (not fitted in v0.1.0): UART1 reserved.
// NEO-6M/8M class: module TX -> GPIO17, module RX -> GPIO18.
#define PIN_GPS_RX 17
#define PIN_GPS_TX 18

#define PIN_RGB_LED 48

#define AP_SSID "BikeGauge"
#define BLE_NAME "BikeGauge"

// Phone-navigation BLE GATT (peripheral). Android companion writes one
// NAV|... line per update to NAV_CHAR; STATUS_CHAR is read/notify.
#define NAV_SERVICE_UUID "7f3a0001-9b1c-4d2e-a3f4-5b6c7d8e9f01"
#define NAV_CHAR_UUID    "7f3a0002-9b1c-4d2e-a3f4-5b6c7d8e9f01"
#define STATUS_CHAR_UUID "7f3a0003-9b1c-4d2e-a3f4-5b6c7d8e9f01"

#define RPM_MAX 8000
#define RPM_RED_FROM 6500     // Scram 411 peak power 6500 rpm
#define NAV_STALE_MS 30000    // clear nav overlay if phone goes quiet
#define VALUE_STALE_MS 3000   // OBD values older than this show --
