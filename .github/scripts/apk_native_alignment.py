#!/usr/bin/env python3
"""Report the page alignment of every native library in the release APK.

Android 15/16 devices increasingly run 16 KB page-size kernels, and they require the LOAD
segments of a 64-bit shared object to be aligned to 16 KB. A library built for 4 KB pages is a
known cause of native crashes that no amount of Kotlin can catch — so the release checks its own
APK instead of assuming the third-party build is right.

Informational by default (the WebRTC binaries are shipped by an upstream project); pass --strict
to make an under-aligned 64-bit library fail the build.
"""
from __future__ import annotations

import struct
import sys
import zipfile

PT_LOAD = 1
ALIGNMENT_16K = 16384


def load_alignments(data: bytes) -> list[int]:
    """The p_align of every PT_LOAD segment in an ELF64 image, or [] if it is not ELF64."""
    if len(data) < 64 or data[:4] != b"\x7fELF" or data[4] != 2:
        return []
    (e_phoff,) = struct.unpack_from("<Q", data, 0x20)
    (e_phentsize,) = struct.unpack_from("<H", data, 0x36)
    (e_phnum,) = struct.unpack_from("<H", data, 0x38)
    aligns: list[int] = []
    for index in range(e_phnum):
        offset = e_phoff + index * e_phentsize
        if offset + 56 > len(data):
            break
        (p_type,) = struct.unpack_from("<I", data, offset)
        (p_align,) = struct.unpack_from("<Q", data, offset + 48)
        if p_type == PT_LOAD:
            aligns.append(p_align)
    return aligns


def main(argv: list[str]) -> int:
    if len(argv) < 2:
        print("usage: apk_native_alignment.py <apk> [--strict]")
        return 2
    apk_path = argv[1]
    strict = "--strict" in argv[2:]

    under_aligned_64: list[tuple[str, int]] = []
    rows: list[tuple[str, int]] = []
    with zipfile.ZipFile(apk_path) as apk:
        for name in sorted(apk.namelist()):
            if not name.startswith("lib/") or not name.endswith(".so"):
                continue
            try:
                data = apk.read(name)
            except Exception as error:  # a corrupt entry is worth knowing about, not crashing on
                print(f"  {name}: could not be read ({error})")
                continue
            aligns = load_alignments(data)
            if not aligns:
                continue
            smallest = min(aligns)
            rows.append((name, smallest))
            is_64 = any(abi in name for abi in ("arm64-v8a", "x86_64"))
            if is_64 and smallest < ALIGNMENT_16K:
                under_aligned_64.append((name, smallest))

    if not rows:
        print("No native libraries found in the APK.")
        return 0

    print("Native library page alignment (16 KB is required on 16 KB-page devices):")
    for name, align in rows:
        mark = "OK " if align >= ALIGNMENT_16K else "4K "
        print(f"  {mark} {align:>6} bytes  {name}")

    if under_aligned_64:
        for name, align in under_aligned_64:
            message = (
                f"{name} is aligned to {align} bytes, not 16 KB. "
                "On a 16 KB-page device this library can fail to load or crash natively."
            )
            print(f"::warning title=Native alignment::{message}")
            print(f"WARNING: {message}")
        if strict:
            return 1
    else:
        print("Every 64-bit native library is 16 KB aligned.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
