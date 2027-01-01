// Board profiles: firmware stays portable to the cheaper dedicated
// board later. Select with -DBOARD_PROFILE=... in platformio.ini.
//   1 = ESP32-S3 N16R8 + GC9A01 (current, same board as radio)
//   2 = cheaper ESP32 (classic) + GC9A01 (planned, pins TBD on hardware)
#pragma once
#ifndef BOARD_PROFILE
#define BOARD_PROFILE 1
#endif
#if BOARD_PROFILE == 1
#define BOARD_NAME "ESP32-S3 N16R8"
#define PIN_DISP_SCLK 12
#define PIN_DISP_MOSI 11
#define PIN_DISP_CS   10
#define PIN_DISP_DC    9
#define PIN_DISP_RST   8
#define PIN_BOOT       0
#define PIN_PULSE      4
#define PIN_GPS_RX    17
#define PIN_GPS_TX    18
#define PIN_RGB_LED   48
#elif BOARD_PROFILE == 2
// Planned cheaper board: same GC9A01 wiring where possible; verify
// strapping/USB pins on the exact board before first flash.
#define BOARD_NAME "ESP32 classic (planned)"
#define PIN_DISP_SCLK 18
#define PIN_DISP_MOSI 23
#define PIN_DISP_CS    5
#define PIN_DISP_DC   16
#define PIN_DISP_RST  17
#define PIN_BOOT       0
#define PIN_PULSE      4
#define PIN_GPS_RX    27
#define PIN_GPS_TX    26
#define PIN_RGB_LED   -1
#else
#error "Unknown BOARD_PROFILE"
#endif
