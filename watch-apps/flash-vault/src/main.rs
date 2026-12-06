//! Flash Vault — official Nothing Watch OS style 9 MB NAND storage inspector (ABI 1.2 LVGL).
//! Pure #000000 canvas with floating dot-matrix slot indicator (2x8 circular dots),
//! Nothing signal-red telemetry, chunky #292929 Refresh pill, and clean neutral list rows.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::storage::{Filesystem, InstalledApp, Storage};
    use cmf_wp2_app::{Api, BUTTON, LV, PAUSE, RESUME};
    use cmf_wp2_ui::haptic::{DONE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    const SMALL_FONT: u8 = 1;
    const CLICKED: i16 = 7;
    const ROW_W: i32 = 340;

    // Exact equal-channel neutral Nothing Watch OS RGB565 palette
    const SURFACE_DARK: i32 = 0x18C3; // #181818 neutral obsidian
    const NOTHING_PILL: i32 = 0x2945; // #292929 neutral charcoal CTA pill
    const NOTHING_PRESSED: i32 = 0x39C7; // #393939
    const NOTHING_DOT: i32 = 0x4208; // #424242 free dot-matrix slot
    const NOTHING_MUTED: i32 = 0x8410; // #848484 secondary gray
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

    fn fmt_mb_x100<const N: usize>(mb_x100: u64) -> StrBuf<N> {
        let mut s = StrBuf::new();
        let _ = write!(s, "{}.{:02}", mb_x100 / 100, mb_x100 % 100);
        s
    }

    fn bytes_to_mb_x100(bytes: u32) -> u64 {
        ((bytes as u64).saturating_mul(100).saturating_add(524_288)) / 1_048_576
    }

    fn bytes_to_kb(bytes: u32) -> u32 {
        bytes.saturating_add(512) / 1024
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

    struct Snapshot {
        supported: bool,
        fs: Filesystem,
        total_slots: u8,
        apps: [Option<InstalledApp>; 16],
        app_count: usize,
        part_count: u8,
        flash_dev0_bytes: u32,
    }

    impl Snapshot {
        fn query(api: &Api) -> Self {
            let mut snap = Self {
                supported: false,
                fs: Filesystem::default(),
                total_slots: 16,
                apps: [None; 16],
                app_count: 0,
                part_count: 0,
                flash_dev0_bytes: 0,
            };
            if let Ok(st) = Storage::open(api) {
                snap.supported = true;
                if let Ok(caps) = st.capabilities() {
                    snap.total_slots = caps.app_slots.clamp(1, 16);
                }
                if let Ok(fs) = st.filesystem() {
                    snap.fs = fs;
                }
                if let Ok(pc) = st.partition_count() {
                    snap.part_count = pc;
                    let mut dev0_sum: u32 = 0;
                    for i in 0..pc {
                        if let Ok(p) = st.partition(i) {
                            if p.device == 0 {
                                dev0_sum = dev0_sum.saturating_add(p.allocated);
                            }
                        }
                    }
                    snap.flash_dev0_bytes = dev0_sum;
                }
                for slot in 0..snap.total_slots {
                    if let Ok(Some(app)) = st.installed_app(slot) {
                        snap.apps[snap.app_count] = Some(app);
                        snap.app_count += 1;
                    }
                }
            }
            snap
        }
    }

    struct UiHandles {
        page: Obj,
        usage_lbl: Obj,
        dots: [Obj; 16],
        summary_lbl: Obj,
        detail_lbl: Obj,
        refresh_btn: Obj,
        list_box: Obj,
    }

    fn push_widget(api: &Api, snap: &Snapshot) {
        if !snap.supported {
            api.widget("Flash Vault", "Storage v1\nUnavailable");
            return;
        }
        let free_mb = fmt_mb_x100::<12>(bytes_to_mb_x100(snap.fs.free));
        let mut val = StrBuf::<40>::new();
        let _ = write!(val, "{} MB free\n{}/{} slots", free_mb.as_str(), snap.app_count, snap.total_slots);
        api.widget("Flash Vault", val.as_str());
    }

    fn build_screen(b: &mut Batch, lv: &Lv, snap: &Snapshot) -> Result<UiHandles, LvError> {
        stock::theme(b)?;
        let (page, _bar) = stock::page(b)?;
        b.align(page, Align::Center, 0, 0)?;
        b.style(page, Prop::PadTop, 0, 82)?;
        b.style(page, Prop::PadBottom, 0, 110)?;
        b.style(page, Prop::PadRow, 0, 14)?;
        b.flex(
            page,
            Flow::Column,
            FlexAlign::Start,
            FlexAlign::Center,
            FlexAlign::Center,
        )?;

        // Clean borderless Title Case heading floating on #000000
        let title_lbl = b.create(Class::Label, page)?;
        b.size(title_lbl, ROW_W, CONTENT)?;
        b.style(title_lbl, Prop::TextAlign, 0, 2)?;
        b.style(title_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;
        b.text(title_lbl, "App NAND")?;

        // Signal-red usage fraction matching Nothing Calories / Stand headers
        let usage_lbl = b.create(Class::Label, page)?;
        b.size(usage_lbl, ROW_W, CONTENT)?;
        b.style(usage_lbl, Prop::TextAlign, 0, 2)?;
        b.style(usage_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(usage_lbl, Prop::TextColor, 0, NOTHING_RED)?;

        // 2x8 Nothing dot-matrix slot indicator directly on #000000
        let dot_grid = b.create(Class::Obj, page)?;
        b.size(dot_grid, 222, 46)?;
        zero_box_padding(b, dot_grid)?;
        b.style(dot_grid, Prop::BgOpa, 0, 0)?;
        b.style(dot_grid, Prop::BorderWidth, 0, 0)?;
        b.flags(dot_grid, &[], &[Flag::Scrollable, Flag::Clickable])?;

        b.submit(lv)?;

        let mut dots = [ROOT; 16];
        for i in 0..16usize {
            let col = (i % 8) as i16;
            let row = (i / 8) as i16;
            let dot = b.create(Class::Obj, dot_grid)?;
            b.size(dot, 14, 14)?;
            b.align(dot, Align::TopLeft, col * 29 + 2, row * 28 + 2)?;
            b.style(dot, Prop::BgColor, 0, NOTHING_DOT)?;
            b.style(dot, Prop::BgOpa, 0, 255)?;
            b.style(dot, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(dot, Prop::BorderWidth, 0, 0)?;
            b.flags(dot, &[], &[Flag::Scrollable, Flag::Clickable])?;
            dots[i] = dot;
            if i % 6 == 5 || i == 15 {
                b.submit(lv)?;
            }
        }

        // Muted neutral summary
        let summary_lbl = b.create(Class::Label, page)?;
        b.size(summary_lbl, ROW_W, CONTENT)?;
        b.style(summary_lbl, Prop::TextAlign, 0, 2)?;
        b.style(summary_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(summary_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;
        let _ = b.long_mode(summary_lbl, LongMode::Dot);

        // Exact SDK + hardware flash partition breakdown
        let detail_lbl = b.create(Class::Label, page)?;
        b.size(detail_lbl, ROW_W, CONTENT)?;
        b.style(detail_lbl, Prop::TextAlign, 0, 2)?;
        b.style(detail_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(detail_lbl, Prop::TextColor, 0, NOTHING_MUTED)?;
        let _ = b.long_mode(detail_lbl, LongMode::Wrap);

        // Chunky official-style #292929 borderless Refresh pill
        let refresh_btn = b.create(Class::Btn, page)?;
        b.size(refresh_btn, 196, 56)?;
        zero_box_padding(b, refresh_btn)?;
        b.style(refresh_btn, Prop::BgColor, 0, NOTHING_PILL)?;
        b.style(refresh_btn, Prop::BgColor, stock::PRESSED, NOTHING_PRESSED)?;
        b.style(refresh_btn, Prop::BgOpa, 0, 255)?;
        b.style(refresh_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(refresh_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(refresh_btn, &[], &[Flag::Scrollable])?;
        b.events(refresh_btn, &[Ev::Clicked])?;

        let btn_lbl = b.create(Class::Label, refresh_btn)?;
        b.align(btn_lbl, Align::Center, 0, 0)?;
        b.style(btn_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(btn_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;
        b.text(btn_lbl, "Refresh")?;

        let list_box = b.create(Class::Obj, page)?;
        b.size(list_box, ROW_W, CONTENT)?;
        zero_box_padding(b, list_box)?;
        b.style(list_box, Prop::BorderWidth, 0, 0)?;
        b.style(list_box, Prop::BgOpa, 0, 0)?;
        b.style(list_box, Prop::PadRow, 0, 8)?;
        b.flex(list_box, Flow::Column, FlexAlign::Start, FlexAlign::Center, FlexAlign::Center)?;
        b.flags(list_box, &[], &[Flag::Scrollable])?;

        b.submit(lv)?;

        let mut ui = UiHandles {
            page,
            usage_lbl,
            dots,
            summary_lbl,
            detail_lbl,
            refresh_btn,
            list_box,
        };
        update_values(b, lv, &mut ui, snap)?;
        Ok(ui)
    }

    fn update_values(b: &mut Batch, lv: &Lv, ui: &mut UiHandles, snap: &Snapshot) -> Result<(), LvError> {
        if snap.supported {
            // Consistent rounded MB math so used + free == total identically
            let tot_x100 = bytes_to_mb_x100(snap.fs.total);
            let free_x100 = bytes_to_mb_x100(snap.fs.free).min(tot_x100);
            let used_x100 = tot_x100.saturating_sub(free_x100);

            let used_s = fmt_mb_x100::<12>(used_x100);
            let tot_s = fmt_mb_x100::<12>(tot_x100);
            let free_s = fmt_mb_x100::<12>(free_x100);

            let mut u_line = StrBuf::<32>::new();
            let _ = write!(u_line, "{} / {} MB used", used_s.as_str(), tot_s.as_str());
            b.text(ui.usage_lbl, u_line.as_str())?;

            let mut sum_s = StrBuf::<44>::new();
            let _ = write!(
                sum_s,
                "{} MB free · {}/{} slots",
                free_s.as_str(),
                snap.app_count,
                snap.total_slots
            );
            b.text(ui.summary_lbl, sum_s.as_str())?;

            let apps_kb = bytes_to_kb(snap.fs.apps);
            let ldr_kb = bytes_to_kb(snap.fs.loader);
            let data_kb = bytes_to_kb(snap.fs.app_data.saturating_add(snap.fs.widgets));
            let mut det_s = StrBuf::<72>::new();
            if snap.flash_dev0_bytes > 0 {
                let flash_mb = fmt_mb_x100::<12>(bytes_to_mb_x100(snap.flash_dev0_bytes));
                let _ = write!(
                    det_s,
                    "Apps {} KB · Loader {} KB\nFlash {} MB · {} parts",
                    apps_kb, ldr_kb, flash_mb.as_str(), snap.part_count
                );
            } else {
                let _ = write!(
                    det_s,
                    "Apps {} KB · Loader {} KB\nData {} KB",
                    apps_kb, ldr_kb, data_kb
                );
            }
            b.text(ui.detail_lbl, det_s.as_str())?;

            for i in 0..16usize {
                let occupied = i < snap.app_count;
                let within_cap = i < (snap.total_slots as usize);
                let col = if occupied {
                    NOTHING_RED
                } else if within_cap {
                    NOTHING_DOT
                } else {
                    0x2104
                };
                b.style(ui.dots[i], Prop::BgColor, 0, col)?;
                if i % 8 == 7 {
                    b.submit(lv)?;
                }
            }
        } else {
            b.text(ui.usage_lbl, "-- / -- MB")?;
            b.text(ui.summary_lbl, "Storage service unavailable")?;
            b.text(ui.detail_lbl, "Update watch stub to v10+")?;
            for i in 0..16usize {
                b.style(ui.dots[i], Prop::BgColor, 0, NOTHING_DOT)?;
                if i % 8 == 7 {
                    b.submit(lv)?;
                }
            }
        }
        b.submit(lv)?;

        b.del(ui.list_box)?;
        let list_box = b.create(Class::Obj, ui.page)?;
        b.size(list_box, ROW_W, CONTENT)?;
        zero_box_padding(b, list_box)?;
        b.style(list_box, Prop::BorderWidth, 0, 0)?;
        b.style(list_box, Prop::BgOpa, 0, 0)?;
        b.style(list_box, Prop::PadRow, 0, 8)?;
        b.flex(list_box, Flow::Column, FlexAlign::Start, FlexAlign::Center, FlexAlign::Center)?;
        b.flags(list_box, &[], &[Flag::Scrollable])?;
        ui.list_box = list_box;
        b.submit(lv)?;

        if snap.app_count == 0 {
            let empty = b.create(Class::Label, ui.list_box)?;
            b.size(empty, ROW_W - 24, CONTENT)?;
            b.style(empty, Prop::TextAlign, 0, 2)?;
            b.style(empty, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(empty, Prop::TextColor, 0, NOTHING_MUTED)?;
            b.text(empty, "No installed app slots")?;
            b.submit(lv)?;
            return Ok(());
        }

        for (i, maybe_app) in snap.apps.iter().take(snap.app_count).enumerate() {
            let Some(app) = maybe_app else { continue };
            let row = b.create(Class::Obj, ui.list_box)?;
            b.size(row, ROW_W, 60)?;
            zero_box_padding(b, row)?;
            b.style(row, Prop::BgColor, 0, SURFACE_DARK)?;
            b.style(row, Prop::BgColor, stock::PRESSED, NOTHING_PILL)?;
            b.style(row, Prop::BgOpa, 0, 255)?;
            b.style(row, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(row, Prop::BorderWidth, 0, 0)?;
            b.flags(row, &[], &[Flag::Scrollable])?;

            let slot_dot = b.create(Class::Obj, row)?;
            b.size(slot_dot, 8, 8)?;
            b.align(slot_dot, Align::LeftMid, 18, 0)?;
            b.style(slot_dot, Prop::BgColor, 0, NOTHING_RED)?;
            b.style(slot_dot, Prop::BgOpa, 0, 255)?;
            b.style(slot_dot, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(slot_dot, Prop::BorderWidth, 0, 0)?;
            b.flags(slot_dot, &[], &[Flag::Scrollable, Flag::Clickable])?;

            let name_lbl = b.create(Class::Label, row)?;
            b.size(name_lbl, 200, CONTENT)?;
            b.align(name_lbl, Align::LeftMid, 38, 0)?;
            b.style(name_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(name_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;
            let _ = b.long_mode(name_lbl, LongMode::Dot);
            b.text(name_lbl, app.name())?;

            let ver_lbl = b.create(Class::Label, row)?;
            b.align(ver_lbl, Align::RightMid, -18, 0)?;
            b.style(ver_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(ver_lbl, Prop::TextColor, 0, NOTHING_MUTED)?;
            let mut vl = StrBuf::<12>::new();
            let _ = write!(vl, "v{}", app.version);
            b.text(ver_lbl, vl.as_str())?;

            if i % 2 == 1 || i + 1 == snap.app_count {
                b.submit(lv)?;
            }
        }
        Ok(())
    }

    fn main(api: &'static Api) -> i32 {
        let Some(lv) = api.lv() else { return -95 };
        let Some(mut b) = Batch::new() else { return -1 };

        if stock::font(&mut b).and_then(|_| b.submit(&lv)).is_err() {
            return -2;
        }
        let _ = b.font(SMALL_FONT, StockFont::F24M).and_then(|_| b.submit(&lv));

        let mut snap = Snapshot::query(api);
        push_widget(api, &snap);

        let mut ui = match build_screen(&mut b, &lv, &snap) {
            Ok(ui) => ui,
            Err(_) => return -3,
        };

        let mut motor = Motor::new(api);
        loop {
            motor.update();
            let wait = motor.wait().unwrap_or(u32::MAX).max(1);
            let Some(ev) = api.event(wait) else { continue };
            match ev.kind {
                BUTTON => break,
                PAUSE => {
                    motor.off();
                    if !paused(api) {
                        break;
                    }
                }
                LV => {
                    if ev.x as u16 == ui.refresh_btn.0 && ev.y == CLICKED {
                        motor.play(TICK);
                        snap = Snapshot::query(api);
                        push_widget(api, &snap);
                        if update_values(&mut b, &lv, &mut ui, &snap).is_ok() {
                            motor.play(DONE);
                        }
                    }
                }
                _ => {}
            }
        }
        motor.off();
        0
    }
}
