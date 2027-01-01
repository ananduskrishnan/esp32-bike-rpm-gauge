// ESP32 Bike RPM Gauge v0.1.1 - extended host tests
#include "../include/gauge_logic.h"
#include <cstdio>
#include <cmath>
static int g_pass=0,g_fail=0;
#define CHECK(c) do{ if(c) g_pass++; else {g_fail++; std::printf("FAIL %d %s\n",__LINE__,#c);} }while(0)
using namespace gauge;
int main(){
  // Extended nav: next, remaining, lane, merge/ramp
  NavUpdate n;
  CHECK(parseNavLine("NAV|LEFT|300|Beach Road|12|8400|MERGE_RIGHT|1200|2",n));
  CHECK(n.remainingM==8400 && n.next==Maneuver::MergeRight && n.nextDistM==1200 && n.lane==2);
  CHECK(parseNavLine("NAV|RAMP_LEFT|500||3|20000|STRAIGHT|2000|0",n));
  CHECK(n.maneuver==Maneuver::RampLeft && n.lane==0);
  CHECK(parseNavLine("NAV|ARRIVE|0||0|0|UNKNOWN|-1|-1",n));
  CHECK(parseNavLine("NAV|LEFT|-5|X|1",n) && n.distM==-1);
  CHECK(!parseNavLine("NAV|LEFT",n));
  CHECK(!parseNavLine("NAV||300",n));
  // Gear estimate
  CHECK(estimateGear(1300,0)==0);
  CHECK(estimateGear(4250,42)==3);
  CHECK(estimateGear(6000,30)==1);
  CHECK(estimateGear(5000,90)==5);
  CHECK(estimateGear(-1,50)==-1);
  CHECK(estimateGear(4250,-1)==-1);
  CHECK(estimateGear(0,0)==-1);
  // Urgency
  CHECK(urgencyFor(1200)==Urgency::Far);
  CHECK(urgencyFor(300)==Urgency::Near);
  CHECK(urgencyFor(70)==Urgency::Imminent);
  CHECK(urgencyFor(-1)==Urgency::Far);
  // Layout bounds
  CHECK(boxInsideCircle(60,60,120,40));
  CHECK(!boxInsideCircle(0,0,240,240));
  CHECK(!boxInsideCircle(10,10,50,20));
  // v0.1.1 round-clip regressions (240x240, r=117 safe circle):
  // pairing bottom "in app" box, map ETA box, interrupt label box.
  CHECK(boxInsideCircle(85,191,70,18));
  CHECK(!boxInsideCircle(35,199,170,18));  // old clipped pairing line
  CHECK(boxInsideCircle(45,189,150,18));
  CHECK(boxInsideCircle(32,80,176,24));
  CHECK(boxInsideCircle(45,166,150,24));
  CHECK(roadNameFits("Beach Road",150));
  CHECK(!roadNameFits("A Very Long Road Name That Will Not Fit",150));
  CHECK(!roadNameFits("",150));
  // SET parsing
  Settings s; std::string addr;
  CHECK(parseSetLine("SET|mode=pulse",s,&addr) && s.mode==InputMode::Pulse);
  CHECK(parseSetLine("SET|shift=6500",s,&addr) && s.shiftRpm==6500);
  CHECK(parseSetLine("SET|shift=99999",s,&addr) && s.shiftRpm==7900);
  CHECK(parseSetLine("SET|ppr=0.5",s,&addr) && s.pprX2==1);
  CHECK(parseSetLine("SET|ppr=2",s,&addr) && s.pprX2==4);
  CHECK(parseSetLine("SET|theme=day",s,&addr) && s.themeMode==1);
  CHECK(parseSetLine("SET|theme=night",s,&addr) && s.themeMode==2);
  CHECK(parseSetLine("SET|theme=scheduled",s,&addr) && s.themeMode==3);
  CHECK(parseSetLine("SET|theme=auto",s,&addr) && s.themeMode==0);
  CHECK(parseSetLine("SET|navstyle=map",s,&addr) && s.navStyle==0);
  CHECK(parseSetLine("SET|arrowcolor=FF8800",s,&addr) && s.arrowColor==0xFF8800);
  CHECK(parseSetLine("SET|compass=0",s,&addr) && !s.compassOn);
  CHECK(parseSetLine("SET|nightstart=19:30",s,&addr) && s.nightStartMin==1170);
  CHECK(parseSetLine("SET|obdaddr=AA:BB:CC:DD:EE:FF",s,&addr) && addr=="AA:BB:CC:DD:EE:FF");
  CHECK(!parseSetLine("SET|bogus=1",s,&addr));
  CHECK(!parseSetLine("HELLO",s,&addr));
  CHECK(!parseSetLine("SET|mode=banana",s,&addr));
  // Night schedule wrap
  Settings ns; ns.nightStartMin=19*60; ns.nightEndMin=6*60;
  CHECK(isNightScheduled(20*60,ns));
  CHECK(isNightScheduled(3*60,ns));
  CHECK(!isNightScheduled(12*60,ns));
  CHECK(!isNightScheduled(-1,ns));
  // Alerts
  Alert a;
  CHECK(parseAlertLine("ALERT|POLICE|800",a) && a.kind==AlertKind::Police && a.distM==800);
  CHECK(parseAlertLine("ALERT|CAMERA|400",a) && a.kind==AlertKind::Camera);
  CHECK(!parseAlertLine("ALERT|ALIEN|1",a));
  CHECK(parseAlertLine("CALL|Arundhathi",a) && a.kind==AlertKind::Call);
  CHECK(parseAlertLine("MUSIC|Song",a) && a.kind==AlertKind::Music);
  CHECK(parseAlertLine("WWARN|RAIN|12000",a) && a.kind==AlertKind::WeatherWarning);
  CHECK(!parseAlertLine("",a));
  // OBD error cases
  int rpm; CHECK(!parseRpmReply("",rpm));
  CHECK(classifyReply("STOPPED\r>","410C",true)==ElmClass::Error);
  CHECK(classifyReply("BUS INIT: ERROR\r>","410C",true)==ElmClass::Unable);
  std::printf("host_test2: %d passed, %d failed\n",g_pass,g_fail);
  return g_fail?1:0;
}
