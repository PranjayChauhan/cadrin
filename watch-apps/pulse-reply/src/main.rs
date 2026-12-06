//! Pulse Reply (cadrin.msg.reply) — WhatsApp & Telegram quick-reply receiver
//! Decodes Cadrin ABI 1.1 JSON frames:
//!   {"t":"msg","a":"WhatsApp","s":"Sender","b":"Message preview"}
//!   {"t":"msg_ack","ok":1,"r":"On my way"}
//!   {"t":"msg_preset","r":"On my way"}
//! Sends back quick-reply taps:
//!   {"t":"reply","r":"On my way"}
#![cfg_attr(target_os = "none", no_std, no_main)]

#[cfg(not(target_os = "none"))]
fn main() {}

#[cfg(target_os = "none")]
mod device {
    use cmf_wp2_app::lv::*;
    use cmf_wp2_app::stock;
    use cmf_wp2_app::{Api, BUTTON, LV, MESSAGE, MSG_MAX, PAUSE};
    use cmf_wp2_ui::haptic::{DONE, DOUBLE, Motor, TICK};
    use core::fmt::{self, Write};

    cmf_wp2_app::entry!(main);
    cmf_wp2_app::app_icon!();
    cmf_wp2_app::app_features!(cmf_wp2_app::WIDGET | cmf_wp2_app::PAGE);

    const SMALL_FONT: u8 = 1;
    const CLICKED: i16 = 7;

    const SURFACE: i32 = 0x10A2;
    const SURFACE_PRESSED: i32 = 0x2966;
    const BORDER: i32 = 0x2945;
    const INK_PRIMARY: i32 = 0xF79E;
    const INK_MUTED: i32 = 0x8C71;
    const SIGNAL_RED: i32 = 0xF843;
    const STATUS_OK: i32 = 0x3693;

    const PRESETS: [&str; 4] = [
        "On my way",
        "Call you soon",
        "Sounds good!",
        "In a meeting",
    ];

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

    struct Ui {
        header_lbl: Obj,
        body_lbl: Obj,
        status_lbl: Obj,
        preset_btns: [Obj; 4],
    }

    fn build_ui(b: &mut Batch, lv: &Lv) -> Result<Ui, LvError> {
        stock::theme(b)?;
        let (page, _bar) = stock::page(b)?;
        b.style(page, Prop::PadTop, 0, 44)?;
        b.style(page, Prop::PadRow, 0, 10)?;

        let title = b.create(Class::Label, page)?;
        b.size(title, 380, CONTENT)?;
        b.style(title, Prop::TextAlign, 0, 2)?;
        b.style(title, Prop::TextColor, 0, SIGNAL_RED)?;
        b.text(title, "PULSE REPLY")?;

        // Incoming message card
        let card = b.create(Class::Obj, page)?;
        b.size(card, 396, 152)?;
        b.style(card, Prop::BgColor, 0, SURFACE)?;
        b.style(card, Prop::BgOpa, 0, 255)?;
        b.style(card, Prop::Radius, 0, 28)?;
        b.style(card, Prop::BorderWidth, 0, 1)?;
        b.style(card, Prop::BorderColor, 0, BORDER)?;
        b.flags(card, &[], &[Flag::Scrollable])?;

        let header_lbl = b.create(Class::Label, card)?;
        b.size(header_lbl, 352, CONTENT)?;
        b.align(header_lbl, Align::TopLeft, 22, 16)?;
        b.style(header_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(header_lbl, Prop::TextColor, 0, STATUS_OK)?;
        let _ = b.long_mode(header_lbl, LongMode::Dot);
        b.text(header_lbl, "WHATSAPP · TELEGRAM")?;

        let body_lbl = b.create(Class::Label, card)?;
        b.size(body_lbl, 352, 86)?;
        b.align(body_lbl, Align::TopLeft, 22, 50)?;
        b.style(body_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(body_lbl, Prop::TextColor, 0, INK_PRIMARY)?;
        let _ = b.long_mode(body_lbl, LongMode::Wrap);
        b.text(body_lbl, "Waiting for incoming chat or Cadrin preset...")?;

        let status_lbl = b.create(Class::Label, page)?;
        b.size(status_lbl, 360, CONTENT)?;
        b.style(status_lbl, Prop::TextAlign, 0, 2)?;
        b.style(status_lbl, Prop::TextFont, 0, SMALL_FONT as i32)?;
        b.style(status_lbl, Prop::TextColor, 0, INK_MUTED)?;
        b.text(status_lbl, "TAP PRESET TO REPLY")?;

        b.submit(lv)?;

        let mut preset_btns = [ROOT; 4];
        for (i, label) in PRESETS.iter().enumerate() {
            let btn = b.create(Class::Btn, page)?;
            b.size(btn, 364, 66)?;
            b.style(btn, Prop::BgColor, 0, SURFACE)?;
            b.style(btn, Prop::BgColor, stock::PRESSED, SURFACE_PRESSED)?;
            b.style(btn, Prop::BgOpa, 0, 255)?;
            b.style(btn, Prop::Radius, 0, 33)?;
            b.style(btn, Prop::BorderWidth, 0, 1)?;
            b.style(btn, Prop::BorderColor, 0, BORDER)?;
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

        Ok(Ui {
            header_lbl,
            body_lbl,
            status_lbl,
            preset_btns,
        })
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
        api.widget("Pulse Reply", "LISTENING FOR\nCHATS");
        let _ = api.send(b"{\"t\":\"reply_ready\"}");

        let mut motor = Motor::new(api);
        let mut msg = [0u8; MSG_MAX];
        loop {
            motor.update();
            let wait = motor.wait().unwrap_or(u32::MAX).max(1);
            let Some(ev) = api.event(wait) else { continue };
            match ev.kind {
                BUTTON => break,
                PAUSE => motor.off(),
                LV => {
                    if ev.y == CLICKED {
                        let h = ev.x as u16;
                        if let Some(idx) = ui.preset_btns.iter().position(|o| o.0 == h) {
                            let reply = PRESETS[idx];
                            let mut frame = StrBuf::<96>::new();
                            let _ = write!(frame, "{{\"t\":\"reply\",\"r\":\"{}\"}}", reply);
                            let rc = api.send(frame.as_str().as_bytes());
                            let mut st = StrBuf::<40>::new();
                            if rc >= 0 {
                                let _ = write!(st, "SENT: {}", reply);
                                motor.play(DONE);
                            } else {
                                let _ = write!(st, "BLE BUSY ({})", rc);
                                motor.play(TICK);
                            }
                            let _ = b.text(ui.status_lbl, st.as_str()).and_then(|_| b.submit(&lv));
                        }
                    }
                }
                MESSAGE => {
                    while let Some(raw) = api.recv(&mut msg) {
                        match json_str(raw, b"t") {
                            Some("msg") => {
                                let app = json_str(raw, b"a").unwrap_or("CHAT");
                                let sender = json_str(raw, b"s").unwrap_or("Contact");
                                let body = json_str(raw, b"b").unwrap_or("");
                                let mut hdr = StrBuf::<48>::new();
                                let _ = write!(hdr, "{} · {}", app, sender);
                                let _ = api.keep_screen_on(true);
                                let _ = b
                                    .text(ui.header_lbl, hdr.as_str())
                                    .and_then(|_| b.text(ui.body_lbl, body))
                                    .and_then(|_| b.text(ui.status_lbl, "NEW MESSAGE"))
                                    .and_then(|_| b.submit(&lv));
                                motor.play(DOUBLE);
                                let mut w = StrBuf::<40>::new();
                                let _ = write!(w, "{}\n{}", sender, body);
                                api.widget("Pulse Reply", w.as_str());
                            }
                            Some("msg_ack") | Some("msg_preset") => {
                                let r = json_str(raw, b"r").unwrap_or("Synced");
                                let mut st = StrBuf::<48>::new();
                                let _ = write!(st, "ACK: {}", r);
                                let _ = b.text(ui.status_lbl, st.as_str()).and_then(|_| b.submit(&lv));
                                motor.play(TICK);
                            }
                            _ => {}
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
