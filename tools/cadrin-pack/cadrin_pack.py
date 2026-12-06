#!/usr/bin/env python3
"""Cadrin Pack — standalone zero-dependency watch icon, bitmap, and WP2A binary packager.

Replaces external FMC packaging tools with a self-contained Python stdlib CLI:
  cadrin_pack.py icon    <in.png> <out.wp2icon>
  cadrin_pack.py bitmaps <crate_dir>
  cadrin_pack.py pack    <raw.bin> --elf <app.elf> --name <Name> --version <N> -o <out.wp2app>
  cadrin_pack.py inspect <pkg.wp2app>
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import struct
import sys
import zlib

# Icon descriptor: b"WP2I", version=1, cf=5 (LV_IMG_CF_TRUE_COLOR_ALPHA), w, h, reserved=0, size
ICON_DESC = struct.Struct("<4sBBHHHI")
ICON_MAGIC = b"WP2I"
ICON_VERSION = 1
CF_TRUE_COLOR_ALPHA = 5
ICON_SIDE = 96

# Package header (64 bytes)
PKG_HEADER = struct.Struct("<4sHBB24sIIIIII8s")
PKG_HEADER_CRC_SPAN = 0x34
PKG_HEADER_SIZE = PKG_HEADER.size
PKG_MAGIC = b"WP2A"
PKG_ABI = 1
PKG_KIND_APP = 0
PKG_KIND_LOADER = 1
PKG_APP_MAX_BYTES = 0x20000  # 128 KiB
PKG_LOADER_MAX_BYTES = 0x20000  # 128 KiB (stub >= 11; <= 64 KiB on older stubs)
PKG_NAME_MAX_BYTES = 23

# ELF constants (ARM EABI)
SHN_ABS = 0xFFF1
R_ARM_ABS32 = 2
PC_RELATIVE_RELOCS = {0, 3, 10, 11, 30, 42, 51, 53, 54, 102, 103}

# 4x4 ordered Bayer matrix for smooth RGB565 quantization
BAYER_4X4 = (
    0, 8, 2, 10,
    12, 4, 14, 6,
    3, 11, 1, 9,
    15, 7, 13, 5,
)

MAX_BITMAP_SIDE = 466
SOFT_BITMAP_BYTES = 48 * 1024


@dataclass(frozen=True)
class PackageInfo:
    name: str
    version: int
    abi: int
    abi_minor: int
    kind: int
    entry: int
    image_size: int
    reloc_count: int
    has_icon: bool
    features: tuple[str, ...]


def read_png_rgba(data: bytes) -> tuple[int, int, bytes]:
    """Decode non-interlaced 8-bit PNG (gray, RGB, indexed, gray+alpha, RGBA) to (w, h, rgba)."""
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("Input is not a valid PNG file")
    pos = 8
    idat = bytearray()
    w = h = 0
    color_type = None
    plte = None
    trns = None

    while pos + 12 <= len(data):
        chunk_len, kind = struct.unpack_from(">I4s", data, pos)
        body = data[pos + 8 : pos + 8 + chunk_len]
        if kind == b"IHDR":
            w, h, bit_depth, color_type, _, _, interlace = struct.unpack(">IIBBBBB", body)
            if bit_depth != 8 or interlace != 0:
                raise ValueError("PNG must be 8-bit and non-interlaced")
        elif kind == b"PLTE":
            plte = body
        elif kind == b"tRNS":
            trns = body
        elif kind == b"IDAT":
            idat.extend(body)
        elif kind == b"IEND":
            break
        pos += 12 + chunk_len

    if color_type not in (0, 2, 3, 4, 6) or not w or not h:
        raise ValueError(f"Unsupported PNG format (color_type={color_type}, {w}x{h})")
    if color_type == 3 and (plte is None or len(plte) % 3 != 0):
        raise ValueError("Indexed PNG missing valid PLTE chunk")

    channels = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[color_type]
    raw = zlib.decompress(bytes(idat))
    stride = w * channels
    decoded = bytearray()
    prev = bytearray(stride)

    for y in range(h):
        row_start = y * (stride + 1)
        filt = raw[row_start]
        line = bytearray(raw[row_start + 1 : row_start + 1 + stride])
        for i in range(stride):
            a = line[i - channels] if i >= channels else 0
            b = prev[i]
            c = prev[i - channels] if i >= channels else 0
            if filt == 1:
                line[i] = (line[i] + a) & 0xFF
            elif filt == 2:
                line[i] = (line[i] + b) & 0xFF
            elif filt == 3:
                line[i] = (line[i] + ((a + b) >> 1)) & 0xFF
            elif filt == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pred = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pred) & 0xFF
            elif filt != 0:
                raise ValueError(f"Invalid PNG filter type {filt}")
        decoded.extend(line)
        prev = line

    rgba = bytearray(w * h * 4)
    if color_type == 6:
        rgba[:] = decoded
    elif color_type == 2:
        for i in range(w * h):
            rgba[4 * i : 4 * i + 3] = decoded[3 * i : 3 * i + 3]
            rgba[4 * i + 3] = 255
    elif color_type == 0:
        trans = struct.unpack(">H", trns[:2])[0] if trns and len(trns) >= 2 else None
        for i, v in enumerate(decoded):
            rgba[4 * i : 4 * i + 3] = bytes((v, v, v))
            rgba[4 * i + 3] = 0 if v == trans else 255
    elif color_type == 4:
        for i in range(w * h):
            g, a = decoded[2 * i], decoded[2 * i + 1]
            rgba[4 * i : 4 * i + 3] = bytes((g, g, g))
            rgba[4 * i + 3] = a
    else:  # indexed palette
        for i, idx in enumerate(decoded):
            rgba[4 * i : 4 * i + 3] = plte[3 * idx : 3 * idx + 3]
            rgba[4 * i + 3] = trns[idx] if (trns and idx < len(trns)) else 255

    return w, h, bytes(rgba)


def encode_icon_pixels(w: int, h: int, rgba: bytes) -> bytes:
    """Convert RGBA bytes to RGB565 LE + A8 with 4x4 ordered Bayer dithering."""
    out = bytearray(w * h * 3)
    pos = 0
    for y in range(h):
        row_bayer = (y & 3) * 4
        for x in range(w):
            off = 4 * (y * w + x)
            r, g, b, a = rgba[off], rgba[off + 1], rgba[off + 2], rgba[off + 3]
            if a:
                t = (BAYER_4X4[row_bayer + (x & 3)] + 0.5) / 16.0
                r5 = min(31, int(r * 31.0 / 255.0 + t))
                g6 = min(63, int(g * 63.0 / 255.0 + t))
                b5 = min(31, int(b * 31.0 / 255.0 + t))
                c = (r5 << 11) | (g6 << 5) | b5
            else:
                c = 0
            struct.pack_into("<HB", out, pos, c, a)
            pos += 3
    return bytes(out)


def encode_wp2icon(png_bytes: bytes) -> bytes:
    w, h, rgba = read_png_rgba(png_bytes)
    if (w, h) != (ICON_SIDE, ICON_SIDE):
        raise ValueError(f"Watch app icon must be {ICON_SIDE}x{ICON_SIDE}, got {w}x{h}")
    px = encode_icon_pixels(w, h, rgba)
    return ICON_DESC.pack(ICON_MAGIC, ICON_VERSION, CF_TRUE_COLOR_ALPHA, w, h, 0, len(px)) + px


def validate_icon_in_image(image: bytes) -> bool:
    if image[:4] != ICON_MAGIC:
        return False
    if len(image) < ICON_DESC.size:
        raise ValueError("Truncated WP2I icon header")
    _, version, cf, w, h, reserved, size = ICON_DESC.unpack_from(image)
    if (version, cf, reserved) != (ICON_VERSION, CF_TRUE_COLOR_ALPHA, 0):
        raise ValueError(f"Invalid WP2I icon header (v={version}, cf={cf}, res={reserved})")
    if (w, h) != (ICON_SIDE, ICON_SIDE) or size != w * h * 3:
        raise ValueError(f"Icon must be {ICON_SIDE}x{ICON_SIDE} ({ICON_SIDE * ICON_SIDE * 3} B)")
    if ICON_DESC.size + size > len(image):
        raise ValueError("WP2I pixel data extends past image end")
    return True


def encode_rgb565_opaque(w: int, h: int, rgba: bytes) -> bytes:
    """Convert RGBA bytes to RGB565 LE (premultiplied onto pure #000000 black) with 4x4 Bayer dither."""
    out = bytearray(w * h * 2)
    pos = 0
    for y in range(h):
        row_bayer = (y & 3) * 4
        for x in range(w):
            off = 4 * (y * w + x)
            r, g, b, a = rgba[off], rgba[off + 1], rgba[off + 2], rgba[off + 3]
            if a != 255:
                r = (r * a) // 255
                g = (g * a) // 255
                b = (b * a) // 255
            t = (BAYER_4X4[row_bayer + (x & 3)] + 0.5) / 16.0
            r5 = min(31, int(r * 31.0 / 255.0 + t))
            g6 = min(63, int(g * 63.0 / 255.0 + t))
            b5 = min(31, int(b * 31.0 / 255.0 + t))
            struct.pack_into("<H", out, pos, (r5 << 11) | (g6 << 5) | b5)
            pos += 2
    return bytes(out)


def rust_ident(stem: str) -> str:
    ident = re.sub(r"[^0-9A-Za-z_]", "_", stem).upper()
    if not ident or ident[0].isdigit():
        ident = "_" + ident
    return ident


def generate_bitmaps_rs(crate_dir: Path) -> tuple[Path, int]:
    src_dir = crate_dir / "bitmaps"
    out_file = crate_dir / "src" / "bitmaps.gen.rs"
    pngs = sorted(src_dir.glob("*.png")) if src_dir.is_dir() else []
    if not pngs and not src_dir.is_dir() and not out_file.exists():
        return out_file, 0

    lines = [
        "// Generated by cadrin_pack.py bitmaps from bitmaps/*.png; do not edit.",
        "pub mod bitmaps {",
    ]
    if pngs:
        lines.append("    use cadrin_app::Bitmap;")
        lines.append("")

    seen: dict[str, str] = {}
    for png in pngs:
        w, h, rgba = read_png_rgba(png.read_bytes())
        if not (1 <= w <= MAX_BITMAP_SIDE and 1 <= h <= MAX_BITMAP_SIDE):
            raise ValueError(f"{png.name}: {w}x{h} outside 1..={MAX_BITMAP_SIDE}")
        ident = rust_ident(png.stem)
        if ident in seen:
            raise ValueError(f"Duplicate bitmap identifier {ident}: {png.name} and {seen[ident]}")
        seen[ident] = png.name
        px = encode_rgb565_opaque(w, h, rgba)
        if len(px) > SOFT_BITMAP_BYTES:
            print(f"warning: {png.name} is {len(px)} bytes of the 128 KiB app budget", file=sys.stderr)
        words = struct.unpack(f"<{len(px) // 2}H", px)
        rows = [", ".join(str(v) for v in words[i : i + 16]) for i in range(0, len(words), 16)]
        body = ",\n".join(" " * 16 + row for row in rows)
        lines += [
            f"    /// {png.name}: {w}x{h} RGB565 ({len(px)} bytes).",
            f"    pub static {ident}: Bitmap = Bitmap {{ w: {w}, h: {h}, px: &[",
            body,
            "    ] };",
        ]

    lines += ["}", ""]
    text = "\n".join(lines)
    out_file.parent.mkdir(parents=True, exist_ok=True)
    if not out_file.exists() or out_file.read_text(encoding="utf-8") != text:
        out_file.write_text(text, encoding="utf-8")
    return out_file, len(pngs)


def _elf_sections(elf: bytes) -> list[tuple[int, ...]]:
    if elf[:4] != b"\x7fELF":
        raise ValueError("Input is not a valid ELF binary")
    (shoff,) = struct.unpack_from("<I", elf, 0x20)
    shentsize, shnum = struct.unpack_from("<HH", elf, 0x2E)
    return [struct.unpack_from("<10I", elf, shoff + i * shentsize) for i in range(shnum)]


def extract_elf_relocations(elf: bytes) -> list[int]:
    sections = _elf_sections(elf)
    offsets: list[int] = []
    for _, sh_type, _, _, sh_off, sh_size, sh_link, sh_info, _, _ in sections:
        if sh_type == 4:
            raise ValueError("SHT_RELA sections are unsupported on this target")
        if sh_type != 9 or not (sections[sh_info][2] & 2):
            continue
        symtab_off = sections[sh_link][4]
        for pos in range(sh_off, sh_off + sh_size, 8):
            r_offset, r_info = struct.unpack_from("<II", elf, pos)
            r_type, r_sym = r_info & 0xFF, r_info >> 8
            if r_type not in PC_RELATIVE_RELOCS and r_type != R_ARM_ABS32:
                raise ValueError(
                    f"Unsupported ARM relocation {r_type} at {r_offset:#x}; compile with -C target-feature=+no-movt"
                )
            (st_shndx,) = struct.unpack_from("<H", elf, symtab_off + 16 * r_sym + 14)
            if st_shndx == SHN_ABS and r_type != 0:
                raise ValueError(f"Relocation at {r_offset:#x} targets an absolute symbol")
            if r_type == R_ARM_ABS32:
                offsets.append(r_offset)
    return sorted(offsets)


def verify_elf_entry(image: bytes, elf: bytes) -> int:
    sections = _elf_sections(elf)
    (entry,) = struct.unpack_from("<I", elf, 0x18)
    end = max((addr + size for _, _, flags, addr, _, size, *_ in sections if flags & 2), default=0)
    if not (entry & 1) or entry > len(image):
        raise ValueError(f"ELF entry {entry:#x} must be a Thumb address inside the 0-linked image")
    if len(image) != end:
        raise ValueError(f"Raw binary is {len(image)} B, expected {end} B (did .bss get stripped?)")
    return entry - 1


def read_elf_abi_minor(image: bytes, elf: bytes) -> int:
    sections = _elf_sections(elf)
    for _, sh_type, _, _, sh_off, sh_size, sh_link, _, _, sh_entsize in sections:
        if sh_type != 2:  # SHT_SYMTAB
            continue
        strtab_off = sections[sh_link][4]
        step = sh_entsize or 16
        for sym in range(sh_off, sh_off + sh_size, step):
            name_off, value = struct.unpack_from("<II", elf, sym)
            nul = elf.index(b"\0", strtab_off + name_off)
            if elf[strtab_off + name_off : nul] == b"WP2_ABI_MINOR":
                if value + 2 > len(image):
                    raise ValueError("WP2_ABI_MINOR symbol falls outside image")
                return struct.unpack_from("<H", image, value)[0]
    return 0


def pack_wp2app(image: bytes, elf: bytes, name: str, version: int, kind: int = PKG_KIND_APP) -> bytes:
    encoded_name = name.encode("utf-8")
    if not (1 <= len(encoded_name) <= PKG_NAME_MAX_BYTES):
        raise ValueError(f"Display name must be 1..{PKG_NAME_MAX_BYTES} UTF-8 bytes")
    if kind not in (PKG_KIND_APP, PKG_KIND_LOADER):
        raise ValueError(f"Unsupported package kind {kind}")
    limit = PKG_APP_MAX_BYTES if kind == PKG_KIND_APP else PKG_LOADER_MAX_BYTES
    if len(image) > limit:
        raise ValueError(f"Image is {len(image)} B, exceeding {limit} B limit")

    entry = verify_elf_entry(image, elf)
    relocs = extract_elf_relocations(elf)
    abi_minor = read_elf_abi_minor(image, elf) if kind == PKG_KIND_APP else 0
    if kind == PKG_KIND_APP:
        validate_icon_in_image(image)

    prev = -1
    for off in relocs:
        if off <= prev or off + 4 > len(image):
            raise ValueError(f"Invalid relocation offset {off:#x}")
        prev = off

    reloc_table = struct.pack(f"<{len(relocs)}I", *relocs)
    body_crc = zlib.crc32(image + reloc_table) & 0xFFFFFFFF
    pre_header = PKG_HEADER.pack(
        PKG_MAGIC,
        PKG_ABI,
        kind,
        abi_minor,
        encoded_name,
        version,
        len(image),
        entry,
        len(relocs),
        body_crc,
        0,
        bytes(8),
    )
    header_crc = zlib.crc32(pre_header[:PKG_HEADER_CRC_SPAN]) & 0xFFFFFFFF
    header = PKG_HEADER.pack(
        PKG_MAGIC,
        PKG_ABI,
        kind,
        abi_minor,
        encoded_name,
        version,
        len(image),
        entry,
        len(relocs),
        body_crc,
        header_crc,
        bytes(8),
    )
    return header + image + reloc_table


def inspect_wp2app(data: bytes) -> PackageInfo:
    if len(data) < PKG_HEADER_SIZE:
        raise ValueError("Package shorter than 64-byte header")
    magic, abi, kind, abi_minor, raw_name, version, img_size, entry, reloc_count, body_crc, header_crc, reserved = (
        PKG_HEADER.unpack_from(data)
    )
    if magic != PKG_MAGIC:
        raise ValueError("Invalid magic (expected WP2A)")
    if (zlib.crc32(data[:PKG_HEADER_CRC_SPAN]) & 0xFFFFFFFF) != header_crc:
        raise ValueError("Header CRC32 mismatch")
    if any(reserved):
        raise ValueError("Reserved header bytes must be zero for app packages")
    if abi != PKG_ABI:
        raise ValueError(f"Unsupported ABI major {abi}")

    end = PKG_HEADER_SIZE + img_size + 4 * reloc_count
    if len(data) < end:
        raise ValueError("Package body truncated")
    body = data[PKG_HEADER_SIZE:end]
    if (zlib.crc32(body) & 0xFFFFFFFF) != body_crc:
        raise ValueError("Body CRC32 mismatch")

    image = body[:img_size]
    has_icon = validate_icon_in_image(image)
    feat_off = (ICON_DESC.size + ICON_SIDE * ICON_SIDE * 3) if has_icon else 0
    flags = image[feat_off + 4] if (image[feat_off : feat_off + 4] == b"WP2F" and len(image) > feat_off + 4) else 0
    feats = tuple(label for bit, label in ((1, "widget"), (2, "page")) if flags & bit)
    name = raw_name.rstrip(b"\0").decode("utf-8")

    return PackageInfo(
        name=name,
        version=version,
        abi=abi,
        abi_minor=abi_minor,
        kind=kind,
        entry=entry,
        image_size=img_size,
        reloc_count=reloc_count,
        has_icon=has_icon,
        features=feats,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="cadrin-pack", description="Standalone Cadrin Watch App Packager")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_icon = sub.add_parser("icon", help="Convert a 96x96 PNG into a WP2I icon descriptor")
    p_icon.add_argument("png", type=Path)
    p_icon.add_argument("output", type=Path)

    p_bmp = sub.add_parser("bitmaps", help="Generate src/bitmaps.gen.rs from crate bitmaps/*.png")
    p_bmp.add_argument("crate", type=Path)

    p_pack = sub.add_parser("pack", help="Package raw binary + ELF relocations into a .wp2app file")
    p_pack.add_argument("image", type=Path)
    p_pack.add_argument("--elf", type=Path, required=True)
    p_pack.add_argument("--name", required=True)
    p_pack.add_argument("--version", type=int, required=True)
    p_pack.add_argument("--kind", choices=["app", "loader"], default="app")
    p_pack.add_argument("-o", "--output", type=Path, required=True)

    p_insp = sub.add_parser("inspect", help="Validate and inspect a .wp2app binary")
    p_insp.add_argument("package", type=Path)

    args = parser.parse_args(argv)
    try:
        if args.cmd == "icon":
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_bytes(encode_wp2icon(args.png.read_bytes()))
        elif args.cmd == "bitmaps":
            out, count = generate_bitmaps_rs(args.crate)
            print(f"{out}: {count} bitmap(s)")
        elif args.cmd == "pack":
            kind_code = PKG_KIND_LOADER if args.kind == "loader" else PKG_KIND_APP
            pkg = pack_wp2app(args.image.read_bytes(), args.elf.read_bytes(), args.name, args.version, kind=kind_code)
            args.output.parent.mkdir(parents=True, exist_ok=True)
            args.output.write_bytes(pkg)
            print(f"Packed {args.output.name}: {len(pkg)} bytes ('{args.name}' v{args.version}, kind={args.kind})")
        elif args.cmd == "inspect":
            info = inspect_wp2app(args.package.read_bytes())
            feats = ",".join(info.features) if info.features else "none"
            kind_str = "loader" if info.kind == PKG_KIND_LOADER else "app"
            print(
                f"{args.package.name}: kind={kind_str} name='{info.name}' v{info.version} ABI {info.abi}.{info.abi_minor} "
                f"image={info.image_size}B entry=0x{info.entry:x} relocs={info.reloc_count} "
                f"icon={info.has_icon} features=[{feats}] OK"
            )
    except (OSError, ValueError) as exc:
        print(f"cadrin-pack error: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
