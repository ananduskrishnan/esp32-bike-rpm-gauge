// LovyanGFX config for ESP32 Bike RPM Gauge v0.1.2: ported verbatim from
// the proven RKFM-Radio-997 setup (ESP32-S3 + GC9A01 240x240, SPI2_HOST,
// MOSI 11 / SCLK 12 / DC 9 / CS 10 / RST 8, write-only, no BLK pin).
#pragma once

#include <LovyanGFX.hpp>
#include "config.h"

class LGFX : public lgfx::LGFX_Device {
  lgfx::Panel_GC9A01 _panel;
  lgfx::Bus_SPI _bus;

public:
  LGFX(void) {
    {
      auto cfg = _bus.config();
      cfg.spi_host = SPI2_HOST;
      cfg.spi_mode = 0;
      cfg.freq_write = DISPLAY_SPI_FREQ;
      cfg.freq_read = 16000000;
      cfg.spi_3wire = false;
      cfg.use_lock = true;
      cfg.dma_channel = SPI_DMA_CH_AUTO;
      cfg.pin_sclk = PIN_DISP_SCLK;
      cfg.pin_mosi = PIN_DISP_MOSI;
      cfg.pin_miso = -1;
      cfg.pin_dc = PIN_DISP_DC;
      _bus.config(cfg);
      _panel.setBus(&_bus);
    }
    {
      auto cfg = _panel.config();
      cfg.pin_cs = PIN_DISP_CS;
      cfg.pin_rst = PIN_DISP_RST;
      cfg.pin_busy = -1;
      cfg.panel_width = 240;
      cfg.panel_height = 240;
      cfg.offset_x = 0;
      cfg.offset_y = 0;
      cfg.offset_rotation = 0;
      cfg.dummy_read_pixel = 8;
      cfg.dummy_read_bits = 1;
      cfg.readable = false;
      cfg.invert = DISPLAY_INVERT;
      cfg.rgb_order = DISPLAY_BGR;
      cfg.dlen_16bit = false;
      cfg.bus_shared = false;
      _panel.config(cfg);
    }
    setPanel(&_panel);
  }
};
