# Kosmik TurboX v1.5.48 Integration Scope

## Visual system
- Unified palette: obsidian black, champagne gold, warm amber/bronze and ivory text.
- Home command deck uses symmetric gold rails and low-light geometry inspired by the supplied reference.
- Account/login cards, Macro Pads, Bantu, Tools, and landscape surfaces share the same warm palette.
- Cool colors remain only where they convey a semantic state or belong to game/resource artwork.

## Portrait floating HUD
- On an upright handset, the overlay renders as a compact horizontal dashboard without rotating the device.
- A movable K handle opens the panel; the title rail lets the user drag the HUD.
- HUD actions include BOOST, MACRO editor, MUSIC and TOOLS.
- Metrics use existing live view bindings; no fabricated benchmark figures are introduced.
- The HUD window is non-focusable and non-modal so the underlying game remains touch-through outside the panel.
- No screen-orientation lock, DPI modification or resolution modification is introduced.

## Music
- Audio files are imported through Android Storage Access Framework; read permission grants are persisted.
- Track metadata is read locally with MediaMetadataRetriever.
- Playback uses Android MediaPlayer with media audio attributes.
- A foreground media-playback service keeps the app process available while the user returns to a game.
- Playlist metadata and per-track lyrics are stored locally in SharedPreferences.
- LRC timestamps are parsed; the current lyric line follows playback position.
- The Liquid Glass player panel can be dragged within its viewport and includes animated bubbles and a vinyl animation.
- The Music tab is separate from Audio Lab tuning controls.

## Known limitations
- The library plays local audio chosen by the user; no online streaming catalog is supplied.
- Synced lyrics require a user-provided `.lrc` file; plain lyrics can be edited and saved per track.
- Android foreground-service playback and the overlay need on-device verification.
- Full Gradle/Android build and runtime tests were not run in this environment.
