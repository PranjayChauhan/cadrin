"""Generate official 96x96 circular CMF Watch Pro 2 icons (4x supersampled LANCZOS).
- WhatsApp: Official vibrant #25D366 circle, white chat bubble + tail, solid white tilted handset.
- Telegram: Official sky-blue gradient circle, white/silver folded paper plane.
- Other Cadrin apps: Clean Nothing OS dark anodized discs with crisp geometric symbols.
"""
from pathlib import Path
import math
import sys

try:
    from PIL import Image, ImageDraw, ImageFilter
except ImportError:
    print("Pillow not found in venv", file=sys.stderr)
    sys.exit(1)

S = 384  # 4x supersampling -> downsampled to 96x96 with LANCZOS
OUT_SIZE = 96

WHITE = (255, 255, 255, 255)
SILVER = (196, 196, 196, 255)
MUTED = (132, 132, 132, 255)
SIGNAL = (255, 69, 24, 255)
NEUTRAL_TILE = (44, 44, 44, 255)


def make_gradient_disc(top_rgb, bot_rgb, rim_rgb=None):
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    grad = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    gd = ImageDraw.Draw(grad)
    for y in range(S):
        t = y / (S - 1)
        r = int(top_rgb[0] * (1 - t) + bot_rgb[0] * t)
        g = int(top_rgb[1] * (1 - t) + bot_rgb[1] * t)
        b = int(top_rgb[2] * (1 - t) + bot_rgb[2] * t)
        gd.line([(0, y), (S, y)], fill=(r, g, b, 255))

    mask = Image.new("L", (S, S), 0)
    md = ImageDraw.Draw(mask)
    md.ellipse((6, 6, S - 7, S - 7), fill=255)
    img.paste(grad, (0, 0), mask)

    if rim_rgb is not None:
        d = ImageDraw.Draw(img)
        d.ellipse((8, 8, S - 9, S - 9), outline=(*rim_rgb, 190), width=5)
    return img


def make_anodized_disc():
    # Rimless matte obsidian Nothing OS disc (pure neutral gray -> near black)
    return make_gradient_disc((28, 28, 28), (12, 12, 12), rim_rgb=None)


def composite_with_shadow(base: Image.Image, fg: Image.Image, shadow_alpha=140) -> Image.Image:
    shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    alpha = fg.split()[3]
    shadow.paste((0, 0, 0, shadow_alpha), (0, 8), alpha)
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=9))
    out = Image.alpha_composite(base, shadow)
    out = Image.alpha_composite(out, fg)
    return out.resize((OUT_SIZE, OUT_SIZE), Image.Resampling.LANCZOS)


def make_whatsapp():
    # Official vibrant WhatsApp Green disc (#25D366 -> #1EBE57)
    base = make_gradient_disc((45, 224, 110), (26, 188, 86))
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)

    # White circular speech bubble ring + bottom-left tail
    cx, cy = 194, 188
    outer_r = 114
    inner_r = 90
    d.ellipse((cx - outer_r, cy - outer_r, cx + outer_r, cy + outer_r), fill=WHITE)
    d.polygon([(104, 240), (76, 314), (152, 286)], fill=WHITE)

    # Punch out inner green bubble interior (transparent over green base)
    hole = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    hd = ImageDraw.Draw(hole)
    hd.ellipse((cx - inner_r, cy - inner_r, cx + inner_r, cy + inner_r), fill=(255, 255, 255, 255))
    fg_alpha = fg.split()[3]
    hole_alpha = hole.split()[3]
    from PIL import ImageChops
    new_alpha = ImageChops.subtract(fg_alpha, hole_alpha)
    fg.putalpha(new_alpha)

    # Iconic solid white tilted telephone handset inside bubble
    d = ImageDraw.Draw(fg)
    # Thick curved handset spine along bottom-left diagonal
    spine_pts = []
    for step in range(28):
        t = step / 27.0
        # Quadratic Bezier from upper-left ear (148, 134) through curve (152, 224) to lower-right mic (242, 232)
        p0 = (150.0, 138.0)
        p1 = (154.0, 226.0)
        p2 = (242.0, 230.0)
        x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t ** 2 * p2[0]
        y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t ** 2 * p2[1]
        r = 15 + 4 * math.sin(t * math.pi)
        spine_pts.append((x, y, r))
    for x, y, r in spine_pts:
        d.ellipse((x - r, y - r, x + r, y + r), fill=WHITE)

    # Earpiece (top-left flared capsule) & mouthpiece (bottom-right flared capsule)
    d.rounded_rectangle((132, 122, 174, 172), radius=16, fill=WHITE)
    d.rounded_rectangle((210, 206, 260, 248), radius=16, fill=WHITE)
    return composite_with_shadow(base, fg, shadow_alpha=90)


def make_telegram():
    # Official Telegram Sky Blue gradient disc (#37AEE2 -> #1E96C8)
    base = make_gradient_disc((55, 174, 226), (30, 150, 200))
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)

    # Classic Telegram paper plane (nudge slightly left visually for balance)
    nose = (288, 108)
    left_tip = (76, 190)
    mid_left = (150, 214)
    tail_bot = (176, 286)
    fold_mid = (190, 234)
    right_bot = (244, 274)

    # Main white wings
    d.polygon([nose, left_tip, mid_left], fill=WHITE)
    d.polygon([nose, mid_left, fold_mid, right_bot], fill=WHITE)
    # Inner shaded crease wing (#C8DAEA and #A9C9DD)
    d.polygon([nose, mid_left, tail_bot, fold_mid], fill=(200, 218, 234, 255))
    d.polygon([tail_bot, fold_mid, (212, 252)], fill=(169, 201, 221, 255))
    return composite_with_shadow(base, fg, shadow_alpha=90)


def make_vector_nav():
    base = make_anodized_disc()
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    # Clean bold Nothing stem + signal-red right turn head
    d.rounded_rectangle((112, 146, 148, 286), radius=18, fill=WHITE)
    d.rounded_rectangle((112, 146, 234, 182), radius=18, fill=WHITE)
    d.polygon([(214, 102), (298, 164), (214, 226)], fill=SIGNAL)
    return composite_with_shadow(base, fg)


def make_flash_vault():
    base = make_anodized_disc()
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    # Minimal Nothing bar gauge: used tier in red, free tiers in charcoal/white
    d.rounded_rectangle((96, 104, 288, 150), radius=23, fill=WHITE)
    d.rounded_rectangle((96, 169, 288, 215), radius=23, fill=SIGNAL)
    d.rounded_rectangle((96, 234, 288, 280), radius=23, fill=NEUTRAL_TILE)
    d.ellipse((248, 116, 270, 138), fill=(18, 18, 18, 255))
    d.ellipse((248, 181, 270, 203), fill=WHITE)
    d.ellipse((248, 246, 270, 268), fill=MUTED)
    return composite_with_shadow(base, fg)


def make_raster_pong():
    base = make_anodized_disc()
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    d.rounded_rectangle((84, 132, 112, 252), radius=14, fill=WHITE)
    d.rounded_rectangle((272, 116, 300, 236), radius=14, fill=SILVER)
    for y in range(96, 296, 38):
        d.ellipse((184, y, 200, y + 16), fill=MUTED)
    d.ellipse((196, 164, 244, 212), fill=SIGNAL)
    return composite_with_shadow(base, fg)


def make_atmos_dial():
    base = make_anodized_disc()
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    # Minimalist Nothing weather: signal-red sun disc peeking over pure white cloud
    d.ellipse((196, 98, 286, 188), fill=SIGNAL)
    d.rounded_rectangle((96, 180, 268, 252), radius=36, fill=WHITE)
    d.ellipse((118, 136, 214, 232), fill=WHITE)
    d.ellipse((182, 156, 256, 230), fill=WHITE)
    for rx in (138, 186, 234):
        d.ellipse((rx, 266, rx + 20, 286), fill=MUTED)
    return composite_with_shadow(base, fg)


def make_orbit_dodge():
    base = make_anodized_disc()
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    d.ellipse((94, 94, 290, 290), outline=(74, 74, 74, 255), width=12)
    ang = -math.pi / 4
    px = int(192 + 98 * math.cos(ang))
    py = int(192 + 98 * math.sin(ang))
    d.ellipse((px - 26, py - 26, px + 26, py + 26), fill=SIGNAL)
    for a in (math.pi * 0.65, math.pi * 1.15):
        hx = int(192 + 98 * math.cos(a))
        hy = int(192 + 98 * math.sin(a))
        d.ellipse((hx - 18, hy - 18, hx + 18, hy + 18), fill=WHITE)
    return composite_with_shadow(base, fg)


def make_pulse_grid():
    base = make_anodized_disc()
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    cell = 54
    gap = 16
    start = (S - (cell * 3 + gap * 2)) // 2
    lit_white = {(0, 0), (1, 1), (2, 2)}
    lit_red = {(0, 2)}
    for r in range(3):
        for c in range(3):
            x = start + c * (cell + gap)
            y = start + r * (cell + gap)
            col = SIGNAL if (r, c) in lit_red else (WHITE if (r, c) in lit_white else NEUTRAL_TILE)
            d.ellipse((x, y, x + cell, y + cell), fill=col)
    return composite_with_shadow(base, fg)


def draw_gemini_star(size: int, pad: float) -> Image.Image:
    """Render official concave 4-pointed Google Gemini gradient sparkle star."""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    px = img.load()
    cx = (size - 1) / 2.0
    cy = (size - 1) / 2.0
    r = size / 2.0 - pad
    # Gradient stops: Google Blue -> Sky -> Gemini Violet -> Warm Coral
    stops = [
        (0.00, (66, 133, 244)),
        (0.42, (112, 160, 255)),
        (0.72, (155, 114, 203)),
        (1.00, (217, 101, 112)),
    ]
    inv_r = 1.0 / max(r, 1.0)
    for y in range(size):
        dy = abs(y - cy) * inv_r
        if dy > 1.0:
            continue
        dy_p = dy ** 0.54
        for x in range(size):
            dx = abs(x - cx) * inv_r
            if dx > 1.0:
                continue
            val = (dx ** 0.54) + dy_p
            if val <= 1.0:
                # Smooth anti-aliased edge
                alpha = 255 if val <= 0.96 else int(max(0.0, min(1.0, (1.0 - val) / 0.04)) * 255)
                t = ((x / max(size - 1, 1)) * 0.65 + (y / max(size - 1, 1)) * 0.35)
                col = stops[-1][1]
                for idx in range(len(stops) - 1):
                    t0, c0 = stops[idx]
                    t1, c1 = stops[idx + 1]
                    if t0 <= t <= t1:
                        f = (t - t0) / max(t1 - t0, 1e-6)
                        col = (
                            int(c0[0] + (c1[0] - c0[0]) * f),
                            int(c0[1] + (c1[1] - c0[1]) * f),
                            int(c0[2] + (c1[2] - c0[2]) * f),
                        )
                        break
                px[x, y] = (*col, alpha)
    return img


def make_gemini():
    base = make_gradient_disc((20, 22, 30), (10, 11, 15), rim_rgb=None)
    fg = draw_gemini_star(S, pad=58.0)
    return composite_with_shadow(base, fg, shadow_alpha=110)


def draw_openai_knot(size: int, color, stroke_w: int, ring_r: float, loop_r: float) -> Image.Image:
    """Render official 6-loop geometric OpenAI blossom knot."""
    fg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    cx = size / 2.0
    cy = size / 2.0
    # 6 overlapping circular loops arranged radially + central crisp cutout
    for i in range(6):
        ang = math.radians(i * 60.0 - 90.0)
        lx = cx + ring_r * math.cos(ang)
        ly = cy + ring_r * math.sin(ang)
        d.ellipse(
            (lx - loop_r, ly - loop_r, lx + loop_r, ly + loop_r),
            outline=color,
            width=stroke_w,
        )
    # Draw crisp hexagonal spokes from inner hexagon to tangents for authentic weave
    inner_r = ring_r * 0.62
    for i in range(6):
        a0 = math.radians(i * 60.0 - 90.0)
        a1 = math.radians((i + 1) * 60.0 - 90.0)
        p0 = (cx + inner_r * math.cos(a0), cy + inner_r * math.sin(a0))
        p1 = (cx + inner_r * math.cos(a1), cy + inner_r * math.sin(a1))
        d.line([p0, p1], fill=color, width=max(stroke_w - 4, 2))
    return fg


def make_chatgpt():
    base = make_gradient_disc((22, 184, 140), (13, 142, 108), rim_rgb=None)
    fg = draw_openai_knot(S, WHITE, stroke_w=22, ring_r=54.0, loop_r=56.0)
    return composite_with_shadow(base, fg, shadow_alpha=95)


def draw_claude_starburst(size: int, color, outer_r: float, inner_r: float, width: int) -> Image.Image:
    """Render official Anthropic Claude 12-ray sunburst emblem."""
    fg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    cx = size / 2.0
    cy = size / 2.0
    # Authentic slightly organic 12-ray starburst angles & alternating lengths
    ray_specs = [
        (0, 1.00), (31, 0.84), (60, 0.96), (92, 0.88),
        (122, 1.00), (151, 0.82), (180, 0.98), (211, 0.86),
        (241, 0.96), (271, 0.85), (301, 1.00), (331, 0.83),
    ]
    for deg, scale in ray_specs:
        ang = math.radians(deg - 90.0)
        x0 = cx + inner_r * math.cos(ang)
        y0 = cy + inner_r * math.sin(ang)
        x1 = cx + outer_r * scale * math.cos(ang)
        y1 = cy + outer_r * scale * math.sin(ang)
        d.line([(x0, y0), (x1, y1)], fill=color, width=width)
        tip_r = width * 0.5
        d.ellipse((x1 - tip_r, y1 - tip_r, x1 + tip_r, y1 + tip_r), fill=color)
    core_r = inner_r + width * 0.65
    d.ellipse((cx - core_r, cy - core_r, cx + core_r, cy + core_r), fill=color)
    return fg


def make_claude():
    base = make_gradient_disc((224, 126, 93), (199, 95, 62), rim_rgb=None)
    fg = draw_claude_starburst(S, WHITE, outer_r=118.0, inner_r=14.0, width=20)
    return composite_with_shadow(base, fg, shadow_alpha=95)


GENERATORS = {
    "flash-vault": make_flash_vault,
    "vector-nav": make_vector_nav,
    "whatsapp": make_whatsapp,
    "telegram": make_telegram,
    "raster-pong": make_raster_pong,
    "atmos-dial": make_atmos_dial,
    "orbit-dodge": make_orbit_dodge,
    "pulse-grid": make_pulse_grid,
    "gemini": make_gemini,
    "chatgpt": make_chatgpt,
    "claude": make_claude,
}


def main():
    out_dir = Path(sys.argv[1])
    out_dir.mkdir(parents=True, exist_ok=True)
    watch_apps_root = Path(__file__).resolve().parent
    for name, fn in GENERATORS.items():
        img = fn()
        img.save(out_dir / f"{name}.png")
        app_dir = watch_apps_root / name
        if app_dir.is_dir():
            img.save(app_dir / "icon.png")


if __name__ == "__main__":
    main()
