package com.imzyy.kosmikturbox

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

internal data class RanzSoundCloudHit(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String,
    val sourceUrl: String,
    val previewUrl: String?,
    val durationMs: Long
)

internal data class RanzLyricsHit(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val lyrics: String,
    val synced: Boolean
)

/**
 * Kosmik Music's two user-selected endpoints. Both requests always send the text
 * through the `q` query parameter. Endpoint URLs and raw provider errors stay internal.
 */
internal object RanzzajaahMusicApi {
    private const val SOUNDCLOUD_ENDPOINT = "https://apii.ranzzajaah.my.id/api/search/soundcloud"
    private const val LYRICS_ENDPOINT = "https://apii.ranzzajaah.my.id/api/search/lyrics"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 18_000
    private const val MAX_MUSIC_RESULTS = 40
    private const val MAX_LYRICS_RESULTS = 20

    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "Kosmik-Ranz-Music").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    private fun encodedQuery(query: String): String = URLEncoder.encode(query.trim(), "UTF-8")

    private fun request(endpoint: String, query: String): String {
        require(query.isNotBlank())
        val address = "$endpoint?q=${encodedQuery(query)}"
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, text/plain;q=0.9, */*;q=0.8")
            setRequestProperty("User-Agent", "KosmikTurboX/1.5.52 Android")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                // Keep provider status and response bodies out of user-visible errors.
                throw IllegalStateException("provider_unavailable")
            }
            val stream = connection.inputStream
            return stream.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }
        } finally {
            connection.disconnect()
        }
    }

    fun searchSoundCloud(query: String, callback: (Result<List<RanzSoundCloudHit>>) -> Unit) {
        executor.execute {
            val result = runCatching {
                val body = request(SOUNDCLOUD_ENDPOINT, query)
                parseSoundCloud(body).take(MAX_MUSIC_RESULTS)
            }
            main.post { callback(result) }
        }
    }

    fun searchLyrics(query: String, callback: (Result<List<RanzLyricsHit>>) -> Unit) {
        executor.execute {
            val result = runCatching {
                val body = request(LYRICS_ENDPOINT, query)
                parseLyrics(body, query).take(MAX_LYRICS_RESULTS)
            }
            main.post { callback(result) }
        }
    }

    private fun parseSoundCloud(body: String): List<RanzSoundCloudHit> {
        val root = JSONTokener(body).nextValue()
        val candidates = ArrayList<JSONObject>()
        collectTrackObjects(root, candidates, 0)
        return candidates.mapNotNull(::parseTrack).distinctBy { it.key }
    }

    private fun collectTrackObjects(value: Any?, out: MutableList<JSONObject>, depth: Int) {
        if (depth > 10) return
        when (value) {
            is JSONArray -> for (index in 0 until value.length()) {
                collectTrackObjects(value.opt(index), out, depth + 1)
            }
            is JSONObject -> {
                if (looksLikeTrack(value)) out.add(value)
                val keys = value.keys()
                while (keys.hasNext()) {
                    val child = value.opt(keys.next())
                    if (child is JSONObject || child is JSONArray) collectTrackObjects(child, out, depth + 1)
                }
            }
        }
    }

    private fun attributes(item: JSONObject): JSONObject =
        item.optJSONObject("attributes") ?: item.optJSONObject("track") ?: item.optJSONObject("song") ?: item

    private fun stringAt(obj: JSONObject?, vararg keys: String): String? {
        if (obj == null) return null
        for (key in keys) {
            val value = obj.opt(key)
            val text = when (value) {
                is String -> value.trim()
                is Number -> value.toString()
                is JSONObject -> value.optString("name").takeIf { it.isNotBlank() }
                    ?: value.optString("username").takeIf { it.isNotBlank() }
                    ?: value.optString("url").takeIf { it.isNotBlank() }
                else -> null
            }
            if (!text.isNullOrBlank() && text != "null") return text
        }
        return null
    }

    private fun nestedName(obj: JSONObject?, key: String): String? {
        val nested = obj?.optJSONObject(key) ?: return null
        return stringAt(nested, "name", "title", "username", "label")
    }

    private fun firstString(item: JSONObject, attrs: JSONObject, vararg keys: String): String? =
        stringAt(attrs, *keys) ?: if (attrs !== item) stringAt(item, *keys) else null

    private fun looksLikeTrack(item: JSONObject): Boolean {
        val attrs = attributes(item)
        val title = firstString(item, attrs, "title", "name", "trackName", "track_name", "songTitle", "song_title")
        if (title.isNullOrBlank()) return false
        val artist = firstString(item, attrs, "artist", "artistName", "artist_name", "uploader", "username", "creator", "author")
            ?: nestedName(attrs, "artist") ?: nestedName(item, "user")
        val hasLink = firstString(item, attrs, "permalink_url", "permalink", "sourceUrl", "source_url", "url", "href", "previewUrl", "preview_url", "preview", "sampleUrl", "sample_url") != null
        return artist != null || hasLink || firstString(item, attrs, "id", "trackId", "track_id") != null
    }

    private fun parseTrack(item: JSONObject): RanzSoundCloudHit? {
        val attrs = attributes(item)
        val title = firstString(item, attrs, "title", "name", "trackName", "track_name", "songTitle", "song_title")
            ?.takeIf { it.isNotBlank() } ?: return null
        val artist = firstString(item, attrs, "artistName", "artist_name", "artist", "uploader", "username", "creator", "author")
            ?: nestedName(attrs, "artist") ?: nestedName(item, "user") ?: nestedName(attrs, "owner") ?: "Unknown artist"
        val album = firstString(item, attrs, "albumName", "album_name", "album", "collectionName")
            ?: nestedName(attrs, "album").orEmpty()

        val preview = findPreviewUrl(item, attrs)
        val candidateLink = firstString(item, attrs, "permalink_url", "permalink", "webUrl", "web_url", "trackUrl", "track_url", "link", "href", "url")
        val sourceLink = candidateLink?.takeIf(::isSoundCloudLink).orEmpty()
        val artwork = findArtwork(item, attrs)
        val durationMs = findDurationMs(item, attrs)
        val id = firstString(item, attrs, "id", "trackId", "track_id", "urn").orEmpty()
        val key = id.ifBlank { sourceLink.ifBlank { "${title.lowercase()}::${artist.lowercase()}" } }

        return RanzSoundCloudHit(
            key = key,
            title = title,
            artist = artist,
            album = album,
            artworkUrl = artwork,
            sourceUrl = sourceLink,
            previewUrl = preview,
            durationMs = durationMs
        )
    }

    private fun findDurationMs(item: JSONObject, attrs: JSONObject): Long {
        val milliseconds = firstString(item, attrs, "duration_ms", "durationMs", "durationInMillis", "trackTimeMillis")?.toLongOrNull()
        if (milliseconds != null && milliseconds > 0) return milliseconds
        val raw = firstString(item, attrs, "duration", "length", "durationText").orEmpty()
        if (raw.contains(':')) {
            val parts = raw.split(':').mapNotNull { it.toLongOrNull() }
            if (parts.size >= 2) return (parts.reversed().foldIndexed(0L) { index, total, value ->
                total + value * when (index) { 0 -> 1L; 1 -> 60L; else -> 3600L }
            } * 1000L).coerceAtLeast(0L)
        }
        val numeric = raw.toLongOrNull() ?: return 0L
        if (numeric <= 0) return 0L
        return if (numeric < 1_000L) numeric * 1_000L else numeric
    }

    private fun findPreviewUrl(item: JSONObject, attrs: JSONObject): String? {
        val direct = firstString(item, attrs, "previewUrl", "preview_url", "preview", "sampleUrl", "sample_url", "audioPreview", "audio_preview")
        if (!direct.isNullOrBlank() && isHttpsUrl(direct)) return direct
        val previews = attrs.optJSONArray("previews") ?: item.optJSONArray("previews")
        if (previews != null) {
            for (index in 0 until previews.length()) {
                val entry = previews.optJSONObject(index)
                val url = stringAt(entry, "url", "previewUrl", "preview_url")
                if (!url.isNullOrBlank() && isHttpsUrl(url)) return url
            }
        }
        return null
    }

    private fun findArtwork(item: JSONObject, attrs: JSONObject): String {
        val direct = firstString(item, attrs, "artworkUrl", "artwork_url", "image", "imageUrl", "image_url", "thumbnail", "thumbnailUrl", "thumbnail_url", "cover", "coverUrl", "cover_url")
        if (!direct.isNullOrBlank() && isHttpsUrl(direct)) return direct
        val artwork = attrs.optJSONObject("artwork") ?: item.optJSONObject("artwork")
        val url = stringAt(artwork, "url", "src")
        return url.orEmpty().replace("{w}", "500").replace("{h}", "500").takeIf(::isHttpsUrl).orEmpty()
    }

    private fun isHttpsUrl(value: String): Boolean = value.startsWith("https://", ignoreCase = true)

    private fun isSoundCloudLink(value: String): Boolean {
        if (!isHttpsUrl(value)) return false
        val host = runCatching { URL(value).host.lowercase() }.getOrNull() ?: return false
        return host == "soundcloud.com" || host.endsWith(".soundcloud.com")
    }

    private fun parseLyrics(body: String, query: String): List<RanzLyricsHit> {
        val root: Any? = runCatching { JSONTokener(body).nextValue() }.getOrElse { body }
        val out = ArrayList<RanzLyricsHit>()
        collectLyrics(root, null, query, out, 0)
        if (out.isEmpty() && root is String && isLikelyLyrics(root)) {
            out.add(makeLyricsHit(query, "", "", root))
        }
        return out.distinctBy { it.key }
    }

    private fun collectLyrics(
        value: Any?,
        parentKey: String?,
        query: String,
        out: MutableList<RanzLyricsHit>,
        depth: Int
    ) {
        if (depth > 10) return
        when (value) {
            is JSONObject -> {
                val title = stringAt(value, "title", "trackName", "track_name", "song", "songName", "name") ?: query
                val artist = stringAt(value, "artist", "artistName", "artist_name", "author", "singer", "creator").orEmpty()
                val album = stringAt(value, "album", "albumName", "album_name").orEmpty()
                val lyrics = findLyricsText(value)
                if (!lyrics.isNullOrBlank() && isLikelyLyrics(lyrics)) {
                    out.add(makeLyricsHit(title, artist, album, lyrics))
                }
                val keys = value.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = value.opt(key)
                    if (child is JSONObject || child is JSONArray) {
                        collectLyrics(child, key, query, out, depth + 1)
                    } else if (child is String && (isLyricsContainerKey(key) || key.equals("result", true) || key.equals("data", true)) && isLikelyLyrics(child)) {
                        out.add(makeLyricsHit(title, artist, album, child))
                    }
                }
            }
            is JSONArray -> {
                val joinedLines = if (isPlainLyricsLineArray(value, parentKey)) {
                    arrayOfStringsOrLines(value)
                } else null
                if (!joinedLines.isNullOrBlank() && isLikelyLyrics(joinedLines)) {
                    out.add(makeLyricsHit(query, "", "", joinedLines))
                    return
                }
                for (index in 0 until value.length()) {
                    val child = value.opt(index)
                    if (child is JSONObject || child is JSONArray) {
                        collectLyrics(child, parentKey, query, out, depth + 1)
                    } else if (child is String && isLyricsContainerKey(parentKey.orEmpty()) && isLikelyLyrics(child)) {
                        out.add(makeLyricsHit(query, "", "", child))
                    }
                }
            }
            is String -> {
                val allowedContainer = isLyricsContainerKey(parentKey.orEmpty()) || parentKey.equals("result", true) || parentKey.equals("data", true)
                if (allowedContainer && isLikelyLyrics(value)) out.add(makeLyricsHit(query, "", "", value))
            }
        }
    }

    private fun findLyricsText(item: JSONObject): String? {
        val keys = arrayOf("lyrics", "lyric", "lirik", "text", "content", "plainLyrics", "plain_lyrics", "syncedLyrics", "synced_lyrics")
        for (key in keys) {
            val value = item.opt(key)
            when (value) {
                is String -> if (isLikelyLyrics(value)) return value.trim()
                is JSONArray -> arrayOfStringsOrLines(value)?.let { if (isLikelyLyrics(it)) return it }
            }
        }
        return null
    }


    private fun isPlainLyricsLineArray(array: JSONArray, parentKey: String?): Boolean {
        if (array.length() == 0) return false
        if (isLyricsContainerKey(parentKey.orEmpty())) return true
        if (parentKey != null && !parentKey.equals("result", true) && !parentKey.equals("data", true)) return false
        for (index in 0 until array.length()) {
            when (val value = array.opt(index)) {
                is String -> Unit
                is JSONObject -> {
                    val hasLine = stringAt(value, "text", "line", "lyrics", "lyric", "lirik") != null
                    val hasTrackMeta = stringAt(value, "title", "trackName", "track_name", "songName", "artist", "artistName", "artist_name") != null
                    if (!hasLine || hasTrackMeta) return false
                }
                else -> return false
            }
        }
        return true
    }

    private fun arrayOfStringsOrLines(array: JSONArray): String? {
        val lines = ArrayList<String>()
        for (index in 0 until array.length()) {
            when (val value = array.opt(index)) {
                is String -> if (value.isNotBlank()) lines.add(value.trim())
                is JSONObject -> {
                    val text = stringAt(value, "text", "line", "lyrics", "lyric", "lirik") ?: continue
                    val time = firstTimeValue(value)
                    lines.add(if (time != null) "[$time]$text" else text)
                }
            }
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun firstTimeValue(item: JSONObject): String? {
        val raw = stringAt(item, "timestamp", "time", "start", "startTime", "start_time") ?: return null
        if (raw.startsWith("[")) return raw.removePrefix("[").removeSuffix("]")
        val numeric = raw.toLongOrNull() ?: return raw.takeIf { it.contains(':') }
        val millis = if (numeric < 10_000L) numeric * 1_000L else numeric
        val minutes = millis / 60_000L
        val seconds = (millis % 60_000L) / 1_000L
        val centiseconds = (millis % 1_000L) / 10L
        return "%02d:%02d.%02d".format(java.util.Locale.US, minutes, seconds, centiseconds)
    }

    private fun isLyricsContainerKey(key: String): Boolean = key.lowercase() in setOf(
        "lyrics", "lyric", "lirik", "text", "content", "plainlyrics", "plain_lyrics", "syncedlyrics", "synced_lyrics"
    )

    private fun isLikelyLyrics(text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.length < 8) return false
        val lower = cleaned.lowercase()
        if (lower in setOf("success", "ok", "not found", "no lyrics", "lyrics not found", "error") ||
            lower.contains("lyrics not found") || lower.contains("no lyrics found") || lower.contains("not found") ||
            lower.startsWith("error:") || lower.startsWith("failed:")) return false
        return cleaned.contains('\n') || cleaned.any(Char::isWhitespace) || cleaned.length >= 24
    }

    private fun makeLyricsHit(title: String, artist: String, album: String, lyrics: String): RanzLyricsHit {
        val normalizedTitle = title.ifBlank { "Lyrics result" }
        val normalizedLyrics = lyrics.trim()
        val synced = Regex("\\[\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?]").containsMatchIn(normalizedLyrics)
        val key = "${normalizedTitle.lowercase()}::${artist.lowercase()}::${normalizedLyrics.hashCode()}"
        return RanzLyricsHit(key, normalizedTitle, artist, album, normalizedLyrics, synced)
    }
}
