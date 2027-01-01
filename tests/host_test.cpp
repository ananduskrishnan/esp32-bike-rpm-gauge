// ESP32 Bike RPM Gauge v0.1.1 - host tests for gauge_logic.h
#include "../include/gauge_logic.h"
#include <cstdio>
#include <cmath>

static int g_pass = 0, g_fail = 0;
#define CHECK(cond) do { if (cond) g_pass++; else { g_fail++; \
  std::printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #cond); } } while (0)
#define CHECK_NEAR(a, b, tol) CHECK(std::fabs((a) - (b)) <= (tol))

using namespace gauge;

int main() {
  // ---- Settings validation / mode parse ----
  Settings d;
  CHECK(d.mode == InputMode::Obd2);
  CHECK_NEAR(pulsesPerRev(d), 1.0f, 0.001f);
  Settings bad; bad.pprX2 = 3; bad.shiftRpm = 100; bad.brightness = 250;
  bad.mode = (InputMode)9;
  Settings v = validated(bad);
  CHECK(v.pprX2 == 2 && v.shiftRpm == 3000 && v.brightness == 100);
  CHECK(v.mode == InputMode::Obd2);
  Settings hi; hi.shiftRpm = 9000; hi.brightness = 1; hi.pprX2 = 1;
  v = validated(hi);
  CHECK(v.shiftRpm == 7900 && v.brightness == 20 && v.pprX2 == 1);
  CHECK_NEAR(pulsesPerRev(v), 0.5f, 0.001f);
  InputMode m;
  CHECK(parseMode("obd2", m) && m == InputMode::Obd2);
  CHECK(parseMode("pulse", m) && m == InputMode::Pulse);
  CHECK(!parseMode("gps", m));
  CHECK(!parseMode("", m));

  // ---- ELM classify ----
  CHECK(classifyReply("410C1AF8\r>", "410C", true) == ElmClass::Ok);
  CHECK(classifyReply("41 0C 1A F8\r>", "410C", true) == ElmClass::Ok);
  CHECK(classifyReply("SEARCHING...\r410C1AF8\r>", "410C", true) == ElmClass::Ok);
  CHECK(classifyReply("SEARCHING...", "410C", false) == ElmClass::Timeout);
  CHECK(classifyReply("NO DATA\r>", "410C", true) == ElmClass::NoData);
  CHECK(classifyReply("UNABLE TO CONNECT\r>", "410C", true) == ElmClass::Unable);
  CHECK(classifyReply("7F0112\r>", "410C", true) == ElmClass::Negative);
  CHECK(classifyReply("7F0178\r>", "410C", true) == ElmClass::Timeout);
  CHECK(classifyReply("7F01\r>", "410C", true) == ElmClass::Error);
  CHECK(classifyReply("?\r>", nullptr, true) == ElmClass::Error);
  CHECK(classifyReply("OK\r>", nullptr, true) == ElmClass::Ok);
  CHECK(classifyReply("ELM327 v1.5\r>", nullptr, true) == ElmClass::Ok);
  CHECK(classifyReply("", "410C", false) == ElmClass::Timeout);
  CHECK(classifyReply("410D28\r>", "410C", true) == ElmClass::Error);
  // 7F then positive segment: positive wins
  CHECK(classifyReply("7F0112\r410C1AF8\r>", "410C", true) == ElmClass::Ok);
  CHECK(classifyReply("CAN ERROR\r>", "410C", true) == ElmClass::Error);

  // ---- PID parsing ----
  int rpm = -1, kmh = -1; float volt = 0;
  CHECK(parseRpmReply("410C1AF8\r>", rpm) && rpm == 1726);       // 0x1AF8/4
  CHECK(parseRpmReply("41 0C 14 50\r>", rpm) && rpm == 1300);    // Scram idle
  CHECK(parseRpmReply("SEARCHING...\r410C0000\r>", rpm) && rpm == 0);
  CHECK(parseRpmReply("014\r0:410C1AF8\r>", rpm) && rpm == 1726);
  CHECK(!parseRpmReply("NO DATA\r>", rpm));
  CHECK(!parseRpmReply("410C1A\r>", rpm));                        // short
  CHECK(!parseRpmReply("410C1AF\r>", rpm));                       // odd nibble
  CHECK(!parseRpmReply("410D28\r>", rpm));                        // wrong PID
  // marker inside payload must not match (anchored segments only)
  CHECK(!parseRpmReply("410D410C\r>", rpm));
  CHECK(parseSpeedReply("410D28\r>", kmh) && kmh == 40);
  CHECK(parseSpeedReply("41 0D 00\r>", kmh) && kmh == 0);
  CHECK(!parseSpeedReply("410C1AF8\r>", kmh));
  CHECK(parseVoltageReply("12.4V\r>", volt));
  CHECK_NEAR(volt, 12.4f, 0.01f);
  CHECK(parseVoltageReply("14.1\r>", volt));
  CHECK(!parseVoltageReply("NO DATA\r>", volt));
  CHECK(!parseVoltageReply("99.9V\r>", volt));
  int temp = -999;
  CHECK(parseTempReply("41057E\r>", "4105", temp) && temp == 86);
  CHECK(parseTempReply("415C84\r>", "415C", temp) && temp == 92);
  CHECK(parseTempReply("41 05 28\r>", "4105", temp) && temp == 0);
  CHECK(parseTempReply("4105FF\r>", "4105", temp) && temp == 215);
  CHECK(!parseTempReply("NO DATA\r>", "4105", temp));
  CHECK(!parseTempReply("415C84\r>", "4105", temp));  // wrong PID

  // ---- Pulse RPM ----
  PulseRpm p; p.setPulsesPerRev(1.0f);
  CHECK(p.rpm(1000) == 0);
  // 1300 rpm idle, 1 ppr -> period 46154 us
  for (int i = 0; i < 10; i++) p.feedPeriodUs(46154, 1000 + i * 46);
  CHECK(p.rpm(1500) > 1250 && p.rpm(1500) < 1350);
  CHECK(p.hasSignal(1500));
  CHECK(p.rpm(1500 + 701) == 0);            // timeout -> zero
  CHECK(!p.hasSignal(3000));
  // noise spike rejected
  PulseRpm p2; p2.setPulsesPerRev(1.0f);
  for (int i = 0; i < 10; i++) p2.feedPeriodUs(46154, i * 46);
  int before = p2.rpm(500);
  CHECK(!p2.feedPeriodUs(300, 510));        // <1500 us noise
  CHECK(!p2.feedPeriodUs(4000, 520));       // wild jump held (15000 rpm)
  CHECK(p2.rpm(530) == before);
  // sustained real jump accepted after strikes
  p2.feedPeriodUs(9231, 540); p2.feedPeriodUs(9231, 550);
  CHECK(p2.feedPeriodUs(9231, 560));        // 6500 rpm
  for (int i = 0; i < 12; i++) p2.feedPeriodUs(9231, 570 + i * 10);
  CHECK(p2.rpm(800) > 6000 && p2.rpm(800) < 7000);
  // 0.5 ppr (one spark per 2 rev): same period = double rpm
  PulseRpm p3; p3.setPulsesPerRev(0.5f);
  for (int i = 0; i < 10; i++) p3.feedPeriodUs(46154, i * 46);
  CHECK(p3.rpm(500) > 2550 && p3.rpm(500) < 2650);
  // 2 ppr at 6500 rpm: period 4615 us
  PulseRpm p4; p4.setPulsesPerRev(2.0f);
  for (int i = 0; i < 10; i++) p4.feedPeriodUs(4615, i * 5);
  CHECK(p4.rpm(200) > 6300 && p4.rpm(200) < 6700);
  p4.reset();
  CHECK(p4.rpm(200) == 0);

  // ---- Nav protocol ----
  NavUpdate n;
  CHECK(parseNavLine("NAV|LEFT|250|MG Road|12", n));
  CHECK(n.maneuver == Maneuver::Left && n.distM == 250 && n.etaMin == 12);
  CHECK(std::string(n.road) == "MG Road");
  CHECK(parseNavLine("NAV|CLEAR", n) && n.clear);
  CHECK(parseNavLine("NAV|UTURN|0||-1", n) && n.maneuver == Maneuver::UTurn);
  CHECK(parseNavLine("NAV|ROUNDABOUT|1200|NH 66|45", n));
  CHECK(n.distM == 1200);
  CHECK(!parseNavLine("NAV|FLY|10|X|1", n));
  CHECK(!parseNavLine("HELLO|LEFT|10", n));
  CHECK(!parseNavLine("NAV|LEFT", n));
  CHECK(!parseNavLine("", n));
  CHECK(parseNavLine("NAV|right|80|Side St|3", n) &&
        n.maneuver == Maneuver::Right);
  // long road truncated safely
  CHECK(parseNavLine("NAV|STRAIGHT|5000|" +
                     std::string(120, 'A') + "|9", n));
  CHECK(std::strlen(n.road) == 47);
  CHECK(formatDistance(250) == "250 m");
  CHECK(formatDistance(1200) == "1.2 km");
  CHECK(formatDistance(-1) == "--");
  CHECK(formatDistance(0) == "0 m");
  // maneuver round-trip
  for (int i = 0; i <= (int)Maneuver::Unknown; i++) {
    Maneuver mm;
    CHECK(maneuverFromName(maneuverName((Maneuver)i), mm) &&
          mm == (Maneuver)i);
  }

  std::printf("host_test: %d passed, %d failed\n", g_pass, g_fail);
  return g_fail ? 1 : 0;
}
// (extended checks are in tests/host_test2.cpp)
