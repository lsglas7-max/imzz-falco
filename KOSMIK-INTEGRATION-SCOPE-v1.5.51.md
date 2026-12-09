# Kosmik TurboX v1.5.51 - Gencipta Music Discovery

## Music discovery
- SoundCloud and Apple Music source selectors are available inside Music.
- Search uses the user-provided Gencipta gateway URLs and URL-encodes the `q` parameter.
- Displays normalized title, artist, album, and playable-preview availability.
- If an explicit preview/sample URL exists, the player adds it to the local playlist and attempts preview playback.
- If no preview exists, the row opens an official SoundCloud/Apple Music page when the response contains a link on an allowed provider domain.
- Full-track extraction and downloading are not attempted. The app uses previews only and otherwise sends the user to the provider.

## UI and errors
- Endpoint URLs, response bodies, HTTP codes, stack traces, and low-level exception messages are never shown in Music UI states.
- Search failures use generic messages such as "Pencarian sedang tidak tersedia. Coba lagi sebentar."
- Music UI does not expose an API-key field or endpoint setting.
- Provider labels identify only the catalogue selected by the user; endpoint details remain internal to the client code.

## JSON compatibility
- Parser supports top-level arrays, nested JSON envelopes, common result arrays, nested `attributes`, artist/user objects, Apple-style `previews`, artwork objects, and common title/artist/album fields.
- Unknown fields are ignored. If no track candidates can be normalized, the UI shows a neutral empty result.

## Limitations / verification
- Search endpoint response bodies were not reachable from the build environment, so parsing support is based on common response shapes and needs live-device confirmation.
- Search results may provide metadata only. Preview availability depends on what the endpoint returns.
- Apple Music previews are not necessarily full tracks; some tracks may need to open in the provider app/site.
- Endpoint constants are hidden from the app UI but can be recovered by inspecting/decompiling the APK. No API secret is included in the supplied URLs.
- No Gradle/Android SDK build or on-device playback test was run in this environment.
