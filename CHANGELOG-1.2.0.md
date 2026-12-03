# VULKANX AGEN 1.2.0 — IMZYY PROJECTED

## Interface update

- Opens in Coding Workspace by default; Overview remains available from the desktop workspace navigation.
- Replaces the previous startup card with the IMZYY PROJECTED motion sequence: moving text marquee, monochrome wordmark reveal, scanline, and progress animation.
- Refines the graphite/black/white design system, editor spacing, file rail, output panel, and interaction states.
- Reorders the mobile navigation around Code, AI, Deep Scan, Search, Memory, and Admin.
- Keeps the chat composer reachable above the mobile navigation and accounts for device safe-area insets.
- Adds a dedicated smooth spinner animation for loading states.

## Scope and validation

This release changes the frontend presentation and default navigation. It does not add unrestricted server-side execution or new provider capabilities. AI behavior continues to depend on the configured gateway and existing API routes.

The TSX source passed TypeScript transpilation syntax diagnostics, and the CSS passed a structural brace check. A full Next.js build was not run in this environment because dependency installation did not complete.
