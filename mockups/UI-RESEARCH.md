# Bike RPM Gauge — UI inspiration & glanceability research

Date: 2027-01-01. Display: GC9A01 240×240 round, read in short glances while riding.
Current design: smooth RPM arc, Tripper-minimal arrow, next maneuver, temp|battery
bottom half-arcs with side icons, minimum 14px text, distances only.

## What similar products do

### Royal Enfield Tripper (closest match)
- Round colour TFT, phone does routing, pod only renders: primary turn, secondary
  (next) turn, distance to turn, remaining distance or ETA. Nothing else.
- Arrow progression: orange solid when turn >500 m, red solid nearer, then
  progressive fill (1–4 bars), flashing at the turning point — the arrow itself
  encodes urgency, readable in peripheral vision without reading numbers.
- Secondary arrow only appears when the primary maneuver is within ~100 m,
  so the screen stays empty most of the time.
- Day/night is manual via app, deliberately not auto, to avoid jarring swaps
  mid-corner at dusk. Clock fallback when nav data stops.
- Sources: https://manuals.plus/m/ec856f4ff9ae16c2d14f133288f16c1b9f02750fbf98d513dc449384ce374502
  https://zamm.in/manual/en/bullet_350/tripper-pod
  https://www.financialexpress.com/auto/bike-news/royal-enfield-tripper-a-trip-made-far-easier-heres-how-navigation-google-maps-meteor-350/2138537/
  https://www.zigwheels.com/news-features/news/royal-enfield-interceptor-650-continental-gt-650-to-get-navigation/40276/

### Beeline Moto / Moto II
- One huge arrow dominates; distance below it; next-turn shown as a single dot
  on the edge (direction only, no second arrow/text); journey progress as dashes
  at the top. Complex junctions add one symbol (roundabout exit number, fork,
  lane) under the arrow only when needed.
- Moto II: 1.45" 412×412 ultra-bright IPS, anti-glare + hydrophobic coating,
  turn-alert LED + spoken alerts, glove-friendly physical buttons, mini-map
  added but arrow mode kept.
- Lesson: direction can be a position/shape cue (dot on rim), not text.
- Sources: https://beeline.co/products/beeline-moto-ii?country=IT
  https://support.beeline.co/en/articles/9027664-on-screen-directions
  https://www.cycleworld.com/story/motorcycle-gear-and-products/beeline-navigation-review/
  https://newatlas.com/motorcycles/beeline-moto-2-motorcycle-navigation

### Garmin Zumo XT / Carpuride (big-screen end)
- Sunlight readability is mostly hardware: ~1000 nits, IPS contrast at angle,
  anti-glare surface, auto brightness with light sensor, sunshade, mount angle.
  A GC9A01 cannot match nits, so contrast and element size must compensate.
- Lane guidance / junction view and rider alerts (sharp curve, speed change,
  cameras) are overlays, not permanent clutter.
- Sources: https://www.cabelas.com/p/garmin-zumo-xt-55-motorcycle-navigator
  https://carpuride.com/blogs/news/carpuride-w702-pro-vs-other-wireless-carplay-motorcycle-displays-which-screen-stays-readable-in-direct-sunlight

### DMD2 / Drive Mode Dashboard
- Big glanceable cards, high-contrast dark/light themes with auto switching,
  full-screen, nothing scrolls, large tap targets, customisable cards that
  never break hierarchy. Navigation card = next turn + distance + road, then
  arrival + remaining.
- Sources: https://docs.dmdnavigation.com/otherapps/mini-launcher/
  https://docs.dmdnavigation.com/dmdnext/map/
  https://www.roadrunner.travel/a-motorcyclists-guide-to-the-galaxy/

### Kurviger
- Turn instruction top-left, remaining time/distance to via point and
  destination, optional extra info (speed limit, elevation, battery, clock,
  compass) individually show/hide, auto night mode at sunset, voice output.
- Lesson: every extra field is opt-in; default set is small.
- Sources: https://docs.kurviger.com/_export/xhtml/navigation
  https://docs.kurviger.com/general/definitions

### ESP32 / DIY projects
- bikenavi_esp32: ESP32-C3 + GC9A01 HUD, phone bridge app parses nav apps,
  turn icon + distance + street, next-maneuver preview icon, dynamic distance
  countdown from speed even when app sends nothing.
  http://github.com:443/scriptwriter13/bikenavi_esp32
- LazydaysCr/rpm-gauge: GC9A01 needle dial 0–9000 + 4-digit readout (LVGL).
  https://github.com/LazydaysCr/rpm-gauge
- Hackaday motorcycle dashboard: Google Maps prompts over BLE via
  NotificationListenerService to GC9A01; warns notification parsing is fragile.
  http://lb.lax.hackaday.io/project/206715/logs
- Isolated ESP32 tachometer: optocoupler ignition pulse, round TFT gauge.
  https://www.schematik.io/projects/isolated-esp32-motorcycle-tachometer-2tz2

### Glanceability principles (design case studies)
- Primary info readable in <0.5 s; hierarchy over density; warnings at the
  edge (peripheral), centre for the one main value; RPM as ring pattern, not
  digits; bold high-x-height numerals, no thin strokes; red = danger only,
  amber = caution, green/blue = info; customisation must never break hierarchy.
  https://luishowin.github.io/moto_digital_dash.html
- Peripheral vision detects motion/contrast, not text; foveal focus is narrow
  and brief; contrast >7:1 target.
  https://contra.com/p/oLlO7kN3-designing-for-motion-a-safer-motorcycle-cluster-experience
- Every element has one fixed home; only one alert takes over at a time;
  overlay time-sensitive items, cut rare/risky ones.
  https://manasvishejwalkarportfolio.framer.website/hmi-case-study

## Comparison with our mockup

Already right: smooth arc as pattern (no RPM digits), minimal arrow screen,
next maneuver, icons instead of labels, min text size, distances only,
customisable layout, night mode, alerts as overlays.

Weak points vs the field:
1. Distance number could be bigger — it is the #1 read after arrow direction.
2. Tick dots around arc add noise; Beeline/Tripper show no scale marks in nav.
3. Next arrow + "1.2 km" always on; Tripper shows secondary only <100 m.
4. No urgency encoding: arrow same colour at 2 km and 20 m.
5. Map screen: road name + ETA + remaining + next chip = 4 text items;
   glance research says >3 elements doubles glance time.
6. Cyan arc + yellow arrow + green half-arcs = 3 saturated colours competing;
   reserve saturation for the current instruction.
7. Temp/battery half-arcs always lit green; they should be muted until
   out of range (peripheral warning principle).

## Ranked improvements

1. **Progressive urgency**: arrow colour/fill by distance (>500 m white/orange,
   <500 m yellow, <100 m flashing/pulsing), like Tripper. Peripheral-readable.
2. **Bigger distance**: 44px → ~50px number, unit smaller; remaining km second.
3. **Remove tick dots** in nav screens (keep on default gauge screen only).
4. **Next maneuver only when close** (<150 m to current turn) or as rim dot;
   otherwise screen is arrow + distance + remaining only.
5. **Mute secondary arcs**: temp/battery grey-green dim, saturate + icon flash
   only when temp high / voltage low. Red only for danger/shift.
6. **One accent colour at a time** in nav: arrow is the saturated element;
   RPM arc desaturate slightly during nav, full colour on default screen.
7. **Map screen cut to 3 items**: banner arrow+distance, road name, ETA line.
   Next chip only when close (same rule as #4).
8. **Fixed homes**: arrow always left/centre, distance always right, remaining
   always below, warnings always edge — never move between screens.
9. **Auto brightness + day theme option**: light background option for noon sun
   (DMD2/Kurviger auto night; Tripper manual — offer both, default manual).
10. **Voice/LED-style alert**: phone spoken alerts + gauge ring flash for
    police/hazard, so eyes stay up (Beeline alert LED + speaker).
11. **Distance countdown smoothing** from speed between phone updates
    (bikenavi_esp32), so number never jumps/freezes.
12. **Compass mode** as a nav style option (Beeline): arrow to destination +
    distance, for exploring without route.

## Applied in readability variant

`smooth-gauge-readable.png`: bigger distance (50px), no tick dots, thicker
arc, muted half-arcs, next arrow smaller/muted, pure black background,
white distance text. Renderer files were being edited by parallel work, so
this is a separate variant sheet to merge, not a change to smooth-gauge.png.
