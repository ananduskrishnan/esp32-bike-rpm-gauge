#!/usr/bin/env python3
"""Fun extras mockups. Sample values only."""
import math, os
from PIL import Image, ImageDraw, ImageFont
import render_mockups as R
from render_mockups import (SS, W, CX, CY, BG, OFF, ARC, RED, TEXT, MUTED,
                            NAV, GREEN, Checker, txt, pill, smooth_arc,
                            base, arrow_left_smooth, finish, done, sheet,
                            bottom_arc, side_icons, CHECKS)

AMBER = (255, 171, 0); MAGENTA = (255, 64, 160); BLUE = (64, 156, 255)
ORANGE = (255, 110, 40)


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def grad_arc(d, chk, r, a0, a1, stops, width=12):
    n = max(8, int((a1 - a0) / 4))
    for i in range(n):
        t = i / (n - 1)
        seg = t * (len(stops) - 1)
        k = min(int(seg), len(stops) - 2)
        c = lerp(stops[k], stops[k + 1], seg - k)
        smooth_arc(d, chk, r, a0 + (a1 - a0) * i / n,
                   a0 + (a1 - a0) * (i + 1) / n + 0.6, c, width=width,
                   label="grad arc")


def icon(d, chk, kind, x, y, c, owner=None):
    chk.rects.append((kind + " icon", (x - 11, y - 11, x + 11, y + 11), owner))
    if kind == "phone":
        d.arc([(x - 9) * SS, (y - 9) * SS, (x + 9) * SS, (y + 9) * SS],
              20, 160, fill=c, width=4 * SS)
        for dx, dy in ((-8, 3), (8, 3)):
            d.ellipse([(x + dx - 3.5) * SS, (y + dy - 3.5) * SS,
                       (x + dx + 3.5) * SS, (y + dy + 3.5) * SS], fill=c)
        d.arc([(x - 13) * SS, (y - 13) * SS, (x + 13) * SS, (y + 13) * SS],
              35, 145, fill=c, width=2 * SS)
    elif kind == "music":
        d.ellipse([(x - 9) * SS, (y + 2) * SS, (x - 1) * SS, (y + 10) * SS],
                  fill=c)
        d.rectangle([(x - 2) * SS, (y - 10) * SS, x * SS, (y + 7) * SS],
                    fill=c)
        d.polygon([(x * SS, (y - 10) * SS), ((x + 9) * SS, (y - 7) * SS),
                   ((x + 9) * SS, (y - 1) * SS), (x * SS, (y - 4) * SS)],
                  fill=c)
    elif kind == "cloud":
        for dx, dy, r in ((-6, 2, 6), (0, -3, 8), (7, 2, 6)):
            d.ellipse([(x + dx - r) * SS, (y + dy - r) * SS,
                       (x + dx + r) * SS, (y + dy + r) * SS], fill=c)
        d.rectangle([(x - 11) * SS, y * SS, (x + 12) * SS, (y + 7) * SS],
                    fill=c)
        for dx in (-6, 0, 6):
            d.line([(x + dx) * SS, (y + 9) * SS, (x + dx - 2) * SS,
                    (y + 14) * SS], fill=BLUE, width=2 * SS)
    elif kind == "wrench":
        d.arc([(x - 8) * SS, (y - 11) * SS, (x + 6) * SS, (y + 3) * SS],
              300, 160, fill=c, width=4 * SS)
        d.line([(x - 1) * SS, (y + 1) * SS, (x + 8) * SS, (y + 11) * SS],
               fill=c, width=5 * SS)


def nav_core(d, chk, accent=NAV, dist="300 m"):
    d.ellipse([(112 - 27) * SS, (68 - 27) * SS, (112 + 27) * SS,
               (68 + 27) * SS], fill=(18, 24, 30))
    arrow_left_smooth(d, chk, 116, 62, 28, c=accent)
    txt(d, chk, CX, 114, dist, 32, accent)
    txt(d, chk, CX, 136, "Beach Road", 13)


def boot():
    chk = Checker("extras-boot")
    img, d = base(0, chk, labels=False, ticks=False, arc_r=108, smooth=True)
    grad_arc(d, chk, 108, 150, 345, [ARC, GREEN, NAV, ORANGE], width=13)
    # sweep head glow
    a = math.radians(345)
    hx, hy = CX + 108 * math.cos(a), CY + 108 * math.sin(a)
    d.ellipse([(hx - 11) * SS, (hy - 11) * SS, (hx + 11) * SS,
               (hy + 11) * SS], fill=(255, 220, 160))
    txt(d, chk, CX, 98, "MotoGauge", 27)
    txt(d, chk, CX, 128, "Scram 411", 17, ARC)
    txt(d, chk, CX, 158, "READY", 12, MUTED)
    for i, c in enumerate((ARC, GREEN, NAV)):
        d.ellipse([(CX - 16 + i * 16 - 3) * SS, 178 * SS,
                   (CX - 16 + i * 16 + 3) * SS, 184 * SS], fill=c)
    done(chk); return img


def shift():
    chk = Checker("extras-shift")
    img, d = base(0, chk, labels=True, ticks=True, arc_r=108,
                  round_ticks=True, smooth=True)
    end = 150 + 240 * 6800 / 8000
    smooth_arc(d, chk, 108, 150, end, (90, 10, 25), width=22,
               label="glow")
    grad_arc(d, chk, 108, 150, end, [ARC, GREEN, NAV, ORANGE, RED],
             width=13)
    txt(d, chk, CX, 92, "6800", 44, TEXT)
    txt(d, chk, CX, 124, "RPM", 14, MUTED)
    box = pill(d, chk, CX, 152, 104, 30, RED, label="shift pill")
    txt(d, chk, CX, 152, "SHIFT!", 18, TEXT, container=box)
    txt(d, chk, CX, 186, "98°C    14.2V", 13, MUTED)
    done(chk); return img


def gear():
    chk = Checker("extras-gear")
    img, d = base(4250, chk, labels=False, ticks=False, arc_r=108,
                  smooth=True)
    box = pill(d, chk, CX, 56, 104, 28, (0, 90, 70), label="nav pill")
    arrow_left_smooth(d, chk, 90, 55, 13, c=TEXT, owner=box,
                      bottom_y=0.95)
    txt(d, chk, 138, 56, "300 m", 15, TEXT, container=box)
    txt(d, chk, CX, 122, "3", 78, NAV)
    txt(d, chk, CX, 168, "GEAR", 13, MUTED)
    txt(d, chk, CX, 194, "4250 RPM · 42 km/h", 14)
    done(chk); return img


def theme_cell(accent, name):
    chk = Checker("extras-theme-" + name)
    img, d = base(0, chk, labels=False, ticks=False, arc_r=108, smooth=True)
    smooth_arc(d, chk, 108, 150, 150 + 240 * 4250 / 8000, accent,
               width=13, label="theme arc")
    nav_core(d, chk, accent=accent)
    txt(d, chk, CX, 158, "ETA 12:42 · 8.4 km", 11, MUTED, bold=False)
    txt(d, chk, CX, 182, "4250 RPM", 19)
    done(chk)
    return img.resize((W, W), Image.LANCZOS)


def themes():
    cells = [theme_cell(ARC, "cyan"), theme_cell(AMBER, "amber"),
             theme_cell(MAGENTA, "magenta")]
    img = Image.new("RGB", (W * SS, W * SS), (24, 24, 28))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, W * SS - 1, W * SS - 1], fill=BG)
    for i, c in enumerate(cells):
        small = c.resize((76, 76), Image.LANCZOS)
        # circular mask
        mask = Image.new("L", (76, 76), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, 75, 75], fill=255)
        img.paste(small.resize((76 * SS, 76 * SS), Image.NEAREST),
                  ((4 + i * 80) * SS, 78 * SS),
                  mask.resize((76 * SS, 76 * SS), Image.NEAREST))
    chk = Checker("extras-themes")
    txt(d, chk, CX, 52, "THEMES", 20)
    for i, n in enumerate(("CYAN", "AMBER", "PINK")):
        txt(d, chk, 42 + i * 80, 166, n, 10,
            (ARC, AMBER, MAGENTA)[i])
    txt(d, chk, CX, 200, "Pick in app · day / night auto", 11, MUTED,
        bold=False)
    done(chk); return img


def call_music():
    chk = Checker("extras-call-music")
    img, d = base(4250, chk, labels=False, ticks=False, arc_r=108,
                  smooth=True)
    nav_core(d, chk)
    txt(d, chk, CX, 158, "4250 RPM", 18)
    box = pill(d, chk, CX, 190, 150, 34, (16, 42, 34), label="call pill",
               kind="strip")
    txt(d, chk, 62, 190, "\u260e", 20, GREEN, container=box)
    txt(d, chk, 128, 190, "Arundhathi", 15, container=box)
    # music in top-right gap area inside arc
    icon(d, chk, "music", 178, 62, MAGENTA)
    txt(d, chk, 178, 88, "Playing", 9, MAGENTA)
    done(chk); return img


def weather_compass():
    chk = Checker("extras-weather")
    img, d = base(4250, chk, labels=False, ticks=False, arc_r=108,
                  smooth=True)
    nav_core(d, chk)
    icon(d, chk, "cloud", 58, 58, (170, 200, 220))
    txt(d, chk, 58, 86, "28°C", 14, BLUE)
    # compass rose top right
    cx, cy = 182, 60
    chk.rects.append(("compass", (cx - 17, cy - 17, cx + 17, cy + 17)))
    d.ellipse([(cx - 17) * SS, (cy - 17) * SS, (cx + 17) * SS,
               (cy + 17) * SS], outline=MUTED, width=2 * SS)
    a = math.radians(-50)
    d.polygon([((cx + 14 * math.cos(a)) * SS, (cy + 14 * math.sin(a)) * SS),
               ((cx + 5 * math.cos(a + 2.5)) * SS,
                (cy + 5 * math.sin(a + 2.5)) * SS),
               ((cx + 5 * math.cos(a - 2.5)) * SS,
                (cy + 5 * math.sin(a - 2.5)) * SS)], fill=RED)
    txt(d, chk, cx, cy + 28, "NE", 13, TEXT)
    txt(d, chk, CX, 160, "Rain in 12 km", 14, BLUE)
    txt(d, chk, CX, 184, "ALT 18 m · 4250 RPM", 13, MUTED)
    done(chk); return img


def lean():
    chk = Checker("extras-lean")
    img, d = base(0, chk, labels=False, ticks=False, arc_r=108, smooth=True)
    # RPM arc top only portion
    smooth_arc(d, chk, 108, 180, 180 + 180 * 5200 / 8000, ARC, width=12,
               label="rpm arc")
    # lean arcs both sides lower: left filled to 32deg
    smooth_arc(d, chk, 108, 95, 150, OFF, width=12, label="lean track")
    smooth_arc(d, chk, 108, 30, 85, OFF, width=12, label="lean track")
    grad_arc(d, chk, 108, 108, 150, [NAV, ORANGE, RED], width=12)
    txt(d, chk, CX, 78, "LEAN", 14, MUTED)
    txt(d, chk, CX, 122, "32°", 52, ORANGE)
    txt(d, chk, CX, 162, "5200 RPM · 58 km/h", 15)
    txt(d, chk, CX, 190, "◀ 32°    45° ▶", 12, MUTED)
    done(chk); return img


def summary():
    chk = Checker("extras-summary")
    img, d = base(0, chk, labels=False, ticks=False, arc_r=108, smooth=True)
    grad_arc(d, chk, 108, 150, 390, [ARC, GREEN, NAV, ORANGE], width=10)
    txt(d, chk, CX, 56, "RIDE DONE", 19, ARC)
    rows = [("0–60", "5.8 s"), ("TOP SPEED", "112 km/h"),
            ("MAX RPM", "6900"), ("TRIP", "128.4 km"),
            ("MAX LEAN", "38°")]
    y = 88
    for k, v in rows:
        txt(d, chk, 78, y, k, 11, MUTED)
        txt(d, chk, 162, y, v, 15, TEXT)
        y += 24
    done(chk); return img


def service():
    chk = Checker("extras-service")
    img, d = base(4250, chk, labels=False, ticks=False, arc_r=108,
                  smooth=True)
    txt(d, chk, CX, 72, "SERVICE", 16, AMBER)
    icon(d, chk, "wrench", CX, 112, AMBER)
    txt(d, chk, CX, 152, "Service in 820 km", 16)
    txt(d, chk, CX, 180, "Oil + chain check", 13, MUTED, bold=False)
    done(chk); return img


def main():
    items = [
        ("1 Boot sweep", finish(boot(), "extras-boot.png")),
        ("2 RPM gradient + SHIFT flash", finish(shift(), "extras-shift.png")),
        ("3 Gear indicator", finish(gear(), "extras-gear.png")),
        ("4 Themes", finish(themes(), "extras-themes.png")),
        ("5 Call + music", finish(call_music(), "extras-call-music.png")),
        ("6 Weather + compass", finish(weather_compass(),
                                        "extras-weather.png")),
        ("7 Lean angle", finish(lean(), "extras-lean.png")),
        ("8 Ride summary", finish(summary(), "extras-summary.png")),
        ("9 Service reminder", finish(service(), "extras-service.png")),
    ]
    sheet(items, "extras.png", cols=3, cell=380)
    total_t = sum(v[0] for _, v in CHECKS)
    total_c = sum(v[1] for _, v in CHECKS)
    print(f"EXTRAS CHECK PASS: {len(CHECKS)} screens, {total_t} text "
          f"elements, {total_c} containers, 0 overlaps / out-of-circle")


if __name__ == "__main__":
    main()
