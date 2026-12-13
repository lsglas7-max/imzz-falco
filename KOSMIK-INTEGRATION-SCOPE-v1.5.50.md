# Kosmik TurboX v1.5.50 - Public LRCLIB Lyrics

## Music UX
- The Music tab searches lyrics without requiring the user to enter an API key.
- Search accepts a track title and optional artist; artist-only input uses a global metadata query.
- Displays LRCLIB matches with title, artist, album, and duration metadata when available.
- Loads lyrics only after the user chooses a match.
- Prefers timestamped LRC lyrics; uses plain lyrics if synchronized timestamps are unavailable.
- Saves selected lyrics to the current local playlist item for later playback.
- Manual .lrc import remains optional.

## Provider integration
- Uses LRCLIB's public HTTPS API: GET /api/search and GET /api/get/{id}.
- No API key, account, developer registration, or embedded secret is required for anonymous public access.
- Identifies the client with a KosmikTurboX User-Agent as requested by provider documentation.
- Handles 404, 429 with Retry-After, and 503 responses without aggressive automatic retries.
- Clears obsolete Musixmatch API-key preferences and its Android Keystore alias on upgrade.

## Limitations
- The stable search endpoint returns at most 20 results and currently has no pagination.
- Free/no-key public access is rate-limited; it is not an unlimited guaranteed service.
- Catalog coverage varies: not every track has lyrics, and not every result has synchronized LRC timestamps.
- Existing local audio import, playback, and playlist features are unchanged.
- Not built with Gradle or tested on device in this environment.
