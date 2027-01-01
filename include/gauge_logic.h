// ESP32 Bike RPM Gauge v0.1.2 - pure logic (host-testable, no Arduino deps)
#pragma once
#include <cstdint>
#include <cstring>
#include <cstdlib>
#include <cctype>
#include <string>
#include <vector>

namespace gauge {

// ---------- Settings ----------
enum class InputMode : uint8_t { Obd2 = 0, Pulse = 1 };

struct Settings {
  InputMode mode = InputMode::Obd2;   // Android app chooses; OBD2 default (car test)
  uint8_t pprX2 = 2;                  // pulses/rev x2: 1=0.5, 2=1, 4=2
  uint16_t shiftRpm = 6500;
  uint8_t brightness = 100;           // percent, software colour scaling (no BLK pin)
  uint8_t themeMode = 0;              // 0 auto(phone/time) 1 day 2 night 3 scheduled
  uint8_t navStyle = 2;               // 0 map 1 arrow 2 auto
  uint32_t arrowColor = 0xFFEA00;
  uint32_t arcColor = 0x00B8CC;
  bool compassOn = true;
  bool leanOn = true;
  uint16_t nightStartMin = 19 * 60;
  uint16_t nightEndMin = 6 * 60;
};

inline float pulsesPerRev(const Settings& s) { return s.pprX2 * 0.5f; }

inline Settings validated(Settings s) {
  if (s.mode != InputMode::Obd2 && s.mode != InputMode::Pulse)
    s.mode = InputMode::Obd2;
  if (s.pprX2 != 1 && s.pprX2 != 2 && s.pprX2 != 4) s.pprX2 = 2;
  if (s.shiftRpm < 3000) s.shiftRpm = 3000;
  if (s.shiftRpm > 7900) s.shiftRpm = 7900;
  if (s.brightness < 20) s.brightness = 20;
  if (s.brightness > 100) s.brightness = 100;
  if (s.themeMode > 3) s.themeMode = 0;
  if (s.navStyle > 2) s.navStyle = 2;
  if (s.nightStartMin >= 1440) s.nightStartMin = 19 * 60;
  if (s.nightEndMin >= 1440) s.nightEndMin = 6 * 60;
  return s;
}

inline bool parseMode(const std::string& v, InputMode& out) {
  if (v == "obd2" || v == "OBD2" || v == "0") { out = InputMode::Obd2; return true; }
  if (v == "pulse" || v == "PULSE" || v == "1") { out = InputMode::Pulse; return true; }
  return false;
}
inline const char* modeName(InputMode m) {
  return m == InputMode::Obd2 ? "OBD2" : "PULSE";
}

// ---------- ELM327 reply handling ----------
enum class ElmClass { Ok, NoData, Negative, Unable, Timeout, Error };

inline std::string upperOf(std::string s) {
  for (auto& c : s) c = (char)std::toupper((unsigned char)c);
  return s;
}
inline std::string trimmed(const std::string& s) {
  size_t a = 0, b = s.size();
  while (a < b && std::isspace((unsigned char)s[a])) a++;
  while (b > a && std::isspace((unsigned char)s[b - 1])) b--;
  return s.substr(a, b - a);
}
inline std::vector<std::string> linesOf(const std::string& s) {
  std::vector<std::string> out;
  std::string cur;
  for (char c : s) {
    if (c == '\r' || c == '\n') {
      if (!trimmed(cur).empty()) out.push_back(trimmed(cur));
      cur.clear();
    } else if (c != '>') cur += c;
  }
  if (!trimmed(cur).empty()) out.push_back(trimmed(cur));
  return out;
}

// Classify one ELM reply. expect = positive marker e.g. "410C", or nullptr
// for AT commands. SEARCHING... lines are ignored (protocol search in
// progress); a reply of only SEARCHING with no prompt is a timeout.
inline ElmClass classifyReply(const std::string& reply, const char* expect,
                              bool promptSeen) {
  bool positive = false, anySegment = false;
  int negCode = -1;
  for (auto line : linesOf(reply)) {
    std::string up = upperOf(line);
    if (up.find("SEARCHING") != std::string::npos) continue;
    if (up == "NO DATA") return ElmClass::NoData;
    if (up.find("UNABLE TO CONNECT") != std::string::npos)
      return ElmClass::Unable;
    if (up.find("BUS INIT") != std::string::npos &&
        up.find("ERROR") != std::string::npos) return ElmClass::Unable;
    if (up.find("ERROR") != std::string::npos || up == "?" ||
        up.find("STOPPED") != std::string::npos) return ElmClass::Error;
    anySegment = true;
    std::string flat;
    for (char c : up) if (c != ' ') flat += c;
    if (flat.size() > 2 && std::isxdigit((unsigned char)flat[0]) && flat[1] == ':')
      flat = flat.substr(2);
    if (flat.rfind("7F", 0) == 0) {
      if (flat.size() >= 6 && std::isxdigit((unsigned char)flat[4]) &&
          std::isxdigit((unsigned char)flat[5]))
        negCode = (int)std::strtol(flat.substr(4, 2).c_str(), nullptr, 16);
      else return ElmClass::Error;  // truncated negative
      continue;
    }
    if (expect && flat.rfind(expect, 0) == 0) positive = true;
    if (!expect && (up == "OK" || up.rfind("ELM", 0) == 0 ||
                    up.find("ISO") != std::string::npos ||
                    up.find("SAE") != std::string::npos ||
                    up.find("CAN") != std::string::npos ||
                    up.find("PROTOCOL") != std::string::npos))
      positive = true;
    if (!expect && flat.size() >= 1 && flat.size() <= 2 &&
        std::isxdigit((unsigned char)flat.back()))
      positive = true;  // ATDPN digit
  }
  if (positive) return ElmClass::Ok;
  if (negCode >= 0)
    return negCode == 0x78 ? ElmClass::Timeout : ElmClass::Negative;
  if (!anySegment) return promptSeen ? ElmClass::Error : ElmClass::Timeout;
  return expect ? ElmClass::Error
                : (promptSeen ? ElmClass::Ok : ElmClass::Timeout);
}

// Reassemble hex payload lines: strips SEARCHING, "N:" frame prefixes,
// spaces and the total-length line before numbered frames. Unnumbered
// multi-line replies keep '|' segment separators (multi-ECU).
inline std::string reassembleHex(const std::string& reply, bool& numbered) {
  numbered = false;
  std::string out;
  for (auto line : linesOf(reply)) {
    std::string up = upperOf(line);
    if (up.find("SEARCHING") != std::string::npos) continue;
    if (line.size() > 2 && std::isxdigit((unsigned char)line[0]) && line[1] == ':') {
      numbered = true;
      line = line.substr(2);
    }
    std::string flat;
    for (char c : line) if (c != ' ') flat += c;
    bool allHex = !flat.empty();
    for (char c : flat) if (!std::isxdigit((unsigned char)c)) allHex = false;
    if (!allHex) continue;
    if (!numbered && flat.size() <= 3 && out.empty() &&
        reply.find(':') != std::string::npos)
      continue;  // total-length line
    if (!out.empty() && !numbered) out += '|';
    out += upperOf(flat);
  }
  return out;
}

// Payload bytes after an anchored marker (e.g. "410C") in first segment.
inline bool payloadAfter(const std::string& reply, const char* marker,
                         uint8_t* out, int maxOut, int& nOut) {
  bool numbered;
  std::string flat = reassembleHex(reply, numbered);
  size_t pos = 0, mlen = std::strlen(marker);
  while (pos <= flat.size()) {
    size_t sep = flat.find('|', pos);
    std::string seg = flat.substr(pos, sep == std::string::npos
                                           ? std::string::npos : sep - pos);
    pos = (sep == std::string::npos) ? flat.size() + 1 : sep + 1;
    if (seg.rfind(marker, 0) != 0) continue;
    if ((seg.size() % 2) != 0) return false;
    nOut = 0;
    for (size_t i = mlen; i + 1 < seg.size() && nOut < maxOut; i += 2) {
      if (!std::isxdigit((unsigned char)seg[i]) ||
          !std::isxdigit((unsigned char)seg[i + 1])) break;
      out[nOut++] = (uint8_t)std::strtol(seg.substr(i, 2).c_str(), nullptr, 16);
    }
    return nOut > 0;
  }
  return false;
}

inline bool parseRpmReply(const std::string& reply, int& rpmOut) {
  uint8_t b[4]; int n = 0;
  if (!payloadAfter(reply, "410C", b, 4, n) || n < 2) return false;
  rpmOut = ((b[0] << 8) | b[1]) / 4;
  return rpmOut >= 0 && rpmOut <= 12000;
}
inline bool parseSpeedReply(const std::string& reply, int& kmhOut) {
  uint8_t b[4]; int n = 0;
  if (!payloadAfter(reply, "410D", b, 4, n) || n < 1) return false;
  kmhOut = b[0];
  return true;
}
// Temperature PIDs: 0105 coolant, 015C engine oil. Value = A - 40 degC.
inline bool parseTempReply(const std::string& reply, const char* marker,
                           int& tempCOut) {
  uint8_t b[4]; int n = 0;
  if (!payloadAfter(reply, marker, b, 4, n) || n < 1) return false;
  tempCOut = (int)b[0] - 40;
  return tempCOut >= -40 && tempCOut <= 215;
}
// ATRV reply like "12.4V" or "12.4"
inline bool parseVoltageReply(const std::string& reply, float& vOut) {
  for (auto line : linesOf(reply)) {
    std::string t = trimmed(line);
    if (t.empty() || !(std::isdigit((unsigned char)t[0]))) continue;
    char* end = nullptr;
    double v = std::strtod(t.c_str(), &end);
    if (end == t.c_str()) continue;
    if (v < 5.0 || v > 20.0) return false;
    vOut = (float)v;
    return true;
  }
  return false;
}

// ---------- Ignition pulse RPM ----------
class PulseRpm {
 public:
  void setPulsesPerRev(float ppr) { ppr_ = (ppr > 0.1f) ? ppr : 1.0f; }
  // Feed one measured period between pulses. Returns true if accepted.
  bool feedPeriodUs(uint32_t periodUs, uint32_t nowMs) {
    // Reject noise spikes: 8000 rpm at 2 ppr = 3750 us; 1500 us floor
    // still allows 20000 rpm at 2 ppr, so anything shorter is noise.
    if (periodUs < 1500) return false;
    float rpm = 60000000.0f / ((float)periodUs * ppr_);
    if (rpm > 12000.0f) return false;
    if (rpm_ > 400.0f && (rpm > rpm_ * 2.5f || rpm < rpm_ * 0.35f)) {
      // Single wild period (missed/extra pulse): hold, count strikes.
      if (++strikes_ < 3) return false;
      strikes_ = 0;  // sustained change is real (e.g. clutch dump)
    } else strikes_ = 0;
    rpm_ = (rpm_ <= 0.0f) ? rpm : rpm_ + 0.35f * (rpm - rpm_);
    lastMs_ = nowMs;
    return true;
  }
  // Current RPM; 0 once pulses stop (engine off / wire off).
  int rpm(uint32_t nowMs) const {
    if (rpm_ <= 0.0f) return 0;
    uint32_t timeout = 700;  // >2 periods even at 300 rpm, 0.5 ppr
    if ((uint32_t)(nowMs - lastMs_) > timeout) return 0;
    return (int)(rpm_ + 0.5f);
  }
  bool hasSignal(uint32_t nowMs) const { return rpm(nowMs) > 0; }
  void reset() { rpm_ = 0; strikes_ = 0; lastMs_ = 0; }

 private:
  float ppr_ = 1.0f;
  float rpm_ = 0.0f;
  uint32_t lastMs_ = 0;
  int strikes_ = 0;
};

// ---------- Phone navigation protocol ----------
// One UTF-8 line per BLE write:
//   NAV|<MANEUVER>|<dist_m>|<road>|<eta_min>
//   NAV|CLEAR
// MANEUVER: STRAIGHT SLIGHT_LEFT LEFT SHARP_LEFT UTURN SLIGHT_RIGHT
//           RIGHT SHARP_RIGHT ROUNDABOUT ARRIVE UNKNOWN
enum class Maneuver { Straight, SlightLeft, Left, SharpLeft, UTurn,
                      SlightRight, Right, SharpRight, Roundabout,
                      RampLeft, RampRight, MergeLeft, MergeRight,
                      Arrive, Unknown };

struct NavUpdate {
  bool clear = false;
  Maneuver maneuver = Maneuver::Unknown;
  int distM = -1;        // -1 unknown
  char road[48] = {0};
  int etaMin = -1;       // -1 unknown
  int remainingM = -1;
  Maneuver next = Maneuver::Unknown;
  int nextDistM = -1;
  int lane = -1;         // -1 none 0 keep straight 1 left lane 2 right lane
};

inline bool maneuverFromName(const std::string& n, Maneuver& out) {
  struct E { const char* name; Maneuver m; };
  static const E kTable[] = {
      {"STRAIGHT", Maneuver::Straight}, {"SLIGHT_LEFT", Maneuver::SlightLeft},
      {"LEFT", Maneuver::Left},         {"SHARP_LEFT", Maneuver::SharpLeft},
      {"UTURN", Maneuver::UTurn},       {"SLIGHT_RIGHT", Maneuver::SlightRight},
      {"RIGHT", Maneuver::Right},       {"SHARP_RIGHT", Maneuver::SharpRight},
      {"ROUNDABOUT", Maneuver::Roundabout}, {"RAMP_LEFT", Maneuver::RampLeft},
      {"RAMP_RIGHT", Maneuver::RampRight}, {"MERGE_LEFT", Maneuver::MergeLeft},
      {"MERGE_RIGHT", Maneuver::MergeRight}, {"ARRIVE", Maneuver::Arrive},
      {"UNKNOWN", Maneuver::Unknown}};
  for (auto& e : kTable)
    if (n == e.name) { out = e.m; return true; }
  return false;
}
inline const char* maneuverName(Maneuver m) {
  switch (m) {
    case Maneuver::Straight: return "STRAIGHT";
    case Maneuver::SlightLeft: return "SLIGHT_LEFT";
    case Maneuver::Left: return "LEFT";
    case Maneuver::SharpLeft: return "SHARP_LEFT";
    case Maneuver::UTurn: return "UTURN";
    case Maneuver::SlightRight: return "SLIGHT_RIGHT";
    case Maneuver::Right: return "RIGHT";
    case Maneuver::SharpRight: return "SHARP_RIGHT";
    case Maneuver::Roundabout: return "ROUNDABOUT";
    case Maneuver::RampLeft: return "RAMP_LEFT";
    case Maneuver::RampRight: return "RAMP_RIGHT";
    case Maneuver::MergeLeft: return "MERGE_LEFT";
    case Maneuver::MergeRight: return "MERGE_RIGHT";
    case Maneuver::Arrive: return "ARRIVE";
    default: return "UNKNOWN";
  }
}

inline bool parseNavLine(const std::string& raw, NavUpdate& out) {
  std::string s = trimmed(raw);
  if (s.rfind("NAV|", 0) != 0) return false;
  std::vector<std::string> f;
  size_t pos = 0;
  while (true) {
    size_t sep = s.find('|', pos);
    f.push_back(s.substr(pos, sep == std::string::npos ? std::string::npos
                                                       : sep - pos));
    if (sep == std::string::npos) break;
    pos = sep + 1;
  }
  out = NavUpdate();
  if (f.size() == 2 && f[1] == "CLEAR") { out.clear = true; return true; }
  if (f.size() < 3) return false;
  if (!maneuverFromName(upperOf(trimmed(f[1])), out.maneuver)) return false;
  out.distM = std::atoi(f[2].c_str());
  if (out.distM < 0) out.distM = -1;
  if (out.distM > 999000) out.distM = 999000;
  if (f.size() > 3) {
    std::string road = trimmed(f[3]);
    std::strncpy(out.road, road.c_str(), sizeof(out.road) - 1);
    out.road[sizeof(out.road) - 1] = 0;
  }
  if (f.size() > 4) {
    out.etaMin = std::atoi(f[4].c_str());
    if (out.etaMin < 0 || out.etaMin > 10000) out.etaMin = -1;
  }
  if (f.size() > 5) { out.remainingM = std::atoi(f[5].c_str());
    if (out.remainingM < 0) out.remainingM = -1; }
  if (f.size() > 6) maneuverFromName(upperOf(trimmed(f[6])), out.next);
  if (f.size() > 7) { out.nextDistM = std::atoi(f[7].c_str());
    if (out.nextDistM < 0) out.nextDistM = -1; }
  if (f.size() > 8) { out.lane = std::atoi(f[8].c_str());
    if (out.lane < 0 || out.lane > 2) out.lane = -1; }
  return true;
}

// "250 m", "1.2 km", "--"
inline std::string formatDistance(int distM) {
  if (distM < 0) return "--";
  if (distM < 1000) return std::to_string(distM) + " m";
  char buf[24];
  std::snprintf(buf, sizeof(buf), "%.1f km", distM / 1000.0);
  return buf;
}

// ---------- Gear estimate / urgency / layout ----------
inline int estimateGear(int rpm, int speedKmh) {
  if (rpm < 0 || speedKmh < 0) return -1;
  if (speedKmh < 3) return (rpm > 0 && rpm < 2500) ? 0 : -1;  // 0 = N
  if (rpm < 800) return -1;
  float ratio = (float)rpm / (float)speedKmh;  // Scram 411 approx bands
  if (ratio > 145) return 1;
  if (ratio > 112) return 2;
  if (ratio > 88) return 3;
  if (ratio > 70) return 4;
  return 5;
}
enum class Urgency { Far, Near, Imminent };
inline Urgency urgencyFor(int distM) {
  if (distM < 0 || distM > 500) return Urgency::Far;
  if (distM >= 150) return Urgency::Near;
  return Urgency::Imminent;
}
inline bool boxInsideCircle(int x, int y, int w, int h) {
  const int c = 120, r = 117;
  const int pts[4][2] = {{x,y},{x+w,y},{x,y+h},{x+w,y+h}};
  for (auto& p : pts) {
    int dx = p[0]-c, dy = p[1]-c;
    if (dx*dx + dy*dy > r*r) return false;
  }
  return true;
}
// Road name shown only if it fits fully at readable size (~9px/char).
inline bool roadNameFits(const char* road, int maxWidthPx) {
  if (!road || !road[0]) return false;
  return (int)std::strlen(road) * 9 <= maxWidthPx;
}
inline bool isNightScheduled(int minuteOfDay, const Settings& s) {
  if (minuteOfDay < 0) return false;
  if (s.nightStartMin <= s.nightEndMin)
    return minuteOfDay >= s.nightStartMin && minuteOfDay < s.nightEndMin;
  return minuteOfDay >= s.nightStartMin || minuteOfDay < s.nightEndMin;
}
// SET|key=value from app. Returns key handled; obdaddr copied to addrOut.
inline bool parseSetLine(const std::string& raw, Settings& s,
                         std::string* addrOut) {
  std::string t = trimmed(raw);
  if (t.rfind("SET|", 0) != 0) return false;
  std::string kv = t.substr(4);
  size_t eq = kv.find('=');
  if (eq == std::string::npos) return false;
  std::string k = trimmed(kv.substr(0, eq)), v = trimmed(kv.substr(eq+1));
  if (k == "mode") return parseMode(v, s.mode);
  if (k == "shift") { s.shiftRpm = (uint16_t)std::atoi(v.c_str()); }
  else if (k == "ppr") { float f = (float)std::atof(v.c_str());
    s.pprX2 = (f < 0.75f) ? 1 : (f > 1.5f ? 4 : 2); }
  else if (k == "bright") s.brightness = (uint8_t)std::atoi(v.c_str());
  else if (k == "theme") { std::string u = upperOf(v);
    s.themeMode = u=="DAY"?1:u=="NIGHT"?2:u=="SCHEDULED"?3:0; }
  else if (k == "navstyle") { std::string u = upperOf(v);
    s.navStyle = u=="MAP"?0:u=="ARROW"?1:2; }
  else if (k == "arrowcolor") s.arrowColor = (uint32_t)std::strtoul(v.c_str(),nullptr,16);
  else if (k == "arccolor") s.arcColor = (uint32_t)std::strtoul(v.c_str(),nullptr,16);
  else if (k == "compass") s.compassOn = (v != "0");
  else if (k == "lean") s.leanOn = (v != "0");
  else if (k == "nightstart" || k == "nightend") {
    int h=0,m=0; if (std::sscanf(v.c_str(),"%d:%d",&h,&m)!=2) return false;
    uint16_t mins = (uint16_t)((h%24)*60 + (m%60));
    if (k=="nightstart") s.nightStartMin=mins; else s.nightEndMin=mins;
  }
  else if (k == "obdaddr") { if (addrOut) *addrOut = v; return true; }
  else return false;
  s = validated(s);
  return true;
}
enum class AlertKind { None, Police, Hazard, Traffic, Camera, Call,
                       Music, TempWarning, WeatherWarning };
struct Alert { AlertKind kind = AlertKind::None; int distM = -1;
               char text[40] = {0}; };
inline bool parseAlertLine(const std::string& raw, Alert& out) {
  std::string t = trimmed(raw);
  auto fields = [&](const char* pfx, std::vector<std::string>& f)->bool{
    if (t.rfind(pfx,0)!=0) return false;
    size_t pos=0; while(true){ size_t sep=t.find('|',pos);
      f.push_back(t.substr(pos, sep==std::string::npos?std::string::npos:sep-pos));
      if(sep==std::string::npos) break; pos=sep+1; } return true; };
  std::vector<std::string> f;
  out = Alert();
  if (fields("ALERT|", f) && f.size()>=2) {
    std::string k=upperOf(trimmed(f[1]));
    out.kind = k=="POLICE"?AlertKind::Police:k=="HAZARD"?AlertKind::Hazard:
      k=="TRAFFIC"?AlertKind::Traffic:k=="CAMERA"?AlertKind::Camera:AlertKind::None;
    if (out.kind==AlertKind::None) return false;
    if (f.size()>2) out.distM=std::atoi(f[2].c_str());
    return true;
  }
  f.clear();
  if (fields("CALL|", f)) { out.kind=AlertKind::Call;
    if(f.size()>1) std::strncpy(out.text,trimmed(f[1]).c_str(),39); return true; }
  f.clear();
  if (fields("MUSIC|", f)) { out.kind=AlertKind::Music;
    if(f.size()>1) std::strncpy(out.text,trimmed(f[1]).c_str(),39); return true; }
  f.clear();
  if (fields("WWARN|", f)) { out.kind=AlertKind::WeatherWarning;
    if(f.size()>1) std::strncpy(out.text,trimmed(f[1]).c_str(),39);
    if(f.size()>2) out.distM=std::atoi(f[2].c_str()); return true; }
  return false;
}


// ---------- Pairing QR layout ----------
// Integer module scaling only: fractional scaling merges modules on the
// 240x240 panel and makes the code unscannable. Quiet zone is the QR
// standard 4 modules on every side, included in totalPx.
struct QrLayout { int scale; int quietModules; int totalPx; };
inline QrLayout qrLayout(int modules, int maxPx) {
  QrLayout q{1, 4, 0};
  if (modules <= 0 || maxPx <= 0) return q;
  int cells = modules + 2 * q.quietModules;
  q.scale = maxPx / cells;
  if (q.scale < 1) q.scale = 1;
  q.totalPx = cells * q.scale;
  return q;
}

// ---------- OTA update (pure state/validation, host-testable) ----------
inline bool parseVersion(const std::string& v, int out[3]) {
  std::string t = trimmed(v);
  if (!t.empty() && (t[0]=='v' || t[0]=='V')) t = t.substr(1);
  int a=-1,b=-1,c=-1; char extra=0;
  if (std::sscanf(t.c_str(), "%d.%d.%d%c", &a,&b,&c,&extra) != 3) return false;
  if (a<0||b<0||c<0||a>99||b>99||c>999) return false;
  out[0]=a; out[1]=b; out[2]=c; return true;
}
inline int compareVersion(const std::string& a, const std::string& b) {
  int x[3], y[3];
  if (!parseVersion(a,x) || !parseVersion(b,y)) return -2;
  for (int i=0;i<3;i++) if (x[i]!=y[i]) return x[i]<y[i]?-1:1;
  return 0;
}
inline bool isSha256Hex(const std::string& s) {
  if (s.size()!=64) return false;
  for (char ch : s) if (!std::isxdigit((unsigned char)ch)) return false;
  return true;
}
enum class OtaState { Idle, Receiving, Verifying, ReadyReboot, Failed };
struct OtaSession {
  OtaState state = OtaState::Idle;
  uint32_t total = 0, received = 0;
  std::string sha256, version;
  // Guards: parked only (no nav, speed 0/unknown-idle checked by caller
  // via riding flag), size fits inactive slot, hash format, no downgrade.
  bool begin(uint32_t size, const std::string& sha, const std::string& ver,
             const std::string& currentVer, uint32_t slotSize, bool riding) {
    if (state==OtaState::Receiving) return false;
    if (riding) return false;
    if (size==0 || size>slotSize) return false;
    if (!isSha256Hex(sha)) return false;
    if (compareVersion(ver, currentVer) < 0) return false;  // -1 downgrade, -2 bad
    total=size; received=0; sha256=upperOf(sha); version=ver;
    state=OtaState::Receiving; return true;
  }
  bool acceptChunk(uint32_t n) {
    if (state!=OtaState::Receiving || n==0) return false;
    if (received+n < received || received+n > total) { state=OtaState::Failed; return false; }
    received += n; return true;
  }
  int percent() const {
    if (!total) return 0;
    return (int)((uint64_t)received*100/total);
  }
  bool finish(bool hashMatches) {
    if (state!=OtaState::Receiving) return false;
    state = OtaState::Verifying;
    if (received!=total || !hashMatches) { state=OtaState::Failed; return false; }
    state = OtaState::ReadyReboot; return true;
  }
  void abort() { state=OtaState::Idle; total=received=0; sha256.clear(); }
};

}  // namespace gauge
