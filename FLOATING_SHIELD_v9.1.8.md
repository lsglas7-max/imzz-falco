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
- Izin baru: `USE_EXACT_ALARM`, `SCHEDULE_EXACT_ALARM` (Android 12 ke bawah dari 13).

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

