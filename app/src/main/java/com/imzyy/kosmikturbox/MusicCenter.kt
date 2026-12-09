package com.imzyy.kosmikturbox

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

internal data class KtxTrack(
    val uri: String,
    val title: String,
    val artist: String,
    val lyrics: String = "",
    val sourceUrl: String = "",
    val playable: Boolean = true
)

/** Music playback engine for local files and online previews. */
internal object KtxMusicPlayer {
    val tracks = mutableStateListOf<KtxTrack>()
    var currentIndex by mutableIntStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var app: Context? = null
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var progressTask: Runnable? = null

    fun initialize(context: Context) {
        if (app != null) return
        app = context.applicationContext
        val raw = prefs().getString("playlist", "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val uri = o.optString("uri")
                if (uri.isNotBlank()) tracks.add(
                    KtxTrack(
                        uri = uri,
                        title = o.optString("title", "Unknown track"),
                        artist = o.optString("artist", "Local audio"),
                        lyrics = o.optString("lyrics", ""),
                        sourceUrl = o.optString("sourceUrl", ""),
                        playable = o.optBoolean("playable", true)
                    )
                )
            }
        } catch (_: Throwable) { tracks.clear() }
        currentIndex = prefs().getInt("current_index", -1).coerceIn(-1, (tracks.size - 1).coerceAtLeast(-1))
        if (currentIndex >= 0 && tracks.getOrNull(currentIndex)?.playable != true) {
            currentIndex = tracks.indexOfFirst { it.playable }
        }
    }

    private fun prefs() = app!!.getSharedPreferences("kosmik_music_library", Context.MODE_PRIVATE)

    private fun save() {
        val arr = JSONArray()
        tracks.forEach { track ->
            arr.put(
                JSONObject()
                    .put("uri", track.uri)
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("lyrics", track.lyrics)
                    .put("sourceUrl", track.sourceUrl)
                    .put("playable", track.playable)
            )
        }
        prefs().edit().putString("playlist", arr.toString()).putInt("current_index", currentIndex).apply()
    }

    private fun displayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Local track"
        } catch (_: Throwable) { uri.lastPathSegment?.substringAfterLast('/') ?: "Local track" }
    }

    fun addUris(context: Context, uris: List<Uri>) {
        val appContext = context.applicationContext
        uris.forEach { uri ->
            try { appContext.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Throwable) {}
            if (tracks.any { it.uri == uri.toString() }) return@forEach
            val fallback = displayName(appContext, uri).substringBeforeLast('.')
            var title = fallback
            var artist = "LOCAL AUDIO"
            try {
                val meta = MediaMetadataRetriever()
                meta.setDataSource(appContext, uri)
                title = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: fallback
                artist = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: "LOCAL AUDIO"
                meta.release()
            } catch (_: Throwable) {}
            tracks.add(KtxTrack(uri.toString(), title, artist))
        }
        if (currentIndex < 0 && tracks.isNotEmpty()) currentIndex = tracks.indexOfFirst { it.playable }
        save()
        error = null
    }

    fun addRemoteResult(previewUri: String?, sourceUrl: String, title: String, artist: String): Int {
        fun validWebUrl(value: String): String? {
            val normalized = value.trim()
            return normalized.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            }
        }
        val preview = previewUri?.let(::validWebUrl)
        val source = validWebUrl(sourceUrl)
        if (preview == null && source == null) return -1
        val identity = preview ?: source!!
        val existing = tracks.indexOfFirst { it.uri == identity || (source != null && it.sourceUrl == source) }
        if (existing >= 0) {
            val old = tracks[existing]
            // Upgrade a previously saved source-only entry if a playable preview appears later.
            if (preview != null && !old.playable) {
                tracks[existing] = old.copy(uri = preview, sourceUrl = source.orEmpty(), playable = true)
                if (currentIndex < 0) currentIndex = existing
                save()
            }
            return existing
        }
        val track = KtxTrack(
            uri = preview ?: source!!,
            title = title.ifBlank { "Online track" },
            artist = artist.ifBlank { "Unknown artist" },
            sourceUrl = source.orEmpty(),
            playable = preview != null
        )
        tracks.add(track)
        // A source-only entry is saved in the playlist but is not selected as a playable track.
        if (currentIndex < 0 && track.playable) currentIndex = tracks.lastIndex
        save()
        return tracks.lastIndex
    }

    fun current(): KtxTrack? = tracks.getOrNull(currentIndex)
    fun reportError(message: String) { error = message }

    fun play(index: Int = currentIndex) {
        val context = app ?: return
        if (index !in tracks.indices) { error = "Tambahkan lagu ke playlist terlebih dahulu."; return }
        if (!tracks[index].playable) {
            error = "Preview audio tidak tersedia. Buka sumber lagu dari Playlist untuk mendengarkannya."
            return
        }
        stopProgress()
        try { player?.setOnPreparedListener(null); player?.setOnCompletionListener(null); player?.release() } catch (_: Throwable) {}
        player = null
        currentIndex = index
        positionMs = 0
        durationMs = 0
        playing = false
        error = null
        save()
        try {
            startMusicKeepAlive(context)
            val next = MediaPlayer()
            player = next
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            next.setOnPreparedListener { ready ->
                durationMs = ready.duration.coerceAtLeast(0)
                ready.start()
                playing = true
                startProgress()
            }
            next.setOnCompletionListener {
                playing = false
                positionMs = durationMs
                val playableIndices = tracks.indices.filter { tracks[it].playable }
                val nextIndex = playableIndices.firstOrNull { it > currentIndex } ?: playableIndices.firstOrNull()
                if (nextIndex != null && playableIndices.size > 1) play(nextIndex)
                else stopMusicKeepAlive()
            }
            next.setOnErrorListener { _, _, _ ->
                error = "Audio ini tidak tersedia untuk diputar. Pilih track lain atau buka sumbernya."
                playing = false
                stopProgress()
                stopMusicKeepAlive()
                true
            }
            val trackUri = Uri.parse(tracks[index].uri)
            if (trackUri.scheme.equals("http", true) || trackUri.scheme.equals("https", true)) {
                next.setDataSource(tracks[index].uri)
            } else {
                next.setDataSource(context, trackUri)
            }
            next.prepareAsync()
        } catch (t: Throwable) {
            error = "Audio tidak dapat dibuka. Coba track lain atau impor ulang file lokal."
            playing = false
            try { player?.release() } catch (_: Throwable) {}
            player = null
            stopMusicKeepAlive()
        }
    }

    fun toggle() {
        val p = player
        if (p == null) {
            val targetIndex = if (currentIndex in tracks.indices && tracks[currentIndex].playable) {
                currentIndex
            } else {
                tracks.indexOfFirst { it.playable }
            }
            if (targetIndex >= 0) play(targetIndex)
            else error = "Belum ada preview atau file audio yang bisa diputar."
            return
        }
        try {
            if (p.isPlaying) {
                p.pause(); playing = false; stopProgress(); stopMusicKeepAlive()
            } else {
                app?.let { startMusicKeepAlive(it) }
                p.start(); playing = true; startProgress()
            }
        } catch (_: Throwable) { error = "Pemutar perlu dimuat ulang. Coba tekan putar sekali lagi." }
    }

    fun next() {
        val playableIndices = tracks.indices.filter { tracks[it].playable }
        if (playableIndices.isEmpty()) return
        val nextIndex = playableIndices.firstOrNull { it > currentIndex } ?: playableIndices.first()
        play(nextIndex)
    }
    fun previous() {
        val p = player
        if (p != null && positionMs > 3500) {
            seek(0)
            return
        }
        val playableIndices = tracks.indices.filter { tracks[it].playable }
        if (playableIndices.isEmpty()) return
        val previousIndex = playableIndices.lastOrNull { it < currentIndex } ?: playableIndices.last()
        play(previousIndex)
    }

    fun seek(ms: Int) {
        val p = player ?: return
        try { p.seekTo(ms.coerceIn(0, durationMs.coerceAtLeast(0))); positionMs = ms.coerceIn(0, durationMs.coerceAtLeast(0)) } catch (_: Throwable) {}
    }

    fun setLyrics(index: Int, text: String) {
        if (index !in tracks.indices) return
        tracks[index] = tracks[index].copy(lyrics = text)
        save()
    }

    fun remove(index: Int) {
        if (index !in tracks.indices) return
        if (index == currentIndex) {
            stopProgress()
            try { player?.stop(); player?.release() } catch (_: Throwable) {}
            player = null; playing = false; positionMs = 0; durationMs = 0
            stopMusicKeepAlive()
            currentIndex = -1
        } else if (index < currentIndex) currentIndex -= 1
        tracks.removeAt(index)
        if (currentIndex == -1 && tracks.isNotEmpty()) currentIndex = tracks.indexOfFirst { it.playable }
        save()
    }

    private fun startProgress() {
        stopProgress()
        val task = object : Runnable {
            override fun run() {
                val p = player
                if (p != null && playing) {
                    try { positionMs = p.currentPosition.coerceAtLeast(0) } catch (_: Throwable) {}
                    handler.postDelayed(this, 240)
                }
            }
        }
        progressTask = task
        handler.post(task)
    }

    private fun stopProgress() {
        progressTask?.let { handler.removeCallbacks(it) }
        progressTask = null
    }

    private fun startMusicKeepAlive(context: Context) {
        try { context.startForegroundService(Intent(context, KosmikMusicKeepAliveService::class.java)) } catch (_: Throwable) {}
    }

    private fun stopMusicKeepAlive() {
        val context = app ?: return
        try { context.stopService(Intent(context, KosmikMusicKeepAliveService::class.java)) } catch (_: Throwable) {}
    }

    fun shutdown() {
        stopProgress()
        try { player?.release() } catch (_: Throwable) {}
        player = null
        playing = false
        stopMusicKeepAlive()
    }
}

/** Notification-backed process keep-alive for playback while the game is in the foreground. */
class KosmikMusicKeepAliveService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel("kosmik_music_playback", "Imzz Musicx", NotificationManager.IMPORTANCE_LOW))
        }
        val openMusic = PendingIntent.getActivity(
            this, 7, Intent(this, MainActivity::class.java).putExtra("tab", 7).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val notification = Notification.Builder(this, "kosmik_music_playback")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Imzz Musicx")
            .setContentText("Pemutar lokal aktif • kembali ke game kapan saja")
            .setContentIntent(openMusic)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(74, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(74, notification)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY
    override fun onBind(intent: Intent?): IBinder? = null
}

private fun formatMusicTime(ms: Int): String {
    val sec = (ms.coerceAtLeast(0) / 1000)
    return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
}

private fun currentLrcLine(raw: String, atMs: Int): String {
    if (raw.isBlank()) return "Belum ada lirik. Cari judul dan artis untuk menemukannya otomatis."
    val parsed = ArrayList<Pair<Int, String>>()
    val pattern = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?](.*)")
    raw.lines().forEach { line ->
        val m = pattern.find(line.trim()) ?: return@forEach
        val fraction = m.groupValues[3].padEnd(3, '0').take(3).toIntOrNull() ?: 0
        val stamp = (m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()) * 1000 + fraction
        parsed.add(stamp to m.groupValues[4].trim())
    }
    if (parsed.isEmpty()) return raw.lines().firstOrNull { it.isNotBlank() } ?: "Lirik siap dibaca"
    return parsed.sortedBy { it.first }.lastOrNull { it.first <= atMs }?.second?.ifBlank { "♪" } ?: "♪"
}

@Composable
fun MusicCenter() {
    val context = LocalContext.current
    KtxMusicPlayer.initialize(context)
    val current = KtxMusicPlayer.current()

    var lyricsBody by remember(current?.uri) { mutableStateOf(current?.lyrics.orEmpty()) }
    var lyricsCopyright by remember(current?.uri) { mutableStateOf("") }
    var trackQuery by remember(current?.uri) { mutableStateOf(current?.title?.takeUnless { it.equals("Unknown track", true) }.orEmpty()) }
    var artistQuery by remember(current?.uri) {
        mutableStateOf(current?.artist?.takeUnless { it.equals("LOCAL AUDIO", true) || it.equals("Unknown artist", true) }.orEmpty())
    }
    var searchingLyrics by remember { mutableStateOf(false) }
    var loadingLyricsTrack by remember { mutableStateOf<String?>(null) }
    var lyricResults by remember { mutableStateOf<List<RanzLyricsHit>>(emptyList()) }
    var lyricStatus by remember { mutableStateOf("Cari berdasarkan judul dan artis. Lirik akan muncul di sini.") }
    var showManualLyrics by remember { mutableStateOf(false) }
    var musicSearchQuery by remember(current?.uri) { mutableStateOf(current?.title?.takeUnless { it.equals("Unknown track", true) }.orEmpty()) }
    var musicSearchLoading by remember { mutableStateOf(false) }
    var musicSearchStatus by remember { mutableStateOf("Cari lagu dari katalog musik.") }
    var musicSearchResults by remember { mutableStateOf<List<RanzSoundCloudHit>>(emptyList()) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }

    val lrcPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && KtxMusicPlayer.currentIndex >= 0) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Throwable) {}
            val text = try { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty() }
            catch (t: Throwable) { KtxMusicPlayer.reportError("Tidak bisa membaca file lirik: ${t.message}"); "" }
            lyricsBody = text
            lyricsCopyright = "Lirik dari file lokal yang kamu pilih."
            KtxMusicPlayer.setLyrics(KtxMusicPlayer.currentIndex, text)
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) KtxMusicPlayer.addUris(context, uris)
    }

    fun searchLyrics() {
        val query = listOf(trackQuery.trim(), artistQuery.trim())
            .filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) {
            lyricStatus = "Isi judul lagu atau nama artis terlebih dahulu."
            return
        }
        searchingLyrics = true
        lyricResults = emptyList()
        lyricStatus = "Mencari lirik…"
        RanzzajaahMusicApi.searchLyrics(query) { result ->
            searchingLyrics = false
            result.onSuccess { found ->
                lyricResults = found
                lyricStatus = if (found.isEmpty()) {
                    "Belum ada lirik yang cocok. Coba kata kunci lain."
                } else {
                    "${found.size} hasil lirik ditemukan. Pilih versi yang cocok."
                }
            }.onFailure {
                lyricStatus = "Pencarian lirik sedang tidak tersedia. Coba lagi sebentar."
            }
        }
    }

    fun searchOnlineMusic() {
        val query = musicSearchQuery.trim()
        if (query.isBlank()) {
            musicSearchStatus = "Masukkan judul lagu atau nama artis."
            musicSearchResults = emptyList()
            return
        }
        musicSearchLoading = true
        musicSearchResults = emptyList()
        musicSearchStatus = "Mencari lagu…"
        RanzzajaahMusicApi.searchSoundCloud(query) { result ->
            musicSearchLoading = false
            result.onSuccess { found ->
                musicSearchResults = found
                musicSearchStatus = if (found.isEmpty()) {
                    "Belum ada hasil yang cocok. Coba kata kunci lain."
                } else {
                    "${found.size} hasil ditemukan."
                }
            }.onFailure {
                // Keep endpoint address, response body, HTTP code, and exceptions hidden from the UI.
                musicSearchResults = emptyList()
                musicSearchStatus = "Pencarian sedang tidak tersedia. Coba lagi sebentar."
            }
        }
    }

    fun saveOnlineMusic(hit: RanzSoundCloudHit): Int {
        val index = KtxMusicPlayer.addRemoteResult(hit.previewUrl, hit.sourceUrl, hit.title, hit.artist)
        musicSearchStatus = when {
            index < 0 -> "Lagu ini belum bisa disimpan. Coba hasil lain."
            hit.previewUrl.isNullOrBlank() -> "Lagu disimpan. Preview tidak tersedia; sumber asli tetap tersimpan."
            else -> "Lagu berhasil ditambahkan ke Playlist."
        }
        return index
    }

    fun openMusicSource(url: String) {
        if (url.isBlank()) {
            musicSearchStatus = "Sumber lagu tidak tersedia."
            return
        }
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            musicSearchStatus = "Sumber lagu belum bisa dibuka dari perangkat."
        }
    }

    fun chooseOnlineMusic(hit: RanzSoundCloudHit) {
        val index = saveOnlineMusic(hit)
        if (index < 0) return
        val preview = hit.previewUrl
        if (!preview.isNullOrBlank()) {
            KtxMusicPlayer.play(index)
            musicSearchStatus = "Memutar preview lagu. Lagu tersimpan di Playlist."
            trackQuery = hit.title
            artistQuery = hit.artist
            lyricsBody = ""
            lyricsCopyright = ""
            lyricResults = emptyList()
        } else {
            musicSearchStatus = "Lagu tersimpan. Preview tidak tersedia; membuka sumber asli."
            openMusicSource(hit.sourceUrl)
        }
    }

    fun loadLyrics(hit: RanzLyricsHit) {
        loadingLyricsTrack = hit.key
        if (hit.title.isNotBlank() && !hit.title.equals("Lyrics result", true)) trackQuery = hit.title
        if (hit.artist.isNotBlank()) artistQuery = hit.artist
        lyricsBody = hit.lyrics
        lyricsCopyright = if (hit.synced) "Lirik tersinkron tersedia." else "Lirik teks tersedia."
        if (KtxMusicPlayer.currentIndex >= 0) {
            KtxMusicPlayer.setLyrics(KtxMusicPlayer.currentIndex, hit.lyrics)
        }
        loadingLyricsTrack = null
        lyricStatus = if (hit.synced) {
            "Lirik tersinkron berhasil dipakai."
        } else {
            "Lirik ditemukan. Timestamp sinkron tidak tersedia untuk hasil ini."
        }
    }

    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("IMZZ / MUSICX", color = GOLD, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.2.sp)
                Text("LIQUID AUDIO • PLAYLIST • LYRICS", color = DIM, fontSize = 9.sp, letterSpacing = 1.0.sp)
            }
            Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0x1FE8B65A)).border(1.dp, Color(0x668F622C), RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text("ONLINE + LOCAL", color = GOLD, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
        }

        // The player glass stays draggable; transport controls remain independent click targets.
        BoxWithConstraints(Modifier.fillMaxWidth().height(355.dp)) {
            val maxDragX = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth * 0.13f).toPx() }
            val maxDragY = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
            MusicBubbles(Modifier.fillMaxSize())
            Column(
                Modifier.align(Alignment.Center)
                    .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
                    .pointerInput(maxDragX, maxDragY) {
                        detectDragGestures { change, amount ->
                            change.consume()
                            dragX = (dragX + amount.x).coerceIn(-maxDragX, maxDragX)
                            dragY = (dragY + amount.y).coerceIn(-maxDragY, maxDragY)
                        }
                    }
                    .fillMaxWidth(0.88f)
                    .clip(RoundedCornerShape(30.dp))
                    .background(Brush.linearGradient(listOf(Color(0xEE17130D), Color(0xF20A0B0D), Color(0xEC1D170E))))
                    .border(1.dp, Brush.linearGradient(listOf(Color(0xCCF4C66D), Color(0x228F6A37), Color(0x88E9B85B))), RoundedCornerShape(30.dp))
                    .padding(15.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x22F3C36B))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("◈", color = GOLD, fontSize = 16.sp)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("LIQUID GLASS PLAYER", color = TX, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
                        Text("SERET PANEL KACA KE POSISI YANG KAMU SUKA", color = DIM, fontSize = 7.sp, letterSpacing = 0.6.sp)
                    }
                    Text("DRAG", color = GOLD, fontSize = 8.sp, fontWeight = FontWeight.Black)
                }
                Row(Modifier.fillMaxWidth().padding(top = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                    CassetteReels(Modifier.size(width = 150.dp, height = 104.dp), KtxMusicPlayer.playing)
                    Spacer(Modifier.width(15.dp))
                    Column(Modifier.weight(1f)) {
                        Text(current?.title ?: "PILIH TRACK", color = TX, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 2)
                        Spacer(Modifier.height(3.dp))
                        Text(current?.artist ?: "IMZZ MUSICX LIBRARY", color = GOLD, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Spacer(Modifier.height(10.dp))
                        Text(currentLrcLine(lyricsBody, KtxMusicPlayer.positionMs), color = Color(0xFFE7D7B6), fontSize = 10.sp, maxLines = 2)
                    }
                }
                Slider(
                    value = if (KtxMusicPlayer.durationMs > 0) KtxMusicPlayer.positionMs.toFloat().coerceIn(0f, KtxMusicPlayer.durationMs.toFloat()) else 0f,
                    onValueChange = { KtxMusicPlayer.seek(it.toInt()) },
                    valueRange = 0f..KtxMusicPlayer.durationMs.coerceAtLeast(1).toFloat(),
                    enabled = KtxMusicPlayer.durationMs > 0,
                    colors = SliderDefaults.colors(thumbColor = GOLD, activeTrackColor = GOLD, inactiveTrackColor = Color(0xFF57452B))
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatMusicTime(KtxMusicPlayer.positionMs), color = DIM, fontSize = 9.sp)
                    Text(formatMusicTime(KtxMusicPlayer.durationMs), color = DIM, fontSize = 9.sp)
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    MusicControl("↶", "PREV") { KtxMusicPlayer.previous() }
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.size(54.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0xFFFFD98A), Color(0xFFB77A2C))))
                        .border(1.dp, Color(0xFFFFE6B5), CircleShape).clickable { KtxMusicPlayer.toggle() }, contentAlignment = Alignment.Center) {
                        Text(if (KtxMusicPlayer.playing) "Ⅱ" else "▶", color = Color(0xFF15100A), fontSize = 22.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.width(16.dp))
                    MusicControl("↷", "NEXT") { KtxMusicPlayer.next() }
                }
            }
        }

        if (KtxMusicPlayer.error != null) {
            Text(KtxMusicPlayer.error!!, color = Color(0xFFFFC27A), fontSize = 10.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        }

        Kartu("MUSIC DISCOVERY") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("TEMUKAN LAGU", color = TX, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    Text("Cari katalog online dan putar preview yang tersedia.", color = DIM, fontSize = 9.sp)
                }
                Text("◈", color = GOLD, fontSize = 18.sp)
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Color(0x1FE8B65A))
                    .border(1.dp, Color(0x668F622C), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("SOUNDCLOUD SEARCH", color = GOLD, fontSize = 9.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.weight(1f))
                Text("PUBLIC SEARCH", color = DIM, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedTextField(
                value = musicSearchQuery,
                onValueChange = { musicSearchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Judul lagu atau artis") },
                placeholder = { Text("Cari musik…") },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = TX, fontSize = 11.sp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = GOLD, unfocusedBorderColor = Color(0x558D6B38), focusedLabelColor = GOLD, cursorColor = GOLD)
            )
            Tombol(if (musicSearchLoading) "SEDANG MENCARI…" else "⌕ CARI LAGU", true) {
                if (!musicSearchLoading) searchOnlineMusic()
            }
            Text(musicSearchStatus, color = DIM, fontSize = 9.sp)
            if (musicSearchLoading) CircularProgressIndicator(Modifier.size(18.dp), color = GOLD, strokeWidth = 2.dp)
            if (musicSearchResults.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 310.dp)) {
                    itemsIndexed(musicSearchResults, key = { _, hit -> hit.key }) { _, hit ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(Color(0x1FDCAB5B))
                                .border(1.dp, Color(0x335C4527), RoundedCornerShape(13.dp))
                                .clickable { chooseOnlineMusic(hit) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(hit.title, color = TX, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                                val durationLabel = if (hit.durationMs > 0L) " • ${formatMusicTime(hit.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())}" else ""
                                Text(hit.artist + (if (hit.album.isNotBlank()) " • ${hit.album}" else "") + durationLabel, color = DIM, fontSize = 8.sp, maxLines = 2)
                                Text(if (hit.previewUrl != null) "PREVIEW TERSEDIA" else "BUKA SUMBER LAGU", color = GOLD, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Tombol(if (hit.previewUrl != null) "PUTAR" else "BUKA") { chooseOnlineMusic(hit) }
                                Tombol("＋ PLAYLIST") { saveOnlineMusic(hit) }
                            }
                        }
                    }
                }
            }
        }

        Kartu("PLAYLIST / LIBRARY") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${KtxMusicPlayer.tracks.size} TRACK${if (KtxMusicPlayer.tracks.size == 1) "" else "S"}", color = GOLD, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    Text("Audio lokal dan preview online tersimpan di daftar putar.", color = DIM, fontSize = 9.sp)
                }
                Tombol("＋ IMPORT", true) { audioPicker.launch(arrayOf("audio/*")) }
            }
            if (KtxMusicPlayer.tracks.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                    Text("Belum ada musik. Tekan IMPORT untuk menambahkan file audio.", color = DIM, fontSize = 10.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 250.dp)) {
                    itemsIndexed(KtxMusicPlayer.tracks, key = { _, track -> track.uri }) { index, track ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (index == KtxMusicPlayer.currentIndex) Color(0x2BE8B65A) else Color(0x141F1F1F))
                            .clickable {
                                if (track.playable) {
                                    KtxMusicPlayer.play(index)
                                    trackQuery = track.title
                                    artistQuery = track.artist.takeUnless { it.equals("LOCAL AUDIO", true) }.orEmpty()
                                    lyricsBody = track.lyrics
                                    lyricsCopyright = ""
                                    lyricResults = emptyList()
                                } else {
                                    openMusicSource(track.sourceUrl.ifBlank { track.uri })
                                }
                            }.padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                when {
                                    index == KtxMusicPlayer.currentIndex && KtxMusicPlayer.playing -> "◖"
                                    track.playable -> "♫"
                                    else -> "↗"
                                },
                                color = GOLD, fontSize = 15.sp
                            )
                            Column(Modifier.weight(1f).padding(start = 9.dp)) {
                                Text(track.title, color = TX, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(
                                    track.artist + if (track.playable) "" else " • BUKA SUMBER",
                                    color = DIM, fontSize = 9.sp, maxLines = 1
                                )
                            }
                            Text("×", color = DIM, fontSize = 18.sp, modifier = Modifier.clickable { KtxMusicPlayer.remove(index) }.padding(horizontal = 8.dp))
                        }
                    }
                }
            }
        }

        Kartu("AUTO LYRICS") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("CARI LIRIK", color = TX, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    Text("Temukan lirik berdasarkan judul dan artis.", color = DIM, fontSize = 9.sp)
                }
                Text("AUTO", color = GOLD, fontSize = 9.sp, fontWeight = FontWeight.Black)
            }
            OutlinedTextField(
                value = trackQuery,
                onValueChange = { trackQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Judul lagu") },
                placeholder = { Text("Cari judul lagu…") },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = TX, fontSize = 11.sp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = GOLD, unfocusedBorderColor = Color(0x558D6B38), focusedLabelColor = GOLD, cursorColor = GOLD)
            )
            OutlinedTextField(
                value = artistQuery,
                onValueChange = { artistQuery = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Artis (opsional, membantu kecocokan)") },
                placeholder = { Text("Nama artis…") },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = TX, fontSize = 11.sp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = GOLD, unfocusedBorderColor = Color(0x558D6B38), focusedLabelColor = GOLD, cursorColor = GOLD)
            )
            Tombol(if (searchingLyrics) "SEDANG MENCARI…" else "⌕ CARI LIRIK OTOMATIS", true) {
                if (!searchingLyrics) searchLyrics()
            }
            Text(lyricStatus, color = DIM, fontSize = 9.sp)

            if (searchingLyrics) {
                CircularProgressIndicator(Modifier.size(18.dp), color = GOLD, strokeWidth = 2.dp)
            }
            if (lyricResults.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    itemsIndexed(lyricResults, key = { _, hit -> hit.key }) { _, hit ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(13.dp))
                                .background(Color(0x1FDCAB5B)).border(1.dp, Color(0x335C4527), RoundedCornerShape(13.dp))
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(hit.title, color = TX, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                                Text(hit.artist + if (hit.album.isNotBlank()) " • ${hit.album}" else "", color = DIM, fontSize = 8.sp, maxLines = 2)
                            }
                            Tombol(if (loadingLyricsTrack == hit.key) "MEMUAT…" else "PAKAI") {
                                if (loadingLyricsTrack == null) loadLyrics(hit)
                            }
                        }
                    }
                }
            }

            if (lyricsBody.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("LYRICS / ${if (Regex("\\[\\d{1,2}:\\d{2}").containsMatchIn(lyricsBody)) "SYNCED" else "PLAIN"}", color = GOLD, fontSize = 9.sp, fontWeight = FontWeight.Black)
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x332A2114))
                    .border(1.dp, Color(0x558D6B38), RoundedCornerShape(16.dp)).padding(13.dp)) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(currentLrcLine(lyricsBody, KtxMusicPlayer.positionMs), color = TX, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            lyricsBody.lines().joinToString("\n") { line -> line.replace(Regex("^\\s*\\[\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?]"), "").trim() }
                                .lines().filter { it.isNotBlank() && !it.startsWith("[ar:", true) && !it.startsWith("[ti:", true) && !it.startsWith("[al:", true) }.joinToString("\n"),
                            color = Color(0xFFE7D7B6), fontSize = 10.sp,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState())
                        )
                        if (lyricsCopyright.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(lyricsCopyright, color = DIM, fontSize = 7.sp)
                        }
                        Text("IMZZ MUSICX LYRICS", color = GOLD, fontSize = 7.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("IMPORT .LRC MANUAL", color = DIM, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(if (showManualLyrics) "TUTUP" else "OPSIONAL", color = GOLD, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { showManualLyrics = !showManualLyrics }.padding(6.dp))
            }
            if (showManualLyrics) {
                Text("Gunakan hanya jika pencarian otomatis tidak menemukan versi yang cocok.", color = DIM, fontSize = 8.sp)
                Tombol("IMPORT FILE .LRC") { if (KtxMusicPlayer.currentIndex >= 0) lrcPicker.launch(arrayOf("text/*", "application/octet-stream")) }
            }
        }
    }
}

@Composable
private fun MusicControl(glyph: String, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { onClick() }.padding(horizontal = 7.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(glyph, color = TX, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = DIM, fontSize = 7.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MusicBubbles(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "sound-bubbles")
    val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(7200, easing = LinearEasing), RepeatMode.Restart), label = "bubble-phase")
    Canvas(modifier) {
        drawRect(Brush.radialGradient(listOf(Color(0x333E2811), Color.Transparent), Offset(size.width * .5f, size.height * .55f), size.maxDimension * .72f))
        for (i in 0..11) {
            val x = size.width * (((i * 0.173f) + phase * (if (i % 2 == 0) 0.18f else -0.15f) + 1f) % 1f)
            val y = size.height * ((i * 0.117f + phase * (if (i % 3 == 0) 0.28f else 0.13f)) % 1f)
            val radius = (3 + i % 4).dp.toPx()
            drawCircle(Color(0x33F2C477), radius, Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            drawCircle(Color(0x16FFE3A6), radius * .38f, Offset(x - radius * .28f, y - radius * .3f))
        }
    }
}

@Composable
private fun CassetteReels(modifier: Modifier, playing: Boolean) {
    val transition = rememberInfiniteTransition(label = "imzz-cassette-reels")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (playing) 360f else 0f,
        animationSpec = infiniteRepeatable(
            tween(if (playing) 1850 else 1200, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "cassette-reel-rotation"
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF8E6632), Color(0xFF17130E), Color(0xFF4A351D))),
            topLeft = Offset(w * .025f, h * .07f),
            size = androidx.compose.ui.geometry.Size(w * .95f, h * .86f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * .11f)
        )
        drawRoundRect(
            color = Color(0xFF11100E),
            topLeft = Offset(w * .065f, h * .14f),
            size = androidx.compose.ui.geometry.Size(w * .87f, h * .72f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * .075f)
        )
        drawRoundRect(
            color = Color(0xFF302518),
            topLeft = Offset(w * .18f, h * .24f),
            size = androidx.compose.ui.geometry.Size(w * .64f, h * .49f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * .06f)
        )
        val reelRadius = h * .145f
        val reelCenters = listOf(Offset(w * .36f, h * .49f), Offset(w * .64f, h * .49f))
        reelCenters.forEachIndexed { index, center ->
            drawCircle(Color(0xFF080808), reelRadius * 1.18f, center)
            drawCircle(Color(0xFF8B6B3B), reelRadius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(h * .012f))
            drawCircle(Brush.radialGradient(listOf(Color(0xFF4C402C), Color(0xFF090909)), center, reelRadius * .92f), reelRadius * .88f, center)
            for (spoke in 0 until 6) {
                val reelDirection = if (index == 0) 1f else -1f
                val angle = Math.toRadians((rotation * reelDirection + spoke * 60f + index * 18f).toDouble())
                val inner = reelRadius * .22f
                val outer = reelRadius * .76f
                val start = Offset(center.x + kotlin.math.cos(angle).toFloat() * inner, center.y + kotlin.math.sin(angle).toFloat() * inner)
                val end = Offset(center.x + kotlin.math.cos(angle).toFloat() * outer, center.y + kotlin.math.sin(angle).toFloat() * outer)
                drawLine(Color(0xFFD8B16D), start, end, strokeWidth = h * .018f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
            drawCircle(Color(0xFFEAC783), reelRadius * .19f, center)
            drawCircle(Color(0xFF21180D), reelRadius * .075f, center)
        }
        drawRoundRect(
            color = Color(0xFFB18A4F),
            topLeft = Offset(w * .40f, h * .66f),
            size = androidx.compose.ui.geometry.Size(w * .20f, h * .045f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * .018f)
        )
        for (x in listOf(.105f, .895f)) {
            drawCircle(Color(0xFFE8C987), h * .018f, Offset(w * x, h * .76f))
        }
    }
}
