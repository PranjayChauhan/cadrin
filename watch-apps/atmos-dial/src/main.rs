//! Atmos Dial — official Nothing Watch OS style weather dial (ABI 1.2 LVGL).
//! Pure #000000 OLED black with dot-matrix weather glyphs, Title Case typography,
//! borderless 3-column stat row, and chunky #292929 Sync pill.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::{Api, BUTTON, LV, MESSAGE, MSG_MAX, PAUSE, RESUME};
    use cmf_wp2_ui::haptic::{DONE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::bitmaps!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    use bitmaps::{CLOUD, MOON, RAIN, SUN};

    const SMALL_FONT: u8 = 1;
    const HERO_FONT: u8 = 2;
    const CLICKED: i16 = 7;

    // Exact equal-channel neutral Nothing Watch OS RGB565 palette
    const NOTHING_PILL: i32 = 0x2945; // #292929 neutral charcoal
    const NOTHING_PRESSED: i32 = 0x39C7; // #393939
    const NOTHING_MUTED: i32 = 0x8410; // #848484 neutral gray
    const NOTHING_WHITE: i32 = 0xFFFF; // #FFFFFF pure white
    const NOTHING_RED: i32 = 0xFA23; // Nothing/CMF signal red-orange

    #[derive(Clone, Copy, PartialEq, Eq)]
    enum WxGlyph {
        Sun,
        Cloud,
        Rain,
        Moon,
    }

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

    fn contains_ci(haystack: &str, needle: &[u8]) -> bool {
        let h = haystack.as_bytes();
        if needle.len() > h.len() {
            return false;
        }
        for start in 0..=h.len() - needle.len() {
            let mut ok = true;
            for j in 0..needle.len() {
                if h[start + j].to_ascii_lowercase() != needle[j] {
                    ok = false;
                    break;
                }
            }
            if ok {
                return true;
            }
        }
        false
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
        b.flags(obj, &[], &[Flag::Scrollable, Flag::Clickable])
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
                        j += 1;
                    }
                    return core::str::from_utf8(&raw[start..j]).ok();
                }
            }
            i += 1;
        }
        None
    }

    fn json_int(raw: &[u8], key: &[u8]) -> Option<i32> {
        let mut i = 0;
        while i + key.len() + 3 < raw.len() {
            if raw[i] == b'"'
                && raw[i + 1..i + 1 + key.len()] == *key
                && raw[i + 1 + key.len()] == b'"'
            {
                let mut j = i + 2 + key.len();
                while j < raw.len() && (raw[j] == b' ' || raw[j] == b':') {
                    j += 1;
                }
                let mut neg = false;
                if j < raw.len() && raw[j] == b'-' {
                    neg = true;
                    j += 1;
                }
                let start = j;
                let mut val: i32 = 0;
                while j < raw.len() && raw[j].is_ascii_digit() {
                    val = val.saturating_mul(10).saturating_add((raw[j] - b'0') as i32);
                    j += 1;
                }
                if j > start {
                    return Some(if neg { -val } else { val });
                }
            }
            i += 1;
        }
        None
    }

    struct WeatherState {
        loc: StrBuf<24>,
        temp_c: i32,
        feels_c: i32,
        precip: i32,
        wind_kmh: i32,
        cond: StrBuf<24>,
    }

    impl WeatherState {
        fn glyph(&self) -> WxGlyph {
            let c = self.cond.as_str();
            if contains_ci(c, b"rain")
                || contains_ci(c, b"shower")
                || contains_ci(c, b"storm")
                || contains_ci(c, b"drizzle")
                || contains_ci(c, b"thunder")
            {
                WxGlyph::Rain
            } else if contains_ci(c, b"cloud")
                || contains_ci(c, b"overcast")
                || contains_ci(c, b"fog")
                || contains_ci(c, b"mist")
                || contains_ci(c, b"haze")
            {
                WxGlyph::Cloud
            } else if contains_ci(c, b"night") {
                WxGlyph::Moon
            } else {
                WxGlyph::Sun
            }
        }
    }

    struct Ui {
        loc_lbl: Obj,
        icon_img: Option<Obj>,
        temp_lbl: Obj,
        cond_lbl: Obj,
        feels_val: Obj,
        rain_val: Obj,
        wind_val: Obj,
        sync_btn: Obj,
        last_glyph: Option<WxGlyph>,
    }

    fn stat_column(
        b: &mut Batch,
        parent: Obj,
        x_off: i16,
        title: &str,
    ) -> Result<Obj, LvError> {
        let col = b.create(Class::Obj, parent)?;
        b.size(col, 112, 54)?;
        b.align(col, Align::TopLeft, x_off, 0)?;
        style_transparent_container(b, col)?;

        let k = b.create(Class::Label, col)?;
        b.size(k, 112, CONTENT)?;
        b.align(k, Align::TopMid, 0, 0)?;
        b.style(k, Prop::TextAlign, 0, 2)?;
        b.style(k, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(k, Prop::TextColor, 0, NOTHING_MUTED)?;
        b.text(k, title)?;

        let v = b.create(Class::Label, col)?;
        b.size(v, 112, CONTENT)?;
        b.align(v, Align::TopMid, 0, 26)?;
        b.style(v, Prop::TextAlign, 0, 2)?;
        b.style(v, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(v, Prop::TextColor, 0, NOTHING_WHITE)?;
        Ok(v)
    }

    fn build_ui(b: &mut Batch, lv: &Lv, wx: &WeatherState) -> Result<Ui, LvError> {
        stock::theme(b)?;

        let view = b.create(Class::Obj, ROOT)?;
        b.size(view, stock::SCREEN, stock::SCREEN)?;
        b.align(view, Align::Center, 0, 0)?;
        style_transparent_container(b, view)?;

        // Title Case location well clear of top watch clock (y = 80)
        let loc_lbl = b.create(Class::Label, view)?;
        b.size(loc_lbl, 280, CONTENT)?;
        b.align(loc_lbl, Align::TopMid, 0, 80)?;
        b.style(loc_lbl, Prop::TextAlign, 0, 2)?;
        b.style(loc_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(loc_lbl, Prop::TextColor, 0, NOTHING_MUTED)?;
        let _ = b.long_mode(loc_lbl, LongMode::Dot);

        // 56x56 Nothing dot-matrix weather icon (y = 114)
        let icon_img = if let Ok(img) = b.image(view) {
            let _ = b.align(img, Align::TopMid, 0, 114);
            Some(img)
        } else {
            None
        };

        // Bold pure-white temperature (y = 176)
        let temp_lbl = b.create(Class::Label, view)?;
        b.size(temp_lbl, 300, CONTENT)?;
        b.align(temp_lbl, Align::TopMid, 0, 176)?;
        b.style(temp_lbl, Prop::TextAlign, 0, 2)?;
        b.style(temp_lbl, Prop::TextFont, 0, HERO_FONT as i32)?;
        b.style(temp_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;

        // Title Case condition label (y = 232)
        let cond_lbl = b.create(Class::Label, view)?;
        b.size(cond_lbl, 300, CONTENT)?;
        b.align(cond_lbl, Align::TopMid, 0, 232)?;
        b.style(cond_lbl, Prop::TextAlign, 0, 2)?;
        b.style(cond_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(cond_lbl, Prop::TextColor, 0, NOTHING_WHITE)?;
        let _ = b.long_mode(cond_lbl, LongMode::Dot);

        // Borderless 3-column Nothing stat row floating on pure #000000 (y = 274..328)
        let stats_row = b.create(Class::Obj, view)?;
        b.size(stats_row, 336, 54)?;
        b.align(stats_row, Align::TopMid, 0, 274)?;
        style_transparent_container(b, stats_row)?;

        let feels_val = stat_column(b, stats_row, 0, "Feels")?;
        let rain_val = stat_column(b, stats_row, 112, "Rain")?;
        let wind_val = stat_column(b, stats_row, 224, "Wind")?;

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

        let sl = b.create(Class::Label, sync_btn)?;
        b.align(sl, Align::Center, 0, 0)?;
        b.style(sl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(sl, Prop::TextColor, 0, NOTHING_WHITE)?;
        b.text(sl, "Sync")?;

        b.submit(lv)?;
        let mut ui = Ui {
            loc_lbl,
            icon_img,
            temp_lbl,
            cond_lbl,
            feels_val,
            rain_val,
            wind_val,
            sync_btn,
            last_glyph: None,
        };
        render(b, lv, &mut ui, wx)?;
        Ok(ui)
    }

    fn render(b: &mut Batch, lv: &Lv, ui: &mut Ui, wx: &WeatherState) -> Result<(), LvError> {
        let glyph = wx.glyph();
        if ui.last_glyph != Some(glyph) {
            if let Some(img) = ui.icon_img {
                let bm = match glyph {
                    WxGlyph::Sun => &SUN,
                    WxGlyph::Cloud => &CLOUD,
                    WxGlyph::Rain => &RAIN,
                    WxGlyph::Moon => &MOON,
                };
                let _ = b.set_image(img, bm.px, bm.w, bm.h);
            }
            ui.last_glyph = Some(glyph);
        }

        b.text(ui.loc_lbl, wx.loc.as_str())?;

        let mut t = StrBuf::<12>::new();
        let _ = write!(t, "{}°", wx.temp_c);
        b.text(ui.temp_lbl, t.as_str())?;

        b.text(ui.cond_lbl, wx.cond.as_str())?;

        let mut f = StrBuf::<12>::new();
        let _ = write!(f, "{}°", wx.feels_c);
        b.text(ui.feels_val, f.as_str())?;

        let mut r = StrBuf::<12>::new();
        let _ = write!(r, "{}%", wx.precip);
        b.style(
            ui.rain_val,
            Prop::TextColor,
            0,
            if wx.precip >= 40 { NOTHING_RED } else { NOTHING_WHITE },
        )?;
        b.text(ui.rain_val, r.as_str())?;

        let mut w = StrBuf::<16>::new();
        let _ = write!(w, "{} km/h", wx.wind_kmh);
        b.text(ui.wind_val, w.as_str())?;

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

        let mut wx = WeatherState {
            loc: StrBuf::new(),
            temp_c: 21,
            feels_c: 20,
            precip: 10,
            wind_kmh: 14,
            cond: StrBuf::new(),
        };
        wx.loc.set("San Francisco");
        wx.cond.set("Clear");

        let mut ui = match build_ui(&mut b, &lv, &wx) {
            Ok(u) => u,
            Err(_) => return -3,
        };
        api.widget("Atmos Dial", "21° · Clear\nRain 10%");
        let _ = api.send(b"{\"t\":\"wx_ready\"}");

        let mut motor = Motor::new(api);
        let mut msg = [0u8; MSG_MAX];
        loop {
            motor.update();
            let wait = motor.wait().unwrap_or(500).min(500).max(1);
            if let Some(ev) = api.event(wait) {
                match ev.kind {
                    BUTTON => break,
                    PAUSE => {
                        motor.off();
                        if !paused(api) {
                            break;
                        }
                    }
                    LV if ev.y == CLICKED => {
                        if ev.x as u16 == ui.sync_btn.0 {
                            motor.play(TICK);
                            let _ = api.send(b"{\"t\":\"wx_sync\"}");
                        }
                    }
                    MESSAGE => {
                        while let Some(raw) = api.recv(&mut msg) {
                            if json_str(raw, b"t") == Some("wx") {
                                if let Some(l) = json_str(raw, b"l") {
                                    wx.loc.set(l);
                                }
                                if let Some(c) = json_int(raw, b"c") {
                                    wx.temp_c = c;
                                }
                                if let Some(f) = json_int(raw, b"f") {
                                    wx.feels_c = f;
                                }
                                if let Some(p) = json_int(raw, b"p") {
                                    wx.precip = p.clamp(0, 100);
                                }
                                if let Some(k) = json_int(raw, b"k") {
                                    wx.wind_kmh = k.max(0);
                                }
                                if let Some(w) = json_str(raw, b"w") {
                                    wx.cond.set(w);
                                }
                                let _ = render(&mut b, &lv, &mut ui, &wx);
                                motor.play(DONE);
                                let mut wgt = StrBuf::<40>::new();
                                let _ = write!(wgt, "{}° · {}\nRain {}%", wx.temp_c, wx.cond.as_str(), wx.precip);
                                api.widget("Atmos Dial", wgt.as_str());
                            }
                        }
                    }
                    _ => {}
                }
            }
        }
        motor.off();
        0
    }
}
