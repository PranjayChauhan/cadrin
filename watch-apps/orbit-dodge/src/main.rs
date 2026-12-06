//! Orbit Dodge — flicker-free LVGL ABI 1.2 radial survival game for CMF Watch Pro 2.
//! Tap anywhere or turn the crown to flip orbit direction and dodge incoming orbital nodes.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::{Api, BUTTON, CROWN, PAUSE, RESUME, TOUCH_DOWN};
    use cmf_wp2_ui::haptic::{DONE, DOUBLE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    const SMALL_FONT: u8 = 1;
    const HERO_FONT: u8 = 2;
    const FRAME_MS: u32 = 33;

    const CENTER_X: i32 = 233;
    const CENTER_Y: i32 = 248;
    const TRACK_R: i32 = 132;
    const PLAYER_SZ: i32 = 24;
    const HAZARD_SZ: i32 = 18;
    const STEPS: i32 = 64; // 64-entry LUT around the circle (no libm needed)

    // cos(2*pi*i/64) * 256
    const COS_LUT: [i16; 64] = [
        256, 255, 251, 245, 237, 226, 213, 198, 181, 162, 142, 121, 98, 74, 50, 25,
        0, -25, -50, -74, -98, -121, -142, -162, -181, -198, -213, -226, -237, -245, -251, -255,
        -256, -255, -251, -245, -237, -226, -213, -198, -181, -162, -142, -121, -98, -74, -50, -25,
        0, 25, 50, 74, 98, 121, 142, 162, 181, 198, 213, 226, 237, 245, 251, 255,
    ];

    const TRACK_BORDER: i32 = 0x4208; // #424242 neutral track rail
    const INK_PRIMARY: i32 = 0xFFFF; // #FFFFFF pure white
    const INK_MUTED: i32 = 0x8410; // #848484 neutral muted gray
    const SIGNAL_RED: i32 = 0xFA23; // Nothing/CMF signal red-orange

    struct StrBuf<const N: usize> {
        buf: [u8; N],
        len: usize,
    }
    impl<const N: usize> StrBuf<N> {
        const fn new() -> Self {
            Self { buf: [0; N], len: 0 }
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

    fn orbit_xy(angle_q4: i32, sz: i32) -> (i16, i16) {
        let idx = ((angle_q4 >> 4).rem_euclid(STEPS)) as usize;
        let cos_v = COS_LUT[idx] as i32;
        let sin_v = COS_LUT[(idx + 48) % 64] as i32;
        let x = CENTER_X + (TRACK_R * cos_v) / 256 - sz / 2;
        let y = CENTER_Y + (TRACK_R * sin_v) / 256 - sz / 2;
        (x as i16, y as i16)
    }

    fn style_transparent_container(b: &mut Batch, obj: Obj) -> Result<(), LvError> {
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
        b.flags(obj, &[], &[Flag::Scrollable])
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

    struct Game {
        player_ang: i32, // fixed-point q4 in 0..64*16
        dir: i32,
        hazards: [i32; 2],
        h_vel: [i32; 2],
        ticks: u32,
        score: u16,
        best: u16,
        over: bool,
    }

    impl Game {
        fn new(best: u16) -> Self {
            Self {
                player_ang: 0,
                dir: 1,
                hazards: [24 << 4, 44 << 4],
                h_vel: [-10, 8],
                ticks: 0,
                score: 0,
                best,
                over: false,
            }
        }
        fn restart(&mut self) {
            self.player_ang = 0;
            self.dir = 1;
            self.hazards = [24 << 4, 44 << 4];
            self.h_vel = [-10, 8];
            self.ticks = 0;
            self.score = 0;
            self.over = false;
        }
        fn step(&mut self) -> u8 {
            if self.over {
                return 0;
            }
            let wrap = STEPS << 4;
            let p_speed = 14 + ((self.score as i32) / 15).min(8);
            self.player_ang = (self.player_ang + self.dir * p_speed).rem_euclid(wrap);

            for i in 0..2 {
                self.hazards[i] = (self.hazards[i] + self.h_vel[i]).rem_euclid(wrap);
                let mut d = (self.player_ang - self.hazards[i]).abs();
                if d > wrap / 2 {
                    d = wrap - d;
                }
                if d < 36 {
                    self.over = true;
                    if self.score > self.best {
                        self.best = self.score;
                    }
                    return 2;
                }
            }

            self.ticks = self.ticks.wrapping_add(1);
            if self.ticks % 10 == 0 {
                self.score = self.score.saturating_add(1);
                return 1;
            }
            0
        }
    }

    struct Ui {
        player: Obj,
        hazards: [Obj; 2],
        score_lbl: Obj,
        sub_lbl: Obj,
        last_score: u16,
        last_over: bool,
    }

    fn build_ui(b: &mut Batch, lv: &Lv, g: &Game) -> Result<Ui, LvError> {
        stock::theme(b)?;

        let view = b.create(Class::Obj, ROOT)?;
        b.size(view, stock::SCREEN, stock::SCREEN)?;
        b.align(view, Align::Center, 0, 0)?;
        style_transparent_container(b, view)?;
        b.knob(view)?;

        // Concentric neutral orbital track ring (y_top = 116, clear of top clock)
        let track = b.create(Class::Obj, view)?;
        b.size(track, TRACK_R * 2, TRACK_R * 2)?;
        b.align(track, Align::Center, 0, 15)?;
        b.style(track, Prop::BgOpa, 0, 0)?;
        b.style(track, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(track, Prop::BorderColor, 0, TRACK_BORDER)?;
        b.style(track, Prop::BorderWidth, 0, 2)?;
        b.flags(track, &[], &[Flag::Scrollable, Flag::Clickable])?;

        // Transparent inner hub floating cleanly on pure #000000
        let hub = b.create(Class::Obj, view)?;
        b.size(hub, 168, 168)?;
        b.align(hub, Align::Center, 0, 15)?;
        b.style(hub, Prop::BgOpa, 0, 0)?;
        b.style(hub, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(hub, Prop::BorderWidth, 0, 0)?;
        b.flags(hub, &[], &[Flag::Scrollable, Flag::Clickable])?;

        let score_lbl = b.create(Class::Label, hub)?;
        b.size(score_lbl, 160, CONTENT)?;
        b.align(score_lbl, Align::Center, 0, -14)?;
        b.style(score_lbl, Prop::TextAlign, 0, 2)?;
        b.style(score_lbl, Prop::TextFont, 0, HERO_FONT as i32)?;
        b.style(score_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
        b.text(score_lbl, "000")?;

        let sub_lbl = b.create(Class::Label, hub)?;
        b.size(sub_lbl, 160, CONTENT)?;
        b.align(sub_lbl, Align::Center, 0, 28)?;
        b.style(sub_lbl, Prop::TextAlign, 0, 2)?;
        b.style(sub_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(sub_lbl, Prop::TextColor, 0, INK_MUTED)?;
        let mut bl = StrBuf::<20>::new();
        let _ = write!(bl, "Best {}", g.best);
        b.text(sub_lbl, bl.as_str())?;

        // Player blip (Signal Red)
        let (px, py) = orbit_xy(g.player_ang, PLAYER_SZ);
        let player = b.create(Class::Obj, view)?;
        b.size(player, PLAYER_SZ, PLAYER_SZ)?;
        b.align(player, Align::TopLeft, px, py)?;
        b.style(player, Prop::BgColor, 0, SIGNAL_RED)?;
        b.style(player, Prop::BgOpa, 0, 255)?;
        b.style(player, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(player, Prop::BorderWidth, 0, 0)?;
        b.flags(player, &[], &[Flag::Scrollable, Flag::Clickable])?;

        let mut hazards = [ROOT; 2];
        for i in 0..2 {
            let (hx, hy) = orbit_xy(g.hazards[i], HAZARD_SZ);
            let h = b.create(Class::Obj, view)?;
            b.size(h, HAZARD_SZ, HAZARD_SZ)?;
            b.align(h, Align::TopLeft, hx, hy)?;
            b.style(h, Prop::BgColor, 0, INK_PRIMARY)?;
            b.style(h, Prop::BgOpa, 0, 255)?;
            b.style(h, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(h, Prop::BorderWidth, 0, 0)?;
            b.flags(h, &[], &[Flag::Scrollable, Flag::Clickable])?;
            hazards[i] = h;
        }

        b.submit(lv)?;
        Ok(Ui {
            player,
            hazards,
            score_lbl,
            sub_lbl,
            last_score: 0,
            last_over: false,
        })
    }

    fn sync_ui(b: &mut Batch, lv: &Lv, ui: &mut Ui, g: &Game) -> Result<(), LvError> {
        let (px, py) = orbit_xy(g.player_ang, PLAYER_SZ);
        b.align(ui.player, Align::TopLeft, px, py)?;
        for i in 0..2 {
            let (hx, hy) = orbit_xy(g.hazards[i], HAZARD_SZ);
            b.align(ui.hazards[i], Align::TopLeft, hx, hy)?;
        }
        if g.score != ui.last_score {
            let mut s = StrBuf::<8>::new();
            let _ = write!(s, "{:03}", g.score);
            b.text(ui.score_lbl, s.as_str())?;
            ui.last_score = g.score;
        }
        if g.over != ui.last_over {
            if g.over {
                b.style(ui.sub_lbl, Prop::TextColor, 0, SIGNAL_RED)?;
                b.text(ui.sub_lbl, "Tap retry")?;
            } else {
                b.style(ui.sub_lbl, Prop::TextColor, 0, INK_MUTED)?;
                let mut bl = StrBuf::<20>::new();
                let _ = write!(bl, "Best {}", g.best);
                b.text(ui.sub_lbl, bl.as_str())?;
            }
            ui.last_over = g.over;
        }
        b.submit(lv)
    }

    fn load_best(api: &Api) -> u16 {
        let mut buf = [0u8; 4];
        if api.load(&mut buf) >= 2 {
            u16::from_le_bytes([buf[0], buf[1]])
        } else {
            0
        }
    }

    fn main(api: &'static Api) -> i32 {
        let Some(lv) = api.lv() else { return -95 };
        let Some(mut b) = Batch::new() else { return -1 };

        if stock::font(&mut b).and_then(|_| b.submit(&lv)).is_err() {
            return -2;
        }
        let _ = b.font(SMALL_FONT, StockFont::F24M).and_then(|_| b.submit(&lv));
        let _ = b.font(HERO_FONT, StockFont::F48M).and_then(|_| b.submit(&lv));

        let best = load_best(api);
        let mut g = Game::new(best);
        let mut ui = match build_ui(&mut b, &lv, &g) {
            Ok(u) => u,
            Err(_) => return -3,
        };
        let mut w = StrBuf::<32>::new();
        let _ = write!(w, "Orbit Dodge\nBest: {}", best);
        api.widget("Orbit Dodge", w.as_str());

        let mut motor = Motor::new(api);
        let mut last_tick = api.now();
        api.keep_screen_on(true);

        loop {
            motor.update();
            let now = api.now();
            let elapsed = now.wrapping_sub(last_tick);
            let frame_wait = if g.over {
                200
            } else {
                FRAME_MS.saturating_sub(elapsed).max(1)
            };
            let wait = motor.wait().map_or(frame_wait, |m| m.min(frame_wait)).max(1);

            if let Some(ev) = api.event(wait) {
                match ev.kind {
                    BUTTON => break,
                    PAUSE => {
                        motor.off();
                        api.keep_screen_on(false);
                        if !paused(api) {
                            break;
                        }
                        api.keep_screen_on(true);
                        last_tick = api.now();
                    }
                    RESUME => {
                        api.keep_screen_on(true);
                        last_tick = api.now();
                    }
                    TOUCH_DOWN | CROWN => {
                        if g.over {
                            g.restart();
                            motor.play(TICK);
                            let _ = sync_ui(&mut b, &lv, &mut ui, &g);
                        } else {
                            g.dir = -g.dir;
                            motor.play(TICK);
                        }
                    }
                    _ => {}
                }
            }

            let now2 = api.now();
            if now2.wrapping_sub(last_tick) >= FRAME_MS {
                last_tick = now2;
                let fx = g.step();
                if fx == 2 {
                    motor.play(DOUBLE);
                    let _ = api.save(&g.best.to_le_bytes());
                    let mut w2 = StrBuf::<32>::new();
                    let _ = write!(w2, "Orbit Dodge\nBest: {}", g.best);
                    api.widget("Orbit Dodge", w2.as_str());
                } else if fx == 1 && g.score % 10 == 0 {
                    motor.play(DONE);
                }
                let _ = sync_ui(&mut b, &lv, &mut ui, &g);
            }
        }
        motor.off();
        api.keep_screen_on(false);
        0
    }
}
