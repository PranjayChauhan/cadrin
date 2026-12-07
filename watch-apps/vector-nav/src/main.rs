//! Vector Nav — Exact 1:1 Nano Banana Nothing Watch OS turn-by-turn UI (ABI 1.2 LVGL).
//! Calibrated directly to the 466x466 circular AMOLED grid:
//! - Outer r=207 glowing 258-deg orange-red arc (294..192 deg) + 17 discrete gray dots (195.5..241 deg)
//! - 2-column glowing orange-red dot-matrix turn arrow with hollow '>' chevron head (x=100..173, y=117..198)
//! - 27-dot winding hairpin route trail + bright glowing orange-red location node at (144, 271)
//! - Plump 6x9 glowing white dot-matrix hero distance ("250 M") at (204, 142)
//! - Left-aligned "Turn right on\nHigh St." + white "9 min •" + orange "1.4 km" + red "■ STOP" pill (y=348).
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

    // Exact RGB565 colors calibrated to the Nano Banana AMOLED reference
    const OLED_BLACK: i32 = 0x0000;
    const GRAY_TRACK_DOT: i32 = 0x7BEF; // #7C7E80 crisp perimeter dot
    const ARC_GLOW: i32 = 0x7860; // #7A0C00 soft red outer glow
    const ARC_CORE: i32 = 0xFA44; // #FF4A20 luminous orange-red arc
    const META_ORANGE: i32 = 0xFA86; // #FF5233 "1.4 km" coral-orange
    const STOP_RED: i32 = 0xD123; // #D2241C rich red STOP pill
    const STOP_RED_PRESS: i32 = 0x9882;
    const INK_WHITE: i32 = 0xFFFF;

    // Unified left graphic (x=76..180, y=110..346 -> 104x236 = 49,088 B)
    const LEFT_X: i16 = 76;
    const LEFT_Y: i16 = 110;
    const LEFT_W: usize = 104;
    const LEFT_H: usize = 236;

    // Hero 6x9 dot-matrix distance graphic (x=198..398, y=134..198 -> 200x64 = 25,600 B)
    const DIST_X: i16 = 198;
    const DIST_Y: i16 = 134;
    const DIST_W: usize = 200;
    const DIST_H: usize = 64;

    static mut LEFT_PX: [u16; LEFT_W * LEFT_H] = [0; LEFT_W * LEFT_H];
    static mut DIST_PX: [u16; DIST_W * DIST_H] = [0; DIST_W * DIST_H];

    // 17 precomputed gray dot centers (x-3, y-3 for 6x6 circle) along r=207 from 195.5 deg to 241.0 deg
    const UPPER_LEFT_DOTS: [(i16, i16); 17] = [
        (31, 175),
        (34, 165),
        (37, 155),
        (41, 146),
        (45, 136),
        (50, 127),
        (55, 118),
        (61, 109),
        (67, 101),
        (74, 93),
        (81, 85),
        (88, 78),
        (96, 71),
        (104, 65),
        (113, 59),
        (122, 54),
        (130, 49),
    ];

    // Right-turn arrow dot centers in global 466x466 screen coordinates (exact 2-col shaft + hollow '>' head)
    const RIGHT_ARROW_PTS: [(i32, i32); 32] = [
        (100, 198), (108, 198),
        (100, 190), (108, 190),
        (100, 182), (108, 182),
        (100, 174), (108, 174),
        (100, 166), (108, 166),
        (100, 158), (108, 158),
        (101, 150), (109, 151),
        (105, 143), (113, 147),
        (112, 139), (119, 146),
        (120, 138), (127, 146),
        (128, 138), (135, 146),
        (136, 138), (143, 146),
        (144, 138), (151, 146),
        (152, 138),
        (146, 117), (153, 124), (160, 131), (167, 138), (173, 142),
    ];
    const RIGHT_ARROW_LOWER_WING: [(i32, i32); 4] = [
        (167, 147), (160, 154), (153, 161), (146, 168),
    ];

    const STRAIGHT_ARROW_PTS: [(i32, i32); 27] = [
        (132, 198), (140, 198),
        (132, 190), (140, 190),
        (132, 182), (140, 182),
        (132, 174), (140, 174),
        (132, 166), (140, 166),
        (132, 158), (140, 158),
        (132, 150), (140, 150),
        (132, 142), (140, 142),
        (132, 134), (140, 134),
        (111, 145), (118, 138), (125, 131), (132, 124), (136, 118),
        (141, 124), (148, 131), (155, 138), (162, 145),
    ];

    const UTURN_ARROW_PTS: [(i32, i32); 30] = [
        (152, 198), (160, 198),
        (152, 190), (160, 190),
        (152, 182), (160, 182),
        (152, 174), (160, 174),
        (152, 166), (160, 166),
        (152, 158), (160, 158),
        (151, 149), (158, 147),
        (146, 141), (153, 137),
        (138, 136), (138, 128),
        (129, 136), (129, 128),
        (120, 138), (117, 130),
        (113, 146), (106, 141),
        (110, 155), (102, 155),
        (106, 165), (95, 154), (117, 154), (106, 162),
    ];

    // Exact 27 gray route-trail dots in global 466x466 screen coordinates
    const TRAIL_GRAY_PTS: [(i32, i32); 27] = [
        (106, 212), (109, 221), (114, 229), (121, 236), (129, 243), (136, 250), (141, 259),
        (142, 282), (139, 291), (135, 300), (130, 309), (124, 317), (118, 325), (111, 332), (104, 339),
        (133, 272), (123, 274), (113, 276), (103, 278), (93, 280), (84, 284),
        (83, 291), (90, 296), (99, 299), (108, 303), (115, 309), (120, 315),
    ];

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

    fn isqrt(n: u32) -> u32 {
        let mut x = n;
        let mut r = 0u32;
        let mut bit = 1u32 << 30;
        while bit > x {
            bit >>= 2;
        }
        while bit != 0 {
            if x >= r + bit {
                x -= r + bit;
                r = (r >> 1) + bit;
            } else {
                r >>= 1;
            }
            bit >>= 2;
        }
        r
    }

    fn blend_px(buf: &mut [u16], w: usize, h: usize, x: i32, y: i32, r: u8, g: u8, b: u8) {
        if x < 0 || y < 0 || x >= w as i32 || y >= h as i32 {
            return;
        }
        let idx = (y as usize) * w + (x as usize);
        let cur = buf[idx];
        let cr = (((cur >> 11) & 0x1F) * 255 / 31) as u8;
        let cg = (((cur >> 5) & 0x3F) * 255 / 63) as u8;
        let cb = ((cur & 0x1F) * 255 / 31) as u8;
        buf[idx] = rgb565(cr.max(r), cg.max(g), cb.max(b));
    }

    /// Subpixel radial OLED dot with smooth quadratic halo falloff (`core_r_x4`, `outer_r_x4` in 1/4 px).
    fn smooth_dot(
        buf: &mut [u16],
        w: usize,
        h: usize,
        cx: i32,
        cy: i32,
        core_r_x4: u32,
        outer_r_x4: u32,
        core_rgb: (u8, u8, u8),
        halo_rgb: (u8, u8, u8),
    ) {
        let rad = ((outer_r_x4 + 3) / 4 + 1) as i32;
        let den = outer_r_x4.saturating_sub(core_r_x4).max(1);
        let den2 = den * den;
        for dy in -rad..=rad {
            for dx in -rad..=rad {
                let d4 = isqrt(((dx * dx + dy * dy) as u32) * 16);
                if d4 <= core_r_x4 {
                    blend_px(buf, w, h, cx + dx, cy + dy, core_rgb.0, core_rgb.1, core_rgb.2);
                } else if d4 < outer_r_x4 {
                    let num = outer_r_x4 - d4;
                    let num2 = num * num;
                    let r = ((halo_rgb.0 as u32 * num2) / den2) as u8;
                    let g = ((halo_rgb.1 as u32 * num2) / den2) as u8;
                    let b = ((halo_rgb.2 as u32 * num2) / den2) as u8;
                    blend_px(buf, w, h, cx + dx, cy + dy, r, g, b);
                }
            }
        }
    }

    #[derive(Clone, Copy, PartialEq, Eq)]
    enum ArrowKind {
        Right,
        Left,
        Straight,
        UTurn,
        Arrive,
    }

    fn render_left_column(kind: ArrowKind) -> &'static [u16] {
        let buf = unsafe { &mut *core::ptr::addr_of_mut!(LEFT_PX) };
        buf.fill(0);
        let ox = LEFT_X as i32;
        let oy = LEFT_Y as i32;
        let arrow_core = (255, 152, 84);
        let arrow_halo = (232, 56, 18);

        match kind {
            ArrowKind::Right | ArrowKind::Arrive => {
                for &(gx, gy) in RIGHT_ARROW_PTS.iter().chain(RIGHT_ARROW_LOWER_WING.iter()) {
                    smooth_dot(buf, LEFT_W, LEFT_H, gx - ox, gy - oy, 8, 22, arrow_core, arrow_halo);
                }
            }
            ArrowKind::Left => {
                // Horizontal mirror around x = 136
                for &(gx, gy) in RIGHT_ARROW_PTS.iter().chain(RIGHT_ARROW_LOWER_WING.iter()) {
                    let mx = 272 - gx;
                    smooth_dot(buf, LEFT_W, LEFT_H, mx - ox, gy - oy, 8, 22, arrow_core, arrow_halo);
                }
            }
            ArrowKind::Straight => {
                for &(gx, gy) in &STRAIGHT_ARROW_PTS {
                    smooth_dot(buf, LEFT_W, LEFT_H, gx - ox, gy - oy, 8, 22, arrow_core, arrow_halo);
                }
            }
            ArrowKind::UTurn => {
                for &(gx, gy) in &UTURN_ARROW_PTS {
                    smooth_dot(buf, LEFT_W, LEFT_H, gx - ox, gy - oy, 8, 22, arrow_core, arrow_halo);
                }
            }
        }

        // Exact 27-dot winding hairpin route trail + bright glowing orange-red live node
        let mirror = matches!(kind, ArrowKind::Left);
        for &(tx, ty) in &TRAIL_GRAY_PTS {
            let gx = if mirror { 256 - tx } else { tx };
            smooth_dot(buf, LEFT_W, LEFT_H, gx - ox, ty - oy, 5, 10, (152, 156, 164), (80, 84, 90));
        }
        let node_x = if mirror { 256 - 144 } else { 144 };
        smooth_dot(buf, LEFT_W, LEFT_H, node_x - ox, 271 - oy, 11, 38, (255, 200, 135), (255, 72, 24));
        buf
    }

    // 6x9 plump Nothing OS dot-matrix glyphs (open oval '0' without slash, exact '2', '5', 'M', etc.)
    fn glyph_6x9(ch: u8) -> ([u8; 9], i32) {
        match ch.to_ascii_uppercase() {
            b'0' => ([0b011110, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b011110], 6),
            b'1' => ([0b000100, 0b001100, 0b010100, 0b000100, 0b000100, 0b000100, 0b000100, 0b000100, 0b011110], 6),
            b'2' => ([0b011110, 0b100001, 0b000001, 0b000001, 0b000110, 0b001000, 0b010000, 0b100000, 0b111111], 6),
            b'3' => ([0b011110, 0b100001, 0b000001, 0b000001, 0b001110, 0b000001, 0b000001, 0b100001, 0b011110], 6),
            b'4' => ([0b000010, 0b000110, 0b001010, 0b010010, 0b100010, 0b111111, 0b000010, 0b000010, 0b000010], 6),
            b'5' => ([0b111111, 0b100000, 0b100000, 0b111110, 0b000001, 0b000001, 0b000001, 0b100001, 0b011110], 6),
            b'6' => ([0b001110, 0b010000, 0b100000, 0b111110, 0b100001, 0b100001, 0b100001, 0b100001, 0b011110], 6),
            b'7' => ([0b111111, 0b000001, 0b000010, 0b000100, 0b001000, 0b010000, 0b010000, 0b010000, 0b010000], 6),
            b'8' => ([0b011110, 0b100001, 0b100001, 0b100001, 0b011110, 0b100001, 0b100001, 0b100001, 0b011110], 6),
            b'9' => ([0b011110, 0b100001, 0b100001, 0b100001, 0b011111, 0b000001, 0b000010, 0b000100, 0b011100], 6),
            b'M' => ([0b100001, 0b110011, 0b101101, 0b101101, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001], 6),
            b'K' => ([0b100001, 0b100010, 0b100100, 0b101000, 0b110000, 0b101000, 0b100100, 0b100010, 0b100001], 6),
            b'F' => ([0b111111, 0b100000, 0b100000, 0b100000, 0b111110, 0b100000, 0b100000, 0b100000, 0b100000], 6),
            b'T' => ([0b111111, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100], 6),
            b'I' => ([0b011110, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b011110], 6),
            b'N' => ([0b100001, 0b110001, 0b101001, 0b101001, 0b100101, 0b100101, 0b100011, 0b100001, 0b100001], 6),
            b'O' => ([0b011110, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b011110], 6),
            b'W' => ([0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b101101, 0b101101, 0b110011, 0b100001], 6),
            b'Y' => ([0b100001, 0b100001, 0b010010, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100, 0b001100], 6),
            b'D' => ([0b111110, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b100001, 0b111110], 6),
            b'.' => ([0, 0, 0, 0, 0, 0, 0, 0b011000, 0b011000], 3),
            b'-' => ([0, 0, 0, 0, 0b011110, 0, 0, 0, 0], 5),
            _ => ([0; 9], 3),
        }
    }

    fn render_dot_distance(text: &str) -> &'static [u16] {
        let buf = unsafe { &mut *core::ptr::addr_of_mut!(DIST_PX) };
        buf.fill(0);

        let bytes = text.as_bytes();
        // Exact 6px pitch for <= 5 chars ("250 M"); 5px pitch for 6..7 chars ("1.4 KM") so it never clips
        let non_space = bytes.iter().filter(|&&b| b != b' ').count();
        let (pitch, core_r4, out_r4, y0) = if non_space <= 4 {
            (6i32, 9u32, 19u32, 8i32)
        } else {
            (5i32, 8u32, 16u32, 12i32)
        };

        let mut cx = 6i32;
        for &ch in bytes.iter().take(7) {
            if ch == b' ' {
                cx += if pitch == 6 { 16 } else { 11 };
                continue;
            }
            let (rows, cols) = glyph_6x9(ch);
            for (r_i, &bits) in rows.iter().enumerate() {
                for c_i in 0..cols {
                    if (bits & (1 << (5 - c_i))) != 0 {
                        smooth_dot(
                            buf,
                            DIST_W,
                            DIST_H,
                            cx + c_i * pitch,
                            y0 + (r_i as i32) * pitch,
                            core_r4,
                            out_r4,
                            (255, 255, 255),
                            (180, 180, 188),
                        );
                    }
                }
            }
            cx += cols * pitch + pitch;
            if cx + 4 * pitch >= DIST_W as i32 {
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

    struct NavState {
        live: bool,
        maneuver: StrBuf<16>,
        distance: StrBuf<16>,
        eta: StrBuf<24>,
        rem: StrBuf<16>,
        instruction: StrBuf<64>,
        arc_pct: i32,
    }

    impl NavState {
        /// Default state shows the exact Nano Banana screen immediately on launch, and updates live from BLE.
        fn default_hero() -> Self {
            let mut s = Self {
                live: false,
                maneuver: StrBuf::new(),
                distance: StrBuf::new(),
                eta: StrBuf::new(),
                rem: StrBuf::new(),
                instruction: StrBuf::new(),
                arc_pct: 100,
            };
            s.maneuver.set("RIGHT");
            s.distance.set("250 M");
            s.eta.set("9 min");
            s.rem.set("1.4 km");
            s.instruction.set("Turn right on\nHigh St.");
            s
        }

        fn apply_frame(&mut self, data: &[u8]) -> bool {
            let tag = json_str(data, b"t");
            if tag == Some("nav_clear") {
                *self = Self::default_hero();
                return true;
            }
            if tag != Some("nav") {
                return false;
            }
            let m = json_str(data, b"m").unwrap_or("RIGHT");
            let d = json_str(data, b"d").unwrap_or("250 M");
            let e = json_str(data, b"e").unwrap_or("9 min");
            let r = json_str(data, b"r").unwrap_or("");
            let instr = json_str(data, b"i").unwrap_or("Turn right on\nHigh St.");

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
            self.arc_pct = 100;
            true
        }

        fn arrow_kind(&self) -> ArrowKind {
            match self.maneuver.as_str() {
                "LEFT" | "L" | "SL" | "S.LEFT" | "SLIGHT_LEFT" => ArrowKind::Left,
                "STRAIGHT" | "S" => ArrowKind::Straight,
                "U-TURN" | "UTURN" | "U" | "RB" => ArrowKind::UTurn,
                "ARRIVE" | "A" => ArrowKind::Arrive,
                _ => ArrowKind::Right,
            }
        }
    }

    struct Ui {
        arc_glow: Obj,
        arc_core: Obj,
        left_img: Option<Obj>,
        dist_img: Option<Obj>,
        instr_lbl: Obj,
        eta_lbl: Obj,
        rem_lbl: Obj,
        stop_btn: Obj,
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
        ] {
            b.style(view, p, 0, 0)?;
        }
        b.style(view, Prop::BgColor, 0, OLED_BLACK)?;
        b.style(view, Prop::BgOpa, 0, 255)?;
        b.flags(view, &[], &[Flag::Scrollable])?;

        // 1. 17 discrete round gray dots along upper-left r=207 curve (195.5..241.0 deg)
        for &(dx, dy) in &UPPER_LEFT_DOTS {
            let dot = b.create(Class::Obj, view)?;
            b.size(dot, 6, 6)?;
            b.align(dot, Align::TopLeft, dx, dy)?;
            zero_box_padding(b, dot)?;
            b.style(dot, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(dot, Prop::BgColor, 0, GRAY_TRACK_DOT)?;
            b.style(dot, Prop::BgOpa, 0, 235)?;
            b.style(dot, Prop::BorderWidth, 0, 0)?;
            b.flags(dot, &[], &[Flag::Clickable, Flag::Scrollable])?;
        }
        // Flush batch early so handle creation never hits 2 KiB buffer ceiling
        b.submit(lv)?;

        // 2. Luminous 258-deg orange-red outer arc (294 deg -> 192 deg, r=207, zero solid background track)
        let arc_glow = b.create(Class::Arc, view)?;
        b.size(arc_glow, 428, 428)?;
        b.align(arc_glow, Align::Center, 0, 0)?;
        style_transparent(b, arc_glow)?;
        for p in [Prop::PadTop, Prop::PadBottom, Prop::PadLeft, Prop::PadRight] {
            b.style(arc_glow, p, stock::INDICATOR, 0)?;
        }
        b.angles(arc_glow, 0, 258, 294)?;
        b.style(arc_glow, Prop::ArcOpa, 0, 0)?;
        b.style(arc_glow, Prop::ArcColor, stock::INDICATOR, ARC_GLOW)?;
        b.style(arc_glow, Prop::ArcOpa, stock::INDICATOR, 115)?;
        b.style(arc_glow, Prop::ArcWidth, stock::INDICATOR, 14)?;
        b.style(arc_glow, Prop::ArcRounded, stock::INDICATOR, 1)?;
        b.style(arc_glow, Prop::BgOpa, stock::KNOB, 0)?;

        let arc_core = b.create(Class::Arc, view)?;
        b.size(arc_core, 420, 420)?;
        b.align(arc_core, Align::Center, 0, 0)?;
        style_transparent(b, arc_core)?;
        for p in [Prop::PadTop, Prop::PadBottom, Prop::PadLeft, Prop::PadRight] {
            b.style(arc_core, p, stock::INDICATOR, 0)?;
        }
        b.angles(arc_core, 0, 258, 294)?;
        b.style(arc_core, Prop::ArcOpa, 0, 0)?;
        b.style(arc_core, Prop::ArcColor, stock::INDICATOR, ARC_CORE)?;
        b.style(arc_core, Prop::ArcOpa, stock::INDICATOR, 255)?;
        b.style(arc_core, Prop::ArcWidth, stock::INDICATOR, 6)?;
        b.style(arc_core, Prop::ArcRounded, stock::INDICATOR, 1)?;
        b.style(arc_core, Prop::BgOpa, stock::KNOB, 0)?;

        // 3. Left unified dot-matrix arrow + winding route trail bitmap (104x236 at 76, 110)
        let left_img = if let Ok(img) = b.image(view) {
            let _ = b.align(img, Align::TopLeft, LEFT_X, LEFT_Y);
            Some(img)
        } else {
            None
        };

        // 4. Right hero 6x9 dot-matrix distance bitmap ("250 M", 200x64 at 198, 134)
        let dist_img = if let Ok(img) = b.image(view) {
            let _ = b.align(img, Align::TopLeft, DIST_X, DIST_Y);
            Some(img)
        } else {
            None
        };

        // 5. Right street instruction ("Turn right on\nHigh St." at 202, 208)
        let instr_lbl = b.create(Class::Label, view)?;
        b.size(instr_lbl, 212, 74)?;
        b.align(instr_lbl, Align::TopLeft, 202, 208)?;
        b.style(instr_lbl, Prop::TextAlign, 0, 1)?; // LEFT
        b.style(instr_lbl, Prop::TextFont, 0, FONT_INSTR as i32)?;
        b.style(instr_lbl, Prop::TextColor, 0, INK_WHITE)?;
        b.style(instr_lbl, Prop::TextLineSpace, 0, 4)?;
        let _ = b.long_mode(instr_lbl, LongMode::Wrap);

        // 6. Right "9 min • 1.4 km" row at (202, 294) using a crisp round LVGL bullet circle
        let meta_row = b.create(Class::Obj, view)?;
        b.size(meta_row, 216, 32)?;
        b.align(meta_row, Align::TopLeft, 202, 294)?;
        style_transparent(b, meta_row)?;
        b.style(meta_row, Prop::PadColumn, 0, 8)?;
        b.flex(meta_row, Flow::Row, FlexAlign::Start, FlexAlign::Center, FlexAlign::Center)?;

        let eta_lbl = b.create(Class::Label, meta_row)?;
        b.style(eta_lbl, Prop::TextFont, 0, FONT_META as i32)?;
        b.style(eta_lbl, Prop::TextColor, 0, INK_WHITE)?;

        let bullet = b.create(Class::Obj, meta_row)?;
        b.size(bullet, 5, 5)?;
        zero_box_padding(b, bullet)?;
        b.style(bullet, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(bullet, Prop::BgColor, 0, INK_WHITE)?;
        b.style(bullet, Prop::BgOpa, 0, 255)?;
        b.style(bullet, Prop::BorderWidth, 0, 0)?;
        b.flags(bullet, &[], &[Flag::Clickable, Flag::Scrollable])?;

        let rem_lbl = b.create(Class::Label, meta_row)?;
        b.style(rem_lbl, Prop::TextFont, 0, FONT_META as i32)?;
        b.style(rem_lbl, Prop::TextColor, 0, META_ORANGE)?;

        // 7. Bottom red "■ STOP" stadium pill (176x60 at TopMid, y=348)
        let stop_btn = b.create(Class::Btn, view)?;
        b.size(stop_btn, 176, 60)?;
        b.align(stop_btn, Align::TopMid, 2, 348)?;
        b.style(stop_btn, Prop::Radius, 0, 30)?;
        b.style(stop_btn, Prop::BgColor, 0, STOP_RED)?;
        b.style(stop_btn, Prop::BgColor, stock::PRESSED, STOP_RED_PRESS)?;
        b.style(stop_btn, Prop::BgOpa, 0, 255)?;
        b.style(stop_btn, Prop::BorderWidth, 0, 0)?;
        zero_box_padding(b, stop_btn)?;
        b.style(stop_btn, Prop::PadColumn, 0, 10)?;
        b.flex(stop_btn, Flow::Row, FlexAlign::Center, FlexAlign::Center, FlexAlign::Center)?;
        b.flags(stop_btn, &[Flag::Clickable], &[Flag::Scrollable])?;
        b.events(stop_btn, &[Ev::Clicked])?;

        let stop_sq = b.create(Class::Obj, stop_btn)?;
        b.size(stop_sq, 14, 14)?;
        zero_box_padding(b, stop_sq)?;
        b.style(stop_sq, Prop::Radius, 0, 2)?;
        b.style(stop_sq, Prop::BgColor, 0, INK_WHITE)?;
        b.style(stop_sq, Prop::BgOpa, 0, 255)?;
        b.style(stop_sq, Prop::BorderWidth, 0, 0)?;
        b.flags(stop_sq, &[], &[Flag::Clickable, Flag::Scrollable])?;

        let stop_lbl = b.create(Class::Label, stop_btn)?;
        b.style(stop_lbl, Prop::TextFont, 0, FONT_META as i32)?;
        b.style(stop_lbl, Prop::TextColor, 0, INK_WHITE)?;
        b.text(stop_lbl, "STOP")?;
        b.flags(stop_lbl, &[], &[Flag::Clickable, Flag::Scrollable])?;

        b.submit(lv)?;

        let mut ui = Ui {
            arc_glow,
            arc_core,
            left_img,
            dist_img,
            instr_lbl,
            eta_lbl,
            rem_lbl,
            stop_btn,
        };
        apply_ui(b, lv, &mut ui, nav)?;
        Ok(ui)
    }

    fn apply_ui(b: &mut Batch, lv: &Lv, ui: &mut Ui, nav: &NavState) -> Result<(), LvError> {
        let left_px = render_left_column(nav.arrow_kind());
        let dist_px = render_dot_distance(nav.distance.as_str());

        let v = nav.arc_pct.clamp(0, 100);
        b.value(ui.arc_glow, v, false)?;
        b.value(ui.arc_core, v, false)?;
        if let Some(img) = ui.left_img {
            let _ = b.set_image(img, left_px, LEFT_W as u16, LEFT_H as u16);
        }
        if let Some(img) = ui.dist_img {
            let _ = b.set_image(img, dist_px, DIST_W as u16, DIST_H as u16);
        }
        b.text(ui.instr_lbl, nav.instruction.as_str())?;
        b.text(ui.eta_lbl, nav.eta.as_str())?;
        b.text(ui.rem_lbl, nav.rem.as_str())?;

        b.submit(lv)
    }

    fn update_widget(api: &Api, nav: &NavState) {
        let mut val = StrBuf::<40>::new();
        let _ = write!(val, "{} · {}", nav.distance.as_str(), nav.eta.as_str());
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

        let mut nav = NavState::default_hero();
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
                        let pat = match nav.arrow_kind() {
                            ArrowKind::Arrive => ALERT,
                            ArrowKind::Right | ArrowKind::Left | ArrowKind::UTurn => DOUBLE,
                            _ => TICK,
                        };
                        motor.play(pat);
                        let _ = apply_ui(&mut b, &lv, &mut ui, &nav);
                        update_widget(api, &nav);
                        api.keep_screen_on(true);
                        awake_until = api.now().wrapping_add(AWAKE_MS);
                        screen_kept = true;
                    }
                }
                LV if ev.y == CLICKED && ev.x == ui.stop_btn.0 as i16 => {
                    motor.play(TICK);
                    let _ = api.send(br#"{"t":"nav_stop"}"#);
                    motor.off();
                    return 0;
                }
                _ => {}
            }
        }
    }
}
