package com.imzyy.kosmikturbox

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.delay

class FpsMonitorService : Service() {
    private var windowManager: WindowManager? = null
    private var label: TextView? = null
    private var attached = false
    private val handler = Handler(Looper.getMainLooper())
    private val randomTicker = object : Runnable {
        override fun run() {
            if (!attached) return
            updateLabel()
            if (randomModeEnabled()) handler.postDelayed(this, 900L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("Kosmik FPS Monitor")
                .setContentText("Visual FPS overlay aktif")
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("Kosmik FPS Monitor")
                .setContentText("Visual FPS overlay aktif")
                .setOngoing(true)
                .build()
        }
        startForeground(NOTIFICATION_ID, notification)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { removeOverlay(); stopForeground(true); stopSelf(); return START_NOT_STICKY }
            ACTION_UPDATE -> if (attached) { updateLabel(); syncRandomTicker() } else showOverlay()
            else -> showOverlay()
        }
        return START_STICKY
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        val wm = windowManager ?: return
        if (label == null) {
            val text = TextView(this).apply {
                setTextColor(android.graphics.Color.WHITE)
                textSize = 14f
                typeface = Typeface.create("monospace", Typeface.BOLD)
                letterSpacing = 0.04f
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = GradientDrawable().apply {
                    setColor(0xE6101113.toInt())
                    cornerRadius = dp(8).toFloat()
                    setStroke(dp(1), 0xFFBFC3C9.toInt())
                }
                elevation = dp(8).toFloat()
                contentDescription = "Kosmik visual FPS monitor"
            }
            label = text
        }
        updateLabel()
        if (!attached) {
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = dp(14)
                y = dp(118)
            }
            try {
                val overlayView = label ?: return
                wm.addView(overlayView, params)
                attached = true
                syncRandomTicker()
            } catch (_: Throwable) { stopSelf() }
        } else {
            syncRandomTicker()
        }
    }

    private fun randomModeEnabled(): Boolean = Engine.prefs(this).getBoolean("fps_visual_random", false)

    private fun syncRandomTicker() {
        handler.removeCallbacks(randomTicker)
        if (attached && randomModeEnabled()) handler.postDelayed(randomTicker, 900L)
    }

    private fun updateLabel() {
        val prefs = Engine.prefs(this)
        val value = if (prefs.getBoolean("fps_visual_random", false)) {
            val min = prefs.getInt("fps_random_min", 60).coerceIn(1, 1000)
            val max = prefs.getInt("fps_random_max", 180).coerceIn(min, 1000)
            Random.nextInt(min, max + 1)
        } else prefs.getInt("fps_visual_value", 120).coerceIn(1, 1000)
        label?.text = String.format(Locale.US, "%d FPS", value)
    }

    private fun removeOverlay() {
        if (attached) {
            try { label?.let { windowManager?.removeView(it) } } catch (_: Throwable) {}
            attached = false
        }
        label = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "FPS Monitor", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    override fun onDestroy() {
        handler.removeCallbacks(randomTicker)
        removeOverlay()
        Engine.prefs(this).edit().putBoolean("fps_visual_running", false).apply()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SHOW = "com.imzyy.kosmikturbox.FPS_SHOW"
        const val ACTION_UPDATE = "com.imzyy.kosmikturbox.FPS_UPDATE"
        const val ACTION_STOP = "com.imzyy.kosmikturbox.FPS_STOP"
        private const val CHANNEL = "kosmik_fps_monitor"
        private const val NOTIFICATION_ID = 1530
    }
}

@Composable
fun FpsMonitorScreen() {
    val context = LocalContext.current
    val prefs = remember { Engine.prefs(context) }
    var value by remember { mutableFloatStateOf(prefs.getInt("fps_visual_value", 120).coerceIn(1, 1000).toFloat()) }
    var randomMode by remember { mutableStateOf(prefs.getBoolean("fps_visual_random", false)) }
    var randomMin by remember { mutableFloatStateOf(prefs.getInt("fps_random_min", 60).coerceIn(1, 1000).toFloat()) }
    var randomMax by remember { mutableFloatStateOf(prefs.getInt("fps_random_max", 180).coerceIn(1, 1000).toFloat()) }
    var previewValue by remember { mutableIntStateOf(value.toInt()) }
    var running by remember { mutableStateOf(prefs.getBoolean("fps_visual_running", false)) }
    var status by remember { mutableStateOf("Monitor siap. Mode angka random adalah simulasi visual, bukan pembacaan FPS aktual game.") }
    val overlayAllowed = remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var frameCap by remember { mutableFloatStateOf(prefs.getInt("manual_frame_cap", 60).coerceIn(30, 120).toFloat()) }
    var capStatus by remember { mutableStateOf(if (prefs.getBoolean("manual_frame_cap_enabled", false)) "Batas manual tersimpan: ${frameCap.toInt()} FPS" else "Belum ada batas manual diterapkan.") }
    val selectedGame = Engine.pkg(context)

    LaunchedEffect(randomMode, randomMin, randomMax, value) {
        if (!randomMode) {
            previewValue = value.toInt()
        } else {
            while (true) {
                val min = randomMin.toInt().coerceIn(1, 1000)
                val max = randomMax.toInt().coerceIn(min, 1000)
                previewValue = Random.nextInt(min, max + 1)
                delay(900L)
            }
        }
    }

    Kartu("PC-STYLE FPS MONITOR") {
        Text("OSD ringkas seperti monitor PC. Semua akun Free dan Owner boleh memakai monitor visual ini.", color = DIM, fontSize = 11.sp)
        Spacer(Modifier.height(10.dp))
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxWidth()
                .background(Color(0xE6101113), androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                .border(1.dp, Color(0xFF858A92), androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                .padding(vertical = 18.dp),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            Text(String.format(Locale.US, "%d FPS", previewValue), color = Color.White, fontSize = 26.sp,
                fontWeight = FontWeight.Black, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("MODE ANGKA RANDOM", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text("Gonta-ganti angka untuk tampilan saja", color = DIM, fontSize = 9.sp)
            }
            Switch(checked = randomMode, onCheckedChange = {
                randomMode = it
                prefs.edit().putBoolean("fps_visual_random", it).apply()
                if (running) context.startForegroundService(Intent(context, FpsMonitorService::class.java).setAction(FpsMonitorService.ACTION_UPDATE))
            })
        }
        if (randomMode) {
            Text("Rentang random: ${randomMin.toInt()}–${randomMax.toInt()} FPS (visual)", color = Color(0xFFBFC3C9), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("MINIMUM", color = DIM, fontSize = 9.sp)
            Slider(value = randomMin, onValueChange = { next ->
                randomMin = next.coerceIn(1f, randomMax)
                prefs.edit().putInt("fps_random_min", randomMin.toInt()).apply()
                if (running) context.startForegroundService(Intent(context, FpsMonitorService::class.java).setAction(FpsMonitorService.ACTION_UPDATE))
            }, valueRange = 1f..1000f)
            Text("MAKSIMUM", color = DIM, fontSize = 9.sp)
            Slider(value = randomMax, onValueChange = { next ->
                randomMax = next.coerceIn(randomMin, 1000f)
                prefs.edit().putInt("fps_random_max", randomMax.toInt()).apply()
                if (running) context.startForegroundService(Intent(context, FpsMonitorService::class.java).setAction(FpsMonitorService.ACTION_UPDATE))
            }, valueRange = 1f..1000f)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("NILAI VISUAL", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
                Text("${value.toInt()} / 1000 FPS", color = Color(0xFFBFC3C9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Slider(value = value, onValueChange = {
                value = it
                prefs.edit().putInt("fps_visual_value", it.toInt().coerceIn(1, 1000)).apply()
                if (running) context.startForegroundService(Intent(context, FpsMonitorService::class.java).setAction(FpsMonitorService.ACTION_UPDATE))
            }, valueRange = 1f..1000f)
            listOf(listOf(60, 90, 120, 144), listOf(240, 500, 1000)).forEach { rowValues ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowValues.forEach { preset ->
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            Tombol(preset.toString(), value.toInt() == preset) {
                                value = preset.toFloat()
                                prefs.edit().putInt("fps_visual_value", preset).apply()
                                if (running) context.startForegroundService(Intent(context, FpsMonitorService::class.java).setAction(FpsMonitorService.ACTION_UPDATE))
                            }
                        }
                    }
                }
            }
        }
        Text("Overlay hanya angka. Nilai tetap atau random sampai 1000 FPS bukan FPS aktual dan tidak mengubah performa game.", color = DIM, fontSize = 9.sp)
    }

    Kartu("FRAME RATE LIMITER • GAME") {
        Text("Pilih game di tab Game dulu. Batas ini hanya mengatur plafon maksimum FPS yang diminta ke Android Game Mode lewat Shizuku; ini tidak menaikkan FPS dan tidak dapat menjamin FPS tidak turun bila HP/game tidak mampu mempertahankannya.", color = DIM, fontSize = 10.sp)
        Text("Target game: ${selectedGame.ifBlank { "Belum dipilih" }}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("Batas maksimum: ${frameCap.toInt()} FPS", color = Color(0xFFBFC3C9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Slider(value = frameCap, onValueChange = { frameCap = it }, valueRange = 30f..120f, steps = 5)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(30, 45, 60, 90, 120).forEach { cap ->
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { Tombol(cap.toString(), frameCap.toInt() == cap) { frameCap = cap.toFloat() } }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                Tombol("TERAPKAN LIMIT") {
                    capStatus = FramePacer.setManualCap(context, frameCap.toInt())
                }
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                Tombol("RESET LIMIT") {
                    capStatus = FramePacer.clearManualCap(context)
                }
            }
        }
        Text(capStatus, color = Color(0xFFD4D7DC), fontSize = 9.sp)
    }

    Kartu("OVERLAY CONTROL") {
        Text(if (overlayAllowed.value) "Izin overlay: tersedia" else "Izin overlay: belum aktif", color = if (overlayAllowed.value) Color.White else DIM, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                Tombol("TAMPILKAN FPS", running) {
                    overlayAllowed.value = Settings.canDrawOverlays(context)
                    if (!overlayAllowed.value) {
                        context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}")))
                        status = "Izinkan Kosmik TurboX tampil di atas aplikasi, lalu tekan TAMPILKAN FPS lagi."
                    } else {
                        prefs.edit().putBoolean("fps_visual_running", true).apply()
                        context.startForegroundService(Intent(context, FpsMonitorService::class.java).setAction(FpsMonitorService.ACTION_SHOW))
                        running = true
                        status = "FPS overlay aktif. ${if (randomMode) "Angka acak berubah mengikuti rentang visual." else "Angka mengikuti nilai visual tetap."}"
                    }
                }
            }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                Tombol("HENTIKAN") {
                    context.stopService(Intent(context, FpsMonitorService::class.java))
                    prefs.edit().putBoolean("fps_visual_running", false).apply()
                    running = false
                    status = "FPS overlay dihentikan."
                }
            }
        }
        Text(status, color = Color(0xFFD4D7DC), fontSize = 10.sp)
    }
}
