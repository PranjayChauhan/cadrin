//! Standard watch layout primitives and typography helpers for 466x466 circular AMOLED screens.
use crate::lv::*;

pub const FONT: u8 = 0;
pub const SYSTEM_FONT: StockFont = StockFont::F32M;

// Neutral equal-channel OLED palette + stock accent constants (RGB565)
pub const BLACK: i32 = 0x0000;
pub const WHITE: i32 = 0xFFFF;
pub const GREY: i32 = 0x8410;
pub const ACCENT: i32 = 0xFA23;
pub const ROW_BG: i32 = 0x18C3;
pub const ROW_PRESSED: i32 = 0x39C7;
pub const LETTER_BG: i32 = 0x4208;

// 466x466 circular screen geometry
pub const SCREEN: i32 = 466;
pub const TITLE_Y: i32 = 56;
pub const TOP: i32 = 120;
pub const ROW_W: i32 = 434;
pub const ROW_H: i32 = 120;
pub const ROW_GAP: i32 = 8;
pub const RADIUS: i32 = 44;
pub const ICON: i32 = 96;
pub const ICON_X: i32 = (ROW_H - ICON) / 2;
pub const TEXT_X: i32 = ICON_X + ICON + 20;
pub const PAD_R: i32 = 28;

pub const CIRCLE: i32 = 0x7FFF;
pub const PRESSED: u32 = 0x20;
pub const INDICATOR: u32 = 0x02_0000;
pub const KNOB: u32 = 0x03_0000;
pub const SELECTED: u32 = 0x04_0000;

pub fn font(b: &mut Batch) -> Result<(), LvError> {
    b.font(FONT, SYSTEM_FONT)
}

pub fn theme(b: &mut Batch) -> Result<(), LvError> {
    b.style(ROOT, Prop::TextFont, 0, FONT as i32)?;
    b.style(ROOT, Prop::TextColor, 0, WHITE)
}

pub fn page(b: &mut Batch) -> Result<(Obj, Obj), LvError> {
    let page = b.create(Class::Obj, ROOT)?;
    b.size(page, SCREEN, SCREEN)?;
    for p in [Prop::PadLeft, Prop::PadRight, Prop::BorderWidth, Prop::Radius, Prop::BgOpa] {
        b.style(page, p, 0, 0)?;
    }
    b.style(page, Prop::PadTop, 0, TITLE_Y)?;
    b.style(page, Prop::PadBottom, 0, SCREEN - TITLE_Y - ROW_H)?;
    b.style(page, Prop::PadRow, 0, ROW_GAP)?;
    b.flex(page, Flow::Column, FlexAlign::Start, FlexAlign::Center, FlexAlign::Start)?;
    let bar = b.scroll_bar(page)?;
    b.knob(page)?;
    Ok((page, bar))
}

pub fn title(b: &mut Batch, parent: Obj, text: &str) -> Result<Obj, LvError> {
    let t = b.create(Class::Label, parent)?;
    b.size(t, ROW_W, TOP - TITLE_Y - ROW_GAP)?;
    b.style(t, Prop::TextAlign, 0, 2)?;
    b.style(t, Prop::TextColor, 0, ACCENT)?;
    b.text(t, text)?;
    Ok(t)
}

pub fn card(b: &mut Batch, parent: Obj, h: i32) -> Result<Obj, LvError> {
    let c = b.create(Class::Obj, parent)?;
    b.size(c, ROW_W, h)?;
    b.style(c, Prop::BgColor, 0, ROW_BG)?;
    b.style(c, Prop::BgOpa, 0, 255)?;
    b.style(c, Prop::Radius, 0, RADIUS)?;
    b.style(c, Prop::BorderWidth, 0, 0)?;
    b.flags(c, &[], &[Flag::Scrollable])?;
    Ok(c)
}

pub fn row(b: &mut Batch, parent: Obj, letter: &str, name: &str, detail: &str) -> Result<Obj, LvError> {
    let r = card(b, parent, ROW_H)?;
    b.style(r, Prop::BgColor, PRESSED, ROW_PRESSED)?;
    b.events(r, &[Ev::Clicked])?;
    let circle = b.create(Class::Obj, r)?;
    b.size(circle, ICON, ICON)?;
    b.align(circle, Align::LeftMid, ICON_X as i16, 0)?;
    b.style(circle, Prop::BgColor, 0, LETTER_BG)?;
    b.style(circle, Prop::BgOpa, 0, 255)?;
    b.style(circle, Prop::Radius, 0, CIRCLE)?;
    b.flags(circle, &[], &[Flag::Clickable, Flag::Scrollable])?;
    let l = b.create(Class::Label, circle)?;
    b.text(l, letter)?;
    b.align(l, Align::Center, 0, 0)?;
    let n = b.create(Class::Label, r)?;
    b.text(n, name)?;
    b.align(n, Align::LeftMid, TEXT_X as i16, 0)?;
    let d = b.create(Class::Label, r)?;
    b.text(d, detail)?;
    b.style(d, Prop::TextColor, 0, GREY)?;
    b.align(d, Align::RightMid, -PAD_R as i16, 0)?;
    Ok(r)
}

pub fn slider(b: &mut Batch, obj: Obj) -> Result<(), LvError> {
    for (part, color) in [(0, LETTER_BG), (INDICATOR, ACCENT), (KNOB, WHITE)] {
        b.style(obj, Prop::BgColor, part, color)?;
        b.style(obj, Prop::BgOpa, part, 255)?;
        b.style(obj, Prop::Radius, part, CIRCLE)?;
    }
    Ok(())
}

pub fn arc(b: &mut Batch, obj: Obj, width: i32) -> Result<(), LvError> {
    for (part, color) in [(0, LETTER_BG), (INDICATOR, ACCENT)] {
        b.style(obj, Prop::ArcColor, part, color)?;
        b.style(obj, Prop::ArcOpa, part, 255)?;
        b.style(obj, Prop::ArcWidth, part, width)?;
        b.style(obj, Prop::ArcRounded, part, 1)?;
    }
    Ok(())
}
