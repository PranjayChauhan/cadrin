//! Gemini — dedicated Nothing Watch OS AI assistant for CMF Watch Pro 2 (ABI 1.2 LVGL).
//! Pure #000000 canvas, embedded 44x44 Gemini sparkle mark, transitions.dev MatrixDotLoader,
//! 60ms StreamingText response reveal, and 2-way ABI 1.1 BLE prompt streaming with Cadrin AI Hub.
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::{Api, BUTTON, LV, MESSAGE, MSG_MAX, PAUSE, RESUME};
    use cmf_wp2_ui::haptic::{DONE, DOUBLE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::bitmaps!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    use bitmaps::MARK;

    const BRAND_NAME: &str = "Gemini";
    const PROVIDER_ID: &str = "gemini";
    const SMALL_FONT: u8 = 1;
    const CLICKED: i16 = 7;
    const AWAKE_MS: u32 = 25_000;

    // transitions.dev tokens: MatrixDotLoader 110ms cadence, StreamingText 60ms word gap
    const MATRIX_STEP_MS: u32 = 110;
    const STREAM_WORD_GAP_MS: u32 = 60;
    const STREAM_WORD_DUR_MS: u32 = 280;

    // Equal-channel Nothing OS neutrals + Gemini signature accents (RGB565)
    const ROW_BG: i32 = 0x18C3; // #181818 neutral obsidian
    const PILL_BG: i32 = 0x2945; // #292929 neutral charcoal CTA
    const PILL_PRESSED: i32 = 0x39C7; // #393939
    const DOT_DIM: i32 = 0x4208; // #424242 inactive matrix dot
    const INK_MUTED: i32 = 0x8410; // #848484
    const INK_WHITE: i32 = 0xFFFF; // #FFFFFF
    const ACCENT: i32 = 0x6D3F; // #68A4FF Gemini luminous blue
    const ACCENT_ALT: i32 = 0x9B99; // #9B72CB Gemini violet

    const PROMPTS: [&str; 4] = [
        "Summarize my day",
        "Explain simply",
        "Draft a quick reply",
        "Quick fact check",
    ];

    // Perimeter orbit sequence for 3x3 MatrixDotLoader
    const ORBIT: [usize; 8] = [0, 1, 2, 5, 8, 7, 6, 3];

    struct StrBuf<const N: usize> {
        buf: [u8; N],
        len: usize,
    }
    impl<const N: usize> StrBuf<N> {
        const fn new() -> Self {
            Self { buf: [0; N], len: 0 }
        }
        fn clear(&mut self) {
            self.len = 0;
        }
        fn set(&mut self, s: &str) {
            self.len = 0;
            self.push(s);
        }
        fn push(&mut self, s: &str) {
            let bytes = s.as_bytes();
            let n = bytes.len().min(N.saturating_sub(self.len));
            self.buf[self.len..self.len + n].copy_from_slice(&bytes[..n]);
            self.len += n;
        }
        fn as_str(&self) -> &str {
            core::str::from_utf8(&self.buf[..self.len]).unwrap_or("")
        }
    }
    impl<const N: usize> Write for StrBuf<N> {
        fn write_str(&mut self, s: &str) -> fmt::Result {
            self.push(s);
            Ok(())
        }
    }

    fn count_words(text: &str) -> usize {
        let mut words = 0usize;
        let mut in_word = false;
        for &b in text.as_bytes() {
            if b.is_ascii_whitespace() {
                in_word = false;
            } else if !in_word {
                in_word = true;
                words += 1;
            }
        }
        words
    }

    fn words_prefix(text: &str, max_words: usize) -> &str {
        if max_words == 0 {
            return "";
        }
        let mut words = 0usize;
        let mut in_word = false;
        for (i, &b) in text.as_bytes().iter().enumerate() {
            if b.is_ascii_whitespace() {
                if in_word && words >= max_words {
                    return &text[..i];
                }
                in_word = false;
            } else if !in_word {
                in_word = true;
                words += 1;
            }
        }
        text
    }

    fn after(now: u32, t: u32) -> bool {
        (now.wrapping_sub(t) as i32) >= 0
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
                let start = j;
                let mut val: i32 = 0;
                while j < raw.len() && raw[j].is_ascii_digit() {
                    val = val.saturating_mul(10).saturating_add((raw[j] - b'0') as i32);
                    j += 1;
                }
                if j > start {
                    return Some(val);
                }
            }
            i += 1;
        }
        None
    }

    #[derive(Clone, Copy, PartialEq, Eq)]
    enum ActiveView {
        Home,
        Thinking,
        Response,
    }

    struct StreamState {
        words_shown: usize,
        total_words: usize,
        next_at: u32,
        started_at: u32,
        opa: u8,
    }
    impl StreamState {
        const fn new() -> Self {
            Self {
                words_shown: 0,
                total_words: 0,
                next_at: 0,
                started_at: 0,
                opa: 255,
            }
        }
        fn start(&mut self, text: &str, now: u32) {
            self.total_words = count_words(text);
            self.words_shown = if self.total_words > 0 { 1 } else { 0 };
            self.started_at = now;
            self.next_at = now.wrapping_add(STREAM_WORD_GAP_MS);
            self.opa = 180;
        }
        fn extend(&mut self, text: &str, now: u32) {
            self.total_words = count_words(text);
            if self.words_shown == 0 && self.total_words > 0 {
                self.words_shown = 1;
                self.started_at = now;
                self.next_at = now.wrapping_add(STREAM_WORD_GAP_MS);
                self.opa = 180;
            }
        }
        fn active(&self) -> bool {
            self.words_shown < self.total_words || self.opa < 255
        }
        fn tick(&mut self, now: u32) -> bool {
            if !self.active() || !after(now, self.next_at) {
                return false;
            }
            if self.words_shown < self.total_words {
                self.words_shown += 1;
            }
            let elapsed = now.wrapping_sub(self.started_at);
            self.opa = (180 + (elapsed * 75 / STREAM_WORD_DUR_MS)).clamp(180, 255) as u8;
            self.next_at = now.wrapping_add(STREAM_WORD_GAP_MS);
            true
        }
    }

    struct AppState {
        view: ActiveView,
        thinking_msg: StrBuf<64>,
        chunks: [StrBuf<112>; 5],
        chunk_mask: u8,
        expected_chunks: usize,
        reply: StrBuf<512>,
        stream: StreamState,
        matrix_step: usize,
        next_matrix_at: u32,
    }

    impl AppState {
        fn new() -> Self {
            let mut s = Self {
                view: ActiveView::Home,
                thinking_msg: StrBuf::new(),
                chunks: [
                    StrBuf::new(),
                    StrBuf::new(),
                    StrBuf::new(),
                    StrBuf::new(),
                    StrBuf::new(),
                ],
                chunk_mask: 0,
                expected_chunks: 0,
                reply: StrBuf::new(),
                stream: StreamState::new(),
                matrix_step: 0,
                next_matrix_at: 0,
            };
            s.thinking_msg.set("Thinking...");
            s
        }

        fn reset_chunks(&mut self) {
            for c in &mut self.chunks {
                c.clear();
            }
            self.chunk_mask = 0;
            self.expected_chunks = 0;
        }

        fn push_chunk(&mut self, idx: usize, total: usize, text: &str, now: u32) -> bool {
            if idx >= 5 {
                return false;
            }
            if idx == 0 {
                self.reset_chunks();
                self.reply.clear();
            }
            self.expected_chunks = total.clamp(1, 5);
            self.chunks[idx].set(text);
            self.chunk_mask |= 1u8 << idx;

            self.reply.clear();
            for i in 0..self.expected_chunks {
                if (self.chunk_mask & (1u8 << i)) != 0 {
                    self.reply.push(self.chunks[i].as_str());
                }
            }
            if idx == 0 {
                self.stream.start(self.reply.as_str(), now);
            } else {
                self.stream.extend(self.reply.as_str(), now);
            }
            let full_mask = ((1u16 << self.expected_chunks) - 1) as u8;
            (self.chunk_mask & full_mask) == full_mask
        }
    }

    struct Ui {
        // 1. Home
        home_view: Obj,
        home_sub: Obj,
        voice_btn: Obj,
        last_btn: Obj,
        prompt_btns: [Obj; 4],

        // 2. Thinking
        think_view: Obj,
        matrix_dots: [Obj; 9],
        think_lbl: Obj,
        cancel_btn: Obj,

        // 3. Response
        resp_view: Obj,
        back_btn: Obj,
        resp_lbl: Obj,
        again_btn: Obj,
    }

    fn build_ui(b: &mut Batch, lv: &Lv) -> Result<Ui, LvError> {
        stock::theme(b)?;

        // --- 1. HOME VIEW ---
        let (home_view, _bar1) = stock::page(b)?;
        b.align(home_view, Align::Center, 0, 0)?;
        b.style(home_view, Prop::PadTop, 0, 78)?;
        b.style(home_view, Prop::PadBottom, 0, 110)?;
        b.style(home_view, Prop::PadRow, 0, 10)?;
        b.flex(
            home_view,
            Flow::Column,
            FlexAlign::Start,
            FlexAlign::Center,
            FlexAlign::Center,
        )?;

        if let Ok(mark_img) = b.image(home_view) {
            let _ = b.set_image(mark_img, MARK.px, MARK.w, MARK.h);
        }

        let title_row = b.create(Class::Obj, home_view)?;
        b.size(title_row, 260, 34)?;
        style_transparent(b, title_row)?;
        b.style(title_row, Prop::PadColumn, 0, 8)?;
        b.flex(title_row, Flow::Row, FlexAlign::Center, FlexAlign::Center, FlexAlign::Center)?;

        let dot = b.create(Class::Obj, title_row)?;
        b.size(dot, 8, 8)?;
        b.style(dot, Prop::BgColor, 0, ACCENT)?;
        b.style(dot, Prop::BgOpa, 0, 255)?;
        b.style(dot, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(dot, Prop::BorderWidth, 0, 0)?;
        b.flags(dot, &[], &[Flag::Scrollable, Flag::Clickable])?;

        let title_lbl = b.create(Class::Label, title_row)?;
        b.size(title_lbl, CONTENT, CONTENT)?;
        b.style(title_lbl, Prop::TextColor, 0, INK_WHITE)?;
        b.text(title_lbl, BRAND_NAME)?;

        let home_sub = b.create(Class::Label, home_view)?;
        b.size(home_sub, 300, CONTENT)?;
        b.style(home_sub, Prop::TextAlign, 0, 2)?;
        b.style(home_sub, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(home_sub, Prop::TextColor, 0, INK_MUTED)?;
        b.text(home_sub, "Tap a prompt or speak")?;

        let voice_btn = b.create(Class::Btn, home_view)?;
        b.size(voice_btn, 224, 54)?;
        zero_box_padding(b, voice_btn)?;
        b.style(voice_btn, Prop::BgColor, 0, PILL_BG)?;
        b.style(voice_btn, Prop::BgColor, stock::PRESSED, PILL_PRESSED)?;
        b.style(voice_btn, Prop::BgOpa, 0, 255)?;
        b.style(voice_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(voice_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(voice_btn, &[], &[Flag::Scrollable])?;
        b.events(voice_btn, &[Ev::Clicked])?;
        let vl = b.create(Class::Label, voice_btn)?;
        b.align(vl, Align::Center, 0, 0)?;
        b.style(vl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(vl, Prop::TextColor, 0, ACCENT)?;
        b.text(vl, "Voice Ask")?;

        let last_btn = b.create(Class::Btn, home_view)?;
        b.size(last_btn, 224, 48)?;
        zero_box_padding(b, last_btn)?;
        b.style(last_btn, Prop::BgColor, 0, ROW_BG)?;
        b.style(last_btn, Prop::BgColor, stock::PRESSED, PILL_BG)?;
        b.style(last_btn, Prop::BgOpa, 0, 255)?;
        b.style(last_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(last_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(last_btn, &[Flag::Hidden], &[Flag::Scrollable])?;
        b.events(last_btn, &[Ev::Clicked])?;
        let ll = b.create(Class::Label, last_btn)?;
        b.align(ll, Align::Center, 0, 0)?;
        b.style(ll, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(ll, Prop::TextColor, 0, INK_WHITE)?;
        b.text(ll, "Last reply")?;

        b.submit(lv)?;

        let mut prompt_btns = [ROOT; 4];
        for (i, label) in PROMPTS.iter().enumerate() {
            let btn = b.create(Class::Btn, home_view)?;
            b.size(btn, 340, 58)?;
            zero_box_padding(b, btn)?;
            b.style(btn, Prop::BgColor, 0, ROW_BG)?;
            b.style(btn, Prop::BgColor, stock::PRESSED, PILL_BG)?;
            b.style(btn, Prop::BgOpa, 0, 255)?;
            b.style(btn, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(btn, Prop::BorderWidth, 0, 0)?;
            b.flags(btn, &[], &[Flag::Scrollable])?;
            b.events(btn, &[Ev::Clicked])?;

            let l = b.create(Class::Label, btn)?;
            b.align(l, Align::Center, 0, 0)?;
            b.style(l, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(l, Prop::TextColor, 0, INK_WHITE)?;
            b.text(l, label)?;
            prompt_btns[i] = btn;
            if i % 2 == 1 {
                b.submit(lv)?;
            }
        }

        // --- 2. THINKING VIEW (MatrixDotLoader) ---
        let think_view = b.create(Class::Obj, ROOT)?;
        b.size(think_view, stock::SCREEN, stock::SCREEN)?;
        b.align(think_view, Align::Center, 0, 0)?;
        style_transparent(b, think_view)?;
        b.flags(think_view, &[Flag::Hidden], &[])?;

        if let Ok(tmark) = b.image(think_view) {
            let _ = b.set_image(tmark, MARK.px, MARK.w, MARK.h);
            let _ = b.align(tmark, Align::TopMid, 0, 84);
        }

        let matrix_box = b.create(Class::Obj, think_view)?;
        b.size(matrix_box, 84, 84)?;
        b.align(matrix_box, Align::TopMid, 0, 152)?;
        style_transparent(b, matrix_box)?;
        b.submit(lv)?;

        let mut matrix_dots = [ROOT; 9];
        for i in 0..9usize {
            let col = (i % 3) as i16;
            let row = (i / 3) as i16;
            let d = b.create(Class::Obj, matrix_box)?;
            b.size(d, 14, 14)?;
            b.align(d, Align::TopLeft, col * 34 + 1, row * 34 + 1)?;
            b.style(d, Prop::BgColor, 0, DOT_DIM)?;
            b.style(d, Prop::BgOpa, 0, 255)?;
            b.style(d, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(d, Prop::BorderWidth, 0, 0)?;
            b.flags(d, &[], &[Flag::Scrollable, Flag::Clickable])?;
            matrix_dots[i] = d;
            if i == 4 || i == 8 {
                b.submit(lv)?;
            }
        }

        let think_lbl = b.create(Class::Label, think_view)?;
        b.size(think_lbl, 310, CONTENT)?;
        b.align(think_lbl, Align::TopMid, 0, 256)?;
        b.style(think_lbl, Prop::TextAlign, 0, 2)?;
        b.style(think_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(think_lbl, Prop::TextColor, 0, INK_WHITE)?;
        let _ = b.long_mode(think_lbl, LongMode::Wrap);
        b.text(think_lbl, "Thinking...")?;

        let cancel_btn = b.create(Class::Btn, think_view)?;
        b.size(cancel_btn, 180, 52)?;
        b.align(cancel_btn, Align::TopMid, 0, 344)?;
        zero_box_padding(b, cancel_btn)?;
        b.style(cancel_btn, Prop::BgColor, 0, PILL_BG)?;
        b.style(cancel_btn, Prop::BgColor, stock::PRESSED, PILL_PRESSED)?;
        b.style(cancel_btn, Prop::BgOpa, 0, 255)?;
        b.style(cancel_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(cancel_btn, Prop::BorderWidth, 0, 0)?;
        b.events(cancel_btn, &[Ev::Clicked])?;
        let cl = b.create(Class::Label, cancel_btn)?;
        b.align(cl, Align::Center, 0, 0)?;
        b.style(cl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(cl, Prop::TextColor, 0, INK_WHITE)?;
        b.text(cl, "Cancel")?;
        b.submit(lv)?;

        // --- 3. RESPONSE VIEW (StreamingText) ---
        let (resp_view, _bar2) = stock::page(b)?;
        b.align(resp_view, Align::Center, 0, 0)?;
        b.style(resp_view, Prop::PadTop, 0, 78)?;
        b.style(resp_view, Prop::PadBottom, 0, 110)?;
        b.style(resp_view, Prop::PadRow, 0, 12)?;
        b.flex(
            resp_view,
            Flow::Column,
            FlexAlign::Start,
            FlexAlign::Center,
            FlexAlign::Center,
        )?;
        b.flags(resp_view, &[Flag::Hidden], &[])?;

        let hdr_row = b.create(Class::Obj, resp_view)?;
        b.size(hdr_row, 336, 46)?;
        style_transparent(b, hdr_row)?;

        let back_btn = b.create(Class::Btn, hdr_row)?;
        b.size(back_btn, 84, 44)?;
        b.align(back_btn, Align::LeftMid, 0, 0)?;
        zero_box_padding(b, back_btn)?;
        b.style(back_btn, Prop::BgColor, 0, PILL_BG)?;
        b.style(back_btn, Prop::BgColor, stock::PRESSED, PILL_PRESSED)?;
        b.style(back_btn, Prop::BgOpa, 0, 255)?;
        b.style(back_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(back_btn, Prop::BorderWidth, 0, 0)?;
        b.events(back_btn, &[Ev::Clicked])?;
        let bl = b.create(Class::Label, back_btn)?;
        b.align(bl, Align::Center, 0, 0)?;
        b.style(bl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(bl, Prop::TextColor, 0, INK_WHITE)?;
        b.text(bl, "<")?;

        let resp_hdr = b.create(Class::Label, hdr_row)?;
        b.size(resp_hdr, 220, CONTENT)?;
        b.align(resp_hdr, Align::LeftMid, 98, 0)?;
        b.style(resp_hdr, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(resp_hdr, Prop::TextColor, 0, ACCENT)?;
        b.text(resp_hdr, BRAND_NAME)?;

        // Subtle 3px brand accent bar
        let accent_bar = b.create(Class::Obj, resp_view)?;
        b.size(accent_bar, 64, 3)?;
        b.style(accent_bar, Prop::BgColor, 0, ACCENT)?;
        b.style(accent_bar, Prop::BgOpa, 0, 255)?;
        b.style(accent_bar, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(accent_bar, Prop::BorderWidth, 0, 0)?;
        b.flags(accent_bar, &[], &[Flag::Scrollable, Flag::Clickable])?;

        // Pure #000000 unboxed streaming response label
        let resp_lbl = b.create(Class::Label, resp_view)?;
        b.size(resp_lbl, 332, CONTENT)?;
        b.style(resp_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(resp_lbl, Prop::TextColor, 0, INK_WHITE)?;
        let _ = b.long_mode(resp_lbl, LongMode::Wrap);

        let again_btn = b.create(Class::Btn, resp_view)?;
        b.size(again_btn, 200, 52)?;
        zero_box_padding(b, again_btn)?;
        b.style(again_btn, Prop::BgColor, 0, PILL_BG)?;
        b.style(again_btn, Prop::BgColor, stock::PRESSED, PILL_PRESSED)?;
        b.style(again_btn, Prop::BgOpa, 0, 255)?;
        b.style(again_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(again_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(again_btn, &[], &[Flag::Scrollable])?;
        b.events(again_btn, &[Ev::Clicked])?;
        let al = b.create(Class::Label, again_btn)?;
        b.align(al, Align::Center, 0, 0)?;
        b.style(al, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(al, Prop::TextColor, 0, INK_WHITE)?;
        b.text(al, "Ask again")?;
        b.submit(lv)?;

        Ok(Ui {
            home_view,
            home_sub,
            voice_btn,
            last_btn,
            prompt_btns,
            think_view,
            matrix_dots,
            think_lbl,
            cancel_btn,
            resp_view,
            back_btn,
            resp_lbl,
            again_btn,
        })
    }

    fn render_matrix(b: &mut Batch, lv: &Lv, ui: &Ui, step: usize) -> Result<(), LvError> {
        let head = ORBIT[step % 8];
        let tail1 = ORBIT[(step + 7) % 8];
        let tail2 = ORBIT[(step + 6) % 8];
        let center_on = (step % 4) < 2;
        for i in 0..9usize {
            let col = if i == head {
                INK_WHITE
            } else if i == tail1 {
                ACCENT
            } else if i == tail2 {
                ACCENT_ALT
            } else if i == 4 && center_on {
                ACCENT
            } else {
                DOT_DIM
            };
            b.style(ui.matrix_dots[i], Prop::BgColor, 0, col)?;
        }
        b.submit(lv)
    }

    fn sync_view(b: &mut Batch, lv: &Lv, ui: &Ui, st: &AppState) -> Result<(), LvError> {
        let h = st.view == ActiveView::Home;
        let t = st.view == ActiveView::Thinking;
        let r = st.view == ActiveView::Response;

        b.flags(ui.home_view, if h { &[] } else { &[Flag::Hidden] }, if h { &[Flag::Hidden] } else { &[] })?;
        b.flags(ui.think_view, if t { &[] } else { &[Flag::Hidden] }, if t { &[Flag::Hidden] } else { &[] })?;
        b.flags(ui.resp_view, if r { &[] } else { &[Flag::Hidden] }, if r { &[Flag::Hidden] } else { &[] })?;

        if h {
            let has_reply = st.reply.len > 0;
            b.flags(
                ui.last_btn,
                if has_reply { &[] } else { &[Flag::Hidden] },
                if has_reply { &[Flag::Hidden] } else { &[] },
            )?;
        } else if t {
            b.text(ui.think_lbl, st.thinking_msg.as_str())?;
        } else if r {
            b.style(ui.resp_lbl, Prop::TextOpa, 0, st.stream.opa as i32)?;
            b.text(ui.resp_lbl, words_prefix(st.reply.as_str(), st.stream.words_shown))?;
        }
        b.submit(lv)
    }

    fn main(api: &'static Api) -> i32 {
        let Some(lv) = api.lv() else { return -95 };
        let Some(mut b) = Batch::new() else { return -1 };

        if stock::font(&mut b).and_then(|_| b.submit(&lv)).is_err() {
            return -2;
        }
        let _ = b.font(SMALL_FONT, StockFont::F24M).and_then(|_| b.submit(&lv));

        let ui = match build_ui(&mut b, &lv) {
            Ok(u) => u,
            Err(_) => return -3,
        };
        let mut st = AppState::new();
        let _ = sync_view(&mut b, &lv, &ui, &st);
        api.widget(BRAND_NAME, "Ready on wrist\nTap to ask");

        let mut ready = StrBuf::<48>::new();
        let _ = write!(ready, "{{\"t\":\"ai_ready\",\"p\":\"{}\"}}", PROVIDER_ID);
        let _ = api.send(ready.as_str().as_bytes());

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

            if st.view == ActiveView::Thinking && after(now, st.next_matrix_at) {
                st.matrix_step = st.matrix_step.wrapping_add(1);
                st.next_matrix_at = now.wrapping_add(MATRIX_STEP_MS);
                let _ = render_matrix(&mut b, &lv, &ui, st.matrix_step);
            } else if st.view == ActiveView::Response && st.stream.tick(now) {
                let _ = b
                    .style(ui.resp_lbl, Prop::TextOpa, 0, st.stream.opa as i32)
                    .and_then(|_| b.text(ui.resp_lbl, words_prefix(st.reply.as_str(), st.stream.words_shown)))
                    .and_then(|_| b.submit(&lv));
            }

            let step = match st.view {
                ActiveView::Thinking => MATRIX_STEP_MS,
                ActiveView::Response if st.stream.active() => STREAM_WORD_GAP_MS,
                _ => 400,
            };
            let wait = motor.wait().unwrap_or(step).min(step).max(1);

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
                    }
                    LV if ev.y == CLICKED => {
                        let h = ev.x as u16;
                        if h == ui.voice_btn.0 {
                            let mut f = StrBuf::<64>::new();
                            let _ = write!(f, "{{\"t\":\"ai_voice\",\"p\":\"{}\"}}", PROVIDER_ID);
                            let rc = api.send(f.as_str().as_bytes());
                            if rc >= 0 {
                                st.thinking_msg.set("Speak in Cadrin AI Hub");
                                st.view = ActiveView::Thinking;
                                st.next_matrix_at = api.now();
                                api.keep_screen_on(true);
                                awake_until = Some(api.now().wrapping_add(AWAKE_MS));
                                motor.play(TICK);
                                let _ = sync_view(&mut b, &lv, &ui, &st);
                            } else {
                                let _ = b.text(ui.home_sub, "Connect phone first").and_then(|_| b.submit(&lv));
                                motor.play(TICK);
                            }
                        } else if h == ui.last_btn.0 && st.reply.len > 0 {
                            st.view = ActiveView::Response;
                            st.stream.start(st.reply.as_str(), api.now());
                            motor.play(TICK);
                            let _ = sync_view(&mut b, &lv, &ui, &st);
                        } else if h == ui.cancel_btn.0 || h == ui.back_btn.0 || h == ui.again_btn.0 {
                            st.view = ActiveView::Home;
                            motor.play(TICK);
                            let _ = sync_view(&mut b, &lv, &ui, &st);
                        } else if let Some(idx) = ui.prompt_btns.iter().position(|o| o.0 == h) {
                            let prompt = PROMPTS[idx];
                            let mut f = StrBuf::<124>::new();
                            let _ = write!(
                                f,
                                "{{\"t\":\"ai_prompt\",\"p\":\"{}\",\"q\":\"{}\"}}",
                                PROVIDER_ID, prompt
                            );
                            let rc = api.send(f.as_str().as_bytes());
                            if rc >= 0 {
                                st.thinking_msg.set(prompt);
                                st.view = ActiveView::Thinking;
                                st.next_matrix_at = api.now();
                                api.keep_screen_on(true);
                                awake_until = Some(api.now().wrapping_add(AWAKE_MS));
                                motor.play(TICK);
                                let _ = sync_view(&mut b, &lv, &ui, &st);
                            } else {
                                let _ = b.text(ui.home_sub, "Connect phone first").and_then(|_| b.submit(&lv));
                                motor.play(TICK);
                            }
                        }
                    }
                    MESSAGE => {
                        while let Some(raw) = api.recv(&mut msg) {
                            match json_str(raw, b"t") {
                                Some("status") => {
                                    let s_kind = json_str(raw, b"s").unwrap_or("");
                                    let s_msg = json_str(raw, b"m").unwrap_or("Thinking...");
                                    if s_kind == "running" || s_kind == "thinking" {
                                        st.thinking_msg.set(s_msg);
                                        st.view = ActiveView::Thinking;
                                        st.next_matrix_at = api.now();
                                        api.keep_screen_on(true);
                                        awake_until = Some(api.now().wrapping_add(AWAKE_MS));
                                        let _ = sync_view(&mut b, &lv, &ui, &st);
                                    } else if s_kind == "error" {
                                        st.thinking_msg.set(s_msg);
                                        let _ = b.text(ui.home_sub, s_msg).and_then(|_| b.submit(&lv));
                                    }
                                }
                                Some("res") => {
                                    let idx = json_int(raw, b"i").unwrap_or(0).max(0) as usize;
                                    let total = json_int(raw, b"n").unwrap_or(1).max(1) as usize;
                                    let chunk = json_str(raw, b"m").unwrap_or("");
                                    let recv_now = api.now();
                                    let done = st.push_chunk(idx, total, chunk, recv_now);
                                    st.view = ActiveView::Response;
                                    api.keep_screen_on(true);
                                    awake_until = Some(recv_now.wrapping_add(AWAKE_MS));
                                    let _ = sync_view(&mut b, &lv, &ui, &st);
                                    if done {
                                        motor.play(DONE);
                                        let mut w = StrBuf::<44>::new();
                                        let _ = write!(w, "{}", st.reply.as_str());
                                        api.widget(BRAND_NAME, w.as_str());
                                    } else if idx == 0 {
                                        motor.play(DOUBLE);
                                    }
                                }
                                _ => {}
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
