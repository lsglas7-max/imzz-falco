# IMZYY KNOX GAME TURBO v9.2.3 — CACHE EXCLUSION & FREEZE FIX

## Upgrade v9.2.3

- Cache Cleaner never targets `com.imzyyknox.gameturbo`; the package is excluded from inventory and rejected again at the Shizuku command boundary.
- Removed system-wide cache-clearing APIs because Android cannot guarantee excluding KNOX's own cache from them.
- Removed KNOX's own cache-directory wipes from Optimize, startup Turbo Boost, the CACHE APP shortcut, and floating cache flows.
- Cache cleanup targets other apps one package at a time with `pm clear --cache-only`; app data is not the requested target.
- Removed the `MANAGE_EXTERNAL_STORAGE` permission from the cache-cleaner flow; targeted cleanup uses Usage Access plus Shizuku only when explicitly started.
- Moved package inventory / Minecraft launcher enumeration to background workers and added lifecycle guards.
- Floating cache inventory now refreshes only while its panel is visible, at most once per minute, reducing repeated work on low-RAM devices.
- Removed the recursive main-looper recovery hook and corrected cache result labels so failed operations cannot be shown as successful.
- Version: **9.2.3** (versionCode 42). Source patch; full Android build and on-device test are still required.

## Previous upgrade v9.2.2 — Shizuku & permission cleanup

- Replaced the deprecated Shizuku process path with a `UserService` AIDL bridge.
- Reduced the initial permission wizard; feature-specific permissions are requested only when the matching feature is used.
- The v9.2.1 AIDL hotfix corrected mixed transaction declarations; the current v9.2.3 source retains that fix.

## Previous upgrade v9.2.1 — Fix AIDL transaction declaration

### v9.2.1 build hotfix
- Assigned transaction ID `1` to `execute(...)` while retaining Shizuku's reserved `16777114` ID for `destroy()`.
- This resolves AIDL compiler error: “You must either assign id's to all methods or to none of them.”
- No Shizuku command behavior, permissions, or UI flow changed in this hotfix.

- Replaces reflection into private/deprecated `Shizuku.newProcess` with the documented Shizuku `UserService` bridge. This repairs the shared command path used by per-app cache cleanup, force-stop, Game Mode, ANGLE, monitoring, and Anti-mati.
- The UserService receives an argument array through a small AIDL interface; it does not concatenate app names into a shell command string. Command timeouts and bounded output capture are retained.
- Per-app cache cleanup continues to call `pm clear --cache-only PACKAGE`; it does not call `pm clear PACKAGE`, so app data and game worlds are not intentionally targeted. Android may still reject individual packages or operations according to firmware permissions.
- Cache failure logs now show the underlying exception or PackageManager output instead of only `IllegalArgumentException`. The PER APP queue reports failed count and the last failure detail.
- Version: **9.2.1** (versionCode 40). Fixed mixed AIDL transaction declarations in `IKnoxRemoteShell.aidl`; Android SDK build and on-device validation are still required.

# IMZYY KNOX GAME TURBO v9.1.8 — NO FX • FLOATING SHIELD • POTATO COMPARE

## Dihapus
- Fitur FX (ENERGY LASH OVERLAY: tombol TAMPILKAN FX / HIDE FX, pita cahaya, bubble FX, suara arcade) dihapus total dari kode, UI, dan aset
  (`ArcadeFxBubbleView`, `ArcadeFxBurstView`, `ArcadeSoundEngine`, `EnergyRibbonView`, `res/raw/arcade_*.wav`, `knox_energy_whip.png`).
- Sisa preferensi `fx_*` dibersihkan satu kali saat service pertama jalan.
- Efek suara Voice Studio (voice changer) TIDAK ikut dihapus.

## Floating window lebih kuat
- Watchdog alarm sekarang alarm presisi (`setExactAndAllowWhileIdle`) tiap 60 detik bila diizinkan, cadangan alarm biasa 90 detik. Service terus menggeser alarm itu
  selama sehat, jadi alarm hanya berbunyi setelah proses benar-benar mati.
- Bug rantai pemulihan diperbaiki: sebelumnya, bila start service diblokir Android, alarm berikutnya tidak dijadwalkan lagi dan percobaan berhenti di 5 kali. Sekarang alarm
  berikutnya selalu dijadwalkan lebih dulu dan retry memakai back-off 12 dtk sampai maksimal 2 menit tanpa menyerah selama panel diaktifkan pengguna.
- Lapisan ketiga: `ServiceRecoveryJob` (JobScheduler periodik 15 menit, persisted) ikut menghidupkan service setelah proses mati atau reboot.
- Error di thread latar (`new Thread` yang tidak ditangkap) tidak lagi mematikan seluruh proses saat floating aktif. Thread itu saja yang berhenti dan error dicatat.
- Penjaga loop utama: error di callback UI dicatat dan loop dilanjutkan saat floating aktif, maksimal 6 kali per menit. Lebih dari itu proses dibiarkan crash normal.
- Sampler monitor memakai satu worker yang dipakai ulang, bukan membuat Thread baru tiap detik (lebih ringan di HP RAM kecil).
- Laporan KENAPA FLOATING MATI kini menampilkan status perisai: alarm presisi, job pemulihan, bebas optimasi baterai, jumlah gagal pulih.
- Catatan historis v9.1.9: saat itu watchdog menggunakan `USE_EXACT_ALARM` / `SCHEDULE_EXACT_ALARM`; v9.2.0 menggantinya dengan alarm non-presisi dan JobScheduler, sehingga tidak meminta akses alarm tepat.

## Texture potato
- Filter potato baru: rata-rata warna per blok (berbobot alpha), bukan ambil satu piksel. Tekstur hanya-tembus/hanya-solid (daun, kaca, tanaman) tetap tembus pandang.
- Konversi pack memakai sampai 3 thread kerja; urutan file di zip tetap terjaga dan memori dibatasi. Ada progres persen dan tombol BATALKAN.
- HEMAT VRAM (eksperimen, Java saja, default OFF): tekstur blok dan item tanpa `.mcmeta` benar-benar dikecilkan ukurannya. GUI, font, entity, dan tekstur beranimasi dilewati.
  Mode normal tetap mempertahankan resolusi asli, jadi memori GPU tidak turun.
- Perbandingan sebelum/sesudah dengan slider: kiri = ASLI, kanan = POTATO. Geser ke kiri atau kanan sampai mentok, tap untuk lompat. Ada di Pixel Texture Studio
  (contoh dari pack yang dipilih, atau 6 contoh bawaan) dan di tab Pixel jendela floating (contoh bawaan, pilih ukuran blok 2x sampai 8x).
- Info ukuran PNG sebelum/sesudah, dan perkiraan memori GPU saat HEMAT VRAM aktif.

## Status uji
- Seluruh source dicek kompilasi dengan `javac` terhadap android.jar API 34 dan stub Shizuku. Build Gradle penuh dan uji di perangkat belum dilakukan.
- Pemulihan floating tetap best-effort. Force Stop dari pengguna atau pembatasan OEM bisa menghentikan app dan tidak bisa dilewati oleh aplikasi mana pun.

# IMZYY KNOX GAME TURBO v9.1.7 — MONITOR UI + FAST ASYNC SAMPLING + RECOVERY

## Upgrade v9.1.7
- **System Monitor layout rebuilt:** dedicated title/subtitle header, no overlapping baselines, stable four-column metric tiles, adaptive reflow, and separate CPU/GPU spark bars.
- Floating Live Monitor now uses a 320dp × 142dp card and clamps dragging to screen bounds. The Graphic Pixel preview retains its previous 128dp height.
- **Fast monitor sampling:** local CPU/GPU, battery, thermal, and display values are sampled without waiting for Shizuku shell commands. Remote CPU/GPU reads run asynchronously and publish cached data when available.
- FPS queries run on a separate background worker, with bounded command timeouts, so slow `dumpsys` calls do not block CPU/GPU refresh.
- GPU-unavailable states are labelled `NO COUNTER` / `NO DATA`, not as an instruction to request Accessibility. A detected GPU model remains visible when a utilization counter is not exposed by the firmware.
- Floating recovery alarm interval is shortened from 10 minutes to 3 minutes. The in-process overlay watchdog remains active; Android can still defer alarms or block restarts after Force Stop/OEM restrictions.
- Existing Game Mode, ANGLE integration, Pixel Texture Studio, Shizuku, Voice Studio, FX, and application menus are retained.

# IMZYY KNOX GAME TURBO v9.1.6 — AUTO ANGLE GAME INTEGRATION

## Graphic Pixel by Imzyy
- Removes the old `wm size` Potato Render control. KNOX no longer changes the phone's logical display resolution or aspect ratio for this feature.
- Adds a local SAF-based Pixel Texture Studio for user-selected Minecraft Java `.zip` resource packs / version `client.jar` archives and Minecraft Bedrock `.mcpack` resource packs.
- Converts PNG textures inside `textures/` paths using nearest-neighbor downscale/upscale, preserving each texture's original dimensions and alpha channel. The source archive is never modified.
- Java output keeps `pack.mcmeta` and only exports resource-pack content (`assets/`, `overlays/`, `pack.mcmeta`, optional `pack.png`). A selected version `client.jar` can therefore be converted without copying Java classes or META-INF files. Output can be copied through SAF to the selected instance `resourcepacks` folder used by Zalith / Mojo / Pojav. The user still activates the pack inside Minecraft.
- Bedrock output keeps `manifest.json`, regenerates pack/module UUIDs to avoid colliding with the source pack, and exports `.mcpack` for import into the official Bedrock app.
- Pixel block strengths: 2x, 3x, 4x, 6x, and 8x.
- TGA and non-PNG formats are preserved unchanged. Only PNG texture files from the user-supplied pack are transformed. For a full vanilla conversion, the user must select a full texture/resource pack containing those vanilla textures; KNOX does not extract proprietary assets from the game APK.
- The studio does not inject a post-processing shader into arbitrary Minecraft/game processes. Java resource packs replace texture assets; they do not pixelate every rendered frame or UI element.

## Launcher and platform support
- Java launcher targets: Zalith Launcher 2, legacy Zalith Launcher, MojoLauncher / MJLauncher, and Pojav-compatible launchers. The output pack is launcher-instance-compatible when imported into the selected instance's `resourcepacks` folder.
- Bedrock target: official Minecraft Bedrock Android via `.mcpack` import. The pack uses Bedrock `manifest.json` structure.
- Other Android games: universal GPU post-processing is not promised on stock Android. External GLES layers require the target app to opt in through its manifest, be debuggable, or run on a userdebug/root-enabled system. A normal Game Turbo app cannot add the target app's manifest opt-in. Unsupported games are not shown as pixel-render active.
- No display-wide `wm size`, no fake shader status, and no Accessibility dependency are used by Pixel Texture Studio.

## Source pack formats
- Java Edition resource packs are ZIP archives identified by `pack.mcmeta` and contain textures under `assets/<namespace>/textures/`.
- Bedrock Edition resource packs use `manifest.json` and texture files under `textures/`. The two pack layouts are different and are processed as separate formats.
- Always keep the original resource pack as a backup. Activate the exported pack manually in the target Minecraft profile/world.

> **Historical release notes below:** old cache-cleaning workflows mentioned in earlier versions are not the current behavior. Since v9.2.3, KNOX's own package is excluded, global cache-clearing dialogs/APIs are removed, and only explicitly selected other-app caches are targeted.

# Previous release: IMZYY KNOX GAME TURBO v9.1.3 — FX Manual Opt-In & Graphic Pixel Block Engine

## Previous upgrade v9.1.3
- **FX startup fixed:** first upgrade resets legacy auto-enabled FX preferences once. Floating-service startup no longer creates FX views. FX restoration by watchdog now requires the saved explicit user opt-in; TAMPILKAN FX is the only normal activation path and HIDE FX clears the opt-in.
- **Graphic Pixel Block Engine:** adds adjustable block size, monochrome/galaxy/matrix/amber palette, intensity, block mosaic, grid outline, dither/checker, scanlines, and edge highlights. Settings update a live overlay without requiring Accessibility.
- **Important graphics boundary:** Graphic Pixel is a translucent display overlay and preview, not a framebuffer shader. It does not rewrite Minecraft or another game's texture assets/render pipeline. True in-game texture pixelation requires game/renderer-specific support.
- Existing Game Mode, GPU Monitor, Voice Studio, floating window, and Shizuku integrations are retained from v9.1.2.


## Upgrade v9.1.2
- **Aksesibilitas dicopot total.** Layanan IMZYY Cleaner, izin BIND_ACCESSIBILITY_SERVICE, dan fitur Magnifier (yang memang butuh aksesibilitas) dihapus. App tidak lagi muncul di Pengaturan > Aksesibilitas.
- **Clear cache / Force Stop per aplikasi lewat Shizuku** (`pm clear --cache-only`, `am force-stop`), jalan di latar belakang tanpa membuka halaman Info Aplikasi. Tombol PER APP membersihkan semua aplikasi bercache satu per satu dengan progres di LOG dan tombol BATAL. Tanpa Shizuku, tahan ikon sapu membuka Info Aplikasi untuk hapus manual; BERSIHKAN TUNTAS memakai dialog resmi Android (tekan Hapus sekali).
- **GPU monitor diperbaiki.** Pembacaan bertingkat: (1) beban GPU dari sysfs yang boleh dibaca aplikasi, (2) beban GPU lewat Shizuku (Adreno `gpu_busy_percentage` dan `gpubusy`, Exynos/Mali `gpu_busy`, `utilization`, devfreq `load`), (3) bila beban terkunci firmware, tampil clock GPU saat ini dibanding maksimum dengan label `GPU CLOCK` / `CLK`, (4) bila tidak ada sama sekali, tampil nama GPU (mis. ADRENO 830), bukan lagi tulisan IZIN. Tile GPU di HOME bisa diketuk untuk meminta izin Shizuku.
- **CPU sistem sungguhan** lewat satu proses shell (`/proc/stat`) bersama GPU, tiap 2,5 detik, lebih ringan daripada `dumpsys cpuinfo`. Tanpa Shizuku tetap tampil CPU milik app dengan label KNOX CPU.
- Teks nilai di monitor mengecil otomatis supaya tidak menimpa kolom sebelahnya.
- **Floating lebih tahan mati.**
  - Pembacaan sensor hanya jalan saat monitor tampil atau panel HOME terbuka, dan berhenti saat layar mati. Sebelumnya terus jalan di latar belakang.
  - Error di tugas terjadwal dicatat dan ditahan, tidak lagi mematikan seluruh proses; semua loop pemantau tetap menjadwalkan ulang dirinya.
  - **KUNCI ANTI-MATI** (SYSTEM): lewat Shizuku, KNOX masuk Doze allowlist, RUN_IN_BACKGROUND diizinkan, dan bucket standby diset aktif. Otomatis tiap 6 jam saat Shizuku aktif.
  - **KENAPA FLOATING MATI?** (SYSTEM): riwayat penyebab proses mati dari Android (crash, RAM habis, dibunuh sinyal, izin diubah, dll.) plus error terakhir, dengan tombol SALIN LAPORAN.

### Batasan jujur
Beban GPU dikunci Android 10+ untuk aplikasi biasa; tanpa Shizuku atau adb nilainya tidak bisa dibaca. Nama sensor berbeda tiap chip (Adreno/Exynos/Mali); bila node tidak ada di firmware tertentu, yang tampil adalah clock atau nama GPU.


## Upgrade v4.0
- Refined dark premium interface and typography.
- FPS precision slider in the main app and floating hub; target is resolved to a refresh mode supported by the display.
- Floating hub uses a bounded scrollable panel with improved spacing.
- Render profiles: System Default, Compatibility, Performance. These are saved preferences only; they do not force another game's internal renderer.
- Smart toggles: frame-rate preference, thermal guard preference, battery balance, touch response preference, and saved game profile.
- Permission prompts for overlay, write system settings, and notifications are not repeatedly launched. If the user declines, the app shows a reminder rather than reopening Settings on every action.

## Honest Android limitations
A normal third-party app cannot force another game's internal FPS cap, switch its Vulkan/OpenGL renderer, overclock CPU/GPU, change governors, or modify touch sampling. FPS slider chooses a display refresh mode supported by the device. Some requested values are rounded to the nearest supported mode.

The thermal, battery, touch, and frame toggles are preference/profile switches and explanatory controls; they do not claim privileged hardware changes. Live sensor values remain sourced from Android APIs.


## Upgrade v4.1
- Added selectable display profiles: System Auto, Compatibility (lowest supported display mode), Balanced (nearest supported to 60 Hz), and Performance (highest supported display mode).
- Added APPLY DISPLAY PROFILE actions in the main screen and floating hub. If needed, the app opens Android's per-app **Modify system settings** permission screen. The user must approve it manually.
- Floating bubble and panel now reflow after portrait/landscape changes: bubble snaps to the nearest side and stays within the visible screen; panel width, height, and position are recalculated.
- This changes supported display refresh settings only. A regular app cannot force another game's internal renderer, GPU/CPU overclock, or graphics API.

## Upgrade v4.2 — Graphics Experience + Animated UI
- Added saved graphics presets: Smart Auto, Ultra Clarity, Balanced, Performance, and Thermal Safe.
- Added clear in-app guidance for texture, shadow, effects, resolution, and thermal choices.
- Added graphic profile controls to both the main app and floating hub.
- Added staggered screen entrance animations, subtle turbo-button breathing animation, and animated button feedback.
- Version bumped to 4.2.

### Graphics capability note
Android apps without privileged/root access cannot directly rewrite another game's texture quality, shader settings, internal resolution, Vulkan/OpenGL renderer, or GPU clocks. These presets save a profile, offer practical in-game recommendations, and can select a supported display refresh rate. They do not pretend to modify a game's private graphics engine.


## Upgrade v4.3 — Functional controls
- Frame Rate Optimization applies the highest supported display refresh mode and resets to system auto when disabled.
- Battery Balance lowers screen brightness and applies a 60 Hz-or-nearest display mode; it restores saved brightness when disabled. Requires Android Modify system settings permission.
- Thermal Guard blocks the app's RAM/cache boost action when battery temperature is at least 40°C. It does not cool the chipset or control CPU/GPU clocks.
- Touch Response opens Android Display settings so users can enable Samsung Touch sensitivity when exposed; the app cannot change touch sampling rate.
- Smart Game Profile is a real game picker with saved-game launch action.
- Graphics presets apply a supported display refresh mode; texture, shadows, shaders, internal resolution and GPU clocks remain controlled by the game/Android firmware.
- Floating Hub uses the same functional profile actions.

### Test notes
Source-level changes only. Build and device testing are still required. Permission-dependent features must be granted by the user in Android Settings.


## Upgrade v4.4 — Compact Dashboard + Movable Floating Hub
- Main dashboard uses expandable cards: hero and live status remain visible, other menus start folded and expand on tap.
- Card headers show a chevron and animate on interaction, reducing the initial page length.
- Floating Hub is resized to a compact, screen-relative window with a wider usable layout.
- Floating Hub can be dragged by its header and is clamped to screen bounds; the floating bubble remains draggable and snaps to the nearest screen edge.
- This is a UI/interaction update; it does not add privileged GPU or game-renderer controls.


## Upgrade v4.5 — Galaxy Compact Navigation
- Portrait home now shows only Turbo and Live Status; FPS, Boost, Graphics, Tools and Device are separate navigation sections.
- Reduced hero control size and card padding to avoid an excessively long home screen.
- Premium serif display typography for brand headings, refined spacing and Galaxy navy/indigo/violet gradients.
- Floating Hub uses a Galaxy notification banner with a short entrance animation.
- RAM and cache actions report separate completion messages in the Floating Hub. RAM action requests Android to stop eligible background processes; cache action only clears this app's own cache, not every installed app's cache.
- Floating panel remains draggable from its header and the bubble can be moved around the screen.


## Upgrade v4.7 — Auto Game Session + Android-safe controls
- Added AUTO START SESSION in the main app and floating hub: applies the selected display profile, runs the permitted local boost actions, then launches the saved game.
- Thermal Guard can cancel automatic session start at 40°C battery temperature or above.
- App Manager now explains Android 14+ process restrictions and avoids reporting a false successful stop.
- Boost results explicitly distinguish IMZYY's own cache from other apps' cache.
- Android 14+ prevents ordinary third-party apps from killing other packages; Android also provides no public API for silently clearing all other apps' caches. Samsung Game Booster's privileged functions cannot be remotely controlled by an unrelated app through a supported public API.
- Source-level update only; build and real-device validation are still required.


## Upgrade v4.8 — Voice Studio + Adaptive Thermal Guard
- Added an in-app offline Voice Studio: records microphone audio with explicit runtime permission, then plays pitch/ring-modulated Female, Male, Robot and Child-style presets.
- Voice effects are playback/processed-audio effects inside IMZYY. Android does not expose a supported public API for replacing the microphone stream sent by arbitrary games, phone calls, or third-party apps, so this does not claim system-wide live voice replacement.
- Added Voice Studio and App Permissions shortcuts to the main Tools section and floating panel. Permission grants remain user-controlled in Android Settings; the app cannot silently grant every system permission.
- Thermal Guard now warns from 42°C and blocks boost / auto-start at 44°C using the Android battery-temperature reading. This is a conservative load guard, not an active cooler; it cannot force-cool the chipset or guarantee a particular temperature while maintaining maximum performance. Android thermal status may throttle the device independently.
- Cache cleanup remains automatic for IMZYY's own cache only. Android does not provide ordinary apps a public API to silently clear all other apps' cache. Background-process stop requests are best-effort and restricted on Android 14+.
- Version bumped to 4.8 (versionCode 10). Source-level update; build and Samsung-device validation are still required.


## v5.0 — Cache Control Center
- Added installed-app inventory with search and per-app Manage shortcut to Android App Info / Storage settings.
- Added shortcut to system Storage settings.
- The assistant can enumerate installed packages using QUERY_ALL_PACKAGES (distribution through Google Play may require policy approval).
- Important Android limitation: ordinary third-party apps cannot silently clear every other app's cache on modern Android. The user must confirm cleanup in each app's system settings; no cache deletion is falsely reported as completed.
- Build/device validation has not been performed in this environment.


## v5.0 Cache Scanner
- Floating Window now includes CACHE SCAN with per-app cache estimates, sorted largest first, and search-free inventory display.
- Uses Android StorageStatsManager and requires the user to enable Usage Access in Android special app access settings.
- CLEAR opens the selected app's Android storage-management screen. The user confirms the action there.
- Android does not expose a public third-party API for silently clearing another app's cache from an overlay. Direct mass clearing requires privileged/system access and is intentionally not faked.
- Cache sizes are estimates returned by Android and may be unavailable for some packages or work profiles.


## v5.1 — Android System Cache Reclaimer (no Shizuku)
- Added a system-level cache cleanup entry point using `StorageManager.ACTION_CLEAR_APP_CACHE` on Android 11+. Android displays its own confirmation UI; IMZYY does not silently delete other apps' private data. The documented action targets eligible external cache directories; internal/protected cache may remain.
- Added the special All files access permission flow (`MANAGE_EXTERNAL_STORAGE`). The user must explicitly enable it in Android Settings before requesting system cleanup. Some firmware may restrict or omit the system dialog. This special access may also be restricted by app-store distribution policies; this project is intended for direct testing/sideloading.
- Cache inventory still uses Usage Access + `StorageStatsManager`; per-app row action is now labelled MANAGE because Android does not expose a public per-package cache-delete API to ordinary apps.
- Floating Window includes SYSTEM CLEAR ALL CACHE, which opens Cache Control Center for the same permission and confirmation flow.
- This route is independent of Shizuku/root. It requests system-managed cleanup of app external cache; Android decides what is eligible and reports whether the action completed. It is not a guarantee that every byte shown in cache estimates will be removed.
- `ACTION_CLEAR_APP_CACHE` may affect battery life and cause apps to rebuild temporary files. Use it when storage cleanup is actually needed, not repeatedly as a performance booster.
- Source-level update only. Gradle build and Samsung A07 device validation have not been performed in this environment.


## v6.0 — Compact Floating Hub + IMZYY Cleaner
- Floating panel dikecilkan (maks 300dp x 56% layar) dan dibagi jadi menu terpisah berikon: HOME, FPS, STYLE, TOOLS, APPS, CACHE, INFO.
- Panel digeser lewat header (drag lancar, dibatasi tepi layar); bubble bisa digeser dan menempel ke sisi layar.
- Spinner diganti selector chip (Spinner tidak andal di dalam overlay).
- Tab APPS: aplikasi yang aktif ≤ 2 jam terakhir (Usage Access) dengan ukuran cache live (auto-refresh), tombol STOP dan CLEAR per aplikasi.
- Tab CACHE: semua aplikasi yang punya cache, urut terbesar, CLEAR per aplikasi atau CLEAR SEMUA (antrian).
- IMZYY Cleaner (AccessibilityService, harus diaktifkan manual): membuka Info Aplikasi lalu menekan "Clear cache" / "Force stop" seperti manual. Perlu divalidasi di perangkat; teks tombol bisa berbeda antar firmware/bahasa.
- Credit: Game Turbo by ImzyyKnox.


## Upgrade v7.0 - Floating hitam mewah + Clear cache satu tap
- **Clear cache sekali tap**: tombol `CLEAR CACHE SEMUA` di tab HOME dan CACHE memindai sendiri semua aplikasi yang punya cache (>= 20 KB) lalu IMZYY Cleaner membersihkannya satu per satu otomatis. Layar ditutup tirai hitam dengan progres dan tombol BATAL, jadi tidak perlu buka Info Aplikasi manual.
- **Posisi floating tidak balik lagi**: bubble dan panel saling mengikuti. Geser panel ke kanan/kiri lalu minimize, bubble muncul di posisi itu. Panel dibuka tepat di tempat bubble. Posisi disimpan (rasio layar) sehingga aman saat rotasi dan restart service. Auto-snap ke tepi dihapus.
- **Jendela mengambang antar aplikasi**: tab JENDELA punya tombol FLOAT per aplikasi (dan FLOAT GAME di TOOLS) yang membuka aplikasi di jendela bentuk bebas. Sekali saja aktifkan "jendela bentuk bebas" dan "paksa resizable" di Opsi Pengembang (tombol SETUP).
- **Manajemen RAM / anti relog**: tidak ada timer saat panel diminimize, auto-refresh daftar 20 detik, daftar dilepas saat `onTrimMemory`, service `stopWithTask=false` + restart cadangan saat task di-swipe, panel dibuka lagi otomatis jika service sempat di-restart sistem. Tombol ANTI KILL meminta pengecualian hemat baterai.
- **Tanpa emoji**: semua menu memakai ikon vektor buatan sendiri (`IconView`), logo hexagon + petir untuk bubble dan header.
- **Tema monokrom**: hitam, putih, abu-abu dengan aksen perak dan garis sheen tipis.

### Catatan jujur
Android tidak mengizinkan aplikasi biasa menghapus cache aplikasi lain secara diam-diam. Clear cache otomatis memakai layanan Aksesibilitas yang menekan tombol "Hapus cache" di Info Aplikasi, hanya jika pengguna mengaktifkannya sendiri. Jendela bentuk bebas bergantung pada dukungan firmware/Opsi Pengembang perangkat.


## v7.1
- Clear cache / Force stop dipercepat: tanpa tirai hitam, tiap aplikasi dibuka bersih (CLEAR_TASK) jadi tidak ada tekan BACK di antara aplikasi, polling 110 ms. Progres tampil sebagai LOG di tab CACHE dan JENDELA, plus tombol BATAL.
- Tab JENDELA: tambah/hapus aplikasi jendela mengambang sesukamu (TAMBAH), ukuran KECIL/SEDANG/BESAR, FLOAT per aplikasi atau BUKA SEMUA (bertumpuk rapi).
- Tab VOICE di floating window: REC, STOP, preset Female/Male/Robot/Child, pitch bebas. Izin mikrofon diminta sekali lewat dialog transparan, lalu rekaman jalan otomatis.
- Info: tap logo di header floating.


## v7.2
- **CLEAR CACHE SEMUA langsung di floating window**: satu tap, tanpa membuka aplikasi satu per satu. Memakai API resmi `StorageManager.allocateBytes` sehingga Android sendiri melepas cache semua aplikasi; hasil (sebelum, sesudah, ruang bebas) tampil di LOG. Hasil bisa lebih kecil dari pembersihan manual; `DEEP CLEAN` (tab CACHE) tetap ada untuk pembersihan per aplikasi lewat Cleaner.
- **Tab GPU**: info GPU asli (EGL: renderer, vendor, OpenGL ES, resolusi, Hz maks), preset AUTO/PERFORMA/SEIMBANG/HEMAT, tombol OPTIMASI GAME SEKARANG, skala animasi sistem (butuh `adb shell pm grant com.imzyyknox.gameturbo android.permission.WRITE_SECURE_SETTINGS` sekali), jalan pintas Game Launcher, Game Booster dan Opsi Pengembang. Tidak ada overclock GPU tanpa root.


## v8.0 - Android 17, Optimalkan Samsung, tema Game Launcher
- **Android 17 (API 37)**: `compileSdk`/`targetSdk` 37, AGP 9.1.1, Gradle 9.3.1 (JDK 17, Build Tools 36 diunduh otomatis). Panel dibuat hemat memori (batas memori aplikasi baru di Android 17).
- **OPTIMALKAN PONSEL**: memakai fitur bawaan Samsung. IMZYY Cleaner membuka Perawatan perangkat (`com.samsung.android.lool`), menekan "Optimalkan sekarang", menunggu selesai, lalu kembali. Hasil "Ponsel sudah dioptimalkan" tampil di panel mengambang dan di app. Butuh izin Aksesibilitas sekali. Layar Perawatan perangkat tampil sekilas karena yang menjalankannya fitur Samsung sendiri.
- **Tema Game Launcher / Gaming Hub**: latar hitam AMOLED, kartu membulat, aksen biru One UI, kartu Optimalkan besar, daftar game dengan ikon asli (tap = boost + buka game, tahan = hapus / jendela mengambang), pusat izin, switch Panel Game Booster, pilih frame rate.


## v8.1 - Semua langsung dari floating window
- **OPTIMALKAN PONSEL tidak lagi membuka Perawatan perangkat Samsung.** Dijalankan penuh di dalam IMZYY (`OptimizeEngine`): sistem melepas cache semua aplikasi (`StorageManager.allocateBytes`), permintaan hentikan proses latar (efektif di Android 13 ke bawah), lalu cache IMZYY dibersihkan. Progres tampil di status/LOG floating window, hasil (RAM, cache sebelum/sesudah) ditampilkan apa adanya. Hasilnya tidak sekuat Device Care karena aplikasi biasa tidak punya API istimewa milik Samsung.
- **TOUCH SENSITIVITY BOOST** (tombol TOUCH di HOME, switch di tab STYLE, switch di app utama, dan ikut TURBO BOOST): `TouchEngine` mencari sendiri key "Touch sensitivity" One UI di tabel Settings System/Secure/Global ponsel ini, menyalakannya, dan memulihkan nilai asli saat dimatikan. Opsional "sentuh & tahan" lebih cepat (NORMAL 400 ms, CEPAT 250 ms, MAX 150 ms). Tombol CEK KEY menampilkan key yang ditemukan. Bila firmware tidak punya key itu, floating window mengatakannya terus terang.
- **Aktivasi langsung tanpa layar Setelan** bila izin adb sekali sudah diberikan (`adb shell pm grant com.imzyyknox.gameturbo android.permission.WRITE_SECURE_SETTINGS`, tombol SALIN PERINTAH ADB): IMZYY Cleaner diaktifkan sendiri, SETUP jendela bentuk bebas menulis langsung, sentuh-tahan dan animasi sistem bisa diubah.
- Tab TOOLS punya bagian IZIN yang menunjukkan status tiap izin.
- Yang tetap lewat layar sistem sekali saja: izin "Ubah setelan sistem", Usage Access, dan dialog tanpa batasan baterai. Clear cache / Force stop per aplikasi tetap memakai IMZYY Cleaner dan membuka Info Aplikasi Android (bukan aplikasi Samsung).
- Source-level update. Build Gradle dan uji di ponsel Samsung belum dilakukan di lingkungan ini; sumber Java sudah dikompilasi terhadap android.jar API 34 tanpa error.



## Upgrade v8.2
- **Clear cache langsung di floating window, tanpa membuka aplikasi.** Tap ikon sapu / tombol CLEAR CACHE SEKARANG di tab CACHE: sistem melepas cache aplikasi lain lewat API resmi (StorageManager.allocateBytes). Tidak ada dialog dan tidak ada halaman Info Aplikasi. Hasil per aplikasi (sebelum menjadi sesudah) tampil di status dan log.
- **BERSIHKAN TUNTAS (SISTEM)**: memicu dialog resmi Android "bersihkan cache semua aplikasi" dan IMZYY Cleaner menekan konfirmasinya otomatis. Satu dialog untuk semua aplikasi. Butuh Android 11+ dan izin Akses semua file (sekali). Cleaner hanya menekan tombol di jendela aplikasi sistem yang memuat kata cache, tidak pernah di jendela game.
- Cara lama (Info Aplikasi satu per satu) tetap ada: tombol PER APP, atau tahan lama ikon sapu pada satu aplikasi.
- **Tab NET: optimasi network game.** Uji ping/jitter/packet loss (koneksi TCP asli) + info Wi-Fi (pita, dBm, Mbps); Wi-Fi low-latency lock; DNS pribadi tercepat (Cloudflare / Google / Quad9, butuh izin adb WRITE_SECURE_SETTINGS sekali, bisa dipulihkan). OPTIMASI GAME SEKARANG dan AUTO START ikut menjalankan optimasi network.
- **Izin sesuai fitur.** Tidak ada wizard massal atau prompt saat aplikasi baru dibuka. Overlay, Usage Access, dan Shizuku tersedia di pusat izin; mikrofon, DND, ubah setelan layar, ADB, dan akses cache sistem hanya diminta ketika fitur terkait dipilih.
- **Voice changer LIVE.** Mikrofon -> efek real-time -> keluaran (earphone/Bluetooth/speaker), jeda sekitar 30 ms. Efek: Normal, Female, Male, Child, Robot, Monster, Alien, Echo + pitch bebas + volume. Pitch shifter delay-line (durasi tetap), diuji: 220 Hz menjadi 331 Hz pada 1.5x. Rekam & putar ulang juga memakai mesin yang sama.

### Batas jujur v8.2
- Android tidak mengizinkan aplikasi biasa mengganti input mikrofon aplikasi lain atau audio panggilan telepon. LIVE mengubah suaramu dan memutarnya; agar terdengar di game/telepon harus lewat speaker dekat mic (suara asli ikut terdengar) atau perangkat audio eksternal. Penggantian mic sistem penuh butuh root.
- Android menahan sebagian cache yang masih dalam kuota aplikasi pada cara tanpa dialog; BERSIHKAN TUNTAS lebih tuntas.
- Kode v8.2 belum dikompilasi di lingkungan pembuatnya (tidak ada Android SDK). Build lewat GitHub Actions / Android Studio; kalau ada error, kirim log-nya.


## Upgrade v8.3 — Redmi-inspired Performance Hub + Shizuku

- **Shizuku integration:** menambahkan Shizuku API + provider, indikator status Binder, alur permintaan izin, pemeriksaan UID (ADB/shell atau root), grant `WRITE_SECURE_SETTINGS` untuk aplikasi ini, serta kontrol Android Game Mode (`performance`, `battery`, `standard`) untuk game yang dipilih. Perintah memakai nama paket tervalidasi dan dibatasi pada mode yang didukung aplikasi.
- **Tetap berguna tanpa Shizuku:** floating hub, statistik lokal, pengaturan refresh rate yang diizinkan, panel, voice studio lokal, dan profil grafis tidak bergantung pada Binder Shizuku. Bila Shizuku berhenti/restart, aplikasi menampilkan ulang status koneksi; fitur privileged menunggu Shizuku aktif kembali.
- **Auto Recovery setelah reboot:** receiver `BOOT_COMPLETED` dan `MY_PACKAGE_REPLACED` memulihkan bubble bila `Pulihkan panel setelah reboot` aktif dan izin overlay masih diberikan. Service berjalan dengan foreground notification dan `START_STICKY`. Tombol X panel sekarang hanya meminimalkan ke bubble; STOP di notifikasi menghentikan service secara sengaja.
- **Floating window:** bubble beraksen merah gelap, garis tepi merah lembut, elevasi, animasi panel fade/scale/slide, watchdog untuk memulihkan bubble/panel jika view terlepas dari WindowManager, dan posisi tetap disimpan.
- **Visual identity:** antarmuka hitam AMOLED dengan aksen merah dan kartu membulat terinspirasi bahasa desain gaming Android, tetapi layout/ikon/komponen tetap milik IMZYY.
- **Minecraft Visual Lab:** profil VIBRANT, CINEMA, REALISTIC, dan FPS memberi rekomendasi setting. Ini bukan shader injector: texture pack/shader dan renderer harus tetap didukung serta diaktifkan di dalam versi Minecraft yang digunakan.

### Catatan kompatibilitas dan batasan v8.3
- Pada perangkat non-root, Shizuku yang dijalankan melalui Wireless Debugging/ADB memang harus dinyalakan lagi setelah reboot. Ini perilaku Shizuku, bukan bug Game Turbo. Sui hanya berlaku untuk perangkat yang memang sudah memiliki lingkungan root yang kompatibel.
- Android membatasi service mikrofon dari proses boot. Karena itu pemulihan otomatis hanya menyalakan panel tanpa merekam suara; Voice LIVE/REC baru dimulai setelah pengguna mengaktifkannya sendiri.
- Samsung/Android dapat membatasi auto-start atau mematikan proses melalui kebijakan baterai. Auto Recovery bukan jaminan melawan Force stop, pencabutan izin overlay, atau pembatasan OEM; atur Game Turbo ke unrestricted battery/background activity bila firmware menyediakan opsinya.
- Voice Studio mengubah dan memutar audio dari mikrofon di dalam aplikasi. Aplikasi Android biasa tidak dapat mengganti sumber mikrofon yang diterima sembarang game/voice-chat lain. Shizuku tidak menghapus pembatasan rute audio tersebut.
- `cmd game mode` tersedia hanya bila GameManager dan mode game didukung firmware. ADB/shell tidak setara root; sebagian perubahan sistem tetap tidak diizinkan.
- Build APK **belum dapat diverifikasi di lingkungan ini** karena Gradle wrapper perlu mengunduh Gradle dan koneksi jaringan ke `services.gradle.org` tidak tersedia. Jalankan GitHub Actions atau build lokal yang memiliki Android SDK untuk validasi final.


## Upgrade v8.4 — Auto Detect, Game Profiles, Graphic Pixel

- **Automatic game / launcher detection:** scans installed launchable packages and matches the official Minecraft Bedrock package (`com.mojang.minecraftpe`), MojoLauncher / MJLauncher (`git.artdeell.mjlaunch`), Zalith Launcher (`com.movtery.zalithlauncher`), Zalith Launcher 2 (`com.movtery.zalithlauncher.v2`), and other launchable apps with Minecraft / Zalith / Mojo / Pojav labels. Repacked or unofficial builds are label-based matches, not guaranteed package matches.
- **Detected-app profiles:** every detected entry opens its own profile with 10 actions: Android Game Mode via Shizuku, display refresh rate, touch response, Wi-Fi low-latency lock, Thermal Guard, Keep Screen Awake, DND, system cache reclaim, RAM boost, and Floating Game Hub. Force Stop is a separate confirmation action and requires Shizuku permission.
- **Foreground auto detection:** while the floating service is running and Usage Access is granted, it watches Android usage events. When a recognised Minecraft / launcher package moves to foreground, it stores the selected package and shows the bottom intro banner `IMZYY BOOSTER KNOX DIAKTIFKAN`.
- **Graphic Pixel by Imzyy:** replaces the old Minecraft Shader / Visual Lab menu. It includes a normal-vs-pixel-block comparison and an optional non-touchable pixel-grid overlay that can appear above other apps when overlay permission is enabled. It is a display decoration, not a framebuffer effect, shader injector, or texture replacement; protected / secure game surfaces may hide overlays.
- **Neon Spark arcade overlay:** replaces the requested physical-whip simulation with a non-weapon decorative particle effect: four abstract skins, draggable FX bubble, hide / restore at its saved position, short tone effects, and the score words AMAZING / PERFECT / WOW / NICE.
- **Existing cache action:** one tap calls Android's supported cache-reclaim request. Android decides which eligible caches can be reclaimed; this does not silently clear every app's private cache or game data.
- **Existing voice studio:** continues to process microphone audio locally and play it through the phone's audio output. Android does not provide ordinary apps with a permission to replace the microphone stream delivered to arbitrary third-party games, so an external permission dialog cannot make universal in-game mic injection possible. This version does not claim that voice chat in another app receives the processed voice.
- **Reboot / Shizuku:** the ordinary overlay and local features can recover separately from Shizuku. Wireless-Debugging Shizuku itself still needs to be started again after reboot; privileged Game Mode / force-stop actions are unavailable until Shizuku is back and permission is granted. Android/OEM battery policy can still restrict auto-start.
- **Build status:** source and workflow updated. APK build and physical-device testing have not been completed in this environment. The local build environment did not have the Android SDK and Gradle distribution download was unavailable; GitHub Actions is the intended build route.

### Permissions needed for v8.4

1. Display over other apps — floating hub, Graphic Pixel, Neon Spark, and activation banner.
2. Usage Access — foreground game detection and the activation banner.
3. Shizuku — Android Game Mode and force-stop actions.
4. Modify system settings — supported display refresh / touch settings where the firmware exposes them.
5. Notification access / DND special access — only when using DND.
6. Microphone — only for the local Voice Studio.

### Package recognition notes

- Official Minecraft Bedrock package ID is corroborated by the Google Play listing and Mojang help documentation.
- MojoLauncher also appears as MJLauncher on devices; its official FAQ lists `git.artdeell.mjlaunch`.
- Zalith Launcher 2 is a separate Android Minecraft: Java Edition launcher project; the source checks its release package ID.
- Label-based recognition for unofficial / repacked Minecraft APKs depends on Android package visibility and the visible app label. If a repack uses an unrelated label, add it manually through the Game picker.


## Upgrade v8.7 — Galaxy Home and Floating Stability

- Fixed the primary white action button so its label and icon use readable dark contrast.
- Changed the main dashboard to a full-screen rotating galaxy background with the **IMZYY KNOX / GALAXY BOOSTED** identity. The floating HOME tab uses the same galaxy as a full-page backdrop.
- Rebuilt the left navigation as a structured, scrollable vertical rail with larger icons, legible labels, fixed-height rows, and a clear selected state.
- Changed the main optimize card to the black / charcoal / white palette and removed its redundant explanatory line.
- Added best-effort foreground-service recovery after OEM task cleanup. The service persists its enabled state, uses START_STICKY, and can be restored by an internal AlarmManager receiver. User STOP and revoked overlay permission prevent recovery. Boot recovery additionally respects the auto-start setting.
- Kept the existing four Energy Lash skins and their bundled SoundPool effects.
- App version: **8.7** (versionCode 25).

**Android limitation:** no ordinary app can guarantee an overlay survives Force Stop, revoked permissions, aggressive OEM battery management, or every OS-level termination. For best stability on Samsung, set IMZYY KNOX battery use to **Unrestricted**, allow background activity, keep the foreground-service notification enabled, and remove the app from Sleeping / Deep sleeping apps.


## v8.7 Game Modes
- KNOX Local Game Modes: Performance, Low Latency, Balanced, Battery Saver, Touch Precision, Cool Session. These do not require Shizuku.
- Android GameManager modes remain optional and are attempted only when Shizuku is running and permission is granted. If a package does not support the requested Android mode, KNOX applies the local fallback instead.
- GameManager custom render overrides allow downscale and FPS values when supported by the installed Android firmware.
- Built-in Android magnifier can be controlled through the IMZYY Cleaner accessibility service. Window magnifier is selected only if supported by the device; otherwise fullscreen magnification is used.
- Any app manually added to the Game list is now included in foreground game detection and its saved profile is auto-applied.


## v8.8 — Game Mode & Magnifier Fix

- KNOX-local per-game presets now work without Shizuku: Performance, Low Latency, Balanced, Battery, Touch Precision, and Cool Session.
- The Android GameManager mode is explicitly optional; unsupported game packages no longer block local presets. AOSP only applies declared game modes when the package supports them.
- Corrected current GameManager custom intervention syntax to `cmd game set --downscale <ratio> --fps <value> <package>` and only saves an override after the system command succeeds.
- Per-game profile pages now show six KNOX local presets.
- Added a stable-service window before clearing recovery failure counters; failed starts now use bounded retries instead of resetting the counter immediately.
- Accessibility magnifier controls remain available through the enabled IMZYY Cleaner service, using window mode only when the platform supports it and fullscreen magnification otherwise.

Build note: Android SDK/Gradle build must still be run in GitHub Actions; source checks do not substitute for a successful APK build or device testing.


## v9.0 — Galaxy Energy Ribbon PNG & Magnifier Hide Fix

- Added a locally bundled transparent PNG cosmic-energy ribbon asset (`knox_energy_whip.png`). The asset is a decorative fantasy effect, not a physical-use simulation.
- FX skin selection now opens a visible floating PNG layer. Quick swipe / tap animates the ribbon and plays one of four bundled local SoundPool swoosh samples; press-and-hold then drag moves the effect window, with position persisted across service restarts.
- Separate controls hide only the PNG whip or hide all FX; the FX watchdog restores a previously enabled whip at its saved position.
- The main floating launcher now uses the small galaxy PNG logo, slowly rotating in place.
- Zoom controls now create a persistent on-screen HIDE ZOOM control after magnification activates. Magnifier reset now tries the platform reset first, then explicitly returns scale to 1x if the OEM reports reset failure.
- Version: **9.0** (versionCode 28).

Build and real-device testing must still be run through GitHub Actions on the target Galaxy device. Android can restrict accessibility magnification and overlays based on its own system settings.

## v9.0 update

- OS version is read at runtime from Android `Build.VERSION.RELEASE` and `SDK_INT`; no fixed Android 14+ message is used.
- RAM cleanup no longer requests that other user apps be killed. It reports live available RAM and clears only KNOX-owned cache. With Shizuku, PackageManager `pm trim-caches 512M internal` is called only when free internal storage is below 512 MB; otherwise it is skipped.
- Selected-app cache clearing uses `pm clear --cache-only PACKAGE` through Shizuku, preserving package data. Without Shizuku, the app uses the IMZYY Cleaner accessibility workflow or opens the app's system settings page.
- Added optional selected-game Doze allowlisting through Shizuku (`cmd deviceidle whitelist +/-package`). Without Shizuku, the app opens the selected game's app-info page so the user can choose its battery policy manually. This does not guarantee protection from OEM task killers or force-stop.
- Battery Balance always stores and applies its local profile. Refresh-rate limiting is an optional extra when Modify System Settings permission and the device's display modes permit it. Screen brightness is not forcibly changed.
- Galaxy FX keeps the PNG art but animates it as a short, non-contact decorative energy-ribbon wave; it is not a physical whip simulation.


## v9.1.1 — Live Galaxy Monitor & Gesture Ribbon

- Energy Ribbon is visible automatically when FX is enabled, has continuous idle motion, and responds during swipe movement without requiring a separate click. A long hold (650 ms) plus drag moves its floating position; swipe plays a short non-contact light effect and selected sound.
- Explicitly reopening the FX bubble after HIDE ALL now restores the ribbon; HIDE WHIP remains respected until the user explicitly restores all FX.
- Home CPU and GPU cards now include small live trend lines. The live monitor can show game FPS (only when Android exposes readable HWUI frame stats through Shizuku), display refresh Hz, CPU utilization, GPU utilization (only when driver sysfs permits reads), battery percentage, SoC thermal-zone temperature when exposed, battery temperature, and thermal severity. Unavailable values stay N/A.
- Monitoring worker uses a bounded sampling cadence, resets FPS when the foreground package changes, skips expensive frame-stat queries during memory pressure, and always releases the busy state after read failures.
- Memory pressure handling releases transient FX burst overlays, clears app-list snapshots, reduces monitor sampling and energy-animation rate. It does not kill other apps, clear game data, or promise to prevent the operating system from terminating a game.
- Service restart remains best-effort: START_STICKY, foreground notification, bounded retry alarm, task-removed recovery, boot receiver, and a rolling watchdog. Android/OEM battery rules, Force Stop, revoked permissions, and background-start restrictions can still prevent restart.
- Version: **9.1.1** (versionCode 29).

Build and device testing are still required. Game FPS can be unavailable for Vulkan/native renderers; GPU utilization and SoC temperature depend on readable vendor sysfs thermal/driver nodes.


## v9.1.1 monitor/setup fixes

- Live CPU monitor falls back to shell aggregate CPU via Shizuku, then clearly-labelled KNOX process CPU if aggregate access is unavailable.
- GPU monitoring checks Mali/Adreno utilization sysfs nodes through app UID and Shizuku shell UID; inaccessible GPU counters are labelled with the reason instead of a fake percentage.
- Game FPS sampling uses HWUI frame stats and falls back to per-layer SurfaceFlinger latency for native SurfaceView renderers.
- Home monitor reports game-selection/permission/renderer state instead of the generic N/A label.
- Monitor Setup is rendered inside the floating panel rather than showing an AlertDialog from a Service context.


## v9.1.6 Automatic ANGLE Game Integration

KNOX silently auto-detects Android game-category packages and configures the documented per-package ANGLE driver selection when Shizuku shell permission is available. It also applies the requested ANGLE Vulkan texture feature overrides. See `ANGLE_AUTO_GAME_INTEGRATION.md` for limitations and recovery notes. Native Vulkan applications do not pass through ANGLE.
