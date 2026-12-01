#!/usr/bin/env python3
"""Unit tests for the Android APK native ABI audit."""

from __future__ import annotations

import importlib.util
import os
import tempfile
import zipfile
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location(
    "audit_android_native_stack", ROOT / "scripts/audit_android_native_stack.py"
)
assert SPEC and SPEC.loader
AUDIT = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(AUDIT)

class NativeAuditTests(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory(prefix="axis-audit-test-")
        self.root = Path(self.temp.name)
        self.readelf = self.root / "fake-readelf"
        # A tiny POSIX shell fake avoids starting Python for every readelf probe
        # (the APK audit invokes readelf three times per shared object).
        self.readelf.write_text(
            "#!/bin/sh\n"
            "case \"$1\" in\n"
            "  -h)\n"
            "    printf 'Class:                             %s\\n' \"${FAKE_CLASS:-ELF64}\"\n"
            "    printf \"Data:                              2's complement, little endian\\n\"\n"
            "    printf 'Machine:                           %s\\n' \"${FAKE_MACHINE:-AArch64}\"\n"
            "    ;;\n"
            "  -d) printf '%s\\n' \"${FAKE_DYNAMIC:-}\" ;;\n"
            "  --dyn-syms) printf '%s\\n' \"${FAKE_SYMBOLS:-}\" ;;\n"
            "esac\n",
            encoding="utf-8",
        )
        self.readelf.chmod(0o755)
        self.apk = self.root / "fixture.apk"
        with zipfile.ZipFile(self.apk, "w") as archive:
            for name in sorted(AUDIT.REQUIRED_LIBRARIES):
                archive.writestr("lib/arm64-v8a/" + name, b"fixture-elf")

    def tearDown(self) -> None:
        self.temp.cleanup()

    def test_accepts_arm64_libraries_with_system_dependencies(self) -> None:
        report = AUDIT.audit(self.apk, str(self.readelf))
        self.assertEqual("PASS", report["result"])
        self.assertEqual("arm64-v8a", report["abi"])
        self.assertEqual(len(AUDIT.REQUIRED_LIBRARIES), report["nativeLibraryCount"])

    def test_rejects_wrong_machine(self) -> None:
        os.environ["FAKE_MACHINE"] = "X86-64"
        try:
            with self.assertRaises(SystemExit):
                AUDIT.audit(self.apk, str(self.readelf))
        finally:
            os.environ.pop("FAKE_MACHINE", None)

    def test_rejects_unresolved_dependency(self) -> None:
        os.environ["FAKE_DYNAMIC"] = "(NEEDED) Shared library: [libmissing-axis.so]"
        try:
            with self.assertRaises(SystemExit):
                AUDIT.audit(self.apk, str(self.readelf))
        finally:
            os.environ.pop("FAKE_DYNAMIC", None)

    def test_rejects_glibc_symbol_versions(self) -> None:
        os.environ["FAKE_SYMBOLS"] = "UND some_function@GLIBC_2.28"
        try:
            with self.assertRaises(SystemExit):
                AUDIT.audit(self.apk, str(self.readelf))
        finally:
            os.environ.pop("FAKE_SYMBOLS", None)

    def test_rejects_non_arm64_native_abi(self) -> None:
        with zipfile.ZipFile(self.apk, "a") as archive:
            archive.writestr("lib/x86_64/libdesktop.so", b"not-android-arm64")
        with self.assertRaises(SystemExit):
            AUDIT.audit(self.apk, str(self.readelf))

    def test_rejects_duplicate_archive_paths(self) -> None:
        with zipfile.ZipFile(self.apk, "a") as archive:
            archive.writestr("lib/arm64-v8a/libaxisengine.so", b"duplicate")
        with self.assertRaises(SystemExit):
            AUDIT.audit(self.apk, str(self.readelf))

if __name__ == "__main__":
    unittest.main(verbosity=2)
