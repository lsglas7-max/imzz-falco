# AXIS v1.35.2 — CI formatter license exclusion

## Failure addressed

The GitHub Actions workflow imports the pinned Amethyst Android bridge before running
`clean_format.py --check`. During that import, the upstream Amethyst `LICENSE` is copied
verbatim to `app/src/main/assets/third_party_licenses/AMETHYST-ANDROID-LGPL-3.0.txt`.
The formatter treated that generated upstream license text as AXIS source and rejected
its upstream whitespace layout.

## Correction

- Exclude directories named `third_party_licenses` from AXIS formatting checks.
- Keep first-party AXIS files, including JavaScript, CSS, Java, and project documentation,
  under the normal formatting checks.
- Add a regression test that creates a generated Amethyst license containing trailing
  whitespace and repeated blank lines, and verifies the license is excluded while an AXIS
  JavaScript asset remains included.
- Do not edit, normalize, or rewrite the upstream license text.

## Scope

Only `scripts/clean_format.py`, its regression tests, the source checksum manifest, and this
CI fix note are changed. AXIS UI assets, layout, navigation, menus, native behavior, and
feature implementations are unchanged.

## Validation

- Full Python test suite: 77 tests passed.
- `scripts/clean_format.py --check`: passed with a simulated generated Amethyst license
  present in `third_party_licenses`.
- Source checksum verification: passed.
- Workflow YAML and project structural verification: passed.

The hosted GitHub Actions workflow must still be rerun to confirm the remote job completes.
