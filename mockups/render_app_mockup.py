#!/usr/bin/env python3
"""MotoGauge companion app mockup — original dark UI, Tripper-inspired mood only.
No Royal Enfield branding/logos/text. Supersampled PIL render.
Control spec: BOOT button (GPIO0) for now - short press next
screen, long press back to tachometer home (or navigation while
active), double press previous (optional). Navigation is
automatic: phone navigation active -> gauge switches to nav by
itself; navigation ends -> back to tachometer. BOOT cycle skips
nav while inactive: Tach -> Temps -> Battery -> Weather -> back.
Call, music, engine temp warning and weather warning
(rain/storm only) are interrupt only: never in BOOT cycle,
appear automatically, return to previous screen after
timeout/dismiss. Weather screen is a BOOT cycle stop;
weather warning is interrupt. Compass/lean are minimal
side indicators on the riding tachometer, toggleable in the
layout editor (full screens app-only); service/summary/
settings are app-only. Screen
order customisable in Settings (Button: BOOT GPIO0)."""
import math
from PIL import Image, ImageDraw, ImageFont

SS = 2
F = "/usr/share/fonts/truetype/noto/"
def font(name, size): return ImageFont.truetype(F + name, size * SS)
CB = lambda s: font("NotoSans-CondensedBold.ttf", s)
CM = lambda s: font("NotoSans-CondensedMedium.ttf", s)
SB = lambda s: font("NotoSans-SemiBold.ttf", s)
RG = lambda s: font("NotoSans-Regular.ttf", s)
MD = lambda s: font("NotoSans-Medium.ttf", s)

BG=(11,13,15); CARD=(23,27,31); CARD2=(29,34,40); LINE=(42,50,57)
TXT=(240,244,247); MUT=(148,160,170); DIM=(105,117,128)
CYAN=(34,211,238); GREEN=(52,211,153); AMBER=(251,191,36); RED=(248,113,113); BLUE=(96,165,250)

PW, PH = 360, 790          # phone size (final px)
GAP, PAD = 28, 28
SW = PAD*2 + PW*5 + GAP*4
SH = PAD*2 + PH + 44
img = Image.new("RGB", (SW*SS, SH*SS), (16,19,22))
d = ImageDraw.Draw(img)

def S(v): return v*SS
def rr(x,y,w,h,r,fill=None,outline=None,width=1):
    d.rounded_rectangle([S(x),S(y),S(x+w),S(y+h)], radius=S(r), fill=fill,
                        outline=outline, width=max(1,int(width*SS)))
def tx(x,y,s,f,fill=TXT,anchor="la"):
    d.text((S(x),S(y)), s, font=f, fill=fill, anchor=anchor)
def tw(s,f): return d.textlength(s, font=f)/SS
def line(x1,y1,x2,y2,fill=LINE,w=1): d.line([S(x1),S(y1),S(x2),S(y2)], fill=fill, width=max(1,int(w*SS)))
def circ(cx,cy,r,fill=None,outline=None,w=1):
    d.ellipse([S(cx-r),S(cy-r),S(cx+r),S(cy+r)], fill=fill, outline=outline, width=max(1,int(w*SS)))

def toggle(x,y,on):
    rr(x,y,44,24,12, fill=CYAN if on else (55,64,72))
    circ(x+(32 if on else 12), y+12, 9, fill=(8,20,24) if on else (200,208,215))
def chip(x,y,w,label,active=False,h=34):
    rr(x,y,w,h,h//2, fill=CYAN if active else CARD2, outline=None if active else LINE)
    tx(x+w/2,y+h/2,label,SB(13), fill=(8,20,24) if active else MUT, anchor="mm")
def button(x,y,w,label,primary=True,h=48):
    rr(x,y,w,h,14, fill=CYAN if primary else CARD2, outline=None if primary else LINE)
    tx(x+w/2,y+h/2,label,SB(15), fill=(8,20,24) if primary else TXT, anchor="mm")
def card(x,y,w,h): rr(x,y,w,h,18, fill=CARD, outline=LINE)
def label(x,y,s): tx(x,y,s,CB(13),fill=DIM)   # small caps-ish section label (pre-uppercased)

def smooth_arrow(cx,cy,size,color,flip=False):
    """Tripper-style left-turn arrow silhouette: thick vertical shaft,
    quarter-circle outer bend, large triangular head, sharp tip,
    notched back. Same geometry as gauge mockups."""
    s = -1 if flip else 1
    def P(px,py): return (cx + s*px*size, cy + py*size)
    outline=[P(-0.98,-0.31),P(-0.30,-0.82),P(-0.30,-0.52)]
    for i in range(1,25):
        a=math.radians(-90+90*i/24)
        outline.append(P(0.05+0.42*math.cos(a), -0.10+0.42*math.sin(a)))
    outline+=[P(0.47,0.62),P(0.05,0.62),P(0.05,-0.10),P(-0.30,-0.10),P(-0.30,0.20)]
    d.polygon([(S(px),S(py)) for px,py in outline], fill=color)

def gauge(cx,cy,r,rpm_frac=0.53,arrow=True,mini=False):
    circ(cx,cy,r,fill=(5,7,9),outline=(52,61,69),w=2)
    aw=max(5,r*0.075)
    box=[S(cx-r+aw),S(cy-r+aw),S(cx+r-aw),S(cy+r-aw)]
    # RPM arc: 140deg -> 400deg (through top), smooth
    d.arc(box,140,400,fill=(45,54,62),width=int(aw*SS))
    d.arc(box,140,140+260*rpm_frac,fill=(38,164,184),width=int(aw*SS))
    d.arc(box,140+260*0.8125,400,fill=(120,45,45),width=int(aw*SS))  # red zone track
    # bottom split half-arcs: temp left (94..132), battery right (48..86), fill centre-out
    d.arc(box,94,132,fill=(45,54,62),width=int(aw*SS))
    d.arc(box,94,94+38*0.62,fill=(62,150,108),width=int(aw*SS))
    d.arc(box,48,86,fill=(45,54,62),width=int(aw*SS))
    d.arc(box,86-38*0.78,86,fill=(62,150,108),width=int(aw*SS))
    # side-gap icons: thermometer left, battery right
    for ang,kind in ((136,'temp'),(44,'bat')):
        a=math.radians(ang); ix=cx+(r-aw*0.1)*math.cos(a); iy=cy+(r-aw*0.1)*math.sin(a)
        # pull icons slightly inside
        ix=cx+(r-aw*1.5)*math.cos(a); iy=cy+(r-aw*1.5)*math.sin(a)
        if kind=='temp':
            rr(ix-2.5,iy-9,5,13,2.5,outline=AMBER,width=1.6); circ(ix,iy+6,4.5,fill=AMBER)
        else:
            rr(ix-9,iy-5,16,10,2.5,outline=GREEN,width=1.6); rr(ix+7,iy-2.5,3,5,1,fill=GREEN)
            rr(ix-7,iy-3,10,6,1.5,fill=GREEN)
    if arrow and not mini:
        smooth_arrow(cx,cy-r*0.34,r*0.34,AMBER)
        tx(cx,cy+r*0.22,"300 m",CB(int(r*0.30)),anchor="mm")
        tx(cx,cy+r*0.46,"Beach Road",MD(int(r*0.115)),fill=MUT,anchor="mm")
    elif mini:
        # stylised route
        pts=[(cx-r*0.45,cy+r*0.45),(cx-r*0.45,cy-r*0.05),(cx+r*0.25,cy-r*0.05),(cx+r*0.25,cy-r*0.45)]
        d.line([(S(px),S(py)) for px,py in pts],fill=BLUE,width=int(6*SS),joint="curve")
        circ(cx-r*0.45,cy+r*0.45,7,fill=TXT)
        tx(cx,cy+r*0.62,"ETA 12:42 · 8.4 km",MD(int(r*0.11)),fill=MUT,anchor="mm")
    # no temp/battery numbers on gauge preview: icons + arcs only

def phone(idx,title):
    x=PAD+idx*(PW+GAP); y=PAD
    rr(x,y,PW,PH,36,fill=BG,outline=(58,68,77),width=2)
    # status bar
    tx(x+24,y+16,"14:52",SB(13),fill=MUT)
    for i in range(4): rr(x+PW-78+i*9,y+24-i*3,5,4+i*3,1,fill=MUT)
    rr(x+PW-38,y+16,24,12,3,outline=MUT,width=1); rr(x+PW-36,y+18,16,8,2,fill=GREEN)
    circ(x+PW/2,y+22,5,fill=(30,36,42))
    tx(x+PW/2,y+PH+16,title,CB(17),fill=MUT,anchor="ma")
    return x,y

def header(x,y,kicker,title):
    tx(x+24,y+52,kicker,CB(13),fill=CYAN)
    tx(x+24,y+70,title,CB(34))
    return y+118

# ---------- 1 HOME / CONNECT ----------
x,y=phone(0,"1 · HOME / CONNECT")
cy=header(x,y,"MOTOGAUGE","YOUR GAUGE")
card(x+20,cy,PW-40,150)
gauge(x+92,cy+75,58,arrow=False)
tx(x+168,cy+26,"MotoGauge",SB(19))
circ(x+174,cy+58,5,fill=GREEN); tx(x+186,cy+50,"Connected · Bluetooth",MD(13),fill=GREEN)
tx(x+168,cy+76,"Auto-connect on",RG(13),fill=MUT)
tx(x+168,cy+100,"Firmware v0.1.0",RG(13),fill=DIM)
cy+=166
button(x+20,cy,(PW-52)//2,"Scan QR to pair")
button(x+32+(PW-52)//2,cy,(PW-52)//2,"Enter PIN",primary=False)
cy+=64
card(x+20,cy,PW-40,104)
label(x+40,cy+16,"TRIP TRAVELLED")
tx(x+40,cy+36,"128.4",CB(38)); tx(x+40+tw("128.4 ",CB(38)),cy+52,"km",MD(15),fill=MUT)
tx(x+PW-40,cy+40,"Reset",SB(14),fill=CYAN,anchor="ra")
tx(x+40,cy+80,"Since last reset · phone GPS",RG(12),fill=DIM)
cy+=120
card(x+20,cy,PW-40,96)
for i,(lab,val,col) in enumerate([("ENGINE TEMP","98 °C",AMBER),("BATTERY","14.2 V",GREEN)]):
    cx0=x+40+i*((PW-80)//2)
    label(cx0,cy+16,lab); tx(cx0,cy+36,val,CB(30),fill=col)
cy+=112
label(x+24,cy,"QUICK START")
for i,(t,s) in enumerate([("Navigate","Map / Arrow / Auto"),("Layout editor","Arcs, fields, preview"),("OBD2 setup","Adapter connected")]):
    ry=cy+24+i*56
    card(x+20,ry,PW-40,48); tx(x+40,ry+24,t,SB(15),anchor="lm")
    tx(x+PW-56,ry+24,s,RG(12),fill=DIM,anchor="rm"); tx(x+PW-38,ry+24,"›",SB(18),fill=DIM,anchor="mm")

# ---------- 2 NAVIGATION ----------
# Nav source: Built-in routing / Google Maps notifications /
# Waze notifications (nav + alerts). Notification access needed
# for Maps/Waze sources. Built-in options: fastest/shortest,
# avoid tolls/highways, add stop.
x,y=phone(1,"2 · NAVIGATION")
cy=header(x,y,"NAVIGATION","WHERE TO?")
rr(x+20,cy,PW-40,46,16,fill=CARD,outline=LINE)
circ(x+46,cy+23,8,outline=MUT,w=2); line(x+52,cy+29,x+58,cy+35,MUT,2)
tx(x+68,cy+23,"Search destination",MD(15),fill=DIM,anchor="lm")
cy+=58
label(x+24,cy,"NAVIGATION SOURCE"); cy+=22
for i,(lab,act) in enumerate([("Built-in",True),("Google Maps",False),("Waze",False)]):
    chip(x+20+i*((PW-40)//3),cy,(PW-40)//3-8,lab,active=act,h=38)
cy+=48
circ(x+30,cy+6,5,fill=GREEN)
tx(x+44,cy+6,"Notification access on · needed for Maps / Waze",RG(12),fill=MUT,anchor="lm")
cy+=24
# map area
rr(x+20,cy,PW-40,168,18,fill=(18,24,29),outline=LINE)
for gx in range(1,6): line(x+20+gx*53,cy+8,x+20+gx*53,cy+160,(34,44,52),5)
for gy in range(1,4): line(x+28,cy+gy*42,x+PW-28,cy+gy*42,(34,44,52),5)
line(x+28,cy+145,x+PW-60,cy+24,(40,52,62),9)
pts=[(x+70,cy+140),(x+70,cy+82),(x+190,cy+82),(x+190,cy+34)]
d.line([(S(px),S(py)) for px,py in pts],fill=BLUE,width=int(8*SS),joint="curve")
for px,py in (pts[0],pts[-1]): circ(px,py,8,fill=TXT); circ(px,py,4,fill=BLUE)
rr(x+206,cy+20,118,40,20,fill=(10,60,50))
smooth_arrow(x+232,cy+40,13,TXT); tx(x+262,cy+40,"300 m",SB(16),anchor="mm")
tx(x+40,cy+150,"Beach Road",MD(13),fill=MUT)
cy+=182
label(x+24,cy,"ROUTE OPTIONS · BUILT-IN"); cy+=22
for i,(lab,act) in enumerate([("Fastest",True),("Shortest",False)]):
    chip(x+20+i*((PW-40)//2),cy,(PW-40)//2-8,lab,active=act,h=36)
cy+=46
for lab,on in [("Avoid tolls",True),("Avoid highways",False)]:
    tx(x+24,cy+12,lab,MD(14),anchor="lm"); toggle(x+PW-68,cy,on); cy+=36
button(x+20,cy,(PW-40)//2-4,"+ Add stop",primary=False,h=42)
button(x+20+(PW-40)//2+4,cy,(PW-40)//2-4,"Start navigation",h=42)
cy+=54
label(x+24,cy,"GAUGE NAV STYLE"); cy+=22
for i,(lab,act) in enumerate([("Map",False),("Arrow",False),("Auto",True)]):
    chip(x+20+i*((PW-40)//3),cy,(PW-40)//3-8,lab,active=act,h=36)

# ---------- 3 LAYOUT EDITOR ----------
x,y=phone(2,"3 · LAYOUT EDITOR")
cy=header(x,y,"CUSTOMISE","LAYOUT")
card(x+20,cy,PW-40,196)
gauge(x+PW//2,cy+98,86)
cy+=210
# No chord segment (removed): bottom arc customisation only,
# plus readability controls (next maneuver / urgency)
rows=[("Bottom left arc","Engine temp"),("Bottom right arc","Battery voltage"),
      ("Next maneuver","Auto · under 150 m"),("Urgency colours","On")]
for lab,val in rows:
    card(x+20,cy,PW-40,46); tx(x+40,cy+23,lab,SB(14),anchor="lm")
    tx(x+PW-56,cy+23,val,MD(13),fill=CYAN,anchor="rm"); tx(x+PW-38,cy+23,"›",SB(18),fill=DIM,anchor="mm")
    cy+=54
# Colours customisable: arrow / arc / theme selectable
card(x+20,cy,PW-40,46); tx(x+40,cy+23,"Colours",SB(14),anchor="lm")
tx(x+132,cy+23,"Arrow · Arc · Theme",MD(11),fill=MUT,anchor="lm")
for i,col in enumerate([(255,234,0),CYAN,(244,114,182)]):
    circ(x+PW-96+i*26,cy+23,9,fill=col)
tx(x+PW-38,cy+23,"›",SB(18),fill=DIM,anchor="mm")
cy+=54
for lab,on in [("Compass side indicator",True),("Lean side indicator",True),
               ("RPM number on arrow",True),("Trip km travelled",True)]:
    tx(x+24,cy+14,lab,MD(14),anchor="lm"); toggle(x+PW-68,cy,on); cy+=36
cy+=4
button(x+20,cy,PW-40,"Apply to gauge",h=50)

# ---------- 4 OBD2 SETUP ----------
x,y=phone(3,"4 · OBD2 SETUP")
cy=header(x,y,"OBD2","ADAPTER")
card(x+20,cy,PW-40,104)
circ(x+48,cy+34,6,fill=GREEN); tx(x+64,cy+24,"Connected",SB(16))
tx(x+40,cy+52,"ELM327 BLE · handed to gauge",RG(13),fill=MUT)
tx(x+40,cy+74,"Live RPM",RG(13),fill=DIM)
tx(x+PW-40,cy+62,"4250",CB(34),fill=CYAN,anchor="ra")
cy+=120
label(x+24,cy,"NEARBY ADAPTERS"); cy+=24
adapters=[("OBDII","ELM327 BLE",-52,True),("V-LINK","ELM327 BLE",-71,False),("OBDII_2","Unknown BLE",-84,False)]
for name,sub,sig,sel in adapters:
    card(x+20,cy,PW-40,62)
    if sel: rr(x+20,cy,PW-40,62,18,outline=CYAN,width=2)
    tx(x+40,cy+14,name,SB(16)); tx(x+40,cy+36,sub,RG(12),fill=DIM)
    bars=4 if sig>-60 else 3 if sig>-75 else 2
    for i in range(4): rr(x+PW-158+i*9,cy+40-i*4,5,6+i*4,1,fill=CYAN if i<bars else (55,64,72))
    tx(x+PW-40,cy+31,"Selected" if sel else "Select",SB(13),fill=CYAN if sel else MUT,anchor="rm")
    cy+=74
cy+=2
button(x+20,cy,(PW-52)//2,"Rescan",primary=False)
button(x+32+(PW-52)//2,cy,(PW-52)//2,"Forget adapter",primary=False)
cy+=64
card(x+20,cy,PW-40,118)
label(x+40,cy+16,"LIVE FROM GAUGE")
for i,(lab,val) in enumerate([("Speed","42 km/h"),("Coolant","—"),("Engine temp","98 °C"),("Battery","14.2 V")]):
    cx0=x+40+(i%2)*((PW-80)//2); ry=cy+40+(i//2)*40
    tx(cx0,ry,lab,RG(12),fill=DIM); tx(cx0,ry+16,val,SB(16))
cy+=134
tx(x+24,cy,"Gauge reconnects to this adapter automatically.",RG(12),fill=DIM)

# ---------- 5 SETTINGS ----------
x,y=phone(4,"5 · SETTINGS")
cy=header(x,y,"GAUGE","SETTINGS")
label(x+24,cy,"DISPLAY"); cy+=20
card(x+20,cy,PW-40,134)
tx(x+40,cy+16,"Night mode",SB(15)); tx(x+40,cy+38,"Softer arrows, dimmer",RG(12),fill=DIM)
for i,(lab,act) in enumerate([("Off",False),("Manual",False),("Scheduled",True)]):
    chip(x+40+i*96,cy+56,88,lab,active=act,h=34)
tx(x+40,cy+102,"Brightness",MD(14))
rr(x+150,cy+108,150,6,3,fill=(55,64,72)); rr(x+150,cy+108,104,6,3,fill=CYAN); circ(x+254,cy+111,9,fill=TXT)
cy+=146
label(x+24,cy,"RPM INPUT"); cy+=20
for i,(lab,act) in enumerate([("OBD2",True),("Ignition pulse",False)]):
    chip(x+20+i*((PW-40)//2),cy,(PW-40)//2-8,lab,active=act,h=38)
cy+=48
rows=[("Shift warning","6,500 RPM"),("Pulses per revolution","1.0"),("GPS module","Later · pins reserved")]
for lab,val in rows:
    card(x+20,cy,PW-40,44); tx(x+40,cy+22,lab,SB(14),anchor="lm")
    tx(x+PW-40,cy+22,val,MD(13),fill=CYAN,anchor="rm"); cy+=54
label(x+24,cy,"CONNECTION"); cy+=20
for lab,sub,on in [("Auto-connect","Pair once, reconnect every start",True),
                   ("Spoken alerts","Police / hazard from phone",True)]:
    card(x+20,cy,PW-40,52); tx(x+40,cy+11,lab,SB(15)); tx(x+40,cy+32,sub,RG(12),fill=DIM)
    toggle(x+PW-68,cy+14,on); cy+=62
label(x+24,cy,"CONTROL"); cy+=20
card(x+20,cy,PW-40,52)
tx(x+40,cy+11,"Button: BOOT (GPIO0)",SB(15))
tx(x+40,cy+32,"Nav auto \u00b7 call/music/warnings pop up",RG(12),fill=DIM)
tx(x+PW-40,cy+26,"\u203a",SB(20),fill=CYAN,anchor="rm"); cy+=62
button(x+20,cy+2,PW-40,"Save settings",h=46)

out=img.resize((SW,SH),Image.LANCZOS)
out.save("/home/hatch/workspace/esp32-bike-rpm-gauge/mockups/app-mockup.png")
print("saved", out.size)
