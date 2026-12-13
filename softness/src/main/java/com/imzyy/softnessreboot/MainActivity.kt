package com.imzyy.softnessreboot

import android.app.ActivityManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import rikka.shizuku.Shizuku
import java.util.Locale

private val Ink = Color(0xFF070B14)
private val Navy = Color(0xFF101A2B)
private val Panel = Color(0xFF121F32)
private val PanelDeep = Color(0xFF0D1727)
private val Aqua = Color(0xFF67E8F9)
private val Blue = Color(0xFF6D9DFF)
private val SoftText = Color(0xFFA9B8CB)
private val Green = Color(0xFF63E6B2)
private val Amber = Color(0xFFFFC66D)
private val Red = Color(0xFFFF7D86)

private data class GameTarget(val label: String, val packageName: String)

class MainActivity : ComponentActivity() {
    companion object { private const val SHIZUKU_REQUEST_CODE = 7401 }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var binderAvailable by mutableStateOf(false)
    private var permissionGranted by mutableStateOf(false)
    private var statusText by mutableStateOf("Mulai Shizuku untuk membuka kontrol sistem.")
    private var outputText by mutableStateOf("SOFTNESS CORE • Menunggu tindakan.")
    private var busy by mutableStateOf(false)
    private var boostActive by mutableStateOf(false)
    private var gameModeActive by mutableStateOf(false)
    private var pendingThermalRestore = false
    private var ramUsedPercent by mutableStateOf(0f)
    private var ramUsedLabel by mutableStateOf("--")
    private var ramAvailableLabel by mutableStateOf("--")
    private var ramTotalLabel by mutableStateOf("--")
    private var thermalStatus by mutableIntStateOf(0)
    private var gameTargets by mutableStateOf(emptyList<GameTarget>())
    private var selectedGamePackage by mutableStateOf("")
    private var selectedGameLabel by mutableStateOf("Pilih game / aplikasi")

    // Softness-owned Shizuku UserService in Shizuku's delegated shell-identity process.
    private var shellService: ISoftnessShellService? = null
    private var userServiceBindingRequested = false

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shellService = service?.let { ISoftnessShellService.Stub.asInterface(it) }
            statusText = if (shellService != null) {
                "Softness shell service aktif melalui Shizuku."
            } else {
                userServiceBindingRequested = false
                "Binder Softness tidak valid. Coba hubungkan ulang Shizuku."
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            userServiceBindingRequested = false
            statusText = "Softness shell service terputus."
        }
    }

    private fun createUserServiceArgs(): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(ComponentName(packageName, SoftnessUserService::class.java.name))
            .daemon(false)
            .processNameSuffix("softness")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

    private fun bindShellService() {
        if (!Shizuku.pingBinder()) {
            statusText = "Shizuku binder belum aktif."
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            statusText = "Berikan izin Shizuku terlebih dahulu."
            return
        }
        if (shellService != null || userServiceBindingRequested) return
        if (Shizuku.getVersion() < 10) {
            statusText = "Shizuku API 10 atau lebih baru diperlukan untuk UserService."
            return
        }
        try {
            userServiceBindingRequested = true
            Shizuku.bindUserService(createUserServiceArgs(), userServiceConnection)
            statusText = "Memulai Softness shell service…"
        } catch (error: Throwable) {
            userServiceBindingRequested = false
            shellService = null
            statusText = "Gagal memulai UserService: ${error.message ?: error.javaClass.simpleName}"
        }
    }


    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refreshShizukuState() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        binderAvailable = false
        permissionGranted = false
        statusText = "Koneksi Shizuku terputus."
    }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_REQUEST_CODE) {
                permissionGranted = grantResult == PackageManager.PERMISSION_GRANTED
                statusText = if (permissionGranted) "Shizuku terhubung dan diizinkan." else "Izin Shizuku ditolak."
                if (permissionGranted) mainHandler.post { bindShellService() }
            }
        }

    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        thermalStatus = status
        if (status >= PowerManager.THERMAL_STATUS_SEVERE && (boostActive || gameModeActive)) {
            statusText = "Suhu tinggi terdeteksi. Softness mencoba memulihkan mode normal."
            if (permissionGranted) {
                if (busy) pendingThermalRestore = true else restoreForThermal()
            }
        }
    }

    private val metricsRunnable = object : Runnable {
        override fun run() {
            refreshMemoryMetrics()
            mainHandler.postDelayed(this, 5000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshMemoryMetrics()
        loadGameTargets()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Aqua,
                onPrimary = Ink,
                secondary = Blue,
                background = Ink,
                surface = Panel,
                onSurface = Color.White
            )) {
                SoftnessDashboard(
                    binderAvailable = binderAvailable,
                    permissionGranted = permissionGranted,
                    statusText = statusText,
                    outputText = outputText,
                    busy = busy,
                    boostActive = boostActive,
                    gameModeActive = gameModeActive,
                    ramUsedPercent = ramUsedPercent,
                    ramUsedLabel = ramUsedLabel,
                    ramAvailableLabel = ramAvailableLabel,
                    ramTotalLabel = ramTotalLabel,
                    thermalStatus = thermalStatus,
                    gameTargets = gameTargets,
                    selectedGamePackage = selectedGamePackage,
                    selectedGameLabel = selectedGameLabel,
                    onConnect = ::requestShizukuPermission,
                    onRefreshMemory = ::refreshMemoryMetrics,
                    onOptimizeAll = ::optimizeAllAppsMemoryAndCache,
                    onCpuBoost = { enabled ->
                        if (enabled && thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                            statusText = "Boost ditahan: suhu perangkat sudah masuk level severe."
                        } else {
                            runShell(
                                "cmd power set-fixed-performance-mode-enabled ${if (enabled) "true" else "false"}",
                                if (enabled) "CPU performance policy" else "CPU restore normal policy"
                            ) { success, _ -> if (success) boostActive = enabled }
                        }
                    },
                    onApplyGameMode = {
                        val pkg = selectedGamePackage
                        if (!pkg.matches(Regex("^[A-Za-z0-9._]+$"))) {
                            statusText = "Pilih game atau masukkan package name yang valid."
                        } else if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                            statusText = "Game Mode Performance ditahan karena suhu perangkat tinggi."
                        } else {
                            runShell("cmd game mode performance $pkg", "Mengaktifkan Game Mode Performance untuk $selectedGameLabel") {
                                    success, _ -> if (success) gameModeActive = true
                            }
                        }
                    },
                    onRestoreGameMode = {
                        val pkg = selectedGamePackage
                        if (!pkg.matches(Regex("^[A-Za-z0-9._]+$"))) {
                            statusText = "Pilih game terlebih dahulu."
                        } else {
                            runShell("cmd game mode standard $pkg", "Mengembalikan Game Mode standar untuk $selectedGameLabel") {
                                    success, _ -> if (success) gameModeActive = false
                            }
                        }
                    },
                    onSelectGame = { target ->
                        selectedGamePackage = target.packageName
                        selectedGameLabel = target.label
                        gameModeActive = false
                    },
                    onPackageChange = { value ->
                        selectedGamePackage = value
                        selectedGameLabel = "Custom package"
                        gameModeActive = false
                    },
                    onDiagnostics = ::runDiagnostics,
                    onReboot = { runShell("reboot", "Mengirim perintah reboot") }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        refreshShizukuState()
        if (permissionGranted) bindShellService()
        loadGameTargets()
        refreshMemoryMetrics()
        mainHandler.post(metricsRunnable)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val pm = getSystemService(PowerManager::class.java)
                thermalStatus = pm.currentThermalStatus
                pm.addThermalStatusListener(thermalListener)
            } catch (_: Throwable) { thermalStatus = 0 }
        }
    }

    override fun onStop() {
        mainHandler.removeCallbacks(metricsRunnable)
        if (userServiceBindingRequested) {
            try { Shizuku.unbindUserService(createUserServiceArgs(), userServiceConnection, true) } catch (_: Throwable) { }
        }
        userServiceBindingRequested = false
        shellService = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { getSystemService(PowerManager::class.java).removeThermalStatusListener(thermalListener) }
            catch (_: Throwable) { }
        }
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        super.onStop()
    }

    /**
     * System-wide, one-shot housekeeping initiated by the user.
     * `am kill-all` asks ActivityManager to kill only processes considered safe to kill
     * (normally cached/background processes). `pm trim-caches 2G` asks PackageManager
     * to trim application cache files only as needed to reach 2 GiB free storage.
     * Neither command clears app data or force-stops foreground apps.
     */
    private fun optimizeAllAppsMemoryAndCache() {
        val command = """echo '=== SOFTNESS GLOBAL OPTIMIZER ==='
 echo '--- MEMORY BEFORE ---'
 grep -E 'MemTotal|MemAvailable|Cached|SReclaimable' /proc/meminfo
 echo '--- SAFE BACKGROUND PROCESS RECLAIM ---'
 am kill-all
 KILL_RC=$?
 echo "am kill-all exit: ${'$'}KILL_RC"
 echo '--- GLOBAL APP CACHE TRIM (target: 2 GiB free storage) ---'
 pm trim-caches 2G
 CACHE_RC=$?
 echo "pm trim-caches exit: ${'$'}CACHE_RC"
 echo '--- MEMORY AFTER ---'
 grep -E 'MemTotal|MemAvailable|Cached|SReclaimable' /proc/meminfo
 echo '--- DATA PARTITION ---'
 df -h /data 2>/dev/null | tail -n 1
 if [ "${'$'}KILL_RC" -eq 0 ] || [ "${'$'}CACHE_RC" -eq 0 ]; then
   echo 'Global housekeeping command(s) accepted by Android.'
   exit 0
 else
   echo 'Both global housekeeping commands failed or are unavailable.'
   exit 1
 fi""".trimIndent()
        runShell(command, "Optimasi RAM & cache global semua aplikasi") { success, _ ->
            refreshMemoryMetrics()
            if (success) {
                statusText = "Optimasi global selesai. Android tetap mengelola RAM secara dinamis."
            }
        }
    }

    private fun refreshMemoryMetrics() {
        try {
            val manager = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(info)
            val total = info.totalMem.coerceAtLeast(1L)
            val available = info.availMem.coerceIn(0L, total)
            val used = total - available
            ramUsedPercent = used.toFloat() / total.toFloat()
            ramUsedLabel = formatBytes(used)
            ramAvailableLabel = formatBytes(available)
            ramTotalLabel = formatBytes(total)
        } catch (_: Throwable) {
            ramUsedPercent = 0f
            ramUsedLabel = "Tidak tersedia"
            ramAvailableLabel = "--"
            ramTotalLabel = "--"
        }
    }

    private fun formatBytes(value: Long): String {
        val gb = value.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return String.format(Locale.US, "%.2f GB", gb)
    }

    @Suppress("DEPRECATION")
    private fun loadGameTargets() {
        try {
            val apps = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
            val targets = apps.asSequence()
                .filter { it.packageName != packageName }
                .filter { it.category == ApplicationInfo.CATEGORY_GAME || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .mapNotNull { info ->
                    try { GameTarget(packageManager.getApplicationLabel(info).toString(), info.packageName) }
                    catch (_: Throwable) { null }
                }
                .sortedBy { it.label.lowercase(Locale.getDefault()) }
                .take(80)
                .toList()
            gameTargets = targets
        } catch (_: Throwable) {
            gameTargets = emptyList()
        }
    }

    private fun refreshShizukuState() {
        binderAvailable = try { Shizuku.pingBinder() } catch (_: Throwable) { false }
        permissionGranted = try {
            binderAvailable && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) { false }
        statusText = when {
            !binderAvailable -> "Shizuku belum aktif. Mulai layanan Shizuku dahulu."
            !permissionGranted -> "Shizuku terdeteksi. Izin aplikasi belum diberikan."
            else -> "Shizuku siap untuk kontrol sistem."
        }
    }

    private fun requestShizukuPermission() {
        if (!Shizuku.pingBinder()) {
            statusText = "Shizuku belum aktif. Buka aplikasi Shizuku dan mulai layanannya."
            return
        }
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                permissionGranted = true
                statusText = "Izin Shizuku sudah aktif."
                bindShellService()
            } else {
                Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
                statusText = "Permintaan izin Shizuku dikirim."
            }
        } catch (error: Throwable) {
            statusText = "Gagal meminta izin: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    private fun runShell(command: String, label: String, onResult: ((Boolean, String) -> Unit)? = null) {
        if (!Shizuku.pingBinder()) {
            statusText = "Shizuku tidak aktif. Mulai layanan terlebih dahulu."
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            requestShizukuPermission()
            return
        }
        val service = shellService
        if (service == null) {
            bindShellService()
            statusText = "Softness shell service sedang disiapkan. Tekan tindakan sekali lagi setelah status terhubung."
            return
        }
        if (busy) return
        busy = true
        statusText = "$label…"
        Thread {
            var exitCode = -1
            var output = ""
            try {
                val response = service.execute(command)
                val firstLine = response.substringBefore('\n')
                exitCode = firstLine.removePrefix("EXIT_CODE=").toIntOrNull() ?: -1
                output = response.substringAfter('\n', response)
            } catch (error: Throwable) {
                output = error.message ?: error.javaClass.simpleName
            }
            val success = exitCode == 0
            val finalOutput = output.take(6000).ifBlank {
                if (success) "Perintah selesai tanpa keluaran." else "Tidak ada keluaran."
            }
            mainHandler.post {
                busy = false
                outputText = finalOutput
                statusText = if (success) "$label selesai." else "$label gagal (exit $exitCode). Periksa UserService dan dukungan firmware."
                onResult?.invoke(success, finalOutput)
                val mustRestoreForHeat = pendingThermalRestore || thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
                pendingThermalRestore = false
                if (mustRestoreForHeat && thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE && permissionGranted && (boostActive || gameModeActive)) {
                    restoreForThermal()
                }
            }
        }.apply { name = "Softness-Control-UserService" }.start()
    }

    private fun restoreForThermal() {
        val pkg = selectedGamePackage.takeIf { it.matches(Regex("^[A-Za-z0-9._]+$")) }
        val command = buildString {
            append("cmd power set-fixed-performance-mode-enabled false")
            if (pkg != null && gameModeActive) append("; cmd game mode standard $pkg")
        }
        runShell(command, "Thermal safety restore") { success, _ ->
            if (success) {
                boostActive = false
                gameModeActive = false
                statusText = "Thermal guard: mode normal dipulihkan. Dinginkan perangkat sebelum gaming lagi."
            }
        }
    }

    private fun runDiagnostics() {
        refreshMemoryMetrics()
        runShell(
            "echo 'DEVICE'; getprop ro.product.manufacturer; getprop ro.product.model; " +
                "echo 'ANDROID'; getprop ro.build.version.release; getprop ro.build.version.sdk; " +
                "echo 'CPU KHZ (read-only)'; cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq 2>/dev/null; " +
                "echo 'GPU DEVFREQ (read-only)'; for f in /sys/class/devfreq/*/cur_freq; do [ -r \"\$f\" ] && echo \"\$f: \$(cat \"\$f\")\"; done; " +
                "echo 'RAM'; grep -E 'MemTotal|MemAvailable' /proc/meminfo",
            "Device scan (read-only)"
        )
    }
}

@Composable
private fun SoftnessDashboard(
    binderAvailable: Boolean,
    permissionGranted: Boolean,
    statusText: String,
    outputText: String,
    busy: Boolean,
    boostActive: Boolean,
    gameModeActive: Boolean,
    ramUsedPercent: Float,
    ramUsedLabel: String,
    ramAvailableLabel: String,
    ramTotalLabel: String,
    thermalStatus: Int,
    gameTargets: List<GameTarget>,
    selectedGamePackage: String,
    selectedGameLabel: String,
    onConnect: () -> Unit,
    onRefreshMemory: () -> Unit,
    onOptimizeAll: () -> Unit,
    onCpuBoost: (Boolean) -> Unit,
    onApplyGameMode: () -> Unit,
    onRestoreGameMode: () -> Unit,
    onSelectGame: (GameTarget) -> Unit,
    onPackageChange: (String) -> Unit,
    onDiagnostics: () -> Unit,
    onReboot: () -> Unit
) {
    var showRebootDialog by remember { mutableStateOf(false) }
    var showOptimizeDialog by remember { mutableStateOf(false) }
    var gameMenuExpanded by remember { mutableStateOf(false) }

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101E35), Ink, Color(0xFF050810))))
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            HeaderCard(thermalStatus, boostActive)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                MetricChip("RAM USED", ramUsedLabel, Modifier.weight(1f))
                MetricChip("RAM FREE", ramAvailableLabel, Modifier.weight(1f))
                MetricChip("THERMAL", thermalLabel(thermalStatus), Modifier.weight(1f))
            }

            PremiumPanel("SHIZUKU CORE", "System bridge • Permission") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(if (permissionGranted) Green else Amber, CircleShape))
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (!binderAvailable) "SHIZUKU OFFLINE" else if (permissionGranted) "SHIZUKU AUTHORIZED" else "WAITING PERMISSION",
                            color = Color.White, fontWeight = FontWeight.Black, fontSize = 13.sp
                        )
                        Text(statusText, color = SoftText, fontSize = 11.sp)
                    }
                    Text(if (permissionGranted) "READY" else "LINK", color = if (permissionGranted) Green else Amber, fontWeight = FontWeight.Black, fontSize = 10.sp)
                }
                PrimaryAction("CONNECT SHIZUKU", enabled = !busy, onClick = onConnect)
            }

            PremiumPanel("MEMORY INTELLIGENCE", "Live system memory monitor") {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${(ramUsedPercent * 100).toInt()}%", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(8.dp))
                    Text("MEMORY OCCUPIED", color = SoftText, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 7.dp))
                    Spacer(Modifier.weight(1f))
                    Text("TOTAL $ramTotalLabel", color = Aqua, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 7.dp))
                }
                LinearProgressIndicator(
                    progress = ramUsedPercent.coerceIn(0f, 1f),
                    modifier = Modifier.fillMaxWidth().height(9.dp),
                    color = if (ramUsedPercent > 0.88f) Red else Aqua,
                    trackColor = Color(0xFF26374F)
                )
                Text("Softness menjalankan housekeeping global satu kali saat kamu menekan tombol: Android diminta melepas proses cached yang aman dan Package Manager merapikan cache aplikasi bila ruang kosong perlu ditambah.", color = SoftText, fontSize = 11.sp)
                PrimaryAction(
                    "OPTIMIZE ALL APPS • RAM + CACHE",
                    Modifier.fillMaxWidth(),
                    enabled = permissionGranted && !busy,
                    onClick = { showOptimizeDialog = true }
                )
                SecondaryAction("REFRESH MEMORY STATUS", Modifier.fillMaxWidth(), enabled = !busy, onClick = onRefreshMemory)
                Text("Tidak menghapus data, foto, login, save game, atau file pribadi. Proses cached yang aman saja yang dapat direklamasi. Aplikasi aktif/foreground tidak di-force-stop.", color = Color(0xFF7F91A9), fontSize = 10.sp)
            }

            PremiumPanel("CPU CONTROL", "Gaming session boost • Power HAL") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("CPU PERFORMANCE", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                        Text("${if (boostActive) "BOOST REQUESTED" else "SYSTEM DEFAULT"}", color = if (boostActive) Green else SoftText, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Switch(checked = boostActive, onCheckedChange = onCpuBoost, enabled = permissionGranted && !busy && (boostActive || thermalStatus < PowerManager.THERMAL_STATUS_SEVERE))
                }
                Text("Meminta Fixed Performance Mode sistem sebelum sesi game. Ini bukan overclock; clock, voltase, dan batas panas tetap dikendalikan vendor. Mode ini bersifat sistem-wide, bukan pengunci frekuensi per aplikasi.", color = SoftText, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    PrimaryAction("ENABLE CPU BOOST", Modifier.weight(1f), enabled = permissionGranted && !busy && !boostActive && thermalStatus < PowerManager.THERMAL_STATUS_SEVERE, onClick = { onCpuBoost(true) })
                    SecondaryAction("RESTORE", Modifier.weight(1f), enabled = permissionGranted && !busy && boostActive, onClick = { onCpuBoost(false) })
                }
            }

            PremiumPanel("GPU CONTROL + FPS STABILIZER", "Android Game Mode • Per-game policy") {
                Text("GAME TARGET", color = Aqua, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
                Box {
                    OutlinedButton(
                        onClick = { gameMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                            Text(selectedGameLabel, color = Color.White, fontWeight = FontWeight.Bold)
                            Text(selectedGamePackage.ifBlank { "Pilih dari daftar aplikasi" }, color = SoftText, fontSize = 10.sp)
                        }
                        Text("⌄", color = Aqua, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    }
                    DropdownMenu(expanded = gameMenuExpanded, onDismissRequest = { gameMenuExpanded = false }) {
                        gameTargets.forEach { target ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(target.label, fontWeight = FontWeight.Bold)
                                        Text(target.packageName, fontSize = 10.sp, color = SoftText)
                                    }
                                },
                                onClick = { onSelectGame(target); gameMenuExpanded = false }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = selectedGamePackage,
                    onValueChange = onPackageChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Package name (opsional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Aqua,
                        unfocusedBorderColor = Color(0xFF34465E),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedLabelColor = Aqua,
                        unfocusedLabelColor = SoftText
                    )
                )
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    PrimaryAction("APPLY PERFORMANCE", Modifier.weight(1.2f), enabled = permissionGranted && !busy && selectedGamePackage.isNotBlank() && thermalStatus < PowerManager.THERMAL_STATUS_SEVERE, onClick = onApplyGameMode)
                    SecondaryAction("STANDARD", Modifier.weight(0.8f), enabled = permissionGranted && !busy && gameModeActive, onClick = onRestoreGameMode)
                }
                Text(
                    if (gameModeActive) "GAME MODE PERFORMANCE REQUESTED" else "GAME MODE ${if (permissionGranted) "READY" else "LOCKED"}",
                    color = if (gameModeActive) Green else SoftText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black
                )
                Text("Game Mode meminta policy performa per-game dari Android/OEM yang dapat mengatur intervensi CPU/GPU. Ini bukan pengunci FPS atau kontrol clock manual; dukungan bergantung Android 12+ dan firmware.", color = SoftText, fontSize = 11.sp)
            }

            PremiumPanel("THERMAL GUARD", "Temperature awareness • Safe operation") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(thermalLabel(thermalStatus).uppercase(Locale.getDefault()), color = thermalColor(thermalStatus), fontSize = 21.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    Text("${thermalStatus}/6", color = SoftText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) "Suhu sistem tinggi. Softness mencoba memulihkan mode normal; dinginkan perangkat dan hentikan sesi berat." else "Jaga ventilasi dan suhu perangkat. Sistem Android tetap memegang kendali thermal throttling.",
                    color = SoftText, fontSize = 11.sp
                )
            }

            PremiumPanel("DEVICE DIAGNOSTICS", "Read-only hardware report") {
                Text("Scan model, versi Android, frekuensi CPU/GPU yang diekspos, dan RAM.", color = SoftText, fontSize = 11.sp)
                SecondaryAction("RUN DEVICE SCAN", Modifier.fillMaxWidth(), enabled = permissionGranted && !busy, onClick = onDiagnostics)
            }

            PremiumPanel("SYSTEM REBOOT", "Softness controlled restart") {
                Text("Reboot akan menutup aplikasi dan memulai ulang perangkat. Simpan pekerjaan sebelum melanjutkan.", color = SoftText, fontSize = 11.sp)
                Button(
                    onClick = { showRebootDialog = true },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    enabled = permissionGranted && !busy,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9E475B), contentColor = Color.White)
                ) { Text("SOFTNESS SYSTEM REBOOT", fontWeight = FontWeight.Black, letterSpacing = 0.7.sp) }
            }

            PremiumPanel("SYSTEM CONSOLE", "Live execution output") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(if (busy) Amber else Green, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(if (busy) "EXECUTING" else "IDLE / READY", color = if (busy) Amber else Green, fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
                Text(statusText, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(outputText, color = SoftText, fontSize = 10.sp, lineHeight = 15.sp)
            }

            Text("SOFTNESS REBOOT • ONE UI / ANDROID • Hardware & firmware compatibility varies.", color = Color(0xFF657890), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
        }
    }

    if (showOptimizeDialog) {
        AlertDialog(
            onDismissRequest = { showOptimizeDialog = false },
            title = { Text("Optimasi RAM & cache semua aplikasi?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "Softness akan meminta Android mereklamasi proses latar yang aman dan memangkas cache aplikasi global hanya bila diperlukan untuk mencapai sekitar 2 GiB ruang kosong. Data aplikasi tidak dihapus. Aplikasi latar mungkin perlu memuat ulang saat dibuka lagi; lakukan sebelum bermain game."
                )
            },
            confirmButton = {
                TextButton(onClick = { showOptimizeDialog = false; onOptimizeAll() }) {
                    Text("OPTIMIZE NOW", color = Aqua, fontWeight = FontWeight.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = { showOptimizeDialog = false }) { Text("CANCEL") }
            },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = SoftText
        )
    }

    if (showRebootDialog) {
        AlertDialog(
            onDismissRequest = { showRebootDialog = false },
            title = { Text("Reboot perangkat sekarang?", fontWeight = FontWeight.Black) },
            text = { Text("Simpan semua pekerjaan. Perangkat akan restart jika sistem mengizinkan perintah ini.") },
            confirmButton = {
                TextButton(onClick = { showRebootDialog = false; onReboot() }) {
                    Text("REBOOT NOW", color = Red, fontWeight = FontWeight.Black)
                }
            },
            dismissButton = { TextButton(onClick = { showRebootDialog = false }) { Text("CANCEL") } },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = SoftText
        )
    }
}

@Composable
private fun HeaderCard(thermalStatus: Int, boostActive: Boolean) {
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.linearGradient(listOf(Color(0xFF173B5B), Color(0xFF10213A), Color(0xFF191D38))), RoundedCornerShape(26.dp))
            .border(1.dp, Color(0xFF315579), RoundedCornerShape(26.dp))
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("IMZYY PERFORMANCE LAB", color = Aqua, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text("SOFTNESS", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
                    Text("REBOOT • SYSTEM CONTROL", color = Color(0xFFC0D3EA), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Box(Modifier.size(58.dp).background(Color(0xFF1E4867), CircleShape).border(1.dp, Aqua.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) {
                    Text("S", color = Aqua, fontSize = 33.sp, fontWeight = FontWeight.Black)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(if (boostActive) "BOOST REQUESTED" else "CONTROLLED MODE", if (boostActive) Green else Aqua)
                StatusPill("THERMAL ${thermalLabel(thermalStatus).uppercase(Locale.getDefault())}", thermalColor(thermalStatus))
            }
            Text("Precision tuning. Smart memory insight. Controlled gaming performance.", color = Color(0xFFB6C9DE), fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun StatusPill(text: String, tint: Color) {
    Box(Modifier.background(tint.copy(alpha = 0.12f), RoundedCornerShape(50)).border(1.dp, tint.copy(alpha = 0.4f), RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 6.dp)) {
        Text(text, color = tint, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.4.sp)
    }
}

@Composable
private fun MetricChip(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.background(Color(0xFF132239), RoundedCornerShape(16.dp)).border(1.dp, Color(0xFF2A405E), RoundedCornerShape(16.dp)).padding(horizontal = 11.dp, vertical = 12.dp)) {
        Text(title, color = SoftText, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun PremiumPanel(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFF263B56), RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Aqua, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                Text(subtitle, color = SoftText, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            }
            content()
        }
    }
}

@Composable
private fun PrimaryAction(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Aqua, contentColor = Ink, disabledContainerColor = Color(0xFF31445B), disabledContentColor = SoftText)
    ) { Text(label, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.4.sp) }
}

@Composable
private fun SecondaryAction(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White, disabledContentColor = SoftText),
        border = BorderStroke(1.dp, Color(0xFF38506D))
    ) { Text(label, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.4.sp) }
}

private fun thermalLabel(status: Int): String = when (status) {
    0 -> "Normal"
    1 -> "Light"
    2 -> "Moderate"
    3 -> "Severe"
    4 -> "Critical"
    5 -> "Emergency"
    6 -> "Shutdown"
    else -> "Unknown"
}

private fun thermalColor(status: Int): Color = when {
    status >= 4 -> Red
    status >= 2 -> Amber
    else -> Green
}
