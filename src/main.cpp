// ESP32 MotoGauge v0.1.3
// Tachometer + phone navigation for 2023 Royal Enfield Scram 411.
// ESP32-S3 N16R8 + GC9A01 240x240 (same physical board/wiring as radio:
// SCL12 SDA11 CS10 DC9 RST8, LovyanGFX SPI2). RPM: BLE ELM327 OBD2 or
// ignition pulse via optocoupler on GPIO4. Android companion controls
// everything over BLE (no web app). BOOT GPIO0: short=next, long=home.
// GPS later: UART1 pins reserved, no GPS data shown.
#include <Arduino.h>
#include <Preferences.h>
#include <WiFi.h>
#include <NimBLEDevice.h>
#include <qrcode.h>
#include <Update.h>
#include <esp_ota_ops.h>
#include <mbedtls/sha256.h>
#include <mbedtls/base64.h>
#include <cmath>
#include <string>
#include <vector>
#include "config.h"
#include "LGFX.h"
#include "gauge_logic.h"

using namespace gauge;

static LGFX tft;
static LGFX_Sprite spr(&tft);
static Preferences prefs;
static Settings cfg;
static SemaphoreHandle_t mtx = nullptr;
static char pairPin[7] = {0};
static char pairToken[13] = {0};
static String obdAddr;            // saved ELM327 address from app
static bool paired = false;
// OTA session (companion sends bin over WiFi, BLE fallback; see PROTOCOL)
static OtaSession ota;
static mbedtls_sha256_context otaSha;
static uint32_t otaRebootAt = 0, otaFailedAt = 0;
static char otaMsg[48] = {0};
static volatile bool otaRawWifi = false;  // BEGIN via WiFi => raw bytes follow

// ---------------- Live state ----------------
struct Live {
  int rpm = -1, speed = -1, coolant = -999, oil = -999;
  float volt = -1;
  uint32_t rpmMs = 0, speedMs = 0, voltMs = 0, coolMs = 0, oilMs = 0;
  bool elmConnected = false, elmScanning = false;
  bool phoneConnected = false;
  NavUpdate nav; bool navActive = false; uint32_t navMs = 0;
  std::vector<std::pair<float,float>> route;  // lat,lon simplified
  Alert alert; uint32_t alertMs = 0;
  int weatherC = -999; char weatherText[24] = {0}; int weatherDistM = -1;
  int compassDeg = -1; char compassTxt[4] = {0};
  int leanDeg = -999;
  int minuteOfDay = -1;           // from phone TIME|hh:mm
  bool phoneNight = false; bool phoneNightKnown = false;
};
static Live live;
static PulseRpm pulseRpm;
static volatile uint32_t pulseLastUs = 0, pulsePeriodUs = 0, pulseSeq = 0;
static uint32_t pulseSeenSeq = 0;
static void IRAM_ATTR pulseIsr() {
  uint32_t now = micros(), period = now - pulseLastUs;
  pulseLastUs = now;
  if (period > 0) { pulsePeriodUs = period; pulseSeq++; }
}

enum class Screen { Tach, Temps, Battery, Weather, Nav, Pairing };
static Screen screen = Screen::Tach;
static uint32_t bootMs = 0;

// ---------------- Settings / NVS ----------------
static void saveSettings() {
  prefs.putUChar("mode",(uint8_t)cfg.mode); prefs.putUChar("pprx2",cfg.pprX2);
  prefs.putUShort("shift",cfg.shiftRpm); prefs.putUChar("bright",cfg.brightness);
  prefs.putUChar("theme",cfg.themeMode); prefs.putUChar("navstyle",cfg.navStyle);
  prefs.putUInt("arrowcol",cfg.arrowColor); prefs.putUInt("arccol",cfg.arcColor);
  prefs.putBool("compass",cfg.compassOn); prefs.putBool("lean",cfg.leanOn);
  prefs.putUShort("nstart",cfg.nightStartMin); prefs.putUShort("nend",cfg.nightEndMin);
  prefs.putString("obdaddr",obdAddr); prefs.putBool("paired",paired);
}
static void loadSettings() {
  prefs.begin("motogauge", false);  // RW: creates ns on erased NVS
  if (!prefs.isKey("pairtok")) {
    // Rename migration: copy settings/pairing from legacy "bikegauge" NVS
    // namespace (pre-rename builds) so saved pairing/OBD adapter survive.
    Preferences old; old.begin("bikegauge", true);
    if (old.isKey("pairtok")) {
      prefs.putUChar("mode",old.getUChar("mode",0));
      prefs.putUChar("pprx2",old.getUChar("pprx2",2));
      prefs.putUShort("shift",old.getUShort("shift",6500));
      prefs.putUChar("bright",old.getUChar("bright",100));
      prefs.putUChar("theme",old.getUChar("theme",0));
      prefs.putUChar("navstyle",old.getUChar("navstyle",2));
      prefs.putUInt("arrowcol",old.getUInt("arrowcol",0xFFEA00));
      prefs.putUInt("arccol",old.getUInt("arccol",0x00B8CC));
      prefs.putBool("compass",old.getBool("compass",true));
      prefs.putBool("lean",old.getBool("lean",true));
      prefs.putUShort("nstart",old.getUShort("nstart",19*60));
      prefs.putUShort("nend",old.getUShort("nend",6*60));
      prefs.putString("obdaddr",old.getString("obdaddr",""));
      prefs.putBool("paired",old.getBool("paired",false));
      prefs.putString("pairtok",old.getString("pairtok",""));
      Serial.println("NVS migrated bikegauge -> motogauge");
    }
    old.end();
  }
  Settings s;
  s.mode=(InputMode)prefs.getUChar("mode",0); s.pprX2=prefs.getUChar("pprx2",2);
  s.shiftRpm=prefs.getUShort("shift",6500); s.brightness=prefs.getUChar("bright",100);
  s.themeMode=prefs.getUChar("theme",0); s.navStyle=prefs.getUChar("navstyle",2);
  s.arrowColor=prefs.getUInt("arrowcol",0xFFEA00); s.arcColor=prefs.getUInt("arccol",0x00B8CC);
  s.compassOn=prefs.getBool("compass",true); s.leanOn=prefs.getBool("lean",true);
  s.nightStartMin=prefs.getUShort("nstart",19*60); s.nightEndMin=prefs.getUShort("nend",6*60);
  cfg=validated(s);
  obdAddr=prefs.getString("obdaddr",""); paired=prefs.getBool("paired",false);
  String tok=prefs.getString("pairtok","");
  if (tok.length()!=12) {
    snprintf(pairToken,sizeof(pairToken),"%04X%04X%04X",
      (unsigned)(esp_random()&0xFFFF),(unsigned)(esp_random()&0xFFFF),
      (unsigned)(esp_random()&0xFFFF));
    prefs.putString("pairtok",pairToken);
  } else strncpy(pairToken,tok.c_str(),sizeof(pairToken)-1);
  snprintf(pairPin,sizeof(pairPin),"%06u",(unsigned)(esp_random()%1000000));
  pulseRpm.setPulsesPerRev(pulsesPerRev(cfg));
  Serial.printf("MotoGauge %s mode=%s shift=%u theme=%u paired=%d obd=%s\n",
    FW_VERSION,modeName(cfg.mode),cfg.shiftRpm,cfg.themeMode,(int)paired,obdAddr.c_str());
}

// ---------------- Theme ----------------
static bool nightNow() {
  if (cfg.themeMode==1) return false;
  if (cfg.themeMode==2) return true;
  if (cfg.themeMode==3) return isNightScheduled(live.minuteOfDay,cfg);
  if (live.phoneNightKnown) return live.phoneNight;      // auto: phone first
  if (live.minuteOfDay>=0) return isNightScheduled(live.minuteOfDay,cfg);
  return true;  // unknown time: dark is safer default
}
struct Pal { uint32_t bg,fg,muted,track,green,red,amber,blue; };
static Pal pal() {
  if (nightNow()) return {0x000000,0xFFFFFF,0x90A4AE,0x263238,0x2E7D5B,0xFF1744,0xFFB300,0x29B6F6};
  return {0xF5F7FA,0x102027,0x546E7A,0xCFD8DC,0x1B8A4B,0xD50000,0xE65100,0x0277BD}; // day: light, high contrast
}
static uint16_t C(uint32_t rgb){
  uint32_t k = nightNow()? (uint32_t)cfg.brightness*70/100 : cfg.brightness;
  if (k<15) k=15;
  uint32_t r=((rgb>>16)&255)*k/100,g=((rgb>>8)&255)*k/100,b=(rgb&255)*k/100;
  // Day theme: scaling toward black hurts; only scale at night.
  if (!nightNow()) { r=(rgb>>16)&255; g=(rgb>>8)&255; b=rgb&255; }
  return spr.color565(r,g,b);
}
static uint32_t gradColor(float f){ // cyan->green->yellow->red
  struct S{float f;uint8_t r,g,b;};
  static const S st[]={{0,0,229,255},{0.45f,0,230,118},{0.7f,255,234,0},{0.85f,255,145,0},{1,255,23,68}};
  for(int i=1;i<5;i++) if(f<=st[i].f){ float t=(f-st[i-1].f)/(st[i].f-st[i-1].f);
    auto L=[&](uint8_t a,uint8_t b){return (uint32_t)(a+(b-a)*t);};
    return (L(st[i-1].r,st[i].r)<<16)|(L(st[i-1].g,st[i].g)<<8)|L(st[i-1].b,st[i].b); }
  return 0xFF1744;
}

// ---------------- Drawing helpers ----------------
// drawArc: 0 = 6 o'clock, clockwise. RPM frac 0..1 -> 60..300 deg
// (lower-left, over the top, to lower-right; 240 deg sweep).
static float arcDeg(float f){ return 60.0f + 240.0f*f; }
static void arcPt(float f,int r,int&x,int&y){
  float rad=arcDeg(f)*(float)M_PI/180.0f;  // 0=bottom, clockwise
  x=120-(int)lroundf(r*sinf(rad));
  y=120+(int)lroundf(r*cosf(rad));
}
static void drawRpmArc(int rpm,bool navMode){
  Pal p=pal();
  spr.drawArc(120,120,116,104,60,300,C(p.track));
  float f = rpm<0?0:std::min(1.0f,(float)rpm/RPM_MAX);
  if (f>0.002f){
    int steps=48;
    for(int i=0;i<steps;i++){
      float f0=f*i/steps, f1=f*(i+1)/steps;
      uint32_t col = navMode? cfg.arcColor : gradColor(f1);
      if (rpm>=cfg.shiftRpm) col=0xFF1744;
      spr.drawArc(120,120,116,104,(uint32_t)arcDeg(f0),(uint32_t)arcDeg(f1)+1,C(col));
    }
    int x,y; arcPt(f,110,x,y); spr.fillCircle(x,y,6,C(p.fg));
  }
}
static void drawTicks(){
  Pal p=pal(); spr.setTextDatum(lgfx::middle_center); spr.setFont(&fonts::DejaVu18);
  for(int k=0;k<=8;k+=2){ int x,y; arcPt(k/8.0f,88,x,y);
    spr.setTextColor(C(k*1000>=RPM_RED_FROM?p.red:p.muted),C(p.bg));
    spr.drawString(String(k),x,y); }
  for(int k=1;k<8;k+=2){ int x1,y1,x2,y2; arcPt(k/8.0f,100,x1,y1); arcPt(k/8.0f,94,x2,y2);
    spr.drawLine(x1,y1,x2,y2,C(p.muted)); }
}
// Bottom split half-arcs: left temp, right battery. Muted normal,
// saturated only out of range. drawArc bottom = 0 deg.
static void drawHalfArcs(float tempFrac,bool tempOk,bool tempAlert,
                         float battFrac,bool battOk,bool battAlert){
  Pal p=pal();
  // left: 300..355 deg region in drawArc coords is lower-left->bottom;
  // use 305..358 (left) and 2..55 (right) approx bottom split.
  spr.drawArc(120,120,116,107,302,357,C(p.track));
  spr.drawArc(120,120,116,107,3,58,C(p.track));
  if(tempOk && tempFrac>0.01f)
    spr.drawArc(120,120,116,107,(uint32_t)(357-55*std::min(1.0f,tempFrac)),357,
                C(tempAlert?p.red:p.green));
  if(battOk && battFrac>0.01f)
    spr.drawArc(120,120,116,107,3,(uint32_t)(3+55*std::min(1.0f,battFrac)),
                C(battAlert?p.red:p.green));
  // side icons in gaps (~8 and 4 o'clock)
  int x,y; arcPt(0.0f,110,x,y);
  spr.fillCircle(x,y-14,4,C(tempAlert?p.red:0xFF5252));
  spr.fillRect(x-2,y-26,4,14,C(tempAlert?p.red:0xFF5252));
  arcPt(1.0f,110,x,y);
  spr.drawRoundRect(x-9,y-24,16,10,2,C(p.muted));
  spr.fillRect(x+7,y-21,3,4,C(p.muted));
  if(battOk) spr.fillRect(x-7,y-22,(int)(12*std::min(1.0f,battFrac)),6,C(battAlert?p.red:p.green));
}
static void centerText(const String&s,int y,const lgfx::IFont*f,uint32_t col){
  spr.setFont(f); spr.setTextDatum(lgfx::middle_center);
  spr.setTextColor(C(col),C(pal().bg)); spr.drawString(s,120,y);
}
// Round-display safety: shrink font (never below readable 18) and, for
// arbitrary phone-supplied text, truncate so the measured width always
// fits the chord available at that height. No clipped text at 240 round.
static void centerTextFit(String s,int y,uint32_t col,int maxWidth){
  const lgfx::IFont* fonts[]={&fonts::DejaVu56,&fonts::DejaVu40,
                              &fonts::DejaVu24,&fonts::DejaVu18};
  const lgfx::IFont* chosen=&fonts::DejaVu18;
  for(auto* f: fonts){ spr.setFont(f);
    if(spr.textWidth(s)<=maxWidth){ chosen=f; break; } }
  spr.setFont(chosen);
  while(s.length()>3 && spr.textWidth(s)>maxWidth)
    s.remove(s.length()-1);
  centerText(s,y,chosen,col);
}
// Smooth thick arrow: shaft + quarter bend + triangular head.
// dir: -1 left, +1 right, 0 straight. scale s ~ half-height.
static void drawTurnArrow(int cx,int cy,int s,int dir,uint32_t col){
  uint16_t c=C(col); int w=std::max(5,s/3);
  if(dir==0){
    spr.fillRoundRect(cx-w/2,cy-s/2,w,s+s/2,w/2,c);
    spr.fillTriangle(cx-s/2,cy-s/2,cx+s/2,cy-s/2,cx,cy-s,c);
    return;
  }
  int shaftX=cx-dir*s/3;
  spr.fillRoundRect(shaftX-w/2,cy-s/3,w,s,w/2,c);                 // vertical shaft (long)
  spr.fillCircle(shaftX,cy-s/3,w/2+2,c);                          // smooth bend
  int tipX=cx+dir*s;
  spr.fillRoundRect(std::min(shaftX,tipX),cy-s/3-w/2,std::abs(tipX-shaftX),w,w/2,c);
  spr.fillTriangle(tipX,cy-s/3-w, tipX,cy-s/3+w, tipX+dir*s/2,cy-s/3,c);
}
static void drawManeuver(Maneuver m,int cx,int cy,int s,uint32_t col){
  uint16_t c=C(col);
  switch(m){
    case Maneuver::Left: case Maneuver::SharpLeft: drawTurnArrow(cx,cy,s,-1,col); break;
    case Maneuver::Right: case Maneuver::SharpRight: drawTurnArrow(cx,cy,s,1,col); break;
    case Maneuver::SlightLeft: drawTurnArrow(cx,cy,s*3/4,-1,col); break;
    case Maneuver::SlightRight: drawTurnArrow(cx,cy,s*3/4,1,col); break;
    case Maneuver::Straight: drawTurnArrow(cx,cy,s,0,col); break;
    case Maneuver::UTurn: {
      spr.drawArc(cx,cy-s/4,s/2,s/2-std::max(5,s/4),180,540,c);
      spr.fillTriangle(cx-s/2-s/4,cy+s/4,cx-s/2+s/4,cy+s/4,cx-s/2,cy+s,c); break; }
    case Maneuver::Roundabout: {
      spr.drawArc(cx,cy,s/2,s/2-std::max(5,s/4),0,300,c);
      drawTurnArrow(cx+s/3,cy-s/2,s/2,0,col); break; }
    case Maneuver::RampLeft: case Maneuver::MergeLeft: {
      spr.drawLine(cx+s/2,cy+s,cx+s/2,cy-s,C(pal().muted));
      drawTurnArrow(cx-s/4,cy,s*3/4,1,col); break; }
    case Maneuver::RampRight: case Maneuver::MergeRight: {
      spr.drawLine(cx-s/2,cy+s,cx-s/2,cy-s,C(pal().muted));
      drawTurnArrow(cx+s/4,cy,s*3/4,-1,col); break; }
    case Maneuver::Arrive: { // checkered flag
      spr.fillRect(cx-s/2,cy-s,4,2*s,C(pal().fg));
      int cw=s/3;
      for(int r=0;r<3;r++) for(int q=0;q<3;q++)
        spr.fillRect(cx-s/2+4+q*cw,cy-s+r*cw,cw,cw,C((r+q)%2?pal().fg:pal().bg));
      spr.drawRect(cx-s/2+4,cy-s,3*cw,3*cw,C(pal().muted)); break; }
    default: centerText("?",cy,&fonts::DejaVu40,col); break;
  }
}
static String distNum(int m){ if(m<0) return "--";
  if(m<1000) return String(m); return String(m/1000.0f,1); }
static const char* distUnit(int m){ return (m>=0&&m<1000)?"m":"km"; }

// ---------------- Screens ----------------
static int curRpm(uint32_t now){
  if(cfg.mode==InputMode::Pulse){
    if(pulseSeq!=pulseSeenSeq){ pulseSeenSeq=pulseSeq;
      pulseRpm.feedPeriodUs(pulsePeriodUs,now); }
    int r=pulseRpm.rpm(now); return r>0?r:-1;
  }
  return (live.rpm>=0 && now-live.rpmMs<VALUE_STALE_MS)?live.rpm:-1;
}
static bool fresh(uint32_t ms,uint32_t now,uint32_t maxAge=8000){
  return ms && now-ms<maxAge; }
static void halfArcState(uint32_t now,float&tF,bool&tOk,bool&tAl,
                         float&bF,bool&bOk,bool&bAl){
  int t = fresh(live.oilMs,now)?live.oil:(fresh(live.coolMs,now)?live.coolant:-999);
  tOk = t>-900; tF = tOk? std::max(0.0f,std::min(1.0f,(t-40)/80.0f)):0;
  tAl = tOk && t>=115;
  bOk = live.volt>0 && fresh(live.voltMs,now);
  bF = bOk? std::max(0.0f,std::min(1.0f,(live.volt-11.5f)/3.0f)):0;
  bAl = bOk && (live.volt<12.0f || live.volt>15.0f);
}
static void drawTach(uint32_t now,int rpm){
  Pal p=pal(); spr.fillScreen(C(p.bg));
  drawRpmArc(rpm,false); drawTicks();
  float tF,bF; bool tOk,tAl,bOk,bAl; halfArcState(now,tF,tOk,tAl,bF,bOk,bAl);
  drawHalfArcs(tF,tOk,tAl,bF,bOk,bAl);
  int speed=fresh(live.speedMs,now,VALUE_STALE_MS)?live.speed:-1;
  int gear=estimateGear(rpm,speed);
  String g = gear<0?"-":(gear==0?"N":String(gear));
  centerText(g,104,&fonts::DejaVu72,p.fg);
  if(cfg.compassOn && live.compassDeg>=0){
    spr.setFont(&fonts::DejaVu18); spr.setTextDatum(lgfx::middle_center);
    spr.setTextColor(C(p.blue),C(p.bg));
    spr.drawString(live.compassTxt[0]?live.compassTxt:"--",42,104);
  }
  if(cfg.leanOn && live.leanDeg>-900){
    spr.setFont(&fonts::DejaVu18); spr.setTextDatum(lgfx::middle_center);
    spr.setTextColor(C(p.amber),C(p.bg));
    spr.drawString(String(live.leanDeg)+"°",198,104);
  }
  if(rpm>=cfg.shiftRpm && (now/250)%2==0)
    centerText("SHIFT",152,&fonts::DejaVu24,p.red);
  centerText(rpm<0?"-- RPM":String(rpm)+" RPM",182,&fonts::DejaVu24,
             rpm>=RPM_RED_FROM?p.red:p.fg);
  if(rpm<0) centerText(cfg.mode==InputMode::Obd2?
    (live.elmScanning?"OBD2 SCAN":"CONNECTING"):"CONNECTING",
    152,&fonts::DejaVu18,p.muted);
}
static void drawTemps(uint32_t now,int rpm){
  Pal p=pal(); spr.fillScreen(C(p.bg)); drawRpmArc(rpm,false); drawTicks();
  float tF,bF; bool tOk,tAl,bOk,bAl; halfArcState(now,tF,tOk,tAl,bF,bOk,bAl);
  drawHalfArcs(tF,tOk,tAl,bF,bOk,bAl);
  int speed=fresh(live.speedMs,now,VALUE_STALE_MS)?live.speed:-1;
  int gear=estimateGear(rpm,speed);
  centerText(gear<0?"-":(gear==0?"N":String(gear)),96,&fonts::DejaVu72,p.fg);
  bool cool=fresh(live.coolMs,now), oil=fresh(live.oilMs,now);
  spr.setTextDatum(lgfx::middle_center);
  if(cool&&oil){
    spr.setFont(&fonts::DejaVu18); spr.setTextColor(C(p.muted),C(p.bg));
    spr.drawString("COOLANT",78,158); spr.drawString("ENGINE",164,158);
    bool wide=(live.coolant>=100||live.coolant<=-10||
               live.oil>=100||live.oil<=-10);
    spr.setFont(wide?&fonts::DejaVu24:&fonts::DejaVu40);
    spr.setTextColor(C(p.fg),C(p.bg));
    spr.drawString(String(live.coolant)+"°",78,188);
    spr.drawString(String(live.oil)+"°",164,188);
    spr.drawLine(120,150,120,202,C(p.track));
  } else if(oil||cool){
    spr.setFont(&fonts::DejaVu18); spr.setTextColor(C(p.muted),C(p.bg));
    spr.drawString(oil?"ENGINE":"COOLANT",120,156);
    int tv=oil?live.oil:live.coolant;
    spr.setFont((tv>=100||tv<=-10)?&fonts::DejaVu40:&fonts::DejaVu56);
    spr.setTextColor(C(tAl?p.red:p.fg),C(p.bg));
    spr.drawString(String(tv)+"°",120,190);
  } else centerText("--",182,&fonts::DejaVu40,p.muted);
}
static void drawBattery(uint32_t now,int rpm){
  Pal p=pal(); spr.fillScreen(C(p.bg)); drawRpmArc(rpm,false); drawTicks();
  float tF,bF; bool tOk,tAl,bOk,bAl; halfArcState(now,tF,tOk,tAl,bF,bOk,bAl);
  drawHalfArcs(tF,tOk,tAl,bF,bOk,bAl);
  centerText("BATTERY",66,&fonts::DejaVu18,p.muted);
  spr.drawRoundRect(70,84,92,44,8,C(p.muted)); spr.fillRect(162,96,8,20,C(p.muted));
  if(bOk) spr.fillRect(76,90,(int)(80*bF),32,C(bAl?p.red:p.green));
  centerText(bOk?String(live.volt,1)+" V":"--",168,&fonts::DejaVu56,bAl?p.red:p.fg);
}
static void drawWeather(uint32_t now,int rpm){
  Pal p=pal(); spr.fillScreen(C(p.bg)); drawRpmArc(rpm,false); drawTicks();
  float tF,bF; bool tOk,tAl,bOk,bAl; halfArcState(now,tF,tOk,tAl,bF,bOk,bAl);
  drawHalfArcs(tF,tOk,tAl,bF,bOk,bAl);
  centerText("WEATHER",62,&fonts::DejaVu18,p.muted);
  // cloud
  spr.fillCircle(88,104,20,C(p.muted)); spr.fillCircle(112,96,24,C(p.muted));
  spr.fillRect(68,100,68,20,C(p.muted));
  centerText(live.weatherC>-900?String(live.weatherC)+"°":"--",104,&fonts::DejaVu56,p.fg);
  if(live.weatherText[0])
    centerTextFit(live.weatherText,168,p.blue,150);
}
static uint32_t urgencyCol(int distM){
  Pal p=pal();
  switch(urgencyFor(distM)){
    case Urgency::Imminent: return nightNow()?0xFF5722:p.red;
    case Urgency::Near: return cfg.arrowColor;
    default: return p.fg;
  }
}
static void drawNavArrow(uint32_t now,int rpm){
  Pal p=pal(); spr.fillScreen(C(p.bg)); drawRpmArc(rpm,true);
  float tF,bF; bool tOk,tAl,bOk,bAl; halfArcState(now,tF,tOk,tAl,bF,bOk,bAl);
  drawHalfArcs(tF,tOk,tAl,bF,bOk,bAl);
  NavUpdate&n=live.nav;
  uint32_t col=urgencyCol(n.distM);
  if(urgencyFor(n.distM)==Urgency::Imminent && (now/300)%2==0) col=p.fg;
  drawManeuver(n.maneuver,76,112,52,col);
  // next maneuver muted, top right
  if(n.next!=Maneuver::Unknown){
    drawManeuver(n.next,176,58,24,p.muted);
    spr.setFont(&fonts::DejaVu18); spr.setTextDatum(lgfx::middle_center);
    spr.setTextColor(C(p.muted),C(p.bg));
    spr.drawString(formatDistance(n.nextDistM).c_str(),176,92);
  }
  spr.setTextDatum(lgfx::middle_left);
  String dn=distNum(n.distM);
  spr.setFont(&fonts::DejaVu56);
  if(spr.textWidth(dn)>76) spr.setFont(&fonts::DejaVu40);
  if(spr.textWidth(dn)>76) spr.setFont(&fonts::DejaVu24);
  spr.setTextColor(C(p.fg),C(p.bg));
  spr.drawString(dn,128,128);
  int w=spr.textWidth(dn);
  spr.setFont(&fonts::DejaVu24); spr.drawString(distUnit(n.distM),132+w,140);
  if(n.lane>=0){
    const char*lt=n.lane==0?"KEEP STRAIGHT":n.lane==1?"LEFT LANE":"RIGHT LANE";
    centerText(lt,164,&fonts::DejaVu18,p.green);
    for(int i=0;i<3;i++){ int x=92+i*28;
      drawTurnArrow(x,190,14,i==0?-1:(i==2?1:0),
        (n.lane==1&&i==0)||(n.lane==0&&i==1)||(n.lane==2&&i==2)?p.green:p.track); }
  } else if(n.remainingM>=0)
    centerText(formatDistance(n.remainingM).c_str(),190,&fonts::DejaVu24,p.fg);
}
static void drawNavMap(uint32_t now,int rpm){
  Pal p=pal(); spr.fillScreen(C(p.bg)); drawRpmArc(rpm,true);
  float tF,bF; bool tOk,tAl,bOk,bAl; halfArcState(now,tF,tOk,tAl,bF,bOk,bAl);
  drawHalfArcs(tF,tOk,tAl,bF,bOk,bAl);
  NavUpdate&n=live.nav;
  // simplified route polyline inside circle
  if(live.route.size()>=2){
    float la0=1e9,la1=-1e9,lo0=1e9,lo1=-1e9;
    for(auto&q:live.route){la0=std::min(la0,q.first);la1=std::max(la1,q.first);
      lo0=std::min(lo0,q.second);lo1=std::max(lo1,q.second);}
    float dla=std::max(1e-5f,la1-la0),dlo=std::max(1e-5f,lo1-lo0);
    int px=-1,py=-1;
    for(auto&q:live.route){
      int x=45+(int)(150*(q.second-lo0)/dlo);
      int y=185-(int)(105*(q.first-la0)/dla);
      if(px>=0) for(int o=-2;o<=2;o++) spr.drawLine(px,py+o,x,y+o,C(p.blue));
      px=x;py=y;
    }
    spr.fillTriangle(112,178,128,178,120,162,C(p.fg)); // chevron
  } else {
    // no geometry: road grid hint + chevron, arrow banner carries info
    for(int i=0;i<4;i++){ spr.drawLine(40,90+i*28,200,80+i*28,C(p.track));
      spr.drawLine(60+i*40,70,50+i*40,190,C(p.track)); }
    spr.fillTriangle(112,178,128,178,120,162,C(p.fg));
  }
  // banner: arrow + distance
  spr.fillRoundRect(52,34,136,42,12,C(nightNow()?0x00695C:p.green));
  drawManeuver(n.maneuver,78,55,18,0xFFFFFF);
  spr.setFont(&fonts::DejaVu24); spr.setTextDatum(lgfx::middle_left);
  spr.setTextColor(C(0xFFFFFF),C(nightNow()?0x00695C:p.green));
  spr.drawString(formatDistance(n.distM).c_str(),102,56);
  if(roadNameFits(n.road,150)) centerText(n.road,92,&fonts::DejaVu18,p.fg);
  String eta;
  if(n.etaMin>=0) eta="ETA "+String(n.etaMin)+"m";
  if(n.remainingM>=0) eta+=(eta.length()?String(" "):String(""))+formatDistance(n.remainingM).c_str();
  if(eta.length()) centerTextFit(eta,198,p.fg,150);
}
static void drawInterrupt(uint32_t now){
  Pal p=pal(); spr.fillScreen(C(p.bg));
  Alert&a=live.alert;
  const char*label=""; uint32_t col=p.amber;
  switch(a.kind){
    case AlertKind::Police: label="POLICE"; col=p.blue; break;
    case AlertKind::Hazard: label="HAZARD"; break;
    case AlertKind::Traffic: label="TRAFFIC"; break;
    case AlertKind::Camera: label="CAMERA"; col=p.red; break;
    case AlertKind::Call: label="CALL"; col=p.green; break;
    case AlertKind::Music: label="MUSIC"; col=0xEC407A; break;
    case AlertKind::TempWarning: label="ENGINE HOT"; col=p.red; break;
    case AlertKind::WeatherWarning: label=a.text[0]?a.text:"WEATHER"; col=p.blue; break;
    default: break;
  }
  spr.drawArc(120,120,116,106,0,360,C(col));
  centerTextFit(label,92,col,176);
  if(a.text[0] && a.kind!=AlertKind::WeatherWarning)
    centerTextFit(a.text,140,p.fg,176);
  if(a.distM>=0) centerTextFit(formatDistance(a.distM).c_str(),178,p.fg,150);
  (void)now;
}
static void qrDraw(esp_qrcode_handle_t qr){
  // Big integer-scaled modules only (no interpolation/fractional scale):
  // the old 110px box gave ~2px modules that merged on the panel/camera.
  int modules=esp_qrcode_get_size(qr);
  QrLayout q=qrLayout(modules,140);
  int x0=120-q.totalPx/2, y0=90-q.totalPx/2;
  spr.fillRect(x0,y0,q.totalPx,q.totalPx,spr.color565(255,255,255));
  for(int y=0;y<modules;y++) for(int x=0;x<modules;x++)
    if(esp_qrcode_get_module(qr,x,y))
      spr.fillRect(x0+(x+q.quietModules)*q.scale,
                   y0+(y+q.quietModules)*q.scale,
                   q.scale,q.scale,spr.color565(0,0,0));
}
static void drawPairing(){
  // QR + PIN number only, no text. Short payload (addr|pin, accepted by
  // companion QrPairing) keeps QR version/module count low so modules
  // stay large: 24 chars at ECC-M is version 2 (25 modules, 4px each, 132px total).
  Pal p=pal(); spr.fillScreen(C(p.bg));
  String mac=NimBLEDevice::getAddress().toString().c_str(); mac.toUpperCase();
  String payload=mac+"|"+pairPin;
  esp_qrcode_config_t qc=ESP_QRCODE_CONFIG_DEFAULT();
  qc.display_func=qrDraw; qc.max_qrcode_version=4;
  qc.qrcode_ecc_level=ESP_QRCODE_ECC_MED;
  esp_qrcode_generate(&qc,payload.c_str());
  centerText(String(pairPin).substring(0,3)+" "+String(pairPin).substring(3),
             192,&fonts::DejaVu40,p.fg);
}
static void drawOta(){
  Pal p=pal(); spr.fillScreen(C(p.bg));
  spr.drawArc(120,120,116,106,0,360,C(p.blue));
  centerText("UPDATE",58,&fonts::DejaVu24,p.blue);
  centerText(String(ota.percent())+"%",108,&fonts::DejaVu56,p.fg);
  spr.drawRoundRect(45,142,150,16,8,C(p.muted));
  spr.fillRoundRect(47,144,(146*ota.percent())/100,12,6,C(p.green));
  centerTextFit(ota.state==OtaState::ReadyReboot?"REBOOTING":
    ota.state==OtaState::Failed?"FAILED - KEPT OLD":"DO NOT POWER OFF",
    182,ota.state==OtaState::Failed?p.red:p.amber,150);
  if(ota.version.size())
    centerTextFit(ota.version.c_str(),206,p.muted,120);
}
static void drawBoot(uint32_t now){
  Pal p=pal(); spr.fillScreen(C(p.bg));
  float f=std::min(1.0f,(now-bootMs)/900.0f);
  spr.drawArc(120,120,116,104,60,300,C(p.track));
  if(f>0) spr.drawArc(120,120,116,104,60,(uint32_t)(60+240*f),C(gradColor(f)));
  centerText("MotoGauge",104,&fonts::DejaVu40,p.fg);
  centerText("Scram 411",140,&fonts::DejaVu24,cfg.arcColor);
  centerText(FW_VERSION,172,&fonts::DejaVu18,p.muted);
}

static void handlePhoneLine(const std::string&, bool viaWifi=false);
static void startWifiTransport();
static void stopWifiTransport();

// ---------------- WiFi transport (same protocol lines) ----------------
// Android Auto-like model: BLE handshake/pairing first, WiFi AP for
// heavier map/route data when app asks, BLE fallback always live.
// Gauge SoftAP "MotoGauge" (open, local only), TCP 8766, line protocol
// identical to BLE NAV characteristic; status lines sent back 1 Hz.
static WiFiServer wifiServer(8766);
static WiFiClient wifiClient;
static volatile bool wifiOn=false;
static void wifiTask(void*){
  std::string buf;
  for(;;){
    if(!wifiOn){ vTaskDelay(pdMS_TO_TICKS(500)); continue; }
    if(!wifiClient || !wifiClient.connected()){
      wifiClient=wifiServer.available();
      if(wifiClient) Serial.println("WiFi phone connected");
      vTaskDelay(pdMS_TO_TICKS(100)); continue;
    }
    if(otaRawWifi && ota.state==OtaState::Receiving &&
       ota.received<ota.total && wifiClient.available()){
      static uint8_t raw[4096];
      int want=std::min<int>(4096,(int)(ota.total-ota.received));
      int n=wifiClient.read(raw,want);
      if(n>0){
        xSemaphoreTake(mtx,portMAX_DELAY);
        bool ok=ota.acceptChunk((uint32_t)n);
        if(ok){ mbedtls_sha256_update(&otaSha,raw,n);
          ok=Update.write(raw,n)==(size_t)n; }
        if(!ok){ Update.abort(); ota.state=OtaState::Failed;
          otaFailedAt=millis(); otaRawWifi=false; }
        xSemaphoreGive(mtx);
      }
      continue;
    }
    while(wifiClient.available()){
      char ch=(char)wifiClient.read();
      if(ch=='\n'){ std::string line=trimmed(buf); buf.clear();
        if(!line.empty()) handlePhoneLine(line,true);
      } else if(ch!='\r' && buf.size()<16384) buf+=ch;
    }
    vTaskDelay(pdMS_TO_TICKS(20));
  }
}
static void startWifiTransport(){
  if(wifiOn) return;
  WiFi.mode(WIFI_AP);
  WiFi.softAP(AP_SSID);
  wifiServer.begin();
  wifiOn=true;
  Serial.printf("WiFi AP MotoGauge %s TCP 8766 heap=%u\n",
    WiFi.softAPIP().toString().c_str(),(unsigned)ESP.getFreeHeap());
}
static void stopWifiTransport(){
  if(!wifiOn) return;
  wifiOn=false;
  if(wifiClient) wifiClient.stop();
  wifiServer.stop();
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_OFF);
  Serial.println("WiFi transport off (BLE fallback)");
}

// ---------------- Phone BLE (peripheral) ----------------
static NimBLECharacteristic* statusChar = nullptr;
static void otaReply(const char* msg){
  Serial.println(msg);
  if(statusChar){ statusChar->setValue(msg); statusChar->notify(); }
  if(wifiOn && wifiClient && wifiClient.connected()) wifiClient.println(msg);
}
static bool otaRiding(uint32_t now){
  int speed=fresh(live.speedMs,now,VALUE_STALE_MS)?live.speed:-1;
  if(ota.state==OtaState::Failed && otaFailedAt && now-otaFailedAt>6000) ota.abort();
  if(otaRebootAt && now>=otaRebootAt){ Serial.println("OTA reboot"); ESP.restart(); }
  static bool otaMarkedValid=false;
  if(!otaMarkedValid && now-bootMs>10000){
    otaMarkedValid=true;
    const esp_partition_t* run=esp_ota_get_running_partition();
    esp_ota_img_states_t st;
    if(run && esp_ota_get_state_partition(run,&st)==ESP_OK &&
       st==ESP_OTA_IMG_PENDING_VERIFY){
      // Boot + display + BLE survived 10 s: cancel rollback.
      esp_ota_mark_app_valid_cancel_rollback();
      Serial.println("OTA image marked valid, rollback cancelled");
    }
  }
  int rpm=curRpm(now);
  return live.navActive || speed>3 || rpm>3000;
}
// OTA|BEGIN|size|sha256hex|vX.Y.Z ; OTA|DATA|base64 ; OTA|END ; OTA|ABORT
// Writes inactive slot only; boot partition switches only after size +
// SHA256 + image validation pass. Caller holds mtx.
static void handleOtaLine(const std::string& line,bool viaWifi=false){
  uint32_t now=millis();
  if(line=="OTA|VERSION"){
    snprintf(otaMsg,sizeof(otaMsg),"OTA|VER|%s",FW_VERSION);
    otaReply(otaMsg); return;
  }
  if(line.rfind("OTA|BEGIN|",0)==0){
    std::vector<std::string> f; size_t pos=0;
    while(true){ size_t sep=line.find('|',pos);
      f.push_back(line.substr(pos,sep==std::string::npos?std::string::npos:sep-pos));
      if(sep==std::string::npos) break; pos=sep+1; }
    const esp_partition_t* next=esp_ota_get_next_update_partition(nullptr);
    if(f.size()<5){ otaReply("OTA|ERR|bad-begin"); return; }
    if(!next){ otaReply("OTA|ERR|no-ota-slot-flash-partitions-first"); return; }
    if(otaRiding(now)){ otaReply("OTA|ERR|park-first-nav-or-moving"); return; }
    uint32_t size=(uint32_t)strtoul(f[2].c_str(),nullptr,10);
    if(!ota.begin(size,f[3],f[4],FW_VERSION,next->size,false)){
      otaReply("OTA|ERR|rejected-size-hash-or-version"); return; }
    if(!Update.begin(size,U_FLASH)){
      ota.abort(); otaReply("OTA|ERR|begin-failed"); return; }
    mbedtls_sha256_init(&otaSha);
    mbedtls_sha256_starts(&otaSha,0);
    otaRawWifi=viaWifi;
    snprintf(otaMsg,sizeof(otaMsg),"OTA|READY|%s",next->label);
    otaReply(otaMsg);
  } else if(line.rfind("OTA|DATA|",0)==0){
    if(ota.state!=OtaState::Receiving){ otaReply("OTA|ERR|not-receiving"); return; }
    static uint8_t buf[6144]; size_t outLen=0;
    std::string b64=line.substr(9);
    if(mbedtls_base64_decode(buf,sizeof(buf),&outLen,
        (const unsigned char*)b64.c_str(),b64.size())!=0 || outLen==0){
      Update.abort(); ota.state=OtaState::Failed; otaFailedAt=now; otaReply("OTA|ERR|bad-chunk"); return; }
    if(!ota.acceptChunk((uint32_t)outLen)){
      Update.abort(); otaReply("OTA|ERR|overflow"); return; }
    mbedtls_sha256_update(&otaSha,buf,outLen);
    if(Update.write(buf,outLen)!=outLen){
      Update.abort(); ota.state=OtaState::Failed; otaFailedAt=now; otaReply("OTA|ERR|write"); return; }
    if(ota.percent()%10==0){
      snprintf(otaMsg,sizeof(otaMsg),"OTA|PROGRESS|%d",ota.percent());
      otaReply(otaMsg);
    }
  } else if(line=="OTA|END"){
    if(ota.state!=OtaState::Receiving){ otaReply("OTA|ERR|not-receiving"); return; }
    uint8_t digest[32]; mbedtls_sha256_finish(&otaSha,digest);
    mbedtls_sha256_free(&otaSha);
    char hex[65]; for(int i=0;i<32;i++) snprintf(hex+i*2,3,"%02X",digest[i]);
    bool hashOk = ota.sha256==hex;
    if(!ota.finish(hashOk)){ Update.abort(); otaFailedAt=now;
      otaReply(hashOk?"OTA|ERR|size-mismatch":"OTA|ERR|hash-mismatch"); return; }
    if(!Update.end(true)){ ota.state=OtaState::Failed; otaFailedAt=now;
      otaReply("OTA|ERR|image-invalid"); return; }
    otaRawWifi=false;
    snprintf(otaMsg,sizeof(otaMsg),"OTA|OK|%s",ota.version.c_str());
    otaReply(otaMsg);
    otaRebootAt=now+2000;
  } else if(line=="OTA|ABORT"){
    if(ota.state==OtaState::Receiving) Update.abort();
    otaRawWifi=false; ota.abort(); otaReply("OTA|ABORTED");
  }
}
static void handlePhoneLine(const std::string& line,bool viaWifi){
  uint32_t now=millis();
  xSemaphoreTake(mtx,portMAX_DELAY);
  if(line.rfind("OTA|",0)==0){ handleOtaLine(line,viaWifi); xSemaphoreGive(mtx); return; }
  NavUpdate nav;
  if(parseNavLine(line,nav)){
    if(nav.clear){ live.navActive=false; }
    else { live.nav=nav; live.navActive=true; live.navMs=now; }
  } else if(line=="ROUTE|BEGIN"){ live.route.clear();
  } else if(line=="ROUTE|END"){ /* geometry complete */
  } else if(line.rfind("ROUTE|",0)==0){
    std::string rest=line.substr(6); size_t pos=0;
    while(pos<rest.size() && live.route.size()<64){
      size_t sep=rest.find(';',pos);
      std::string pt=rest.substr(pos,sep==std::string::npos?std::string::npos:sep-pos);
      size_t comma=pt.find(',');
      if(comma!=std::string::npos)
        live.route.push_back({(float)atof(pt.substr(0,comma).c_str()),
                              (float)atof(pt.substr(comma+1).c_str())});
      if(sep==std::string::npos) break; pos=sep+1;
    }
  } else if(line=="SET|wifiap=1" || line=="SET|transport=wifi" || line=="SET|transport=auto"){
    xSemaphoreGive(mtx); startWifiTransport(); xSemaphoreTake(mtx,portMAX_DELAY);
  } else if(line=="SET|wifiap=0" || line=="SET|transport=ble"){
    xSemaphoreGive(mtx); stopWifiTransport(); xSemaphoreTake(mtx,portMAX_DELAY);
  } else if(line.rfind("SET|",0)==0){
    std::string addr; Settings before=cfg;
    if(parseSetLine(line,cfg,&addr)){
      if(!addr.empty()) obdAddr=addr.c_str();
      pulseRpm.setPulsesPerRev(pulsesPerRev(cfg));
      saveSettings();
      Serial.printf("SET applied mode=%s theme=%u\n",modeName(cfg.mode),cfg.themeMode);
    } else cfg=before;
  } else if(line.rfind("PAIR|",0)==0){
    std::string v=trimmed(line.substr(5));
    if(v==pairPin || v==pairToken){ paired=true; saveSettings();
      Serial.println("Paired via app"); }
  } else if(line.rfind("WEATHER|",0)==0){
    // WEATHER|31|RAIN|12000
    std::vector<std::string> f; size_t pos=0;
    while(true){ size_t sep=line.find('|',pos);
      f.push_back(line.substr(pos,sep==std::string::npos?std::string::npos:sep-pos));
      if(sep==std::string::npos) break; pos=sep+1; }
    if(f.size()>1) live.weatherC=atoi(f[1].c_str());
    if(f.size()>2) strncpy(live.weatherText,f[2].c_str(),sizeof(live.weatherText)-1);
    if(f.size()>3) live.weatherDistM=atoi(f[3].c_str());
  } else if(line.rfind("COMPASS|",0)==0){
    int deg=atoi(line.substr(8).c_str()); live.compassDeg=deg;
    size_t sep=line.find('|',8);
    if(sep!=std::string::npos)
      strncpy(live.compassTxt,line.substr(sep+1,3).c_str(),sizeof(live.compassTxt)-1);
  } else if(line.rfind("LEAN|",0)==0){
    live.leanDeg=atoi(line.substr(5).c_str());
  } else if(line.rfind("TIME|",0)==0){
    int h=0,m=0;
    if(sscanf(line.c_str(),"TIME|%d:%d",&h,&m)==2)
      live.minuteOfDay=(h%24)*60+(m%60);
  } else if(line.rfind("NIGHT|",0)==0){
    live.phoneNight=(line.size()>6 && line[6]=='1');
    live.phoneNightKnown=true;
  } else {
    Alert a;
    if(parseAlertLine(line,a)){ live.alert=a; live.alertMs=now; }
  }
  xSemaphoreGive(mtx);
}
class NavCharCb : public NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic* c, NimBLEConnInfo&) override {
    // Accumulate across MTU-sized writes until newline (long OTA lines).
    static std::string pending;
    pending += c->getValue();
    size_t nl;
    while((nl=pending.find('\n'))!=std::string::npos){
      std::string line=trimmed(pending.substr(0,nl));
      pending.erase(0,nl+1);
      if(!line.empty()) handlePhoneLine(line);
    }
    if(pending.size()>16384) pending.clear();
  }
};
class ServerCb : public NimBLEServerCallbacks {
  void onConnect(NimBLEServer*, NimBLEConnInfo&) override {
    live.phoneConnected=true; Serial.println("Phone connected");
    NimBLEDevice::startAdvertising();  // stay discoverable for ELM/app
  }
  void onDisconnect(NimBLEServer*, NimBLEConnInfo&, int) override {
    live.phoneConnected=false; Serial.println("Phone disconnected");
    NimBLEDevice::startAdvertising();
  }
};
static void startPhoneBle(){
  NimBLEDevice::init(BLE_NAME);
  NimBLEDevice::setPower(ESP_PWR_LVL_P9);
  NimBLEServer* server=NimBLEDevice::createServer();
  server->setCallbacks(new ServerCb());
  NimBLEService* svc=server->createService(NAV_SERVICE_UUID);
  NimBLECharacteristic* nav=svc->createCharacteristic(
    NAV_CHAR_UUID,NIMBLE_PROPERTY::WRITE|NIMBLE_PROPERTY::WRITE_NR);
  nav->setCallbacks(new NavCharCb());
  statusChar=svc->createCharacteristic(
    STATUS_CHAR_UUID,NIMBLE_PROPERTY::READ|NIMBLE_PROPERTY::NOTIFY);
  svc->start();
  NimBLEAdvertising* adv=NimBLEDevice::getAdvertising();
  adv->addServiceUUID(NAV_SERVICE_UUID);
  adv->setName(BLE_NAME);
  adv->start();
  Serial.println("BLE advertising MotoGauge");
}

// ---------------- ELM327 BLE (central) ----------------
static NimBLEClient* elmClient=nullptr;
static NimBLERemoteCharacteristic* elmWrite=nullptr;
static std::string elmBuf;
static volatile bool elmPrompt=false;
static void elmNotify(NimBLERemoteCharacteristic*,uint8_t*data,size_t len,bool){
  for(size_t i=0;i<len;i++){ char ch=(char)data[i];
    if(ch=='>') elmPrompt=true; else elmBuf+=ch; }
  if(elmBuf.size()>2048) elmBuf.erase(0,elmBuf.size()-2048);
}
static bool elmSend(const char*cmd,std::string&reply,uint32_t timeoutMs=2500){
  if(!elmWrite) return false;
  elmBuf.clear(); elmPrompt=false;
  std::string c=std::string(cmd)+"\r";
  if(!elmWrite->writeValue((uint8_t*)c.data(),c.size(),false)) return false;
  uint32_t t0=millis();
  while(millis()-t0<timeoutMs && !elmPrompt) vTaskDelay(pdMS_TO_TICKS(10));
  reply=elmBuf;
  return elmPrompt;
}
static bool looksLikeElm(const NimBLEAdvertisedDevice* d){
  if(obdAddr.length()>0 && d->getAddress().toString()==std::string(obdAddr.c_str()))
    return true;
  std::string n=upperOf(d->getName());
  return n.find("OBD")!=std::string::npos || n.find("ELM")!=std::string::npos ||
         n.find("VLINK")!=std::string::npos || n.find("V-LINK")!=std::string::npos ||
         n.find("IOS-VLINK")!=std::string::npos || n.find("CARISTA")!=std::string::npos;
}
static NimBLEAddress elmFoundAddr; static volatile bool elmFound=false;
class ScanCb : public NimBLEScanCallbacks {
  void onResult(const NimBLEAdvertisedDevice* d) override {
    if(looksLikeElm(d)){ elmFoundAddr=d->getAddress(); elmFound=true;
      NimBLEDevice::getScan()->stop(); }
  }
};
static bool elmConnect(){
  live.elmScanning=true; elmFound=false;
  NimBLEScan* scan=NimBLEDevice::getScan();
  scan->setScanCallbacks(new ScanCb(),false);
  scan->setActiveScan(true); scan->setInterval(100); scan->setWindow(80);
  scan->start(6000,false);
  live.elmScanning=false;
  if(!elmFound) return false;
  if(!elmClient) elmClient=NimBLEDevice::createClient();
  if(!elmClient->connect(elmFoundAddr)) return false;
  elmWrite=nullptr; bool subscribed=false;
  for(auto* svc: elmClient->getServices(true)){
    for(auto* ch: svc->getCharacteristics(true)){
      if(!elmWrite && (ch->canWrite()||ch->canWriteNoResponse())) elmWrite=ch;
      if(ch->canNotify()||ch->canIndicate()){
        if(ch->subscribe(true,elmNotify)) subscribed=true;
      }
    }
  }
  if(!elmWrite||!subscribed){ elmClient->disconnect(); return false; }
  std::string r;
  elmSend("ATZ",r,4000); elmSend("ATE0",r); elmSend("ATL0",r);
  elmSend("ATS0",r); elmSend("ATH0",r); elmSend("ATSP0",r,4000);
  live.elmConnected=true;
  Serial.printf("ELM connected %s\n",elmFoundAddr.toString().c_str());
  return true;
}
static void elmTask(void*){
  int cycle=0, failStreak=0;
  bool coolUnsupported=false, oilUnsupported=false;
  for(;;){
    if(cfg.mode!=InputMode::Obd2){ vTaskDelay(pdMS_TO_TICKS(500)); continue; }
    if(!live.elmConnected){
      if(!elmConnect()){ vTaskDelay(pdMS_TO_TICKS(4000)); continue; }
      failStreak=0;
    }
    std::string r; uint32_t now=millis(); bool ok=false;
    if(elmSend("010C",r)){
      int v; if(parseRpmReply(r,v)){ xSemaphoreTake(mtx,portMAX_DELAY);
        live.rpm=v; live.rpmMs=now; xSemaphoreGive(mtx); ok=true; }
      else if(classifyReply(r,"410C",true)==ElmClass::NoData) ok=true;
    }
    if(cycle%2==0 && elmSend("010D",r)){ int v;
      if(parseSpeedReply(r,v)){ xSemaphoreTake(mtx,portMAX_DELAY);
        live.speed=v; live.speedMs=millis(); xSemaphoreGive(mtx); } }
    if(cycle%10==5 && !coolUnsupported && elmSend("0105",r)){ int v;
      if(parseTempReply(r,"4105",v)){ xSemaphoreTake(mtx,portMAX_DELAY);
        live.coolant=v; live.coolMs=millis(); xSemaphoreGive(mtx); }
      else if(classifyReply(r,"4105",true)==ElmClass::NoData) coolUnsupported=true; }
    if(cycle%10==7 && !oilUnsupported && elmSend("015C",r)){ int v;
      if(parseTempReply(r,"415C",v)){ xSemaphoreTake(mtx,portMAX_DELAY);
        live.oil=v; live.oilMs=millis(); xSemaphoreGive(mtx); }
      else if(classifyReply(r,"415C",true)==ElmClass::NoData) oilUnsupported=true; }
    if(cycle%10==9 && elmSend("ATRV",r)){ float v;
      if(parseVoltageReply(r,v)){ xSemaphoreTake(mtx,portMAX_DELAY);
        live.volt=v; live.voltMs=millis(); xSemaphoreGive(mtx); } }
    cycle++;
    if(ok) failStreak=0;
    else if(++failStreak>=5){
      live.elmConnected=false; elmWrite=nullptr;
      if(elmClient&&elmClient->isConnected()) elmClient->disconnect();
      Serial.println("ELM lost, will rescan");
      vTaskDelay(pdMS_TO_TICKS(2000));
    }
    vTaskDelay(pdMS_TO_TICKS(60));
  }
}

// ---------------- BOOT button ----------------
static void pollButton(uint32_t now){
  static bool down=false; static uint32_t downMs=0;
  bool isDown=digitalRead(0)==LOW;
  if(isDown&&!down){ down=true; downMs=now; }
  if(!isDown&&down){
    down=false; uint32_t held=now-downMs;
    if(screen==Screen::Pairing){ screen=Screen::Tach; return; }
    if(held>=700){ screen=live.navActive?Screen::Nav:Screen::Tach; }
    else {
      // Tach -> Temps -> Battery -> Weather -> Tach (nav auto only)
      switch(screen){
        case Screen::Tach: screen=Screen::Temps; break;
        case Screen::Temps: screen=Screen::Battery; break;
        case Screen::Battery: screen=Screen::Weather; break;
        case Screen::Weather: screen=Screen::Tach; break;
        case Screen::Nav: screen=Screen::Temps; break;
        default: screen=Screen::Tach; break;
      }
    }
    Serial.printf("BOOT held=%u screen=%d\n",(unsigned)held,(int)screen);
  }
}

// ---------------- Setup / loop ----------------
void setup(){
  Serial.begin(115200);
  bootMs=millis();
  mtx=xSemaphoreCreateMutex();
  loadSettings();
  pinMode(0,INPUT_PULLUP);
  pinMode(PIN_PULSE,INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(PIN_PULSE),pulseIsr,FALLING);
  tft.init(); tft.setRotation(0);
  spr.setPsram(true); spr.setColorDepth(16);
  if(!spr.createSprite(240,240)) Serial.println("Sprite alloc FAILED");
  startPhoneBle();
  xTaskCreatePinnedToCore(elmTask,"elm",8192,nullptr,1,nullptr,0);
  xTaskCreatePinnedToCore(wifiTask,"wifi",6144,nullptr,1,nullptr,0);
  if(!paired) screen=Screen::Pairing;
  Serial.printf("MotoGauge %s ready. Pair PIN %s\n",FW_VERSION,pairPin);
}
void loop(){
  uint32_t now=millis();
  pollButton(now);
  if(Serial.available()){ char ch=Serial.read();
    if(ch=='n'||ch=='N'){ // serial fallback if BOOT button is dead
      screen = screen==Screen::Tach?Screen::Temps:
               screen==Screen::Temps?Screen::Battery:
               screen==Screen::Battery?Screen::Weather:Screen::Tach;
    } else if(ch=='h'||ch=='H') screen=Screen::Tach;
    else if(ch=='p'||ch=='P') screen=Screen::Pairing;
  }
  // stale nav clears; nav auto-appears / returns to tach
  if(live.navActive && now-live.navMs>NAV_STALE_MS) live.navActive=false;
  static bool wasNav=false;
  if(live.navActive&&!wasNav&&screen!=Screen::Pairing) screen=Screen::Nav;
  if(!live.navActive&&wasNav&&screen==Screen::Nav) screen=Screen::Tach;
  wasNav=live.navActive;
  // engine temp warning interrupt (once per excursion)
  static bool tempWarned=false;
  int oil=fresh(live.oilMs,now)?live.oil:-999;
  if(oil>=115&&!tempWarned){ tempWarned=true;
    live.alert=Alert(); live.alert.kind=AlertKind::TempWarning;
    live.alertMs=now; }
  if(oil>-900&&oil<110) tempWarned=false;

  int rpm=curRpm(now);
  bool interrupt = live.alert.kind!=AlertKind::None &&
                   now-live.alertMs < (live.alert.kind==AlertKind::Call?30000:6000);
  bool otaScreen = ota.state==OtaState::Receiving||ota.state==OtaState::Verifying||
     ota.state==OtaState::ReadyReboot||
     (ota.state==OtaState::Failed && now-bootMs>1400);
  // Change-only redraw: pushing the full 240x240 sprite every loop made
  // the panel flicker/tear (slow SPI frame vs panel scan), worst on the
  // static pairing screen. Hash everything visible; redraw+push only
  // when it changes. Animated bits (boot sweep, shift/imminent flash)
  // enter the hash as time buckets so they still animate.
  uint32_t sig=2166136261u;
  auto mix=[&](uint32_t v){ sig=(sig^v)*16777619u; };
  auto mixStr=[&](const char* s){ while(*s) mix((uint8_t)*s++); };
  mix((uint32_t)screen); mix(nightNow()?1:0); mix(paired?1:0);
  mix((uint32_t)(rpm<0?-1:rpm/10));
  mix((uint32_t)live.speed); mix((uint32_t)live.coolant); mix((uint32_t)live.oil);
  mix((uint32_t)(live.volt*10)); mix((uint32_t)live.weatherC);
  mix((uint32_t)live.weatherDistM); mix((uint32_t)live.compassDeg);
  mix((uint32_t)live.leanDeg); mixStr(live.weatherText); mixStr(live.compassTxt);
  mix(fresh(live.rpmMs,now)?1:0); mix(fresh(live.coolMs,now)?2:0);
  mix(fresh(live.oilMs,now)?4:0); mix(fresh(live.voltMs,now)?8:0);
  mix(fresh(live.speedMs,now,VALUE_STALE_MS)?16:0);
  mix(cfg.shiftRpm); mix(cfg.brightness); mix(cfg.themeMode); mix(cfg.navStyle);
  mix(cfg.arrowColor); mix(cfg.arcColor); mix(cfg.compassOn?1:0); mix(cfg.leanOn?2:0);
  mixStr(pairPin);
  if(now-bootMs<1400) mix((now-bootMs)/50);
  if(rpm>=cfg.shiftRpm) mix((now/250)%2);
  if(interrupt){ mix(0xA17E27); mix((uint32_t)live.alert.kind);
    mix((uint32_t)live.alert.distM); mixStr(live.alert.text); }
  if(otaScreen){ mix(0x07A); mix((uint32_t)ota.state); mix(ota.percent()); }
  if(screen==Screen::Nav||live.navActive){
    mix((uint32_t)live.nav.maneuver); mix((uint32_t)live.nav.next);
    mix((uint32_t)live.nav.distM); mix((uint32_t)live.nav.nextDistM);
    mix((uint32_t)live.nav.remainingM); mix((uint32_t)live.nav.etaMin);
    mix((uint32_t)live.nav.lane); mixStr(live.nav.road);
    mix((uint32_t)live.route.size());
    if(urgencyFor(live.nav.distM)==Urgency::Imminent) mix((now/300)%2);
  }
  static uint32_t lastSig=0; static bool haveFrame=false;
  if(!haveFrame||sig!=lastSig){
    haveFrame=true; lastSig=sig;
    if(otaScreen) drawOta();
    else if(now-bootMs<1400) drawBoot(now);
    else if(interrupt) drawInterrupt(now);
    else switch(screen){
      case Screen::Pairing: drawPairing(); break;
      case Screen::Nav: {
        bool useMap = cfg.navStyle==0 ||
          (cfg.navStyle==2 && live.nav.distM>300);
        if(useMap) drawNavMap(now,rpm); else drawNavArrow(now,rpm);
        break; }
      case Screen::Temps: drawTemps(now,rpm); break;
      case Screen::Battery: drawBattery(now,rpm); break;
      case Screen::Weather: drawWeather(now,rpm); break;
      default: drawTach(now,rpm); break;
    }
    spr.pushSprite(0,0);
  }
  // status notify 1 Hz
  static uint32_t lastStatus=0;
  if(statusChar&&live.phoneConnected&&now-lastStatus>1000){
    lastStatus=now;
    int speed=fresh(live.speedMs,now,VALUE_STALE_MS)?live.speed:-1;
    char buf[96];
    snprintf(buf,sizeof(buf),"ST|%d|%d|%d|%.1f|%d|%d",rpm,
      fresh(live.coolMs,now)?live.coolant:-999,
      fresh(live.oilMs,now)?live.oil:-999,
      live.volt,live.elmConnected?1:0,estimateGear(rpm,speed));
    statusChar->setValue(buf); statusChar->notify();
    if(wifiOn&&wifiClient&&wifiClient.connected()) wifiClient.println(buf);
  }
  delay(20);  // button/status stay responsive; display pushes on change only
}
