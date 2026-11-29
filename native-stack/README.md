# AXIS native stack inventory

`STACK_LOCK.json` records candidate low-level dependencies, their upstream references, pins and current integration status. It intentionally distinguishes a reviewed source reference from a reproducible native build and from a device-tested game session.

No `.so` or `.jar` files are stored here. Native binaries must be produced from the recorded upstream source in CI and checked for arm64-v8a ABI, symbols, license notices, dependent libraries and SHA-256 before they can be packaged.
