# VULKANX AGEN 1.4.0 — IMZYY PROJECTED

## Mobile conversation layout
- Locked the chat view to the dynamic viewport on mobile.
- Made the messages panel the only vertically scrolling region.
- Anchored the composer above the fixed bottom navigation without sticky-bottom collision.
- Removed the large engine cards from the chat header and moved engine selection into the composer beside the attachment control.
- Reduced mobile header density and normalized 6-item navigation spacing.

## Video rendering
- Added `POST /api/media/render`, a local Node.js route that runs FFmpeg without invoking a shell.
- Accepts a validated 4–7 scene storyboard and optional audio track.
- Produces 1280×720, 24 FPS MP4 with crossfades, animated title placement, H.264 when available, and AAC audio.
- Caps audio at 24 MB and video duration at 35 seconds.
- Rejects Vercel Serverless execution; rendering should run on a local Node host with FFmpeg installed.
- Remotion source ZIP includes exact CLI/core versions and explicit browser/render commands for supported desktop/Linux hosts.

## Verification notes
- Static TypeScript/TSX validation and archive integrity are checked before release.
- FFmpeg render requires `pkg install ffmpeg -y` in Termux. Actual device render should be smoke-tested on the target handset.
- Remotion CLI rendering requires a supported browser host; the VULKANX local FFmpeg route is the Android-friendly MP4 path.
