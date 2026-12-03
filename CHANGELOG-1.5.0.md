# VULKANX AGEN 1.5.0 — IMZYY PROJECTED

## Interface
- Rebuilt the AI chat viewport using a fixed-height grid. Message history scrolls independently from the composer and bottom navigation.
- Removed the duplicated engine/status strip from above the chat. The active engine is selected in the composer beside the attachment button.
- Added a visible application version marker to distinguish the updated source from an old Termux process or cached deployment.

## Startup sequence
- Replaced the old marquee-led intro with a left-to-centre IMZYY PROJECTED title entrance.
- Added a brief SVG fracture flash and a synthesized low-impact/crackle sound. Browser autoplay restrictions are respected; a first user gesture can unlock the sound.

## Media Lab
- Storyboard generation, FFmpeg MP4 rendering, and Remotion ZIP export are separate actions.
- MP4 render output is retained for an in-page video preview and an explicit download action.
- Blob URLs are no longer revoked after 1.5 seconds; download helpers now retain temporary URLs for 60 seconds. This is more tolerant of Android/Samsung Internet download handoff.
- Clarified the split: FFmpeg renders on the local Node/Termux server; Samsung Internet previews and downloads the resulting MP4.

## Verification notes
- TypeScript/TSX syntax and CSS structure checked.
- FFmpeg rendering still requires local FFmpeg with `drawtext` and `xfade` filters available.
- A full Next.js production build must be run after `npm install` on the target Termux environment.
