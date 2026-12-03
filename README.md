# VULKANX AGEN 1.6.0 — IMZYY PROJECTED

**Asisten AI dibuat oleh Imzyy.**

VULKANX AGEN adalah workspace AI yang mengutamakan rekayasa software: Coding Workspace, AI chat, inspeksi source ZIP, Web Research berbasis keyword/URL, serta Media Lab untuk merender MP4 lokal dengan FFmpeg, mengekspor project Remotion, dan membuat paket aset sticker WhatsApp WebP. Antarmuka memakai sistem visual monokrom graphite/hitam/putih.

## Perubahan 1.7.0

- Render video di browser (jalan di Vercel), Code Cinema (video ngoding ala TikTok dari tombol logo di editor kode), ekspor .wastickers dan share sticker ke WhatsApp. Detail di CHANGELOG-1.7.0.md.

## Perubahan 1.6.0

- Memperbaiki keyword search route: parser DuckDuckGo/Bing kini memakai daftar host internal yang benar. Bug sebelumnya membuat hasil valid dibuang secara diam-diam karena konstanta host tidak berada pada modul parser.
- Web Research mendukung pencarian kata kunci lewat HTML DuckDuckGo lalu Bing tanpa search API key, dan tetap menyediakan fallback URL mesin pencari ketika scraping dibatasi.
- Reader URL tetap membaca judul, deskripsi, isi artikel, tanggal publikasi dari metadata, serta tanggal registrasi domain melalui RDAP bila tersedia.
- Memperbaiki deteksi kemampuan FFmpeg: output `-filters` tidak lagi terpotong sebelum pemeriksaan `drawtext` dan `xfade`. Endpoint render diuji melalui request multipart sampai menghasilkan MP4 H.264 1280×720 24 FPS, termasuk soundtrack MP3 yang menjadi audio AAC.
- Mempertahankan Quick Template agar storyboard 4–7 scene dapat dibuat tanpa memanggil AI chat; source Remotion ZIP dan render MP4 merupakan aksi berbeda.
- Memperkuat alur sticker: source gambar dapat diunggah atau diambil dari image gateway, dikonversi ke WebP 512×512, dibuat loop animasi pendek, ditambahkan ke pack builder, lalu diekspor bersama `contents.json` dan tray icon.
- Menambahkan `npm run test:features` untuk memeriksa route, parser pencarian, validasi pack sticker, fitur UI, serta dukungan filter FFmpeg pada perangkat.
- Endpoint AI chat `app/api/ai/route.ts` tidak diubah pada rilis perbaikan fitur ini.

## Perubahan 1.5.1

- Memperbaiki scroll halaman mobile non-chat dengan mengembalikan alur scroll dokumen native. Media Lab, Sticker Studio, Web Research, dan halaman panjang lain dapat digeser sampai konten paling bawah; AI chat tetap memakai area scroll khusus.
- Menambahkan analisis beat otomatis di browser saat track audio dipilih atau di-drop. Analisis memeriksa waveform PCM, mengestimasi BPM menggunakan autocorrelation, dan membentuk beat grid untuk bagian awal video.
- Beat grid diteruskan ke storyboard dan renderer FFmpeg. Durasi scene dicocokkan ke panjang bar musik jika memungkinkan, dan titik crossfade diselaraskan ke beat terdekat.
- Status analisis melaporkan BPM dan tingkat keyakinan; audio yang tidak punya pola tempo jelas tidak diberi BPM palsu.

## Perubahan 1.5.0

- Mengganti susunan AI chat mobile menjadi grid viewport yang terikat ke layar. Riwayat pesan scroll sendiri, composer tetap di atas navigasi, dan tidak ada spacer kosong setinggi layar.
- Menghapus label engine ganda di atas chat. Pilihan engine tampil langsung di samping tombol lampiran pada composer.
- Memisahkan pembuatan storyboard, render MP4 FFmpeg, dan ekspor ZIP source Remotion menjadi tiga aksi yang berbeda.
- Menghasilkan preview MP4 di Media Lab dan menyediakan tautan unduh manual yang kompatibel dengan alur download Android/Samsung Internet. URL Blob tidak dicabut terlalu cepat.
- Memperbarui intro: teks IMZYY PROJECTED masuk dari kiri, berhenti di tengah, lalu muncul efek retakan dan suara impact sintetis jika izin audio browser tersedia.
- Menampilkan versi 1.5.0 pada header supaya source lama mudah dibedakan.

## Perubahan 1.4.1

- Memperbaiki tinggi viewport AI Workspace dengan layout flex yang terikat ke area layar sebenarnya, tanpa angka tinggi ganda yang membuat ruang kosong di atas navigasi bawah.
- Memastikan pesan menjadi satu-satunya area scroll; composer, pemilih engine, dan navigasi bawah memiliki baris sendiri dan tidak saling menimpa.
- Memperhalus composer mobile: tombol lampiran dan pemilih engine berada dalam satu baris, tombol kirim tetap terlihat, dan lebar chat menggunakan seluruh ruang yang tersedia.
- Memperbaiki ekspresi geometri FFmpeg agar memakai dimensi input (`iw`/`ih`) pada drawbox. Jalur render sudah diuji menghasilkan MP4 H.264 1280×720 24 FPS, dengan dan tanpa audio AAC.

## Perubahan 1.4.0

- Memperbaiki AI Workspace mobile: composer tetap pada dasar panel chat, pesan memakai area scroll tersendiri, safe-area dan bottom navigation dihitung dari tinggi viewport dinamis.
- Memindahkan pemilih engine langsung ke samping tombol lampiran pada composer agar area percakapan lebih luas.
- Menambahkan endpoint render MP4 lokal berbasis FFmpeg: scene storyboard digabung dengan crossfade, kinetic title, soundtrack opsional, encoding H.264/AAC 720p 24 FPS.
- Renderer lokal dibatasi untuk proses Node.js lokal; endpoint menolak render dari Vercel Serverless karena kebutuhan proses FFmpeg dan durasi render.
- ZIP Remotion menyertakan CLI, browser ensure command, dan perintah render H.264 yang dapat dijalankan di desktop/Linux.

## Perubahan 1.3.0

- Menyusun ulang engine picker dan pengaturan workspace menjadi panel pilihan model yang lebih lega, termasuk preferensi sound effect.
- Memperluas AI Workspace agar chat menggunakan area utama yang lebar. Respons assistant tampil bertahap seperti pengetikan; output pendek diketik karakter demi karakter dan output panjang memakai batch agar tidak terlalu lambat.
- Menambah sound feedback ringan untuk klik menu, tombol, dan kontrol. Bisa dimatikan pada pengaturan workspace.
- Menghapus endpoint pencarian web otomatis. Web Research sekarang bekerja dengan URL yang ditemukan pengguna secara manual: tempel URL publik, baca metadata dan teks halaman, salin link/seluruh hasil, atau kirim isi sumber ke AI.
- Web Research mencoba mengambil tanggal publikasi dari metadata halaman. Tanggal registrasi domain berasal dari RDAP dan bukan tanggal pertama website dibuat atau dipublikasikan. Jika tanggal tidak tersedia, hasil menampilkan “Tidak tersedia”.
- Menambah Media Lab: AI menyusun storyboard dan mengekspor source project Remotion sebagai ZIP, termasuk audio yang diunggah sebagai track terpisah di komposisi.
- Menambah Sticker Studio: buat gambar melalui image gateway atau unggah gambar sendiri, lalu konversi menjadi WebP statis atau animasi singkat 512×512. File audio dibagikan secara terpisah karena WebP sticker tidak mempunyai track audio.
- Menguatkan instruksi AI untuk tugas software engineering: source lengkap per file, path yang eksplisit, dependency, validasi, error handling, dan laporan pengujian yang jujur.
- Mempertahankan Coding Workspace sebagai halaman pertama, ekspor source per file/ZIP, Deep Project Scan, memory lokal, dan admin console.

## Persyaratan

- Node.js 20.9 atau lebih baru.
- npm.
- Koneksi internet untuk memasang dependency dan menggunakan AI/image gateway.

## Instalasi lokal

```bash
unzip -o VULKANX-AGEN-IMZYY-PROJECTED-v1.6.0.zip -d ~/
cd ~/VULKANX-AGEN
npm install
cp .env.example .env.local
npm run admin:hash
npm run dev
```

`npm run admin:hash` meminta password secara interaktif dan mencetak bcrypt hash. Masukkan hash itu ke `ADMIN_PASSWORD_HASH` di `.env.local`. Atur `SESSION_SECRET` acak minimal 32 karakter. Jangan unggah `.env.local` ke GitHub.

Buka `http://localhost:3000`.

### Termux / Android ARM64

Script `dev` dan `build` memakai Webpack agar tidak membutuhkan native Turbopack binding Android. Script `postinstall` menyalin PDF.js worker ke `public/pdf.worker.mjs`.

```bash
termux-setup-storage
pkg update -y && pkg upgrade -y
pkg install nodejs-lts unzip ffmpeg fontconfig freetype ttf-dejavu -y
cd ~/storage/downloads
unzip -o VULKANX-AGEN-IMZYY-PROJECTED-v1.6.0.zip -d ~/
cd ~/VULKANX-AGEN
npm install
cp .env.example .env.local
npm run admin:hash
npm run dev
```

Jika folder hasil ekstrak tidak berada langsung di `~/VULKANX-AGEN`, cek dengan `ls ~` dan masuk ke nama folder yang benar. Jalankan perintah dari direktori project.

## Upgrade existing Termux installation

Untuk memastikan server lama tidak terus menyajikan source lama, hentikan `npm run dev` dengan `CTRL+C` terlebih dahulu. Perintah ini mengganti folder project sepenuhnya sambil mempertahankan `.env.local`:

```bash
cd ~
if [ -f "$HOME/VULKANX-AGEN/.env.local" ]; then cp "$HOME/VULKANX-AGEN/.env.local" "$HOME/.vulkanx-agen-env-backup"; fi
rm -rf "$HOME/VULKANX-AGEN"
unzip -o "$HOME/storage/downloads/VULKANX-AGEN-IMZYY-PROJECTED-v1.6.0.zip" -d "$HOME"
if [ -f "$HOME/.vulkanx-agen-env-backup" ]; then cp "$HOME/.vulkanx-agen-env-backup" "$HOME/VULKANX-AGEN/.env.local"; rm "$HOME/.vulkanx-agen-env-backup"; else cp "$HOME/VULKANX-AGEN/.env.example" "$HOME/VULKANX-AGEN/.env.local"; fi
cd "$HOME/VULKANX-AGEN"
rm -rf .next
pkg install ffmpeg fontconfig freetype ttf-dejavu -y
npm install
npm run dev
```

Sesudah reload, pastikan header menampilkan `v1.6.0`. Jika masih menampilkan versi lama, server yang dibuka berasal dari folder/proses lain.

## Environment variables

Minimal konfigurasi untuk deployment:

```env
ADMIN_USERNAME=ImzyyOwnerX
ADMIN_PASSWORD_HASH=PASTE_BCRYPT_HASH
SESSION_SECRET=PASTE_RANDOM_SECRET_MIN_32_CHARS
KYIO_BASE_URL=https://api.kyio.web.id
```

`BLOB_READ_WRITE_TOKEN` opsional untuk snapshot admin bersama. Memory dan riwayat chat tetap tersimpan di IndexedDB browser bila tidak ada penyimpanan server tambahan.

## Web Research: keyword search + in-app reader

Masukkan kata kunci untuk mencari hasil melalui HTML DuckDuckGo, dengan Bing sebagai fallback. Fitur ini tidak memerlukan search API key. Jika kedua mesin membatasi scraping atau mengubah struktur HTML, workspace menampilkan link pencarian cadangan; tempel URL publik secara langsung untuk tetap membaca halaman. Pilih **Read in VULKANX** untuk membuka judul, snippet, konten, tanggal publikasi, dan metadata tanpa meninggalkan halaman workspace. Hasil artikel dapat disalin beserta link.

Reader mengambil HTML publik hingga 1,2 MB. Situs yang mengharuskan login, merender isi hanya melalui JavaScript, memblokir bot, atau tidak memberikan HTML yang dapat dibaca mungkin gagal. Tanggal publikasi berasal dari metadata halaman. Tanggal domain dari RDAP menunjukkan tanggal registrasi domain, bukan tanggal website pertama kali tampil. Keduanya tidak ditebak. Akses ke host lokal dan IP privat diblokir.

## Media Lab

### Render MP4 lokal dengan FFmpeg

Media Lab menyusun storyboard melalui AI, lalu tombol **Render MP4** mengirim scene dan audio opsional ke endpoint Node.js lokal. Endpoint memanggil executable `ffmpeg` dari PATH, membuat background sesuai warna tiap scene, kinetic title, crossfade antar-scene, dan soundtrack opsional. Output: MP4 1280×720, 24 FPS, H.264 bila encoder `libx264` tersedia (fallback MPEG-4), AAC audio bila audio track dipakai. Maksimum 7 scene, durasi total 35 detik, audio 24 MB.

Di Termux, pasang FFmpeg sebelum memulai server:

```bash
pkg install ffmpeg -y
ffmpeg -version
cd ~/VULKANX-AGEN
npm run dev
```

Render menggunakan CPU perangkat dan dapat memerlukan waktu. Mulai dengan storyboard pendek; render tidak berjalan di Vercel Serverless. `FFMPEG_PATH` dapat diatur jika executable tidak berada di PATH.

### Remotion source project

VULKANX juga mengekspor source project Remotion yang dapat diedit. ZIP memuat React composition, storyboard, audio track bila diunggah, serta CLI dan perintah render H.264 yang versinya dipatok pada `4.0.548`.

```bash
npm install
npm run browser:ensure
npm run preview
npm run render
```

Jalankan Remotion pada desktop/Linux yang didukung dan memenuhi dependensi browser. Untuk Android/Termux, gunakan jalur FFmpeg lokal di Media Lab; jangan menganggap Chrome Headless Shell Remotion didukung pada Android. Remotion menggunakan `renderMedia()` untuk rendering server-side dan membutuhkan browser rendering yang kompatibel; FFmpeg merupakan bagian dari renderer Remotion v4. Lihat dokumentasi resmi [Remotion renderer](https://www.remotion.dev/docs/renderer) dan [renderMedia](https://www.remotion.dev/docs/renderer/render-media).

Audio yang diunggah ditempatkan pada timeline. Browser membaca waveform PCM melalui Web Audio untuk memperkirakan BPM dan beat grid secara lokal. Analisis ini adalah estimasi sinyal, bukan klaim pemahaman musik oleh model. Jika ketukan tidak stabil, aplikasi tidak menampilkan BPM dan tetap merender soundtrack tanpa sinkronisasi beat.

### WhatsApp Sticker

Sticker Studio mengubah gambar upload atau hasil image gateway menjadi WebP 512×512. Mode animasi menyusun loop pendek dari source image dan memvalidasi file animasi yang dihasilkan. Beberapa sticker dapat dikumpulkan menjadi pack ZIP berisi folder `1`, sticker WebP, `tray.png`, dan `contents.json`. Semua sticker dalam satu pack harus statis atau semuanya animasi; batas umum paket WhatsApp adalah 3–30 file, 512×512, hingga 100 KB untuk statis dan 500 KB untuk animasi dengan durasi animasi maksimum 10 detik.

ZIP yang diekspor adalah aset/metadata paket. Browser tidak dapat mendaftarkannya langsung ke WhatsApp; gunakan aplikasi Android sticker-pack yang kompatibel untuk mengimpor pack melalui mekanisme Android/ContentProvider. File audio dibagikan terpisah karena WebP tidak membawa track suara. Transparansi latar mengikuti source image; konversi tidak otomatis menghapus background foto. Pembuatan gambar melalui prompt tetap bergantung pada image gateway KYIO yang terhubung dan dapat gagal bila layanan eksternal sedang membatasi request.

## Batas kemampuan dan keamanan

- Coding Workspace menyusun source dan mengekspor file/ZIP. Server aplikasi tidak menjalankan kode pengguna atau memberi shell arbitrer.
- Deep Project Scan adalah inspeksi statis; file binary, folder dependency/build, dan file sensitif dilewati.
- Model dan kualitas jawaban bergantung pada gateway yang diatur. Label engine merupakan mode/peran; beberapa model dapat berbagi endpoint upstream yang sama sesuai konfigurasi.
- Analisis gambar, audio, pencarian web otomatis, atau aksi eksternal hanya tersedia jika provider dan route khusus benar-benar mendukungnya. Versi ini tidak mengklaim kemampuan tersebut tanpa integrasi.
- Hasil kode, Remotion, dan sticker perlu ditinjau serta diuji di aplikasi target sebelum produksi.

## Pemeriksaan

```bash
npm run test:features
npm run build
npm run lint
```

**Credit:** Asisten AI dibuat oleh Imzyy.


## v1.5.0 update notes

- Mobile AI chat is laid out as a bounded viewport grid; message history scrolls independently and the composer sits directly above the fixed navigation.
- The model selector is displayed inline beside the attachment control in the composer.
- MP4 output remains available as an in-page preview and a manual download link. The object URL is retained until the preview is removed, improving handoff to Android download managers such as Samsung Internet.
- The startup wordmark slides in from the left, stops in the centre, and receives a short synthesized stone-impact sound where browser audio permissions allow.
- Local MP4 rendering requires a Node.js runtime with FFmpeg installed. The Samsung Internet browser is the client for preview/download; it is not the rendering engine.
