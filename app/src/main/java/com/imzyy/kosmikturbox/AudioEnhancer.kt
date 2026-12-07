package com.imzyy.kosmikturbox

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.BufferedWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class AudioTune(
    val name: String,
    val bass: Int,
    val vocal: Int,
    val treble: Int,
    val clarity: Int,
    val spatial: Int,
    val gain: Int
)

data class AudioUnlocks(
    val bass: Boolean = false,
    val vocal: Boolean = false,
    val treble: Boolean,
    val clarity: Boolean,
    val spatial: Boolean,
    val gain: Boolean,
    val fullBasic: Boolean = false
)

private val AUDIO_PRESETS = listOf(
    AudioTune("GAME", 62, 66, 58, 62, 35, 12),
    AudioTune("MUSIC", 70, 56, 72, 72, 58, 22),
    AudioTune("VOCAL", 42, 86, 62, 78, 12, 10),
    AudioTune("BASS", 92, 52, 48, 45, 30, 28),
    AudioTune("HARIAN", 52, 60, 58, 55, 22, 6)
)

/**
 * Owns a Shizuku-launched app_process worker. AudioEffect instances are created from
 * the authorized shell process so the app can test/claim global output control honestly.
 * The worker stays alive while the effect is active; the UI never reports success without
 * an APPLIED response from the worker.
 */
object AudioEnhancerEngine {
    private val lock = Any()
    @Volatile private var responses = LinkedBlockingQueue<String>()
    @Volatile private var worker: Process? = null
    @Volatile private var writer: BufferedWriter? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun startWorker(context: Context): String? {
        val existing = worker
        if (existing != null && existing.isAlive && writer != null) return null
        stopWorkerLocked()
        if (!Engine.ready()) return "Shizuku belum aktif atau izin Kosmik TurboX belum disetujui."

        val workerResponses = LinkedBlockingQueue<String>()
        responses = workerResponses
        val apkPath = context.applicationContext.applicationInfo.sourceDir
        val command = "export CLASSPATH=${shellQuote(apkPath)}; exec app_process /system/bin --nice-name=kosmik-audio com.imzyy.kosmikturbox.AudioEffectShell 2>&1"
        val process = Engine.proc(command) ?: return "Shizuku tidak bisa menjalankan worker AudioFX."
        worker = process
        writer = try { process.outputStream.bufferedWriter(Charsets.UTF_8) } catch (t: Throwable) {
            process.destroy()
            worker = null
            return "Tidak bisa membuka kanal AudioFX: ${t.message ?: "I/O error"}"
        }

        thread(name = "KosmikAudioFX-stdout", isDaemon = true) {
            try {
                process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line -> workerResponses.offer(line.take(600)) }
                }
            } catch (t: Throwable) {
                workerResponses.offer("ERROR|Worker AudioFX terputus: ${t.message ?: "I/O error"}")
            }
        }

        val ready = try { workerResponses.poll(6, TimeUnit.SECONDS) } catch (_: InterruptedException) { null }
        if (ready == null || !ready.startsWith("READY|")) {
            stopWorkerLocked()
            return "Worker Shizuku gagal dimulai${ready?.let { ": $it" } ?: ". Periksa kompatibilitas app_process pada ROM."}"
        }
        return ready
    }

    private fun sendLocked(context: Context, command: String): String {
        val start = startWorker(context)
        if (start != null && !start.startsWith("READY|")) return "ERROR|$start"
        responses.clear()
        return try {
            val output = writer ?: return "ERROR|Kanal AudioFX tidak tersedia."
            output.write(command)
            output.newLine()
            output.flush()
            responses.poll(7, TimeUnit.SECONDS) ?: "ERROR|AudioFX tidak merespons. Coba matikan efek lalu cek Shizuku kembali."
        } catch (t: Throwable) {
            stopWorkerLocked()
            "ERROR|${t.javaClass.simpleName}: ${t.message ?: "Gagal mengirim pengaturan"}"
        }
    }

    fun checkShizuku(context: Context, onResult: (String, Set<String>) -> Unit) {
        thread(name = "KosmikAudioCheck") {
            val result = synchronized(lock) { sendLocked(context, "CHECK") }
            val capabilities = if (result.startsWith("CHECK|")) {
                listOf("EQ", "BASS", "SPATIAL", "GAIN").filterTo(mutableSetOf()) { key ->
                    Regex("(?:^|[;|])\\s*$key=CONTROL(?:[;|]|$)").containsMatchIn(result)
                }
            } else emptySet()
            val message = when {
                result.startsWith("CHECK|") -> result.removePrefix("CHECK|")
                result.startsWith("ERROR|") -> result.removePrefix("ERROR|")
                else -> result
            }
            mainHandler.post { onResult(message, capabilities) }
        }
    }

    fun apply(context: Context, tune: AudioTune, access: AudioUnlocks, onStatus: (String) -> Unit) {
        val safeTune = tune.copy(
            bass = tune.bass.coerceIn(0, if (access.fullBasic || access.bass) 100 else 60),
            vocal = tune.vocal.coerceIn(0, if (access.fullBasic || access.vocal) 100 else 60),
            treble = if (access.treble) tune.treble.coerceIn(0, 100) else 50,
            clarity = if (access.clarity) tune.clarity.coerceIn(0, 100) else 50,
            spatial = if (access.spatial) tune.spatial.coerceIn(0, 100) else 0,
            gain = if (access.gain) tune.gain.coerceIn(0, 30) else 0
        )
        Engine.prefs(context).edit()
            .putInt("audio_bass", safeTune.bass)
            .putInt("audio_vocal", safeTune.vocal)
            .putInt("audio_treble", safeTune.treble)
            .putInt("audio_clarity", safeTune.clarity)
            .putInt("audio_spatial", safeTune.spatial)
            .putInt("audio_gain", safeTune.gain)
            .putString("audio_preset", safeTune.name)
            .apply()

        thread(name = "KosmikAudioApply") {
            val response = synchronized(lock) {
                val csv = "APPLY,${safeTune.bass},${safeTune.vocal},${safeTune.treble},${safeTune.clarity},${safeTune.spatial},${safeTune.gain}"
                sendLocked(context, csv)
            }
            val message = when {
                response.startsWith("APPLIED|") -> response.removePrefix("APPLIED|")
                response.startsWith("ERROR|") -> response.removePrefix("ERROR|")
                else -> response
            }
            mainHandler.post { onStatus(message) }
        }
    }

    fun disable(onStatus: (String) -> Unit) {
        thread(name = "KosmikAudioStop") {
            val response = synchronized(lock) {
                val current = worker
                if (current == null || !current.isAlive) {
                    stopWorkerLocked()
                    "Audio engine tidak sedang berjalan."
                } else {
                    val result = sendLockedForExisting("OFF")
                    stopWorkerLocked()
                    if (result.startsWith("OFF|")) result.removePrefix("OFF|") else result.removePrefix("ERROR|")
                }
            }
            mainHandler.post { onStatus(response) }
        }
    }

    private fun sendLockedForExisting(command: String): String {
        responses.clear()
        return try {
            val output = writer ?: return "ERROR|Kanal AudioFX tidak tersedia."
            output.write(command)
            output.newLine()
            output.flush()
            responses.poll(5, TimeUnit.SECONDS) ?: "ERROR|Worker AudioFX tidak merespons."
        } catch (t: Throwable) {
            "ERROR|${t.message ?: "I/O error"}"
        }
    }

    private fun stopWorkerLocked() {
        try { writer?.write("QUIT\n"); writer?.flush() } catch (_: Throwable) {}
        try { writer?.close() } catch (_: Throwable) {}
        writer = null
        try { worker?.destroy() } catch (_: Throwable) {}
        worker = null
        responses.clear()
    }

    fun savedTune(context: Context): AudioTune {
        val p = Engine.prefs(context)
        return AudioTune(
            name = p.getString("audio_preset", "HARIAN") ?: "HARIAN",
            bass = p.getInt("audio_bass", 52),
            vocal = p.getInt("audio_vocal", 60),
            treble = p.getInt("audio_treble", 58),
            clarity = p.getInt("audio_clarity", 55),
            spatial = p.getInt("audio_spatial", 22),
            gain = p.getInt("audio_gain", 6)
        )
    }

    fun preset(name: String): AudioTune = AUDIO_PRESETS.firstOrNull { it.name == name } ?: AUDIO_PRESETS.last()
}

@Composable
fun AudioEnhancerScreen(account: KosmikAccount, store: AccountStore, onAccountUpdated: (KosmikAccount) -> Unit) {
    val context = LocalContext.current
    val unlocks = AudioUnlocks(
        bass = store.hasFeature(account.username, FeatureIds.AUDIO_BASS),
        vocal = store.hasFeature(account.username, FeatureIds.AUDIO_VOCAL),
        treble = store.hasFeature(account.username, FeatureIds.AUDIO_TREBLE),
        clarity = store.hasFeature(account.username, FeatureIds.AUDIO_CLARITY),
        spatial = store.hasFeature(account.username, FeatureIds.AUDIO_SPATIAL),
        gain = store.hasFeature(account.username, FeatureIds.AUDIO_GAIN),
        fullBasic = account.isOwner
    )
    val initial = remember(account.username) { AudioEnhancerEngine.savedTune(context) }
    var preset by remember(account.username) { mutableStateOf(initial.name) }
    var bass by remember(account.username) { mutableFloatStateOf(initial.bass.toFloat()) }
    var vocal by remember(account.username) { mutableFloatStateOf(initial.vocal.toFloat()) }
    var treble by remember(account.username) { mutableFloatStateOf(initial.treble.toFloat()) }
    var clarity by remember(account.username) { mutableFloatStateOf(initial.clarity.toFloat()) }
    var spatial by remember(account.username) { mutableFloatStateOf(initial.spatial.toFloat()) }
    var gain by remember(account.username) { mutableFloatStateOf(initial.gain.toFloat()) }
    var status by remember { mutableStateOf("Aktifkan Shizuku, lalu cek akses global AudioFX.") }
    var testedCapabilities by remember(account.username) { mutableStateOf<Set<String>>(emptySet()) }
    var supportWasChecked by remember(account.username) { mutableStateOf(false) }

    Kartu("AUDIO ENHANCER • SHIZUKU GLOBAL STUDIO") {
        Text("💎 Saldo akun: ${if (account.isOwner) "∞" else account.diamonds}  •  Akses fitur dibeli satu per satu", color = SILVER, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Engine mencoba membuat Equalizer/BassBoost pada global output mix lewat proses Shizuku. Efek hanya dinyatakan aktif setelah sistem mengonfirmasi kontrolnya.", color = DIM, fontSize = 11.sp)
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                Tombol("CEK SHIZUKU AUDIO") {
                    status = "Memeriksa kontrol AudioFlinger dari proses Shizuku..."
                    supportWasChecked = false
                    testedCapabilities = emptySet()
                    AudioEnhancerEngine.checkShizuku(context) { message, capabilities ->
                        status = message
                        testedCapabilities = capabilities
                        supportWasChecked = true
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                Tombol("MATIKAN EFEK") {
                    status = "Melepas global audio effect..."
                    AudioEnhancerEngine.disable { status = it }
                }
            }
        }
        Text(status, color = Color(0xFFD5D8DD), fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }

    Kartu("PRESET SUARA") {
        listOf(AUDIO_PRESETS.take(3), AUDIO_PRESETS.drop(3)).forEach { rowProfiles ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowProfiles.forEach { profile ->
                    Box(Modifier.weight(1f)) {
                        Tombol(profile.name, preset == profile.name) {
                            preset = profile.name
                            bass = profile.bass.coerceAtMost(if (account.isOwner) 100 else 60).toFloat()
                            vocal = profile.vocal.coerceAtMost(if (account.isOwner) 100 else 60).toFloat()
                            treble = profile.treble.toFloat()
                            clarity = profile.clarity.toFloat()
                            spatial = profile.spatial.toFloat()
                            gain = profile.gain.coerceAtMost(30).toFloat()
                        }
                    }
                }
                repeat(3 - rowProfiles.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text("Preset mengisi nilai slider. Pengaturan terkunci tetap netral sampai dibuka dengan Diamond.", color = DIM, fontSize = 9.sp)
    }

    Kartu("BASIC SOUND • FREE") {
        AudioSlider("BASS", bass, { bass = it }, if (unlocks.bass || account.isOwner) 100f else 60f,
            if (unlocks.bass || account.isOwner) "Rentang bass penuh telah terbuka" else "Rentang dasar Member: 0–60")
        if (!unlocks.bass && !account.isOwner) {
            AudioFeatureUnlock(
                title = "BASS PRO • RANGE 0–100", hint = "Buka sisa rentang bass untuk tuning lebih luas.",
                featureId = FeatureIds.AUDIO_BASS, account = account, store = store,
                canBuy = supportWasChecked && "BASS" in testedCapabilities,
                onAccountUpdated = onAccountUpdated, onMessage = { status = it }
            )
        }
        AudioSlider("VOCAL", vocal, { vocal = it }, if (unlocks.vocal || account.isOwner) 100f else 60f,
            if (unlocks.vocal || account.isOwner) "Rentang vokal penuh telah terbuka" else "Rentang dasar Member: 0–60")
        if (!unlocks.vocal && !account.isOwner) {
            AudioFeatureUnlock(
                title = "VOCAL PRO • RANGE 0–100", hint = "Buka tuning vokal lanjutan melalui Equalizer.",
                featureId = FeatureIds.AUDIO_VOCAL, account = account, store = store,
                canBuy = supportWasChecked && "EQ" in testedCapabilities,
                onAccountUpdated = onAccountUpdated, onMessage = { status = it }
            )
        }
    }

    Kartu("AUDIO CUSTOM • BELI PER FITUR") {
        AudioFeatureControl(
            title = "TREBLE", hint = "Detail frekuensi tinggi", featureId = FeatureIds.AUDIO_TREBLE,
            unlocked = unlocks.treble || account.isOwner, value = treble, onValue = { treble = it }, max = 100f,
            account = account, store = store, onAccountUpdated = onAccountUpdated,
            canBuy = supportWasChecked && "EQ" in testedCapabilities, onMessage = { status = it }
        )
        AudioFeatureControl(
            title = "CLARITY", hint = "Presence dan kejernihan detail", featureId = FeatureIds.AUDIO_CLARITY,
            unlocked = unlocks.clarity || account.isOwner, value = clarity, onValue = { clarity = it }, max = 100f,
            account = account, store = store, onAccountUpdated = onAccountUpdated,
            canBuy = supportWasChecked && "EQ" in testedCapabilities, onMessage = { status = it }
        )
        AudioFeatureControl(
            title = "SPATIAL / VIRTUALIZER", hint = "Lebar ruang suara; hasil tergantung headset dan driver", featureId = FeatureIds.AUDIO_SPATIAL,
            unlocked = unlocks.spatial || account.isOwner, value = spatial, onValue = { spatial = it }, max = 100f,
            account = account, store = store, onAccountUpdated = onAccountUpdated,
            canBuy = supportWasChecked && "SPATIAL" in testedCapabilities, onMessage = { status = it }
        )
        AudioFeatureControl(
            title = "OUTPUT GAIN", hint = "Penguatan output dibatasi maksimal +3 dB", featureId = FeatureIds.AUDIO_GAIN,
            unlocked = unlocks.gain || account.isOwner, value = gain, onValue = { gain = it }, max = 30f,
            account = account, store = store, onAccountUpdated = onAccountUpdated,
            canBuy = supportWasChecked && "GAIN" in testedCapabilities, onMessage = { status = it }
        )
        Text("Setiap fitur dibeli satu kali untuk akun ini. Owner otomatis mendapat semua fitur. Harga berbeda sesuai fitur.", color = DIM, fontSize = 9.sp)
    }

    Kartu("APPLY • GLOBAL OUTPUT") {
        Tombol("TERAPKAN AUDIO KE SEMUA APP", true) {
            status = "Mengirim preset melalui Shizuku..."
            val tune = AudioTune(preset, bass.toInt(), vocal.toInt(), treble.toInt(), clarity.toInt(), spatial.toInt(), gain.toInt())
            AudioEnhancerEngine.apply(context, tune, unlocks) { status = it }
        }
        Text("Gunakan volume perangkat pada tingkat nyaman. Jika ROM menolak kendali global, status akan menjelaskan efek yang gagal; pembelian membuka kontrol UI, bukan menambah kemampuan hardware HP.", color = DIM, fontSize = 9.sp)
    }
}

@Composable
private fun AudioFeatureUnlock(
    title: String,
    hint: String,
    featureId: String,
    account: KosmikAccount,
    store: AccountStore,
    canBuy: Boolean,
    onAccountUpdated: (KosmikAccount) -> Unit,
    onMessage: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = SILVER, fontSize = 11.sp, fontWeight = FontWeight.Black)
            Text("${store.featurePrice(featureId)} 💎", color = Color(0xFFD8DCE2), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(hint, color = DIM, fontSize = 9.sp)
        Spacer(Modifier.height(4.dp))
        if (canBuy) {
            Tombol("BUKA $title • ${store.featurePrice(featureId)} 💎") {
                val result = store.unlockFeature(account.username, featureId)
                if (result.account != null) {
                    onAccountUpdated(result.account)
                    onMessage("$title berhasil dibuka. Tekan TERAPKAN AUDIO untuk mengaktifkan tuning.")
                } else onMessage(result.error ?: "Pembelian gagal.")
            }
        } else {
            Text("Pembelian tersedia setelah CEK SHIZUKU AUDIO mengonfirmasi efek terkait dapat digunakan.",
                color = Color(0xFFBFC3C9), fontSize = 9.sp)
        }
        Spacer(Modifier.height(7.dp))
    }
}

@Composable
private fun AudioFeatureControl(
    title: String,
    hint: String,
    featureId: String,
    unlocked: Boolean,
    value: Float,
    onValue: (Float) -> Unit,
    max: Float,
    account: KosmikAccount,
    store: AccountStore,
    onAccountUpdated: (KosmikAccount) -> Unit,
    canBuy: Boolean,
    onMessage: (String) -> Unit
) {
    if (unlocked) {
        AudioSlider(title, value, onValue, max, hint)
    } else {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, color = SILVER, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Text("${store.featurePrice(featureId)} 💎", color = Color(0xFFD8DCE2), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Text(hint, color = DIM, fontSize = 9.sp)
            Spacer(Modifier.height(4.dp))
            if (canBuy) {
                Tombol("BUKA $title • ${store.featurePrice(featureId)} 💎") {
                    val result = store.unlockFeature(account.username, featureId)
                    if (result.account != null) {
                        onAccountUpdated(result.account)
                        onMessage("$title berhasil dibuka. Tekan TERAPKAN AUDIO untuk mengaktifkannya.")
                    } else onMessage(result.error ?: "Pembelian gagal.")
                }
            } else {
                Text("Cek Shizuku Audio terlebih dahulu. Pembelian ditahan sampai perangkat mengonfirmasi efek ini didukung, supaya Diamond tidak terbuang.", color = Color(0xFFBFC3C9), fontSize = 9.sp)
            }
            Spacer(Modifier.height(7.dp))
        }
    }
}

@Composable
private fun AudioSlider(label: String, value: Float, onValue: (Float) -> Unit, max: Float, hint: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = SILVER, fontSize = 11.sp, fontWeight = FontWeight.Black)
            Text("${value.toInt()} / ${max.toInt()}", color = DIM, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Slider(value = value.coerceIn(0f, max), onValueChange = onValue, valueRange = 0f..max)
        Text(hint, color = DIM, fontSize = 9.sp)
    }
}
