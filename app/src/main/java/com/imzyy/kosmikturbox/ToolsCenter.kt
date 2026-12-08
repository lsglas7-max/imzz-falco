package com.imzyy.kosmikturbox

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.graphics.BitmapFactory
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.Process
import android.provider.Settings
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

// ---------------- FILE CENTER STORAGE ----------------

data class CenterFile(val file: File) {
    val name: String get() = file.name
    val extension: String get() = file.extension.lowercase(Locale.ROOT)
}

object FileCenterStore {
    private const val MAX_IMPORT_BYTES = 512L * 1024L * 1024L
    private const val MAX_EXTRACT_BYTES = 512L * 1024L * 1024L
    private const val MAX_EXTRACT_FILES = 3000

    fun root(c: Context): File {
        val parent = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: c.filesDir
        return File(parent, "KosmikFileCenter").apply { if (!exists()) mkdirs() }
    }

    fun list(c: Context): List<CenterFile> = root(c).walkTopDown()
        .filter { it.isFile }
        .take(500)
        .map { CenterFile(it) }
        .sortedByDescending { it.file.lastModified() }
        .toList()

    fun cleanName(raw: String): String {
        val cleaned = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._() -]"), "_")
            .trim().trim('.')
        return cleaned.take(120).ifBlank { "import_${System.currentTimeMillis()}" }
    }

    private fun uniqueFile(directory: File, wanted: String): File {
        val name = cleanName(wanted)
        var candidate = File(directory, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").let { if (name.contains('.')) ".$it" else "" }
        var n = 1
        while (candidate.exists()) {
            candidate = File(directory, "${base}_$n$ext")
            n++
        }
        return candidate
    }

    fun importUri(c: Context, uri: Uri): File? {
        val resolver = c.contentResolver
        var displayName = ""
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) displayName = cur.getString(0).orEmpty()
            }
        } catch (_: Throwable) {}
        if (displayName.isBlank()) displayName = uri.lastPathSegment ?: "import_${System.currentTimeMillis()}"
        val out = uniqueFile(root(c), displayName)
        try {
            var copied = 0L
            val input = resolver.openInputStream(uri) ?: return null
            input.use { source ->
                FileOutputStream(out).use { sink ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        copied += read
                        if (copied > MAX_IMPORT_BYTES) throw IllegalStateException("File melebihi batas 512 MB")
                        sink.write(buffer, 0, read)
                    }
                    sink.fd.sync()
                }
            }
            return out
        } catch (t: Throwable) {
            out.delete()
            throw t
        }
    }

    private fun validatePublicHttps(url: URL) {
        require(url.protocol.equals("https", true)) { "Gunakan tautan HTTPS langsung yang tepercaya." }
        val host = url.host.trim('[', ']').lowercase(Locale.ROOT)
        require(host.isNotBlank() && host != "localhost" && !host.endsWith(".local") && url.userInfo.isNullOrBlank()) {
            "Alamat lokal atau URL dengan kredensial tidak dapat diunduh. Gunakan tautan publik HTTPS."
        }
        val addresses = InetAddress.getAllByName(host)
        require(addresses.isNotEmpty() && addresses.none { address ->
            val bytes = address.address.map { it.toInt() and 0xff }
            val carrierNat = bytes.size == 4 && bytes[0] == 100 && bytes[1] in 64..127
            val uniqueLocalV6 = bytes.size == 16 && (bytes[0] and 0xfe) == 0xfc
            address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || address.isMulticastAddress || carrierNat || uniqueLocalV6
        }) { "Tautan mengarah ke alamat jaringan privat/lokal dan ditolak." }
    }

    /** Follows a small number of redirects manually so every destination is checked before connecting. */
    private fun openSafeDownloadConnection(rawUrl: String): HttpURLConnection {
        var current = URL(rawUrl.trim())
        repeat(6) {
            validatePublicHttps(current)
            val connection = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 45000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "KosmikTurboX/1.5.30 (com.imzyy.kosmikturbox)")
                setRequestProperty("Accept", "*/*")
            }
            val code = try { connection.responseCode } catch (t: Throwable) { connection.disconnect(); throw t }
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("Server memberi redirect tanpa alamat tujuan")
                current = URL(current, location)
            } else {
                return connection
            }
        }
        throw IllegalStateException("Terlalu banyak redirect pada tautan download")
    }

    fun downloadDirect(
        c: Context,
        rawUrl: String,
        suggestedName: String? = null,
        onProgress: (copied: Long, total: Long) -> Unit = { _, _ -> }
    ): File {
        var connection: HttpURLConnection? = null
        var output: File? = null
        try {
            val activeConnection = openSafeDownloadConnection(rawUrl)
            connection = activeConnection
            val code = activeConnection.responseCode
            val finalUrl = activeConnection.url
            if (code !in 200..299) throw IllegalStateException("Server mengembalikan HTTP $code")
            val disposition = activeConnection.getHeaderField("Content-Disposition").orEmpty()
            val headerName = Regex("(?i)filename\\*?=(?:UTF-8''|\")?([^;\"]+)").find(disposition)?.groupValues?.getOrNull(1)
                ?.trim()?.removeSurrounding("\"")?.let { try { java.net.URLDecoder.decode(it, "UTF-8") } catch (_: Throwable) { it } }
            val pathName = finalUrl.path.substringAfterLast('/').takeIf { it.isNotBlank() }
            val wantedName = cleanName(headerName ?: suggestedName ?: pathName ?: "download_${System.currentTimeMillis()}.bin")
            val ext = wantedName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val supported = setOf(
                "zip", "jar", "mcpack", "mcaddon", "mcworld", "mrpack", "7z", "rar", "tar", "gz", "tgz", "xz",
                "png", "jpg", "jpeg", "webp", "gif", "json", "txt", "pdf", "md", "csv", "xml", "yml", "yaml", "toml", "properties",
                "java", "kt", "kts", "js", "mjs", "ts", "tsx", "jsx", "html", "htm", "css", "scss", "py", "pyw", "c", "h", "cpp", "hpp",
                "cs", "go", "rs", "lua", "sh", "bat", "gradle", "sql", "patch", "diff", "cfg", "ini", "log", "wasm", "bin",
                "mcmeta", "mcfunction", "mcstructure", "mctemplate", "mcworldtemplate", "mca", "nbt", "schem", "schematic", "litematic",
                "shader", "glsl", "vert", "frag", "material", "unitypackage", "assetbundle", "bundle", "pak", "pck", "godot", "gd", "tscn", "tres", "res", "scn",
                "gltf", "glb", "obj", "mtl", "fbx", "blend", "ogg", "mp3", "wav", "mp4"
            )
            require(ext in supported) { "Format .$ext belum didukung. File Center menerima arsip, dokumen, media, resource game, dan source code umum." }
            if (activeConnection.contentLengthLong > MAX_IMPORT_BYTES) throw IllegalStateException("File melebihi batas 512 MB")
            output = uniqueFile(root(c), wantedName)
            var copied = 0L
            var lastReported = 0L
            val expected = activeConnection.contentLengthLong
            activeConnection.inputStream.use { input -> FileOutputStream(output).use { sink ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    copied += count
                    if (copied > MAX_IMPORT_BYTES) throw IllegalStateException("File melebihi batas 512 MB")
                    sink.write(buffer, 0, count)
                    if (copied - lastReported >= 256L * 1024L || (expected > 0L && copied >= expected)) {
                        lastReported = copied
                        onProgress(copied, expected)
                    }
                }
                sink.fd.sync()
            } }
            if (copied != lastReported) onProgress(copied, expected)
            return output
        } catch (t: Throwable) {
            output?.delete()
            throw t
        } finally {
            connection?.disconnect()
        }
    }

    fun extract(c: Context, source: File): File {
        val ext = source.extension.lowercase(Locale.ROOT)
        require(ext in setOf("zip", "mrpack", "mcpack", "mcaddon", "mcworld", "mctemplate", "mcworldtemplate")) { "Format ini bukan arsip ZIP yang didukung." }
        val baseName = source.nameWithoutExtension.ifBlank { "hasil_ekstrak" }
        val destination = uniqueFile(root(c), baseName).apply { mkdirs() }
        var total = 0L
        var count = 0
        try {
            ZipInputStream(source.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    count++
                    if (count > MAX_EXTRACT_FILES) throw IllegalStateException("Arsip berisi terlalu banyak file")
                    val output = File(destination, entry.name)
                    val rootPath = destination.canonicalPath + File.separator
                    if (!output.canonicalPath.startsWith(rootPath) && output.canonicalPath != destination.canonicalPath) {
                        throw IllegalStateException("Arsip berisi path yang tidak aman")
                    }
                    if (entry.isDirectory) {
                        output.mkdirs()
                    } else {
                        output.parentFile?.mkdirs()
                        FileOutputStream(output).use { sink ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > MAX_EXTRACT_BYTES) throw IllegalStateException("Ukuran hasil ekstrak melewati 512 MB")
                                sink.write(buffer, 0, read)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        } catch (t: Throwable) {
            destination.deleteRecursively()
            throw t
        }
        return destination
    }

    fun delete(c: Context, file: File): Boolean {
        return try {
            val rootPath = root(c).canonicalPath + File.separator
            val filePath = file.canonicalPath
            file.isFile && filePath.startsWith(rootPath) && file.delete()
        } catch (_: Throwable) { false }
    }

    fun mime(file: File): String = when (file.extension.lowercase(Locale.ROOT)) {
        "zip", "mrpack" -> "application/zip"
        "unitypackage" -> "application/gzip"
        "mcpack", "mcaddon", "mcworld", "assetbundle" -> "application/octet-stream"
        "7z" -> "application/x-7z-compressed"
        "rar" -> "application/vnd.rar"
        "tar", "tgz", "gz", "xz" -> "application/gzip"
        "jar" -> "application/java-archive"
        "json" -> "application/json"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "pdf" -> "application/pdf"
        "txt", "md", "java", "kt", "kts", "js", "mjs", "ts", "tsx", "jsx", "html", "htm", "css", "scss", "py", "pyw", "c", "h", "cpp", "hpp", "cs", "go", "rs", "lua", "sh", "bat", "gradle", "sql", "yml", "yaml", "toml", "properties", "cfg", "ini", "log", "patch", "diff", "mcmeta", "mcfunction", "mcstructure", "mctemplate", "mcworldtemplate", "obj", "mtl", "gltf", "glb" -> "text/plain"
        else -> "application/octet-stream"
    }

    fun share(c: Context, file: File) {
        val uri = FileProvider.getUriForFile(c, "${c.packageName}.fileprovider", file)
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime(file))
            clipData = android.content.ClipData.newUri(c.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            c.startActivity(Intent.createChooser(view, "Buka ${file.name} dengan"))
        } catch (_: Throwable) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime(file)
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(c.contentResolver, file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            c.startActivity(Intent.createChooser(send, "Kirim ${file.name}"))
        }
    }

    fun copyToTree(c: Context, file: File, treeUri: Uri): Boolean {
        val rootDoc = DocumentFile.fromTreeUri(c, treeUri) ?: return false
        var name = file.name
        var suffix = 1
        while (rootDoc.findFile(name) != null) {
            val stem = file.name.substringBeforeLast('.', file.name)
            val extension = file.name.substringAfterLast('.', "").let { if (file.name.contains('.')) ".$it" else "" }
            name = "${stem}_$suffix$extension"
            suffix++
        }
        val target = rootDoc.createFile(mime(file), name) ?: return false
        return try {
            val output = c.contentResolver.openOutputStream(target.uri, "w") ?: throw IllegalStateException("Folder tujuan tidak bisa ditulis")
            output.use { out -> file.inputStream().use { input -> input.copyTo(out) } }
            true
        } catch (_: Throwable) {
            target.delete()
            false
        }
    }
}

// ---------------- MODRINTH SEARCH + DOWNLOAD ----------------

data class ModrinthProject(
    val id: String,
    val slug: String,
    val title: String,
    val summary: String,
    val author: String,
    val downloads: Long,
    val iconUrl: String
)

object ModrinthClient {
    private const val BASE = "https://api.modrinth.com/v2"
    private const val USER_AGENT = "KosmikTurboX/1.5.30 (com.imzyy.kosmikturbox)"

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Server Modrinth mengembalikan HTTP $code")
            return body
        } finally { conn.disconnect() }
    }

    fun search(query: String, projectType: String, callback: (List<ModrinthProject>?, String?) -> Unit) {
        val blockedTerms = listOf("gun", "firearm", "weapon", "knife", "explosive", "bomb", "taser")
        if (blockedTerms.any { query.lowercase(Locale.ROOT).contains(it) }) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                callback(null, "Pencarian untuk konten senjata atau alat berbahaya tidak tersedia.")
            }
            return
        }
        thread(name = "Kosmik-Modrinth-Search") {
            try {
                val q = URLEncoder.encode(query.trim(), "UTF-8")
                val facets = URLEncoder.encode("[[\"project_type:$projectType\"]]", "UTF-8")
                val json = JSONObject(get("$BASE/search?query=$q&facets=$facets&limit=12&index=relevance"))
                val hits = json.optJSONArray("hits") ?: JSONArray()
                val results = (0 until hits.length()).mapNotNull { i ->
                    val item = hits.optJSONObject(i) ?: return@mapNotNull null
                    ModrinthProject(
                        id = item.optString("project_id"),
                        slug = item.optString("slug", item.optString("project_id")),
                        title = item.optString("title", "Project"),
                        summary = item.optString("description", ""),
                        author = item.optString("author", "Unknown"),
                        downloads = item.optLong("downloads", 0),
                        iconUrl = item.optString("icon_url", "")
                    )
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post { callback(results, null) }
            } catch (t: Throwable) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { callback(null, t.message ?: "Pencarian gagal") }
            }
        }
    }

    fun download(
        project: ModrinthProject,
        onProgress: (copied: Long, total: Long) -> Unit = { _, _ -> },
        callback: (File?, String?) -> Unit
    ) {
        thread(name = "Kosmik-Modrinth-Download") {
            try {
                val versionJson = JSONArray(get("$BASE/project/${project.id}/version"))
                if (versionJson.length() == 0) throw IllegalStateException("Belum ada file rilis untuk project ini")
                val files = versionJson.getJSONObject(0).optJSONArray("files") ?: JSONArray()
                if (files.length() == 0) throw IllegalStateException("Project tidak menyediakan file download")
                var selected: JSONObject? = null
                for (i in 0 until files.length()) {
                    val candidate = files.optJSONObject(i) ?: continue
                    if (candidate.optBoolean("primary")) { selected = candidate; break }
                }
                val fileInfo = selected ?: files.getJSONObject(0)
                val rawUrl = fileInfo.optString("url")
                val uri = Uri.parse(rawUrl)
                val host = uri.host.orEmpty().lowercase(Locale.ROOT)
                if (uri.scheme != "https" || !(host == "modrinth.com" || host.endsWith(".modrinth.com"))) {
                    throw IllegalStateException("Alamat download tidak lolos pemeriksaan keamanan")
                }
                val suggestedName = FileCenterStore.cleanName(fileInfo.optString("filename").ifBlank { "${project.slug}.jar" })
                val downloaded = FileCenterStore.downloadDirect(
                    KosmikAppContext.app,
                    rawUrl,
                    suggestedName = suggestedName,
                    onProgress = { copied, total ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post { onProgress(copied, total) }
                    }
                )
                android.os.Handler(android.os.Looper.getMainLooper()).post { callback(downloaded, null) }
            } catch (t: Throwable) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { callback(null, t.message ?: "Download gagal") }
            }
        }
    }

}

/** Context accessor initialized by MainActivity so background downloads can use app storage. */
object KosmikAppContext {
    @Volatile lateinit var app: Context
}

// ---------------- AUTOMATIC FOREGROUND GAME DETECTION ----------------

object UsageAccess {
    fun granted(c: Context): Boolean = try {
        val ops = c.getSystemService(AppOpsManager::class.java)
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) { false }
}

object ForegroundGameDetector {
    fun currentGame(c: Context): String {
        if (!UsageAccess.granted(c)) return ""
        return try {
            val manager = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            val events = manager.queryEvents(end - 5 * 60 * 1000L, end)
            val event = UsageEvents.Event()
            var latestTime = 0L
            var latestPackage = ""
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val resumed = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                if (resumed && event.timeStamp >= latestTime) {
                    latestTime = event.timeStamp
                    latestPackage = event.packageName.orEmpty()
                }
            }
            if (latestPackage.isBlank() || latestPackage == c.packageName || !Engine.isGamePackage(c, latestPackage)) ""
            else latestPackage
        } catch (_: Throwable) { "" }
    }
}

class GameAssistMonitorService : Service() {
    @Volatile private var monitoring = false
    private var worker: Thread? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Menunggu game dibuka"))
        monitoring = true
        worker = thread(name = "Kosmik-Game-Detector") {
            while (monitoring) {
                val game = ForegroundGameDetector.currentGame(this)
                val prefs = Engine.prefs(this)
                val old = prefs.getString("assist_detected_pkg", "").orEmpty()
                if (old != game) {
                    prefs.edit().putString("assist_detected_pkg", game)
                        .putLong("assist_detected_at", if (game.isBlank()) 0L else System.currentTimeMillis()).apply()
                    if (game.isBlank()) {
                        prefs.edit().putString("auto_profile_last_applied_pkg", "").apply()
                    }
                    val title = if (game.isBlank()) "Menunggu game dibuka" else "Game terdeteksi: ${gameLabel(this, game)}"
                    try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(title)) } catch (_: Throwable) {}
                }

                val autoProfile = prefs.getBoolean("auto_profile_enabled", false)
                if (!autoProfile) {
                    prefs.edit().putString("auto_profile_last_applied_pkg", "").apply()
                } else if (game.isBlank()) {
                    prefs.edit().putString("auto_profile_last_applied_pkg", "").apply()
                } else {
                    val lastApplied = prefs.getString("auto_profile_last_applied_pkg", "").orEmpty()
                    if (lastApplied != game && Engine.ready()) {
                        val modeIndex = prefs.getInt("mode_$game", prefs.getInt("mode", 1))
                            .coerceIn(0, Engine.modes.lastIndex)
                        val selectedMode = Engine.modes[modeIndex]
                        if (Engine.applyModeForPackage(this, game, selectedMode)) {
                            prefs.edit().putString("auto_profile_last_applied_pkg", game).apply()
                            val title = "Auto Profile: ${selectedMode.nama} • ${gameLabel(this, game)}"
                            try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(title)) } catch (_: Throwable) {}
                        }
                    }
                }
                try { Thread.sleep(1400) } catch (_: InterruptedException) { break }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        monitoring = false
        worker?.interrupt()
        Engine.prefs(this).edit().putBoolean("assist_monitoring", false).apply()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Tools Pembantu", NotificationManager.IMPORTANCE_LOW))
        }
    }

    @Suppress("DEPRECATION")
    private fun notification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("Kosmik TurboX • Tools Pembantu")
            .setContentText(text).setOngoing(true).build()
    }

    companion object {
        private const val CHANNEL_ID = "kosmik_tools_assistant"
        private const val NOTIFICATION_ID = 2525
    }
}

private fun gameLabel(c: Context, packageName: String): String = try {
    c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(packageName, 0)).toString()
} catch (_: Throwable) { packageName }

private data class GameProfile(
    val packageName: String,
    val title: String,
    val family: String,
    val installSource: String,
    val buildHint: String,
    val appIcon: android.graphics.Bitmap?
)

private fun buildGameProfile(c: Context, packageName: String): GameProfile? = try {
    val pm = c.packageManager
    val info = pm.getApplicationInfo(packageName, 0)
    val label = pm.getApplicationLabel(info).toString()
    val key = (label + " " + packageName).lowercase(Locale.ROOT)
    val family = when {
        key.contains("minecraft") || key.contains("pojav") || key.contains("zalith") || key.contains("mcinabox") || key.contains("foldcraft") ->
            if (key.contains("pojav") || key.contains("zalith") || key.contains("mcinabox") || key.contains("foldcraft") || key.contains("java")) "minecraft_java" else "minecraft_bedrock"
        key.contains("free fire") || key.contains("freefire") || packageName.startsWith("com.dts.freefire") -> "freefire"
        key.contains("mobile legends") || key.contains("mlbb") || packageName.contains("mobile.legends") -> "mlbb"
        else -> "generic"
    }
    val installSource = if (Build.VERSION.SDK_INT >= 30) {
        val installer = pm.getInstallSourceInfo(packageName).installingPackageName.orEmpty()
        when (installer) {
            "com.android.vending" -> "Google Play installer terdeteksi"
            "com.sec.android.app.samsungapps" -> "Galaxy Store installer terdeteksi"
            "" -> "Sumber installer tidak diketahui"
            else -> "Installer: $installer"
        }
    } else "Sumber installer tidak tersedia"
    val changedMarker = listOf("patched", "patch", "cracked", "crack", "modded", "unlocked")
        .any { key.contains(it) }
    val buildHint = if (changedMarker) "Nama aplikasi/package memuat penanda modifikasi; perlu verifikasi manual."
        else "Tidak ada penanda modifikasi pada nama package. Ini bukan bukti bahwa aplikasi resmi/asli."
    val icon = try { pm.getApplicationIcon(packageName).toBitmap(128, 128) } catch (_: Throwable) { null }
    GameProfile(packageName, label, family, installSource, buildHint, icon)
} catch (_: Throwable) { null }

// ---------------- TOOLS HUB UI ----------------

@Composable
fun ToolsHub(
    section: String,
    onSectionChange: (String) -> Unit,
    account: KosmikAccount,
    store: AccountStore,
    onAccountUpdated: (KosmikAccount) -> Unit
) {
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Kartu("TOOLS • KOSMIK TURBOX") {
            Text("Game assistant, file manager, audio tuning, dan PC-style FPS display.", color = DIM, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) { Tombol("PEMBANTU", section == "helper") { onSectionChange("helper") } }
                Box(Modifier.weight(1f)) { Tombol("FILE", section == "files") { onSectionChange("files") } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) { Tombol("AUDIO", section == "audio") { onSectionChange("audio") } }
                Box(Modifier.weight(1f)) { Tombol("FPS MONITOR", section == "fps") { onSectionChange("fps") } }
            }
        }
        Crossfade(section, animationSpec = tween(240), label = "tools-section") { selected ->
            when (selected) {
                "files" -> FileCenterScreen()
                "audio" -> AudioEnhancerScreen(account, store, onAccountUpdated)
                "fps" -> FpsMonitorScreen()
                else -> ToolsAssistantScreen { onSectionChange("files") }
            }
        }
    }
}

@Composable
private fun FileCenterScreen() {
    val c = LocalContext.current
    var files by remember { mutableStateOf(FileCenterStore.list(c)) }
    var status by remember { mutableStateOf("File Center siap • ${files.size} file") }
    var selectedTree by remember { mutableStateOf(Engine.prefs(c).getString("file_center_tree", "").orEmpty()) }
    var downloadUrl by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var fileSearch by remember { mutableStateOf("") }
    var fileFilter by remember { mutableStateOf("ALL") }
    val visibleFiles = files.filter { entry ->
        val queryMatch = entry.name.contains(fileSearch, ignoreCase = true)
        val categoryMatch = when (fileFilter) {
            "ARCHIVE" -> entry.extension in setOf("zip", "jar", "mrpack", "mcpack", "mcaddon", "mcworld", "mctemplate", "mcworldtemplate", "7z", "rar", "tar", "gz", "tgz", "xz", "unitypackage", "assetbundle", "bundle", "pak", "pck")
            "SOURCE" -> entry.extension in setOf("java", "kt", "kts", "js", "mjs", "ts", "tsx", "jsx", "html", "htm", "css", "scss", "py", "pyw", "c", "h", "cpp", "hpp", "cs", "go", "rs", "lua", "sh", "bat", "gradle", "sql", "json", "xml", "yml", "yaml", "toml", "properties", "mcmeta", "mcfunction", "mcstructure", "shader", "glsl", "vert", "frag", "gd", "godot", "tscn", "tres", "res", "scn")
            "MEDIA" -> entry.extension in setOf("png", "jpg", "jpeg", "webp", "gif", "mp4", "mp3", "wav", "ogg", "gltf", "glb", "obj", "mtl", "fbx", "blend", "mca", "nbt", "schem", "schematic", "litematic", "res", "scn", "godot")
            else -> true
        }
        queryMatch && categoryMatch
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            status = "Mengimpor ${uris.size} file..."
            thread(name = "Kosmik-File-Import") {
                var added = 0
                var failed = 0
                uris.forEach { uri -> try { if (FileCenterStore.importUri(c, uri) != null) added++ else failed++ } catch (_: Throwable) { failed++ } }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    files = FileCenterStore.list(c)
                    status = "Import selesai • $added berhasil • $failed gagal"
                }
            }
        }
    }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                selectedTree = uri.toString()
                Engine.prefs(c).edit().putString("file_center_tree", selectedTree).apply()
                status = "Folder tujuan tersimpan"
            } catch (t: Throwable) { status = "Izin folder tidak dapat disimpan: ${t.message}" }
        }
    }

    Kartu("File Center • Penyimpanan Kosmik") {
        Text("Pusat file untuk arsip, addon game, shader, texture, model 3D, media, dokumen, dan source code. Unduhan HTTPS disimpan langsung di sini; file tidak dipasang atau dijalankan otomatis.", color = DIM, fontSize = 11.sp)
        Text("${files.size} file • ${formatBytes(files.sumOf { it.file.length() })} tersimpan", color = SILVER, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Tombol("+ IMPORT FILE", true) { importer.launch(arrayOf("*/*")) } }
            Box(Modifier.weight(1f)) { Tombol("PILIH FOLDER TUJUAN") { treePicker.launch(null) } }
        }
        Text("Tujuan: ${if (selectedTree.isBlank()) "belum dipilih" else "folder perangkat tersambung"}", color = DIM, fontSize = 10.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(value = downloadUrl, onValueChange = { downloadUrl = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Tautan unduhan HTTPS langsung") }, colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TX, unfocusedTextColor = TX, focusedBorderColor = SILVER, unfocusedBorderColor = Color(0xFF55585E),
                focusedLabelColor = SILVER, unfocusedLabelColor = DIM, cursorColor = SILVER))
        Tombol(if (downloading) "MENGUNDUH..." else "DOWNLOAD KE FILE CENTER") {
            if (!downloading && downloadUrl.isNotBlank()) {
                downloading = true; status = "Mengunduh file ke penyimpanan Kosmik..."
                downloadProgress = null
                thread(name = "Kosmik-Direct-Download") {
                    val result = try {
                        FileCenterStore.downloadDirect(c, downloadUrl) { copied, total ->
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                downloadProgress = if (total > 0L) (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                                status = if (total > 0L) "Mengunduh ${(copied * 100L / total).coerceIn(0, 100)}% • ${formatBytes(copied)}" else "Mengunduh ${formatBytes(copied)}"
                            }
                        } to null
                    } catch (t: Throwable) { null to (t.message ?: "Download gagal") }
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        downloading = false
                        files = FileCenterStore.list(c)
                        status = if (result.first != null) "Tersimpan: ${result.first!!.name}" else "Download gagal: ${result.second}"
                        downloadProgress = if (result.first != null) 1f else null
                    }
                }
            } else if (downloadUrl.isBlank()) status = "Tempel tautan HTTPS langsung terlebih dahulu."
        }
        if (downloading) {
            if (downloadProgress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = downloadProgress ?: 0f, modifier = Modifier.fillMaxWidth())
        }
        Text(status, color = TX, fontSize = 11.sp)
        Tombol("REFRESH FILE", false) { files = FileCenterStore.list(c); status = "Daftar diperbarui • ${files.size} file" }
    }

    if (files.isEmpty()) {
        Kartu("Belum ada file") {
            Text("Tekan IMPORT FILE untuk memasukkan arsip, addon, shader, texture, model 3D, media, dokumen, atau source code. Unduhan langsung bisa memakai tautan HTTPS yang berakhir dengan ekstensi file yang didukung.", color = DIM, fontSize = 12.sp)
        }
    } else {
        Kartu("Koleksi File (${visibleFiles.size}/${files.size})") {
            OutlinedTextField(value = fileSearch, onValueChange = { fileSearch = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Cari nama file / source...") }, colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TX, unfocusedTextColor = TX, focusedBorderColor = SILVER, unfocusedBorderColor = Color(0xFF55585E),
                    focusedLabelColor = SILVER, unfocusedLabelColor = DIM, cursorColor = SILVER))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("ALL" to "SEMUA", "ARCHIVE" to "ARSIP", "SOURCE" to "SOURCE", "MEDIA" to "MEDIA").forEach { (key, label) ->
                    Box(Modifier.weight(1f)) { Tombol(label, fileFilter == key) { fileFilter = key } }
                }
            }
            if (visibleFiles.isEmpty()) Text("Tidak ada file yang cocok dengan filter ini.", color = DIM, fontSize = 11.sp)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(visibleFiles, key = { it.file.absolutePath }) { entry ->
                    val ext = entry.extension.ifBlank { "FILE" }.uppercase(Locale.ROOT)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF222327)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF34363B)), contentAlignment = Alignment.Center) {
                            Text(fileGlyph(entry.extension), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                        }
                        Column(Modifier.weight(1f).padding(start = 9.dp)) {
                            Text(entry.name, color = TX, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 2)
                            Text("$ext • ${formatBytes(entry.file.length())}", color = DIM, fontSize = 9.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            TextButton(onClick = { try { FileCenterStore.share(c, entry.file) } catch (t: Throwable) { status = "Tidak dapat membuka file: ${t.message}" } }) { Text(if (entry.extension in setOf("mcpack", "mcaddon", "mcworld")) "BUKA / IMPOR" else "BUKA", color = Color.White, fontSize = 10.sp) }
                            if (entry.extension in setOf("zip", "mrpack", "mcpack", "mcaddon", "mcworld", "mctemplate", "mcworldtemplate")) {
                                TextButton(onClick = {
                                    status = "Mengekstrak ${entry.name}..."
                                    thread {
                                        val message = try { "Diekstrak ke ${FileCenterStore.extract(c, entry.file).name}" } catch (t: Throwable) { "Ekstrak gagal: ${t.message}" }
                                        android.os.Handler(android.os.Looper.getMainLooper()).post { files = FileCenterStore.list(c); status = message }
                                    }
                                }) { Text("EKSTRAK", color = Color(0xFFE3E5E8), fontSize = 9.sp) }
                            }
                            if (selectedTree.isNotBlank()) TextButton(onClick = {
                                status = "Menyalin ${entry.name}..."
                                thread(name = "Kosmik-File-Copy") {
                                    val copied = FileCenterStore.copyToTree(c, entry.file, Uri.parse(selectedTree))
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        status = if (copied) "Disalin ke folder tujuan" else "Gagal menyalin file"
                                    }
                                }
                            }) { Text("SALIN", color = Color(0xFFE3E5E8), fontSize = 9.sp) }
                            TextButton(onClick = { if (FileCenterStore.delete(c, entry.file)) { files = FileCenterStore.list(c); status = "File dihapus" } else status = "Tidak dapat menghapus file" }) {
                                Text("HAPUS", color = Color(0xFFFF8998), fontSize = 9.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun fileGlyph(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
    "zip", "mrpack" -> "ZIP"
    "7z" -> "7Z"
    "rar" -> "RAR"
    "jar" -> "JAR"
    "mcpack", "mcaddon", "mcworld", "mctemplate", "mcworldtemplate", "mca", "nbt" -> "MC"
    "schem", "schematic", "litematic" -> "BLD"
    "shader", "glsl", "vert", "frag" -> "FX"
    "gd", "godot", "tscn", "tres", "res", "scn" -> "GOD"
    "java" -> "JVM"
    "kt", "kts" -> "KT"
    "js", "mjs" -> "JS"
    "ts", "tsx" -> "TS"
    "py" -> "PY"
    "png", "jpg", "jpeg", "webp", "gif" -> "IMG"
    "gltf", "glb", "obj", "fbx", "blend", "assetbundle", "unitypackage" -> "3D"
    "json" -> "{}"
    "xml", "html", "htm" -> "<>"
    else -> "FILE"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun ToolsAssistantScreen(onOpenFiles: () -> Unit) {
    val c = LocalContext.current
    var usageGranted by remember { mutableStateOf(UsageAccess.granted(c)) }
    var monitoring by remember { mutableStateOf(Engine.prefs(c).getBoolean("assist_monitoring", false)) }
    var autoProfileEnabled by remember { mutableStateOf(Engine.prefs(c).getBoolean("auto_profile_enabled", false)) }
    var detectedPackage by remember { mutableStateOf(Engine.prefs(c).getString("assist_detected_pkg", "").orEmpty()) }
    var rebuilt by remember { mutableStateOf(false) }
    var scanLine by remember { mutableStateOf("Menunggu izin deteksi game") }

    LaunchedEffect(Unit) {
        if (detectedPackage.isNotBlank()) {
            scanLine = "Memindai package dan profil game..."
            kotlinx.coroutines.delay(850)
            scanLine = "Scan Lu Sudah Siap Bang, Tinggal Gw Siapin Nih Fiturnya"
            kotlinx.coroutines.delay(700)
            rebuilt = true
        }
        while (true) {
            usageGranted = UsageAccess.granted(c)
            monitoring = Engine.prefs(c).getBoolean("assist_monitoring", false)
            autoProfileEnabled = Engine.prefs(c).getBoolean("auto_profile_enabled", false)
            val nowPackage = Engine.prefs(c).getString("assist_detected_pkg", "").orEmpty()
            if (nowPackage != detectedPackage) {
                detectedPackage = nowPackage
                rebuilt = false
                if (nowPackage.isNotBlank()) {
                    scanLine = "Memindai package dan profil game..."
                    kotlinx.coroutines.delay(850)
                    scanLine = "Scan Lu Sudah Siap Bang, Tinggal Gw Siapin Nih Fiturnya"
                    kotlinx.coroutines.delay(700)
                    rebuilt = true
                } else {
                    scanLine = if (monitoring) "Pemantau aktif • buka game untuk pemindaian" else "Pemantau belum aktif"
                }
            }
            kotlinx.coroutines.delay(900)
        }
    }

    Kartu("TOOLS PEMBANTU • AUTO GAME SCAN") {
        Text("Tools Pembantu membaca aplikasi game yang sedang berada di depan. Android meminta izin Usage Access agar package game dapat dideteksi.", color = DIM, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(if (usageGranted && monitoring) Color(0xFF4FE3A0) else Color(0xFFFFB85C), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(when { !usageGranted -> "Usage Access belum diizinkan"; monitoring -> "Pemantau game aktif"; else -> "Izin tersedia • pemantau belum dinyalakan" }, color = TX, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        if (!usageGranted) {
            Tombol("BUKA IZIN USAGE ACCESS", true) {
                try { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_: Throwable) { scanLine = "Buka Pengaturan Android > Akses penggunaan aplikasi." }
            }
        } else if (!monitoring) {
            Tombol("AKTIFKAN AUTO DETECT", true) {
                try {
                    c.startForegroundService(Intent(c, GameAssistMonitorService::class.java))
                    Engine.prefs(c).edit().putBoolean("assist_monitoring", true).apply()
                    monitoring = true
                    scanLine = "Pemantau aktif • buka game untuk mulai scan"
                } catch (t: Throwable) { scanLine = "Gagal memulai pemantau: ${t.message}" }
            }
        } else {
            Tombol("MATIKAN AUTO DETECT") {
                c.stopService(Intent(c, GameAssistMonitorService::class.java))
                Engine.prefs(c).edit()
                    .putBoolean("assist_monitoring", false)
                    .putBoolean("auto_profile_enabled", false)
                    .putString("assist_detected_pkg", "")
                    .putString("auto_profile_last_applied_pkg", "")
                    .apply()
                monitoring = false; autoProfileEnabled = false; detectedPackage = ""; rebuilt = false
                scanLine = "Pemantau dan Auto Profile dimatikan"
            }
        }
        Text(scanLine, color = Color(0xFFE5E7EB), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text("Pemantauan memakai notifikasi foreground Android dan bisa dihentikan kapan saja.", color = DIM, fontSize = 10.sp)
    }

    Kartu("AUTO PROFILE • PER GAME") {
        Text("Saat game terdeteksi, Kosmik menerapkan mode performa terakhir yang tersimpan untuk package game tersebut. Pilihan profil tetap diatur dari tab Game.", color = DIM, fontSize = 11.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (autoProfileEnabled) "AUTO PROFILE AKTIF" else "AUTO PROFILE NONAKTIF", color = TX, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text("Memerlukan Usage Access, pemantau game, dan izin Shizuku untuk menerapkan perubahan.", color = DIM, fontSize = 9.sp)
            }
            Switch(
                checked = autoProfileEnabled,
                onCheckedChange = { enabled ->
                    if (enabled && !UsageAccess.granted(c)) {
                        scanLine = "Izinkan Usage Access terlebih dahulu, lalu aktifkan Auto Profile lagi."
                        try { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        catch (_: Throwable) { scanLine = "Buka Pengaturan Android > Akses penggunaan aplikasi." }
                    } else if (enabled) {
                        try {
                            if (!Engine.prefs(c).getBoolean("assist_monitoring", false)) {
                                c.startForegroundService(Intent(c, GameAssistMonitorService::class.java))
                                Engine.prefs(c).edit().putBoolean("assist_monitoring", true).apply()
                                monitoring = true
                            }
                            Engine.prefs(c).edit().putBoolean("auto_profile_enabled", true).apply()
                            autoProfileEnabled = true
                            scanLine = if (Engine.ready()) "Auto Profile aktif • menunggu game berikutnya atau deteksi baru."
                                else "Auto Profile tersimpan • Shizuku perlu aktif agar profil diterapkan."
                        } catch (t: Throwable) {
                            Engine.prefs(c).edit().putBoolean("auto_profile_enabled", false).apply()
                            autoProfileEnabled = false
                            scanLine = "Auto Profile gagal dimulai: ${t.message}"
                        }
                    } else {
                        Engine.prefs(c).edit()
                            .putBoolean("auto_profile_enabled", false)
                            .putString("auto_profile_last_applied_pkg", "")
                            .apply()
                        autoProfileEnabled = false
                        scanLine = "Auto Profile dimatikan. Auto Detect tetap berjalan sesuai pengaturannya."
                    }
                }
            )
        }
        val detectedMode = if (detectedPackage.isBlank()) null else {
            Engine.modes[Engine.prefs(c).getInt("mode_$detectedPackage", Engine.prefs(c).getInt("mode", 1)).coerceIn(0, Engine.modes.lastIndex)]
        }
        if (detectedMode != null) {
            Text("Game terdeteksi: ${gameLabel(c, detectedPackage)}", color = TX, fontSize = 10.sp)
            Text("Profil tersimpan: ${detectedMode.nama}", color = SILVER, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }

    val profile = remember(detectedPackage) { if (detectedPackage.isBlank()) null else buildGameProfile(c, detectedPackage) }
    AnimatedVisibility(visible = profile != null, enter = androidx.compose.animation.fadeIn(tween(350)) + androidx.compose.animation.expandVertically(tween(450, easing = FastOutSlowInEasing))) {
        if (profile != null) {
            val scale by animateFloatAsState(if (rebuilt) 1f else 0.985f, tween(450), label = "assistant-rebuild")
            Column(Modifier.fillMaxWidth().graphicsLayerScale(scale)) {
                Kartu("REBUILD • PROFIL GAME") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val icon = remember(profile.packageName) { profile.appIcon?.asImageBitmap() }
                        if (icon != null) Image(icon, null, Modifier.size(52.dp).clip(RoundedCornerShape(13.dp)))
                        Column(Modifier.weight(1f).padding(start = 11.dp)) {
                            Text(profile.title, color = TX, fontSize = 16.sp, fontWeight = FontWeight.Black)
                            Text(profile.packageName, color = DIM, fontSize = 9.sp)
                            Text(profile.installSource, color = Color(0xFFC7CBD1), fontSize = 9.sp)
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(if (rebuilt) "Profil bantuan sudah disesuaikan dengan game ini." else "REBUILD • menyiapkan menu bantuan...", color = Color(0xFFE6E8EC), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    if (profile.family.startsWith("minecraft")) MinecraftTools(profile, onOpenFiles)
                    else if (profile.family == "freefire") FreeFireTools(profile)
                    else if (profile.family == "mlbb") MlbbTools(profile)
                    else GenericGameTools(profile)
                }
            }
        }
    }

    if (profile == null) {
        Kartu("Belum ada game aktif") {
            Text("Nyalakan Auto Detect, lalu buka game. Game yang sudah terpasang dan didukung akan memakai ikon aplikasi aslinya.", color = DIM, fontSize = 11.sp)
            val saved = Engine.prefs(c).getString("pkg", "").orEmpty()
            if (saved.isNotBlank()) {
                val name = gameLabel(c, saved)
                Tombol("BUKA PROFIL GAME PILIHAN • $name") {
                    Engine.prefs(c).edit().putString("assist_detected_pkg", saved).apply()
                    detectedPackage = saved
                }
            }
        }
    }
}

private fun Modifier.graphicsLayerScale(scale: Float): Modifier = this.graphicsLayer {
    scaleX = scale
    scaleY = scale
    alpha = 0.85f + 0.15f * scale
}

@Composable
private fun MinecraftTools(profile: GameProfile, onOpenFiles: () -> Unit) {
    val c = LocalContext.current
    val javaEdition = profile.family == "minecraft_java"
    Kartu("MINECRAFT • ${if (javaEdition) "JAVA / LAUNCHER" else "BEDROCK / ANDROID"}") {
        Text("Pemeriksaan package: ${profile.buildHint} Sumber installer: ${profile.installSource}. Kosmik tidak menyebut aplikasi bajakan hanya dari package karena itu tidak cukup untuk membuktikannya.", color = DIM, fontSize = 10.sp)
        Spacer(Modifier.height(9.dp))
        Text("Lu mau jago build, bang? Klik Cari untuk melihat contoh rumah, bahan, jumlah resource, dan langkah pembuatannya.", color = DIM, fontSize = 11.sp)
        var showHouse by remember { mutableStateOf(false) }
        Tombol(if (showHouse) "SEMBUNYIKAN PANDUAN" else "CARI PANDUAN BUILD", true) { showHouse = !showHouse }
        AnimatedVisibility(showHouse) {
            Column(Modifier.fillMaxWidth()) {
                MinecraftHouseIllustration()
                Text("Rumah starter 5 × 7 blok • perkiraan bahan", color = TX, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                val materials = listOf("Oak planks" to "±86", "Cobblestone" to "±20", "Oak stairs" to "±24", "Glass panes" to "8", "Door" to "1", "Torch" to "4", "Crafting table" to "1", "Chest" to "1")
                materials.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        row.forEach { (name, amount) ->
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(Color(0xFF25272B)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(name, color = TX, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                Text(amount, color = Color(0xFFE5E7EB), fontWeight = FontWeight.Black, fontSize = 10.sp)
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(5.dp))
                }
                Text("Langkah: ratakan area 7 × 9; buat lantai 5 × 7; susun dinding 3 blok; sisakan pintu dan jendela; pasang kaca; buat atap miring dengan tangga; letakkan obor di dalam dan luar.", color = DIM, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (javaEdition) {
            ResourceSearchPanel()
        } else {
            Text("File .mcpack / .mcaddon / .mcworld dapat diimpor ke File Center lalu dikirim ke Minecraft. Untuk Bedrock, gunakan tautan unduhan langsung dari sumber yang kamu percaya; Kosmik tidak otomatis membuka browser atau menginstal add-on tanpa konfirmasi.", color = DIM, fontSize = 10.sp)
        }
        UniversalGameGuidePanel(profile.title, profile.packageName)
        Tombol("BUKA FILE CENTER") { onOpenFiles() }
    }
}

@Composable
private fun MinecraftHouseIllustration() {
    Canvas(Modifier.fillMaxWidth().height(152.dp).clip(RoundedCornerShape(15.dp)).background(Color(0xFF18212A))) {
        val unit = minOf(size.width / 16f, size.height / 8.6f)
        val floorY = size.height * 0.82f
        // Sky and distant block clouds.
        drawRect(Color(0xFFB6D6E9), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width, size.height))
        drawRect(Color(0xFFD8E7ED), androidx.compose.ui.geometry.Offset(unit, unit * 1.1f), androidx.compose.ui.geometry.Size(unit * 2f, unit * .7f))
        drawRect(Color(0xFFD8E7ED), androidx.compose.ui.geometry.Offset(unit * 2.2f, unit * .8f), androidx.compose.ui.geometry.Size(unit * 2f, unit * .7f))
        drawRect(Color(0xFFD8E7ED), androidx.compose.ui.geometry.Offset(unit * 11f, unit * 1.35f), androidx.compose.ui.geometry.Size(unit * 2.5f, unit * .6f))
        // Ground and centered house in pixel blocks.
        drawRect(Color(0xFF6D9B52), androidx.compose.ui.geometry.Offset(0f, floorY), androidx.compose.ui.geometry.Size(size.width, size.height - floorY))
        drawRect(Color(0xFF638A4A), androidx.compose.ui.geometry.Offset(0f, floorY + 10f), androidx.compose.ui.geometry.Size(size.width, size.height - floorY - 10f))
        val w = unit * 7.5f; val h = unit * 3.2f
        val x = (size.width - w) / 2f; val y = floorY - h
        drawRect(Color(0xFF9A663C), androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(w, h))
        for (r in 0..2) for (col in 0..6) {
            val shade = if ((r + col) % 2 == 0) Color(0xFFAD7948) else Color(0xFF966238)
            drawRect(shade, androidx.compose.ui.geometry.Offset(x + col * unit, y + r * unit), androidx.compose.ui.geometry.Size(unit - 1f, unit - 1f))
        }
        // Roof stepped silhouette.
        val roof = Path().apply {
            moveTo(x - unit * .8f, y + unit * .1f); lineTo(x + unit * .5f, y - unit * 1.35f)
            lineTo(x + w - unit * .5f, y - unit * 1.35f); lineTo(x + w + unit * .8f, y + unit * .1f)
            lineTo(x + w - unit * .1f, y + unit * .65f); lineTo(x + unit * .1f, y + unit * .65f); close()
        }
        drawPath(roof, Color(0xFF75412F))
        drawRect(Color(0xFF9D6044), androidx.compose.ui.geometry.Offset(x + unit, y - unit * 1.1f), androidx.compose.ui.geometry.Size(w - unit * 2, unit * .55f))
        // Windows + door.
        drawRect(Color(0xFF8FD0E8), androidx.compose.ui.geometry.Offset(x + unit, y + unit), androidx.compose.ui.geometry.Size(unit * 1.2f, unit * 1.15f))
        drawRect(Color(0xFF8FD0E8), androidx.compose.ui.geometry.Offset(x + w - unit * 2.2f, y + unit), androidx.compose.ui.geometry.Size(unit * 1.2f, unit * 1.15f))
        drawRect(Color(0xFF523321), androidx.compose.ui.geometry.Offset(x + w * .43f, y + h - unit * 1.8f), androidx.compose.ui.geometry.Size(unit * 1.2f, unit * 1.8f))
        drawRect(Color(0xFFE0C27B), androidx.compose.ui.geometry.Offset(x + w * .43f + unit, y + h - unit), androidx.compose.ui.geometry.Size(unit * .12f, unit * .12f))
        // Stone base.
        drawRect(Color(0xFF777B80), androidx.compose.ui.geometry.Offset(x, y + h - 4f), androidx.compose.ui.geometry.Size(w, unit * .45f))
        drawRect(Color(0xFF4B854A), androidx.compose.ui.geometry.Offset(x - unit, floorY), androidx.compose.ui.geometry.Size(w + unit * 2, unit * .15f))
    }
}

@Composable
private fun ResourceSearchPanel() {
    val c = LocalContext.current
    var query by remember { mutableStateOf("performance") }
    var type by remember { mutableStateOf("mod") }
    var searching by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Cari mod, shader, resource pack, atau modpack dari katalog Modrinth.") }
    val results = remember { mutableStateListOf<ModrinthProject>() }

    Kartu("MINECRAFT JAVA • RESOURCE SEARCH") {
        Text("Download masuk ke File Center. Cocokkan versi Minecraft dan loader (Fabric / Forge / NeoForge) sebelum memasang.", color = DIM, fontSize = 10.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("mod", "shader", "resourcepack", "modpack").forEach { value ->
                Box(Modifier.weight(1f)) { Tombol(when (value) { "resourcepack" -> "PACK"; else -> value.uppercase() }, type == value) { type = value } }
            }
        }
        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Nama mod / shader / pack") }, colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TX, unfocusedTextColor = TX, focusedBorderColor = SILVER, unfocusedBorderColor = Color(0xFF55585E),
                focusedLabelColor = SILVER, unfocusedLabelColor = DIM, cursorColor = SILVER))
        Tombol(if (searching) "MENCARI..." else "CARI RESOURCE", true) {
            if (query.isBlank()) message = "Masukkan kata pencarian dulu."
            else {
                searching = true; message = "Menghubungi katalog Modrinth..."; results.clear()
                ModrinthClient.search(query, type) { found, error ->
                    searching = false
                    if (error != null) message = "Pencarian gagal: $error"
                    else { results.clear(); results.addAll(found.orEmpty()); message = "Ditemukan ${results.size} project." }
                }
            }
        }
        Text(message, color = DIM, fontSize = 10.sp)
        results.forEach { item ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF25272B)).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                ProjectIcon(item, type)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(item.title, color = TX, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    Text("${item.author} • ${item.downloads} downloads", color = DIM, fontSize = 9.sp)
                    Text(item.summary, color = DIM, fontSize = 9.sp, maxLines = 2)
                }
                TextButton(onClick = {
                    message = "Mengunduh ${item.title}..."
                    ModrinthClient.download(item, onProgress = { copied, total ->
                        message = if (total > 0L) "Mengunduh ${(copied * 100L / total).coerceIn(0, 100)}% • ${formatBytes(copied)}" else "Mengunduh ${formatBytes(copied)}"
                    }, callback = { file, error ->
                        message = if (file != null) "Tersimpan di File Center: ${file.name}" else "Download gagal: $error"
                    })
                }) { Text("UNDUH", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun ProjectIcon(project: ModrinthProject, fallback: String) {
    var bitmap by remember(project.iconUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(project.iconUrl) {
        bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val uri = Uri.parse(project.iconUrl)
                val host = uri.host.orEmpty().lowercase(Locale.ROOT)
                if (uri.scheme == "https" && (host == "modrinth.com" || host.endsWith(".modrinth.com"))) {
                    val connection = (URL(project.iconUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 7000
                        readTimeout = 9000
                        instanceFollowRedirects = true
                    }
                    try {
                        val code = connection.responseCode
                        if (code in 200..299 && connection.contentLengthLong <= 5L * 1024L * 1024L) {
                            connection.inputStream.use { BitmapFactory.decodeStream(it) }
                        } else null
                    } finally { connection.disconnect() }
                } else null
            } catch (_: Throwable) { null }
        }
    }
    if (bitmap != null) {
        Image(bitmap!!.asImageBitmap(), null, Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)))
    } else {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF44474D)), contentAlignment = Alignment.Center) {
            Text(fallback.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun FreeFireTools(profile: GameProfile) {
    val c = LocalContext.current
    val names = listOf("General", "Red Dot", "2× Scope", "4× Scope", "Sniper Scope", "Free Look")
    val initial = listOf(92, 88, 82, 76, 50, 65)
    val values = remember { mutableStateListOf<Int>().apply { addAll(initial) } }
    Kartu("FREE FIRE • PRESET SENSITIVITAS") {
        Text("Ini titik awal contoh, bukan angka universal. Sensitivitas dipengaruhi ukuran layar, FPS, DPI, gaya kontrol, dan update game. Tools tidak mengubah pengaturan game otomatis.", color = DIM, fontSize = 10.sp)
        names.forEachIndexed { i, name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = TX, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text(values[i].toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            Slider(values[i].toFloat(), { values[i] = it.toInt() }, valueRange = 0f..100f)
        }
        Tombol("SALIN PRESET") {
            val text = names.indices.joinToString("\n") { "${names[it]}: ${values[it]}" }
            val clipboard = c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Kosmik Free Fire preset", text))
            Engine.say("Preset sensitivitas disalin")
        }
        Text("Pengaturan ini hanya preset awal di Kosmik; nilai game tidak ditimpa otomatis.", color = DIM, fontSize = 9.sp)
        UniversalGameGuidePanel(profile.title, profile.packageName)
    }
}

@Composable
private fun MlbbTools(profile: GameProfile) {
    val c = LocalContext.current
    var hero by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("Semua role") }
    Kartu("MOBILE LEGENDS • HERO BUILD") {
        Text("Masukkan nama hero. Pencarian panduan dibuka dengan kata kunci patch terbaru supaya item build dan emblem tidak memakai data patch lama.", color = DIM, fontSize = 10.sp)
        OutlinedTextField(value = hero, onValueChange = { hero = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Nama hero MLBB") }, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TX, unfocusedTextColor = TX,
                focusedBorderColor = SILVER, unfocusedBorderColor = Color(0xFF55585E), focusedLabelColor = SILVER, unfocusedLabelColor = DIM))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("Semua role", "Tank", "Fighter", "Assassin", "Mage", "Marksman", "Support").forEach { value ->
                Box(Modifier.weight(1f)) { Tombol(value, role == value) { role = value } }
            }
        }
        Text("Isi nama hero dan role sebagai topik panduan. Hasil dibaca langsung di panel Kosmik; cek patch dan tanggal artikel sebelum mengikuti rekomendasi.", color = DIM, fontSize = 10.sp)
        UniversalGameGuidePanel(profile.title, profile.packageName, "${hero.ifBlank { "hero" }} ${role} build")
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GenericGameTools(profile: GameProfile) {
    val c = LocalContext.current
    val genre = remember(profile.title, profile.packageName) { UniversalGameAssistant.genre(profile.title, profile.packageName) }
    Kartu("BANTUAN UNIVERSAL • ${profile.title.uppercase(Locale.ROOT)}") {
        Text("Game terdeteksi otomatis • $genre. Bantuan mengikuti jenis permainan, bukan hanya menu performa.", color = DIM, fontSize = 11.sp)
        UniversalGameAssistant.tips(profile.title, profile.packageName).forEachIndexed { index, tip ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF25272B)).padding(9.dp)) {
                Text("${index + 1}", color = SILVER, fontWeight = FontWeight.Black, fontSize = 12.sp)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(tip.title, color = TX, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Text(tip.detail, color = DIM, fontSize = 10.sp)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Engine.modes.forEach { mode -> Tombol(mode.nama) { Engine.applyMode(c, mode) } }
        }
        UniversalGameGuidePanel(profile.title, profile.packageName)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun UniversalGameGuidePanel(gameTitle: String, packageName: String, defaultTopic: String = "panduan pemula dan tips") {
    var query by remember(gameTitle, defaultTopic) { mutableStateOf(defaultTopic) }
    val quickTopics = remember(gameTitle, packageName) { UniversalGameAssistant.topicSuggestions(gameTitle, packageName) }
    var busy by remember { mutableStateOf(false) }
    var status by remember(gameTitle) { mutableStateOf("Cari panduan dari wiki game tanpa membuka browser.") }
    val entries = remember(gameTitle) { mutableStateListOf<GameGuidePage>() }
    Kartu("GAME GUIDE • PENCARIAN DALAM APLIKASI") {
        Text("${UniversalGameAssistant.genre(gameTitle, packageName)} • sumber wiki dibaca di dalam Kosmik. Ketersediaan artikel bergantung pada game dan wiki yang tersedia.", color = DIM, fontSize = 9.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            quickTopics.forEach { topic ->
                Tombol(topic, query == topic) { query = topic }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Panduan, karakter, map, misi, item...") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TX, unfocusedTextColor = TX, focusedBorderColor = SILVER,
                unfocusedBorderColor = Color(0xFF55585E), focusedLabelColor = SILVER,
                unfocusedLabelColor = DIM, cursorColor = SILVER
            )
        )
        Tombol(if (busy) "MENCARI PANDUAN..." else "CARI PANDUAN DI SINI", true) {
            if (query.isBlank()) status = "Isi topik yang ingin dicari dulu."
            else {
                busy = true
                status = "Mencari wiki game..."
                entries.clear()
                UniversalGameAssistant.search(gameTitle, query) { found, error ->
                    busy = false
                    if (error != null) status = error
                    else {
                        entries.clear()
                        entries.addAll(found.orEmpty())
                        status = "${entries.size} artikel ditemukan • ${entries.firstOrNull()?.source ?: "wiki"}"
                    }
                }
            }
        }
        Text(status, color = DIM, fontSize = 9.sp)
        entries.forEach { entry ->
            Column(Modifier.fillMaxWidth().padding(top = 5.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF25272B)).padding(9.dp)) {
                Text(entry.title, color = TX, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                Text(entry.extract, color = DIM, fontSize = 9.sp)
                Text("SUMBER: ${entry.source}", color = SILVER, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
