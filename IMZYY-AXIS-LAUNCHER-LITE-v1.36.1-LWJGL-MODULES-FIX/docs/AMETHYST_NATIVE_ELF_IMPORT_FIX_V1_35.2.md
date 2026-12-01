# AXIS v1.35.2 — Amethyst native ELF import correction

## Failure addressed

The Amethyst Gradle build completed, but the AXIS importer rejected the `libpojavexec.so` extracted from the debug APK during the ARM64 validation gate. The earlier importer depended on parsing `llvm-readelf --file-header` text and only inspected the APK copy, which did not provide enough diagnostic context and ignored the raw NDK build output.

## Correction

- Validate the ELF identity directly from the binary header: ELF magic, ELFCLASS64, little-endian encoding, `ET_DYN`, and `EM_AARCH64`.
- If the APK's `libpojavexec.so` is not a valid ARM64 shared object, search Amethyst's NDK build intermediates for a valid `arm64-v8a/libpojavexec.so` and use that exact output.
- If no valid ARM64 output exists, stop with the observed ELF header details. The workflow does not bypass the ABI validation.
- Keep `llvm-readelf` for inspecting `DT_NEEDED` dependencies after the ELF binary has passed validation.

## Scope

Only the CI-side Amethyst native-library importer, its regression tests, and workflow test list are changed. AXIS UI, menus, layout, launcher behavior, and feature code are untouched.

## Validation

The regression tests synthesize ELF headers for a valid AArch64 shared object and invalid cases (wrong machine, 32-bit class, non-ELF placeholder), and verify preference for the real `arm64-v8a` NDK intermediate.

A real Android build/import must still be run in GitHub Actions to confirm the upstream NDK output and final APK packaging.
