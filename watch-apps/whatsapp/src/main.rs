//! WhatsApp — dedicated CMF Watch Pro 2 app (ABI 1.2 LVGL).
//! - Clean #000000 top band (y = 0..84) so the watch system clock never overlaps UI.
//! - Multi-chat inbox (up to 5 notifications/chats as borderless pills with circular avatar + preview).
//! - Tap any chat row to open full message bubble + transitions.dev StreamingText + quick-reply pills.
//! - Dedicated scannable QR code view (cadrin://link/whatsapp) to pair & sync directly with Cadrin.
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

    use bitmaps::QR_LINK;

    const SMALL_FONT: u8 = 1;
    const CLICKED: i16 = 7;
    const AWAKE_MS: u32 = 18_000;
    const MAX_CHATS: usize = 5;
    const ROW_W: i32 = 356;

    // transitions.dev Streaming Text tokens (--p30-word-gap: 60ms)
    const STREAM_WORD_GAP_MS: u32 = 60;
    const STREAM_WORD_DUR_MS: u32 = 280;

    // Exact equal-channel neutral Nothing Watch OS + WhatsApp Dark OLED Palette (RGB565)
    const ROW_BG: i32 = 0x18C3; // #181818 neutral obsidian chat row
    const PILL_BG: i32 = 0x2945; // #292929 neutral charcoal CTA pill
    const PILL_PRESSED: i32 = 0x39C7; // #393939
    const BUBBLE_WA: i32 = 0x0A66; // #0F4C36 WhatsApp chat bubble green
    const WA_GREEN: i32 = 0x268C; // #25D366
    const INK_PRIMARY: i32 = 0xFFFF; // #FFFFFF pure white
    const INK_MUTED: i32 = 0x8410; // #848484 neutral muted gray

    const AVATAR_COLS: [i32; 5] = [
        0x268C, // WhatsApp emerald
        0x34BF, // Cobalt
        0xD3A5, // Terracotta
        0x8A9B, // Violet
        0x0D72, // Teal
    ];

    const PRESETS: [&str; 4] = [
        "On my way",
        "Call you soon",
        "Sounds good!",
        "Be right there",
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
        fn eq_str(&self, other: &str) -> bool {
            self.as_str() == other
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

    fn zero_box_padding(b: &mut Batch, obj: Obj) -> Result<(), LvError> {
        for p in [Prop::PadTop, Prop::PadBottom, Prop::PadLeft, Prop::PadRight] {
            b.style(obj, p, 0, 0)?;
        }
        Ok(())
    }

    fn style_transparent(b: &mut Batch, obj: Obj) -> Result<(), LvError> {
        zero_box_padding(b, obj)?;
        b.style(obj, Prop::BorderWidth, 0, 0)?;
        b.style(obj, Prop::Radius, 0, 0)?;
        b.style(obj, Prop::BgOpa, 0, 0)?;
        b.flags(obj, &[], &[Flag::Scrollable])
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

    fn is_whatsapp_app(app: &str) -> bool {
        let b = app.as_bytes();
        b.len() >= 2
            && (b[0] == b'W' || b[0] == b'w')
            && (b[1] == b'h' || b[1] == b'H' || b[1] == b'A' || b[1] == b'a')
    }

    fn initial_of<'a>(s: &str, buf: &'a mut [u8; 2]) -> &'a str {
        for &b in s.as_bytes() {
            if b.is_ascii_alphanumeric() {
                buf[0] = b.to_ascii_uppercase();
                return core::str::from_utf8(&buf[..1]).unwrap_or("?");
            }
        }
        "W"
    }

    #[derive(Clone, Copy, PartialEq, Eq)]
    enum ActiveView {
        Inbox,
        Detail,
        Qr,
    }

    struct ChatItem {
        used: bool,
        unread: bool,
        sender: StrBuf<24>,
        body: StrBuf<120>,
    }

    impl ChatItem {
        const fn empty() -> Self {
            Self {
                used: false,
                unread: false,
                sender: StrBuf::new(),
                body: StrBuf::new(),
            }
        }
    }

    struct StreamState {
        words_shown: usize,
        total_words: usize,
        started_at: u32,
        next_at: u32,
        opa: u8,
    }
    impl StreamState {
        const fn new() -> Self {
            Self {
                words_shown: 0,
                total_words: 0,
                started_at: 0,
                next_at: 0,
                opa: 255,
            }
        }
        fn start(&mut self, text: &str, now: u32) {
            self.total_words = count_words(text).max(1);
            self.words_shown = 1;
            self.started_at = now;
            self.next_at = now.wrapping_add(STREAM_WORD_GAP_MS);
            self.opa = 175;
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
            self.opa = (175 + (elapsed * 80 / STREAM_WORD_DUR_MS)).clamp(175, 255) as u8;
            self.next_at = now.wrapping_add(STREAM_WORD_GAP_MS);
            true
        }
    }

    struct AppState {
        view: ActiveView,
        chats: [ChatItem; MAX_CHATS],
        selected: usize,
        stream: StreamState,
        linked: bool,
        notif_ok: bool,
    }

    impl AppState {
        const fn new() -> Self {
            Self {
                view: ActiveView::Inbox,
                chats: [
                    ChatItem::empty(),
                    ChatItem::empty(),
                    ChatItem::empty(),
                    ChatItem::empty(),
                    ChatItem::empty(),
                ],
                selected: 0,
                stream: StreamState::new(),
                linked: false,
                notif_ok: true,
            }
        }

        fn chat_count(&self) -> usize {
            self.chats.iter().filter(|c| c.used).count()
        }

        fn upsert_msg(&mut self, sender: &str, body: &str) {
            // If sender already exists, move to index 0 and update
            let existing = self
                .chats
                .iter()
                .position(|c| c.used && c.sender.eq_str(sender));
            let limit = existing.unwrap_or(MAX_CHATS - 1);
            for i in (1..=limit).rev() {
                let prev_used = self.chats[i - 1].used;
                let prev_unread = self.chats[i - 1].unread;
                let mut s_copy = StrBuf::<24>::new();
                s_copy.set(self.chats[i - 1].sender.as_str());
                let mut b_copy = StrBuf::<120>::new();
                b_copy.set(self.chats[i - 1].body.as_str());
                self.chats[i].used = prev_used;
                self.chats[i].unread = prev_unread;
                self.chats[i].sender.set(s_copy.as_str());
                self.chats[i].body.set(b_copy.as_str());
            }
            self.chats[0].used = true;
            self.chats[0].unread = true;
            self.chats[0].sender.set(sender);
            self.chats[0].body.set(body);
        }
    }

    struct ChatRowUi {
        row: Obj,
        avatar_lbl: Obj,
        sender_lbl: Obj,
        preview_lbl: Obj,
        dot: Obj,
    }

    struct Ui {
        // 1. Inbox list view
        inbox_view: Obj,
        empty_lbl: Obj,
        rows: [ChatRowUi; MAX_CHATS],
        inbox_sync_btn: Obj,
        inbox_qr_btn: Obj,

        // 2. Chat detail + quick reply view
        detail_view: Obj,
        back_btn: Obj,
        detail_sender_lbl: Obj,
        detail_body_lbl: Obj,
        detail_status_lbl: Obj,
        preset_btns: [Obj; 4],

        // 3. QR link view
        qr_view: Obj,
        qr_chats_btn: Obj,
    }

    fn build_ui(b: &mut Batch, lv: &Lv) -> Result<Ui, LvError> {
        stock::theme(b)?;

        // --- 1. INBOX VIEW (scrollable, PadTop = 84 leaves top clock 100% clear) ---
        let (inbox_view, _bar1) = stock::page(b)?;
        b.align(inbox_view, Align::Center, 0, 0)?;
        b.style(inbox_view, Prop::PadTop, 0, 84)?;
        b.style(inbox_view, Prop::PadBottom, 0, 110)?;
        b.style(inbox_view, Prop::PadRow, 0, 10)?;
        b.flex(
            inbox_view,
            Flow::Column,
            FlexAlign::Start,
            FlexAlign::Center,
            FlexAlign::Center,
        )?;

        let empty_lbl = b.create(Class::Label, inbox_view)?;
        b.size(empty_lbl, 310, CONTENT)?;
        b.style(empty_lbl, Prop::PadTop, 0, 44)?;
        b.style(empty_lbl, Prop::PadBottom, 0, 14)?;
        b.style(empty_lbl, Prop::TextAlign, 0, 2)?;
        b.style(empty_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(empty_lbl, Prop::TextColor, 0, INK_MUTED)?;
        b.text(empty_lbl, "Notification mode\nTap Sync or open Cadrin")?;
        b.submit(lv)?;

        let mut rows = [
            ChatRowUi { row: ROOT, avatar_lbl: ROOT, sender_lbl: ROOT, preview_lbl: ROOT, dot: ROOT },
            ChatRowUi { row: ROOT, avatar_lbl: ROOT, sender_lbl: ROOT, preview_lbl: ROOT, dot: ROOT },
            ChatRowUi { row: ROOT, avatar_lbl: ROOT, sender_lbl: ROOT, preview_lbl: ROOT, dot: ROOT },
            ChatRowUi { row: ROOT, avatar_lbl: ROOT, sender_lbl: ROOT, preview_lbl: ROOT, dot: ROOT },
            ChatRowUi { row: ROOT, avatar_lbl: ROOT, sender_lbl: ROOT, preview_lbl: ROOT, dot: ROOT },
        ];
        for i in 0..MAX_CHATS {
            let row = b.create(Class::Btn, inbox_view)?;
            b.size(row, ROW_W, 82)?;
            zero_box_padding(b, row)?;
            b.style(row, Prop::BgColor, 0, ROW_BG)?;
            b.style(row, Prop::BgColor, stock::PRESSED, PILL_BG)?;
            b.style(row, Prop::BgOpa, 0, 255)?;
            b.style(row, Prop::Radius, 0, 28)?;
            b.style(row, Prop::BorderWidth, 0, 0)?;
            b.flags(row, &[Flag::Hidden], &[Flag::Scrollable])?;
            b.events(row, &[Ev::Clicked])?;

            let avatar = b.create(Class::Obj, row)?;
            b.size(avatar, 48, 48)?;
            b.align(avatar, Align::LeftMid, 16, 0)?;
            b.style(avatar, Prop::BgColor, 0, AVATAR_COLS[i])?;
            b.style(avatar, Prop::BgOpa, 0, 255)?;
            b.style(avatar, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(avatar, Prop::BorderWidth, 0, 0)?;
            b.flags(avatar, &[], &[Flag::Scrollable, Flag::Clickable])?;

            let avatar_lbl = b.create(Class::Label, avatar)?;
            b.align(avatar_lbl, Align::Center, 0, 0)?;
            b.style(avatar_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(avatar_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
            b.text(avatar_lbl, "W")?;

            let sender_lbl = b.create(Class::Label, row)?;
            b.size(sender_lbl, ROW_W - 104, CONTENT)?;
            b.align(sender_lbl, Align::TopLeft, 76, 13)?;
            b.style(sender_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(sender_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
            let _ = b.long_mode(sender_lbl, LongMode::Dot);

            let preview_lbl = b.create(Class::Label, row)?;
            b.size(preview_lbl, ROW_W - 104, CONTENT)?;
            b.align(preview_lbl, Align::TopLeft, 76, 44)?;
            b.style(preview_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(preview_lbl, Prop::TextColor, 0, INK_MUTED)?;
            let _ = b.long_mode(preview_lbl, LongMode::Dot);

            let dot = b.create(Class::Obj, row)?;
            b.size(dot, 10, 10)?;
            b.align(dot, Align::RightMid, -16, 0)?;
            b.style(dot, Prop::BgColor, 0, WA_GREEN)?;
            b.style(dot, Prop::BgOpa, 0, 255)?;
            b.style(dot, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(dot, Prop::BorderWidth, 0, 0)?;
            b.flags(dot, &[], &[Flag::Scrollable, Flag::Clickable])?;

            rows[i] = ChatRowUi { row, avatar_lbl, sender_lbl, preview_lbl, dot };
            b.submit(lv)?;
        }

        let action_row = b.create(Class::Obj, inbox_view)?;
        b.size(action_row, 286, 54)?;
        style_transparent(b, action_row)?;
        b.style(action_row, Prop::PadColumn, 0, 10)?;
        b.flex(action_row, Flow::Row, FlexAlign::Center, FlexAlign::Center, FlexAlign::Center)?;

        let inbox_sync_btn = b.create(Class::Btn, action_row)?;
        b.size(inbox_sync_btn, 162, 52)?;
        zero_box_padding(b, inbox_sync_btn)?;
        b.style(inbox_sync_btn, Prop::BgColor, 0, PILL_BG)?;
        b.style(inbox_sync_btn, Prop::BgColor, stock::PRESSED, PILL_PRESSED)?;
        b.style(inbox_sync_btn, Prop::BgOpa, 0, 255)?;
        b.style(inbox_sync_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(inbox_sync_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(inbox_sync_btn, &[], &[Flag::Scrollable])?;
        b.events(inbox_sync_btn, &[Ev::Clicked])?;
        let isl = b.create(Class::Label, inbox_sync_btn)?;
        b.align(isl, Align::Center, 0, 0)?;
        b.style(isl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(isl, Prop::TextColor, 0, INK_PRIMARY)?;
        b.text(isl, "Sync")?;

        let inbox_qr_btn = b.create(Class::Btn, action_row)?;
        b.size(inbox_qr_btn, 108, 52)?;
        zero_box_padding(b, inbox_qr_btn)?;
        b.style(inbox_qr_btn, Prop::BgColor, 0, ROW_BG)?;
        b.style(inbox_qr_btn, Prop::BgColor, stock::PRESSED, PILL_BG)?;
        b.style(inbox_qr_btn, Prop::BgOpa, 0, 255)?;
        b.style(inbox_qr_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(inbox_qr_btn, Prop::BorderWidth, 0, 0)?;
        b.flags(inbox_qr_btn, &[], &[Flag::Scrollable])?;
        b.events(inbox_qr_btn, &[Ev::Clicked])?;
        let iql = b.create(Class::Label, inbox_qr_btn)?;
        b.align(iql, Align::Center, 0, 0)?;
        b.style(iql, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(iql, Prop::TextColor, 0, INK_MUTED)?;
        b.text(iql, "QR")?;
        b.submit(lv)?;

        // --- 2. DETAIL & QUICK REPLY VIEW ---
        let (detail_view, _bar2) = stock::page(b)?;
        b.align(detail_view, Align::Center, 0, 0)?;
        b.style(detail_view, Prop::PadTop, 0, 82)?;
        b.style(detail_view, Prop::PadBottom, 0, 110)?;
        b.style(detail_view, Prop::PadRow, 0, 10)?;
        b.flex(
            detail_view,
            Flow::Column,
            FlexAlign::Start,
            FlexAlign::Center,
            FlexAlign::Center,
        )?;
        b.flags(detail_view, &[Flag::Hidden], &[])?;

        let hdr_row = b.create(Class::Obj, detail_view)?;
        b.size(hdr_row, 340, 48)?;
        style_transparent(b, hdr_row)?;

        let back_btn = b.create(Class::Btn, hdr_row)?;
        b.size(back_btn, 88, 44)?;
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
        b.style(bl, Prop::TextColor, 0, INK_PRIMARY)?;
        b.text(bl, "<")?;

        let detail_sender_lbl = b.create(Class::Label, hdr_row)?;
        b.size(detail_sender_lbl, 236, CONTENT)?;
        b.align(detail_sender_lbl, Align::LeftMid, 100, 0)?;
        b.style(detail_sender_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(detail_sender_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
        let _ = b.long_mode(detail_sender_lbl, LongMode::Dot);

        // WhatsApp message bubble
        let bubble = b.create(Class::Obj, detail_view)?;
        b.size(bubble, 344, CONTENT)?;
        b.style(bubble, Prop::PadTop, 0, 14)?;
        b.style(bubble, Prop::PadBottom, 0, 14)?;
        b.style(bubble, Prop::PadLeft, 0, 18)?;
        b.style(bubble, Prop::PadRight, 0, 18)?;
        b.style(bubble, Prop::BgColor, 0, BUBBLE_WA)?;
        b.style(bubble, Prop::BgOpa, 0, 255)?;
        b.style(bubble, Prop::Radius, 0, 24)?;
        b.style(bubble, Prop::BorderWidth, 0, 0)?;
        b.flags(bubble, &[], &[Flag::Scrollable])?;

        let detail_body_lbl = b.create(Class::Label, bubble)?;
        b.size(detail_body_lbl, 308, CONTENT)?;
        b.style(detail_body_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(detail_body_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
        let _ = b.long_mode(detail_body_lbl, LongMode::Wrap);

        let detail_status_lbl = b.create(Class::Label, detail_view)?;
        b.size(detail_status_lbl, 280, CONTENT)?;
        b.style(detail_status_lbl, Prop::TextAlign, 0, 2)?;
        b.style(detail_status_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(detail_status_lbl, Prop::TextColor, 0, INK_MUTED)?;
        b.text(detail_status_lbl, "Quick reply")?;
        b.submit(lv)?;

        let mut preset_btns = [ROOT; 4];
        for (i, label) in PRESETS.iter().enumerate() {
            let btn = b.create(Class::Btn, detail_view)?;
            b.size(btn, 332, 56)?;
            zero_box_padding(b, btn)?;
            b.style(btn, Prop::BgColor, 0, PILL_BG)?;
            b.style(btn, Prop::BgColor, stock::PRESSED, PILL_PRESSED)?;
            b.style(btn, Prop::BgOpa, 0, 255)?;
            b.style(btn, Prop::Radius, 0, stock::CIRCLE)?;
            b.style(btn, Prop::BorderWidth, 0, 0)?;
            b.flags(btn, &[], &[Flag::Scrollable])?;
            b.events(btn, &[Ev::Clicked])?;

            let l = b.create(Class::Label, btn)?;
            b.align(l, Align::Center, 0, 0)?;
            b.style(l, Prop::TextFont, 0, SMALL_FONT as i32)?;
            b.style(l, Prop::TextColor, 0, INK_PRIMARY)?;
            b.text(l, label)?;
            preset_btns[i] = btn;
            if i % 2 == 1 {
                b.submit(lv)?;
            }
        }

        // --- 3. QR QUICK-LINK VIEW (safe below top clock) ---
        let qr_view = b.create(Class::Obj, ROOT)?;
        b.size(qr_view, stock::SCREEN, stock::SCREEN)?;
        b.align(qr_view, Align::Center, 0, 0)?;
        style_transparent(b, qr_view)?;
        b.flags(qr_view, &[Flag::Hidden], &[])?;

        let qr_lbl = b.create(Class::Label, qr_view)?;
        b.size(qr_lbl, 280, CONTENT)?;
        b.align(qr_lbl, Align::TopMid, 0, 74)?;
        b.style(qr_lbl, Prop::TextAlign, 0, 2)?;
        b.style(qr_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(qr_lbl, Prop::TextColor, 0, INK_MUTED)?;
        b.text(qr_lbl, "Scan with camera")?;
        b.submit(lv)?;

        // Crisp 175x175 QR code centered inside a 231x231 pure-white rounded card (28px / 4-module quiet zone)
        let mut qr_ok = false;
        let qr_card = b.create(Class::Obj, qr_view)?;
        b.size(qr_card, 231, 231)?;
        b.align(qr_card, Align::TopMid, 0, 108)?;
        zero_box_padding(b, qr_card)?;
        b.style(qr_card, Prop::BgColor, 0, INK_PRIMARY)?;
        b.style(qr_card, Prop::BgOpa, 0, 255)?;
        b.style(qr_card, Prop::Radius, 0, 22)?;
        b.style(qr_card, Prop::BorderWidth, 0, 0)?;
        b.flags(qr_card, &[], &[Flag::Scrollable, Flag::Clickable])?;
        if let Ok(qr_img) = b.image(qr_card) {
            if b.set_image(qr_img, QR_LINK.px, QR_LINK.w, QR_LINK.h).is_ok() {
                let _ = b.align(qr_img, Align::Center, 0, 0);
                if b.submit(lv).is_ok() {
                    qr_ok = true;
                }
            }
        }
        if !qr_ok {
            let _ = b.del(qr_card);
            let fallback = b.create(Class::Label, qr_view)?;
            b.size(fallback, 280, CONTENT)?;
            b.align(fallback, Align::Center, 0, -10)?;
            b.style(fallback, Prop::TextAlign, 0, 2)?;
            b.style(fallback, Prop::TextColor, 0, WA_GREEN)?;
            b.text(fallback, "Open Cadrin App\non your phone")?;
            b.submit(lv)?;
        }

        let qr_chats_btn = b.create(Class::Btn, qr_view)?;
        b.size(qr_chats_btn, 240, 52)?;
        b.align(qr_chats_btn, Align::TopMid, 0, 356)?;
        zero_box_padding(b, qr_chats_btn)?;
        b.style(qr_chats_btn, Prop::BgColor, 0, PILL_BG)?;
        b.style(qr_chats_btn, Prop::BgColor, stock::PRESSED, PILL_PRESSED)?;
        b.style(qr_chats_btn, Prop::BgOpa, 0, 255)?;
        b.style(qr_chats_btn, Prop::Radius, 0, stock::CIRCLE)?;
        b.style(qr_chats_btn, Prop::BorderWidth, 0, 0)?;
        b.events(qr_chats_btn, &[Ev::Clicked])?;
        let qcl = b.create(Class::Label, qr_chats_btn)?;
        b.align(qcl, Align::Center, 0, 0)?;
        b.style(qcl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(qcl, Prop::TextColor, 0, INK_PRIMARY)?;
        b.text(qcl, "Use Notifications")?;
        b.submit(lv)?;

        Ok(Ui {
            inbox_view,
            empty_lbl,
            rows,
            inbox_sync_btn,
            inbox_qr_btn,
            detail_view,
            back_btn,
            detail_sender_lbl,
            detail_body_lbl,
            detail_status_lbl,
            preset_btns,
            qr_view,
            qr_chats_btn,
        })
    }

    fn sync_screen(b: &mut Batch, lv: &Lv, ui: &Ui, st: &AppState) -> Result<(), LvError> {
        let show_inbox = st.view == ActiveView::Inbox;
        let show_detail = st.view == ActiveView::Detail;
        let show_qr = st.view == ActiveView::Qr;

        b.flags(ui.inbox_view, if show_inbox { &[] } else { &[Flag::Hidden] }, if show_inbox { &[Flag::Hidden] } else { &[] })?;
        b.flags(ui.detail_view, if show_detail { &[] } else { &[Flag::Hidden] }, if show_detail { &[Flag::Hidden] } else { &[] })?;
        b.flags(ui.qr_view, if show_qr { &[] } else { &[Flag::Hidden] }, if show_qr { &[Flag::Hidden] } else { &[] })?;

        if show_inbox {
            let count = st.chat_count();
            b.flags(ui.empty_lbl, if count == 0 { &[] } else { &[Flag::Hidden] }, if count == 0 { &[Flag::Hidden] } else { &[] })?;
            if count == 0 {
                let empty_txt = match (st.linked, st.notif_ok) {
                    (false, _) => "Notification mode\nTap Sync or open Cadrin",
                    (true, true) => "Notifications · Live\nWaiting for new chats",
                    (true, false) => "Enable Notification Access\nin Cadrin on phone",
                };
                b.text(ui.empty_lbl, empty_txt)?;
            }
            let mut ibuf = [0u8; 2];
            for i in 0..MAX_CHATS {
                let c = &st.chats[i];
                if c.used {
                    b.flags(ui.rows[i].row, &[], &[Flag::Hidden])?;
                    b.text(ui.rows[i].avatar_lbl, initial_of(c.sender.as_str(), &mut ibuf))?;
                    b.text(ui.rows[i].sender_lbl, c.sender.as_str())?;
                    b.text(ui.rows[i].preview_lbl, c.body.as_str())?;
                    b.flags(ui.rows[i].dot, if c.unread { &[] } else { &[Flag::Hidden] }, if c.unread { &[Flag::Hidden] } else { &[] })?;
                } else {
                    b.flags(ui.rows[i].row, &[Flag::Hidden], &[])?;
                }
            }
        } else if show_detail {
            let c = &st.chats[st.selected.min(MAX_CHATS - 1)];
            b.text(ui.detail_sender_lbl, c.sender.as_str())?;
            b.style(ui.detail_body_lbl, Prop::TextOpa, 0, st.stream.opa as i32)?;
            b.text(ui.detail_body_lbl, words_prefix(c.body.as_str(), st.stream.words_shown))?;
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
        // Start on Inbox (or QR when user taps Scan QR) and request active notifications
        let _ = sync_screen(&mut b, &lv, &ui, &st);
        api.widget("WhatsApp", "READY FOR\nCHATS");
        let _ = api.send(b"{\"t\":\"wa_ready\"}");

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
            if st.view == ActiveView::Detail && st.stream.tick(now) {
                let c = &st.chats[st.selected.min(MAX_CHATS - 1)];
                let _ = b
                    .style(ui.detail_body_lbl, Prop::TextOpa, 0, st.stream.opa as i32)
                    .and_then(|_| b.text(ui.detail_body_lbl, words_prefix(c.body.as_str(), st.stream.words_shown)))
                    .and_then(|_| b.submit(&lv));
            }
            let step = if st.view == ActiveView::Detail && st.stream.active() {
                STREAM_WORD_GAP_MS
            } else {
                400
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
                        let _ = api.send(b"{\"t\":\"wa_ready\"}");
                    }
                    LV if ev.y == CLICKED => {
                        let h = ev.x as u16;
                        if h == ui.inbox_sync_btn.0 {
                            motor.play(TICK);
                            let _ = api.send(b"{\"t\":\"wa_ready\"}");
                        } else if h == ui.inbox_qr_btn.0 {
                            st.view = ActiveView::Qr;
                            motor.play(TICK);
                            let _ = sync_screen(&mut b, &lv, &ui, &st);
                        } else if h == ui.qr_chats_btn.0 || h == ui.back_btn.0 {
                            st.view = ActiveView::Inbox;
                            motor.play(TICK);
                            let _ = sync_screen(&mut b, &lv, &ui, &st);
                        } else if let Some(idx) = ui.rows.iter().position(|r| r.row.0 == h) {
                            if st.chats[idx].used {
                                st.selected = idx;
                                st.chats[idx].unread = false;
                                st.view = ActiveView::Detail;
                                st.stream.start(st.chats[idx].body.as_str(), api.now());
                                motor.play(TICK);
                                let _ = b
                                    .text(ui.detail_status_lbl, "Quick reply")
                                    .and_then(|_| sync_screen(&mut b, &lv, &ui, &st));
                            }
                        } else if let Some(pidx) = ui.preset_btns.iter().position(|o| o.0 == h) {
                            let reply = PRESETS[pidx];
                            let c = &st.chats[st.selected.min(MAX_CHATS - 1)];
                            let mut frame = StrBuf::<120>::new();
                            let _ = write!(
                                frame,
                                "{{\"t\":\"reply\",\"a\":\"WhatsApp\",\"s\":\"{}\",\"r\":\"{}\"}}",
                                c.sender.as_str(),
                                reply
                            );
                            let rc = api.send(frame.as_str().as_bytes());
                            let mut st_txt = StrBuf::<44>::new();
                            if rc >= 0 {
                                let _ = write!(st_txt, "Sent: {}", reply);
                                motor.play(DONE);
                            } else {
                                let _ = write!(st_txt, "BLE busy ({})", rc);
                                motor.play(TICK);
                            }
                            let _ = b
                                .text(ui.detail_status_lbl, st_txt.as_str())
                                .and_then(|_| b.submit(&lv));
                        }
                    }
                    MESSAGE => {
                        while let Some(raw) = api.recv(&mut msg) {
                            match json_str(raw, b"t") {
                                Some("wa_linked") => {
                                    st.linked = true;
                                    st.notif_ok = json_str(raw, b"n") != Some("0")
                                        && !raw.windows(5).any(|w| w == b"\"n\":0");
                                    st.view = ActiveView::Inbox;
                                    let _ = sync_screen(&mut b, &lv, &ui, &st);
                                    motor.play(DONE);
                                }
                                Some("msg") => {
                                    let app = json_str(raw, b"a").unwrap_or("");
                                    if !app.is_empty() && !is_whatsapp_app(app) {
                                        continue;
                                    }
                                    let sender = json_str(raw, b"s").unwrap_or("Contact");
                                    let body = json_str(raw, b"b").unwrap_or("");
                                    st.upsert_msg(sender, body);
                                    let recv_now = api.now();
                                    api.keep_screen_on(true);
                                    awake_until = Some(recv_now.wrapping_add(AWAKE_MS));
                                    if st.view == ActiveView::Qr {
                                        st.view = ActiveView::Inbox;
                                    } else if st.view == ActiveView::Detail && st.selected == 0 {
                                        st.stream.start(body, recv_now);
                                    }
                                    let _ = sync_screen(&mut b, &lv, &ui, &st);
                                    motor.play(DOUBLE);
                                    let mut w = StrBuf::<40>::new();
                                    let _ = write!(w, "{}\n{}", sender, body);
                                    api.widget("WhatsApp", w.as_str());
                                }
                                Some("msg_ack") | Some("msg_preset") => {
                                    let app = json_str(raw, b"a").unwrap_or("");
                                    if !app.is_empty() && !is_whatsapp_app(app) {
                                        continue;
                                    }
                                    let r = json_str(raw, b"r").unwrap_or("Synced");
                                    let mut st_txt = StrBuf::<48>::new();
                                    let _ = write!(st_txt, "Delivered: {}", r);
                                    let _ = b
                                        .text(ui.detail_status_lbl, st_txt.as_str())
                                        .and_then(|_| b.submit(&lv));
                                    motor.play(TICK);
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
