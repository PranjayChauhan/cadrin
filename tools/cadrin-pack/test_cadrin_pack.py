#!/usr/bin/env python3
"""Unit tests for Cadrin's standalone cadrin_pack CLI."""
from pathlib import Path
import struct
import tempfile
import unittest
import zlib

import cadrin_pack as cp


def make_test_png(w: int, h: int, rgba: tuple[int, int, int, int]) -> bytes:
    def chunk(tag: bytes, payload: bytes) -> bytes:
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    raw = bytearray()
    pixel = bytes(rgba)
    for _ in range(h):
        raw.append(0)
        raw.extend(pixel * w)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(bytes(raw))) + chunk(b"IEND", b"")


class CadrinPackTest(unittest.TestCase):
    def test_icon_roundtrip_and_validation(self):
        png = make_test_png(96, 96, (255, 46, 31, 255))
        wp2i = cp.encode_wp2icon(png)
        self.assertEqual(len(wp2i), cp.ICON_DESC.size + 96 * 96 * 3)
        self.assertTrue(cp.validate_icon_in_image(wp2i))

    def test_bitmaps_codegen_uses_cadrin_app(self):
        with tempfile.TemporaryDirectory() as tmp:
            crate = Path(tmp)
            (crate / "bitmaps").mkdir()
            (crate / "bitmaps" / "hero-mark.png").write_bytes(make_test_png(4, 4, (255, 255, 255, 255)))
            out, count = cp.generate_bitmaps_rs(crate)
            self.assertEqual(count, 1)
            src = out.read_text(encoding="utf-8")
            self.assertIn("use cadrin_app::Bitmap;", src)
            self.assertIn("pub static HERO_MARK: Bitmap = Bitmap { w: 4, h: 4", src)

    def test_inspect_existing_bundled_wp2apps(self):
        assets = Path(r"D:\.AI-Lab\CMF-APP\cadrin\app\src\main\assets\watch-apps")
        pkgs = sorted(assets.glob("*.wp2app"))
        self.assertGreaterEqual(len(pkgs), 12)
        for pkg in pkgs:
            info = cp.inspect_wp2app(pkg.read_bytes())
            self.assertEqual(info.abi, 1)
            self.assertTrue(info.has_icon)
            self.assertGreater(info.image_size, 0)


if __name__ == "__main__":
    unittest.main()
