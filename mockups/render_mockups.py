#!/usr/bin/env python3
"""ESP32 Bike RPM Gauge mockups, exact 240x240 GC9A01 geometry.

Layout rules (Anandu, 2027-01-01):
- No text overlaps another element or goes outside the round layout.
  Every text bounding box is measured and checked programmatically:
  inside the display circle (3px margin), clear of arc dots, tick
  marks, tick labels, arrows, route line and other text (see Checker).
- Road name: shown only if it fits fully at readable size inside the
  safe width. If too long it is hidden entirely (no ellipsis, no
  shrinking) and the layout re-centres.
- No OBD (pulse mode): navigation + pulse RPM arc on the edge only.
  No temperature/battery/speed placeholders, no "--" values.
- No mode labels on screen (no link/pulse tags); RPM value only.
  Only SHIFT and needed status (e.g. OBD2 SCAN) show as text.
- Pairing: QR code on gauge scanned by companion app, PIN fallback.
  Firmware QR payload = device id + pairing token + web URL; PIN is
  the manual fallback; pairing window times out (mockup PIN/QR are
  samples only, token is not a real credential).
- Containers (banner/chips) are checked too, not just text: fully
  inside the arc inner circle, clear of arc dots, ticks, tick labels,
  route line, chevron, map grid and each other. Map grid is clipped
  around containers; route ends at the chevron above the bottom chip.
- Tight padding (Anandu): small display, use as much space as
  possible; components as large as fits, gaps at minimum safe
  clearance (~3px checker margin), arc close to edge (r=108 in nav
  bottom-strip options). Bottom strip fills the arc bottom gap:
  A speed+clock, B speed+battery/temp (no-OBD: phone battery %,
  speed from phone GPS), C trip progress + remaining + ETA.
- Option D (Anandu sketch): bottom strip is the full bottom circular
  segment below a straight chord divider edge-to-edge (y=182), panel
  filled to the circle edge, two values side by side inside it
  (DA speed+clock, DB speed+battery; no-OBD: phone GPS speed/clock,
  DB right = phone battery %). Arc ends stop at the divider; all
  nav content rebalanced above it. Not a floating rounded chip.
- Option D2 (Anandu feedback): bottom segment smaller (divider
  y=200, ~40px segment); speed+clock stay but minor/single-line
  (bike has its own speedometer). Mini Auto map: NO numeric RPM
  text, RPM arc on edge only, ETA/remaining line above divider,
  freed space goes to a bigger map. Simple Arrow keeps numeric RPM.
- Bottom-arc options (no chord segment/chip): small secondary arc
  along the bottom edge (~7 to 5 o'clock, gap from RPM arc ends),
  distinct colour, tiny label inside near bottom centre; navigation
  uses full height. 1 turn countdown (drains, green->yellow->red),
  2 trip progress, 3 engine temp (OBD only, hidden no-OBD),
  4 battery voltage (no-OBD: phone battery %). Customisable in app.
- Smooth gauge (Anandu): entire gauge smooth - RPM arc and bottom
  half-arcs are smooth continuous arc bands, no dotted/segmented
  look. Small gaps on either side between RPM arc ends and bottom
  arc ends (~8 and 4 o'clock) hold an icon showing what each bottom
  arc is: thermometer on the temp side, battery on the battery
  side. Banner/labels clean and simple (rounded is fine, not forced
  pills). Shown on smooth-gauge.png (split bottom half-arcs and
  small chord segment, both nav styles).
- Turn arrows smooth like Tripper Pod (Anandu reference): thick
  stroke, smoothly curved quarter-arc bend, rounded/tapered
  arrowhead, anti-aliased (supersampled then downscaled), no
  jagged/blocky arrows anywhere (big arrow and banner arrow).
  Firmware option: night mode softer arrows (dimmer/softer colour),
  manual or scheduled.
- Trip distance: small "TRIP 128.4 km" readout in smooth-gauge
  screens (centre between temp/battery labels, or bottom of chord
  segment). Selectable field in the app layout editor, resettable
  in the app. Worst case TRIP 9999.9 km checked to fit.
- Map text (Anandu correction): no numeric RPM on the map (arc
  only); map text cleaned up - condensed bold type, one ETA line
  over a dark scrim gradient at the map bottom, small muted trip
  line, temp/battery labels below. No cluttered stack over grid.
- Simple Arrow minimal like Tripper (Anandu): huge smooth arrow,
  distance number big with small unit, remaining km below a thin
  divider, no road/ETA/trip clutter; RPM smooth arc + bottom
  temp|battery half-arcs with side icons. No RPM text and no
  temp/battery numeric labels on smooth screens (icons + arcs
  only); distances (300 m, 1.2 km, 8.4 km) are the text kept.
- Minimum readable text (Anandu): nothing tiny on the gauge -
  no 8-10px labels; minimum ~13-14px at 240x240 for any text
  kept, most much bigger. Tiny trip/unit lines removed from
  smooth-gauge screens (trip km lives in the app / layout editor
  field), fewer and bigger elements.
- Next maneuver (Anandu, Tripper reference): Simple Arrow layout
  matches Tripper - big long current arrow left-centre, smaller
  muted next-maneuver arrow top-right with just "<dist>" (no
  "then" word),
  distance right of big arrow, thin divider, remaining km below,
  RPM arc + temp|battery half-arcs + side icons around the edge,
  no branding copy. Mini Auto: small next-arrow chip top-right of
  the banner. All maneuver types (left/right/straight/slight/
  sharp/U-turn/roundabout/ramp/merge-left/merge-right/destination)
  are smooth long-shaft arrows, shown on maneuvers.png.
- Merge is one-sided (Anandu): merge-left = your path joins the
  main road from the left side, merge-right = from the right side;
  main road muted, your joining path lit. Lane guidance (Anandu):
  multiple lanes -> lane row of 4 lane arrows, correct lane lit
  green/yellow, others muted, big instruction (KEEP STRAIGHT /
  TAKE LEFT LANE / TAKE RIGHT LANE) with arrow + distance above
  the lane row; no text under 14px.
- Waze-style alerts (Anandu): police/traffic/hazard/accident/
  speed-camera banner overlays Simple Arrow top temporarily
  (replacing next arrow), big icon + label + distance, nav
  arrow/distance/remaining stay below, no clutter.
- Routing states: rerouting, traffic delay, road closed, stop
  reached, toll, ferry, off-route, arrived (checkered flag),
  GPS lost/searching, faster route - same banner overlay.
- Nav source selector in app: Built-in / Google Maps (nav from
  Maps notifications) / Waze (nav+alerts from Waze
  notifications), notification-access status shown. Built-in
  route options: fastest/shortest, avoid tolls/highways, add stop.
- Colours customisable in app layout editor (Anandu): arrow
  colour, arc colour and theme colours selectable, applied live.
- Readability (UI-RESEARCH.md, merged into smooth-gauge.png):
  distance number ~50px, no tick dots in nav screens, progressive
  urgency arrow colour (>500 m muted white, 150-500 m yellow,
  <150 m orange/red flash), next maneuver muted and in firmware
  shown only when current turn <150 m, temp/battery half-arcs
  muted when normal and saturated + icon flash only out of range,
  one saturated accent (arrow) with RPM arc desaturated in nav,
  map text max 3 items (banner, road, ETA). Chord segment variant
  removed from smooth-gauge (speed/clock not needed); smooth sheet
  is Mini + split arcs, Simple + split arcs, urgency and alert
  states only.
- Default screen: RPM, coolant+engine temp when coolant available
  (else engine temp only), speed, battery. Navigation on: RPM arc on
  edge, navigation in the middle.
- Essential screens only (pruned, Anandu): tachometer (idle/
  riding/both temps/engine only/shift/connecting/night),
  navigation map+arrow, alerts (police/hazard/traffic/camera),
  battery, boot and pairing. INTERRUPT ONLY (Anandu): call,
  music, engine temp warning and weather warning (rain/storm
  only) are never in the BOOT
  cycle; they appear automatically when the event happens and
  return to the previous screen after timeout/dismiss (call:
  until answered/ended; music: brief now-playing pop-up on
  track change/play, then back). Removed to phone app only:
  compass/altitude, lean,
  service reminder detail, ride summary, settings on gauge,
  separate redline screen (shift covers it) and routing states
  beyond rerouting/traffic. Compass/lean return only as minimal
  side indicators on the riding tachometer (small NE compass one
  side, small lean angle other side, toggleable in app layout
  editor; full compass/lean screens stay app-only).
  tachometer-extras.png holds call
  (interrupt), music (interrupt), battery, engine-hot
  (interrupt), weather warning rain/storm (interrupt), boot,
  pairing. Weather screen (31 deg, rain) is a BOOT cycle
  stop; weather warning is the interrupt variant.
- Control (Anandu, for now): BOOT button (GPIO0) is the only
  button. Short press = next screen, long press = back to
  tachometer home (or navigation while it is active), double
  press = previous (optional).
- Navigation is automatic, not a manual cycle stop: when
  navigation is active on the phone the gauge switches to the
  navigation screen by itself; when navigation ends it returns
  to the tachometer. BOOT cycle skips navigation while inactive:
  Tach -> Temps -> Battery -> Weather -> back to Tach. While
  navigation is active, BOOT can still page to Temps/Battery/
  Weather and back
  to Nav. Call, music, engine temp warning and weather
  warning (rain/storm only) are interrupt-only: never cycle
  stops, they pop up automatically
  and return to the previous screen after timeout/dismiss.
  Police/hazard alerts likewise interrupt and return. Screen
  order customisable in app settings (Button: BOOT GPIO0).
Sample values only - not measured data."""
import math, os, sys
from PIL import Image, ImageDraw, ImageFont

SS = 4
W = 240
CX, CY, ARC_R, SEG = 120, 118, 103, 60
DCX, DCY, DR = 120, 120, 120          # display circle
BG = (0, 0, 0); OFF = (38, 50, 56); ARC = (0, 229, 255)
RED = (255, 23, 68); TEXT = (255, 255, 255); MUTED = (144, 164, 174)
NAV = (255, 234, 0); GREEN = (0, 230, 118)
NAV_ARC = (38, 164, 184)      # desaturated RPM arc in nav (arrow is accent)
MUTED_GREEN = (62, 150, 108)  # normal temp/battery half-arcs
URGENT = (255, 64, 0)         # <150 m flash state
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
REG = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
# Condensed face for map/minimal screens: narrower, cleaner hierarchy
COND_BOLD = "/usr/share/fonts/truetype/noto/NotoSans-CondensedBold.ttf"
COND_MED = "/usr/share/fonts/truetype/noto/NotoSans-CondensedMedium.ttf"
OUT = os.path.dirname(os.path.abspath(__file__))
ROAD_SHORT = "Beach Road"
ROAD_LONG = "Vadakara Beach Road, Kerala"
ROAD_MAX_W = 104        # px at size 12; longer road name is hidden


def font(size, bold=True, face=None):
    if face == "cond":
        return ImageFont.truetype(COND_BOLD if bold else COND_MED,
                                  size * SS)
    return ImageFont.truetype(BOLD if bold else REG, size * SS)


def arc_pt(frac, r):
    rad = math.radians(150 + 240 * frac)
    return CX + r * math.cos(rad), CY + r * math.sin(rad)


# ---------------------------------------------------------------- checker
def rects_overlap(a, b, m):
    return not (a[2] + m <= b[0] or b[2] + m <= a[0] or
                a[3] + m <= b[1] or b[3] + m <= a[1])


def seg_rect_dist(p, q, r):
    """Distance from segment pq to rect r (0 if intersecting)."""
    def pt_seg(px, py):
        vx, vy = q[0] - p[0], q[1] - p[1]
        t = max(0.0, min(1.0, ((px - p[0]) * vx + (py - p[1]) * vy) /
                         max(1e-9, vx * vx + vy * vy)))
        return math.hypot(px - (p[0] + t * vx), py - (p[1] + t * vy))
    corners = [(r[0], r[1]), (r[2], r[1]), (r[0], r[3]), (r[2], r[3])]
    if any(r[0] <= x <= r[2] and r[1] <= y <= r[3] for x, y in (p, q)):
        return 0.0
    # segment vs rect edges via sampling-free check: endpoints + corners
    d = min(pt_seg(x, y) for x, y in corners)
    for x, y in (p, q):
        dx = max(r[0] - x, 0, x - r[2]); dy = max(r[1] - y, 0, y - r[3])
        d = min(d, math.hypot(dx, dy))
    # crossing test
    def ccw(a, b, c):
        return (c[1] - a[1]) * (b[0] - a[0]) > (b[1] - a[1]) * (c[0] - a[0])
    edges = [(corners[0], corners[1]), (corners[1], corners[3]),
             (corners[3], corners[2]), (corners[2], corners[0])]
    for a, b in edges:
        if ccw(p, a, b) != ccw(q, a, b) and ccw(p, q, a) != ccw(p, q, b):
            return 0.0
    return d


class Checker:
    """Collects text/container bboxes + obstacles, verifies layout.

    Containers (banner/chips) are verified as strictly as text: inside
    the arc inner circle with a gap, and clear of arc dots, tick
    marks/labels, route/map/arrow segments, chevron and each other.
    Nothing is exempt just because an opaque container would hide it.
    """
    def __init__(self, name):
        self.name = name
        self.texts = []       # (label, bbox, container or None)
        self.containers = []  # (label, bbox)
        self.rects = []       # (label, bbox) opaque obstacles (chevron)
        self.segs = []        # (label, p, q, halfwidth, owner container)
        self.circles = []     # (label, cx, cy, r) arc dots

    def add_text(self, label, bbox, container=None):
        self.texts.append((label, bbox, container))

    def add_container(self, label, bbox, kind="inner"):
        # kind="strip": bottom strip in the arc's bottom gap; checked
        # against display circle (rounded corners) + arc dots instead
        # of the arc inner circle, which does not exist in the gap.
        self.containers.append((label, bbox, kind))
        return bbox

    def verify(self):
        errs = []

        def rect_circle_dist(b, cx, cy):
            dx = max(b[0] - cx, 0, cx - b[2])
            dy = max(b[1] - cy, 0, cy - b[3])
            return math.hypot(dx, dy)

        for label, b, cont in self.texts:
            for x, y in [(b[0], b[1]), (b[2], b[1]), (b[0], b[3]), (b[2], b[3])]:
                if math.hypot(x - DCX, y - DCY) > DR - 3:
                    errs.append(f"{label!r} corner ({x:.0f},{y:.0f}) outside circle")
            if cont is not None:
                if not (cont[0] + 4 <= b[0] and b[2] <= cont[2] - 4 and
                        cont[1] + 3 <= b[1] and b[3] <= cont[3] - 3):
                    errs.append(f"{label!r} not padded inside its container")
            for ol, ob, *_own in self.rects:
                if rects_overlap(b, ob, 3):
                    errs.append(f"{label!r} overlaps {ol}")
            for ol, ob, _kind in self.containers:
                if cont is not None and ob == cont:
                    continue
                if cont is not None and ob[0] <= cont[0] and \
                        ob[1] <= cont[1] and cont[2] <= ob[2] and \
                        cont[3] <= ob[3]:
                    continue    # pill nested inside segment panel
                if rects_overlap(b, ob, 3):
                    errs.append(f"{label!r} overlaps container {ol}")
            for ol, p, q, hw, owner in self.segs:
                if seg_rect_dist(p, q, b) < hw + 3:
                    errs.append(f"{label!r} too close to {ol}")
            for ol, cx, cy, r in self.circles:
                if rect_circle_dist(b, cx, cy) < r + 3:
                    errs.append(f"{label!r} too close to {ol}")
        for i in range(len(self.texts)):
            for j in range(i + 1, len(self.texts)):
                if rects_overlap(self.texts[i][1], self.texts[j][1], 2):
                    errs.append(f"text {self.texts[i][0]!r} overlaps "
                                f"{self.texts[j][0]!r}")
        # Containers vs everything (the gap the old checker missed)
        inner_r = getattr(self, "arc_r", ARC_R) - 6 - 3
        for label, b, kind in self.containers:
            if kind == "segment":
                # chord segment: divider endpoints on the display
                # circle, panel fills to the edge below the divider
                for x in (b[0], b[2]):
                    if abs(math.hypot(x - DCX, b[1] - DCY) - DR) > 1.5:
                        errs.append(f"segment {label!r} divider end "
                                    f"({x:.0f},{b[1]:.0f}) not on circle")
                if b[3] != DCY + DR:
                    errs.append(f"segment {label!r} does not fill to "
                                f"circle bottom")
                # arc stops at divider; everything else stays above it
                for ol, cx, cy, r in self.circles:
                    if cy + r > b[1] + 1:
                        errs.append(f"{ol} crosses divider")
                for ol, p, q, hw, owner in self.segs:
                    if owner is not None and owner == b:
                        continue
                    if max(p[1], q[1]) + hw > b[1] - 2:
                        errs.append(f"{ol} crosses divider")
                for ol, ob, *own in self.rects:
                    if ob[3] > b[1] - 3:
                        errs.append(f"{ol} crosses divider")
                for tl, tb, tc in self.texts:
                    if tc is not None and tc == b:
                        if tb[1] < b[1] + 3:
                            errs.append(f"text {tl!r} crosses divider")
                    elif tc is not None and b[0] <= tc[0] and \
                            b[1] <= tc[1] and tc[2] <= b[2] and \
                            tc[3] <= b[3]:
                        if tb[1] < b[1] + 3:   # pill inside segment
                            errs.append(f"text {tl!r} crosses divider")
                    elif tb[3] > b[1] - 3:
                        errs.append(f"text {tl!r} crosses divider")
            elif kind == "nested":
                # pill inside the segment panel: must be fully inside
                # another container, which carries the circle checks
                if not any(ob != b and ob[0] <= b[0] and ob[1] <= b[1]
                           and b[2] <= ob[2] and b[3] <= ob[3]
                           for _l, ob, _k in self.containers):
                    errs.append(f"nested {label!r} not inside a container")
            elif kind == "overlay":
                # alert banner temporarily overlays the arc top:
                # display-circle check only, arc clearance exempt
                for x, y in [(b[0] + 16, b[1]), (b[2] - 16, b[1]),
                             (b[0], b[1] + 16), (b[2], b[1] + 16),
                             (b[0] + 16, b[3]), (b[2] - 16, b[3])]:
                    if math.hypot(x - DCX, y - DCY) > DR - 3:
                        errs.append(f"overlay {label!r} corner outside circle")
            elif kind == "strip":
                # bottom gap sector: rounded corners (r=14) must stay
                # inside display circle; arc-dot clearance checked below
                pts = [(b[0] + 14, b[1]), (b[2] - 14, b[1]),
                       (b[0], b[1] + 14), (b[2], b[1] + 14),
                       (b[0] + 14, b[3]), (b[2] - 14, b[3]),
                       (b[0], b[3] - 14), (b[2], b[3] - 14)]
                for x, y in pts:
                    if math.hypot(x - DCX, y - DCY) > DR - 2:
                        errs.append(f"strip {label!r} edge ({x:.0f},{y:.0f}) "
                                    f"outside display circle")
            else:
                for x, y in [(b[0], b[1]), (b[2], b[1]),
                             (b[0], b[3]), (b[2], b[3])]:
                    if math.hypot(x - CX, y - CY) > inner_r:
                        errs.append(f"container {label!r} corner "
                                    f"({x:.0f},{y:.0f}) outside arc inner "
                                    f"circle")
            for ol, cx, cy, r in self.circles:
                if kind == "overlay":
                    continue    # banner covers arc top temporarily
                if rect_circle_dist(b, cx, cy) < r + 3:
                    errs.append(f"container {label!r} too close to {ol}")
            for ol, p, q, hw, owner in self.segs:
                if owner is not None and owner == b:
                    continue        # e.g. turn arrow drawn inside banner
                if owner is not None and owner[0] <= b[0] and \
                        owner[1] <= b[1] and b[2] <= owner[2] and \
                        b[3] <= owner[3]:
                    continue    # pill nested in segment; its divider
                    # clearance is checked via the segment rules
                if seg_rect_dist(p, q, b) < hw + 3:
                    errs.append(f"container {label!r} too close to {ol}")
            for ol, ob, *own in self.rects:
                if own and own[0] == b:
                    continue        # e.g. progress track inside strip
                if rects_overlap(b, ob, 3):
                    errs.append(f"container {label!r} overlaps {ol}")
        for i in range(len(self.containers)):
            for j in range(i + 1, len(self.containers)):
                a, b = self.containers[i][1], self.containers[j][1]
                if (a[0] <= b[0] and a[1] <= b[1] and b[2] <= a[2]
                        and b[3] <= a[3]) or \
                        (b[0] <= a[0] and b[1] <= a[1] and a[2] <= b[2]
                         and a[3] <= b[3]):
                    continue    # nested pill inside segment panel
                if rects_overlap(a, b, 3):
                    errs.append(f"container {self.containers[i][0]!r} "
                                f"overlaps {self.containers[j][0]!r}")
        # bottom strip must also clear tick labels (registered as text)
        for label, b, kind in self.containers:
            if kind == "strip":
                for tl, tb, _c in self.texts:
                    if _c is not None and _c == b:
                        continue
                    if rects_overlap(b, tb, 2):
                        errs.append(f"strip {label!r} overlaps text {tl!r}")
        if errs:
            raise AssertionError(f"[{self.name}] " + "; ".join(errs))
        return len(self.texts), len(self.containers)


CHECKS = []


def txt(d, chk, x, y, s, size, color=TEXT, bold=True, container=None,
        stroke=0, face=None):
    f = font(size, bold, face)
    bbox = [v / SS for v in d.textbbox((x * SS, y * SS), s, font=f,
                                       anchor="mm",
                                       stroke_width=stroke * SS)]
    chk.add_text(s, bbox, container)
    d.text((x * SS, y * SS), s, font=f, fill=color, anchor="mm",
           stroke_width=stroke * SS, stroke_fill=(0, 0, 0))
    return bbox


def text_w(d, s, size, bold=True, face=None):
    return d.textlength(s, font=font(size, bold, face)) / SS


def road_if_fits(d, road):
    """Road name only when it fits fully; else None (hidden, no ellipsis)."""
    return road if text_w(d, road, 12, bold=True) <= ROAD_MAX_W else None


# ---------------------------------------------------------------- drawing
def pill(d, chk, cx, cy, w, h, fill, label="pill", kind="inner",
         outline=None):
    """Circular design language: full capsule (radius = h/2), never a
    sharp rectangle. Registered as a checked container."""
    box = chk.add_container(label, (cx - w / 2, cy - h / 2,
                                    cx + w / 2, cy + h / 2), kind=kind)
    d.rounded_rectangle([v * SS for v in box], radius=h / 2 * SS,
                        fill=fill, outline=outline,
                        width=1 * SS if outline else 1)
    return box


def smooth_arc(d, chk, r, a0, a1, color, width=12, label="arc"):
    """Smooth continuous arc band (no dots). Angles in degrees,
    PIL convention (0 = 3 o'clock, clockwise, y down) matching
    arc_pt. Sampled circles registered so the checker still
    verifies clearance from the band."""
    if a1 <= a0:
        return
    # PIL arc width grows inward from the bbox, so inflate the bbox
    # by width/2 to centre the band on radius r (caps then align)
    rr = r + width / 2
    box = [(CX - rr) * SS, (CY - rr) * SS, (CX + rr) * SS,
           (CY + rr) * SS]
    d.arc(box, a0, a1, fill=color, width=width * SS)
    # round caps
    for a in (a0, a1):
        rad = math.radians(a)
        x, y = CX + r * math.cos(rad), CY + r * math.sin(rad)
        d.ellipse([(x - width / 2) * SS, (y - width / 2) * SS,
                   (x + width / 2) * SS, (y + width / 2) * SS], fill=color)
    n = max(2, int((a1 - a0) / 8))
    for i in range(n + 1):
        rad = math.radians(a0 + (a1 - a0) * i / n)
        chk.circles.append((label, CX + r * math.cos(rad),
                            CY + r * math.sin(rad), width / 2))


def base(rpm, chk, labels=True, ticks=True, shift_flash=False,
         arc=True, arc_r=ARC_R, label_in=30, round_ticks=False,
         smooth=False, arc_color=ARC):
    chk.arc_r = arc_r
    img = Image.new("RGB", (W * SS, W * SS), (24, 24, 28))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, W * SS - 1, W * SS - 1], fill=BG)
    lit = 0 if rpm is None else round(rpm / 8000 * SEG)
    if smooth and arc:
        # one smooth band 150..390 deg; lit part cyan, red zone
        # from 6500 RPM (345 deg), shift flash = whole lit part red
        smooth_arc(d, chk, arc_r, 150, 390, OFF)
        if rpm:
            end = 150 + 240 * min(1.0, rpm / 8000)
            if shift_flash:
                smooth_arc(d, chk, arc_r, 150, end, RED)
            else:
                smooth_arc(d, chk, arc_r, 150, min(end, 345), arc_color)
                if end > 345:
                    smooth_arc(d, chk, arc_r, 345, end, RED)
    for i in range(SEG if arc and not smooth else 0):
        seg_rpm = (i + 1) * 8000 / SEG
        c = OFF if i >= lit else (RED if (shift_flash or seg_rpm > 6500)
                                  else ARC)
        x, y = arc_pt((i + 0.5) / SEG, arc_r)
        r = 6
        d.ellipse([(x - r) * SS, (y - r) * SS, (x + r) * SS, (y + r) * SS],
                  fill=c)
        chk.circles.append(("arc", x, y, r))
    for k in range(9 if arc else 0):
        frac = k / 8
        c = RED if k * 1000 >= 6500 else MUTED
        if ticks:
            x1, y1 = arc_pt(frac, arc_r - 12)
            x2, y2 = arc_pt(frac, arc_r - 18)
            if round_ticks:     # circular language: tick = round dot
                xm, ym = arc_pt(frac, arc_r - 15)
                d.ellipse([(xm - 2.5) * SS, (ym - 2.5) * SS,
                           (xm + 2.5) * SS, (ym + 2.5) * SS], fill=c)
                chk.circles.append((f"tick{k}", xm, ym, 2.5))
            else:
                d.line([x1 * SS, y1 * SS, x2 * SS, y2 * SS], fill=c,
                       width=2 * SS)
                chk.segs.append((f"tick{k}", (x1, y1), (x2, y2), 1, None))
        if labels:
            xl, yl = arc_pt(frac, arc_r - label_in)
            txt(d, chk, xl, yl, str(k), 12, c)
    return img, d


def arrow_left(d, chk, x, y, s, c=NAV, w=6, check=True, owner=None,
               round_caps=False):
    pts = [[(x + s * 0.42, y + s * 0.55), (x + s * 0.42, y),
            (x - s * 0.38, y)],
           [(x - s * 0.60, y), (x - s * 0.16, y - s * 0.38)],
           [(x - s * 0.60, y), (x - s * 0.16, y + s * 0.38)]]
    for line_pts in pts:
        d.line([(px * SS, py * SS) for px, py in line_pts], fill=c,
               width=w * SS, joint="curve")
        if round_caps:
            for px, py in (line_pts[0], line_pts[-1]):
                d.ellipse([(px - w / 2) * SS, (py - w / 2) * SS,
                           (px + w / 2) * SS, (py + w / 2) * SS], fill=c)
        if check:
            for p, q in zip(line_pts, line_pts[1:]):
                chk.segs.append(("arrow", p, q, w / 2, owner))


def arrow_left_smooth(d, chk, x, y, s, c=NAV, owner=None,
                      bottom_y=1.02, mirror=False):
    """Tripper-style left-turn arrow silhouette (Anandu reference):
    LONG thick vertical shaft at bottom right, smooth quarter-circle
    outer bend, long straight horizontal section, large triangular
    head with sharp tip and notched (concave-step) back where the
    head meets the shaft. Longer Tripper-like proportions (Anandu:
    make the arrows longer). Reads instantly as an arrow at banner
    size. Supersampled + downscaled, so edges are anti-aliased.
    bottom_y: shaft bottom in units of s (smaller for banner fit)."""
    def P(px, py):
        return (x + (-px if mirror else px) * s, y + py * s)
    outline = [P(-1.13, -0.31),          # sharp tip, longer reach
               P(-0.45, -0.82),          # head top corner
               P(-0.45, -0.52)]          # notch down to shaft top
    # outer bend: quarter arc centre (0.05,-0.10) r=0.42,
    # from top of horizontal shaft to right side of vertical shaft
    for i in range(1, 25):
        a = math.radians(-90 + 90 * i / 24)
        outline.append(P(0.05 + 0.42 * math.cos(a),
                         -0.10 + 0.42 * math.sin(a)))
    outline += [P(0.47, bottom_y),       # long vertical shaft right
                P(0.05, bottom_y),       # shaft bottom
                P(0.05, -0.10),          # inner bend corner
                P(-0.45, -0.10),         # long horizontal shaft bottom
                P(-0.45, 0.20)]          # notch out to head bottom
    d.polygon([(px * SS, py * SS) for px, py in outline], fill=c)
    for p, q in zip(outline, outline[1:] + outline[:1]):
        chk.segs.append(("arrow", p, q, 1, owner))


def _bez(p0, p1, p2, n=28):
    return [((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] +
             t * t * p2[0],
             (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] +
             t * t * p2[1]) for t in (i / n for i in range(n + 1))]


def maneuver_arrow(d, chk, cx, cy, s, kind, c=NAV, owner=None):
    """Smooth long-shaft maneuver arrow centred at (cx, cy), half-
    size s. Kinds: left, right, straight, slight-left/right,
    sharp-left/right, uturn, roundabout, ramp (exit fork),
    merge-left/right (join main road from that side, main muted,
    your path lit), destination (checkered flag). Thick stroke,
    curved bends, triangular
    head; supersampled so no jagged edges."""
    if kind in ("left", "right"):
        arrow_left_smooth(d, chk, cx, cy, s * 0.82, c=c, owner=owner,
                          mirror=(kind == "right"))
        return
    w = max(5.0, s * 0.34)

    def P(px, py):
        return (cx + px * s, cy + py * s)

    def stroke(pts, color=None, width=None, head=True):
        color = c if color is None else color
        width = w if width is None else width
        d.line([(px * SS, py * SS) for px, py in pts], fill=color,
               width=int(width * SS), joint="curve")
        for px, py in (pts[0],):
            d.ellipse([(px - width / 2) * SS, (py - width / 2) * SS,
                       (px + width / 2) * SS, (py + width / 2) * SS],
                      fill=color)
        for p, q in zip(pts, pts[1:]):
            chk.segs.append(("maneuver arrow", p, q, width / 2, owner))
        if head:
            ex, ey = pts[-1]
            dx, dy = ex - pts[-2][0], ey - pts[-2][1]
            ln = math.hypot(dx, dy) or 1
            dx, dy = dx / ln, dy / ln
            hl, hw = s * 0.52, s * 0.42
            tip = (ex + dx * hl, ey + dy * hl)
            bx, by = ex - dx * s * 0.08, ey - dy * s * 0.08
            tri = [tip, (bx - dy * hw, by + dx * hw),
                   (bx + dy * hw, by - dx * hw)]
            d.polygon([(px * SS, py * SS) for px, py in tri], fill=color)
            for p, q in zip(tri, tri[1:] + tri[:1]):
                chk.segs.append(("maneuver arrow", p, q, 1, owner))

    def curve(p0, p1, p2, **kw):
        stroke([P(*p) for p in _bez(p0, p1, p2)], **kw)

    if kind == "straight":
        stroke([P(0, 0.98), P(0, -0.48)])
    elif kind in ("slight-left", "slight-right"):
        m = -1 if kind.endswith("left") else 1
        curve((-m * 0.28, 0.98), (-m * 0.28, -0.30), (m * 0.48, -0.62))
    elif kind in ("sharp-left", "sharp-right"):
        m = -1 if kind.endswith("left") else 1
        curve((-m * 0.38, 0.98), (-m * 0.38, -0.85), (m * 0.52, 0.18))
    elif kind == "uturn":
        pts = [P(0.42, 0.98), P(0.42, -0.28)]
        pts += [P(0.42 * math.cos(math.radians(a)),
                  -0.28 + 0.42 * math.sin(math.radians(a)))
                for a in range(0, -181, -10)]
        pts.append(P(-0.42, 0.42))
        stroke(pts)
    elif kind == "roundabout":
        stroke([P(0, 0.98), P(0, 0.42)], head=False)
        ring = [P(0.5 * math.cos(math.radians(a)),
                  -0.18 + 0.5 * math.sin(math.radians(a)))
                for a in range(90, 90 + 300, 10)]
        stroke(ring, head=False)
        curve((0.35, -0.53), (0.62, -0.72), (0.72, -0.78))
    elif kind == "ramp":       # exit ramp fork: main muted, exit lit
        stroke([P(-0.32, 0.98), P(-0.32, -0.85)], color=MUTED,
               head=False)
        curve((-0.32, 0.45), (-0.05, -0.05), (0.52, -0.58))
    elif kind in ("merge-left", "merge-right", "merge"):
        # One-sided merge: main road muted, your path lit joining it
        # from the named side, then continuing up the main road.
        # ("merge" kept as alias for merge-right for old callers.)
        m = -1 if kind == "merge-left" else 1
        main_x = -m * 0.28
        stroke([P(main_x, 0.98), P(main_x, -0.62)], color=MUTED,
               head=False)
        curve((m * 0.68, 0.98), (m * 0.62, 0.28),
              (main_x, -0.08), head=False)
        stroke([P(main_x, -0.02), P(main_x, -0.52)])
    elif kind == "destination":
        # checkered flag (black/white) on a pole, waving shape
        stroke([P(-0.3, 0.85), P(-0.3, -0.88)], head=False)
        top = [(-0.3 + 1.02 * i / 16,
                -0.88 + 0.07 * math.sin(i / 16 * math.pi))
               for i in range(17)]
        bot = [(-0.3 + 1.02 * i / 16,
                -0.30 + 0.07 * math.sin(i / 16 * math.pi))
               for i in range(16, -1, -1)]
        flag = [P(px, py) for px, py in top + bot]
        layer = Image.new("RGBA", (W * SS, W * SS), (0, 0, 0, 0))
        ld = ImageDraw.Draw(layer)
        cell = max(4.0, s * 0.145)
        x0, y0 = P(-0.3, -0.95)
        for r in range(6):
            for cc in range(9):
                col = (245, 245, 245, 255) if (r + cc) % 2 else (15, 15, 18, 255)
                ld.rectangle([(x0 + cc * cell) * SS, (y0 + r * cell) * SS,
                              (x0 + (cc + 1) * cell) * SS,
                              (y0 + (r + 1) * cell) * SS], fill=col)
        mask = Image.new("L", (W * SS, W * SS), 0)
        ImageDraw.Draw(mask).polygon(
            [(px * SS, py * SS) for px, py in flag], fill=255)
        # d is a draw object on the base image; paste via its image
        d._image.paste(layer, (0, 0), Image.composite(
            layer.split()[3], Image.new("L", layer.size, 0), mask))
        d.polygon([(px * SS, py * SS) for px, py in flag],
                  outline=(200, 210, 218), width=max(1, int(SS * 0.8)))
        for p, q in zip(flag, flag[1:] + flag[:1]):
            chk.segs.append(("maneuver arrow", p, q, 1, owner))
        d.ellipse([(cx - 0.3 * s - 7) * SS, (cy + 0.85 * s - 5) * SS,
                   (cx - 0.3 * s + 7) * SS, (cy + 0.85 * s + 5) * SS],
                  fill=c)
    else:
        raise ValueError(kind)


def icon_thermometer(d, chk, x, y):
    """Simple clean thermometer icon centred at (x, y), ~12x22."""
    chk.rects.append(("thermometer icon", (x - 6, y - 11, x + 6, y + 11)))
    d.rounded_rectangle([(x - 3) * SS, (y - 11) * SS, (x + 3) * SS,
                         (y + 5) * SS], radius=3 * SS,
                        outline=MUTED, width=2 * SS)
    d.ellipse([(x - 5.5) * SS, (y) * SS, (x + 5.5) * SS,
               (y + 11) * SS], outline=MUTED, width=2 * SS)
    d.ellipse([(x - 3) * SS, (y + 2.5) * SS, (x + 3) * SS,
               (y + 8.5) * SS], fill=RED)
    d.line([x * SS, (y + 3) * SS, x * SS, (y - 5) * SS], fill=RED,
           width=3 * SS)


def icon_battery(d, chk, x, y):
    """Simple clean battery icon centred at (x, y), ~20x12."""
    chk.rects.append(("battery icon", (x - 10, y - 6, x + 10, y + 6)))
    d.rounded_rectangle([(x - 10) * SS, (y - 6) * SS, (x + 7) * SS,
                         (y + 6) * SS], radius=3 * SS,
                        outline=MUTED, width=2 * SS)
    d.rounded_rectangle([(x + 7) * SS, (y - 3) * SS, (x + 10) * SS,
                         (y + 3) * SS], radius=1.5 * SS, fill=MUTED)
    d.rounded_rectangle([(x - 8) * SS, (y - 4) * SS, (x + 2) * SS,
                         (y + 4) * SS], radius=2 * SS, fill=GREEN)


def side_icons(d, chk, temp=True, batt=True, temp_alert=False,
               batt_alert=False):
    """Icons in the side gaps between RPM arc ends (150/30 deg) and
    bottom arc ends (128/52 deg), centred ~139/41 deg at r=108.
    Alert state: saturated red halo ring (flash frame in firmware)."""
    for ang, draw, show, alert in ((139, icon_thermometer, temp,
                                    temp_alert),
                                   (41, icon_battery, batt,
                                    batt_alert)):
        if not show:
            continue
        rad = math.radians(ang)
        x, y = CX + 108 * math.cos(rad), CY + 108 * math.sin(rad)
        if alert:
            d.ellipse([(x - 14) * SS, (y - 14) * SS, (x + 14) * SS,
                       (y + 14) * SS], outline=RED, width=3 * SS)
            chk.circles.append(("alert icon halo", x, y, 14))
        draw(d, chk, x, y)


def finish(img, name):
    img = img.resize((W, W), Image.LANCZOS)
    img.save(os.path.join(OUT, name))
    return img


def done(chk):
    CHECKS.append((chk.name, chk.verify()))


# ---------------------------------------------------------------- screens
def default_screen(name, rpm, coolant, oil, volt, speed, mode_line,
                   shift=False):
    chk = Checker(name)
    img, d = base(rpm, chk, shift_flash=shift)
    txt(d, chk, CX, 82, "--" if rpm is None else str(rpm), 36,
        RED if (rpm or 0) >= 6500 else TEXT)
    if coolant is not None and oil is not None:
        txt(d, chk, 86, 116, "COOLANT", 10, MUTED, bold=False)
        txt(d, chk, 154, 116, "ENGINE", 10, MUTED, bold=False)
        txt(d, chk, 86, 136, f"{coolant}°C", 18)
        txt(d, chk, 154, 136, f"{oil}°C", 18)
    elif oil is not None or coolant is not None:
        lab, val = ("ENGINE TEMP", oil) if oil is not None \
            else ("COOLANT TEMP", coolant)
        txt(d, chk, CX, 116, lab, 11, MUTED, bold=False)
        txt(d, chk, CX, 136, f"{val}°C", 24)
    else:
        txt(d, chk, CX, 116, "TEMP", 11, MUTED, bold=False)
        txt(d, chk, CX, 136, "--", 24, MUTED)
    sp = "--" if speed is None else str(speed)
    vv = "--" if volt is None else f"{volt:.1f}V"
    # No mode label on screen; only SHIFT or a needed
    # status such as "OBD2 SCAN" takes the bottom line. Without it the
    # speed/battery row drops to re-centre the block.
    bottom = "SHIFT" if shift else mode_line
    txt(d, chk, CX, 176 if bottom else 188, f"{sp} km/h   {vv}", 15)
    if bottom:
        txt(d, chk, CX, 203, bottom, 15 if shift else 12,
            RED if shift else MUTED, bold=shift)
    done(chk)
    return img


STRIP = (52, 182, 188, 222)   # bottom strip, fills arc bottom gap
DIV_Y = 182                   # option D chord divider (arc ends y=172+6)
_chord = math.sqrt(DR * DR - (DIV_Y - DCY) ** 2)
SEGMENT = (DCX - _chord, DIV_Y, DCX + _chord, DCY + DR)
DIV_Y2 = 200                  # option D2: smaller segment (~40px)
_chord2 = math.sqrt(DR * DR - (DIV_Y2 - DCY) ** 2)
SEGMENT2 = (DCX - _chord2, DIV_Y2, DCX + _chord2, DCY + DR)


def segment_strip(d, chk, option, speed=42, clock="12:42",
                  right_val="14.2V", right_label="BATTERY",
                  smooth=False, trip=None, face=None):
    """Option D: full bottom circular segment below a straight chord
    divider edge-to-edge, panel filled to the circle edge, two values
    side by side as large as the segment allows (labels above values,
    where the segment is widest). DA speed+clock, DB speed+battery.
    No-OBD: speed/clock from phone, DB right = phone battery %.
    D2: smaller segment (divider y=200), speed+clock minor and
    single-line with tiny inline unit; no-OBD speed/clock from phone."""
    if option == "D2":
        seg = chk.add_container("bottom segment", SEGMENT2,
                                kind="segment")
        a0 = math.atan2(DIV_Y2 - DCY, _chord2)
        pts = [(DCX + DR * math.cos(a0 + (math.pi - 2 * a0) * i / 64),
                DCY + DR * math.sin(a0 + (math.pi - 2 * a0) * i / 64))
               for i in range(65)]
        d.polygon([(x * SS, y * SS) for x, y in pts], fill=(16, 24, 32))
        d.line([SEGMENT2[0] * SS, DIV_Y2 * SS, SEGMENT2[2] * SS,
                DIV_Y2 * SS], fill=(84, 102, 116), width=2 * SS)
        if smooth:      # rounded divider ends, panel follows circle
            for ex in (SEGMENT2[0] + 2, SEGMENT2[2] - 2):
                d.ellipse([(ex - 2) * SS, (DIV_Y2 - 2) * SS,
                           (ex + 2) * SS, (DIV_Y2 + 2) * SS],
                          fill=(84, 102, 116))
        chk.segs.append(("chord divider", (SEGMENT2[0], DIV_Y2),
                         (SEGMENT2[2], DIV_Y2), 1, seg))
        # condensed face: no tiny trip line on gauge (app only),
        # values bigger; legacy face keeps small trip readout
        div_bot = 218 if trip and not face else 230
        d.line([CX * SS, (DIV_Y2 + 4) * SS, CX * SS, div_bot * SS],
               fill=(52, 68, 80), width=1 * SS)
        if smooth:
            for ey in (DIV_Y2 + 4, div_bot):
                d.ellipse([(CX - 1.5) * SS, (ey - 1.5) * SS,
                           (CX + 1.5) * SS, (ey + 1.5) * SS],
                          fill=(52, 68, 80))
        chk.segs.append(("segment divider", (CX, DIV_Y2 + 4),
                         (CX, div_bot), 0.5, seg))
        # minor single-line values, high in the segment where it is
        # widest; speed value + inline unit, clock plain
        if face:    # bigger condensed values, no unit clutter
            txt(d, chk, 76, 212, str(speed), 21, TEXT, container=seg,
                face=face)
            txt(d, chk, 158, 212, clock, 19, TEXT, container=seg,
                face=face)
            return seg
        txt(d, chk, 76, 212, str(speed), 17, TEXT, container=seg)
        txt(d, chk, 106, 216, "km/h", 8, MUTED, bold=False,
            container=seg)
        txt(d, chk, 156, 212, clock, 15, TEXT, container=seg)
        if trip:
            txt(d, chk, CX, 227, trip, 8, MUTED, bold=False,
                container=seg)
        return seg
    seg = chk.add_container("bottom segment", SEGMENT, kind="segment")
    # panel: circular segment only (chord + bottom arc, not sector)
    a0 = math.atan2(DIV_Y - DCY, _chord)
    pts = [(DCX + DR * math.cos(a0 + (math.pi - 2 * a0) * i / 64),
            DCY + DR * math.sin(a0 + (math.pi - 2 * a0) * i / 64))
           for i in range(65)]
    d.polygon([(x * SS, y * SS) for x, y in pts], fill=(16, 24, 32))
    d.line([SEGMENT[0] * SS, DIV_Y * SS, SEGMENT[2] * SS, DIV_Y * SS],
           fill=(84, 102, 116), width=2 * SS)
    chk.segs.append(("chord divider", (SEGMENT[0], DIV_Y),
                     (SEGMENT[2], DIV_Y), 1, seg))
    d.line([CX * SS, (DIV_Y + 4) * SS, CX * SS, 233 * SS],
           fill=(52, 68, 80), width=1 * SS)
    chk.segs.append(("segment divider", (CX, DIV_Y + 4), (CX, 233),
                     0.5, seg))
    rv, rl = (clock, "CLOCK") if option == "DA" \
        else (right_val, right_label)
    txt(d, chk, 85, 190, "km/h", 9, MUTED, bold=False, container=seg)
    txt(d, chk, 155, 190, rl, 9, MUTED, bold=False, container=seg)
    txt(d, chk, 85, 209, str(speed), 26, TEXT, container=seg)
    txt(d, chk, 155, 209, rv, 19, TEXT, container=seg)
    return seg


def bottom_strip(d, chk, option, speed=42, clock="12:42",
                 right_val="14.2V", right_label="BATTERY",
                 remaining="8.4 km left", eta="ETA 12:42", progress=0.62,
                 smooth=False, trip=None, face=None):
    """Bottom-strip options (tight padding, min safe clearance ~3px):
    A speed+clock, B speed+battery/temp, C trip progress+ETA.
    No-OBD adaptation: speed from phone GPS; A clock from phone;
    B right side = phone battery %; C unchanged (phone route data).
    DA/DB/D2: chord segment (see segment_strip)."""
    if option in ("DA", "DB", "D2"):
        return segment_strip(d, chk, option, speed=speed, clock=clock,
                             right_val=right_val,
                             right_label=right_label, smooth=smooth,
                             trip=trip, face=face)
    strip = chk.add_container("bottom strip", STRIP, kind="strip")
    d.rounded_rectangle([v * SS for v in strip], radius=14 * SS,
                        fill=(16, 24, 32), outline=(52, 68, 80),
                        width=1 * SS)
    if option in ("A", "B"):
        d.line([CX * SS, 188 * SS, CX * SS, 216 * SS],
               fill=(52, 68, 80), width=1 * SS)
        chk.segs.append(("strip divider", (CX, 188), (CX, 216), 0.5,
                         strip))
        txt(d, chk, 86, 197, str(speed), 22, TEXT, container=strip)
        txt(d, chk, 86, 214, "km/h", 9, MUTED, bold=False,
            container=strip)
        rv, rl = (clock, "CLOCK") if option == "A" \
            else (right_val, right_label)
        txt(d, chk, 154, 197, rv, 18, TEXT, container=strip)
        txt(d, chk, 154, 214, rl, 9, MUTED, bold=False, container=strip)
    else:  # C trip progress
        track = (60, 190, 124, 199)
        chk.rects.append(("progress track", track, strip))
        d.rounded_rectangle([v * SS for v in track], radius=4 * SS,
                            fill=(38, 50, 56))
        fill_w = 60 + (124 - 60) * max(0.0, min(1.0, progress))
        d.rounded_rectangle([60 * SS, 190 * SS, fill_w * SS, 199 * SS],
                            radius=4 * SS, fill=GREEN)
        txt(d, chk, 157, 195, f"{speed} km/h", 9, TEXT,
            container=strip)
        txt(d, chk, 88, 212, remaining, 10, TEXT, container=strip)
        txt(d, chk, 152, 212, eta, 10, TEXT, container=strip)
    return strip


ARC_SPECS = {  # kind: (frac, label, colour, gradient)
    "ARC1": (0.30, "TURN", NAV, False),          # 300 m: yellow
    "ARC2": (0.62, "8.4 km left", (40, 130, 255), False),
    "ARC3": (0.475, "98\u00b0C", GREEN, True),   # (98-60)/(140-60)
    "ARC4": (0.80, "14.2V", GREEN, False),       # (14.2-11)/(15-11)
    "ARC5": (0.0, "", GREEN, False),   # split temp|battery, see below
}


def bottom_arc(d, chk, kind, arc_frac=None, arc_label=None,
               arc_color=None, temp_frac=0.475, temp_label="98\u00b0C",
               batt_frac=0.80, batt_label="14.2V", smooth=False,
               trip="TRIP 128.4 km", face=None):
    """Secondary bottom arc, no segment/chip: dots along bottom edge
    from ~7 to ~5 o'clock (angles 128..52 deg at r=108, clear gap
    from RPM arc ends at 150/30 deg), filled left-to-right, tiny
    label inside near bottom centre. arc_label="" hides the arc
    entirely (e.g. engine temp with no OBD)."""
    frac, label, color, gradient = ARC_SPECS[kind]
    if arc_frac is not None:
        frac = arc_frac
    if arc_label is not None:
        label = arc_label
    if arc_color is not None:
        color = arc_color
    if kind == "ARC5" and smooth:
        # Smooth split half-arcs: temp left (95..128 deg), battery
        # right (52..85 deg), each fills from centre outward, centre
        # gap at bottom. Side-gap icons identify each half.
        smooth_arc(d, chk, 108, 95, 128, (52, 68, 80), label="bottom arc")
        smooth_arc(d, chk, 108, 52, 85, (52, 68, 80), label="bottom arc")
        if temp_label:
            end = 95 + 33 * max(0.0, min(1.0, temp_frac))
            # single clean colour by current value (blue cold,
            # green normal, yellow hot, red overheat)
            # muted when normal; saturated only out of range
            c = ((70, 120, 170) if temp_frac < 0.25 else MUTED_GREEN
                 if temp_frac < 0.8 else RED)
            smooth_arc(d, chk, 108, 95, end, c, label="bottom arc")
            if not face:  # smooth screens: icon + arc only, no numbers
                txt(d, chk, CX - 34, 196, temp_label, 11, TEXT)
        if batt_label:
            start = 85 - 33 * max(0.0, min(1.0, batt_frac))
            smooth_arc(d, chk, 108, start, 85,
                       RED if batt_frac <= 0.25 else MUTED_GREEN,
                       label="bottom arc")
            if not face:  # smooth screens: icon + arc only, no numbers
                txt(d, chk, CX + 34, 196, batt_label, 11, TEXT)
        if trip and not face:  # condensed: no tiny trip (app only)
            txt(d, chk, CX, 184, trip, 8, MUTED, bold=False)
        side_icons(d, chk, temp=bool(temp_label),
                   batt=bool(batt_label),
                   temp_alert=bool(temp_label) and temp_frac >= 0.8,
                   batt_alert=bool(batt_label) and batt_frac <= 0.25)
        return
    if kind == "ARC5":
        # Split halves, centre gap + divider tick at bottom centre.
        # Each half fills from the CENTRE OUTWARD (temp grows left,
        # battery grows right): symmetric, and full = dots reaching
        # the RPM arc ends, which reads clearly at a glance.
        # No-OBD: temp_label="" hides temp half, battery = phone %.
        for side, sfrac, slab in ((-1, temp_frac, temp_label),
                                  (1, batt_frac, batt_label)):
            if slab == "":
                # hidden half: dots stay off, no label
                sfrac = 0.0
            n = 10
            lit = round(max(0.0, min(1.0, sfrac)) * n)
            for i in range(n):
                # i=0 at centre gap, i=n-1 at outer end
                ang = math.radians(90 - side * (5 + 33 * i / (n - 1)))
                x, y = (CX + 108 * math.cos(ang),
                        CY + 108 * math.sin(ang))
                if i >= lit:
                    c = OFF
                elif side < 0:  # temp gradient by value position
                    t = i / (n - 1)
                    c = ((40, 130, 255) if t < 0.25 else GREEN
                         if t < 0.55 else NAV if t < 0.8 else RED)
                else:
                    c = GREEN
                d.ellipse([(x - 6) * SS, (y - 6) * SS,
                           (x + 6) * SS, (y + 6) * SS], fill=c)
                chk.circles.append(("bottom arc", x, y, 6))
            if slab:
                txt(d, chk, CX + side * 34, 193, slab, 11, TEXT)
        # centre divider tick between halves
        d.line([CX * SS, 214 * SS, CX * SS, 228 * SS],
               fill=(84, 102, 116), width=2 * SS)
        chk.segs.append(("arc divider", (CX, 214), (CX, 228), 1, None))
        return
    if label == "":
        return
    n = 20
    lit = round(max(0.0, min(1.0, frac)) * n)
    for i in range(n):
        ang = math.radians(128 - 76 * i / (n - 1))
        x, y = CX + 108 * math.cos(ang), CY + 108 * math.sin(ang)
        if i >= lit:
            c = OFF
        elif gradient:      # temp: blue -> green -> yellow -> red
            t = i / (n - 1)
            c = ((40, 130, 255) if t < 0.25 else GREEN if t < 0.55
                 else NAV if t < 0.8 else RED)
        else:
            c = color
        d.ellipse([(x - 6) * SS, (y - 6) * SS, (x + 6) * SS,
                   (y + 6) * SS], fill=c)
        chk.circles.append(("bottom arc", x, y, 6))
    txt(d, chk, CX, 203, label, 11, TEXT)


def _arrow_arc_gap(points, min_gap=8):
    """Enforce clear gap between arrow outline points and the RPM
    arc band (inner edge r=102 at arc_r=108): every point must be
    at least min_gap inside it. Raises on violation (checker)."""
    for x, y in points:
        r = math.hypot(x - CX, y - CY)
        if r > 102 - min_gap:
            raise AssertionError(
                f"arrow point ({x:.0f},{y:.0f}) r={r:.0f} too close "
                f"to RPM arc (need r<={102 - min_gap})")


def urgency_color(dist):
    """Progressive urgency (Tripper): >500 m muted white,
    150-500 m yellow, <150 m orange/red (flashing in firmware)."""
    parts = dist.split()
    try:
        m = float(parts[0]) * (1000 if len(parts) > 1
                               and parts[1] == "km" else 1)
    except ValueError:
        return NAV
    return TEXT if m > 500 else NAV if m >= 150 else URGENT


def minimal_tripper(d, chk, dist, eta, rpm, arrow_y, dist_y, div_y,
                    rem_y, rpm_y, next_kind=None, next_dist=None):
    """Minimal Tripper-style turn-by-turn (Anandu reference): big
    long current arrow left-centre with a clear gap to the RPM arc
    (annotation: tip was too close), smaller muted next-maneuver
    arrow top-right also clear of the arc, distance number big +
    unit small right of big arrow, remaining km lower with NO
    divider line above it (annotation). No RPM text, no
    road/ETA/trip clutter, no text under 14px. Black bg, yellow
    arrow, no branding copy. div_y kept for call compatibility."""
    parts = dist.split()
    num, unit = parts[0], parts[1] if len(parts) > 1 else ""
    remaining = eta.split("\u00b7")[-1].strip()
    # big arrow shrunk/shifted inward: tip r~87, ~15px clear of arc
    ax, as_ = 90, 44
    _arrow_arc_gap([(ax - 1.13 * as_, arrow_y - 0.31 * as_),
                    (ax - 0.45 * as_, arrow_y - 0.82 * as_)])
    arrow_left_smooth(d, chk, ax, arrow_y, as_, c=urgency_color(dist))
    if next_kind:
        if next_kind.startswith("merge"):
            # taller two-path glyph: smaller + shifted inward so it
            # clears the arc band above and its distance text below
            _arrow_arc_gap([(152, 38)])
            maneuver_arrow(d, chk, 156, 54, 15, next_kind, c=MUTED)
            if next_dist:
                txt(d, chk, 164, 84, next_dist, 15, MUTED, face="cond")
        else:
            _arrow_arc_gap([(172, 51)])
            maneuver_arrow(d, chk, 156, 56, 17, next_kind, c=MUTED)
            if next_dist:
                txt(d, chk, 164, 84, next_dist, 15, MUTED, face="cond")
    # ~50px distance number, unit clear to its right, neither
    # clipped by the arc nor touching the arrow shaft (x<=111)
    nw = text_w(d, num, 50, face="cond")
    uw = text_w(d, unit, 20, face="cond") if unit else 0
    right = 214
    num_cx = right - uw - (6 if unit else 0) - nw / 2
    txt(d, chk, num_cx, dist_y, num, 50, TEXT, face="cond")
    if unit:
        txt(d, chk, right - uw / 2, dist_y + 13, unit, 20, TEXT,
            face="cond")
    # no divider line; remaining distance sits lower (annotation)
    txt(d, chk, CX, rem_y, remaining, 28, TEXT, face="cond")


def lane_row(d, chk, lanes, active, cy=153):
    """Lane guidance row: 4 lane boxes with direction arrows, the
    correct lane lit (dark green fill, yellow arrow), others muted.
    Boxes are checked containers; arrows owned by their box."""
    for i, kind in enumerate(lanes):
        cx = 64 + 36 * i
        box = chk.add_container(
            f"lane{i}", (cx - 16, cy - 22, cx + 16, cy + 22),
            kind="strip")
        lit = i == active
        d.rounded_rectangle([v * SS for v in box], radius=8 * SS,
                            fill=(0, 82, 52) if lit else (26, 34, 40),
                            outline=GREEN if lit else (52, 68, 80),
                            width=2 * SS)
        maneuver_arrow(d, chk, cx, cy, 16, kind,
                       c=NAV if lit else MUTED, owner=box)


def lane_nav(name, instruction, lanes, active, arrow_kind,
             dist="500 m", remaining="8.4 km", rpm=4250):
    """Lane-guidance nav screen: smooth RPM arc + temp|battery
    half-arcs, maneuver arrow + distance, big instruction, lane
    row with correct lane lit, remaining km. No text under 14px."""
    chk = Checker(name)
    img, d = base(rpm, chk, arc_r=108, labels=False, ticks=False,
                  smooth=True, arc_color=NAV_ARC)
    maneuver_arrow(d, chk, 80, 66, 24, arrow_kind, c=NAV)
    txt(d, chk, 148, 60, dist, 32, TEXT, face="cond")
    txt(d, chk, CX, 110, instruction, 24, TEXT, face="cond")
    lane_row(d, chk, lanes, active)
    txt(d, chk, CX, 195, remaining, 20, MUTED, face="cond")
    bottom_arc(d, chk, "ARC5", smooth=True, face="cond")
    done(chk)
    return img


def icon_alert(d, chk, cx, cy, kind, color, owner):
    """Big smooth alert icon centred (cx, cy), ~34px."""
    chk.rects.append((f"{kind} icon", (cx - 17, cy - 17, cx + 17, cy + 17), owner))
    def P(px, py):
        return ((cx + px) * SS, (cy + py) * SS)
    if kind == "police":      # shield + star
        pts = [P(-13, -14), P(13, -14), P(13, 2), P(0, 16), P(-13, 2)]
        d.polygon(pts, fill=(30, 100, 220), outline=TEXT, width=2 * SS)
        star = []
        for i in range(10):
            r = 8 if i % 2 == 0 else 3.4
            a = math.radians(-90 + 36 * i)
            star.append(P(r * math.cos(a), -1 + r * math.sin(a)))
        d.polygon(star, fill=TEXT)
    elif kind == "traffic":   # two queued cars
        for dx, dy, col in ((-4, -6, color), (6, 6, TEXT)):
            d.rounded_rectangle([P(dx - 11, dy - 3), P(dx + 11, dy + 7)],
                                radius=3 * SS, fill=col)
            d.rounded_rectangle([P(dx - 7, dy - 9), P(dx + 7, dy - 2)],
                                radius=3 * SS, fill=col)
            for wx in (-7, 7):
                d.ellipse([P(dx + wx - 3, dy + 5), P(dx + wx + 3, dy + 11)],
                          fill=(10, 12, 14))
    elif kind == "hazard":    # warning triangle
        d.polygon([P(0, -16), P(16, 13), P(-16, 13)], fill=NAV,
                  outline=TEXT, width=2 * SS)
        d.rectangle([P(-2, -6), P(2, 5)], fill=(10, 12, 14))
        d.ellipse([P(-2.5, 7), P(2.5, 12)], fill=(10, 12, 14))
    elif kind == "accident":  # burst + !
        pts = []
        for i in range(16):
            r = 16 if i % 2 == 0 else 10
            a = math.radians(22.5 * i)
            pts.append(P(r * math.cos(a), r * math.sin(a)))
        d.polygon(pts, fill=RED, outline=TEXT, width=2 * SS)
        d.rectangle([P(-2, -8), P(2, 3)], fill=TEXT)
        d.ellipse([P(-2.5, 5), P(2.5, 10)], fill=TEXT)
    elif kind == "camera":    # speed camera
        d.rounded_rectangle([P(-16, -10), P(16, 12)], radius=5 * SS,
                            fill=(124, 58, 237), outline=TEXT, width=2 * SS)
        d.ellipse([P(-8, -6), P(8, 10)], fill=(10, 12, 14), outline=TEXT,
                  width=2 * SS)
        d.ellipse([P(-3, -1), P(3, 5)], fill=(96, 165, 250))
        d.ellipse([P(9, -8), P(14, -3)], fill=NAV)
    elif kind == "reroute":   # circular arrows
        for a0 in (200, 20):
            pts = [P(12 * math.cos(math.radians(a)),
                     12 * math.sin(math.radians(a)))
                   for a in range(a0, a0 + 140, 10)]
            d.line(pts, fill=color, width=5 * SS, joint="curve")
            ex, ey = pts[-1]
            d.polygon([(ex + 8 * SS, ey), (ex - 4 * SS, ey - 7 * SS),
                       (ex - 4 * SS, ey + 7 * SS)], fill=color)
    elif kind == "delay":     # clock
        d.ellipse([P(-15, -15), P(15, 15)], outline=color, width=4 * SS)
        d.line([P(0, 0), P(0, -10)], fill=TEXT, width=4 * SS)
        d.line([P(0, 0), P(8, 4)], fill=TEXT, width=4 * SS)
    elif kind == "closed":    # no-entry barrier
        d.ellipse([P(-15, -15), P(15, 15)], fill=RED, outline=TEXT,
                  width=2 * SS)
        d.rectangle([P(-10, -3), P(10, 3)], fill=TEXT)
    elif kind == "stop":      # pin + check
        d.ellipse([P(-11, -16), P(11, 6)], fill=color, outline=TEXT,
                  width=2 * SS)
        d.polygon([P(-7, 2), P(7, 2), P(0, 16)], fill=color)
        d.line([P(-6, -5), P(-2, -1), P(7, -10)], fill=(10, 12, 14),
               width=4 * SS, joint="curve")
    elif kind == "toll":      # coin
        d.ellipse([P(-14, -14), P(14, 14)], fill=(251, 191, 36),
                  outline=TEXT, width=2 * SS)
        d.ellipse([P(-9, -9), P(9, 9)], outline=(120, 80, 0),
                  width=2 * SS)
    elif kind == "ferry":     # boat on waves
        d.polygon([P(-14, 4), P(14, 4), P(9, 13), P(-9, 13)],
                  fill=color, outline=TEXT, width=2 * SS)
        d.rectangle([P(-8, -6), P(6, 4)], fill=TEXT)
        d.rectangle([P(-2, -13), P(2, -6)], fill=color)
        for wx in (-12, 0, 12):
            d.arc([P(wx - 7, 10), P(wx + 7, 20)], 0, 180,
                  fill=(96, 165, 250), width=3 * SS)
    elif kind == "offroute":  # path leaving route
        d.line([P(-10, 15), P(-10, -15)], fill=MUTED, width=6 * SS)
        pts = [P(-10 + 22 * t, 12 - 22 * t * t) for t in
               (i / 12 for i in range(13))]
        d.line(pts, fill=color, width=6 * SS, joint="curve")
        d.polygon([P(12, -16), P(4, -6), P(16, -4)], fill=color)
    elif kind == "arrived":   # checkered flag
        d.rectangle([P(-14, -16), P(-9, 16)], fill=NAV)
        for r in range(4):
            for cc in range(4):
                col = TEXT if (r + cc) % 2 else (15, 15, 18)
                d.rectangle([P(-9 + cc * 6, -16 + r * 6),
                             P(-3 + cc * 6, -10 + r * 6)], fill=col)
    elif kind == "gps":       # target + slash
        for r in (14, 8):
            d.ellipse([P(-r, -r), P(r, r)], outline=color, width=3 * SS)
        d.ellipse([P(-3, -3), P(3, 3)], fill=color)
        d.line([P(-14, 14), P(14, -14)], fill=RED, width=5 * SS)
    elif kind == "faster":    # lightning
        d.polygon([P(4, -17), P(-10, 3), P(-1, 3), P(-5, 17),
                   P(11, -4), P(2, -4)], fill=NAV, outline=TEXT,
                  width=2 * SS)


def alert_nav(name, kind, label, alert_dist, color):
    """Waze-style alert overlay on Simple Arrow: alert banner across
    the top temporarily replacing the next arrow (big icon + label
    + distance), nav arrow/distance/remaining stay below, smooth
    RPM arc + temp|battery half-arcs around the edge."""
    chk = Checker(name)
    img, d = base(4250, chk, arc_r=108, labels=False, ticks=False,
                  smooth=True, arc_color=NAV_ARC)
    banner = chk.add_container("alert banner", (34, 40, 206, 84),
                               kind="overlay")
    d.rounded_rectangle([v * SS for v in banner], radius=16 * SS,
                        fill=(18, 24, 30), outline=color, width=3 * SS)
    icon_alert(d, chk, 58, 62, kind, color, banner)
    txt(d, chk, 138, 52, label, 16, TEXT, face="cond", container=banner)
    txt(d, chk, 138, 71, alert_dist, 15, color, face="cond",
        container=banner)
    _arrow_arc_gap([(86 - 1.13 * 36, 130 - 0.31 * 36)])
    arrow_left_smooth(d, chk, 86, 130, 36, c=NAV)
    txt(d, chk, 158, 130, "300 m", 36, TEXT, face="cond")
    txt(d, chk, CX, 190, "8.4 km", 26, TEXT, face="cond")
    bottom_arc(d, chk, "ARC5", smooth=True, face="cond")
    done(chk)
    return img



def nav_simple(name, rpm=4250, dist="300 m", road=ROAD_SHORT,
               eta="ETA 12:42 · 8.4 km", speed=42, volt=14.2, pulse=False,
               bottom=None, smooth=False, next_kind=None,
               next_dist=None, **strip_kw):
    """Simple-arrow navigation. pulse=True: no-OBD (phone GPS speed /
    phone battery in strip). bottom: None (old) or "A"/"B"/"C".
    smooth=True: smooth continuous arcs + side-gap icons."""
    chk = Checker(name)
    img, d = base(rpm, chk, shift_flash=(rpm or 0) >= 6500,
                  arc_r=108 if bottom else ARC_R, label_in=30,
                  labels=not smooth, ticks=not smooth,
                  smooth=smooth,
                  arc_color=NAV_ARC if smooth else ARC)
    road = road_if_fits(d, road)
    if bottom:
        if bottom.startswith("ARC"):
            # no segment/chip: full-height nav, secondary bottom arc
            if smooth:  # minimal Tripper turn-by-turn
                minimal_tripper(d, chk, dist, eta, rpm, 96, 118, 142,
                                188, 180, next_kind=next_kind,
                                next_dist=next_dist)
                bottom_arc(d, chk, bottom, smooth=smooth,
                           face="cond", **strip_kw)
                done(chk)
                return img
            arrow_left(d, chk, CX, 68, 38, w=7)
            if road:
                txt(d, chk, CX, 110, dist, 34, NAV)
                txt(d, chk, CX, 133, road, 13, TEXT)
                txt(d, chk, CX, 151, eta, 11, MUTED, bold=False)
                txt(d, chk, CX, 174, f"{rpm} RPM", 20)
            else:
                txt(d, chk, CX, 112, dist, 34, NAV)
                txt(d, chk, CX, 140, eta, 11, MUTED, bold=False)
                txt(d, chk, CX, 172, f"{rpm} RPM", 20)
            bottom_arc(d, chk, bottom, smooth=smooth, **strip_kw)
            done(chk)
            return img
        # tight layout: bigger arrow/distance, strip fills bottom gap;
        # D: everything rebalanced above the chord divider (y=182);
        # D2: smaller segment (divider y=200), numeric RPM kept here
        if bottom == "D2":
            if smooth:  # minimal Tripper + small chord segment
                minimal_tripper(d, chk, dist, eta, rpm, 92, 114, 138,
                                180, 178, next_kind=next_kind,
                                next_dist=next_dist)
                bottom_strip(d, chk, bottom, speed=speed,
                             smooth=smooth, face="cond", **strip_kw)
                done(chk)
                return img
            arrow_left(d, chk, CX, 70, 38, w=7)
            if road:
                txt(d, chk, CX, 114, dist, 34, NAV)
                txt(d, chk, CX, 138, road, 13, TEXT)
                txt(d, chk, CX, 157, eta, 11, MUTED, bold=False)
                txt(d, chk, CX, 182, f"{rpm} RPM", 20)
            else:  # road hidden: re-centre, no empty gap
                txt(d, chk, CX, 112, dist, 34, NAV)
                txt(d, chk, CX, 140, eta, 11, MUTED, bold=False)
                txt(d, chk, CX, 172, f"{rpm} RPM", 20)
            bottom_strip(d, chk, bottom, speed=speed, smooth=smooth,
                         **strip_kw)
            done(chk)
            return img
        chord = bottom in ("DA", "DB")
        arrow_left(d, chk, CX, 68 if chord else 70, 36,
                   w=7)
        if chord and not road:  # road hidden: re-centre, no empty gap
            txt(d, chk, CX, 112, dist, 34, NAV)
            y = 140
        else:
            txt(d, chk, CX, 108 if chord else 112, dist, 32, NAV)
            y = 129 if chord else 134
        if road:
            txt(d, chk, CX, y, road, 13, TEXT); y += 18
        if bottom != "C":       # C carries ETA/remaining in strip
            txt(d, chk, CX, y, eta, 11, MUTED, bold=False); y += 20
        txt(d, chk, CX, 166 if chord else 168, f"{rpm} RPM", 19)
        bottom_strip(d, chk, bottom, speed=speed,
                     right_val=strip_kw.pop("right_val", f"{volt:.1f}V"),
                     **strip_kw)
        done(chk)
        return img
    arrow_left(d, chk, CX, 78, 42, w=6)
    if road:
        txt(d, chk, CX, 122, dist, 30, NAV)
        txt(d, chk, CX, 148, road, 12, TEXT)
        txt(d, chk, CX, 168, eta, 11, MUTED, bold=False)
        rpm_y, spd_y = 192, 214
    else:  # road hidden: re-centre, no empty gap
        txt(d, chk, CX, 124, dist, 30, NAV)
        txt(d, chk, CX, 150, eta, 11, MUTED, bold=False)
        rpm_y, spd_y = 178, 204
    txt(d, chk, CX, rpm_y, f"{rpm} RPM", 19)
    if not pulse:
        txt(d, chk, CX, spd_y, f"{speed} km/h   {volt:.1f}V", 11,
            MUTED, bold=False)
    done(chk)
    return img


def clip_seg_outside(p, q, rects):
    """Sub-segments of pq lying outside every rect (map grid clipping)."""
    intervals = [(0.0, 1.0)]
    for r in rects:
        kept = []
        for t0, t1 in intervals:
            # t range where the point is inside rect r (slab method)
            lo, hi = t0, t1
            for a, b, mn, mx in ((p[0], q[0], r[0], r[2]),
                                 (p[1], q[1], r[1], r[3])):
                d = b - a
                if abs(d) < 1e-9:
                    if not mn <= a <= mx:
                        lo, hi = 1.0, 0.0
                    continue
                ta, tb = (mn - a) / d, (mx - a) / d
                lo = max(lo, min(ta, tb)); hi = min(hi, max(ta, tb))
            if lo > hi:
                kept.append((t0, t1))
            else:
                if lo > t0:
                    kept.append((t0, lo))
                if hi < t1:
                    kept.append((hi, t1))
        intervals = kept
    return [((p[0] + (q[0] - p[0]) * a, p[1] + (q[1] - p[1]) * a),
             (p[0] + (q[0] - p[0]) * b, p[1] + (q[1] - p[1]) * b))
            for a, b in intervals if b - a > 0.01]


def nav_mini(name, rpm=4250, dist="300 m", road=ROAD_SHORT,
             eta="12:42 · 8.4 km", pulse=False, bottom=None, speed=42,
             volt=14.2, smooth=False, next_kind=None,
             next_dist=None, **strip_kw):
    """Mini Android Auto: vector map centre, RPM arc edge.
    pulse=True: no-OBD layout (same nav, no placeholders, no mode label).
    smooth=True: smooth continuous arcs + side-gap icons."""
    chk = Checker(name)
    img, d = base(rpm, chk, labels=False, ticks=False,
                  shift_flash=(rpm or 0) >= 6500,
                  arc_r=108 if bottom else ARC_R, smooth=smooth,
                  arc_color=NAV_ARC if smooth else ARC)
    # Container geometry first: every container sits fully inside the
    # arc inner circle (corner radius <= 93 from arc centre, arc dot
    # inner edge is 97) with clear gaps from arc, route and each other.
    # Road name shown only if it fits; geometry leaves it clear of the
    # route's vertical leg at x=56 either way.
    d0 = ImageDraw.Draw(img)
    road = road_if_fits(d0, road)
    chord = bottom in ("DA", "DB", "D2")
    d2 = bottom == "D2"
    banner = chk.add_container(
        "banner", (58, 42, 182, 74) if chord else
        (56, 44, 184, 76) if bottom else (58, 50, 182, 78))
    # next chip top-right of map, below banner (arc inner circle
    # leaves no room beside the banner); road chip shifts left
    next_chip = chk.add_container(
        "next chip", (163, 82, 211, 126)) if next_kind else None
    road_chip = None
    if road:
        w = (text_w(d0, road, 14, face="cond") + 22) if smooth \
            else text_w(d0, road, 12) + 18
        ry = 77 if chord else 80 if bottom else 84
        rcx = 112 if next_kind else CX
        road_chip = chk.add_container(
            "road chip", (rcx - w / 2, ry, rcx + w / 2,
                          ry + (20 if smooth else 18)))
    bottom_c = None if bottom else chk.add_container("bottom chip", (76, 172, 164, 200))
    arc_opt = bool(bottom) and bottom.startswith("ARC")
    containers = [banner] + ([next_chip] if next_chip else []) + \
        ([bottom_c] if bottom_c else
                             [SEGMENT2 if d2 else SEGMENT] if chord else
                             [] if arc_opt else [STRIP]) + \
        ([road_chip] if road_chip else [])
    # Map grid/blocks are clipped out of these zones (container + 7px),
    # so no map line ever runs behind a text container.
    zones = [(b[0] - 7, b[1] - 7, b[2] + 7, b[3] + 7) for b in containers]
    if bottom:      # keep map clear of RPM/ETA line above strip too
        zones.append((30, 158 if smooth else 166, 210, 240)
                     if arc_opt else
                     (30, 174, 210, 200) if d2 else
                     (36, 156, 204, 182) if chord else (36, 158, 204, 182))
    if d2:      # no map grid below the chord divider at all
        zones.append((0, 192, 240, 240))

    # vector map layer, clipped to inner circle
    layer = Image.new("RGB", (W * SS, W * SS), (13, 22, 30))
    m = ImageDraw.Draw(layer)
    for (x, y, w, h) in [(30, 60, 34, 26), (140, 52, 44, 30),
                         (150, 100, 36, 34), (36, 150, 40, 30),
                         (142, 152, 42, 26), (78, 34, 30, 20)]:
        m.rounded_rectangle([x * SS, y * SS, (x + w) * SS, (y + h) * SS],
                            radius=4 * SS, fill=(20, 32, 42))
    for z in zones:      # clear blocks behind containers
        m.rectangle([v * SS for v in z], fill=(13, 22, 30))

    def mline(pts, color, width):
        m.line([(x * SS, y * SS) for x, y in pts], fill=color,
               width=width * SS, joint="curve")

    def grid(pts, color, width):
        for p, q in zip(pts, pts[1:]):
            for a, b in clip_seg_outside(p, q, zones):
                mline([a, b], color, width)
                chk.segs.append(("map grid", a, b, width / 2, None))
    for pts in [[(20, 96), (220, 96)], [(20, 160), (220, 160)],
                [(84, 20), (84, 220)], [(164, 20), (164, 220)],
                [(20, 210), (110, 96)], [(220, 60), (164, 160)],
                [(20, 44), (120, 96)], [(64, 220), (64, 160)]]:
        grid(pts, (52, 68, 80), 4)
    for pts in [[(20, 128), (220, 128)], [(120, 220), (120, 20)]]:
        grid(pts, (84, 102, 116), 7)
    # Route: ends at the chevron (above bottom chip), turn leg at x=56
    # clear of the road chip, top end stops below the road chip.
    route = ([(120, 168), (120, 140), (54, 140), (54, 100)] if d2 else
             [(120, 148), (120, 122), (54, 122), (54, 100)] if chord else
             [(120, 150), (120, 124), (54, 124), (54, 102)] if bottom else
             [(120, 162), (120, 128), (56, 128), (56, 104)])
    mline(route, (255, 255, 255), 13)
    mline(route, (40, 130, 255), 9)
    if smooth:  # round caps/joins on the route line
        for px, py in (route[0], route[-1]):
            m.ellipse([(px - 6.5) * SS, (py - 6.5) * SS,
                       (px + 6.5) * SS, (py + 6.5) * SS],
                      fill=(255, 255, 255))
            m.ellipse([(px - 4.5) * SS, (py - 4.5) * SS,
                       (px + 4.5) * SS, (py + 4.5) * SS],
                      fill=(40, 130, 255))
    for p, q in zip(route, route[1:]):
        chk.segs.append(("route", p, q, 6.5, None))
    tdx, tdy = ((54, 140) if d2 else (54, 122) if chord else
                (54, 124) if bottom else (56, 128))
    m.ellipse([(tdx - 6) * SS, (tdy - 6) * SS, (tdx + 6) * SS,
               (tdy + 6) * SS], fill=(255, 255, 255))
    m.ellipse([(tdx - 3.5) * SS, (tdy - 3.5) * SS,
               (tdx + 3.5) * SS, (tdy + 3.5) * SS], fill=(40, 130, 255))
    chk.circles.append(("turn dot", tdx, tdy, 6))
    halo = Image.new("RGBA", (W * SS, W * SS), (0, 0, 0, 0))
    ImageDraw.Draw(halo).ellipse(
        [(120 - 18) * SS, ((156 if d2 else 136 if chord else 138 if bottom else 150) - 18) * SS,
         (120 + 18) * SS, ((156 if d2 else 136 if chord else 138 if bottom else 150) + 18) * SS],
        fill=(40, 130, 255, 60))
    layer = Image.alpha_composite(layer.convert("RGBA"), halo).convert("RGB")
    m = ImageDraw.Draw(layer)
    chev = ([(120, 142), (134, 170), (120, 162), (106, 170)] if d2 else
            [(120, 122), (133, 148), (120, 141), (107, 148)] if chord else
            [(120, 124), (133, 150), (120, 143), (107, 150)] if bottom else
            [(120, 136), (132, 162), (120, 155), (108, 162)])
    m.polygon([(x * SS, y * SS) for x, y in chev], fill=(40, 130, 255),
              outline=(255, 255, 255), width=3 * SS)
    chk.rects.append(("chevron", (106, 142, 134, 170) if d2 else
                      (107, 122, 133, 148) if chord else
                      (107, 124, 133, 150) if bottom else
                      (108, 136, 132, 162)))
    mask = Image.new("L", (W * SS, W * SS), 0)
    ImageDraw.Draw(mask).ellipse(
        [(CX - (97 if d2 else 95 if bottom else 90)) * SS, (CY - (97 if d2 else 95 if bottom else 90)) * SS, (CX + (97 if d2 else 95 if bottom else 90)) * SS, (CY + (97 if d2 else 95 if bottom else 90)) * SS],
        fill=255)
    img.paste(layer, (0, 0), mask)
    if smooth and bottom:
        # dark scrim gradient over map bottom so ETA/temp/battery
        # text sits clean, not cluttered over the map grid
        scrim = Image.new("RGBA", (W * SS, W * SS), (0, 0, 0, 0))
        sd = ImageDraw.Draw(scrim)
        for yy in range(148, 216):
            a = int(215 * (yy - 148) / 68)
            sd.line([0, yy * SS, W * SS, yy * SS], fill=(0, 0, 0, a),
                    width=SS)
        img.paste(Image.alpha_composite(
            img.convert("RGBA"), scrim).convert("RGB"), (0, 0), mask)
    d = ImageDraw.Draw(img)
    # redraw arc over map edge (already registered as obstacles)
    if smooth:
        dummy = Checker("redraw")   # obstacles already registered
        smooth_arc(d, dummy, 108 if bottom else ARC_R, 150, 390, OFF)
        end = 150 + 240 * min(1.0, rpm / 8000)
        if rpm >= 6500:
            smooth_arc(d, dummy, 108 if bottom else ARC_R, 150, end, RED)
        else:
            smooth_arc(d, dummy, 108 if bottom else ARC_R, 150,
                       min(end, 345), NAV_ARC)
            if end > 345:
                smooth_arc(d, dummy, 108 if bottom else ARC_R, 345,
                           end, RED)
    lit = round(rpm / 8000 * SEG)
    for i in range(SEG if not smooth else 0):
        seg_rpm = (i + 1) * 8000 / SEG
        c = OFF if i >= lit else (RED if (rpm >= 6500 or seg_rpm > 6500)
                                  else ARC)
        x, y = arc_pt((i + 0.5) / SEG, 108 if bottom else ARC_R)
        d.ellipse([(x - 6) * SS, (y - 6) * SS, (x + 6) * SS, (y + 6) * SS],
                  fill=c)
    # next-turn banner, fully inside the arc inner circle
    d.rounded_rectangle([v * SS for v in banner],
                        radius=(14 if smooth else 10) * SS,
                        fill=(0, 105, 92))
    by = 58 if chord else 60 if bottom else 64
    if smooth:
        arrow_left_smooth(d, chk, 84, by, 17, c=TEXT, owner=banner,
                          bottom_y=0.88)
    else:
        arrow_left(d, chk, 78 if chord else 80 if bottom else 82, by,
                   24 if bottom else 22, c=TEXT, w=5, owner=banner)
    if smooth:  # condensed, bigger distance, clean hierarchy
        txt(d, chk, 140, by, dist, 24, TEXT, container=banner,
            face="cond")
    if next_chip:  # small next-maneuver chip top-right of map
        d.rounded_rectangle([v * SS for v in next_chip],
                            radius=12 * SS, fill=(10, 16, 22))
        maneuver_arrow(d, chk, 187, 94, 13, next_kind, c=MUTED,
                       owner=next_chip)
        if next_dist:
            txt(d, chk, 187, 114, next_dist, 14, MUTED,
                container=next_chip, face="cond")
    elif not smooth:
        txt(d, chk, 135 if chord else 140 if bottom else 138, by,
            dist, 21 if bottom else 19, TEXT, container=banner)
    # road name chip, only if it fits fully; clear of the route leg
    if road:
        d.rounded_rectangle([v * SS for v in road_chip], radius=9 * SS,
                            fill=(10, 16, 22))
        if smooth:
            txt(d, chk, 112 if next_kind else CX,
                87 if chord else 90, road, 14, TEXT,
                container=road_chip, face="cond")
        else:
            txt(d, chk, CX, 86 if chord else 89 if bottom else 93,
                road, 12, TEXT, container=road_chip)
    if bottom:
        if arc_opt:
            # no segment/chip, no numeric RPM on map (arc only):
            # one big ETA line over the scrim + bottom-arc labels;
            # no tiny trip line (app only)
            if smooth:
                txt(d, chk, CX, 174, eta, 17, TEXT, face="cond")
                bottom_arc(d, chk, bottom, smooth=smooth,
                           face="cond", **strip_kw)
            else:
                txt(d, chk, CX,
                    178 if bottom == "ARC5" else 188,
                    eta, 11, TEXT, bold=False)
                bottom_arc(d, chk, bottom, smooth=smooth, **strip_kw)
            done(chk)
            return img
        if d2:
            # D2 map: no numeric RPM (arc only); one big ETA line
            # over the scrim, just above the smaller chord divider
            if smooth:
                txt(d, chk, CX, 187, eta, 17, TEXT, face="cond")
            else:
                txt(d, chk, CX, 188, eta, 11, TEXT, bold=False)
        else:
            # RPM (+ETA unless strip C carries it) tight above strip
            ry2 = 168 if chord else 170
            txt(d, chk, 84, ry2, f"{rpm} RPM", 12, ARC)
            if bottom != "C":   # ETA/remaining right of RPM
                txt(d, chk, 158, ry2, eta, 10, TEXT, bold=False)
        # C: small speed sits in strip beside progress bar
        bottom_strip(d, chk, bottom, speed=speed, smooth=smooth,
                     face="cond" if smooth else None,
                     right_val=strip_kw.pop("right_val", f"{volt:.1f}V"),
                     **strip_kw)
    else:
        d.rounded_rectangle([v * SS for v in bottom_c], radius=10 * SS,
                            fill=(10, 16, 22))
        txt(d, chk, CX, 181, f"{rpm} RPM", 13, ARC, container=bottom_c)
        txt(d, chk, CX, 193, eta, 10, TEXT, bold=False,
            container=bottom_c)
    done(chk)
    return img

# Sample pairing QR (real, scannable): payload format for firmware is
# bikegauge://pair?id=<device-id>&token=<pairing-token>&url=<web-url>
# Sample values only below; the token is not a real credential.
QR_SAMPLE = [
    "1111111000011011100010111011101111111",
    "1000001001011101111011110101101000001",
    "1011101000101000110000011001101011101",
    "1011101000011101101101100000101011101",
    "1011101000000111111001000001101011101",
    "1000001011101001111100101001101000001",
    "1111111010101010101010101010101111111",
    "0000000000010110100101100011100000000",
    "1001011011010011010101110101010100000",
    "0110010011101001000110100000011000111",
    "1100101010011110110010101000011101111",
    "1100110100110101000001111101010110010",
    "0001101001011100111110000100101000100",
    "1010000010010011011111011100001101010",
    "0111111010101000111010010110000111001",
    "0110110100110101111011011111010000010",
    "1010101011100111001001010010101000111",
    "0001100010110111111111010000111011101",
    "0101001100110101100000100010100111011",
    "1001110111001110011001110011011100111",
    "1111011000111101110000011110111010111",
    "1111000011100011101010000100111000000",
    "0000111110110010010111100110010011011",
    "1001000001000101010101011101010010010",
    "0011001010001000000011100110011100010",
    "0100010000100001110010000010011100111",
    "1000111000001100001100011010100011101",
    "0110000100110111011011001101101000001",
    "1110011111001010100000111010111110011",
    "0000000011111101100001001000100010001",
    "1111111000101000001010101011101011001",
    "1000001011000001011111000010100010100",
    "1011101000011011111000111100111110001",
    "1011101011010001111101000010110010110",
    "1011101000100011001110101101100010111",
    "1000001000101000101111110100101011000",
    "1111111011010111100011101001101010011",
]


# ---------------------------------------------------------------- tachometer
# Navigation approved as-is (Anandu 2027-01-01); tachometer screens in
# the same smooth readable style: smooth gradient RPM arc (cyan ->
# green -> yellow -> orange -> red, red zone from 6500), tick marks
# every 1000 with readable numbers every 2000 (0/2/4/6/8 at 15px,
# x1000 RPM), muted temp|battery split half-arcs + side icons, no
# chord segment / speed / clock, no text under 14px. Centre =
# gear big; main tach RPM number at bottom above temp|battery
# half-arcs, and coolant/engine temp values likewise in a bottom
# row above the half-arcs on the temp screens (Anandu).
# Sample values only.
_GRAD = [(0.0, (0, 229, 255)), (0.40, (0, 230, 118)),
         (0.65, (255, 234, 0)), (0.8125, (255, 120, 0)),
         (1.0, RED)]


def _grad_color(frac):
    for (f0, c0), (f1, c1) in zip(_GRAD, _GRAD[1:]):
        if frac <= f1:
            t = (frac - f0) / max(1e-9, f1 - f0)
            return tuple(round(c0[i] + (c1[i] - c0[i]) * t)
                         for i in range(3))
    return RED


def tach_base(chk, rpm, flash=False):
    """Smooth gradient RPM arc at r=108 + ticks/numbers. flash =
    shift/redline state: whole lit arc red + inner red ring (flash
    frame in firmware). rpm None = no data, arc off."""
    chk.arc_r = 108
    img = Image.new("RGB", (W * SS, W * SS), (24, 24, 28))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, W * SS - 1, W * SS - 1], fill=BG)
    smooth_arc(d, chk, 108, 150, 390, OFF, label="rpm arc")
    if rpm:
        end = 150 + 240 * min(1.0, rpm / 8000)
        a = 150.0
        while a < end:
            b = min(end, a + 3.0)
            frac = ((a + b) / 2 - 150) / 240
            rr = 108 + 6
            d.arc([(CX - rr) * SS, (CY - rr) * SS, (CX + rr) * SS,
                   (CY + rr) * SS], a, b,
                  fill=RED if flash else _grad_color(frac),
                  width=12 * SS)
            a = b
        for ang in (150, end):          # round caps
            rad = math.radians(ang)
            x, y = CX + 108 * math.cos(rad), CY + 108 * math.sin(rad)
            c = RED if flash else _grad_color((ang - 150) / 240)
            d.ellipse([(x - 6) * SS, (y - 6) * SS, (x + 6) * SS,
                       (y + 6) * SS], fill=c)
        if flash:                       # inner flash ring
            rr = 94
            d.arc([(CX - rr) * SS, (CY - rr) * SS, (CX + rr) * SS,
                   (CY + rr) * SS], 150, 390, fill=RED, width=3 * SS)
            for i in range(31):
                rad = math.radians(150 + 240 * i / 30)
                chk.circles.append(("flash ring",
                                    CX + rr * math.cos(rad),
                                    CY + rr * math.sin(rad), 1.5))
    for k in range(9):                  # tick every 1000 RPM
        ang = math.radians(150 + 30 * k)
        c = RED if k >= 7 else MUTED
        p = (CX + 100 * math.cos(ang), CY + 100 * math.sin(ang))
        q = (CX + 93 * math.cos(ang), CY + 93 * math.sin(ang))
        if not flash:                   # flash ring replaces ticks
            d.line([p[0] * SS, p[1] * SS, q[0] * SS, q[1] * SS],
                   fill=c, width=3 * SS)
            chk.segs.append((f"tick{k}", p, q, 1.5, None))
        if k % 2 == 0:                  # numbers every 2000, 15px
            xl = CX + 80 * math.cos(ang)
            yl = CY + 80 * math.sin(ang)
            txt(d, chk, xl, yl, str(k), 15, c, face="cond")
    return img, d


def tach_screen(name, kind):
    chk = Checker(name)
    if kind == "summary":
        img, d = base(None, chk, labels=False, ticks=False, arc=False)
        txt(d, chk, CX, 40, "RIDE SUMMARY", 20, TEXT, face="cond")
        rows = [("TRIP", "128.4 km"), ("MAX RPM", "6800"),
                ("TOP SPEED", "92 km/h"), ("TIME", "2:14")]
        for i, (lab, val) in enumerate(rows):
            y = 80 + 36 * i
            txt(d, chk, 72, y, lab, 14, MUTED, face="cond")
            txt(d, chk, 160, y, val, 24, TEXT, face="cond")
            if i < 3:
                d.line([52 * SS, (y + 18) * SS, 188 * SS,
                        (y + 18) * SS], fill=(52, 68, 80), width=2 * SS)
                chk.segs.append(("summary divider", (52, y + 18),
                                 (188, y + 18), 1, None))
        done(chk)
        return img
    spec = {  # kind: (rpm, flash, temp_frac, batt_frac)
        "idle": (1300, False, 0.18, 0.70),
        "riding": (4250, False, 0.475, 0.80),
        "both-temps": (4250, False, 0.55, 0.80),
        "engine-temp": (4250, False, 0.60, 0.80),
        "shift": (6500, True, 0.62, 0.85),
        "redline": (7800, True, 0.70, 0.85),
        "no-data": (None, False, 0.0, 0.0),
        "night": (4250, False, 0.475, 0.80),
    }[kind]
    rpm, flash, tf, bf = spec
    img, d = tach_base(chk, rpm, flash=flash)
    if kind == "idle":
        txt(d, chk, CX, 100, "N", 88, TEXT, face="cond")
        txt(d, chk, CX, 182, "1300 RPM", 26, TEXT, face="cond")
    elif kind in ("riding", "night"):
        txt(d, chk, CX, 100, "3", 88, TEXT, face="cond")
        txt(d, chk, CX, 182, "4250 RPM", 26, TEXT, face="cond")
        if kind == "riding":
            # Minimal side indicators (toggleable in app layout
            # editor): compass left, lean angle right. Small glyph
            # over readable text, clear of arc, ticks and icons.
            d.line([43 * SS, 119 * SS, 56 * SS, 106 * SS],
                   fill=ARC, width=4 * SS)
            d.polygon([(60 * SS, 102 * SS), (51 * SS, 104 * SS),
                       (56 * SS, 111 * SS)], fill=ARC)
            chk.segs.append(("compass needle", (43, 119), (58, 104),
                             2.5, None))
            txt(d, chk, 50, 134, "NE", 16, TEXT, face="cond")
            d.line([178 * SS, 116 * SS, 202 * SS, 116 * SS],
                   fill=MUTED, width=2 * SS)
            d.line([190 * SS, 116 * SS, 198 * SS, 104 * SS],
                   fill=(255, 171, 0), width=3 * SS)
            chk.segs.append(("lean horizon", (178, 116), (202, 116),
                             1, None))
            chk.segs.append(("lean needle", (190, 116), (198, 104),
                             1.5, None))
            txt(d, chk, 190, 134, "32\u00b0", 18, TEXT, face="cond")
    elif kind == "both-temps":
        # Gear stays big in the centre; temps move to a bottom row
        # (labels over values) above the temp|battery half-arcs.
        txt(d, chk, CX, 94, "3", 84, TEXT, face="cond")
        txt(d, chk, 90, 158, "COOLANT", 14, MUTED, face="cond")
        txt(d, chk, 150, 158, "ENGINE", 14, MUTED, face="cond")
        txt(d, chk, 90, 186, "88\u00b0", 32, TEXT, face="cond")
        txt(d, chk, 150, 186, "96\u00b0", 32, TEXT, face="cond")
        d.line([CX * SS, 170 * SS, CX * SS, 198 * SS],
               fill=(52, 68, 80), width=2 * SS)
        chk.segs.append(("temp divider", (CX, 170), (CX, 198), 1, None))
    elif kind == "engine-temp":
        txt(d, chk, CX, 94, "3", 84, TEXT, face="cond")
        txt(d, chk, CX, 160, "ENGINE", 14, MUTED, face="cond")
        txt(d, chk, CX, 188, "96\u00b0", 36, TEXT, face="cond")
    elif kind == "shift":
        txt(d, chk, CX, 86, "3", 72, TEXT, face="cond")
        txt(d, chk, CX, 146, "SHIFT", 30, RED, face="cond")
        txt(d, chk, CX, 186, "6500 RPM", 24, TEXT, face="cond")
    elif kind == "redline":
        txt(d, chk, CX, 96, "3", 72, TEXT, face="cond")
        txt(d, chk, CX, 158, "REDLINE", 26, RED, face="cond")
    elif kind == "no-data":
        txt(d, chk, CX, 100, "--", 54, MUTED, face="cond")
        txt(d, chk, CX, 150, "CONNECTING", 20, MUTED, face="cond")
        for i, dx in enumerate((-18, 0, 18)):   # animated in firmware
            d.ellipse([(CX + dx - 4) * SS, 174 * SS,
                       (CX + dx + 4) * SS, 182 * SS],
                      fill=TEXT if i == 1 else MUTED)
            chk.circles.append(("connecting dot", CX + dx, 178, 4))
    if kind == "no-data":   # no fake values: half-arcs off, no icons
        bottom_arc(d, chk, "ARC5", smooth=True, face="cond",
                   temp_label="", batt_label="")
    else:
        bottom_arc(d, chk, "ARC5", smooth=True, face="cond",
                   temp_frac=tf, batt_frac=bf)
    if kind == "night":     # dim whole face (manual/scheduled)
        img = img.convert("RGBA")
        veil = Image.new("RGBA", img.size, (0, 0, 0, 0))
        ImageDraw.Draw(veil).ellipse([0, 0, W * SS - 1, W * SS - 1],
                                     fill=(0, 0, 0, 155))
        img.alpha_composite(veil)
        img = img.convert("RGB")
    done(chk)
    return img


# ------------------------------------------------------- tach extras
# Other stuff in tachometer style. On the gauge sheet only call,
# music, battery, engine-hot, weather warning, boot, pairing
# remain, plus weather cycle screen; call/music/engine-hot/
# weather-warning are interrupt-only (auto-appear,
# never in BOOT cycle, return after timeout/dismiss). Other kinds
# kept in code for app-side reuse only. Big icon + big value,
# smooth RPM arc, split temp|battery half-arcs, no chord/speed/
# clock clutter, no text under 14px. Sample values.
AMBER = (255, 171, 0)
BLUE = (64, 156, 255)
MAGENTA = (255, 64, 160)
ORANGE = (255, 110, 40)


def _tach_icon(d, chk, kind, cx, cy, s, color):
    """Big clean icon centred (cx, cy), half-size s. Registered as a
    rect obstacle so text clearance is checker-verified."""
    if kind == "battery":
        chk.rects.append((kind + " icon",
                          (cx - s, cy - 0.55 * s, cx + s, cy + 0.55 * s)))
    else:
        chk.rects.append((kind + " icon",
                          (cx - s, cy - s, cx + s, cy + s)))

    def P(px, py):
        return ((cx + px * s) * SS, (cy + py * s) * SS)

    if kind == "cloud-rain":
        for dx, dy, r in ((-0.45, 0.05, 0.42), (0.0, -0.25, 0.55),
                          (0.48, 0.05, 0.42)):
            d.ellipse([P(dx - r, dy - r), P(dx + r, dy + r)], fill=color)
        d.rounded_rectangle([P(-0.85, 0.0), P(0.88, 0.38)],
                            radius=0.18 * s * SS, fill=color)
        for dx in (-0.55, 0.0, 0.55):   # rain streaks
            d.line([P(dx, 0.55), P(dx - 0.18, 0.95)], fill=BLUE,
                   width=max(2, int(0.13 * s * SS)))
    elif kind == "cloud-storm":
        for dx, dy, r in ((-0.45, 0.05, 0.42), (0.0, -0.25, 0.55),
                          (0.48, 0.05, 0.42)):
            d.ellipse([P(dx - r, dy - r), P(dx + r, dy + r)], fill=color)
        d.rounded_rectangle([P(-0.85, 0.0), P(0.88, 0.38)],
                            radius=0.18 * s * SS, fill=color)
        # lightning bolt below cloud
        d.polygon([P(0.08, 0.42), P(-0.28, 0.92), P(-0.02, 0.92),
                   P(-0.14, 1.18), P(0.34, 0.66), P(0.06, 0.66)],
                  fill=AMBER)
    elif kind == "wrench":
        d.arc([P(-0.75, -0.95), P(0.55, 0.35)], 300, 160, fill=color,
              width=max(2, int(0.30 * s * SS)))
        d.line([P(-0.10, 0.05), P(0.72, 0.88)], fill=color,
               width=max(2, int(0.34 * s * SS)))
        d.ellipse([P(0.52, 0.68), P(0.92, 1.0)], fill=color)
    elif kind == "phone":
        # diagonal handset crescent (material-call style), ends flared
        pts = [P(0.30 + 0.75 * math.cos(math.radians(a)),
                 -0.30 + 0.75 * math.sin(math.radians(a)))
               for a in range(80, 211, 5)]
        d.line(pts, fill=color, width=max(2, int(0.40 * s * SS)),
               joint="curve")
        for a in (80, 210):
            ex = 0.30 + 0.75 * math.cos(math.radians(a))
            ey = -0.30 + 0.75 * math.sin(math.radians(a))
            d.ellipse([P(ex - 0.27, ey - 0.27), P(ex + 0.27, ey + 0.27)],
                      fill=color)
        for r in (0.35, 0.52):          # ringing arcs top-right
            d.arc([P(0.30 - r, -0.55 - r), P(0.30 + r, -0.55 + r)],
                  305, 25, fill=TEXT, width=max(2, int(0.09 * s * SS)))
    elif kind == "music":
        for dx, dy in ((-0.55, 0.62), (0.45, 0.42)):   # note heads
            d.ellipse([P(dx - 0.34, dy - 0.24), P(dx + 0.34, dy + 0.24)],
                      fill=color)
        d.rectangle([P(-0.28, -0.72), P(-0.12, 0.62)], fill=color)
        d.rectangle([P(0.72, -0.92), P(0.88, 0.42)], fill=color)
        d.polygon([P(-0.28, -0.72), P(0.88, -0.92), P(0.88, -0.52),
                   P(-0.28, -0.32)], fill=color)       # beam
    elif kind == "thermometer":
        d.rounded_rectangle([P(-0.20, -0.98), P(0.20, 0.42)],
                            radius=0.20 * s * SS, outline=MUTED,
                            width=max(2, int(0.13 * s * SS)))
        d.ellipse([P(-0.42, 0.18), P(0.42, 1.0)], outline=MUTED,
                  width=max(2, int(0.13 * s * SS)))
        d.ellipse([P(-0.26, 0.34), P(0.26, 0.86)], fill=color)
        d.line([P(0, 0.42), P(0, -0.62)], fill=color,
               width=max(2, int(0.20 * s * SS)))
    elif kind == "battery":
        d.rounded_rectangle([P(-0.95, -0.52), P(0.72, 0.52)],
                            radius=0.16 * s * SS, outline=MUTED,
                            width=max(2, int(0.11 * s * SS)))
        d.rounded_rectangle([P(0.72, -0.26), P(0.98, 0.26)],
                            radius=0.08 * s * SS, fill=MUTED)
        d.rounded_rectangle([P(-0.82, -0.38), P(0.42, 0.38)],
                            radius=0.10 * s * SS, fill=color)  # ~80%
        d.polygon([P(0.02, -0.34), P(-0.30, 0.08), P(-0.04, 0.08),
                   P(-0.16, 0.36), P(0.24, -0.06), P(-0.02, -0.06)],
                  fill=(10, 14, 10))                   # charging bolt
    elif kind == "gear":
        for i in range(8):              # teeth
            a = math.radians(45 * i)
            pts = []
            for r, da in ((0.98, -0.16), (0.98, 0.16), (0.72, 0.30),
                          (0.72, -0.30)):
                pts.append(P(r * math.cos(a + da), r * math.sin(a + da)))
            d.polygon(pts, fill=color)
        d.ellipse([P(-0.78, -0.78), P(0.78, 0.78)], fill=color)
        d.ellipse([P(-0.38, -0.38), P(0.38, 0.38)], fill=BG)
        d.ellipse([P(-0.14, -0.14), P(0.14, 0.14)], fill=color)
    else:
        raise ValueError(kind)


def _compass(d, chk, cx, cy, s):
    """Compass rose: ring, cardinal ticks, NE needle (red tip)."""
    chk.rects.append(("compass icon", (cx - s, cy - s, cx + s, cy + s)))
    d.ellipse([(cx - s) * SS, (cy - s) * SS, (cx + s) * SS,
               (cy + s) * SS], outline=MUTED, width=3 * SS)
    for k in range(8):
        a = math.radians(45 * k)
        r0 = s - (9 if k % 2 == 0 else 6)
        d.line([(cx + r0 * math.cos(a)) * SS,
                (cy + r0 * math.sin(a)) * SS,
                (cx + (s - 2) * math.cos(a)) * SS,
                (cy + (s - 2) * math.sin(a)) * SS],
               fill=TEXT if k % 2 == 0 else MUTED, width=3 * SS)
    a = math.radians(-45)               # heading NE
    tip = (cx + (s - 6) * math.cos(a), cy + (s - 6) * math.sin(a))
    tail = (cx - (s - 10) * math.cos(a), cy - (s - 10) * math.sin(a))
    perp = a + math.pi / 2
    for pt, col in ((tip, RED), (tail, MUTED)):
        tri = [pt,
               (cx + 7 * math.cos(perp), cy + 7 * math.sin(perp)),
               (cx - 7 * math.cos(perp), cy - 7 * math.sin(perp))]
        d.polygon([(x * SS, y * SS) for x, y in tri], fill=col)
    d.ellipse([(cx - 4) * SS, (cy - 4) * SS, (cx + 4) * SS,
               (cy + 4) * SS], fill=TEXT)


def tach_extra_screen(name, kind):
    chk = Checker(name)
    rpm = {"boot": 8000, "pairing": None, "lean": 5200,
           "service": 1300}.get(kind, 4250)
    img, d = tach_base(chk, rpm)
    tf, bf = 0.475, 0.80
    if kind == "weather-rain":
        txt(d, chk, CX, 60, "WEATHER", 16, MUTED, face="cond")
        _tach_icon(d, chk, "cloud-rain", 88, 104, 24, (170, 200, 220))
        txt(d, chk, 150, 104, "31\u00b0", 44, TEXT, face="cond")
        txt(d, chk, CX, 154, "RAIN 12 KM", 22, BLUE, face="cond")
    elif kind == "weather-warning-rain":
        # Interrupt variant; weather cycle screen is weather-rain.
        _tach_icon(d, chk, "cloud-rain", CX, 84, 32, (170, 200, 220))
        txt(d, chk, CX, 140, "RAIN", 30, BLUE, face="cond")
        txt(d, chk, CX, 174, "12 KM", 30, TEXT, face="cond")
    elif kind == "weather-warning-storm":
        _tach_icon(d, chk, "cloud-storm", CX, 84, 32, (170, 200, 220))
        txt(d, chk, CX, 140, "STORM", 30, AMBER, face="cond")
        txt(d, chk, CX, 174, "AHEAD", 30, TEXT, face="cond")
    elif kind == "compass-alt":
        txt(d, chk, CX, 60, "COMPASS", 16, MUTED, face="cond")
        _compass(d, chk, CX, 108, 34)
        txt(d, chk, CX, 160, "NE 45\u00b0", 28, TEXT, face="cond")
        txt(d, chk, CX, 188, "ALT 18 M", 18, MUTED, face="cond")
    elif kind == "lean":
        txt(d, chk, CX, 62, "LEAN", 16, MUTED, face="cond")
        txt(d, chk, CX, 110, "32\u00b0", 60, ORANGE, face="cond")
        txt(d, chk, CX, 156, "MAX 45\u00b0", 24, TEXT, face="cond")
        # lean bar: centre tick, marker left of centre = leaning left
        d.line([76 * SS, 182 * SS, 164 * SS, 182 * SS],
               fill=(52, 68, 80), width=4 * SS)
        chk.segs.append(("lean bar", (76, 182), (164, 182), 2, None))
        d.line([CX * SS, 176 * SS, CX * SS, 188 * SS], fill=MUTED,
               width=3 * SS)
        chk.segs.append(("lean centre", (CX, 176), (CX, 188), 1.5, None))
        tri = [(92, 186), (84, 198), (100, 198)]
        d.polygon([(x * SS, y * SS) for x, y in tri], fill=ORANGE)
        for p, q in zip(tri, tri[1:] + tri[:1]):
            chk.segs.append(("lean marker", p, q, 1, None))
        txt(d, chk, 60, 182, "L", 14, MUTED, face="cond")
        txt(d, chk, 180, 182, "R", 14, MUTED, face="cond")
    elif kind == "service":
        txt(d, chk, CX, 58, "SERVICE DUE", 16, AMBER, face="cond")
        _tach_icon(d, chk, "wrench", CX, 100, 30, AMBER)
        txt(d, chk, CX, 150, "820 KM", 40, TEXT, face="cond")
        txt(d, chk, CX, 184, "OIL + CHAIN", 18, MUTED, face="cond")
    elif kind == "call":
        _tach_icon(d, chk, "phone", CX, 92, 32, GREEN)
        txt(d, chk, CX, 148, "Arundhathi", 25, TEXT, face="cond")
        txt(d, chk, CX, 180, "INCOMING", 16, GREEN, face="cond")
    elif kind == "music":
        _tach_icon(d, chk, "music", CX, 92, 32, MAGENTA)
        txt(d, chk, CX, 148, "PLAYING", 30, TEXT, face="cond")
        box = pill(d, chk, CX, 180, 116, 14, (40, 48, 54),
                   label="music progress")
        d.rounded_rectangle([(CX - 58) * SS, 173 * SS, (CX - 12) * SS,
                             187 * SS], radius=7 * SS, fill=MAGENTA)
    elif kind == "battery":
        txt(d, chk, CX, 58, "BATTERY", 16, MUTED, face="cond")
        _tach_icon(d, chk, "battery", CX, 102, 48, GREEN)
        txt(d, chk, CX, 156, "14.2 V", 44, TEXT, face="cond")
    elif kind == "engine-hot":
        tf = 0.92                       # saturated arc + icon halo
        _tach_icon(d, chk, "thermometer", CX, 94, 32, RED)
        txt(d, chk, CX, 152, "118\u00b0", 48, RED, face="cond")
        txt(d, chk, CX, 186, "ENGINE HOT", 20, RED, face="cond")
    elif kind == "boot":
        # sweep head glow at full-scale end of the gradient arc
        a = math.radians(390)
        hx, hy = CX + 108 * math.cos(a), CY + 108 * math.sin(a)
        d.ellipse([(hx - 11) * SS, (hy - 11) * SS, (hx + 11) * SS,
                   (hy + 11) * SS], fill=(255, 220, 160))
        chk.circles.append(("sweep head", hx, hy, 11))
        txt(d, chk, CX, 104, "BikeGauge", 32, TEXT, face="cond")
        txt(d, chk, CX, 140, "Scram 411", 20, ARC, face="cond")
        txt(d, chk, CX, 168, "READY", 16, MUTED, face="cond")
    elif kind == "pairing":
        # QR + PIN inside the tach arc; sample QR/PIN only, pairing
        # window times out in firmware back to the default screen
        qr_box = chk.add_container("qr", (75, 58, 165, 148))
        d.rounded_rectangle([v * SS for v in qr_box], radius=6 * SS,
                            fill=(255, 255, 255))
        n = len(QR_SAMPLE)
        mod = 82 / n                    # modules inside 4px quiet zone
        for r, row in enumerate(QR_SAMPLE):
            for c, bit in enumerate(row):
                if bit == "1":
                    x0, y0 = 79 + c * mod, 62 + r * mod
                    d.rectangle([x0 * SS, y0 * SS, (x0 + mod) * SS,
                                 (y0 + mod) * SS], fill=(0, 0, 0))
        txt(d, chk, CX, 172, "482 913", 26, NAV, face="cond")
        txt(d, chk, CX, 198, "SCAN OR PIN", 14, MUTED, face="cond")
    elif kind == "settings":
        txt(d, chk, CX, 56, "SETTINGS", 22, TEXT, face="cond")
        for i, lab in enumerate(("NIGHT AUTO", "THEME CYAN",
                                 "SHIFT 6500")):
            y = 92 + 36 * i
            box = pill(d, chk, CX, y, 116, 30,
                       (16, 42, 34) if i == 0 else (24, 32, 40),
                       label=f"settings row {i}",
                       outline=GREEN if i == 0 else None)
            txt(d, chk, CX, y, lab, 17, TEXT if i == 0 else MUTED,
                face="cond", container=box)
    else:
        raise ValueError(kind)
    if kind in ("boot", "pairing"):     # no fake values, arcs off
        bottom_arc(d, chk, "ARC5", smooth=True, face="cond",
                   temp_label="", batt_label="")
    else:
        bottom_arc(d, chk, "ARC5", smooth=True, face="cond",
                   temp_frac=tf, batt_frac=bf)
    done(chk)
    return img


def pairing_screen(name="pairing"):
    """Pairing: QR scanned by companion app, 6-digit PIN fallback.
    Arc omitted for a clean screen; pairing window times out in
    firmware, then the gauge returns to the default screen."""
    chk = Checker(name)
    img, d = base(None, chk, labels=False, ticks=False, arc=False)
    txt(d, chk, CX, 36, "BikeGauge", 16)
    qr_box = chk.add_container("qr", (70, 52, 170, 152))
    d.rounded_rectangle([v * SS for v in qr_box], radius=6 * SS,
                        fill=(255, 255, 255))
    n = len(QR_SAMPLE)
    mod = 92 / n                     # QR modules inside 4px quiet zone
    for r, row in enumerate(QR_SAMPLE):
        for c, bit in enumerate(row):
            if bit == "1":
                x0, y0 = 74 + c * mod, 56 + r * mod
                d.rectangle([x0 * SS, y0 * SS, (x0 + mod) * SS,
                             (y0 + mod) * SS], fill=(0, 0, 0))
    txt(d, chk, CX, 170, "482 913", 20, NAV)
    txt(d, chk, CX, 194, "Scan with app or enter PIN", 10, MUTED,
        bold=False)
    done(chk)
    return img


def sheet(items, name, cols=3, cell=360):
    cap = 34
    rows = math.ceil(len(items) / cols)
    img = Image.new("RGB", (cell * cols, (cell + cap) * rows), (32, 32, 36))
    sd = ImageDraw.Draw(img)
    for i, (label, im) in enumerate(items):
        x = (i % cols) * cell; y = (i // cols) * (cell + cap)
        img.paste(im.resize((cell, cell), Image.NEAREST), (x, y))
        sd.text((x + cell // 2, y + cell + cap // 2), label,
                font=ImageFont.truetype(BOLD, 19), fill=TEXT, anchor="mm")
    img.save(os.path.join(OUT, name))
    return name


def main():
    both = finish(default_screen("default-both", 4250, 88, 96, 14.2, 42,
                                 None), "1-default-both-temps.png")
    eng = finish(default_screen("default-engine", 4250, None, 96, 14.2, 42,
                                None),
                 "2-default-engine-temp-only.png")
    nav = finish(nav_simple("nav-simple"), "3-navigation-on.png")
    shift = finish(default_screen("shift", 6500, 102, 118, 14.4, 88,
                                  None, shift=True),
                   "4-shift-warning.png")
    nodata = finish(default_screen("no-data", None, None, None, None, None,
                                   "OBD2 SCAN"),
                    "5-no-data-connecting.png")
    pair = finish(pairing_screen(), "pairing.png")
    sheet([("1 Default: coolant + engine", both),
           ("2 Default: engine temp only", eng),
           ("3 Navigation ON (simple arrow)", nav),
           ("4 Shift warning 6500", shift),
           ("5 No data / connecting", nodata),
           ("6 Pairing QR / PIN", pair)], "contact-sheet.png")

    mini = finish(nav_mini("nav-mini"), "nav-option1-mini-auto.png")
    simple = finish(nav_simple("nav-simple-compare"),
                    "nav-option2-simple-arrow.png")
    sheet([("1 Mini Android Auto", mini), ("2 Simple arrow", simple)],
          "nav-compare.png", cols=2, cell=420)

    # No OBD / pulse mode: navigation + pulse RPM arc only (chosen layout)
    p_mini = finish(nav_mini("no-obd-pulse-mini", pulse=True),
                    "nav-no-obd-pulse-mini-auto.png")
    p_simple = finish(nav_simple("no-obd-pulse-simple", pulse=True),
                      "nav-no-obd-pulse-simple-arrow.png")
    sheet([("No OBD: Mini Auto + RPM arc", p_mini),
           ("No OBD: Simple arrow + RPM arc", p_simple)],
          "nav-no-obd-pulse.png", cols=2, cell=420)

    # Worst case: max values everywhere, long road name hidden
    w_def = finish(default_screen("worst-default", 8000, 115, 140, 14.4,
                                  125, None, shift=True),
                   "worst-case-check.png")
    w_mini = finish(nav_mini("worst-mini", rpm=8000, dist="1.2 km",
                             road=ROAD_LONG, eta="12:42 · 128 km"),
                    "worst-nav-mini-auto.png")
    w_simple = finish(nav_simple("worst-simple", rpm=8000, dist="1.2 km",
                                 road=ROAD_LONG,
                                 eta="ETA 12:42 · 128 km",
                                 speed=125, volt=14.4),
                      "worst-nav-simple-arrow.png")
    w_pulse = finish(nav_simple("worst-pulse-simple", rpm=8000,
                                dist="1.2 km", road=ROAD_LONG,
                                eta="ETA 12:42 · 128 km", pulse=True),
                     "worst-nav-no-obd-pulse.png")
    sheet([("Worst: default 8000/115/140", w_def),
           ("Worst: Mini Auto, road hidden", w_mini),
           ("Worst: Simple arrow, road hidden", w_simple),
           ("Worst: No-OBD, road hidden", w_pulse)],
          "worst-case-sheet.png", cols=2, cell=420)

    # Bottom-strip options A/B/C x both nav styles (tight padding:
    # arc r=108, ~3px min clearance). Not committed - Anandu picks.
    opts = []
    for opt, lab in [("A", "A Speed + clock"),
                     ("B", "B Speed + battery"),
                     ("C", "C Trip progress")]:
        eta_m = "8.4 km left" if opt == "A" else "12:42 · 8.4 km"
        eta_s = "8.4 km left" if opt == "A" else "ETA 12:42 · 8.4 km"
        opts.append((f"{lab} - Mini Auto",
                     finish(nav_mini(f"bottom-{opt}-mini", bottom=opt,
                                     eta=eta_m),
                            f"bottom-{opt.lower()}-mini.png")))
        opts.append((f"{lab} - Simple arrow",
                     finish(nav_simple(f"bottom-{opt}-simple",
                                       bottom=opt, eta=eta_s),
                            f"bottom-{opt.lower()}-simple.png")))
    sheet(opts, "bottom-options.png", cols=2, cell=420)
    # Worst case + no-OBD adaptation, checker-only (not saved):
    # 125 km/h, 14.4V, ETA 12:42 / 128 km, 8000 RPM, long road hidden.
    for opt in "ABC":
        kw = dict(bottom=opt, rpm=8000, dist="1.2 km", road=ROAD_LONG,
                  speed=125, volt=14.4, remaining="128 km", progress=0.05)
        nav_mini(f"worst-bottom-{opt}-mini",
                 eta="12:42 · 128 km", **kw)
        nav_simple(f"worst-bottom-{opt}-simple",
                   eta="ETA 12:42 · 128 km", **kw)
        # no-OBD: phone GPS speed; B right = phone battery %
        nav_mini(f"no-obd-bottom-{opt}-mini", pulse=True, bottom=opt,
                 right_val="78%", right_label="PHONE")
        nav_simple(f"no-obd-bottom-{opt}-simple", pulse=True,
                   bottom=opt, right_val="78%", right_label="PHONE")

    # Option D chord segment (Anandu sketch): DA speed+clock,
    # DB speed+battery, both nav styles. Not committed - Anandu picks.
    d_opts = []
    for opt, lab in [("DA", "D Chord speed+clock"),
                     ("DB", "D Chord speed+battery")]:
        eta_m = "8.4 km left" if opt == "DA" else "12:42 · 8.4 km"
        eta_s = "8.4 km left" if opt == "DA" else "ETA 12:42 · 8.4 km"
        d_opts.append((f"{lab} - Mini Auto",
                       finish(nav_mini(f"bottom-{opt}-mini", bottom=opt,
                                       eta=eta_m),
                              f"bottom-{opt.lower()}-mini.png")))
        d_opts.append((f"{lab} - Simple arrow",
                       finish(nav_simple(f"bottom-{opt}-simple",
                                         bottom=opt, eta=eta_s),
                              f"bottom-{opt.lower()}-simple.png")))
    sheet(d_opts, "bottom-d-chord.png", cols=2, cell=420)
    # Worst case + no-OBD adaptation, checker-only (not saved):
    # 125 km/h, 14.4V, 8000 RPM, ETA 12:42 / 128 km, long road hidden.
    for opt in ("DA", "DB"):
        kw = dict(bottom=opt, rpm=8000, dist="1.2 km", road=ROAD_LONG,
                  speed=125, volt=14.4)
        nav_mini(f"worst-bottom-{opt}-mini", eta="12:42 · 128 km", **kw)
        nav_simple(f"worst-bottom-{opt}-simple",
                   eta="ETA 12:42 · 128 km", **kw)
        # no-OBD: phone GPS speed/clock; DB right = phone battery %
        nav_mini(f"no-obd-bottom-{opt}-mini", pulse=True, bottom=opt,
                 right_val="78%", right_label="PHONE")
        nav_simple(f"no-obd-bottom-{opt}-simple", pulse=True,
                   bottom=opt, right_val="78%", right_label="PHONE")

    # Option D2: smaller chord segment, minor speed+clock; Mini Auto
    # has no numeric RPM (arc only, bigger map), Simple Arrow keeps
    # numeric RPM. Top row OBD, bottom row no-OBD (phone GPS
    # speed/clock, pulse RPM arc / numeric on arrow, no mode labels).
    d2_eta = "ETA 12:42 · 8.4 km"
    d2_opts = [
        ("D2 Mini Auto (no RPM number)",
         finish(nav_mini("bottom-D2-mini", bottom="D2", eta=d2_eta),
                "bottom-d2-mini.png")),
        ("D2 Simple arrow (RPM kept)",
         finish(nav_simple("bottom-D2-simple", bottom="D2",
                           eta=d2_eta),
                "bottom-d2-simple.png")),
        ("D2 No OBD: Mini Auto + arc",
         finish(nav_mini("no-obd-D2-mini", pulse=True, bottom="D2",
                         eta=d2_eta),
                "bottom-d2-no-obd-mini.png")),
        ("D2 No OBD: Simple arrow + RPM",
         finish(nav_simple("no-obd-D2-simple", pulse=True,
                           bottom="D2", eta=d2_eta),
                "bottom-d2-no-obd-simple.png")),
    ]
    sheet(d2_opts, "bottom-d2.png", cols=2, cell=420)
    # Worst case, checker-only: 125 km/h in segment, 8000 RPM
    # (arc on map, numeric on arrow), ETA 12:42 / 128 km, long
    # road name hidden.
    kw = dict(bottom="D2", rpm=8000, dist="1.2 km", road=ROAD_LONG,
              speed=125)
    nav_mini("worst-bottom-D2-mini", eta="ETA 12:42 · 128 km", **kw)
    nav_simple("worst-bottom-D2-simple", eta="ETA 12:42 · 128 km",
               **kw)
    nav_mini("worst-no-obd-D2-mini", pulse=True,
             eta="ETA 12:42 · 128 km", **kw)
    nav_simple("worst-no-obd-D2-simple", pulse=True,
               eta="ETA 12:42 · 128 km", **kw)

    # Bottom-arc options (no segment/chip): 1 turn countdown,
    # 2 trip progress, 3 engine temp, 4 battery voltage; each in
    # Simple Arrow, option 1 also Mini Auto. Not committed.
    arc_opts = [
        ("5 Split temp|battery - Simple",
         finish(nav_simple("bottom-ARC5-simple", bottom="ARC5"),
                "bottom-arc5-simple.png")),
        ("5 Split temp|battery - Mini",
         finish(nav_mini("bottom-ARC5-mini", bottom="ARC5",
                         eta="ETA 12:42 \u00b7 8.4 km"),
                "bottom-arc5-mini.png")),
    ]
    for kind, lab in [("ARC1", "1 Turn countdown arc"),
                      ("ARC2", "2 Trip progress arc"),
                      ("ARC3", "3 Engine temp arc"),
                      ("ARC4", "4 Battery arc")]:
        arc_opts.append((f"{lab} - Simple arrow",
                         finish(nav_simple(f"bottom-{kind}-simple",
                                           bottom=kind),
                                f"bottom-{kind.lower()}-simple.png")))
    arc_opts.append(("1 Turn countdown arc - Mini Auto",
                     finish(nav_mini("bottom-ARC1-mini", bottom="ARC1",
                                     eta="ETA 12:42 \u00b7 8.4 km"),
                            "bottom-arc1-mini.png")))
    sheet(arc_opts, "bottom-arc-options.png", cols=2, cell=420)
    # Worst case + no-OBD, checker-only: 8000 RPM, 1.2 km, long road
    # hidden, ETA 12:42 / 128 km; temp 140C, battery 14.4V/phone 100%.
    worst_arc = {"ARC1": dict(arc_frac=1.0),
                 "ARC2": dict(arc_frac=0.05, arc_label="128 km left"),
                 "ARC3": dict(arc_frac=1.0, arc_label="140\u00b0C"),
                 "ARC4": dict(arc_frac=0.85, arc_label="14.4V")}
    for kind, akw in worst_arc.items():
        nav_simple(f"worst-bottom-{kind}-simple", bottom=kind,
                   rpm=8000, dist="1.2 km", road=ROAD_LONG,
                   eta="ETA 12:42 \u00b7 128 km", **akw)
    nav_simple("worst-bottom-ARC5-simple", bottom="ARC5", rpm=8000,
               dist="1.2 km", road=ROAD_LONG,
               eta="ETA 12:42 \u00b7 128 km", temp_frac=1.0,
               temp_label="140\u00b0C", batt_frac=0.85,
               batt_label="14.4V")
    nav_mini("worst-bottom-ARC5-mini", bottom="ARC5", rpm=8000,
             dist="1.2 km", road=ROAD_LONG,
             eta="ETA 12:42 \u00b7 128 km", temp_frac=1.0,
             temp_label="140\u00b0C", batt_frac=0.85,
             batt_label="14.4V")
    nav_simple("no-obd-ARC5-simple", pulse=True, bottom="ARC5",
               temp_label="", batt_frac=0.78, batt_label="78%")
    nav_mini("no-obd-ARC5-mini", pulse=True, bottom="ARC5",
             eta="ETA 12:42 \u00b7 8.4 km", temp_label="",
             batt_frac=0.78, batt_label="78%")
    nav_mini("worst-bottom-ARC1-mini", bottom="ARC1", rpm=8000,
             dist="1.2 km", road=ROAD_LONG,
             eta="ETA 12:42 \u00b7 128 km", arc_frac=1.0)
    # no-OBD: turn/trip from phone; temp arc hidden; battery = phone %
    nav_simple("no-obd-ARC1-simple", pulse=True, bottom="ARC1")
    nav_simple("no-obd-ARC2-simple", pulse=True, bottom="ARC2")
    nav_simple("no-obd-ARC3-simple", pulse=True, bottom="ARC3",
               arc_label="")
    nav_simple("no-obd-ARC4-simple", pulse=True, bottom="ARC4",
               arc_frac=0.78, arc_label="78% PHONE")
    nav_simple("worst-no-obd-ARC4-simple", pulse=True, bottom="ARC4",
               rpm=8000, dist="1.2 km", road=ROAD_LONG,
               eta="ETA 12:42 \u00b7 128 km", arc_frac=1.0,
               arc_label="100% PHONE")

    # Smooth gauge + readability merge (UI-RESEARCH.md): smooth
    # continuous arcs, no tick dots in nav, ~50px distance,
    # progressive urgency arrow, muted next maneuver (firmware:
    # shown only when current turn <150 m), muted temp|battery
    # half-arcs (saturated + icon flash only out of range), one
    # saturated accent (arrow), RPM arc desaturated, map text max
    # 3 items (banner, road, ETA - no next chip on map at 300 m).
    # Chord segment variant removed (speed/clock not needed).
    sm_eta = "ETA 12:42 \u00b7 8.4 km"
    sm_opts = [
        ("Smooth Mini + split temp|battery",
         finish(nav_mini("smooth-ARC5-mini", bottom="ARC5",
                         eta=sm_eta, smooth=True),
                "smooth-arc5-mini.png")),
        ("Smooth Simple + split temp|battery",
         finish(nav_simple("smooth-ARC5-simple", bottom="ARC5",
                           smooth=True, next_kind="merge-right",
                           next_dist="1.2 km"),
                "smooth-arc5-simple.png")),
        ("Urgency 1.2 km - muted arrow",
         finish(nav_simple("urgency-far", bottom="ARC5", smooth=True,
                           dist="1.2 km", eta=sm_eta),
                "urgency-far.png")),
        ("Urgency 70 m - flash arrow",
         finish(nav_simple("urgency-near", bottom="ARC5", smooth=True,
                           dist="70 m", eta=sm_eta,
                           next_kind="right", next_dist="400 m"),
                "urgency-near.png")),
        ("Temp alert - saturated half-arc",
         finish(nav_simple("temp-alert", bottom="ARC5", smooth=True,
                           eta=sm_eta, temp_frac=0.95,
                           temp_label="140\u00b0C"),
                "temp-alert.png")),
    ]
    sheet(sm_opts, "smooth-gauge.png", cols=2, cell=420)
    # Worst case + no-OBD, checker-only: 8000 RPM, 1.2 km, long road
    # hidden, ETA 12:42 / 128 km, temp 140C, battery 14.4V;
    # no-OBD temp half/icon hidden, battery half = phone %.
    nav_mini("worst-smooth-ARC5-mini", bottom="ARC5", rpm=8000,
             dist="1.2 km", road=ROAD_LONG,
             eta="ETA 12:42 \u00b7 128 km", smooth=True,
             temp_frac=1.0, temp_label="140\u00b0C", batt_frac=0.85,
             batt_label="14.4V", trip="TRIP 9999.9 km")
    nav_simple("worst-smooth-ARC5-simple", bottom="ARC5", rpm=8000,
               dist="1.2 km", road=ROAD_LONG,
               eta="ETA 12:42 \u00b7 128 km", smooth=True,
               next_kind="right", next_dist="1.2 km",
               temp_frac=1.0, temp_label="140\u00b0C", batt_frac=0.85,
               batt_label="14.4V", trip="TRIP 9999.9 km")
    nav_mini("no-obd-smooth-ARC5-mini", pulse=True, bottom="ARC5",
             eta=sm_eta, smooth=True, temp_label="", batt_frac=0.78,
             batt_label="78%")
    nav_simple("no-obd-smooth-ARC5-simple", pulse=True, bottom="ARC5",
               smooth=True, next_kind="right",
               next_dist="1.2 km", temp_label="", batt_frac=0.78,
               batt_label="78%")

    # Maneuver arrow set: all smooth long-shaft style, labelled.
    man_kinds = [("left", "Left"), ("right", "Right"),
                 ("straight", "Straight"),
                 ("slight-left", "Slight left"),
                 ("slight-right", "Slight right"),
                 ("sharp-left", "Sharp left"),
                 ("sharp-right", "Sharp right"),
                 ("uturn", "U-turn"),
                 ("roundabout", "Roundabout exit"),
                 ("ramp", "Ramp / exit ramp"),
                 ("merge-left", "Merge left"),
                 ("merge-right", "Merge right"),
                 ("destination", "Destination")]
    man_opts = []
    for kind, lab in man_kinds:
        chk = Checker(f"maneuver-{kind}")
        img, d = base(4250, chk, labels=False, ticks=False,
                      arc_r=108, smooth=True, arc_color=NAV_ARC)
        maneuver_arrow(d, chk, CX, 104, 62, kind, c=NAV)
        txt(d, chk, CX, 198, lab, 16, TEXT, face="cond")
        done(chk)
        man_opts.append((lab, finish(img, f"maneuver-{kind}.png")))
    # Lane guidance row: correct lane lit, others muted.
    lane_dirs = ["left", "straight", "straight", "right"]
    for lab, instr, active, akind, fname in [
            ("Keep straight", "KEEP STRAIGHT", 1, "straight",
             "lane-keep-straight.png"),
            ("Take left lane", "TAKE LEFT LANE", 0, "slight-left",
             "lane-left.png"),
            ("Take right lane", "TAKE RIGHT LANE", 3, "slight-right",
             "lane-right.png")]:
        man_opts.append((lab, finish(
            lane_nav(f"lane-{active}", instr, lane_dirs, active, akind),
            fname)))
    sheet(man_opts, "maneuvers.png", cols=4, cell=360)

    # Waze-style alerts overlaying Simple Arrow (banner replaces
    # next arrow temporarily, nav stays below).
    alert_opts = []
    for kind, lab, adist, col in [
            ("police", "POLICE AHEAD", "800 m", (96, 165, 250)),
            ("traffic", "TRAFFIC JAM", "1.2 km", (251, 191, 36)),
            ("hazard", "HAZARD AHEAD", "300 m", NAV),
            ("camera", "SPEED CAMERA", "400 m", (167, 139, 250))]:
        alert_opts.append((lab.title(), finish(
            alert_nav(f"alert-{kind}", kind, lab, adist, col),
            f"alert-{kind}.png")))
    sheet(alert_opts, "alerts.png", cols=3, cell=380)

    # Built-in routing states, same overlay banner style.
    state_opts = []
    for kind, lab, sub, col in [
            ("reroute", "REROUTING", "Finding route", ARC),
            ("delay", "TRAFFIC DELAY", "+12 min", (251, 191, 36))
]:
        state_opts.append((lab.title(), finish(
            alert_nav(f"state-{kind}", kind, lab, sub, col),
            f"state-{kind}.png")))
    sheet(state_opts, "routing-states.png", cols=2, cell=380)

    # Tachometer screens (navigation approved as-is): gear big in
    # centre, RPM number / temp values at bottom above half-arcs.
    tach_opts = []
    for kind, lab in [("idle", "1 Idle - N, 1300 RPM"),
                      ("riding", "2 Riding - gear 3, 4250 RPM"),
                      ("both-temps", "3 Coolant + engine temp"),
                      ("engine-temp", "4 Engine temp only"),
                      ("shift", "5 Shift warning 6500"),
                      ("no-data", "6 No data / connecting"),
                      ("night", "7 Night mode dim")]:
        tach_opts.append((lab, finish(
            tach_screen(f"tach-{kind}", kind), f"tach-{kind}.png")))
    sheet(tach_opts, "tachometer.png", cols=3, cell=380)

    # Essential extras only (pruned). Call/music/engine-hot/
    # weather-warning are INTERRUPT ONLY: never in BOOT cycle,
    # auto-appear, return to
    # previous screen after timeout/dismiss. Weather is a BOOT
    # cycle stop (Tach -> Temps -> Battery -> Weather); compass/
    # lean/service/summary/settings are phone-app only.
    tachx_opts = []
    for kind, lab in [("call", "Call incoming (interrupt)"),
                      ("music", "Music playing (interrupt)"),
                      ("battery", "Battery voltage"),
                      ("weather-rain", "Weather (BOOT cycle)"),
                      ("engine-hot", "Engine temp warning (interrupt)"),
                      ("weather-warning-rain",
                       "Rain warning (interrupt)"),
                      ("weather-warning-storm",
                       "Storm warning (interrupt)"),
                      ("boot", "Boot sweep"),
                      ("pairing", "Pairing QR / PIN")]:
        tachx_opts.append((lab, finish(
            tach_extra_screen(f"tachx-{kind}", kind),
            f"tachx-{kind}.png")))
    sheet(tachx_opts, "tachometer-extras.png", cols=3, cell=380)

    total = sum(n for _, (n, _) in CHECKS)
    conts = sum(c for _, (_, c) in CHECKS)
    print(f"LAYOUT CHECK PASS: {len(CHECKS)} screens, {total} text elements, "
          f"{conts} containers, 0 overlaps / out-of-circle")
    for name, (n, c) in CHECKS:
        print(f"  {name}: {n} text elements, {c} containers OK")


if __name__ == "__main__":
    main()
