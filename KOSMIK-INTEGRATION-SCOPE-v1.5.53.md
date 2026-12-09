# Kosmik TurboX v1.5.53 — Imzz Musicx

## Music UI
- Renamed the Music section header, tab label, Home tile, floating HUD shortcut, and playback notification to **Imzz Musicx**.
- Replaced the vinyl-record artwork with a two-reel cassette illustration.
- The two cassette reels rotate in opposite directions during active playback and remain visually still while paused.

## Playlist behavior
- Added a dedicated **＋ PLAYLIST** action to each SoundCloud search result.
- Clicking a result still performs the primary action: play the preview when available, otherwise open the provider source page.
- Online results can be saved even when they do not contain a playable preview. Such entries are marked as source-only and open their source page when selected.
- Source URL and playability are persisted, while older playlist entries remain readable through default values.
- Previous/next and automatic track progression skip entries without playable preview audio.
- If an already saved source-only entry later receives a preview URL, it is upgraded to a playable playlist entry.

## Validation status
- ZIP integrity and SHA-256 checked after packaging.
- Whitespace and EOF checks performed for changed files.
- Full Android Gradle build and real-device playback/animation testing still require the Android SDK build workflow and a device.
