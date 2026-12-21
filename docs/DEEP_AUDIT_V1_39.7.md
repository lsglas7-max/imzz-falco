# AXIS v1.39.7 — deep source audit and mobile-data safety

## Scope

This audit inspects the v1.39.6 source package and records the changes made for the v1.39.7 preflight/quota-guard source release. It follows the Vanilla Mojang instance path from the JavaScript install action through `AxisBackend`, `MojangGameInstaller`, local cache/storage validation, and the HTTP transfer implementation. It also inspects the Android game bootstrap and loader/renderer status fields to avoid treating package presence or a call to `Minecraft.main()` as proof of gameplay.

This is a source/host audit. It is not an Android APK build, physical-device test, Minecraft world test, or FPS benchmark.

## Findings in the prior source

1. The previous Vanilla installer fetched the client JAR before calculating the complete libraries/assets payload. The estimated byte total did not correctly include every file category at the point where the first large transfer began.
2. The old transfer retry path could restart a large file from byte zero after an interrupted transfer. Integrity failures could be retried even though another request would not repair a bad metadata/hash response.
3. Candidate native files and a prior Java process probe were not equivalent to a successfully created EGL surface, child-JVM GLFW window, `dlopen`ed renderer, Minecraft menu, or rendered world.
4. The game process status only means `Minecraft.main(String[])` was invoked. It deliberately keeps world/mod/shader/frame-time proof flags false.
5. LWJGL 2 and LWJGL 3 versions other than the pinned Android 3.3.3 stack are blocked. Zink/VirGL are not integrated. CurseForge remote dependency resolution is incomplete. Fabric/Quilt profile wiring and Forge/NeoForge installer runner source do not yet prove actual in-world mod initialization.

## v1.39.7 changes

### Download order and consent

- Initial user consent is required before reading the Mojang manifest and version JSON. The UI discloses a hard 24 MiB combined preflight metadata budget.
- The backend then requires ARM64, packaged native engine/Amethyst/GLFW/OpenAL/renderer candidates, a runtime matching Mojang's required Java major that has previously passed the Android/Bionic `java -version` probe, and the exact LWJGL 3.3.3 native stack.
- Only after those candidate checks pass is the asset-index JSON fetched. The installer still does not fetch the client JAR, library JARs or asset objects during preflight.
- A second explicit confirmation shows metadata bytes already consumed, remaining client/library/asset bytes, verified cache, old partial bytes eligible for resume, and additional free storage needed. Cancelling at this point does not download game binaries.

### Limits and validation

- Combined preflight metadata: maximum 24 MiB.
- Single HTTP metadata response: maximum 16 MiB.
- One binary artifact: maximum 512 MiB.
- Total current-session payload (metadata + remaining binaries): maximum 3 GiB.
- Asset index object count: maximum 150,000.
- Free-space reserve: 128 MiB above the estimated additional bytes and asset-index write.
- All binary files require an allowed HTTPS host, the metadata size, and SHA-1 validation. Existing files count as cache only if both length and SHA-1 match.
- If Android cannot report usable free space, the installer stops instead of treating an unknown value as unlimited storage.

### Interrupted-download behavior

- Incomplete files are stored as `.axis-part` in the destination directory.
- When a transfer resumes, AXIS sends `Range: bytes=<current-length>-` and requires HTTP 206 plus a matching `Content-Range` and total size.
- If a server responds with HTTP 200 to a Range request, AXIS rejects it before reading that response body, deletes the unusable partial file, and requires a fresh estimate that counts the full artifact before any restart.
- Network interruption and short transfer can retry from the saved offset. SHA-1/size/integrity failures stop immediately and discard the untrusted partial file.
- A deterministic Java HTTPS harness runs the actual `MojangGameInstaller` implementation and verifies: (a) a 1 MiB payload interrupted at 256 KiB resumes from byte 262144 and completes SHA-1 validation; (b) a server without Range is stopped without consuming its second body; (c) a bad SHA-1 is not retried; and (d) the estimator counts resumable bytes separately from SHA-1 verified cache and computes remaining transfer/storage correctly.

### Byte-estimate semantics

`downloadBytes` and `totalSessionNetworkBytes` describe the current attempt only. The total includes metadata already fetched during this attempt plus remaining payload bytes. `.axis-part` bytes are prior-attempt data already consumed from the user's plan; when the endpoint supports Range, the estimate identifies them separately and excludes them from current remaining bytes. If the server ignores Range, AXIS deletes the unusable partial and a fresh estimate counts the entire artifact again. `cachedBytes` counts only complete size/SHA-1 verified files. HTTP/TLS/redirect/proxy accounting overhead is not included, so the displayed estimate is not an exact mobile-carrier byte meter. The Vanilla install estimate also excludes separate downloads of a Java runtime, native bundle, mods, resource packs and shader packs; the preflight requires the runtime/native candidates to already be present.

## What this does NOT prove

The engine preflight reports candidate package files and an earlier Java process probe. The following device evidence remains false/not supplied:

- Android EGL Surface creation for the game renderer.
- Successful GLFW native window creation inside the child JVM.
- Successful renderer `dlopen` and actual Minecraft world frames.
- In-game audio playback.
- In-world touch, keyboard and mouse operation.
- Fabric/Quilt/Forge/NeoForge mod initialization in a real world.
- Iris/Oculus shader compilation and visible shader output.
- 15-minute FPS, 1% low, frame-time, RAM and thermal measurements.

The Android game path uses a Surface-owning Activity and Amethyst bridge in source, but this source review cannot prove it works on a physical device. A diagnostic EGL clear or `Minecraft.main()` invocation is not accepted as a Minecraft world render.

## Validation run in the current workspace

- 102 targeted Python tests passed across the preflight/quota guard, native-stack claims, release hardening, loader installer contract, runtime bootstrap, LWJGL packaging, Amethyst packaging, engine component integration, child-process lifecycle, Gradle bootstrap and formatting groups.
- The Java download integration harness passed all four scenarios listed above.
- The app JavaScript passed `node --check`.
- Project structural verification and workflow YAML validation passed. The Amethyst verifier passes in `--source-only` mode; the full artifact mode correctly requires the generated JAR/`.so` files that GitHub Actions creates from the pinned upstream checkout and that are intentionally omitted from this source ZIP.
- The Java 8-compatible runtime bridge test suite passed in a host JDK environment (see release validation log/CI workflow).
- A full `unittest discover` run was not used as an acceptance claim; a prior full-discovery attempt exceeded the local runner time limit in the native-stack audit test. The targeted modules listed above completed successfully.

## Build and device boundary

The source ZIP intentionally omits generated Amethyst binary outputs (the GLFW stub JAR and upstream native `.so` files). The GitHub Actions workflow checks out the pinned Amethyst revision, builds those artifacts and packages them into APK inputs before the Android build; the source-only verifier confirms the AXIS call chain but cannot substitute for that hosted build.

The current workspace has no `ANDROID_HOME`, `ANDROID_SDK_ROOT`, Android NDK, `sdkmanager`, `adb`, or local Gradle installation. Therefore no Android APK was built, installed, or run here. Hosted CI may build an APK when the source is pushed and the workflow dependencies are available, but no green hosted run is claimed by this audit. No statement that AXIS is fully playable or that FPS is stable is justified yet.

## Safe recommendation

Do not spend mobile data on a large instance until the Android APK is built and the candidate package checks pass on the device. If the user chooses to continue with Vanilla installation, the app must show the two confirmations and the actual estimate first. Review the total current-session payload and available storage; cancel when the amount is not acceptable. This guard reduces wasted data but cannot guarantee that the game will render successfully after download.
