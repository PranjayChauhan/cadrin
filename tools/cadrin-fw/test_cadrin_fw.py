#!/usr/bin/env python3
"""Unit tests for Cadrin's standalone firmware patcher (1.0.0.73-CAD + AOTA CRC)."""
import unittest
import cadrin_fw as fw


class CadrinFwTest(unittest.TestCase):
    def test_aota_pack_and_unpack_roundtrip(self):
        prefix = bytearray(fw.AOTA_DIR_START)
        prefix[:4] = b"AOTA"
        entries = [
            ("ota.xml", b"<ota><version_code>0x10004</version_code></ota>"),
            ("TEMP.bin", fw.compress_lzma_chunks(b"hello cadrin os" * 64)),
        ]
        trailer = b"AGPS_TRAILER_BYTES"
        packed = fw.pack_aota(bytes(prefix), entries, trailer)
        out_prefix, out_entries, out_trailer = fw.unpack_aota(packed)
        self.assertEqual(out_prefix[:4], b"AOTA")
        self.assertEqual(len(out_entries), 2)
        self.assertEqual(out_entries[0][0], "ota.xml")
        self.assertEqual(fw.decompress_lzma_chunks(out_entries[1][1]), b"hello cadrin os" * 64)
        self.assertEqual(out_trailer, trailer)

    def test_ota_xml_updates_partition_fields(self):
        xml = (
            "<ota_firmware><version_code>0x10000</version_code>"
            "<partition><file_name>TEMP.bin</file_name>"
            "<file_size>0x10</file_size><orig_size>0x10</orig_size><checksum>0x1</checksum>"
            "</partition></ota_firmware>"
        )
        updated = fw.ota_xml_set(xml, version_code=0x10004)
        updated = fw.ota_xml_set(updated, "TEMP.bin", file_size=0x1234, orig_size=0x1234, checksum=0xDEADBEEF)
        self.assertIn("<version_code>0x10004</version_code>", updated)
        self.assertIn("<file_size>0x1234</file_size>", updated)
        self.assertIn("<checksum>0xdeadbeef</checksum>", updated)


if __name__ == "__main__":
    unittest.main()
