// ESP32 Bike RPM Gauge v0.1.2 - extended host tests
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
  // v0.1.2 round-clip regressions (240x240, r=117 safe circle):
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
  // OTA validation/state
  {
    std::string sha(64,'a');
    OtaSession o;
    CHECK(o.begin(1000,sha,"v0.1.2","v0.1.2",0x400000,false));
    CHECK(o.acceptChunk(400) && o.percent()==40);
    CHECK(!o.acceptChunk(700));            // overflow -> Failed
    CHECK(o.state==OtaState::Failed);
    OtaSession o2;
    CHECK(!o2.begin(1000,sha,"v0.1.2","v0.1.2",0x400000,true));   // riding
    CHECK(!o2.begin(0,sha,"v0.1.2","v0.1.2",0x400000,false));     // size 0
    CHECK(!o2.begin(0x400001,sha,"v0.1.2","v0.1.2",0x400000,false)); // too big
    CHECK(!o2.begin(1000,"xyz","v0.1.2","v0.1.2",0x400000,false));   // bad hash
    CHECK(!o2.begin(1000,sha,"v0.1.0","v0.1.2",0x400000,false));     // downgrade
    CHECK(!o2.begin(1000,sha,"banana","v0.1.2",0x400000,false));     // bad version
    CHECK(o2.begin(1000,sha,"v0.1.2","v0.1.2",0x400000,false));      // reinstall ok
    CHECK(o2.acceptChunk(1000));
    CHECK(!o2.finish(false));              // hash mismatch
    OtaSession o3;
    CHECK(o3.begin(10,sha,"1.0.0","v0.1.2",0x400000,false));
    CHECK(o3.acceptChunk(10) && o3.finish(true));
    CHECK(o3.state==OtaState::ReadyReboot && o3.percent()==100);
    CHECK(compareVersion("v0.2.0","v0.1.9")==1);
    CHECK(isSha256Hex(sha) && !isSha256Hex(std::string(63,'a')));
  }
  // Pairing QR layout: integer scale, 4-module quiet zone, big modules.
  // Short addr|pin payload at ECC-M = version 2 = 25 modules.
  {
    QrLayout q=qrLayout(25,140);
    CHECK(q.quietModules==4 && q.scale==4 && q.totalPx==132);
    CHECK(q.totalPx<=140 && boxInsideCircle(120-q.totalPx/2,90-q.totalPx/2,q.totalPx,q.totalPx));
    QrLayout q2=qrLayout(33,140);  // version 4 fallback still >=3px
    CHECK(q2.scale==3 && q2.totalPx==123);
    QrLayout q3=qrLayout(0,156);
    CHECK(q3.scale==1 && q3.totalPx==0);
  }
  std::printf("host_test2: %d passed, %d failed\n",g_pass,g_fail);
  return g_fail?1:0;
}
