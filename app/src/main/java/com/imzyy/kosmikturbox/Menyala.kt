package com.imzyy.kosmikturbox

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.media.ToneGenerator
import android.media.AudioManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

private data class MenyalaGameTime(val packageName: String, val label: String, val millis: Long)
private data class MenyalaSnapshot(val todayMillis: Long, val periodGames: List<MenyalaGameTime>, val evolutionMillis: Long)

private fun hasMenyalaUsageAccess(context: Context): Boolean = try {
    val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    } else {
        @Suppress("DEPRECATION")
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    }
    mode == AppOpsManager.MODE_ALLOWED
} catch (_: Throwable) { false }

private fun dayStartMillis(now: Long): Long = Calendar.getInstance().apply {
    timeInMillis = now
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun periodStartMillis(now: Long, period: String): Long = Calendar.getInstance().apply {
    timeInMillis = now
    when (period) {
        "Menit" -> add(Calendar.MINUTE, -1)
        "Jam" -> add(Calendar.HOUR_OF_DAY, -1)
        "Minggu" -> add(Calendar.DAY_OF_YEAR, -6)
        "Bulan" -> add(Calendar.MONTH, -1)
        "Tahun" -> add(Calendar.YEAR, -1)
        else -> { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    }
}.timeInMillis

private fun readMenyalaUsage(context: Context, period: String): MenyalaSnapshot {
    val manager = context.getSystemService(UsageStatsManager::class.java)
        ?: return MenyalaSnapshot(0L, emptyList(), 0L)
    val now = System.currentTimeMillis()
    val todayStart = dayStartMillis(now)
    fun query(start: Long): List<MenyalaGameTime> {
        val stats = try { manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now) } catch (_: Throwable) { null }
            ?: return emptyList()
        return stats.asSequence()
            .filter { it.totalTimeInForeground > 0L && Engine.isGamePackage(context, it.packageName) }
            .groupBy { it.packageName }
            .mapNotNull { (pkg, rows) ->
                val total = rows.sumOf { it.totalTimeInForeground }
                if (total <= 0L) null else {
                    val label = try {
                        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
                    } catch (_: Throwable) { pkg }
                    MenyalaGameTime(pkg, label, total)
                }
            }.sortedByDescending { it.millis }
    }
    val today = query(todayStart)
    val selected = if (period == "Hari") today else query(periodStartMillis(now, period))
    // Cosmetic evolution earns at most 30 minutes of progress per calendar day.
    // Raw session history remains visible separately; long sessions do not accelerate the rank.
    val yearStart = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -365) }.timeInMillis
    val yearlyStats = try {
        manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, yearStart, now) ?: emptyList()
    } catch (_: Throwable) { emptyList() }
    val yearlyRows = yearlyStats.filter { it.totalTimeInForeground > 0L && Engine.isGamePackage(context, it.packageName) }
    val evolution = yearlyRows.groupBy { dayStartMillis(it.lastTimeUsed) }.values.sumOf { dayRows ->
        dayRows.sumOf { it.totalTimeInForeground }.coerceAtMost(30L * 60_000L)
    }
    return MenyalaSnapshot(today.sumOf { it.millis }, selected, evolution)
}

private fun formatPlayTime(millis: Long): String {
    val minutes = (millis / 60_000L).coerceAtLeast(0)
    val years = minutes / 525_600
    val months = (minutes % 525_600) / 43_800
    val weeks = (minutes % 43_800) / 10_080
    val days = (minutes % 10_080) / 1_440
    val hours = (minutes % 1_440) / 60
    val mins = minutes % 60
    return when {
        years > 0 -> "${years} th ${months} bln"
        months > 0 -> "${months} bln ${days} hr"
        weeks > 0 -> "${weeks} mgg ${days} hr"
        days > 0 -> "${days} hr ${hours} jam"
        hours > 0 -> "${hours} jam ${mins} mnt"
        else -> "${mins} menit"
    }
}

private fun menyalaStage(creditedMillis: Long): Int = when {
    creditedMillis >= 4L * 60L * 60_000L -> 3
    creditedMillis >= 90L * 60_000L -> 2
    creditedMillis >= 30L * 60_000L -> 1
    else -> 0
}

@Composable
fun MenyalaPage() {
    val context = LocalContext.current
    val prefs = remember { Engine.prefs(context) }
    var access by remember { mutableStateOf(hasMenyalaUsageAccess(context)) }
    var period by remember { mutableStateOf("Hari") }
    var refresh by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf(MenyalaSnapshot(0L, emptyList(), 0L)) }
    var sound by remember { mutableStateOf(prefs.getBoolean("menyala_sound", true)) }
    var showIntro by remember { mutableStateOf(!prefs.getBoolean("menyala_intro_seen", false)) }
    var introText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(refresh, period, access) {
        access = hasMenyalaUsageAccess(context)
        if (access) {
            loading = true
            snapshot = withContext(Dispatchers.IO) { readMenyalaUsage(context, period) }
            loading = false
        }
    }

    // Update once per minute only while the Menyala page is visible.
    LaunchedEffect(access) {
        if (access) while (true) {
            delay(60_000L)
            refresh++
        }
    }

    val soundEnabled by rememberUpdatedState(sound)
    LaunchedEffect(showIntro) {
        if (showIntro) {
            val lines = listOf(
                "Selamat datang, cuy!",
                "Ini menu Menyala, ya Boy/Girl!",
                "Lu bisa lihat riwayat game dan animasi progress di sini.",
                "Progress kosmetik dibatasi santai. Jangan lupa rehat, ya!"
            )
            val tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 48) } catch (_: Throwable) { null }
            try {
                for (line in lines) {
                    introText = ""
                    if (soundEnabled) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 45)
                    for (i in 1..line.length) {
                        if (!showIntro) return@LaunchedEffect
                        introText = line.take(i)
                        delay(28)
                    }
                    delay(650)
                }
                introText = ""
                showIntro = false
                prefs.edit().putBoolean("menyala_intro_seen", true).apply()
            } finally { try { tone?.release() } catch (_: Throwable) {} }
        }
    }

    val todayMinutes = snapshot.todayMillis / 60_000L
    val visualMinutes = todayMinutes.coerceAtMost(30L)
    val stage = menyalaStage(snapshot.evolutionMillis)
    var lastStage by remember { mutableIntStateOf(stage) }
    LaunchedEffect(stage, sound) {
        if (stage != lastStage && sound) {
            val tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55) } catch (_: Throwable) { null }
            try { tone?.startTone(if (stage == 3) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP, 170) }
            finally { delay(190); try { tone?.release() } catch (_: Throwable) {} }
        }
        lastStage = stage
    }

    Kartu("MENYALA • GAME ACTIVITY") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Progress visual game lu", color = TX, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
                Text("Riwayat lokal • bukan kompetisi", color = DIM, fontSize = 10.sp)
            }
            Tombol(if (sound) "SFX ON" else "SFX OFF", sound) {
                sound = !sound; prefs.edit().putBoolean("menyala_sound", sound).apply()
            }
        }
        if (showIntro) {
            Spacer(Modifier.height(10.dp))
            Text(introText.ifBlank { "Menyiapkan pesan..." }, color = Color.White, fontSize = 13.sp, minLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tombol("SKIP INTRO") {
                    showIntro = false; introText = ""
                    prefs.edit().putBoolean("menyala_intro_seen", true).apply()
                }
                Text("Animasi pembuka bisa dilewati kapan aja", color = DIM, fontSize = 9.sp)
            }
        }
    }

    if (!access) {
        Kartu("AKTIFKAN RIWAYAT GAME") {
            Text("Android perlu izin Usage Access supaya durasi game dan ikon game bisa dibaca. Izin ini hanya untuk statistik pemakaian.", color = DIM, fontSize = 11.sp)
            Tombol("BUKA PENGATURAN USAGE ACCESS", true) {
                try { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_: Throwable) {}
            }
            Tombol("CEK LAGI") { access = hasMenyalaUsageAccess(context); refresh++ }
        }
    } else {
        Kartu("EVOLUSI MENYALA") {
            val motion = rememberInfiniteTransition(label = "menyalaPulse")
            val pulse by motion.animateFloat(
                0.96f, 1.045f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
            val eruption by motion.animateFloat(
                0.15f, 1f, infiniteRepeatable(tween(720, delayMillis = 90), RepeatMode.Reverse), label = "eruption")
            val (stageName, caption) = when (stage) {
                0 -> "ICE CORE" to "Baru mulai • kristal masih dingin"
                1 -> "MELTING ICE" to "Es mulai mencair • progress bertambah pelan"
                2 -> "FLAME CORE" to "Api menyala • tetap atur waktu main"
                else -> "COSMIC VOLCANO" to "Gunung aktif • waktunya cek kondisi dan rehat"
            }
            Box(Modifier.fillMaxWidth().height(142.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(targetState = stage, label = "menyalaStage") { target ->
                    val symbol = when (target) { 0 -> "🧊"; 1 -> "💧"; 2 -> "🔥"; else -> "🌋" }
                    Text(symbol, fontSize = 76.sp, modifier = Modifier.graphicsLayer {
                        scaleX = pulse; scaleY = pulse
                        rotationZ = if (target == 3) (pulse - 1f) * 20f else 0f
                    })
                }
                when (stage) {
                    1 -> Text("﹏", color = Color(0xFFFFE4A6), fontSize = 28.sp,
                        modifier = Modifier.align(Alignment.BottomCenter).offset(y = (-12f * eruption).dp))
                    2 -> Text("✧  ·  ✧", color = Color(0xFFE6B45B), fontSize = 17.sp,
                        modifier = Modifier.align(Alignment.TopCenter).offset(y = (10f * (1f - eruption)).dp))
                    3 -> {
                        Text("✦", color = Color(0xFFFFD98B), fontSize = 20.sp,
                            modifier = Modifier.align(Alignment.TopStart).padding(start = 62.dp, top = 18.dp)
                                .graphicsLayer { translationY = -22f * eruption; scaleX = 0.7f + eruption * 0.6f; scaleY = 0.7f + eruption * 0.6f })
                        Text("✹", color = Color(0xFFB7792E), fontSize = 24.sp,
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 58.dp, top = 14.dp)
                                .graphicsLayer { translationY = -28f * eruption; rotationZ = 40f * eruption; scaleX = eruption; scaleY = eruption })
                        Text("✧", color = Color(0xFFFFE5B2), fontSize = 18.sp,
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 75.dp, bottom = 16.dp)
                                .graphicsLayer { translationY = 20f * eruption; alpha = 1f - eruption * 0.35f })
                    }
                }
            }
            Text(stageName, color = TX, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
            Text(caption, color = DIM, fontSize = 10.sp)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Progress hari ini", color = DIM, fontSize = 10.sp)
                Text("${visualMinutes.coerceAtMost(30)} / 30 menit", color = TX, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
            Box(Modifier.fillMaxWidth().height(9.dp).background(Color(0xFF303239), CircleShape)) {
                Box(Modifier.fillMaxWidth((visualMinutes / 30f).coerceIn(0f, 1f)).fillMaxHeight()
                    .background(Color(0xFFE6B45B), CircleShape))
            }
            Text("Total main hari ini: ${formatPlayTime(snapshot.todayMillis)}", color = DIM, fontSize = 9.sp)
            Text("Progress evolusi: ${formatPlayTime(snapshot.evolutionMillis)} • naik sedikit demi sedikit, maksimal 30 menit kredit sehari. Total riwayat tetap dicatat; tidak ada streak atau penalti kalau lu istirahat.", color = DIM, fontSize = 9.sp)
            Text("Statistik diperbarui otomatis tiap 1 menit selama halaman ini terbuka.", color = DIM, fontSize = 9.sp)
            if (todayMinutes >= 45) Text("Udah cukup lama hari ini. Rehat sebentar, minum, dan lanjut aktivitas lain dulu, ya.", color = Color(0xFFFFCF87), fontSize = 10.sp)
        }

        Kartu("RIWAYAT WAKTU MAIN") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Menit", "Jam", "Hari", "Minggu", "Bulan", "Tahun").forEach { item ->
                    Tombol(item, period == item) { period = item }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Periode: $period • waktu ditampilkan sampai menit", color = DIM, fontSize = 9.sp)
                Tombol("↻ REFRESH", false) { refresh++ }
            }
            if (loading) Text("Lagi baca riwayat...", color = DIM, fontSize = 10.sp)
            else if (snapshot.periodGames.isEmpty()) Text("Belum ada catatan game untuk periode ini.", color = DIM, fontSize = 11.sp)
            snapshot.periodGames.take(8).forEach { game ->
                val icon = remember(game.packageName) {
                    try { context.packageManager.getApplicationIcon(game.packageName).toBitmap(72, 72).asImageBitmap() }
                    catch (_: Throwable) { null }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) Image(icon, null, Modifier.size(34.dp))
                    else Box(Modifier.size(34.dp).background(Color(0xFF303239), CircleShape), contentAlignment = Alignment.Center) { Text("🎮") }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(game.label, color = TX, fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text(game.packageName, color = DIM, fontSize = 8.sp)
                    }
                    Text(formatPlayTime(game.millis), color = Color.White, fontSize = 10.sp)
                }
            }
        }
    }
}
