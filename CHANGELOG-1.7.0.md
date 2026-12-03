# VULKANX AGEN 1.7.0 — Fungsi nyata, bukan cuma menu

## Media Lab / Remotion
- Render video sekarang jalan di browser (canvas + MediaRecorder): tidak butuh FFmpeg server, jadi bekerja di Vercel dan di HP. Output MP4 bila browser mendukung, WebM bila tidak.
- Renderer scene: kinetic headline kata-per-kata, crossfade, latar bergerak, zoom pelan, dan denyut yang mengikuti beat grid audio. Audio yang diunggah ikut direkam ke video.
- Pilihan format 16:9 atau 9:16 (TikTok/Reels).
- Tombol FFmpeg lokal tetap ada untuk server Node/Termux; bila server menolak (misalnya di Vercel) aplikasi otomatis pindah ke render browser.
- Ekspor source Remotion ZIP tetap ada untuk render kualitas penuh di desktop/Linux.

## Code Cinema (baru)
- Tombol kecil berlogo layar-play di header editor kode (Coding Workspace). Klik untuk membuka Code Cinema.
- AI "mengetik" kode file yang dipilih secara live: syntax highlight, kursor dengan lencana VULKANX, kamera zoom yang mengikuti tulisan, punch-in tiap pindah baris, goyang kamera ringan, caption ala TikTok, progress bar, intro dan outro.
- Tema Neon, Matrix, dan Clean B/W; format 9:16 atau 16:9; musik opsional; preview langsung lalu rekam menjadi video untuk disimpan atau dibagikan.

## WhatsApp Sticker
- Ekspor `.wastickers` (dibuka lewat aplikasi pembuat sticker di Android lalu Add to WhatsApp).
- Tombol "Kirim ke WhatsApp" memakai share sheet Android untuk mengirim sticker WebP langsung ke chat.
- Batas WhatsApp tetap berlaku: browser tidak bisa memasang pack ke WhatsApp tanpa aplikasi perantara.

## Admin
- Username bootstrap diganti ke `ImzyyTheAgents`. Password tidak disimpan di source; hanya bcrypt hash di environment variable Vercel.

## Pengujian yang sudah dijalankan
- Syntax check seluruh file yang diubah, strict type-check untuk modul lib baru, dan 21/21 pemeriksaan `verify:features`.
- Engine Code Cinema dan renderer scene dijalankan penuh terhadap canvas tiruan (3 tema × 2 format) tanpa error.
- Belum dijalankan: `npm run build` (dependency tidak bisa dipasang di lingkungan ini), perekaman video nyata, dan uji di Samsung Internet.
