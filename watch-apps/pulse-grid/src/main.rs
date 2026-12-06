//! Pulse Grid — tactile 3x3 LVGL ABI 1.2 memory puzzle for CMF Watch Pro 2.
//! Uses transitions.dev Matrix palette & crisp dirty-rect cell highlights with haptics.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::{Api, BUTTON, LV, PAUSE, RESUME};
    use cmf_wp2_ui::haptic::{DONE, DOUBLE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    const SMALL_FONT: u8 = 1;
    const CLICKED: i16 = 7;

    const CELL_SZ: i32 = 66;
    const CELL_GAP: i32 = 12;
    const GRID_SZ: i32 = CELL_SZ * 3 + CELL_GAP * 2; // 222

    // Exact equal-channel neutral Nothing Watch OS RGB565 palette
    const SURFACE: i32 = 0x2945; // #292929 neutral circular tile
    const SURFACE_PRESSED: i32 = 0x39C7; // #393939
    const INK_PRIMARY: i32 = 0xFFFF; // #FFFFFF pure white
    const INK_MUTED: i32 = 0x8410; // #848484 neutral gray
    const SIGNAL_RED: i32 = 0xFA23; // Nothing/CMF signal red-orange
    const STATUS_OK: i32 = 0xFFFF; // #FFFFFF pure white tap highlight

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

    #[derive(Clone, Copy, PartialEq, Eq)]
    enum Phase {
        ShowOn,
        ShowGap,
        Input,
        GameOver,
    }

    struct Game {
        rng: u32,
        seq: [u8; 32],
        level: usize,
        best: u16,
        show_idx: usize,
        input_idx: usize,
        phase: Phase,
        next_at: u32,
        lit_cell: Option<usize>,
        lit_col: i32,
    }

    impl Game {
        fn new(seed: u32, best: u16) -> Self {
            let mut g = Self {
                rng: seed | 1,
                seq: [0; 32],
                level: 1,
                best,
                show_idx: 0,
                input_idx: 0,
                phase: Phase::ShowGap,
                next_at: 0,
                lit_cell: None,
                lit_col: INK_PRIMARY,
            };
            g.start_round(seed);
            g
        }

        fn next_rand(&mut self) -> u8 {
            self.rng ^= self.rng << 13;
            self.rng ^= self.rng >> 17;
            self.rng ^= self.rng << 5;
            (self.rng % 9) as u8
        }

        fn start_round(&mut self, now: u32) {
            if self.level == 1 {
                self.seq[0] = self.next_rand();
            } else if self.level <= 32 {
                self.seq[self.level - 1] = self.next_rand();
            }
            self.show_idx = 0;
            self.input_idx = 0;
            self.phase = Phase::ShowGap;
            self.lit_cell = None;
            self.next_at = now.wrapping_add(360);
        }

        fn restart(&mut self, now: u32) {
            self.level = 1;
            self.start_round(now);
        }
    }

    struct Ui {
        hdr_lbl: Obj,
        sub_lbl: Obj,
        cells: [Obj; 9],
        last_colors: [i32; 9],
    }

    fn build_ui(b: &mut Batch, lv: &Lv) -> Result<Ui, LvError> {
        stock::theme(b)?;

        let view = b.create(Class::Obj, ROOT)?;
        b.size(view, stock::SCREEN, stock::SCREEN)?;
        b.align(view, Align::Center, 0, 0)?;
        style_transparent_container(b, view)?;

        let hdr_lbl = b.create(Class::Label, view)?;
        b.size(hdr_lbl, 300, CONTENT)?;
        b.align(hdr_lbl, Align::TopMid, 0, 80)?;
        b.style(hdr_lbl, Prop::TextAlign, 0, 2)?;
        b.style(hdr_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
        b.text(hdr_lbl, "Level 1 · Watch")?;

        let grid = b.create(Class::Obj, view)?;
        b.size(grid, GRID_SZ, GRID_SZ)?;
        b.align(grid, Align::TopMid, 0, 124)?;
        style_transparent_container(b, grid)?;

        let mut cells = [ROOT; 9];
        for i in 0..9 {
            let col = (i % 3) as i32;
            let row = (i / 3) as i32;
            let btn = b.create(Class::Btn, grid)?;
            b.size(btn, CELL_SZ, CELL_SZ)?;
            b.align(
                btn,
                Align::TopLeft,
                (col * (CELL_SZ + CELL_GAP)) as i16,
                (row * (CELL_SZ + CELL_GAP)) as i16,
            )?;
            zero_box_padding(b, btn)?;
            b.style(btn, Prop::BgColor, 0, SURFACE)?;
            b.style(btn, Prop::BgColor, stock::PRESSED, SURFACE_PRESSED)?;
            b.style(btn, Prop::BgOpa, 0, 255)?;
            b.style(btn, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(btn, Prop::BorderWidth, 0, 0)?;
            b.flags(btn, &[], &[Flag::Scrollable])?;
            b.events(btn, &[Ev::Clicked])?;
            cells[i] = btn;
            if i == 4 {
                b.submit(lv)?;
            }
        }

        let sub_lbl = b.create(Class::Label, view)?;
        b.size(sub_lbl, 260, CONTENT)?;
        b.align(sub_lbl, Align::TopMid, 0, 368)?;
        b.style(sub_lbl, Prop::TextAlign, 0, 2)?;
        b.style(sub_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(sub_lbl, Prop::TextColor, 0, INK_MUTED)?;
        b.text(sub_lbl, "Best 0")?;

        b.submit(lv)?;
        Ok(Ui {
            hdr_lbl,
            sub_lbl,
            cells,
            last_colors: [SURFACE; 9],
        })
    }

    fn sync_ui(b: &mut Batch, lv: &Lv, ui: &mut Ui, g: &Game) -> Result<(), LvError> {
        let (phase_txt, hdr_col) = match g.phase {
            Phase::ShowOn | Phase::ShowGap => ("Watch", INK_PRIMARY),
            Phase::Input => ("Your turn", INK_PRIMARY),
            Phase::GameOver => ("Tap to retry", SIGNAL_RED),
        };
        let mut hdr = StrBuf::<32>::new();
        if g.phase == Phase::GameOver {
            let _ = write!(hdr, "{}", phase_txt);
        } else {
            let _ = write!(hdr, "Level {} · {}", g.level, phase_txt);
        }
        b.style(ui.hdr_lbl, Prop::TextColor, 0, hdr_col)?;
        b.text(ui.hdr_lbl, hdr.as_str())?;

        let mut best_s = StrBuf::<20>::new();
        let _ = write!(best_s, "Best {}", g.best);
        b.style(ui.sub_lbl, Prop::TextColor, 0, INK_MUTED)?;
        b.text(ui.sub_lbl, best_s.as_str())?;

        for i in 0..9 {
            let want = if g.lit_cell == Some(i) { g.lit_col } else { SURFACE };
            if want != ui.last_colors[i] {
                b.style(ui.cells[i], Prop::BgColor, 0, want)?;
                ui.last_colors[i] = want;
            }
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

        let best = load_best(api);
        let mut g = Game::new(api.now(), best);
        let mut ui = match build_ui(&mut b, &lv) {
            Ok(u) => u,
            Err(_) => return -3,
        };
        let _ = sync_ui(&mut b, &lv, &mut ui, &g);

        let mut w = StrBuf::<32>::new();
        let _ = write!(w, "Pulse Grid\nBest: Level {}", best);
        api.widget("Pulse Grid", w.as_str());

        let mut motor = Motor::new(api);
        api.keep_screen_on(true);

        loop {
            motor.update();
            let now = api.now();
            if matches!(g.phase, Phase::ShowOn | Phase::ShowGap)
                && (now.wrapping_sub(g.next_at) as i32) >= 0
            {
                match g.phase {
                    Phase::ShowGap => {
                        if g.show_idx < g.level.min(32) {
                            g.lit_cell = Some(g.seq[g.show_idx] as usize);
                            g.lit_col = INK_PRIMARY;
                            g.phase = Phase::ShowOn;
                            g.next_at = now.wrapping_add(340);
                            motor.play(TICK);
                        } else {
                            g.lit_cell = None;
                            g.phase = Phase::Input;
                        }
                    }
                    Phase::ShowOn => {
                        g.lit_cell = None;
                        g.show_idx += 1;
                        g.phase = Phase::ShowGap;
                        g.next_at = now.wrapping_add(160);
                    }
                    _ => {}
                }
                let _ = sync_ui(&mut b, &lv, &mut ui, &g);
            } else if g.phase == Phase::Input
                && g.lit_cell.is_some()
                && (now.wrapping_sub(g.next_at) as i32) >= 0
            {
                g.lit_cell = None;
                let _ = sync_ui(&mut b, &lv, &mut ui, &g);
            }

            let wait = motor.wait().unwrap_or(80).min(80).max(1);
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
                    }
                    RESUME => api.keep_screen_on(true),
                    LV if ev.y == CLICKED => {
                        let h = ev.x as u16;
                        if let Some(idx) = ui.cells.iter().position(|c| c.0 == h) {
                            let t = api.now();
                            if g.phase == Phase::GameOver {
                                g.restart(t);
                                motor.play(TICK);
                                let _ = sync_ui(&mut b, &lv, &mut ui, &g);
                            } else if g.phase == Phase::Input {
                                if idx as u8 == g.seq[g.input_idx] {
                                    g.lit_cell = Some(idx);
                                    g.lit_col = STATUS_OK;
                                    g.next_at = t.wrapping_add(180);
                                    g.input_idx += 1;
                                    if g.input_idx >= g.level.min(32) {
                                        if g.level as u16 > g.best {
                                            g.best = g.level as u16;
                                            let _ = api.save(&g.best.to_le_bytes());
                                            let mut w2 = StrBuf::<32>::new();
                                            let _ = write!(w2, "Pulse Grid\nBest: Level {}", g.best);
                                            api.widget("Pulse Grid", w2.as_str());
                                        }
                                        g.level = (g.level + 1).min(32);
                                        g.start_round(t);
                                        motor.play(DONE);
                                    } else {
                                        motor.play(TICK);
                                    }
                                } else {
                                    g.lit_cell = Some(idx);
                                    g.lit_col = SIGNAL_RED;
                                    g.phase = Phase::GameOver;
                                    motor.play(DOUBLE);
                                }
                                let _ = sync_ui(&mut b, &lv, &mut ui, &g);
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
