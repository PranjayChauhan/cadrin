//! Vector Nav — official Nothing Watch OS style Google Maps turn-by-turn watch app (ABI 1.2 LVGL).
//! Pure #000000 canvas, 64x64 dot-matrix maneuver bitmaps, zero rings or card borders,
//! Nothing signal-red ETA indicator dot, and chunky #292929 Sync pill.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::{Api, BUTTON, LV, MESSAGE, MSG_MAX, PAUSE, RESUME};
    use cmf_wp2_ui::haptic::{ALERT, DOUBLE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::bitmaps!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    use bitmaps::{
        ARROW_ARRIVE, ARROW_LEFT, ARROW_RIGHT, ARROW_STRAIGHT, ARROW_UTURN, NAV_PIN,
    };

    const SMALL_FONT: u8 = 1;
    const HERO_FONT: u8 = 2;
    const CLICKED: i16 = 7;
    const AWAKE_MS: u32 = 20_000;

    // Exact equal-channel neutral Nothing Watch OS RGB565 palette
    const NOTHING_PILL: i32 = 0x2945; // #292929 neutral charcoal
    const NOTHING_PRESSED: i32 = 0x39C7; // #393939
    const NOTHING_DOT: i32 = 0x4208; // #424242 muted dot
    const NOTHING_MUTED: i32 = 0x8410; // #848484 neutral muted
    const NOTHING_BODY: i32 = 0xC618; // #C6C6C6 neutral light silver
    const NOTHING_WHITE: i32 = 0xFFFF; // #FFFFFF pure white
    const NOTHING_RED: i32 = 0xFA23; // Nothing/CMF signal red-orange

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
        instruction: StrBuf<64>,
    }

    impl NavState {
        fn standby() -> Self {
            let mut s = Self {
                live: false,
                maneuver: StrBuf::new(),
                distance: StrBuf::new(),
                eta: StrBuf::new(),
                instruction: StrBuf::new(),
            };
            s.maneuver.set("STANDBY");
            s.distance.set("Maps");
            s.eta.set("Open Google Maps");
            s.instruction.set("Start navigation on phone to mirror live turns");
            s
        }

        fn apply_frame(&mut self, data: &[u8]) -> bool {
            if json_str(data, b"t") != Some("nav") {
                return false;
            }
            let m = json_str(data, b"m").unwrap_or("STRAIGHT");
            let d = json_str(data, b"d").unwrap_or("Now");
            let e = json_str(data, b"e").unwrap_or("--");
            let instr = json_str(data, b"i").unwrap_or("Continue ahead");

            self.live = true;
            self.maneuver.set(m);
            self.distance.set(d);
            self.eta.set(e);
            self.instruction.set(instr);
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

    struct Ui {
        arrow_img: Option<Obj>,
        dist_lbl: Obj,
        instr_lbl: Obj,
        eta_dot: Obj,
        eta_lbl: Obj,
        sync_btn: Obj,
        last_kind: Option<ArrowKind>,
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
        b.flags(view, &[], &[Flag::Scrollable])?;

        // 64x64 Nothing dot-matrix maneuver glyph cleanly below clock (y = 78)
        let arrow_img = if let Ok(img) = b.image(view) {
            let _ = b.align(img, Align::TopMid, 0, 78);
            Some(img)
        } else {
            None
        };

        // Bold pure-white distance hero (y = 152)
        let dist_lbl = b.create(Class::Label, view)?;
        b.size(dist_lbl, 320, CONTENT)?;
        b.align(dist_lbl, Align::TopMid, 0, 152)?;
        b.style(dist_lbl, Prop::TextAlign, 0, 2)?;
        b.style(dist_lbl, Prop::TextFont, 0, HERO_FONT as i32)?;
        b.style(dist_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;

        // Clean borderless wrapped street instruction (y = 216, zero card box)
        let instr_lbl = b.create(Class::Label, view)?;
        b.size(instr_lbl, 328, 68)?;
        b.align(instr_lbl, Align::TopMid, 0, 216)?;
        b.style(instr_lbl, Prop::TextAlign, 0, 2)?;
        b.style(instr_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(instr_lbl, Prop::TextColor, 0, NOTHING_BODY)?;
        let _ = b.long_mode(instr_lbl, LongMode::Wrap);

        // Nothing red dot + ETA line (y = 294)
        let eta_row = b.create(Class::Obj, view)?;
        b.size(eta_row, 340, 32)?;
        b.align(eta_row, Align::TopMid, 0, 294)?;
        style_transparent(b, eta_row)?;
        b.style(eta_row, Prop::PadColumn, 0, 10)?;
        b.flex(eta_row, Flow::Row, FlexAlign::Center, FlexAlign::Center, FlexAlign::Center)?;

        let eta_dot = b.create(Class::Obj, eta_row)?;
        b.size(eta_dot, 10, 10)?;
        b.style(eta_dot, Prop::BgColor, 0, NOTHING_DOT)?;
        b.style(eta_dot, Prop::BgOpa, 0, 255)?;
        b.style(eta_dot, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(eta_dot, Prop::BorderWidth, 0, 0)?;
        b.flags(eta_dot, &[], &[Flag::Scrollable, Flag::Clickable])?;

        let eta_lbl = b.create(Class::Label, eta_row)?;
        b.size(eta_lbl, CONTENT, CONTENT)?;
        b.style(eta_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(eta_lbl, Prop::TextColor, 0, NOTHING_MUTED)?;

        b.submit(lv)?;

        // Chunky official-style borderless #292929 Sync pill (y = 352)
        let sync_btn = b.create(Class::Btn, view)?;
        b.size(sync_btn, 188, 56)?;
        b.align(sync_btn, Align::TopMid, 0, 352)?;
        zero_box_padding(b, sync_btn)?;
        b.style(sync_btn, Prop::BgColor, 0, NOTHING_PILL)?;
        b.style(sync_btn, Prop::BgColor, stock::PRESSED, NOTHING_PRESSED)?;
        b.style(sync_btn, Prop::BgOpa, 0, 255)?;
        b.style(sync_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(sync_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(sync_btn, &[], &[Flag::Scrollable])?;
        b.events(sync_btn, &[Ev::Clicked])?;

        let sync_lbl = b.create(Class::Label, sync_btn)?;
        b.align(sync_lbl, Align::Center, 0, 0)?;
        b.style(sync_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(sync_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;
        b.text(sync_lbl, "Sync")?;

        b.submit(lv)?;
        let mut ui = Ui {
            arrow_img,
            dist_lbl,
            instr_lbl,
            eta_dot,
            eta_lbl,
            sync_btn,
            last_kind: None,
        };
        render(b, lv, &mut ui, nav)?;
        Ok(ui)
    }

    fn render(b: &mut Batch, lv: &Lv, ui: &mut Ui, nav: &NavState) -> Result<(), LvError> {
        let kind = nav.arrow_kind();
        if ui.last_kind != Some(kind) {
            if let Some(img) = ui.arrow_img {
                let bm = match kind {
                    ArrowKind::Right => &ARROW_RIGHT,
                    ArrowKind::Left => &ARROW_LEFT,
                    ArrowKind::Straight => &ARROW_STRAIGHT,
                    ArrowKind::UTurn => &ARROW_UTURN,
                    ArrowKind::Arrive => &ARROW_ARRIVE,
                    ArrowKind::Standby => &NAV_PIN,
                };
                let _ = b.set_image(img, bm.px, bm.w, bm.h);
            }
            ui.last_kind = Some(kind);
        }

        b.text(ui.dist_lbl, nav.distance.as_str())?;
        b.text(ui.instr_lbl, nav.instruction.as_str())?;

        let mut eta_line = StrBuf::<32>::new();
        if nav.live {
            let _ = write!(eta_line, "{}", nav.eta.as_str());
            b.style(ui.eta_dot, Prop::BgColor, 0, NOTHING_RED)?;
            b.style(ui.eta_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;
        } else {
            let _ = write!(eta_line, "{}", nav.eta.as_str());
            b.style(ui.eta_dot, Prop::BgColor, 0, NOTHING_DOT)?;
            b.style(ui.eta_lbl, Prop::TextColor, 0, NOTHING_MUTED)?;
        }
        b.text(ui.eta_lbl, eta_line.as_str())?;
        b.submit(lv)
    }

    fn main(api: &'static Api) -> i32 {
        let Some(lv) = api.lv() else { return -95 };
        let Some(mut b) = Batch::new() else { return -1 };

        if stock::font(&mut b).and_then(|_| b.submit(&lv)).is_err() {
            return -2;
        }
        let _ = b.font(SMALL_FONT, StockFont::F24M).and_then(|_| b.submit(&lv));
        let _ = b.font(HERO_FONT, StockFont::F48M).and_then(|_| b.submit(&lv));

        let mut nav = NavState::standby();
        let mut ui = match build_ui(&mut b, &lv, &nav) {
            Ok(u) => u,
            Err(_) => return -3,
        };
        api.widget("Vector Nav", "Maps standby\nOpen Google Maps");
        let _ = api.send(b"{\"t\":\"nav_ready\"}");

        let mut motor = Motor::new(api);
        let mut awake_until: Option<u32> = None;
        let mut msg = [0u8; MSG_MAX];
        loop {
            let now = api.now();
            motor.update();
            if awake_until.is_some_and(|t| after(now, t)) {
                api.keep_screen_on(false);
                awake_until = None;
            }
            let wait = motor.wait().unwrap_or(500).min(500).max(1);
            if let Some(ev) = api.event(wait) {
                match ev.kind {
                    BUTTON => break,
                    PAUSE => {
                        motor.off();
                        api.keep_screen_on(false);
                        awake_until = None;
                        if !paused(api) {
                            break;
                        }
                        let _ = api.send(b"{\"t\":\"nav_sync\"}");
                    }
                    RESUME => {
                        let _ = api.send(b"{\"t\":\"nav_sync\"}");
                    }
                    LV => {
                        if ev.x as u16 == ui.sync_btn.0 && ev.y == CLICKED {
                            motor.play(TICK);
                            let _ = api.send(b"{\"t\":\"nav_sync\"}");
                        }
                    }
                    MESSAGE => {
                        while let Some(raw) = api.recv(&mut msg) {
                            if nav.apply_frame(raw) {
                                api.keep_screen_on(true);
                                awake_until = Some(api.now().wrapping_add(AWAKE_MS));
                                let _ = render(&mut b, &lv, &mut ui, &nav);
                                if nav.maneuver.as_str() == "ARRIVE" {
                                    motor.play(ALERT);
                                } else {
                                    motor.play(DOUBLE);
                                }
                                let mut w = StrBuf::<40>::new();
                                let _ = write!(w, "{}\n{}", nav.distance.as_str(), nav.maneuver.as_str());
                                api.widget("Vector Nav", w.as_str());
                            }
                        }
                    }
                    _ => {}
                }
            }
        }
        motor.off();
        api.keep_screen_on(false);
        0
    }
}
