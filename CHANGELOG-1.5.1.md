# VULKANX AGEN 1.5.1

## Focused fixes
- Fixed native mobile document scrolling for all non-chat workspace views. Media Lab and other long tool pages now use normal page scroll; the chat workspace retains its independent message scroller and pinned composer.
- Added automatic local beat analysis when an audio track is selected or dropped. The browser decodes the audio, builds a short-time energy onset envelope, estimates the dominant BPM with autocorrelation, and creates a beat grid.
- Storyboard prompts receive the measured tempo and beat grid. Scene durations are snapped toward musical bar lengths where possible.
- FFmpeg render accepts validated beat timestamps and snaps crossfade transition points to nearby beats when available.

## Boundaries
- BPM is an estimate from waveform energy; heavily syncopated, ambient, speech-only, or low-dynamic-range audio may not produce a reliable tempo. The UI reports low confidence rather than inventing a BPM.
- Beat analysis runs in the browser using Web Audio. Audio is still uploaded to the local render endpoint only when the user renders the MP4.
