//! Vector Nav — Nano Banana Nothing Watch OS Google Maps turn-by-turn UI (ABI 1.2 LVGL).
//! Pure #000000 circular AMOLED canvas, glowing orange-red perimeter progress arc with top clock gap,
//! procedural glowing dot-matrix turn arrow + winding dotted route trail mini-map on left,
//! procedural Nothing dot-matrix distance hero + street instruction + ETA · remaining km on right,
//! and tactile Signal Red STOP / Sync pill at bottom.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cadrin_app::lv::*;
    use cadrin_app::stock;
    use cadrin_app::{Api, BUTTON, LV, MESSAGE, MSG_MAX, PAUSE, RESUME};
    use cadrin_ui::haptic::{ALERT, DOUBLE, Motor, TICK};
    use core::fmt::{self, Write};

    cadrin_app::entry!(main);
    cadrin_app::app_icon!();
    cadrin_app::app_features!(cadrin_app::WIDGET | cadrin_app::PAGE);

    const FONT_INSTR: u8 = 1; // F28M
    const FONT_META: u8 = 2; // F24M
    const CLICKED: i16 = 7;
    const AWAKE_MS: u32 = 25_000;

    // Equal-channel Nothing OS neutrals + vibrant CMF/Nothing orange-red (RGB565)
    const OLED_BLACK: i32 = 0x0000;
    const TRACK_DIM: i32 = 0x39C7; // #393939 neutral dark ring
    const PILL_SYNC: i32 = 0x2945; // #292929 neutral charcoal
    const PILL_SYNC_PRESS: i32 = 0x39C7;
    const STOP_RED: i32 = 0xD0C4; // #D71921 Nothing red pill
    const STOP_RED_PRESS: i32 = 0x9862;
    const ARC_ORANGE: i32 = 0xFA24; // #FF4420 glowing CMF orange-red
    const INK_MUTED: i32 = 0x8410; // #848484
    const INK_WHITE: i32 = 0xFFFF; // #FFFFFF

    // Procedural RGB565 buffers (inside app block -> synced to PSRAM by cadrin-loader on set_image)
    const ARROW_W: usize = 76;
    const ARROW_H: usize = 76;
    const TRAIL_W: usize = 76;
    const TRAIL_H: usize = 104;
    const DIST_W: usize = 208;
    const DIST_H: usize = 50;

    static mut ARROW_PX: [u16; ARROW_W * ARROW_H] = [0; ARROW_W * ARROW_H];
    static mut TRAIL_PX: [u16; TRAIL_W * TRAIL_H] = [0; TRAIL_W * TRAIL_H];
    static mut DIST_PX: [u16; DIST_W * DIST_H] = [0; DIST_W * DIST_H];

    struct StrBuf<const N: usize> {
        buf: [u8; N],
        len: usize,
    }
    impl<const N: usize> StrBuf<N> {
        const fn new() -> Self {
            Self { buf: [0; N], len: 0 }
        }
        fn set(&mut self, s: &str) {
            self.len = 0;
            let bytes = s.as_bytes();
            let n = bytes.len().min(N);
            self.buf[..n].copy_from_slice(&bytes[..n]);
            self.len = n;
        }
        fn as_str(&self) -> &str {
            core::str::from_utf8(&self.buf[..self.len]).unwrap_or("")
        }
    }
    impl<const N: usize> Write for StrBuf<N> {
        fn write_str(&mut self, s: &str) -> fmt::Result {
            let bytes = s.as_bytes();
            let n = bytes.len().min(N.saturating_sub(self.len));
            self.buf[self.len..self.len + n].copy_from_slice(&bytes[..n]);
            self.len += n;
            Ok(())
        }
    }

    #[inline]
    const fn rgb565(r: u8, g: u8, b: u8) -> u16 {
        (((r as u16) >> 3) << 11) | (((g as u16) >> 2) << 5) | ((b as u16) >> 3)
    }

    fn blend_pixel(buf: &mut [u16], w: usize, h: usize, x: i32, y: i32, r: u8, g: u8, b: u8) {
        if x < 0 || y < 0 || x >= w as i32 || y >= h as i32 {
            return;
        }
        let idx = (y as usize) * w + (x as usize);
        let cur = buf[idx];
        let cr = ((cur >> 11) & 0x1F) << 3;
        let cg = ((cur >> 5) & 0x3F) << 2;
        let cb = (cur & 0x1F) << 3;
        // Additive max-bright glow looks luminous on AMOLED black
        let nr = cr.max(r as u16) as u8;
        let ng = cg.max(g as u16) as u8;
        let nb = cb.max(b as u16) as u8;
        buf[idx] = rgb565(nr, ng, nb);
    }

    fn draw_glow_dot(
        buf: &mut [u16],
        w: usize,
        h: usize,
        cx: i32,
        cy: i32,
        radius: i32,
        core_rgb: (u8, u8, u8),
        halo_rgb: (u8, u8, u8),
    ) {
        let r_outer = radius + 2;
        let r2_core = radius * radius;
        let r2_outer = r_outer * r_outer;
        for dy in -r_outer..=r_outer {
            for dx in -r_outer..=r_outer {
                let d2 = dx * dx + dy * dy;
                if d2 <= r2_core {
                    blend_pixel(buf, w, h, cx + dx, cy + dy, core_rgb.0, core_rgb.1, core_rgb.2);
                } else if d2 <= r2_outer {
                    blend_pixel(buf, w, h, cx + dx, cy + dy, halo_rgb.0, halo_rgb.1, halo_rgb.2);
                }
            }
        }
    }

    // 11x11 dot-matrix patterns for glowing red-orange turn arrows (exact Nano Banana curved right turn)
    const ARROW_RIGHT_GRID: [&[u8; 11]; 11] = [
        b"......#....",
        b".......#...",
        b"..######...",
        b".#########.",
        b".##....##..",
        b".##...#....",
        b".##........",
        b".##........",
        b".##........",
        b".##........",
        b"...........",
    ];
    const ARROW_LEFT_GRID: [&[u8; 11]; 11] = [
        b"....#......",
        b"...#.......",
        b"...######..",
        b".#########.",
        b"..##....##.",
        b"....#...##.",
        b"........##.",
        b"........##.",
        b"........##.",
        b"........##.",
        b"...........",
    ];
    const ARROW_STRAIGHT_GRID: [&[u8; 11]; 11] = [
        b".....#.....",
        b"....###....",
        b"...#####...",
        b"..##.#.##..",
        b".##..#..##.",
        b"....###....",
        b"....###....",
        b"....###....",
        b"....###....",
        b"....###....",
        b"...........",
    ];
    const ARROW_UTURN_GRID: [&[u8; 11]; 11] = [
        b"...#####...",
        b"..#######..",
        b".##.....##.",
        b".##.....##.",
        b"####....##.",
        b".##.....##.",
        b"........##.",
        b"........##.",
        b"........##.",
        b"........##.",
        b"...........",
    ];
    const ARROW_ARRIVE_GRID: [&[u8; 11]; 11] = [
        b"...#####...",
        b"..#######..",
        b".##.....##.",
        b".##..#..##.",
        b".##.....##.",
        b"..#######..",
        b"...#####...",
        b"....###....",
        b".....#.....",
        b"..#######..",
        b"...........",
    ];

    fn render_arrow(kind: ArrowKind, live: bool) -> &'static [u16] {
        let buf = unsafe { &mut *core::ptr::addr_of_mut!(ARROW_PX) };
        buf.fill(0);
        let grid = match kind {
            ArrowKind::Right | ArrowKind::Standby => &ARROW_RIGHT_GRID,
            ArrowKind::Left => &ARROW_LEFT_GRID,
            ArrowKind::Straight => &ARROW_STRAIGHT_GRID,
            ArrowKind::UTurn => &ARROW_UTURN_GRID,
            ArrowKind::Arrive => &ARROW_ARRIVE_GRID,
        };
        let core = if live { (255, 102, 52) } else { (255, 86, 44) };
        let halo = if live { (120, 26, 8) } else { (88, 20, 8) };
        for (ry, row) in grid.iter().enumerate() {
            for (rx, &ch) in row.iter().enumerate() {
                if ch == b'#' {
                    let cx = 6 + (rx as i32) * 6;
                    let cy = 6 + (ry as i32) * 6;
                    draw_glow_dot(buf, ARROW_W, ARROW_H, cx, cy, 2, core, halo);
                }
            }
        }
        buf
    }

    fn render_trail(kind: ArrowKind, live: bool) -> &'static [u16] {
        let buf = unsafe { &mut *core::ptr::addr_of_mut!(TRAIL_PX) };
        buf.fill(0);
        // Winding dotted route trail rising into the turn arrow, with glowing orange current-position dot
        let flip = matches!(kind, ArrowKind::Left);
        // Control points of the subtle winding route curve (x, y) in 76x104
        const PTS: [(i32, i32); 22] = [
            (24, 98), (30, 94), (36, 89), (42, 83), (46, 76),
            (46, 69), (41, 63), (33, 60), (24, 59), (16, 56),
            (13, 50), (17, 44), (25, 41), (35, 39), (44, 37),
            (50, 32), (49, 25), (44, 19), (36, 14), (28, 10),
            (22, 6),  (19, 2),
        ];
        for (idx, &(rx, y)) in PTS.iter().enumerate() {
            let x = if flip { (TRAIL_W as i32 - 1) - rx } else { rx };
            if idx == 15 {
                // Bright glowing orange-red live node at the turn bend (matches Nano Banana photo)
                let core = if live { (255, 110, 56) } else { (220, 74, 38) };
                let halo = if live { (150, 36, 12) } else { (90, 22, 10) };
                draw_glow_dot(buf, TRAIL_W, TRAIL_H, x, y, 3, core, halo);
            } else {
                let lum = if idx > 15 { 136u8 } else { 92u8 };
                draw_glow_dot(buf, TRAIL_W, TRAIL_H, x, y, 1, (lum, lum, lum), (34, 34, 34));
            }
        }
        buf
    }

    // 5x7 Nothing OS dot-matrix font for hero distance readout ("250 M", "1.4 KM", "NOW", "MAPS")
    fn glyph_5x7(ch: u8) -> [u8; 7] {
        match ch.to_ascii_uppercase() {
            b'0' => [0b01110, 0b10001, 0b10011, 0b10101, 0b11001, 0b10001, 0b01110],
            b'1' => [0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110],
            b'2' => [0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111],
            b'3' => [0b01110, 0b10001, 0b00001, 0b00110, 0b00001, 0b10001, 0b01110],
            b'4' => [0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010],
            b'5' => [0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110],
            b'6' => [0b00110, 0b01000, 0b10000, 0b11110, 0b10001, 0b10001, 0b01110],
            b'7' => [0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000],
            b'8' => [0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110],
            b'9' => [0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00010, 0b01100],
            b'M' => [0b10001, 0b11011, 0b10101, 0b10101, 0b10001, 0b10001, 0b10001],
            b'K' => [0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001],
            b'F' => [0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b10000],
            b'T' => [0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100],
            b'I' => [0b01110, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110],
            b'N' => [0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001, 0b10001],
            b'O' => [0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110],
            b'W' => [0b10001, 0b10001, 0b10001, 0b10101, 0b10101, 0b11011, 0b10001],
            b'A' => [0b01110, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001],
            b'P' => [0b11110, 0b10001, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000],
            b'S' => [0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110],
            b'Y' => [0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100, 0b00100],
            b'D' => [0b11110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b11110],
            b'.' => [0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b01100, 0b01100],
            b'-' => [0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000],
            _ => [0; 7],
        }
    }

    fn render_dot_distance(text: &str) -> &'static [u16] {
        let buf = unsafe { &mut *core::ptr::addr_of_mut!(DIST_PX) };
        buf.fill(0);

        let bytes = text.as_bytes();
        // Compact spacing if longer than 5 chars so "1.4 KM" or "250 M" fits cleanly inside 208 px
        let step = if bytes.len() <= 5 { 6 } else { 5 };
        let radius = if bytes.len() <= 5 { 2 } else { 1 };
        let y_off = if bytes.len() <= 5 { 4 } else { 8 };
        let mut cursor_x = 3i32;

        for &ch in bytes.iter().take(7) {
            if ch == b' ' {
                cursor_x += step * 2;
                continue;
            }
            if ch == b'.' {
                let g = glyph_5x7(b'.');
                for (row, &bits) in g.iter().enumerate() {
                    for col in 0..5 {
                        if (bits & (1 << (4 - col))) != 0 {
                            let cx = cursor_x + col * step;
                            let cy = y_off + (row as i32) * step;
                            draw_glow_dot(buf, DIST_W, DIST_H, cx, cy, radius, (255, 255, 255), (78, 78, 78));
                        }
                    }
                }
                cursor_x += step * 3;
                continue;
            }
            let g = glyph_5x7(ch);
            for (row, &bits) in g.iter().enumerate() {
                for col in 0..5 {
                    if (bits & (1 << (4 - col))) != 0 {
                        let cx = cursor_x + col * step;
                        let cy = y_off + (row as i32) * step;
                        draw_glow_dot(buf, DIST_W, DIST_H, cx, cy, radius, (255, 255, 255), (78, 78, 78));
                    }
                }
            }
            cursor_x += step * 5 + (step - 1);
            if cursor_x + step * 4 >= DIST_W as i32 {
                break;
            }
        }
        buf
    }

    fn style_transparent(b: &mut Batch, obj: Obj) -> Result<(), LvError> {
        for p in [
            Prop::PadTop,
            Prop::PadBottom,
            Prop::PadLeft,
            Prop::PadRight,
            Prop::BorderWidth,
            Prop::Radius,
            Prop::BgOpa,
        ] {
            b.style(obj, p, 0, 0)?;
        }
        b.flags(obj, &[], &[Flag::Scrollable, Flag::Clickable])
    }

    fn zero_box_padding(b: &mut Batch, obj: Obj) -> Result<(), LvError> {
        for p in [Prop::PadTop, Prop::PadBottom, Prop::PadLeft, Prop::PadRight] {
            b.style(obj, p, 0, 0)?;
        }
        Ok(())
    }

    fn after(now: u32, t: u32) -> bool {
        (now.wrapping_sub(t) as i32) >= 0
    }

    fn paused(api: &Api) -> bool {
        loop {
            match api.event(u32::MAX).map(|e| e.kind) {
                Some(RESUME) => return true,
                Some(BUTTON) => return false,
                _ => {}
            }
        }
    }

    fn json_str<'a>(raw: &'a [u8], key: &[u8]) -> Option<&'a str> {
        let mut i = 0;
        while i + key.len() + 4 < raw.len() {
            if raw[i] == b'"'
                && raw[i + 1..i + 1 + key.len()] == *key
                && raw[i + 1 + key.len()] == b'"'
            {
                let mut j = i + 2 + key.len();
                while j < raw.len() && (raw[j] == b' ' || raw[j] == b':') {
                    j += 1;
                }
                if j < raw.len() && raw[j] == b'"' {
                    j += 1;
                    let start = j;
                    while j < raw.len() && raw[j] != b'"' {
                        if raw[j] == b'\\' && j + 1 < raw.len() {
                            j += 2;
                        } else {
                            j += 1;
                        }
                    }
                    return core::str::from_utf8(&raw[start..j]).ok();
                }
            }
            i += 1;
        }
        None
    }

    #[derive(Clone, Copy, PartialEq, Eq)]
    enum ArrowKind {
        Standby,
        Straight,
        Right,
        Left,
        UTurn,
        Arrive,
    }

    struct NavState {
        live: bool,
        maneuver: StrBuf<16>,
        distance: StrBuf<16>,
        eta: StrBuf<24>,
        rem: StrBuf<16>,
        instruction: StrBuf<64>,
        progress: i32,
    }

    impl NavState {
        fn standby() -> Self {
            let mut s = Self {
                live: false,
                maneuver: StrBuf::new(),
                distance: StrBuf::new(),
                eta: StrBuf::new(),
                rem: StrBuf::new(),
                instruction: StrBuf::new(),
                progress: 72,
            };
            s.maneuver.set("STANDBY");
            s.distance.set("MAPS");
            s.eta.set("Open Maps");
            s.rem.set("Ready");
            s.instruction.set("Start navigation\non phone");
            s
        }

        fn apply_frame(&mut self, data: &[u8]) -> bool {
            let tag = json_str(data, b"t");
            if tag == Some("nav_clear") {
                *self = Self::standby();
                return true;
            }
            if tag != Some("nav") {
                return false;
            }
            let m = json_str(data, b"m").unwrap_or("STRAIGHT");
            let d = json_str(data, b"d").unwrap_or("NOW");
            let e = json_str(data, b"e").unwrap_or("--");
            let r = json_str(data, b"r").unwrap_or("");
            let instr = json_str(data, b"i").unwrap_or("Continue ahead");

            self.live = true;
            self.maneuver.set(m);
            self.distance.set(d);
            self.eta.set(e);
            if r.is_empty() {
                self.rem.set(d);
            } else {
                self.rem.set(r);
            }
            self.instruction.set(instr);
            self.progress = estimate_progress(d, m);
            true
        }

        fn arrow_kind(&self) -> ArrowKind {
            match self.maneuver.as_str() {
                "RIGHT" | "R" | "S.RIGHT" | "SLIGHT_RIGHT" => ArrowKind::Right,
                "LEFT" | "L" | "S.LEFT" | "SLIGHT_LEFT" => ArrowKind::Left,
                "U-TURN" | "UTURN" => ArrowKind::UTurn,
                "ARRIVE" => ArrowKind::Arrive,
                "STANDBY" => ArrowKind::Standby,
                _ => ArrowKind::Straight,
            }
        }
    }

    fn estimate_progress(dist: &str, maneuver: &str) -> i32 {
        if maneuver == "ARRIVE" {
            return 100;
        }
        let mut num = 0i32;
        let mut has_digit = false;
        let mut is_km = false;
        for &b in dist.as_bytes() {
            if b.is_ascii_digit() {
                num = num.saturating_mul(10).saturating_add((b - b'0') as i32);
                has_digit = true;
            } else if b == b'K' || b == b'k' {
                is_km = true;
            } else if b == b'.' {
                break;
            }
        }
        if !has_digit {
            return 80;
        }
        if is_km {
            (70 - num.min(5) * 10).clamp(20, 72)
        } else {
            // Closer to turn -> fuller glowing orange-red arc (e.g. 250 m -> ~80%)
            (95 - (num / 15)).clamp(35, 96)
        }
    }

    struct Ui {
        arc: Obj,
        arrow_img: Option<Obj>,
        trail_img: Option<Obj>,
        dist_img: Option<Obj>,
        instr_lbl: Obj,
        eta_lbl: Obj,
        rem_lbl: Obj,
        action_btn: Obj,
        stop_sq: Obj,
        action_lbl: Obj,
    }

    fn build_ui(b: &mut Batch, lv: &Lv, nav: &NavState) -> Result<Ui, LvError> {
        stock::theme(b)?;

        let view = b.create(Class::Obj, ROOT)?;
        b.size(view, stock::SCREEN, stock::SCREEN)?;
        b.align(view, Align::Center, 0, 0)?;
        for p in [
            Prop::PadTop,
            Prop::PadBottom,
            Prop::PadLeft,
            Prop::PadRight,
            Prop::BorderWidth,
            Prop::Radius,
            Prop::BgOpa,
        ] {
            b.style(view, p, 0, 0)?;
        }
        b.style(view, Prop::BgColor, 0, OLED_BLACK)?;
        b.flags(view, &[], &[Flag::Scrollable])?;

        // 1. Outer circular bezel progress arc (leaves clean 70-degree top gap for 07:10 clock)
        let arc = b.create(Class::Arc, view)?;
        b.size(arc, 444, 444)?;
        b.align(arc, Align::Center, 0, 0)?;
        b.angles(arc, 0, 290, 305)?;
        b.style(arc, Prop::ArcColor, 0, TRACK_DIM)?;
        b.style(arc, Prop::ArcOpa, 0, 180)?;
        b.style(arc, Prop::ArcWidth, 0, 5)?;
        b.style(arc, Prop::ArcRounded, 0, 1)?;
        b.style(arc, Prop::ArcColor, stock::INDICATOR, ARC_ORANGE)?;
        b.style(arc, Prop::ArcOpa, stock::INDICATOR, 255)?;
        b.style(arc, Prop::ArcWidth, stock::INDICATOR, 7)?;
        b.style(arc, Prop::ArcRounded, stock::INDICATOR, 1)?;
        // Hide interactive knob on arc
        b.style(arc, Prop::BgOpa, stock::KNOB, 0)?;
        b.flags(arc, &[], &[Flag::Clickable, Flag::Scrollable])?;

        // 2. Left column: glowing dot-matrix arrow (76x76) + winding dotted route trail (76x104)
        let arrow_img = if let Ok(img) = b.image(view) {
            let _ = b.align(img, Align::TopLeft, 76, 118);
            Some(img)
        } else {
            None
        };
        let trail_img = if let Ok(img) = b.image(view) {
            let _ = b.align(img, Align::TopLeft, 76, 198);
            Some(img)
        } else {
            None
        };

        // 3. Right column top: procedural Nothing dot-matrix hero distance ("250 M")
        let dist_img = if let Ok(img) = b.image(view) {
            let _ = b.align(img, Align::TopLeft, 186, 122);
            Some(img)
        } else {
            None
        };

        // 4. Right column middle: crisp white 2-line turn instruction ("Turn right on\nHigh St.")
        let instr_lbl = b.create(Class::Label, view)?;
        b.size(instr_lbl, 212, 74)?;
        b.align(instr_lbl, Align::TopLeft, 186, 184)?;
        b.style(instr_lbl, Prop::TextAlign, 0, 1)?; // LEFT
        b.style(instr_lbl, Prop::TextFont, 0, FONT_INSTR as i32)?;
        b.style(instr_lbl, Prop::TextColor, 0, INK_WHITE)?;
        b.style(instr_lbl, Prop::TextLineSpace, 0, 3)?;
        let _ = b.long_mode(instr_lbl, LongMode::Wrap);

        // 5. Right column lower: "9 min · 1.4 km" (white ETA + orange-red remaining distance)
        let meta_row = b.create(Class::Obj, view)?;
        b.size(meta_row, 220, 32)?;
        b.align(meta_row, Align::TopLeft, 186, 268)?;
        style_transparent(b, meta_row)?;
        b.style(meta_row, Prop::PadColumn, 0, 7)?;
        b.flex(meta_row, Flow::Row, FlexAlign::Start, FlexAlign::Center, FlexAlign::Center)?;

        let eta_lbl = b.create(Class::Label, meta_row)?;
        b.style(eta_lbl, Prop::TextFont, 0, FONT_META as i32)?;
        b.style(eta_lbl, Prop::TextColor, 0, INK_WHITE)?;

        let mid_dot = b.create(Class::Label, meta_row)?;
        b.style(mid_dot, Prop::TextFont, 0, FONT_META as i32)?;
        b.style(mid_dot, Prop::TextColor, 0, INK_MUTED)?;
        b.text(mid_dot, "\u{00B7}")?;

        let rem_lbl = b.create(Class::Label, meta_row)?;
        b.style(rem_lbl, Prop::TextFont, 0, FONT_META as i32)?;
        b.style(rem_lbl, Prop::TextColor, 0, ARC_ORANGE)?;

        // 6. Bottom tactile Signal Red "■ STOP" pill (acts as Sync in standby, Stop when live)
        let action_btn = b.create(Class::Btn, view)?;
        b.size(action_btn, 180, 56)?;
        b.align(action_btn, Align::TopMid, 0, 336)?;
        b.style(action_btn, Prop::Radius, 0, 28)?;
        b.style(action_btn, Prop::BgOpa, 0, 255)?;
        b.style(action_btn, Prop::BorderWidth, 0, 0)?;
        zero_box_padding(b, action_btn)?;
        b.style(action_btn, Prop::PadColumn, 0, 10)?;
        b.flex(action_btn, Flow::Row, FlexAlign::Center, FlexAlign::Center, FlexAlign::Center)?;
        b.flags(action_btn, &[Flag::Clickable], &[Flag::Scrollable])?;
        b.events(action_btn, &[Ev::Clicked])?;

        let stop_sq = b.create(Class::Obj, action_btn)?;
        b.size(stop_sq, 14, 14)?;
        b.style(stop_sq, Prop::Radius, 0, 2)?;
        b.style(stop_sq, Prop::BgColor, 0, INK_WHITE)?;
        b.style(stop_sq, Prop::BgOpa, 0, 255)?;
        b.style(stop_sq, Prop::BorderWidth, 0, 0)?;
        b.flags(stop_sq, &[], &[Flag::Clickable, Flag::Scrollable])?;

        let action_lbl = b.create(Class::Label, action_btn)?;
        b.style(action_lbl, Prop::TextFont, 0, FONT_META as i32)?;
        b.style(action_lbl, Prop::TextColor, 0, INK_WHITE)?;
        b.flags(action_lbl, &[], &[Flag::Clickable, Flag::Scrollable])?;

        let mut ui = Ui {
            arc,
            arrow_img,
            trail_img,
            dist_img,
            instr_lbl,
            eta_lbl,
            rem_lbl,
            action_btn,
            stop_sq,
            action_lbl,
        };
        apply_ui(b, lv, &mut ui, nav)?;
        Ok(ui)
    }

    fn apply_ui(b: &mut Batch, lv: &Lv, ui: &mut Ui, nav: &NavState) -> Result<(), LvError> {
        let kind = nav.arrow_kind();
        let arrow_px = render_arrow(kind, nav.live);
        let trail_px = render_trail(kind, nav.live);
        let dist_px = render_dot_distance(nav.distance.as_str());

        b.value(ui.arc, nav.progress.clamp(0, 100), true)?;
        if let Some(img) = ui.arrow_img {
            let _ = b.set_image(img, arrow_px, ARROW_W as u16, ARROW_H as u16);
        }
        if let Some(img) = ui.trail_img {
            let _ = b.set_image(img, trail_px, TRAIL_W as u16, TRAIL_H as u16);
        }
        if let Some(img) = ui.dist_img {
            let _ = b.set_image(img, dist_px, DIST_W as u16, DIST_H as u16);
        }
        b.text(ui.instr_lbl, nav.instruction.as_str())?;
        b.text(ui.eta_lbl, nav.eta.as_str())?;
        b.text(ui.rem_lbl, nav.rem.as_str())?;

        if nav.live {
            b.style(ui.action_btn, Prop::BgColor, 0, STOP_RED)?;
            b.style(ui.action_btn, Prop::BgColor, stock::PRESSED, STOP_RED_PRESS)?;
            b.flags(ui.stop_sq, &[], &[Flag::Hidden])?;
            b.text(ui.action_lbl, "STOP")?;
        } else {
            b.style(ui.action_btn, Prop::BgColor, 0, PILL_SYNC)?;
            b.style(ui.action_btn, Prop::BgColor, stock::PRESSED, PILL_SYNC_PRESS)?;
            b.flags(ui.stop_sq, &[Flag::Hidden], &[])?;
            b.text(ui.action_lbl, "SYNC")?;
        }

        b.submit(lv)
    }

    fn update_widget(api: &Api, nav: &NavState) {
        let mut val = StrBuf::<40>::new();
        if nav.live {
            let _ = write!(val, "{} · {}", nav.distance.as_str(), nav.eta.as_str());
        } else {
            val.set("Open Google Maps");
        }
        api.widget("Vector Nav", val.as_str());
    }

    fn main(api: &'static Api) -> i32 {
        let Some(lv) = api.lv() else { return -2 };
        let Some(mut b) = Batch::new() else { return -1 };

        if stock::font(&mut b)
            .and_then(|_| b.font(FONT_INSTR, StockFont::F28M))
            .and_then(|_| b.font(FONT_META, StockFont::F24M))
            .and_then(|_| b.submit(&lv))
            .is_err()
        {
            return -1;
        }

        let mut nav = NavState::standby();
        let mut motor = Motor::new(api);
        let mut ui = match build_ui(&mut b, &lv, &nav) {
            Ok(u) => u,
            Err(_) => return -1,
        };

        api.keep_screen_on(true);
        let mut awake_until = api.now().wrapping_add(AWAKE_MS);
        let mut screen_kept = true;

        let _ = api.send(br#"{"t":"nav_ready"}"#);
        update_widget(api, &nav);

        let mut rx = [0u8; MSG_MAX];
        loop {
            motor.update();
            let now = api.now();
            if screen_kept && after(now, awake_until) {
                api.keep_screen_on(false);
                screen_kept = false;
            }
            let wait = motor.wait().unwrap_or(500).min(500);
            let Some(ev) = api.event(wait) else {
                continue;
            };

            match ev.kind {
                BUTTON => {
                    motor.off();
                    return 0;
                }
                PAUSE => {
                    motor.off();
                    if !paused(api) {
                        return 0;
                    }
                    api.keep_screen_on(true);
                    awake_until = api.now().wrapping_add(AWAKE_MS);
                    screen_kept = true;
                }
                MESSAGE => {
                    let mut changed = false;
                    while let Some(msg) = api.recv(&mut rx) {
                        if nav.apply_frame(msg) {
                            changed = true;
                        }
                    }
                    if changed {
                        if nav.live {
                            let pat = match nav.arrow_kind() {
                                ArrowKind::Arrive => ALERT,
                                ArrowKind::Right | ArrowKind::Left | ArrowKind::UTurn => DOUBLE,
                                _ => TICK,
                            };
                            motor.play(pat);
                        }
                        let _ = apply_ui(&mut b, &lv, &mut ui, &nav);
                        update_widget(api, &nav);
                        api.keep_screen_on(true);
                        awake_until = api.now().wrapping_add(AWAKE_MS);
                        screen_kept = true;
                    }
                }
                LV if ev.y == CLICKED && ev.x == ui.action_btn.0 as i16 => {
                    motor.play(TICK);
                    if nav.live {
                        let _ = api.send(br#"{"t":"nav_stop"}"#);
                        nav = NavState::standby();
                        let _ = apply_ui(&mut b, &lv, &mut ui, &nav);
                        update_widget(api, &nav);
                    } else {
                        let _ = api.send(br#"{"t":"nav_sync"}"#);
                    }
                    api.keep_screen_on(true);
                    awake_until = api.now().wrapping_add(AWAKE_MS);
                    screen_kept = true;
                }
                _ => {}
            }
        }
    }
}
