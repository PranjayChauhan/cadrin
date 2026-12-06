"""Generate crisp Nothing OS dot-matrix PNG bitmaps on pure #000000 OLED black
for Atmos Dial (56x56 weather glyphs) and Vector Nav (64x64 navigation glyphs).
"""
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent

BLACK = (0, 0, 0, 255)
WHITE = (255, 255, 255, 255)
GRAY = (140, 140, 140, 255)
RED = (255, 69, 24, 255)  # Nothing signal red-orange


def render_dot_grid(grid, out_size: int, step_px: int, radius_px: int, out_path: Path):
    """Render a grid of '.', 'W', 'G', 'R' characters into a crisp supersampled PNG."""
    rows = len(grid)
    cols = max(len(r) for r in grid)
    scale = 4
    s = out_size * scale
    img = Image.new("RGBA", (s, s), BLACK)
    d = ImageDraw.Draw(img)

    grid_w = (cols - 1) * step_px * scale
    grid_h = (rows - 1) * step_px * scale
    ox = (s - grid_w) / 2.0
    oy = (s - grid_h) / 2.0
    rad = radius_px * scale

    palette = {
        "W": WHITE,
        "G": GRAY,
        "R": RED,
    }

    for r_idx, row in enumerate(grid):
        for c_idx, ch in enumerate(row):
            col = palette.get(ch)
            if col is None:
                continue
            cx = ox + c_idx * step_px * scale
            cy = oy + r_idx * step_px * scale
            d.ellipse((cx - rad, cy - rad, cx + rad, cy + rad), fill=col)

    out_path.parent.mkdir(parents=True, exist_ok=True)
    img.convert("RGB").resize((out_size, out_size), Image.Resampling.LANCZOS).save(out_path)


def build_weather_bitmaps():
    out_dir = ROOT / "atmos-dial" / "bitmaps"
    size = 56
    # 9x9 matrix with 6px pitch and 2.1px dot radius
    sun = [
        "....W....",
        ".W.....W.",
        "...WWW...",
        "..WWWWW..",
        "W.WWRWW.W",
        "..WWWWW..",
        "...WWW...",
        ".W.....W.",
        "....W....",
    ]
    cloud = [
        ".........",
        ".........",
        "...GGG...",
        "..GGGGG..",
        ".WWWWWWW.",
        "WWWWWWWWW",
        "WWWWWWWWW",
        ".WWWWWWW.",
        ".........",
    ]
    rain = [
        ".........",
        "...WWW...",
        "..WWWWW..",
        ".WWWWWWW.",
        "WWWWWWWWW",
        ".WWWWWWW.",
        "..W.W.W..",
        ".W.W.W...",
        "....R....",
    ]
    moon = [
        ".........",
        "...WWWW..",
        "..WWWW...",
        ".WWWW....",
        ".WWWW....",
        ".WWWW..R.",
        "..WWWW...",
        "...WWWW..",
        ".........",
    ]
    for name, grid in [("sun", sun), ("cloud", cloud), ("rain", rain), ("moon", moon)]:
        render_dot_grid(grid, size, step_px=6, radius_px=2, out_path=out_dir / f"{name}.png")


def build_nav_bitmaps():
    out_dir = ROOT / "vector-nav" / "bitmaps"
    size = 64
    # 9x9 matrix with 6px pitch, bold 2.3px radius dots
    right = [
        "......R..",
        ".......R.",
        "..WWWWWW.",
        "..WWWWWWR",
        "..W....R.",
        "..W...R..",
        "..W......",
        "..W......",
        "..W......",
    ]
    left = [
        "..R......",
        ".R.......",
        ".WWWWWW..",
        "RWWWWWW..",
        ".R....W..",
        "..R...W..",
        "......W..",
        "......W..",
        "......W..",
    ]
    straight = [
        "....R....",
        "...RWR...",
        "..R.W.R..",
        ".R..W..R.",
        "....W....",
        "....W....",
        "....W....",
        "....W....",
        "....W....",
    ]
    uturn = [
        "...RRR...",
        "..R...R..",
        ".W.....R.",
        ".W.....W.",
        ".W.....W.",
        "WWW....W.",
        ".R.....W.",
        ".......W.",
        ".......W.",
    ]
    arrive = [
        "....W....",
        "..WWWWW..",
        ".WWWRWWW.",
        ".WWRRRWW.",
        ".WWWRWWW.",
        "..WWWWW..",
        "...WWW...",
        "....W....",
        "..GGGGG..",
    ]
    pin = [
        ".........",
        "...RRR...",
        "..RRRRR..",
        "..RRWRR..",
        "..RRRRR..",
        "...RRR...",
        "....W....",
        "..GGGGG..",
        ".........",
    ]
    specs = [
        ("arrow_right", right),
        ("arrow_left", left),
        ("arrow_straight", straight),
        ("arrow_uturn", uturn),
        ("arrow_arrive", arrive),
        ("nav_pin", pin),
    ]
    for name, grid in specs:
        render_dot_grid(grid, size, step_px=6, radius_px=2, out_path=out_dir / f"{name}.png")


def build_ai_marks():
    """Generate crisp 44x44 brand emblems on pure #000000 OLED black for Gemini, ChatGPT, and Claude."""
    from gen_icons import draw_claude_starburst, draw_gemini_star, draw_openai_knot

    out_sz = 44
    hi = out_sz * 4  # 176x176 4x supersampling

    def save_on_black(fg: Image.Image, out_path: Path):
        bg = Image.new("RGBA", (hi, hi), BLACK)
        comp = Image.alpha_composite(bg, fg).convert("RGB")
        out_path.parent.mkdir(parents=True, exist_ok=True)
        comp.resize((out_sz, out_sz), Image.Resampling.LANCZOS).save(out_path)

    # Gemini gradient 4-pointed sparkle
    save_on_black(draw_gemini_star(hi, pad=10.0), ROOT / "gemini" / "bitmaps" / "mark.png")

    # ChatGPT pure white knot with emerald center accent
    gpt_fg = draw_openai_knot(hi, WHITE, stroke_w=12, ring_r=30.0, loop_r=32.0)
    d = ImageDraw.Draw(gpt_fg)
    c = hi / 2.0
    d.ellipse((c - 10, c - 10, c + 10, c + 10), fill=(16, 163, 127, 255))
    save_on_black(gpt_fg, ROOT / "chatgpt" / "bitmaps" / "mark.png")

    # Claude warm terracotta starburst
    claude_fg = draw_claude_starburst(hi, (217, 119, 87, 255), outer_r=70.0, inner_r=8.0, width=12)
    save_on_black(claude_fg, ROOT / "claude" / "bitmaps" / "mark.png")


if __name__ == "__main__":
    build_weather_bitmaps()
    build_nav_bitmaps()
    build_ai_marks()
