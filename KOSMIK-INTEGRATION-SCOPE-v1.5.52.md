# Kosmik TurboX v1.5.52 — Music API Integration

## Runtime providers

This version uses only the two user-selected Ranzzajaah search services for online music discovery and lyrics search. Both GET requests explicitly send the user query through `q`, URL-encoded as UTF-8.

- SoundCloud lookup: `/api/search/soundcloud?q=<encoded query>`
- Lyrics lookup: `/api/search/lyrics?q=<encoded query>`

## UI behavior

- SoundCloud discovery is the only online music catalog selector. The previous Apple Music selector is removed.
- Lyrics search combines the current track title and artist into one query string and sends it as `q`.
- Lyrics are returned from the search response where available; selecting a result applies the text locally and does not call another provider.
- LRC timestamp lines are preserved and synchronized by the existing player UI. Plain text responses are labeled as plain lyrics.
- Provider addresses, raw JSON, HTTP status, and exception details are not displayed in the app UI.

## Playback constraints

- Only explicit preview/sample audio fields are played inside the app.
- If no preview is returned, the app opens a valid SoundCloud permalink. It does not attempt to extract a full track from a webpage.

## Validation limitations

The host was inaccessible from the build environment at validation time. Parsers cover common JSON response envelopes and plain-text lyrics, but the exact live response schema remains to be confirmed on-device. Source lint and ZIP validation do not establish a successful APK build or live API playback.
