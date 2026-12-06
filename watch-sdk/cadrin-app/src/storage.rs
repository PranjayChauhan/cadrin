//! Storage Service v1 read-only NAND, partition, and installed-slot inspector.
use crate::Api;
use core::sync::atomic::{AtomicBool, Ordering};

pub const UNSUPPORTED: i32 = -95;
pub const MAX_FILES: usize = 96;
pub const PATH_BYTES: usize = 96;

static BUSY: AtomicBool = AtomicBool::new(false);
static mut REQ_BUF: [u8; 132] = [0; 132];

pub struct Storage<'a>(&'a Api);

#[derive(Clone, Copy, Default, Debug, PartialEq, Eq)]
pub struct Capabilities {
    pub version: u16,
    pub app_slots: u8,
    pub max_partitions: u8,
    pub max_files: u16,
    pub max_directories: u16,
    pub path_bytes: u16,
    pub icon_sizes: u8,
}

#[derive(Clone, Copy, Default, Debug)]
pub struct Partition {
    pub name: [u8; 8],
    pub kind: u8,
    pub file_id: u8,
    pub device: u8,
    pub mirror: u8,
    pub offset: u32,
    pub allocated: u32,
}

impl Partition {
    pub fn name(&self) -> &str {
        nul_str(&self.name)
    }
}

#[derive(Clone, Copy, Default, Debug)]
pub struct Filesystem {
    pub total: u32,
    pub free: u32,
    pub apps: u32,
    pub app_data: u32,
    pub widgets: u32,
    pub loader: u32,
    pub installed_apps: u32,
    pub allocation_unit: u32,
}

#[derive(Clone, Copy, Default, Debug)]
pub struct InstalledApp {
    pub slot: u8,
    pub name: [u8; 24],
    pub version: u32,
    pub has_icon: bool,
}

impl InstalledApp {
    pub fn name(&self) -> &str {
        nul_str(&self.name)
    }
}

#[derive(Clone, Copy, Debug)]
pub struct File {
    pub path: [u8; PATH_BYTES],
    pub size: u32,
}

impl File {
    pub fn path(&self) -> &str {
        nul_str(&self.path)
    }
}

#[derive(Clone, Copy, Default, Debug, PartialEq, Eq)]
pub struct ScanProgress {
    pub files: u16,
    pub complete: bool,
    pub partial: bool,
    pub error: i32,
}

fn nul_str(bytes: &[u8]) -> &str {
    let n = bytes.iter().position(|&b| b == 0).unwrap_or(bytes.len());
    core::str::from_utf8(&bytes[..n]).unwrap_or("")
}

fn u16_le(b: &[u8], off: usize) -> u16 {
    u16::from_le_bytes([b[off], b[off + 1]])
}

fn u32_le(b: &[u8], off: usize) -> u32 {
    u32::from_le_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]])
}

impl<'a> Storage<'a> {
    pub fn open(api: &'a Api) -> Result<Self, i32> {
        if api.abi_minor < 2 {
            return Err(UNSUPPORTED);
        }
        let s = Self(api);
        match s.capabilities() {
            Ok(c) if c.version == 1 => Ok(s),
            Ok(_) | Err(-22) | Err(UNSUPPORTED) => Err(UNSUPPORTED),
            Err(e) => Err(e),
        }
    }

    fn rpc(&self, op: u8, index: u16) -> Result<[u8; 124], i32> {
        if BUSY.swap(true, Ordering::Acquire) {
            return Err(-16);
        }
        let ptr = core::ptr::addr_of_mut!(REQ_BUF);
        unsafe {
            ptr.write([0; 132]);
            let b = &mut *ptr;
            b[..4].copy_from_slice(&[0x19, 128, 0, 0]);
            b[4] = op;
            b[5..7].copy_from_slice(&index.to_le_bytes());
        }
        let rc = (self.0.lv_submit)(ptr.cast(), 132);
        let mut out = [0u8; 124];
        if rc >= 0 {
            unsafe {
                out.copy_from_slice(&(&*ptr)[8..]);
            }
        }
        BUSY.store(false, Ordering::Release);
        if rc < 0 {
            Err(rc)
        } else {
            Ok(out)
        }
    }

    pub fn capabilities(&self) -> Result<Capabilities, i32> {
        let b = self.rpc(0, 0)?;
        Ok(Capabilities {
            version: u16_le(&b, 0),
            app_slots: b[2],
            max_partitions: b[3],
            max_files: u16_le(&b, 4),
            max_directories: u16_le(&b, 6),
            path_bytes: u16_le(&b, 8),
            icon_sizes: b[10],
        })
    }

    pub fn filesystem(&self) -> Result<Filesystem, i32> {
        let b = self.rpc(1, 0)?;
        Ok(Filesystem {
            total: u32_le(&b, 0),
            free: u32_le(&b, 4),
            apps: u32_le(&b, 8),
            app_data: u32_le(&b, 12),
            widgets: u32_le(&b, 16),
            loader: u32_le(&b, 20),
            installed_apps: u32_le(&b, 24),
            allocation_unit: u32_le(&b, 28),
        })
    }

    pub fn partition_count(&self) -> Result<u8, i32> {
        Ok(self.rpc(2, 0)?[0])
    }

    pub fn partition(&self, index: u8) -> Result<Partition, i32> {
        let b = self.rpc(3, index as u16)?;
        let mut name = [0u8; 8];
        name.copy_from_slice(&b[..8]);
        Ok(Partition {
            name,
            kind: b[8],
            file_id: b[9],
            device: b[10],
            mirror: b[11],
            offset: u32_le(&b, 12),
            allocated: u32_le(&b, 16),
        })
    }

    pub fn installed_app(&self, slot: u8) -> Result<Option<InstalledApp>, i32> {
        let b = self.rpc(4, slot as u16)?;
        if b[0] == 0 {
            return Ok(None);
        }
        let mut name = [0u8; 24];
        name.copy_from_slice(&b[4..28]);
        Ok(Some(InstalledApp {
            slot: b[2],
            name,
            version: u32_le(&b, 28),
            has_icon: b[1] != 0,
        }))
    }

    pub fn begin_scan(&self) -> Result<(), i32> {
        self.rpc(5, 0).map(|_| ())
    }

    pub fn scan_step(&self) -> Result<ScanProgress, i32> {
        let b = self.rpc(6, 0)?;
        Ok(ScanProgress {
            files: u16_le(&b, 0),
            complete: b[2] != 0,
            partial: b[3] != 0,
            error: u32_le(&b, 4) as i32,
        })
    }

    pub fn cancel_scan(&self) -> Result<(), i32> {
        self.rpc(7, 0).map(|_| ())
    }

    pub fn file(&self, index: u16) -> Result<File, i32> {
        let b = self.rpc(8, index)?;
        let mut path = [0u8; PATH_BYTES];
        path.copy_from_slice(&b[4..100]);
        Ok(File {
            path,
            size: u32_le(&b, 0),
        })
    }
}
