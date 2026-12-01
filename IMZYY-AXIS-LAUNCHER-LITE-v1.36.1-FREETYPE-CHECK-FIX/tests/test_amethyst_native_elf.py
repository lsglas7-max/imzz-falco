from __future__ import annotations

import struct
import tempfile
import unittest
from pathlib import Path

import sys
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
from import_amethyst_glfw_bridge import (  # noqa: E402
    find_built_arm64_library,
    verify_arm64,
)

def make_elf(*, elf_class: int = 2, data_encoding: int = 1,
             elf_type: int = 3, machine: int = 183) -> bytes:
    header = bytearray(64)
    header[:4] = b"\x7fELF"
    header[4] = elf_class
    header[5] = data_encoding
    header[6] = 1
    endian = "<" if data_encoding == 1 else ">"
    struct.pack_into(endian + "HH", header, 16, elf_type, machine)
    return bytes(header)

class AmethystNativeElfTests(unittest.TestCase):
    def test_accepts_arm64_elf64_shared_object(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "libpojavexec.so"
            path.write_bytes(make_elf())
            verify_arm64(path)

    def test_rejects_wrong_machine(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "libpojavexec.so"
            path.write_bytes(make_elf(machine=62))
            with self.assertRaisesRegex(RuntimeError, "EM_AARCH64=183"):
                verify_arm64(path)

    def test_rejects_32_bit_elf(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "libpojavexec.so"
            path.write_bytes(make_elf(elf_class=1))
            with self.assertRaisesRegex(RuntimeError, "expected ELF64"):
                verify_arm64(path)

    def test_rejects_non_elf_placeholder_with_byte_diagnostic(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "libpojavexec.so"
            path.write_bytes(b"not an ELF library")
            with self.assertRaisesRegex(RuntimeError, "first_bytes=6e 6f 74"):
                verify_arm64(path)

    def test_uses_valid_arm64_ndk_intermediate_when_present(self):
        with tempfile.TemporaryDirectory() as temp:
            upstream = Path(temp)
            output = upstream / "app_pojavlauncher/build/intermediates/ndkBuild/debug/obj/local/arm64-v8a/libpojavexec.so"
            output.parent.mkdir(parents=True)
            output.write_bytes(make_elf())
            found = find_built_arm64_library(upstream, "libpojavexec.so")
            self.assertEqual(found, output)

    def test_ignores_non_arm64_intermediate(self):
        with tempfile.TemporaryDirectory() as temp:
            upstream = Path(temp)
            output = upstream / "app_pojavlauncher/build/intermediates/ndkBuild/debug/obj/local/armeabi-v7a/libpojavexec.so"
            output.parent.mkdir(parents=True)
            output.write_bytes(make_elf(elf_class=1, machine=40))
            self.assertIsNone(find_built_arm64_library(upstream, "libpojavexec.so"))

if __name__ == "__main__":
    unittest.main(verbosity=2)
