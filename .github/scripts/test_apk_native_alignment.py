"""The release's own native-alignment check: it must read real ELF headers, not guess."""
import contextlib
import io
import struct
import tempfile
import unittest
import zipfile
from pathlib import Path

import apk_native_alignment as alignment


def fake_elf64(align: int) -> bytes:
    """A minimal ELF64 with one PT_LOAD program header carrying `align`."""
    header = bytearray(64)
    header[0:4] = b"\x7fELF"
    header[4] = 2  # 64-bit
    struct.pack_into("<Q", header, 0x20, 64)   # e_phoff
    struct.pack_into("<H", header, 0x36, 56)   # e_phentsize
    struct.pack_into("<H", header, 0x38, 1)    # e_phnum
    program = bytearray(56)
    struct.pack_into("<I", program, 0, 1)      # PT_LOAD
    struct.pack_into("<Q", program, 48, align)
    return bytes(header + program)


class NativeAlignmentTest(unittest.TestCase):

    def test_reads_the_program_header_alignment(self):
        self.assertEqual(alignment.load_alignments(fake_elf64(16384)), [16384])
        self.assertEqual(alignment.load_alignments(fake_elf64(4096)), [4096])

    def test_ignores_things_that_are_not_elf64(self):
        self.assertEqual(alignment.load_alignments(b"not an elf"), [])
        self.assertEqual(alignment.load_alignments(b"\x7fELF"), [])

    def _apk(self, align: int):
        tmp = Path(tempfile.mkdtemp()) / "app.apk"
        with zipfile.ZipFile(tmp, "w") as apk:
            apk.writestr("lib/arm64-v8a/libwebrtc.so", fake_elf64(align))
        return tmp

    def test_passes_when_aligned_and_fails_in_strict_mode_when_not(self):
        aligned = self._apk(16384)
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(alignment.main(["x", str(aligned), "--strict"]), 0)

        unaligned = self._apk(4096)
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            self.assertEqual(alignment.main(["x", str(unaligned)]), 0)     # informational
        self.assertIn("::warning title=Native alignment::", output.getvalue())

        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(alignment.main(["x", str(unaligned), "--strict"]), 1)

    def test_reports_each_under_aligned_64_bit_library(self):
        tmp = Path(tempfile.mkdtemp()) / "app.apk"
        with zipfile.ZipFile(tmp, "w") as apk:
            apk.writestr("lib/arm64-v8a/libimage_processing_util_jni.so", fake_elf64(4096))
            apk.writestr("lib/arm64-v8a/libwebrtc.so", fake_elf64(4096))
            apk.writestr("lib/armeabi-v7a/liblegacy.so", fake_elf64(4096))

        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            self.assertEqual(alignment.main(["x", str(tmp)]), 0)

        warnings = [line for line in output.getvalue().splitlines() if line.startswith("::warning")]
        self.assertEqual(2, len(warnings))
        self.assertTrue(any("libimage_processing_util_jni.so" in line for line in warnings))
        self.assertTrue(any("libwebrtc.so" in line for line in warnings))
        self.assertFalse(any("liblegacy.so" in line for line in warnings))


if __name__ == "__main__":
    unittest.main()
