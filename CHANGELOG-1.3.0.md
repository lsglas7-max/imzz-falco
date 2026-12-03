# VULKANX AGEN 1.3.0 — Workspace refinement

## Interface
- Enlarges the AI workspace and engine selection layout with clearer hierarchy and spacing.
- Adds one-character typewriter rendering for short assistant responses and faster chunk rendering for long responses.
- Adds subtle click feedback with a persistent workspace setting to disable it.
- Strengthens the assistant instructions for software engineering: complete files, exact paths, dependencies, validation, edge cases, and honest reporting of tests.
- Keeps the UI monochrome and removes live-search branding from the workspace.

## Web Research
- Removes the automatic search API route and its upstream gateway allowlist entry.
- Adds manual URL reading with HTML metadata/content extraction, published date metadata, RDAP domain registration date, and copy/source-to-AI actions.
- Shows unavailable dates explicitly rather than inventing them; labels RDAP registration separately from website publication.
- Adds URL validation, private-address blocking, redirect revalidation, response size limits, and rate limiting.

## Media Lab
- Adds Remotion storyboard generation and ZIP export with a pinned Remotion toolchain, bounded 4–7-scene timing (maximum 35 seconds), and optional uploaded audio track.
- Adds static and short animated WebP sticker export at 512×512 with size checks, plus download/share-sheet actions.
- Keeps sticker audio as a separate downloadable/shareable file because WebP does not carry audio.

## Validation notes
- The application UI exports source and media project assets; it does not execute arbitrary generated code.
- Remotion ZIP export is not equivalent to an MP4 render. Rendering needs a Node.js environment with compatible Chromium and FFmpeg.
- Actual model quality and availability remain dependent on the configured upstream AI/image gateway.
