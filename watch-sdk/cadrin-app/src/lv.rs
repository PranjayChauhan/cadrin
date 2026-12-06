//! ABI 1.2 LVGL command batch encoder for the CMF Watch Pro 2 display server.
use core::sync::atomic::{AtomicBool, Ordering};

pub const BUF: usize = 2048;
pub const FOCUSED: i16 = 100;
pub const FOCUS_CARDS: u16 = 0xFFFF;
pub const CHECKED: u32 = 0x01;
pub const CONTENT: i32 = 0x2000_07D1;

const MAX_OBJS: usize = 192;
const FREE: u8 = 0xFF;
const SCROLLBAR: u8 = 7;
const INVALID: LvError = LvError::Code(-22);

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum IconSize {
    Thumbnail = 64,
    Native = 96,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Obj(pub u16);

pub const ROOT: Obj = Obj(0);

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Class {
    Obj = 0,
    Label = 1,
    Btn = 2,
    Arc = 3,
    Bar = 4,
    Slider = 5,
    Roller = 6,
    Pager = 8,
    Page = 9,
    PagerH = 10,
    Music = 11,
    Image = 12,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Align {
    Default = 0,
    TopLeft,
    TopMid,
    TopRight,
    BottomLeft,
    BottomMid,
    BottomRight,
    LeftMid,
    RightMid,
    Center,
    OutTopLeft,
    OutTopMid,
    OutTopRight,
    OutBottomLeft,
    OutBottomMid,
    OutBottomRight,
    OutLeftTop,
    OutLeftMid,
    OutLeftBottom,
    OutRightTop,
    OutRightMid,
    OutRightBottom,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u32)]
pub enum Flag {
    Hidden = 1 << 0,
    Clickable = 1 << 1,
    Checkable = 1 << 3,
    Scrollable = 1 << 4,
    ScrollElastic = 1 << 5,
    ScrollMomentum = 1 << 6,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Ev {
    Pressed = 0,
    Clicked = 1,
    LongPressed = 2,
    Released = 3,
    ValueChanged = 4,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Flow {
    Row = 0,
    Column = 1,
    RowWrap = 4,
    ColumnWrap = 5,
    RowReverse = 8,
    ColumnReverse = 9,
    RowWrapReverse = 12,
    ColumnWrapReverse = 13,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum FlexAlign {
    Start = 0,
    End = 1,
    Center = 2,
    SpaceEvenly = 3,
    SpaceAround = 4,
    SpaceBetween = 5,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u16)]
pub enum Prop {
    Width = 1,
    Height = 4,
    MaxHeight = 6,
    X = 7,
    Y = 8,
    Align = 9,
    Layout = 10,
    Radius = 11,
    PadTop = 16,
    PadBottom = 17,
    PadLeft = 18,
    PadRight = 19,
    PadRow = 20,
    PadColumn = 21,
    BaseDir = 22,
    BgColor = 32,
    BgOpa = 33,
    BgGradColor = 34,
    BorderColor = 48,
    BorderWidth = 50,
    OutlineWidth = 53,
    OutlineColor = 54,
    OutlineOpa = 55,
    ImgOpa = 70,
    ImgRecolor = 71,
    ImgRecolorOpa = 72,
    ArcWidth = 80,
    ArcRounded = 81,
    ArcColor = 82,
    ArcOpa = 83,
    TextColor = 85,
    TextOpa = 86,
    TextFont = 87,
    TextLineSpace = 89,
    TextAlign = 91,
    Opa = 96,
    TranslateX = 107,
    TranslateY = 108,
    FlexFlow = 113,
    FlexMainPlace = 114,
    FlexCrossPlace = 115,
    FlexTrackPlace = 116,
}

impl Prop {
    pub const ALL: [Prop; 42] = {
        use Prop::*;
        [
            Width, Height, MaxHeight, X, Y, Align, Layout, Radius, PadTop, PadBottom, PadLeft, PadRight, PadRow,
            PadColumn, BaseDir, BgColor, BgOpa, BgGradColor, BorderColor, BorderWidth, OutlineWidth, OutlineColor,
            OutlineOpa, ImgOpa, ImgRecolor, ImgRecolorOpa, ArcWidth, ArcRounded, ArcColor, ArcOpa, TextColor, TextOpa,
            TextFont, TextLineSpace, TextAlign, Opa, TranslateX, TranslateY, FlexFlow, FlexMainPlace, FlexCrossPlace,
            FlexTrackPlace,
        ]
    };
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum StockFont {
    F18M,
    F24L,
    F24M,
    F24R,
    F28M,
    F28R,
    F30R,
    F32M,
    F32R,
    F34R,
    F36L,
    F36M,
    F36N,
    F36R,
    F44L,
    F48M,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum LongMode {
    Wrap = 0,
    Dot = 1,
    Scroll = 2,
    ScrollCircular = 3,
    Clip = 4,
}

pub const fn pct(n: i32) -> i32 {
    0x2000_0000 | if n < 0 { 1000 - n } else { n }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum LvError {
    Full,
    Budget,
    Code(i32),
}

#[derive(Clone, Copy)]
pub struct Lv(pub(crate) extern "C" fn(*const u8, usize) -> i32);

impl Lv {
    pub fn submit(&self, records: &[u8]) -> i32 {
        (self.0)(records.as_ptr(), records.len())
    }
}

static mut CMD_BUF: [u8; BUF] = [0; BUF];
static BATCH_TAKEN: AtomicBool = AtomicBool::new(false);

pub struct Batch {
    buf: &'static mut [u8; BUF],
    len: usize,
    class: [u8; MAX_OBJS + 1],
    parent: [u16; MAX_OBJS + 1],
}

impl Batch {
    pub fn new() -> Option<Self> {
        if BATCH_TAKEN.swap(true, Ordering::Relaxed) {
            return None;
        }
        Some(Self::with_buf(unsafe { &mut *core::ptr::addr_of_mut!(CMD_BUF) }))
    }

    pub fn with_buf(buf: &'static mut [u8; BUF]) -> Self {
        let mut class = [FREE; MAX_OBJS + 1];
        class[0] = Class::Obj as u8;
        Self {
            buf,
            len: 0,
            class,
            parent: [0; MAX_OBJS + 1],
        }
    }

    pub fn bytes(&self) -> &[u8] {
        &self.buf[..self.len]
    }

    fn emit(&mut self, op: u8, handle: u16, parts: &[&[u8]]) -> Result<(), LvError> {
        let payload_len: usize = parts.iter().map(|p| p.len()).sum();
        if payload_len > 255 {
            return Err(INVALID);
        }
        if self.len + 4 + payload_len > BUF {
            return Err(LvError::Full);
        }
        let mut pos = self.len;
        self.buf[pos] = op;
        self.buf[pos + 1] = payload_len as u8;
        self.buf[pos + 2..pos + 4].copy_from_slice(&handle.to_le_bytes());
        pos += 4;
        for part in parts {
            self.buf[pos..pos + part.len()].copy_from_slice(part);
            pos += part.len();
        }
        self.len = pos;
        Ok(())
    }

    fn alloc_handle(&self) -> Result<u16, LvError> {
        (1..=MAX_OBJS)
            .find(|&h| self.class[h] == FREE)
            .map(|h| h as u16)
            .ok_or(LvError::Budget)
    }

    fn is_live(&self, obj: Obj) -> bool {
        self.class.get(obj.0 as usize).is_some_and(|&c| c != FREE)
    }

    pub fn create(&mut self, class: Class, parent: Obj) -> Result<Obj, LvError> {
        let h = self.alloc_handle()?;
        self.emit(0x01, h, &[&[class as u8], &parent.0.to_le_bytes()])?;
        self.class[h as usize] = class as u8;
        self.parent[h as usize] = parent.0;
        Ok(Obj(h))
    }

    pub fn del(&mut self, obj: Obj) -> Result<(), LvError> {
        if obj == ROOT
            || !self.is_live(obj)
            || matches!(self.class[obj.0 as usize], SCROLLBAR | 9)
        {
            return Err(INVALID);
        }
        self.emit(0x02, obj.0, &[])?;
        self.class[obj.0 as usize] = FREE;
        loop {
            let mut pruned = false;
            for h in 1..=MAX_OBJS {
                if self.class[h] != FREE && self.class[self.parent[h] as usize] == FREE {
                    self.class[h] = FREE;
                    pruned = true;
                }
            }
            if !pruned {
                return Ok(());
            }
        }
    }

    pub fn size(&mut self, obj: Obj, w: i32, h: i32) -> Result<(), LvError> {
        self.emit(0x03, obj.0, &[&w.to_le_bytes(), &h.to_le_bytes()])
    }

    pub fn align(&mut self, obj: Obj, align: Align, x: i16, y: i16) -> Result<(), LvError> {
        self.emit(0x04, obj.0, &[&[align as u8], &x.to_le_bytes(), &y.to_le_bytes()])
    }

    pub fn flags(&mut self, obj: Obj, set: &[Flag], clear: &[Flag]) -> Result<(), LvError> {
        let mask = |list: &[Flag]| list.iter().fold(0u32, |acc, &f| acc | f as u32);
        self.emit(0x05, obj.0, &[&mask(set).to_le_bytes(), &mask(clear).to_le_bytes()])
    }

    pub fn style(&mut self, obj: Obj, prop: Prop, sel: u32, value: i32) -> Result<(), LvError> {
        self.emit(
            0x06,
            obj.0,
            &[&(prop as u16).to_le_bytes(), &sel.to_le_bytes(), &value.to_le_bytes()],
        )
    }

    pub fn font(&mut self, slot: u8, font: StockFont) -> Result<(), LvError> {
        self.emit(0x07, 0, &[&[slot, font as u8]])
    }

    pub fn text(&mut self, obj: Obj, text: &str) -> Result<(), LvError> {
        if text.len() > 128 {
            return Err(INVALID);
        }
        self.emit(0x08, obj.0, &[text.as_bytes()])
    }

    pub fn value(&mut self, obj: Obj, v: i32, anim: bool) -> Result<(), LvError> {
        self.emit(0x09, obj.0, &[&v.to_le_bytes(), &[anim as u8]])
    }

    pub fn range(&mut self, obj: Obj, min: i32, max: i32) -> Result<(), LvError> {
        if !self.is_live(obj)
            || !matches!(self.class[obj.0 as usize], 4 | 5)
        {
            return Err(INVALID);
        }
        self.emit(0x0A, obj.0, &[&min.to_le_bytes(), &max.to_le_bytes()])
    }

    pub fn options(&mut self, obj: Obj, options: &str, infinite: bool) -> Result<(), LvError> {
        if options.len() > 240 {
            return Err(INVALID);
        }
        self.emit(0x0B, obj.0, &[&[infinite as u8], options.as_bytes()])
    }

    pub fn events(&mut self, obj: Obj, events: &[Ev]) -> Result<(), LvError> {
        let mask = events.iter().fold(0u8, |acc, &e| acc | (1u8 << (e as u8)));
        self.emit(0x0C, obj.0, &[&[mask]])
    }

    pub fn flex(
        &mut self,
        obj: Obj,
        flow: Flow,
        main: FlexAlign,
        cross: FlexAlign,
        track: FlexAlign,
    ) -> Result<(), LvError> {
        self.emit(0x0D, obj.0, &[&[flow as u8, main as u8, cross as u8, track as u8]])
    }

    pub fn scroll_bar(&mut self, target: Obj) -> Result<Obj, LvError> {
        let h = self.alloc_handle()?;
        self.emit(0x0E, h, &[&target.0.to_le_bytes()])?;
        self.class[h as usize] = SCROLLBAR;
        self.parent[h as usize] = target.0;
        Ok(Obj(h))
    }

    pub fn knob(&mut self, obj: Obj) -> Result<(), LvError> {
        self.emit(0x0F, obj.0, &[])
    }

    pub fn angles(&mut self, obj: Obj, start: u16, end: u16, rotation: u16) -> Result<(), LvError> {
        self.emit(
            0x10,
            obj.0,
            &[&start.to_le_bytes(), &end.to_le_bytes(), &rotation.to_le_bytes()],
        )
    }

    pub fn focus(&mut self, obj: Obj, icon: u16) -> Result<(), LvError> {
        self.emit(0x11, obj.0, &[&icon.to_le_bytes()])
    }

    pub fn long_mode(&mut self, obj: Obj, mode: LongMode) -> Result<(), LvError> {
        self.emit(0x12, obj.0, &[&[mode as u8]])
    }

    pub fn set_image(&mut self, img: Obj, px: &'static [u16], w: u16, h: u16) -> Result<(), LvError> {
        if !self.is_live(img)
            || self.class[img.0 as usize] != Class::Image as u8
            || !(1..=466).contains(&w)
            || !(1..=466).contains(&h)
            || px.len() < usize::from(w) * usize::from(h)
        {
            return Err(INVALID);
        }
        let ptr = px.as_ptr() as u32;
        self.emit(
            0x19,
            img.0,
            &[&ptr.to_le_bytes(), &w.to_le_bytes(), &h.to_le_bytes(), &[4]],
        )
    }

    pub fn image(&mut self, parent: Obj) -> Result<Obj, LvError> {
        self.create(Class::Image, parent)
    }

    pub fn installed_app_icon(&mut self, obj: Obj, slot: u8, size: IconSize) -> Result<(), LvError> {
        self.emit(0x1A, obj.0, &[&[slot, size as u8]])
    }

    pub fn clear(&mut self) {
        self.len = 0;
    }

    pub fn submit(&mut self, lv: &Lv) -> Result<(), LvError> {
        let rc = if self.len == 0 { 0 } else { lv.submit(self.bytes()) };
        self.len = 0;
        if rc == 0 {
            Ok(())
        } else {
            Err(LvError::Code(rc))
        }
    }
}

#[cfg(test)]
mod tests {
    extern crate std;
    use super::*;
    use std::boxed::Box;

    fn test_batch() -> Batch {
        Batch::with_buf(Box::leak(Box::new([0u8; BUF])))
    }

    #[test]
    fn encodes_create_style_text_and_image_records() {
        static PX: [u16; 4] = [0xFFFF; 4];
        let mut b = test_batch();
        let lbl = b.create(Class::Label, ROOT).unwrap();
        assert_eq!(lbl, Obj(1));
        b.text(lbl, "Cadrin").unwrap();
        let img = b.image(ROOT).unwrap();
        b.set_image(img, &PX, 2, 2).unwrap();
        assert!(b.bytes().len() > 20);
        b.del(lbl).unwrap();
        assert_eq!(b.create(Class::Obj, ROOT), Ok(Obj(1)));
    }
}
