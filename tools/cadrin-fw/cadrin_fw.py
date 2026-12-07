#!/usr/bin/env python3
"""Cadrin Firmware Builder — standalone pure-stdlib JX402 (CMF Watch Pro 2) firmware patcher.

Builds a clean Cadrin OS firmware image from stock JX402 V1.0.0.73 without FMC tools:
  - Patches app.bin with Cadrin's compiled `cadrin-stub.bin` ("Cadrin" + Dot Dial drawer icon)
  - Stamps Settings -> About with `1.0.0.73-CAD` (configurable via --suffix, never `-fmc`)
  - Repacks inner TEMP.bin and outer AOTA container with verified ACTH + CRC32 checksums

Subcommands:
  cadrin_fw.py patch-app --stock app_073.bin --stub cadrin-stub.bin --suffix -CAD -o cadrin-app.bin
  cadrin_fw.py ota-image --stock-ota JX402_V1.0.0.73.bin --stub cadrin-stub.bin --suffix -CAD -o cadrin-ota-wp2.bin
  cadrin_fw.py verify <cadrin-ota-wp2.bin | cadrin-app.bin>
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import hashlib
import lzma
from pathlib import Path
import re
import struct
import sys
import zlib

# Stock JX402 (CMF Watch Pro 2) 1.0.0.73 constants
STOCK_SHA256_PREFIX = "30e7978c39d8fb79"
APP_VBASE = 0x10000000
STUB_OFFSET = 0x25A080
STUB_MAX = 0x6000
NOR_APP_SIZE = 0x34B000

HEAP_LITERALS = (0x188508, 0x188588, 0x1885F4)
HEAP_OLD = 0x676B80
HEAP_NEW = 0x675B80

STUB_HEADER_V1 = struct.Struct("<4sIIIIIII")
STUB_HEADER_V2 = struct.Struct("<4sIIIIIII5I")
WGT_REG = 0x101EFC88
WGT_ID = 0x40
WGT_ENTRY = struct.Struct("<BBHII5I")

VIEW_TABLE, VIEW_TABLE_END = 0x100004B8, 0x100013E8
VIEW_START_LITERALS = (0x1018BC24, 0x1018DF3C)
VIEW_END_LITERALS = (0x1018BC28, 0x1018DF40)
VIEW_ID = 0xF0
PAGE_VIEWS = range(0xF8, 0x108)

BOOT_CALL = 0x101884FA
STOCK_HEAP_INIT = 0x10146AA4
BLE_CALL = 0x100D34F0
STOCK_BLE_READ = 0x100CC284
APPLIST_LAYOUT = 0x101EB160
STOCK_APPLIST_LAYOUT = 0x1005EEE5

WF_BOOT, WF_SAVED, POWER_DOWN, FORCED_REBOOT, WF_PARSE = range(5)
GUARD_WP2 = (
    (0x100DE098, 0x101B93B6, WF_BOOT),
    (0x100B2264, 0x100DD16C, WF_SAVED),
    (0x100DD1F6, 0x100DD16C, WF_SAVED),
    (0x100DD42E, 0x100DD16C, WF_SAVED),
    (0x100DE1E8, 0x100DD16C, WF_SAVED),
    (0x10148C9E, 0x1014A8FC, POWER_DOWN),
    (0x10148D32, 0x1014A8FC, POWER_DOWN),
    (0x101CE678, 0x100C6234, FORCED_REBOOT),
    (0x100DD2A6, 0x100DC3C0, WF_PARSE),
)

# Optional 4th vibration level ("Weak")
LEVELS = 0x101F4A00
LEVELS_LITERALS = (0x100E17F0, 0x100E1810)
LEVELS_BOUNDS = (0x100E17CE, 0x100E17FA)
ROLLER_FORMAT = 0x1021D65D
ROLLER_FORMAT_LITERALS = (0x100BBADC, 0x100BBBD0)
CROWN_MAX = 0x100BB892
WEAK_TABLE = 0x10259E80
WEAK_FORMAT = WEAK_TABLE + 16
WEAK_LABEL = "Weak"
MOTOR_HOOK = 0x10259F00
STOCK_PREVIEW, STOCK_SET_LEVEL, STOCK_GET_LEVEL = 0x100BB730, 0x100BB6F4, 0x100BB6B8
PREVIEW_CALLS = ((0x100BB8AE, "b.w"), (0x100BB938, "bl"))
SET_LEVEL_CALLS = (0x100BBC00,)
GET_LEVEL_CALLS = (0x100BB966, 0x100BBA3E)
SWAP_2_3 = bytes.fromhex("022803d0032802d1022000e00320")
SETLIST_SUBTITLE = 0x100B54B2
SETLIST_SUBTITLE_ADD = 0x100B54B8
STOCK_SUBTITLE = (bytes.fromhex("04ebc303"), bytes.fromhex("03f5d673"))
NOP_W = bytes.fromhex("aff30080")

# About-page version label locator constants
MAX_ABOUT_LABEL = 19
ABOUT_VIEW = b"about_view"

# AOTA container constants
AOTA_DIR_START = 0x200
AOTA_DIR_ENTRY = struct.Struct("<16sIIII")
AOTA_HEADER_SIZE = 0x400
AOTA_ALIGN = 0x200


@dataclass(frozen=True)
class AboutSites:
    version: str
    page_add: int
    page_rd: int


def sum32(data: bytes) -> int:
    padded = bytes(data) + bytes(-len(data) % 4)
    return sum(struct.unpack(f"<{len(padded) // 4}I", padded)) & 0xFFFFFFFF


def fix_acth(app: bytearray, size: int | None = None) -> None:
    if len(app) % 4:
        raise ValueError("app.bin length must be 4-byte aligned")
    body_size = (len(app) - 0x200) if size is None else size
    struct.pack_into("<I", app, 0x18, body_size)
    struct.pack_into("<I", app, 0x1C, 0)
    struct.pack_into("<I", app, 0x20, 0)
    struct.pack_into("<I", app, 0x1C, (0xFFFFFFFF - sum32(app[0x200 : 0x200 + body_size])) & 0xFFFFFFFF)
    struct.pack_into("<I", app, 0x20, (0xFFFFFFFF - sum32(app[:0x200])) & 0xFFFFFFFF)


def check_acth(app: bytes, max_len: int = NOR_APP_SIZE) -> None:
    size, checksum = struct.unpack_from("<II", app, 0x18)
    hdr_size = struct.unpack_from("<H", app, 0x24)[0]
    flags = struct.unpack_from("<I", app, 0x2C)[0]
    reset = struct.unpack_from("<I", app, 0x204)[0]
    if (
        app[:8] != b"ACTHHTCA"
        or hdr_size != 0x200
        or flags != 0
        or not (reset & 1)
        or not (APP_VBASE <= reset <= APP_VBASE + max_len)
        or not (0 < size <= len(app) - 0x200)
        or (size % 4) != 0
        or len(app) > max_len
        or sum32(app[:0x200]) != 0xFFFFFFFF
        or ((sum32(app[0x200 : 0x200 + size]) + checksum) & 0xFFFFFFFF) != 0xFFFFFFFF
    ):
        raise ValueError("ACTH bootloader image check failed")


def _thumb_branch(at: int, target: int, second: int) -> bytes:
    off = target - (at + 4)
    if off % 2 or not (-(1 << 24) <= off < (1 << 24)):
        raise ValueError(f"Thumb branch {at:#x} -> {target:#x} out of range")
    s = (off >> 24) & 1
    i1, i2 = (off >> 23) & 1, (off >> 22) & 1
    j1, j2 = (i1 ^ 1) ^ s, (i2 ^ 1) ^ s
    hw1 = 0xF000 | (s << 10) | ((off >> 12) & 0x3FF)
    hw2 = second | (j1 << 13) | (j2 << 11) | ((off >> 1) & 0x7FF)
    return struct.pack("<HH", hw1, hw2)


def thumb_bl(at: int, target: int) -> bytes:
    return _thumb_branch(at, target, 0xD000)


def thumb_b_w(at: int, target: int) -> bytes:
    return _thumb_branch(at, target, 0x9000)


def put(app: bytearray, addr: int, expected: bytes, replacement: bytes) -> None:
    off = addr - APP_VBASE
    if bytes(app[off : off + len(expected)]) != expected:
        raise ValueError(f"Unexpected stock bytes at {addr:#x}")
    app[off : off + len(replacement)] = replacement


def _h16(app: bytes, addr: int) -> int:
    return struct.unpack_from("<H", app, addr - APP_VBASE)[0]


def _u32(app: bytes, off: int) -> int:
    return struct.unpack_from("<I", app, off)[0]


def _pool_refs(app: bytes, addr: int) -> list[int]:
    word = re.escape(struct.pack("<I", addr))
    return [m.start() for m in re.finditer(word, app) if m.start() % 4 == 0]


def _ldr_lit(app: bytes, at: int) -> tuple[int, int] | None:
    hw = _h16(app, at)
    if (hw & 0xF800) != 0x4800:
        return None
    return (hw >> 8) & 7, ((at + 4) & ~3) + (hw & 0xFF) * 4


def _bl_target(app: bytes, at: int) -> int | None:
    h1, h2 = _h16(app, at), _h16(app, at + 2)
    if (h1 & 0xF800) != 0xF000 or (h2 & 0xD000) != 0xD000:
        return None
    s = (h1 >> 10) & 1
    i1, i2 = 1 - (((h2 >> 13) & 1) ^ s), 1 - (((h2 >> 11) & 1) ^ s)
    off = (s << 24) | (i1 << 23) | (i2 << 22) | ((h1 & 0x3FF) << 12) | ((h2 & 0x7FF) << 1)
    return at + 4 + off - (s << 25)


def _add_w(app: bytes, at: int, rn: int) -> tuple[int, int] | None:
    h1, h2 = _h16(app, at), _h16(app, at + 2)
    if h1 != (0xF100 | rn) or (h2 & 0xF000):
        return None
    return (h2 >> 8) & 0xF, h2 & 0xFF


def locate_about_version_site(app: bytes) -> AboutSites:
    """Locate the stock version string and About view's version-label instruction dynamically."""
    ver_hits = []
    for m in re.finditer(rb"(?<![0-9.])(\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,4})\0", app):
        refs = _pool_refs(app, APP_VBASE + m.start(1))
        if refs:
            ver_hits.append((m.group(1).decode(), refs))
    if len(ver_hits) != 1:
        raise ValueError(f"Expected 1 version string in app.bin, found {len(ver_hits)}")
    version, refs = ver_hits[0]

    info_fields = []
    for at in range(APP_VBASE + 2, APP_VBASE + len(app) - 10, 2):
        d = _ldr_lit(app, at)
        if not d or d[0] != 1 or (d[1] - APP_VBASE) not in refs or _h16(app, at - 2) != 0x2214:
            continue
        a = _add_w(app, at + 2, 4)
        if a and a[0] == 0 and _bl_target(app, at + 6) is not None:
            info_fields.append(a[1])
    if len(info_fields) != 1:
        raise ValueError(f"Expected 1 version info copy site, found {len(info_fields)}")
    field_off = info_fields[0]

    name_hits = [m.start() + 1 for m in re.finditer(b"\0" + re.escape(ABOUT_VIEW) + b"\0", app)]
    if len(name_hits) != 1:
        raise ValueError(f"Expected 1 about_view name, found {len(name_hits)}")
    procs = {}
    for r in _pool_refs(app, APP_VBASE + name_hits[0]):
        if r + 12 <= len(app):
            proc = _u32(app, r + 4) or _u32(app, r + 8)
            if (proc & 1) and 0 <= (proc - APP_VBASE) < len(app):
                procs.setdefault(proc, APP_VBASE + r)
    if len(procs) != 1:
        raise ValueError(f"Expected 1 about_view proc, found {len(procs)}")
    (about_proc,) = procs.keys()

    page_sites = []
    lo = max(APP_VBASE, (about_proc & ~1) - 0x1000)
    hi = min(APP_VBASE + len(app) - 8, about_proc + 0x1000)
    for at in range(lo, hi, 2):
        h, n = _h16(app, at), _h16(app, at + 2)
        if (h & 0xFF00) != 0xA900 or (n & 0xFF00) != 0x2000 or _bl_target(app, at + 4) is None:
            continue
        sp_base = (h & 0xFF) * 4
        for at2 in range(at + 8, min(at + 0x400, APP_VBASE + len(app) - 4), 2):
            a = _add_w(app, at2, 13)
            if a and a[1] == sp_base + field_off:
                page_sites.append((at2, a[0]))
    if len(page_sites) != 1:
        raise ValueError(f"Expected 1 About page version display site, found {len(page_sites)}")
    page_add, page_rd = page_sites[0]
    return AboutSites(version=version, page_add=page_add, page_rd=page_rd)


def apply_about_label(out: bytearray, stock: bytes, suffix: str = "-CAD") -> str:
    """Patch Settings -> About to show `<version><suffix>` (e.g. `1.0.0.73-CAD`) while keeping BLE/AT version stock."""
    sites = locate_about_version_site(stock)
    label = sites.version + suffix
    if len(label) > MAX_ABOUT_LABEL:
        raise ValueError(f"About label {label!r} exceeds {MAX_ABOUT_LABEL} chars")
    if sites.page_rd > 7:
        raise ValueError(f"About page register r{sites.page_rd} cannot be loaded by 16-bit ldr")

    out += bytes(-len(out) % 4)
    thunk_addr = APP_VBASE + len(out)
    old_insn = stock[sites.page_add - APP_VBASE : sites.page_add - APP_VBASE + 4]
    # ldr rD, [pc, #0]; bx lr; .word label_addr; "<version>-CAD\0"
    out += struct.pack("<HHI", 0x4800 | (sites.page_rd << 8), 0x4770, thunk_addr + 8) + label.encode("ascii") + b"\0"
    put(out, sites.page_add, old_insn, thumb_bl(sites.page_add, thunk_addr))
    out += bytes(-len(out) % 4)
    return label


def _swap_hook(out: bytearray, at: int, target: int) -> int:
    code = SWAP_2_3 + thumb_b_w(at + len(SWAP_2_3), target)
    put(out, at, bytes(len(code)), code)
    return (at + len(code) + 3) & ~3


def apply_weak_vibration(out: bytearray, permille: int) -> int:
    if not (0 < permille < 1000):
        raise ValueError("Weak vibration permille must be 1..999")
    fmt = b"%s\n%s\n" + WEAK_LABEL.encode() + b"\n%s\0"
    put(out, WEAK_TABLE, bytes(16 + len(fmt)), struct.pack("<4I", 255, 250, 0, 255 * permille // 1000) + fmt)
    for lit in LEVELS_LITERALS:
        put(out, lit, struct.pack("<I", LEVELS), struct.pack("<I", WEAK_TABLE))
    for at in LEVELS_BOUNDS:
        put(out, at, bytes.fromhex("022b"), bytes.fromhex("032b"))
    for lit in ROLLER_FORMAT_LITERALS:
        put(out, lit, struct.pack("<I", ROLLER_FORMAT), struct.pack("<I", WEAK_FORMAT))
    put(out, CROWN_MAX, bytes.fromhex("0129"), bytes.fromhex("0229"))
    at = (WEAK_FORMAT + len(fmt) + 3) & ~3
    preview, at = at, _swap_hook(out, at, STOCK_PREVIEW)
    set_level, at = at, _swap_hook(out, at, STOCK_SET_LEVEL)
    get_level = at
    code = b"\x08\xb5" + thumb_bl(at + 2, STOCK_GET_LEVEL) + SWAP_2_3 + b"\x08\xbd"
    put(out, at, bytes(len(code)), code)
    for call, kind in PREVIEW_CALLS:
        enc = thumb_bl if kind == "bl" else thumb_b_w
        put(out, call, enc(call, STOCK_PREVIEW), enc(call, preview))
    for call in SET_LEVEL_CALLS:
        put(out, call, thumb_bl(call, STOCK_SET_LEVEL), thumb_bl(call, set_level))
    for call in GET_LEVEL_CALLS:
        put(out, call, thumb_bl(call, STOCK_GET_LEVEL), thumb_bl(call, get_level))
    at = (at + len(code) + 3) & ~3
    sub_code = b"\x03\x2b" + b"".join(STOCK_SUBTITLE) + b"\x08\xbf\x00\xa3\x70\x47"
    text_addr = at + len(sub_code)
    sub_data = sub_code + struct.pack("<II", text_addr + 8, 0) + WEAK_LABEL.encode() + b"\0"
    put(out, at, bytes(len(sub_data)), sub_data)
    put(out, SETLIST_SUBTITLE, STOCK_SUBTITLE[0], thumb_bl(SETLIST_SUBTITLE, at))
    put(out, SETLIST_SUBTITLE_ADD, STOCK_SUBTITLE[1], NOP_W)
    end = at + len(sub_data)
    if end > MOTOR_HOOK:
        raise ValueError("Weak vibration patch collided with motor hook region")
    return end


def attach_cadrin_stub(out: bytearray, stub: bytes) -> None:
    version = struct.unpack_from("<I", stub, 4)[0]
    header = STUB_HEADER_V2 if version == 2 else STUB_HEADER_V1
    magic, version, boot, ble, view_proc, view_name, applist, widget, *guard = header.unpack_from(stub)
    base = APP_VBASE + STUB_OFFSET
    code = (boot, view_proc) + tuple(p for p in (ble, applist) if p) + tuple(guard)
    if (
        magic != b"WP2S"
        or version not in (1, 2)
        or not all(p & 1 for p in code)
        or not all(base <= (p & ~1) < base + len(stub) for p in (*code, view_name))
    ):
        raise ValueError("Invalid cadrin-stub binary header")
    if widget:
        if (widget % 4) != 0 or not (base <= widget <= base + len(stub) - WGT_ENTRY.size):
            raise ValueError("Invalid cadrin-stub widget table entry")
        entry = WGT_ENTRY.unpack_from(stub, widget - base)
        if entry[0] != WGT_ID or not all((p & 1) and base <= (p & ~1) < base + len(stub) for p in entry[5:]):
            raise ValueError("Invalid cadrin-stub widget callbacks")
    if len(out) != STUB_OFFSET:
        raise ValueError(f"Expected stock app.bin size {STUB_OFFSET:#x}, got {len(out):#x}")

    out += stub
    out += bytes(-len(out) % 8)
    new_table = APP_VBASE + len(out)
    out += out[VIEW_TABLE - APP_VBASE : VIEW_TABLE_END - APP_VBASE]
    for view_id in (VIEW_ID, *PAGE_VIEWS):
        out += struct.pack("<IIIIHHHH", view_name, view_proc, 0, 0, view_id, 0x102, 466, 466)
    if len(out) - STUB_OFFSET > STUB_MAX:
        raise ValueError(f"Stub + view table ({len(out) - STUB_OFFSET:#x}) exceeds {STUB_MAX:#x}")

    for lit in VIEW_START_LITERALS:
        put(out, lit, struct.pack("<I", VIEW_TABLE), struct.pack("<I", new_table))
    for lit in VIEW_END_LITERALS:
        put(out, lit, struct.pack("<I", VIEW_TABLE_END), struct.pack("<I", APP_VBASE + len(out)))
    put(out, BOOT_CALL, thumb_bl(BOOT_CALL, STOCK_HEAP_INIT), thumb_bl(BOOT_CALL, boot & ~1))
    if ble:
        put(out, BLE_CALL, thumb_bl(BLE_CALL, STOCK_BLE_READ), thumb_bl(BLE_CALL, ble & ~1))
    if applist:
        put(out, APPLIST_LAYOUT, struct.pack("<I", STOCK_APPLIST_LAYOUT), struct.pack("<I", applist))
    if widget:
        put(out, WGT_REG + 4 * WGT_ID, bytes(4), struct.pack("<I", widget))
    for at, stock_target, hook_idx in GUARD_WP2:
        if hook_idx < len(guard):
            put(out, at, thumb_bl(at, stock_target), thumb_bl(at, guard[hook_idx] & ~1))


def patch_app_bin(
    stock_app: bytes,
    stub: bytes,
    *,
    suffix: str = "-CAD",
    weak_permille: int | None = 350,
) -> tuple[bytes, str]:
    if not hashlib.sha256(stock_app).hexdigest().startswith(STOCK_SHA256_PREFIX):
        raise ValueError("Input app.bin is not stock JX402 V1.0.0.73 (SHA-256 mismatch)")

    out = bytearray(stock_app)
    for off in HEAP_LITERALS:
        put(out, APP_VBASE + off, struct.pack("<I", HEAP_OLD), struct.pack("<I", HEAP_NEW))
    if weak_permille is not None:
        apply_weak_vibration(out, weak_permille)
    attach_cadrin_stub(out, stub)
    out += bytes(-len(out) % 4)
    label = apply_about_label(out, stock_app, suffix=suffix)
    fix_acth(out, None)
    check_acth(out)
    return bytes(out), label


# --- Pure-stdlib AOTA container unpack / repack ---

def unpack_aota(image: bytes) -> tuple[bytes, list[tuple[str, bytes]], bytes]:
    """Return (header_template_0x200, [(name, payload), ...], trailer_after_total_size)."""
    if len(image) < AOTA_HEADER_SIZE or image[:4] != b"AOTA":
        raise ValueError("Not a valid AOTA container")
    hdr_crc = struct.unpack_from("<I", image, 0x04)[0]
    if (zlib.crc32(image[0x08:AOTA_HEADER_SIZE]) & 0xFFFFFFFF) != hdr_crc:
        raise ValueError("AOTA header CRC32 mismatch")
    data_off = struct.unpack_from("<H", image, 0x12)[0]
    total_size = struct.unpack_from("<I", image, 0x14)[0]
    data_crc = struct.unpack_from("<I", image, 0x18)[0]
    if not (AOTA_HEADER_SIZE <= data_off <= total_size <= len(image)):
        raise ValueError("Invalid AOTA bounds")
    if (zlib.crc32(image[data_off:total_size]) & 0xFFFFFFFF) != data_crc:
        raise ValueError("AOTA data CRC32 mismatch")

    entries: list[tuple[str, bytes]] = []
    for pos in range(AOTA_DIR_START, AOTA_HEADER_SIZE, AOTA_DIR_ENTRY.size):
        raw_name, off, length, _, crc = AOTA_DIR_ENTRY.unpack_from(image, pos)
        name = raw_name.split(b"\0", 1)[0].decode("ascii")
        if not name:
            continue
        blob = image[off : off + length]
        if (zlib.crc32(blob) & 0xFFFFFFFF) != crc:
            raise ValueError(f"AOTA entry {name!r} CRC32 mismatch")
        entries.append((name, blob))
    return bytes(image[:AOTA_DIR_START]), entries, bytes(image[total_size:])


def pack_aota(header_prefix: bytes, entries: list[tuple[str, bytes]], trailer: bytes = b"") -> bytes:
    if len(header_prefix) != AOTA_DIR_START:
        raise ValueError("AOTA header prefix must be 0x200 bytes")
    if len(entries) > (AOTA_HEADER_SIZE - AOTA_DIR_START) // AOTA_DIR_ENTRY.size:
        raise ValueError("Too many AOTA directory entries")

    hdr = bytearray(AOTA_HEADER_SIZE)
    hdr[:AOTA_DIR_START] = header_prefix
    body = bytearray()
    cur_off = AOTA_HEADER_SIZE

    for idx, (name, blob) in enumerate(entries):
        pad = (-cur_off) % AOTA_ALIGN
        if pad:
            body += bytes(pad)
            cur_off += pad
        crc = zlib.crc32(blob) & 0xFFFFFFFF
        AOTA_DIR_ENTRY.pack_into(
            hdr,
            AOTA_DIR_START + idx * AOTA_DIR_ENTRY.size,
            name.encode("ascii"),
            cur_off,
            len(blob),
            0,
            crc,
        )
        body += blob
        cur_off += len(blob)

    end_pad = (-cur_off) % AOTA_ALIGN
    if end_pad:
        body += bytes(end_pad)
        cur_off += end_pad

    struct.pack_into("<H", hdr, 0x12, AOTA_HEADER_SIZE)
    struct.pack_into("<I", hdr, 0x14, cur_off)
    struct.pack_into("<I", hdr, 0x18, zlib.crc32(body) & 0xFFFFFFFF)
    struct.pack_into("<I", hdr, 0x04, zlib.crc32(hdr[0x08:AOTA_HEADER_SIZE]) & 0xFFFFFFFF)
    return bytes(hdr) + bytes(body) + trailer


def decompress_lzma_chunks(blob: bytes) -> bytes:
    pos = 0
    out = bytearray()
    while pos < len(blob):
        tag, hdr_len, packed_len, orig_len = struct.unpack_from("<4sIII", blob, pos)
        if tag != b"LZMA":
            raise ValueError(f"Expected LZMA chunk header at {pos:#x}, got {tag!r}")
        piece = lzma.decompress(blob[pos + hdr_len : pos + hdr_len + packed_len])
        if len(piece) != orig_len:
            raise ValueError("LZMA chunk decompressed size mismatch")
        out += piece
        pos += hdr_len + packed_len
    return bytes(out)


def compress_lzma_chunks(data: bytes, chunk_size: int = 0x200000) -> bytes:
    out = bytearray()
    for i in range(0, len(data), chunk_size):
        raw = data[i : i + chunk_size]
        packed = lzma.compress(raw, format=lzma.FORMAT_XZ, preset=6)
        out += b"LZMA" + struct.pack("<III", 16, len(packed), len(raw)) + packed
    return bytes(out)


def ota_xml_set(xml: str, file_name: str | None = None, **fields: int) -> str:
    if file_name is not None:
        blocks = [
            m for m in re.finditer(r"<partition>.*?</partition>", xml, re.S)
            if f"<file_name>{file_name}</file_name>" in m.group()
        ]
        if len(blocks) != 1:
            raise ValueError(f"ota.xml has {len(blocks)} partition blocks for {file_name}")
        a, b = blocks[0].span()
        return xml[:a] + ota_xml_set(xml[a:b], **fields) + xml[b:]
    for tag, value in fields.items():
        xml, count = re.subn(rf"<{tag}>[^<]*</{tag}>", f"<{tag}>{value:#x}</{tag}>", xml)
        if count != 1:
            raise ValueError(f"Expected 1 <{tag}> in ota.xml, found {count}")
    return xml


def build_ota_image(
    stock_ota: bytes,
    stub: bytes,
    *,
    suffix: str = "-CAD",
    version_code: int = 0x10004,
    weak_permille: int | None = 350,
    temp_only: bool = False,
) -> tuple[bytes, str, bytes]:
    outer_prefix, outer_entries, outer_trailer = unpack_aota(stock_ota)
    outer_map = dict(outer_entries)
    if "TEMP.bin" not in outer_map or "ota.xml" not in outer_map:
        raise ValueError("Stock OTA image missing TEMP.bin or ota.xml")

    inner_raw = decompress_lzma_chunks(outer_map["TEMP.bin"])
    inner_prefix, inner_entries, inner_trailer = unpack_aota(inner_raw)
    inner_map = dict(inner_entries)
    stock_app = inner_map["app.bin"]

    patched_app, label = patch_app_bin(stock_app, stub, suffix=suffix, weak_permille=weak_permille)
    app_crc = zlib.crc32(patched_app) & 0xFFFFFFFF

    inner_xml = inner_map["ota.xml"].decode("utf-8")
    inner_xml = ota_xml_set(
        inner_xml,
        "app.bin",
        file_size=len(patched_app),
        orig_size=len(patched_app),
        checksum=app_crc,
    )
    new_inner_entries = [
        ("ota.xml", inner_xml.encode("utf-8")) if n == "ota.xml"
        else ("app.bin", patched_app) if n == "app.bin"
        else (n, b)
        for n, b in inner_entries
    ]
    new_inner_aota = pack_aota(inner_prefix, new_inner_entries, inner_trailer)
    new_temp_bin = compress_lzma_chunks(new_inner_aota)
    temp_crc = zlib.crc32(new_temp_bin) & 0xFFFFFFFF

    outer_xml = outer_map["ota.xml"].decode("utf-8")
    outer_xml = ota_xml_set(outer_xml, version_code=version_code)
    outer_xml = ota_xml_set(
        outer_xml,
        "TEMP.bin",
        file_size=len(new_temp_bin),
        orig_size=len(new_temp_bin),
        checksum=temp_crc,
    )
    if temp_only:
        blocks = list(re.finditer(r"\s*<partition>.*?</partition>", outer_xml, re.S))
        keep = [m for m in blocks if "<file_name>TEMP.bin</file_name>" in m.group()]
        outer_xml = outer_xml[: blocks[0].start()] + keep[0].group() + outer_xml[blocks[-1].end() :]
        outer_xml = re.sub(r"<partitionsNum>\d+</partitionsNum>", "<partitionsNum>1</partitionsNum>", outer_xml)
        new_outer_entries = [("ota.xml", outer_xml.encode("utf-8")), ("TEMP.bin", new_temp_bin)]
        new_outer_trailer = b""
    else:
        new_outer_entries = [
            ("ota.xml", outer_xml.encode("utf-8")) if n == "ota.xml"
            else ("TEMP.bin", new_temp_bin) if n == "TEMP.bin"
            else (n, b)
            for n, b in outer_entries
        ]
        new_outer_trailer = outer_trailer

    final_ota = pack_aota(outer_prefix, new_outer_entries, new_outer_trailer)
    return final_ota, label, patched_app


def verify_image(data: bytes) -> str:
    if data[:4] == b"AOTA":
        _, outer_entries, trailer = unpack_aota(data)
        outer_map = dict(outer_entries)
        inner_raw = decompress_lzma_chunks(outer_map["TEMP.bin"])
        _, inner_entries, _ = unpack_aota(inner_raw)
        app = dict(inner_entries)["app.bin"]
        check_acth(app)
        has_cad = b"1.0.0.73-CAD\0" in app
        has_fmc = b"-fmc\0" in app
        has_cadrin = b"Cadrin\0" in app[STUB_OFFSET:]
        return (
            f"AOTA OK ({len(data)} B, {len(outer_entries)} entries, trailer={len(trailer)} B) | "
            f"app.bin ACTH OK ({len(app)} B) | label_CAD={has_cad} label_fmc={has_fmc} stub_Cadrin={has_cadrin}"
        )
    if data[:8] == b"ACTHHTCA":
        check_acth(data)
        has_cad = b"1.0.0.73-CAD\0" in data
        has_fmc = b"-fmc\0" in data
        has_cadrin = b"Cadrin\0" in data[STUB_OFFSET:]
        return f"app.bin ACTH OK ({len(data)} B) | label_CAD={has_cad} label_fmc={has_fmc} stub_Cadrin={has_cadrin}"
    raise ValueError("Unrecognized firmware format (expected AOTA or ACTHHTCA)")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="cadrin-fw", description="Standalone Cadrin JX402 Firmware Builder")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_app = sub.add_parser("patch-app", help="Patch stock app_073.bin with cadrin-stub and -CAD label")
    p_app.add_argument("--stock", type=Path, required=True)
    p_app.add_argument("--stub", type=Path, required=True)
    p_app.add_argument("--suffix", default="-CAD")
    p_app.add_argument("--weak", type=int, default=350)
    p_app.add_argument("-o", "--output", type=Path, required=True)

    p_ota = sub.add_parser("ota-image", help="Build full verified Cadrin AOTA image from stock JX402_V1.0.0.73.bin")
    p_ota.add_argument("--stock-ota", type=Path, required=True)
    p_ota.add_argument("--stub", type=Path, required=True)
    p_ota.add_argument("--suffix", default="-CAD")
    p_ota.add_argument("--version-code", type=lambda s: int(s, 0), default=0x10004)
    p_ota.add_argument("--weak", type=int, default=350)
    p_ota.add_argument("--temp-only", action="store_true")
    p_ota.add_argument("-o", "--output", type=Path, required=True)

    p_ver = sub.add_parser("verify", help="Verify AOTA CRCs, ACTH checksums, and -CAD label")
    p_ver.add_argument("image", type=Path)

    args = parser.parse_args(argv)
    try:
        if args.cmd == "patch-app":
            patched, label = patch_app_bin(
                args.stock.read_bytes(),
                args.stub.read_bytes(),
                suffix=args.suffix,
                weak_permille=args.weak if args.weak > 0 else None,
            )
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_bytes(patched)
            print(f"Built {args.output} ({len(patched)} B) | About label: {label} | ACTH OK")
        elif args.cmd == "ota-image":
            ota, label, _ = build_ota_image(
                args.stock_ota.read_bytes(),
                args.stub.read_bytes(),
                suffix=args.suffix,
                version_code=args.version_code,
                weak_permille=args.weak if args.weak > 0 else None,
                temp_only=args.temp_only,
            )
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_bytes(ota)
            print(f"Built {args.output} ({len(ota)} B) | About label: {label} | {verify_image(ota)}")
        elif args.cmd == "verify":
            print(verify_image(args.image.read_bytes()))
    except (OSError, ValueError) as exc:
        print(f"cadrin-fw error: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
