//! Raster Pong — flicker-free ABI 1.2 LVGL arcade paddle duel for CMF Watch Pro 2.
//! Uses native LVGL dirty-rectangle object positioning (matching OpenCode's smooth rendering)
//! with zero full-screen clears, rotary crown + touch paddle control, and centered 466x466 layout.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::{Api, BUTTON, CROWN, LV, PAUSE, RESUME, TOUCH_DOWN};
    use cmf_wp2_ui::haptic::{DONE, DOUBLE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    const SMALL_FONT: u8 = 1;
    const CLICKED: i16 = 7;

    // Centered arena inside 466x466 circular glass (inscribed safe box)
    const ARENA_W: i32 = 332;
    const ARENA_H: i32 = 212;
    const ARENA_TOP_Y: i32 = 122;

    const PAD_W: i32 = 10;
    const PAD_H: i32 = 58;
    const PAD_INSET: i32 = 14;
    const PAD_L_X: i32 = PAD_INSET;
    const PAD_R_X: i32 = ARENA_W - PAD_INSET - PAD_W;
    const BALL_SZ: i32 = 14;
    const WALL_PAD: i32 = 6;

    // 30 Hz LVGL dirty-rect frame cadence: silky smooth on watch UI thread with zero flicker
    const FRAME_MS: u32 = 33;
    const WIN_SCORE: u8 = 7;

    // Exact equal-channel neutral Nothing Watch OS RGB565 palette
    const SURFACE_PILL: i32 = 0x2945; // #292929 neutral charcoal CTA pill
    const SURFACE_PRESSED: i32 = 0x39C7; // #393939
    const NET_COL: i32 = 0x4208; // #424242 dot-matrix net & subtle rails
    const INK_PRIMARY: i32 = 0xFFFF; // #FFFFFF pure white
    const INK_MUTED: i32 = 0x8410; // #848484 neutral gray
    const SIGNAL_RED: i32 = 0xFA23; // Nothing/CMF signal red-orange
    const STATUS_OK: i32 = 0xFFFF; // Pure white win banner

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

    fn zero_box_padding(b: &mut Batch, obj: Obj) -> Result<(), LvError> {
        for p in [Prop::PadTop, Prop::PadBottom, Prop::PadLeft, Prop::PadRight] {
            b.style(obj, p, 0, 0)?;
        }
        Ok(())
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
        // Fixed point x16 relative to arena (0..ARENA_W, 0..ARENA_H)
        ball_x: i32,
        ball_y: i32,
        vx: i32,
        vy: i32,
        player_y: i32,
        cpu_y: i32,
        p_score: u8,
        c_score: u8,
        best_wins: u16,
        over: bool,
        serve_ticks: u8,
    }

    impl Game {
        fn new(best_wins: u16) -> Self {
            let mid_y = (ARENA_H - PAD_H) / 2;
            let mut g = Self {
                ball_x: 0,
                ball_y: 0,
                vx: 0,
                vy: 0,
                player_y: mid_y,
                cpu_y: mid_y,
                p_score: 0,
                c_score: 0,
                best_wins,
                over: false,
                serve_ticks: 14,
            };
            g.reset_ball(true);
            g
        }

        fn reset_ball(&mut self, toward_cpu: bool) {
            self.ball_x = ((ARENA_W - BALL_SZ) / 2) << 4;
            self.ball_y = ((ARENA_H - BALL_SZ) / 2) << 4;
            // Tuned for 30 Hz step (~6.5 px/frame initial speed)
            self.vx = if toward_cpu { 104 } else { -104 };
            self.vy = if (self.p_score + self.c_score) & 1 == 0 { 54 } else { -54 };
            self.serve_ticks = 14;
        }

        fn restart(&mut self) {
            self.p_score = 0;
            self.c_score = 0;
            self.over = false;
            self.player_y = (ARENA_H - PAD_H) / 2;
            self.cpu_y = self.player_y;
            self.reset_ball(true);
        }

        fn move_player(&mut self, dy: i32) {
            self.player_y = (self.player_y + dy).clamp(WALL_PAD, ARENA_H - PAD_H - WALL_PAD);
        }

        fn set_player_screen_y(&mut self, screen_y: i32) {
            let local_y = screen_y - ARENA_TOP_Y - PAD_H / 2;
            self.player_y = local_y.clamp(WALL_PAD, ARENA_H - PAD_H - WALL_PAD);
        }

        /// Advance one 30 Hz physics tick. Returns 0 = normal, 1 = bounce, 2 = score, 3 = match over.
        fn step(&mut self) -> u8 {
            if self.over {
                return 0;
            }
            if self.serve_ticks > 0 {
                self.serve_ticks -= 1;
                return 0;
            }

            self.ball_x += self.vx;
            self.ball_y += self.vy;

            let bx = self.ball_x >> 4;
            let by = self.ball_y >> 4;

            let mut fx = 0u8;
            if by <= WALL_PAD {
                self.ball_y = WALL_PAD << 4;
                self.vy = self.vy.abs();
                fx = 1;
            } else if by + BALL_SZ >= ARENA_H - WALL_PAD {
                self.ball_y = (ARENA_H - WALL_PAD - BALL_SZ) << 4;
                self.vy = -self.vy.abs();
                fx = 1;
            }

            // Responsive, beatable CPU paddle tracking
            let cpu_center = self.cpu_y + PAD_H / 2;
            let ball_center = by + BALL_SZ / 2;
            let cpu_speed = 5 + ((self.p_score as i32) / 3).min(3);
            if ball_center < cpu_center - 5 {
                self.cpu_y -= cpu_speed;
            } else if ball_center > cpu_center + 5 {
                self.cpu_y += cpu_speed;
            }
            self.cpu_y = self.cpu_y.clamp(WALL_PAD, ARENA_H - PAD_H - WALL_PAD);

            // Player paddle collision (left)
            if self.vx < 0
                && bx <= PAD_L_X + PAD_W
                && bx + BALL_SZ >= PAD_L_X
                && by + BALL_SZ >= self.player_y
                && by <= self.player_y + PAD_H
            {
                self.ball_x = (PAD_L_X + PAD_W) << 4;
                let speed = (self.vx.abs() + 8).min(196);
                self.vx = speed;
                let offset = (by + BALL_SZ / 2) - (self.player_y + PAD_H / 2);
                self.vy = (offset * 4).clamp(-144, 144);
                return 1;
            }

            // CPU paddle collision (right)
            if self.vx > 0
                && bx + BALL_SZ >= PAD_R_X
                && bx <= PAD_R_X + PAD_W
                && by + BALL_SZ >= self.cpu_y
                && by <= self.cpu_y + PAD_H
            {
                self.ball_x = (PAD_R_X - BALL_SZ) << 4;
                let speed = (self.vx.abs() + 6).min(184);
                self.vx = -speed;
                let offset = (by + BALL_SZ / 2) - (self.cpu_y + PAD_H / 2);
                self.vy = (offset * 4).clamp(-136, 136);
                return 1;
            }

            // Scoring
            if bx < 2 {
                self.c_score = self.c_score.saturating_add(1);
                if self.c_score >= WIN_SCORE {
                    self.over = true;
                    return 3;
                }
                self.reset_ball(false);
                return 2;
            }
            if bx + BALL_SZ > ARENA_W - 2 {
                self.p_score = self.p_score.saturating_add(1);
                if self.p_score >= WIN_SCORE {
                    self.over = true;
                    self.best_wins = self.best_wins.saturating_add(1);
                    return 3;
                }
                self.reset_ball(true);
                return 2;
            }

            fx
        }
    }

    struct Ui {
        score_lbl: Obj,
        pad_l: Obj,
        pad_r: Obj,
        ball: Obj,
        banner_box: Obj,
        banner_lbl: Obj,
        footer_btn: Obj,
        footer_lbl: Obj,
        // Dirty-check cache so LVGL only redraws moved/changed objects
        last_bx: i16,
        last_by: i16,
        last_py: i16,
        last_cy: i16,
        last_ps: u8,
        last_cs: u8,
        last_over: bool,
        last_wins: u16,
    }

    fn build_ui(b: &mut Batch, lv: &Lv, game: &Game) -> Result<Ui, LvError> {
        stock::theme(b)?;

        // Centered 466x466 root container; receives CROWN events via b.knob(view)
        let view = b.create(Class::Obj, ROOT)?;
        b.size(view, stock::SCREEN, stock::SCREEN)?;
        b.align(view, Align::Center, 0, 0)?;
        style_transparent_container(b, view)?;
        b.knob(view)?;

        // Top score readout safely below watch clock (y = 80)
        let score_lbl = b.create(Class::Label, view)?;
        b.size(score_lbl, 260, CONTENT)?;
        b.align(score_lbl, Align::TopMid, 0, 80)?;
        b.style(score_lbl, Prop::TextAlign, 0, 2)?;
        b.style(score_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
        b.text(score_lbl, "0  :  0")?;

        // Centered pure #000000 arena (332x212 at y = 122) with thin top/bottom rails
        let arena = b.create(Class::Obj, view)?;
        b.size(arena, ARENA_W, ARENA_H)?;
        b.align(arena, Align::TopMid, 0, ARENA_TOP_Y as i16)?;
        zero_box_padding(b, arena)?;
        b.style(arena, Prop::BgOpa, 0, 0)?;
        b.style(arena, Prop::Radius, 0, 0)?;
        b.style(arena, Prop::BorderWidth, 0, 0)?;
        b.flags(arena, &[], &[Flag::Scrollable, Flag::Clickable])?;

        for rail_align in [Align::TopMid, Align::BottomMid] {
            let rail = b.create(Class::Obj, arena)?;
            b.size(rail, ARENA_W - 24, 2)?;
            b.align(rail, rail_align, 0, 0)?;
            b.style(rail, Prop::BgColor, 0, NET_COL)?;
            b.style(rail, Prop::BgOpa, 0, 255)?;
            b.style(rail, Prop::BorderWidth, 0, 0)?;
            b.flags(rail, &[], &[Flag::Scrollable, Flag::Clickable])?;
        }

        // 9-dot circular Nothing dot-matrix center net
        for i in 0..9 {
            let seg = b.create(Class::Obj, arena)?;
            b.size(seg, 6, 6)?;
            b.align(seg, Align::TopMid, 0, (12 + i * 22) as i16)?;
            b.style(seg, Prop::BgColor, 0, NET_COL)?;
            b.style(seg, Prop::BgOpa, 0, 255)?;
            b.style(seg, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(seg, Prop::BorderWidth, 0, 0)?;
            b.flags(seg, &[], &[Flag::Scrollable, Flag::Clickable])?;
            if i == 4 {
                b.submit(lv)?;
            }
        }
        b.submit(lv)?;

        // Left player paddle (white pill)
        let pad_l = b.create(Class::Obj, arena)?;
        b.size(pad_l, PAD_W, PAD_H)?;
        b.align(pad_l, Align::TopLeft, PAD_L_X as i16, game.player_y as i16)?;
        b.style(pad_l, Prop::BgColor, 0, INK_PRIMARY)?;
        b.style(pad_l, Prop::BgOpa, 0, 255)?;
        b.style(pad_l, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(pad_l, Prop::BorderWidth, 0, 0)?;
        b.flags(pad_l, &[], &[Flag::Scrollable, Flag::Clickable])?;

        // Right CPU paddle (silver pill)
        let pad_r = b.create(Class::Obj, arena)?;
        b.size(pad_r, PAD_W, PAD_H)?;
        b.align(pad_r, Align::TopLeft, PAD_R_X as i16, game.cpu_y as i16)?;
        b.style(pad_r, Prop::BgColor, 0, INK_MUTED)?;
        b.style(pad_r, Prop::BgOpa, 0, 255)?;
        b.style(pad_r, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(pad_r, Prop::BorderWidth, 0, 0)?;
        b.flags(pad_r, &[], &[Flag::Scrollable, Flag::Clickable])?;

        // Signal Red circular ball
        let bx = (game.ball_x >> 4) as i16;
        let by = (game.ball_y >> 4) as i16;
        let ball = b.create(Class::Obj, arena)?;
        b.size(ball, BALL_SZ, BALL_SZ)?;
        b.align(ball, Align::TopLeft, bx, by)?;
        b.style(ball, Prop::BgColor, 0, SIGNAL_RED)?;
        b.style(ball, Prop::BgOpa, 0, 255)?;
        b.style(ball, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(ball, Prop::BorderWidth, 0, 0)?;
        b.flags(ball, &[], &[Flag::Scrollable, Flag::Clickable])?;

        // Match-over overlay pill inside arena (hidden during active play)
        let banner_box = b.create(Class::Obj, arena)?;
        b.size(banner_box, 200, 60)?;
        b.align(banner_box, Align::Center, 0, 0)?;
        zero_box_padding(b, banner_box)?;
        b.style(banner_box, Prop::BgColor, 0, SURFACE_PILL)?;
        b.style(banner_box, Prop::BgOpa, 0, 255)?;
        b.style(banner_box, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(banner_box, Prop::BorderWidth, 0, 0)?;
        b.flags(banner_box, &[Flag::Hidden], &[Flag::Scrollable, Flag::Clickable])?;

        let banner_lbl = b.create(Class::Label, banner_box)?;
        b.align(banner_lbl, Align::Center, 0, 0)?;
        b.style(banner_lbl, Prop::TextColor, 0, STATUS_OK)?;
        b.text(banner_lbl, "You win")?;

        // Chunky neutral #292929 footer pill
        let footer_btn = b.create(Class::Btn, view)?;
        b.size(footer_btn, 192, 54)?;
        b.align(footer_btn, Align::TopMid, 0, 354)?;
        zero_box_padding(b, footer_btn)?;
        b.style(footer_btn, Prop::BgColor, 0, SURFACE_PILL)?;
        b.style(footer_btn, Prop::BgColor, stock::PRESSED, SURFACE_PRESSED)?;
        b.style(footer_btn, Prop::BgOpa, 0, 255)?;
        b.style(footer_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(footer_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(footer_btn, &[], &[Flag::Scrollable])?;
        b.events(footer_btn, &[Ev::Clicked])?;

        let footer_lbl = b.create(Class::Label, footer_btn)?;
        b.align(footer_lbl, Align::Center, 0, 0)?;
        b.style(footer_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(footer_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
        let mut ftr = StrBuf::<24>::new();
        let _ = write!(ftr, "Wins {}", game.best_wins);
        b.text(footer_lbl, ftr.as_str())?;

        b.submit(lv)?;

        Ok(Ui {
            score_lbl,
            pad_l,
            pad_r,
            ball,
            banner_box,
            banner_lbl,
            footer_btn,
            footer_lbl,
            last_bx: bx,
            last_by: by,
            last_py: game.player_y as i16,
            last_cy: game.cpu_y as i16,
            last_ps: game.p_score,
            last_cs: game.c_score,
            last_over: game.over,
            last_wins: game.best_wins,
        })
    }

    fn sync_ui(b: &mut Batch, lv: &Lv, ui: &mut Ui, game: &Game) -> Result<(), LvError> {
        let mut dirty = false;
        let bx = (game.ball_x >> 4) as i16;
        let by = (game.ball_y >> 4) as i16;
        let py = game.player_y as i16;
        let cy = game.cpu_y as i16;

        if bx != ui.last_bx || by != ui.last_by {
            b.align(ui.ball, Align::TopLeft, bx, by)?;
            ui.last_bx = bx;
            ui.last_by = by;
            dirty = true;
        }
        if py != ui.last_py {
            b.align(ui.pad_l, Align::TopLeft, PAD_L_X as i16, py)?;
            ui.last_py = py;
            dirty = true;
        }
        if cy != ui.last_cy {
            b.align(ui.pad_r, Align::TopLeft, PAD_R_X as i16, cy)?;
            ui.last_cy = cy;
            dirty = true;
        }
        if game.p_score != ui.last_ps || game.c_score != ui.last_cs {
            let mut hdr = StrBuf::<20>::new();
            let _ = write!(hdr, "{}  :  {}", game.p_score, game.c_score);
            b.text(ui.score_lbl, hdr.as_str())?;
            ui.last_ps = game.p_score;
            ui.last_cs = game.c_score;
            dirty = true;
        }
        if game.over != ui.last_over || game.best_wins != ui.last_wins {
            if game.over {
                let won = game.p_score >= WIN_SCORE;
                b.flags(ui.banner_box, &[], &[Flag::Hidden])?;
                b.style(
                    ui.banner_lbl,
                    Prop::TextColor,
                    0,
                    if won { STATUS_OK } else { SIGNAL_RED },
                )?;
                b.text(ui.banner_lbl, if won { "You win" } else { "Cpu wins" })?;
                b.style(ui.footer_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
                b.text(ui.footer_lbl, "Tap retry")?;
            } else {
                b.flags(ui.banner_box, &[Flag::Hidden], &[])?;
                let mut ftr = StrBuf::<24>::new();
                let _ = write!(ftr, "Wins {}", game.best_wins);
                b.style(ui.footer_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
                b.text(ui.footer_lbl, ftr.as_str())?;
            }
            ui.last_over = game.over;
            ui.last_wins = game.best_wins;
            dirty = true;
        }

        if dirty {
            b.submit(lv)?;
        }
        Ok(())
    }

    fn load_best(api: &Api) -> u16 {
        let mut buf = [0u8; 4];
        if api.load(&mut buf) >= 2 {
            u16::from_le_bytes([buf[0], buf[1]])
        } else {
            0
        }
    }

    fn save_best(api: &Api, wins: u16) {
        let _ = api.save(&wins.to_le_bytes());
    }

    fn main(api: &'static Api) -> i32 {
        let Some(lv) = api.lv() else { return -95 };
        let Some(mut b) = Batch::new() else { return -1 };

        if stock::font(&mut b).and_then(|_| b.submit(&lv)).is_err() {
            return -2;
        }
        let _ = b.font(SMALL_FONT, StockFont::F24M).and_then(|_| b.submit(&lv));

        let best = load_best(api);
        let mut game = Game::new(best);
        let mut ui = match build_ui(&mut b, &lv, &game) {
            Ok(u) => u,
            Err(_) => return -3,
        };

        let mut motor = Motor::new(api);
        let mut last_tick = api.now();
        api.keep_screen_on(true);

        let mut w = StrBuf::<32>::new();
        let _ = write!(w, "Arcade Pong\nWins: {}", best);
        api.widget("Raster Pong", w.as_str());

        loop {
            motor.update();
            let now = api.now();
            let elapsed = now.wrapping_sub(last_tick);
            let frame_wait = if game.over {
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
                    CROWN => {
                        if game.over {
                            game.restart();
                            motor.play(TICK);
                        } else {
                            game.move_player(ev.delta as i32 * 22);
                        }
                    }
                    TOUCH_DOWN => {
                        if game.over {
                            game.restart();
                            motor.play(TICK);
                        } else {
                            game.set_player_screen_y(ev.y as i32);
                        }
                    }
                    LV => {
                        if ev.x as u16 == ui.footer_btn.0 && ev.y == CLICKED {
                            game.restart();
                            motor.play(TICK);
                        }
                    }
                    _ => {}
                }
            }

            let now2 = api.now();
            if now2.wrapping_sub(last_tick) >= FRAME_MS {
                last_tick = now2;
                let fx = game.step();
                match fx {
                    1 => motor.play(TICK),
                    2 => motor.play(DOUBLE),
                    3 => {
                        motor.play(DONE);
                        save_best(api, game.best_wins);
                        let mut w2 = StrBuf::<32>::new();
                        let _ = write!(w2, "Arcade Pong\nWins: {}", game.best_wins);
                        api.widget("Raster Pong", w2.as_str());
                    }
                    _ => {}
                }
                let _ = sync_ui(&mut b, &lv, &mut ui, &game);
            }
        }

        motor.off();
        api.keep_screen_on(false);
        0
    }
}
