package com.imzyy.softnessreboot

import android.app.ActivityManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.ComponentName
import android.content.Intent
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
import android.os.SystemClock
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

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

private data class GameTarget(
    val label: String,
    val packageName: String,
    val type: String,
    val origin: String,
    val isGamingTarget: Boolean
)

class MainActivity : ComponentActivity() {
    companion object {
        private const val SHIZUKU_REQUEST_CODE = 7401
        private const val PERFORMANCE_PACK_URL = "https://raw.githubusercontent.com/lsglas7-max/imzz-falco/main/softness/patches/Softness-Stable-Performance-Pack-v1.0.0.zip"
        private const val PERFORMANCE_PACK_SHA256 = "ca020b80e5fcedefaea544c69c8b8e2880ee078071a88f4e9d044c2506c94714"
    }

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
    @Volatile private var latestThermalStatus = 0
    private var gameTargets by mutableStateOf(emptyList<GameTarget>())
    private var selectedGamePackage by mutableStateOf("")
    private var selectedGameLabel by mutableStateOf("Pilih game / aplikasi")
    private var displayHzLabel by mutableStateOf("--")
    private var stableFrameTargetFps by mutableIntStateOf(60)

    // First-run, checksum-verified Performance Pack onboarding.
    private var showPerformancePackSetup by mutableStateOf(false)
    private var performancePackReady by mutableStateOf(false)
    private var packDownloading by mutableStateOf(false)
    private var packDownloadProgress by mutableIntStateOf(0)
    private var packDownloadStatus by mutableStateOf("Performance Pack belum diunduh.")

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
            if (shellService != null) {
                mainHandler.post {
                    applyPendingPostBootProfileIfReady()
                    applyScheduledPerformancePackIfReady()
                }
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
        latestThermalStatus = status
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
        val firstRunPackPrefs = getSharedPreferences("softness_performance_pack", MODE_PRIVATE)
        performancePackReady = firstRunPackPrefs.getBoolean("downloaded", false)
        // v1.9.2: open the dashboard directly; never force another Performance Pack download.
        showPerformancePackSetup = false
        firstRunPackPrefs.edit()
            .putBoolean("setup_complete", true)
            .putBoolean("setup_skipped", true)
            .putBoolean("scheduled_install_enabled", false)
            .commit()
        // Stop legacy automatic re-apply before the user runs Patch Cleaner.
        getSharedPreferences("softness_performance", MODE_PRIVATE).edit()
            .putBoolean("post_boot_pending", false)
            .commit()
        refreshMemoryMetrics()
        loadGameTargets()
        refreshDisplayRate()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Aqua,
                onPrimary = Ink,
                secondary = Blue,
                background = Ink,
                surface = Panel,
                onSurface = Color.White
            )) {
                if (showPerformancePackSetup) {
                    PerformancePackSetupScreen(
                        packReady = performancePackReady,
                        downloading = packDownloading,
                        progress = packDownloadProgress / 100f,
                        status = packDownloadStatus,
                        permissionGranted = permissionGranted && binderAvailable,
                        busy = busy,
                        onDownload = ::downloadPerformancePack,
                        onInstallSchedule = ::installPerformanceSchedule,
                        onDirectReboot = ::installPackAndReboot,
                        onConnectShizuku = ::requestShizukuPermission,
                        onOpenDashboard = ::openDashboardWithoutPack
                    )
                } else {
                    SoftnessDashboard(
                    binderAvailable = binderAvailable,
                    permissionGranted = permissionGranted,
                    statusText = statusText,
                    outputText = outputText,
                    busy = busy,
                    boostActive = boostActive,
                    gameModeActive = gameModeActive,
                    displayHzLabel = displayHzLabel,
                    stableFrameTargetFps = stableFrameTargetFps,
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
                            ) { success, _ ->
                                if (success) {
                                    boostActive = enabled
                                    getSharedPreferences("softness_performance", MODE_PRIVATE).edit()
                                        .putBoolean("managed_cpu", enabled).apply()
                                }
                            }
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
                                    success, _ -> if (success) {
                                        gameModeActive = true
                                        rememberSoftnessManagedGame(pkg, fpsConfigured = false)
                                    }
                            }
                        }
                    },
                    onRestoreGameMode = {
                        val pkg = selectedGamePackage
                        if (!pkg.matches(Regex("^[A-Za-z0-9._]+$"))) {
                            statusText = "Pilih game terlebih dahulu."
                        } else {
                            runShell("cmd game mode standard $pkg", "Mengembalikan Game Mode standar untuk $selectedGameLabel") {
                                    success, _ -> if (success) {
                                        gameModeActive = false
                                        forgetSoftnessManagedGame(pkg, fpsConfigured = false)
                                    }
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
                    onRefreshGames = ::loadGameTargets,
                    onApplyDetectedGames = ::applyPerformanceToDetectedGames,
                    onCleanSoftnessPatches = ::cleanSoftnessManagedPatches,
                    onDiagnostics = ::runDiagnostics,
                    onReboot = ::startSoftnessRebootSequence
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        refreshShizukuState()
        val savedFrameProfile = getSharedPreferences("softness_performance", MODE_PRIVATE)
        if (savedFrameProfile.getBoolean("post_boot_pending", false) && !Shizuku.pingBinder()) {
            val savedFps = savedFrameProfile.getInt("post_boot_frame_target", 0)
            val savedCount = savedFrameProfile.getStringSet("post_boot_fps_targets", emptySet())?.size ?: 0
            statusText = "Game Mode/FPS profile tersimpan untuk $savedCount paket (target ${savedFps} FPS). CPU Fixed Performance perlu Shizuku untuk diterapkan ulang."
            outputText = """=== NON-ROOT POST-BOOT STATUS ===
                Frame profile: ${savedFps} FPS
                Packages configured: $savedCount
                Android GameManager/OEM decides whether the saved per-game intervention remains active.""".trimIndent()
        }
        if (permissionGranted) bindShellService()
        loadGameTargets()
        refreshMemoryMetrics()
        refreshDisplayRate()
        mainHandler.post(metricsRunnable)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val pm = getSystemService(PowerManager::class.java)
                thermalStatus = pm.currentThermalStatus
                latestThermalStatus = thermalStatus
                pm.addThermalStatusListener(thermalListener)
            } catch (_: Throwable) { thermalStatus = 0; latestThermalStatus = 0 }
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
        // Safe non-root mode: observe RAM only. Do not kill apps or clear game shader/cache data.
        refreshMemoryMetrics()
        val memoryReport = """=== SOFTNESS SAFE MEMORY CHECK ===
RAM used: $ramUsedLabel
RAM available: $ramAvailableLabel
RAM total: $ramTotalLabel
No app processes were killed. No application/game cache was cleared.
Android LMK and vendor memory policy remain in control."""
        outputText = memoryReport
        statusText = "Pemeriksaan RAM selesai. Tidak ada proses atau cache game yang dihapus."
    }

    private fun executeSoftnessCommand(service: ISoftnessShellService, command: String): Pair<Int, String> {
        val response = service.execute(command)
        val firstLine = response.substringBefore('\n')
        val exitCode = firstLine.removePrefix("EXIT_CODE=").toIntOrNull() ?: -1
        val detail = response.substringAfter('\n', response)
        return exitCode to detail
    }

    /**
     * Called only after the user confirms System Reboot. It refreshes the package list,
     * applies the supported Android performance requests, runs safe housekeeping, stores
     * successful targets for the next launch, and only then sends the reboot command.
     */
    /** Plain system reboot only. Performance overrides are applied only by explicit manual actions. */
    private fun startSoftnessRebootSequence() {
        if (busy) return
        if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
            statusText = "Reboot ditahan: suhu perangkat severe. Dinginkan perangkat dahulu."
            return
        }
        if (!Shizuku.pingBinder()) {
            statusText = "Shizuku belum aktif. Mulai Shizuku dahulu untuk mengirim perintah reboot."
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            requestShizukuPermission()
            return
        }
        val service = shellService
        if (service == null) {
            bindShellService()
            statusText = "Softness shell service sedang disiapkan. Tekan reboot lagi setelah terhubung."
            return
        }

        loadGameTargets()
        val targets = gameTargets.filter { it.isGamingTarget }
        busy = true
        getSharedPreferences("softness_performance_pack", MODE_PRIVATE).edit()
            .putBoolean("scheduled_install_enabled", false).apply()
        statusText = "SOFTNESS NORMAL REBOOT: tidak ada boost atau patch baru yang diterapkan…"

        Thread {
            val log = StringBuilder("=== SOFTNESS NORMAL REBOOT ===\n")
            log.append("Detected game/launcher/emulator packages: ").append(targets.size).append('\n')
            log.append("[INFO] Tidak menerapkan CPU Fixed Performance otomatis.\n")
            log.append("[INFO] Tidak membuat FPS overlay baru.\n")
            log.append("[INFO] Tidak menerapkan Game Mode batch otomatis.\n")
            log.append("[INFO] Tidak menjalankan am kill-all atau pm trim-caches.\n")
            log.append("[INFO] Pengaturan lama tetap tersimpan sampai Patch Cleaner membalikkannya.\n")
            val saved = getSharedPreferences("softness_performance", MODE_PRIVATE).edit()
                .putBoolean("post_boot_pending", false)
                .commit()
            if (!saved) {
                log.append("[ABORT] Status post-boot tidak dapat disimpan; reboot dibatalkan.\n")
                mainHandler.post {
                    busy = false
                    outputText = log.toString().takeLast(6000)
                    statusText = "Reboot dibatalkan: status profil tidak berhasil disimpan."
                }
                return@Thread
            }
            try {
                val (rc, detail) = executeSoftnessCommand(service, "reboot")
                log.append(if (rc == 0) "[OK] Reboot command accepted.\n" else "[ERROR] Reboot failed: $detail\n")
                mainHandler.post {
                    busy = false
                    outputText = log.toString().takeLast(6000)
                    statusText = if (rc == 0) "Perintah reboot diterima. Tidak ada patch performa baru yang diterapkan." else "Reboot gagal (exit $rc). Periksa System Console."
                }
            } catch (error: Throwable) {
                log.append("[ERROR] Reboot command — ").append(error.message ?: error.javaClass.simpleName).append('\n')
                mainHandler.post {
                    busy = false
                    outputText = log.toString().takeLast(6000)
                    statusText = "Perintah reboot tidak berhasil dikonfirmasi. Periksa System Console."
                }
            }
        }.apply { name = "Softness-Normal-Reboot" }.start()
    }

    /** Re-applies the saved profile after Shizuku reconnects on the first app launch post-reboot. */
    private fun applyPendingPostBootProfileIfReady() {
        val prefs = getSharedPreferences("softness_performance", MODE_PRIVATE)
        if (!prefs.getBoolean("post_boot_pending", false)) return
        if (!permissionGranted || !Shizuku.pingBinder() || shellService == null || busy) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { latestThermalStatus = getSystemService(PowerManager::class.java).currentThermalStatus }
            catch (_: Throwable) { }
        }
        if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
            statusText = "Profil post-boot menunggu suhu turun ke level aman."
            return
        }
        val service = shellService ?: return
        val targets = prefs.getStringSet("post_boot_targets", emptySet())?.toList().orEmpty()
        val fpsTargets = prefs.getStringSet("post_boot_fps_targets", emptySet())?.toList().orEmpty()
        val frameTargetFps = prefs.getInt("post_boot_frame_target", stableFrameTargetFps)
        val applyCpu = prefs.getBoolean("post_boot_cpu", false)
        busy = true
        statusText = "POST-BOOT: menerapkan ulang profil CPU dan ${targets.size} paket game…"

        Thread {
            val log = StringBuilder("=== SOFTNESS POST-BOOT APPLY ===\n")
            var heatStop = false
            var cpuOk = !applyCpu
            var applied = 0
            val appliedPackages = mutableSetOf<String>()
            if (applyCpu && latestThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) {
                try {
                    val (rc, detail) = executeSoftnessCommand(service, "cmd power set-fixed-performance-mode-enabled true")
                    cpuOk = rc == 0
                    log.append(if (cpuOk) "[OK] CPU Fixed Performance request\n" else "[SKIP/FAILED] CPU request: ${detail.lineSequence().firstOrNull().orEmpty()}\n")
                } catch (error: Throwable) {
                    log.append("[ERROR] CPU request: ${error.message ?: error.javaClass.simpleName}\n")
                }
            }
            for (pkg in fpsTargets) {
                if (Build.VERSION.SDK_INT >= 33 && latestThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) {
                    try {
                        val (fpsRc, fpsDetail) = executeSoftnessCommand(service, "device_config put game_overlay $pkg mode=2,fps=$frameTargetFps")
                        log.append(if (fpsRc == 0) "[OK] Stable FPS profile $pkg -> $frameTargetFps FPS\n" else "[SKIP] FPS profile $pkg — ${fpsDetail.lineSequence().firstOrNull().orEmpty()}\n")
                    } catch (error: Throwable) {
                        log.append("[ERROR] FPS profile $pkg — ${error.message ?: error.javaClass.simpleName}\n")
                    }
                }
            }
            for (pkg in targets) {
                if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                    heatStop = true
                    log.append("[THERMAL GUARD] Post-boot batch dihentikan.\n")
                    break
                }
                try {
                    val (rc, detail) = executeSoftnessCommand(service, "cmd game mode performance $pkg")
                    if (rc == 0) {
                        applied++
                        appliedPackages.add(pkg)
                        log.append("[OK] Game Mode Performance: $pkg\n")
                    } else {
                        log.append("[SKIP/UNSUPPORTED] $pkg — ${detail.lineSequence().firstOrNull().orEmpty()}\n")
                    }
                } catch (error: Throwable) {
                    log.append("[ERROR] $pkg — ${error.message ?: error.javaClass.simpleName}\n")
                }
            }
            if (heatStop || latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                heatStop = true
                try { executeSoftnessCommand(service, "cmd power set-fixed-performance-mode-enabled false") } catch (_: Throwable) { }
                for (pkg in targets) {
                    try { executeSoftnessCommand(service, "cmd game mode standard $pkg") } catch (_: Throwable) { }
                }
                log.append("[RESTORE] Performance requests restored to standard because of heat.\n")
            }
            // Clear the pending marker after one complete attempt. Unsupported packages are logged,
            // rather than causing the same failed batch to repeat every time Softness is opened.
            prefs.edit().putBoolean("post_boot_pending", false).commit()
            val finishedHot = heatStop
            mainHandler.post {
                busy = false
                boostActive = !finishedHot && cpuOk
                gameModeActive = !finishedHot && selectedGamePackage in appliedPackages
                outputText = log.toString().takeLast(6000)
                statusText = if (finishedHot) {
                    "Post-boot apply dihentikan Thermal Guard; profil dikembalikan ke normal."
                } else {
                    "Post-boot selesai: CPU ${if (cpuOk) "diterima" else "tidak aktif"}; $applied/${targets.size} paket menerima Game Mode."
                }
            }
        }.apply { name = "Softness-PostBoot-Apply" }.start()
    }

    @Suppress("DEPRECATION")
    private fun refreshDisplayRate() {
        val screen = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
        } catch (_: Throwable) { null }
        val currentHz = try { screen?.refreshRate?.takeIf { it > 0f } ?: 60f } catch (_: Throwable) { 60f }
        val maxHz = try {
            screen?.supportedModes?.maxByOrNull { it.refreshRate }?.refreshRate?.takeIf { it > 0f } ?: currentHz
        } catch (_: Throwable) { currentHz }
        displayHzLabel = String.format(Locale.US, "%.0f Hz", currentHz)
        // FPS_TARGET_CORRECTION_V171: request the display's highest supported cap.
        // 90 Hz -> 90 FPS cap; 120 Hz -> 120 FPS cap; never auto-half 90/120.
        // This is an upper cap, not a forced FPS lock or a measurement of game FPS.
        stableFrameTargetFps = when {
            maxHz >= 110f -> 120
            maxHz >= 85f -> 90
            maxHz >= 55f -> 60
            else -> 30
        }
    }

    private fun openDashboardWithoutPack() {
        showPerformancePackSetup = false
        statusText = "Dashboard dibuka tanpa Performance Pack. Kamu bisa mengunduhnya dari pembukaan berikutnya."
    }

    private fun downloadPerformancePack() {
        if (packDownloading) return
        packDownloading = true
        packDownloadProgress = 0
        packDownloadStatus = "Menghubungkan ke server Softness resmi…"
        Thread {
            var connection: HttpURLConnection? = null
            val tempFile = File(cacheDir, "softness-performance-pack-v1.0.0.zip.part")
            val finalFile = File(filesDir, "softness-performance-pack-v1.0.0.zip")
            try {
                connection = (URL(PERFORMANCE_PACK_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Softness-Reboot/1.9.0")
                    setRequestProperty("Accept", "application/zip")
                }
                connection.connect()
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("Server merespons HTTP $code")
                val contentLength = connection.contentLengthLong
                if (contentLength > 4L * 1024L * 1024L) {
                    throw IOException("Ukuran paket melewati batas aman 4 MiB.")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                BufferedInputStream(connection.inputStream).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > 4L * 1024L * 1024L) {
                                throw IOException("Paket terlalu besar; unduhan dihentikan.")
                            }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            if (contentLength > 0L) {
                                val percent = ((total * 100L) / contentLength).toInt().coerceIn(0, 99)
                                mainHandler.post { packDownloadProgress = percent }
                            }
                        }
                        output.fd.sync()
                    }
                }
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha.equals(PERFORMANCE_PACK_SHA256, ignoreCase = true)) {
                    throw SecurityException("SHA-256 tidak cocok. File ditolak agar tidak memasang paket yang berubah.")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) throw IOException("Tidak dapat menyimpan file paket.")
                extractAndValidatePerformancePack(finalFile)
                getSharedPreferences("softness_performance_pack", MODE_PRIVATE).edit()
                    .putBoolean("downloaded", true)
                    .putString("pack_version", "1.0.0")
                    .putString("pack_sha256", actualSha)
                    .apply()
                mainHandler.post {
                    performancePackReady = true
                    packDownloadProgress = 100
                    packDownloading = false
                    packDownloadStatus = "Paket berhasil diunduh, checksum cocok, dan konfigurasi terpasang."
                    statusText = "Performance Pack 1.0.0 siap dipilih."
                }
            } catch (error: Throwable) {
                tempFile.delete()
                mainHandler.post {
                    packDownloading = false
                    packDownloadStatus = "Unduhan gagal: ${error.message ?: error.javaClass.simpleName}"
                    statusText = packDownloadStatus
                }
            } finally {
                connection?.disconnect()
            }
        }.apply { name = "Softness-Performance-Pack-Download" }.start()
    }

    private fun extractAndValidatePerformancePack(archive: File) {
        val allowedEntries = setOf(
            "manifest.json",
            "profiles/stable-performance.json",
            "catalog/official-updates.json",
            "README.md"
        )
        val extracted = mutableSetOf<String>()
        val destination = File(filesDir, "softness-performance-pack-v1.0.0")
        if (destination.exists()) destination.deleteRecursively()
        if (!destination.mkdirs()) throw IOException("Tidak dapat membuat direktori paket.")
        var totalUncompressed = 0L
        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                if (entry.name !in allowedEntries) throw SecurityException("Entri ZIP tidak diizinkan: ${entry.name}")
                val target = File(destination, entry.name)
                val canonicalRoot = destination.canonicalPath + File.separator
                if (!target.canonicalPath.startsWith(canonicalRoot)) throw SecurityException("Path ZIP tidak aman.")
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        totalUncompressed += count
                        if (totalUncompressed > 1_048_576L) throw IOException("Isi paket melewati batas 1 MiB.")
                        output.write(buffer, 0, count)
                    }
                }
                extracted.add(entry.name)
                zip.closeEntry()
            }
        }
        if (!extracted.containsAll(allowedEntries)) {
            throw IOException("Paket tidak lengkap: ${allowedEntries - extracted}")
        }
        val manifestText = File(destination, "manifest.json").readText()
        val profileText = File(destination, "profiles/stable-performance.json").readText()
        if (!manifestText.contains("\"pack_version\": \"1.0.0\"")) throw IOException("Versi manifest tidak dikenal.")
        if (!profileText.contains("highest_cap_supported_by_display_and_android_profile")) {
            throw IOException("Profil performa tidak sesuai skema.")
        }
    }

    private fun installPerformanceSchedule() {
        if (!performancePackReady) {
            packDownloadStatus = "Unduh dan verifikasi Performance Pack terlebih dahulu."
            return
        }
        getSharedPreferences("softness_performance_pack", MODE_PRIVATE).edit()
            .putBoolean("setup_complete", true)
            .putBoolean("scheduled_install_enabled", true)
            .putLong("scheduled_last_boot_marker", Long.MIN_VALUE)
            .apply()
        showPerformancePackSetup = false
        statusText = "Jadwal profil tersimpan. Softness akan menerapkannya ketika Shizuku sudah aktif dan diizinkan."
        if (permissionGranted && Shizuku.pingBinder()) {
            if (shellService == null) bindShellService() else applyScheduledPerformancePackIfReady()
        } else {
            bindShellService()
        }
    }

    private fun installPackAndReboot() {
        if (!performancePackReady) {
            packDownloadStatus = "Unduh Performance Pack terlebih dahulu."
            return
        }
        if (!Shizuku.pingBinder()) {
            statusText = "Shizuku belum aktif. Untuk menerapkan konfigurasi sistem dan reboot, mulai Shizuku dahulu."
            requestShizukuPermission()
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            statusText = "Izin Shizuku dibutuhkan untuk menerapkan konfigurasi sebelum reboot."
            requestShizukuPermission()
            return
        }
        if (shellService == null) {
            bindShellService()
            statusText = "Softness sedang menyiapkan shell service. Tekan reboot sekali lagi setelah terhubung."
            return
        }
        getSharedPreferences("softness_performance_pack", MODE_PRIVATE).edit()
            .putBoolean("setup_complete", true)
            .putBoolean("scheduled_install_enabled", true)
            .apply()
        showPerformancePackSetup = false
        startSoftnessRebootSequence()
    }

    private fun applyScheduledPerformancePackIfReady() {
        val packPrefs = getSharedPreferences("softness_performance_pack", MODE_PRIVATE)
        if (!packPrefs.getBoolean("downloaded", false) ||
            !packPrefs.getBoolean("scheduled_install_enabled", false)) return
        if (!Shizuku.pingBinder() || !permissionGranted || shellService == null || busy) return
        val bootMarker = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        if (packPrefs.getLong("scheduled_last_boot_marker", Long.MIN_VALUE) == bootMarker) return
        if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
            statusText = "Jadwal performa menunggu suhu turun di bawah level severe."
            return
        }
        packPrefs.edit().putLong("scheduled_last_boot_marker", bootMarker).apply()
        statusText = "Jadwal Performance Pack aktif. Menerapkan profil CPU/Game Mode ke paket yang didukung…"
        loadGameTargets()
        applyPerformanceToDetectedGames()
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
    private fun installationSourceLabel(targetPackage: String): String {
        val installer = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val source = packageManager.getInstallSourceInfo(targetPackage)
                source.installingPackageName ?: source.initiatingPackageName
            } else {
                packageManager.getInstallerPackageName(targetPackage)
            }
        } catch (_: Throwable) {
            null
        }
        return when (installer) {
            "com.android.vending" -> "Play Store"
            "com.sec.android.app.samsungapps" -> "Galaxy Store"
            null, "" -> "APK / sistem / sumber tidak dilaporkan"
            else -> {
                try {
                    val installerInfo = packageManager.getApplicationInfo(installer, 0)
                    "Installer: ${packageManager.getApplicationLabel(installerInfo)}"
                } catch (_: Throwable) {
                    "Installer: $installer"
                }
            }
        }
    }

    private fun classifyGameTarget(info: ApplicationInfo, label: String): Pair<String, Boolean> {
        val identity = (label + " " + info.packageName).lowercase(Locale.ROOT)
        val emulatorOrPortMarkers = listOf(
            "ppsspp", "aethersx2", "aether sx2", "dolphin", "duckstation", "vita3k",
            "citra", "yuzu", "ryujinx", "sudachi", "retroarch", "winlator", "mobox",
            "exagear", "drastic", "redream", "flycast", "pcsx2", "melon", "mupen",
            "openmw", "openlara", "devilution", "xash", "gzdoom", "quad touch",
            "zeta touch", "openxcom", "gamehub", "emulator", " emu"
        )
        val launcherMarkers = listOf(
            "mojo", "zalith", "pojav", "foldcraft", "boardwalk", "jvm"
        )
        val namedGameLauncher = identity.contains("launcher") &&
            listOf("game", "minecraft", "java", "jvm", "craft").any { identity.contains(it) }
        val gameMarkers = listOf(
            "minecraft", "roblox", "efootball", "e-football", "free fire", "freefire",
            "pubg", "mobile legends", "mlbb", "genshin", "call of duty", "codm",
            "honkai", "stumble guys", "game"
        )
        return when {
            emulatorOrPortMarkers.any { identity.contains(it) } -> "EMULATOR / PORT" to true
            launcherMarkers.any { identity.contains(it) } || namedGameLauncher -> "GAME LAUNCHER" to true
            info.category == ApplicationInfo.CATEGORY_GAME || gameMarkers.any { identity.contains(it) } -> "GAME / PORT" to true
            else -> "APP (MANUAL)" to false
        }
    }

    @Suppress("DEPRECATION")
    private fun loadGameTargets() {
        try {
            val discovered = LinkedHashMap<String, ApplicationInfo>()

            // Include game-category packages even when they do not publish a launcher icon.
            val installed = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
            for (info in installed) {
                if (info.packageName == packageName) continue
                val label = try { packageManager.getApplicationLabel(info).toString() } catch (_: Throwable) { info.packageName }
                if (classifyGameTarget(info, label).second) discovered[info.packageName] = info
            }

            // Include every launchable app regardless of installer (Play Store, Galaxy Store,
            // APK/sideload, alternate store, or OEM preload). Unknown games remain selectable.
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val launchables = packageManager.queryIntentActivities(launcherIntent, 0)
            for (resolved in launchables) {
                val info = resolved.activityInfo?.applicationInfo ?: continue
                if (info.packageName == packageName) continue
                discovered.putIfAbsent(info.packageName, info)
            }

            val targets = discovered.values.map { info ->
                val label = try { packageManager.getApplicationLabel(info).toString() } catch (_: Throwable) { info.packageName }
                val classification = classifyGameTarget(info, label)
                GameTarget(
                    label = label,
                    packageName = info.packageName,
                    type = classification.first,
                    origin = installationSourceLabel(info.packageName),
                    isGamingTarget = classification.second
                )
            }.sortedWith(
                compareBy<GameTarget> { if (it.isGamingTarget) 0 else 1 }
                    .thenBy { it.label.lowercase(Locale.getDefault()) }
            )

            gameTargets = targets
            statusText = "Scan selesai: ${targets.size} aplikasi ditemukan, ${targets.count { it.isGamingTarget }} target game/launcher/emulator terdeteksi."
        } catch (error: Throwable) {
            gameTargets = emptyList()
            statusText = "Scan aplikasi gagal: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    private fun applyPerformanceToDetectedGames() {
        val targets = gameTargets.filter { it.isGamingTarget }
        if (targets.isEmpty()) {
            statusText = "Belum ada game/launcher/emulator yang terklasifikasi. Pilih aplikasi dari daftar untuk menerapkan mode satu per satu."
            return
        }
        if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
            statusText = "Penerapan dibatalkan: suhu perangkat berada pada level severe atau lebih tinggi."
            return
        }
        if (!Shizuku.pingBinder()) {
            statusText = "Shizuku tidak aktif. Mulai layanan Shizuku dahulu."
            return
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            requestShizukuPermission()
            return
        }
        val service = shellService
        if (service == null) {
            bindShellService()
            statusText = "Softness shell service sedang disiapkan. Tekan APPLY DETECTED lagi setelah Shizuku terhubung."
            return
        }
        if (busy) return

        busy = true
        statusText = "Menerapkan Game Mode Performance ke ${targets.size} target terdeteksi…"
        Thread {
            val appliedPackages = mutableListOf<String>()
            val fpsConfiguredPackages = mutableListOf<String>()
            var cpuRequestAccepted = false
            val log = StringBuilder()
            var failed = 0
            var stoppedByHeat = false
            // System-wide Android CPU policy request; no frequency/voltage writes.
            try {
                val cpuResponse = service.execute("cmd power set-fixed-performance-mode-enabled true")
                val cpuRc = cpuResponse.substringBefore('\n').removePrefix("EXIT_CODE=").toIntOrNull() ?: -1
                cpuRequestAccepted = cpuRc == 0
                log.append(if (cpuRc == 0) "[OK] CPU Fixed Performance request\n" else "[SKIP] CPU Fixed Performance request (exit $cpuRc)\n")
            } catch (error: Throwable) {
                log.append("[SKIP] CPU request — ${error.message ?: error.javaClass.simpleName}\n")
            }
            for (target in targets) {
                if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                    stoppedByHeat = true
                    log.append("THERMAL GUARD: batch dihentikan karena suhu meningkat.\n")
                    break
                }
                try {
                    if (Build.VERSION.SDK_INT >= 33) {
                        val fpsResponse = service.execute("device_config put game_overlay ${target.packageName} mode=2,fps=${stableFrameTargetFps}")
                        val fpsRc = fpsResponse.substringBefore('\n').removePrefix("EXIT_CODE=").toIntOrNull() ?: -1
                        if (fpsRc == 0) fpsConfiguredPackages.add(target.packageName)
                        log.append(if (fpsRc == 0) "[FPS OK] ${target.packageName} -> ${stableFrameTargetFps} FPS cap\n" else "[FPS SKIP] ${target.packageName} (exit $fpsRc)\n")
                    }
                    val response = service.execute("cmd game mode performance ${target.packageName}")
                    val exitCode = response.substringBefore('\n').removePrefix("EXIT_CODE=").toIntOrNull() ?: -1
                    val detail = response.substringAfter('\n', "").lineSequence().firstOrNull().orEmpty()
                    if (exitCode == 0) {
                        appliedPackages.add(target.packageName)
                        log.append("[OK] ${target.label} (${target.packageName}) — ${target.type}\n")
                    } else {
                        failed++
                        log.append("[SKIP/UNSUPPORTED] ${target.label} (${target.packageName}) — ${detail.ifBlank { "exit $exitCode" }}\n")
                    }
                } catch (error: Throwable) {
                    failed++
                    log.append("[ERROR] ${target.label} (${target.packageName}) — ${error.message ?: error.javaClass.simpleName}\n")
                }
            }

            if (stoppedByHeat || latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                stoppedByHeat = true
                for (pkg in appliedPackages) {
                    try {
                        val response = service.execute("cmd game mode standard $pkg")
                        val rc = response.substringBefore('\n').removePrefix("EXIT_CODE=").toIntOrNull() ?: -1
                        log.append(if (rc == 0) "[THERMAL RESTORE] $pkg -> standard\n" else "[THERMAL RESTORE FAILED] $pkg\n")
                    } catch (_: Throwable) {
                        log.append("[THERMAL RESTORE ERROR] $pkg\n")
                    }
                }
                appliedPackages.clear()
            }

            val successful = appliedPackages.toSet()
            val managedPrefs = getSharedPreferences("softness_performance", MODE_PRIVATE)
            val oldManagedGames = managedPrefs.getStringSet("managed_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
            oldManagedGames.addAll(successful)
            val oldManagedFps = managedPrefs.getStringSet("managed_fps_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
            oldManagedFps.addAll(fpsConfiguredPackages)
            managedPrefs.edit()
                .putStringSet("managed_targets", oldManagedGames)
                .putStringSet("managed_fps_targets", oldManagedFps)
                .putBoolean("managed_cpu", managedPrefs.getBoolean("managed_cpu", false) || cpuRequestAccepted)
                .apply()
            if (getSharedPreferences("softness_performance_pack", MODE_PRIVATE).getBoolean("scheduled_install_enabled", false)) {
                getSharedPreferences("softness_performance_pack", MODE_PRIVATE).edit()
                    .putLong("scheduled_last_boot_marker", System.currentTimeMillis() - SystemClock.elapsedRealtime()).apply()
            }
            val finishedHot = stoppedByHeat
            mainHandler.post {
                busy = false
                outputText = log.toString().takeLast(6000).ifBlank { "Tidak ada hasil dari Game Mode." }
                gameModeActive = !finishedHot && selectedGamePackage in successful
                statusText = if (finishedHot) {
                    "Thermal Guard menghentikan batch dan mengembalikan paket yang sudah diterapkan ke Standard."
                } else {
                    "Game Mode selesai: ${successful.size} berhasil, $failed tidak didukung/gagal dari ${targets.size} target. Lihat System Console."
                }
            }
        }.apply { name = "Softness-GameMode-Batch" }.start()
    }

    private fun rememberSoftnessManagedGame(pkg: String, fpsConfigured: Boolean) {
        if (!pkg.matches(Regex("^[A-Za-z0-9._]+$"))) return
        val prefs = getSharedPreferences("softness_performance", MODE_PRIVATE)
        val games = prefs.getStringSet("managed_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
        games.add(pkg)
        val fps = prefs.getStringSet("managed_fps_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (fpsConfigured) fps.add(pkg)
        prefs.edit().putStringSet("managed_targets", games).putStringSet("managed_fps_targets", fps).apply()
    }

    private fun forgetSoftnessManagedGame(pkg: String, fpsConfigured: Boolean) {
        val prefs = getSharedPreferences("softness_performance", MODE_PRIVATE)
        val games = prefs.getStringSet("managed_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
        val pendingGames = prefs.getStringSet("post_boot_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
        games.remove(pkg)
        pendingGames.remove(pkg)
        val editor = prefs.edit()
            .putStringSet("managed_targets", games)
            .putStringSet("post_boot_targets", pendingGames)
        if (fpsConfigured) {
            val fps = prefs.getStringSet("managed_fps_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
            val pendingFps = prefs.getStringSet("post_boot_fps_targets", emptySet())?.toMutableSet() ?: mutableSetOf()
            fps.remove(pkg)
            pendingFps.remove(pkg)
            editor.putStringSet("managed_fps_targets", fps).putStringSet("post_boot_fps_targets", pendingFps)
        }
        editor.apply()
    }

    /** Removes only settings/files recorded as managed by Softness; never sweeps unrelated apps. */
    /**
     * Reset-only cleanup: remove only the exact FPS overlay value previously written by
     * Softness, disable Softness' fixed-performance request, and delete Softness-local pack
     * files. The currently selected Android/OEM Game Mode is deliberately NOT changed.
     */
    private fun cleanSoftnessManagedPatches() {
        if (busy) return
        val prefs = getSharedPreferences("softness_performance", MODE_PRIVATE)
        val packPrefs = getSharedPreferences("softness_performance_pack", MODE_PRIVATE)
        loadGameTargets()

        val previousGameTargets = LinkedHashSet<String>().apply {
            addAll(prefs.getStringSet("post_boot_targets", emptySet()).orEmpty())
            addAll(prefs.getStringSet("managed_targets", emptySet()).orEmpty())
        }
        val fpsCandidates = LinkedHashSet<String>().apply {
            addAll(prefs.getStringSet("post_boot_fps_targets", emptySet()).orEmpty())
            addAll(prefs.getStringSet("managed_fps_targets", emptySet()).orEmpty())
            // Legacy Softness builds wrote the same FPS overlay while processing game targets.
            addAll(previousGameTargets)
        }
        val legacyScan = fpsCandidates.isEmpty()
        if (legacyScan) {
            gameTargets.filter { it.isGamingTarget }
                .mapTo(fpsCandidates) { it.packageName }
        }

        // Never treat Samsung Game Booster system components as game packages to clean.
        // They are OEM services, not user games; leave all of their configuration untouched.
        val protectedOemPackages = setOf(
            "com.samsung.android.game.gos",
            "com.samsung.android.game.gamehome"
        )
        val safeFpsTargets = fpsCandidates
            .filter { it.matches(Regex("^[A-Za-z0-9._]+$")) }
            .filterNot { it in protectedOemPackages }
            .toSortedSet()

        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            statusText = "Ditemukan ${safeFpsTargets.size} kandidat FPS overlay dan satu permintaan CPU Softness. Hubungkan Shizuku untuk reset; belum ada pengaturan yang diubah."
            if (Shizuku.pingBinder()) requestShizukuPermission()
            return
        }
        val service = shellService
        if (service == null) {
            bindShellService()
            statusText = "Menyiapkan Shizuku UserService untuk reset Softness. Tekan RESET sekali lagi setelah terhubung."
            return
        }
        if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
            statusText = "Reset ditahan sementara: suhu perangkat severe. Dinginkan perangkat dahulu."
            return
        }

        busy = true
        packPrefs.edit().putBoolean("scheduled_install_enabled", false).apply()
        statusText = "Mereset konfigurasi Softness saja; pilihan Game Mode Android tidak disentuh…"

        Thread {
            val log = StringBuilder("=== SOFTNESS RESET-ONLY CLEANER ===\n")
            log.append("Game Mode selection: NOT CHANGED\n")
            log.append("Game Mode command count: 0\n")
            log.append("FPS overlay candidates: ").append(safeFpsTargets.size).append('\n')
            if (legacyScan) log.append("[LEGACY SCAN] IDs recovered from recognised game/launcher/emulator apps.\n")
            (fpsCandidates intersect protectedOemPackages).forEach {
                log.append("[OEM PROTECTED] Left untouched: ").append(it).append('\n')
            }

            val remainingFps = mutableSetOf<String>()
            var resetFps = 0
            var alreadyClean = 0
            var foreignConfig = 0

            fun command(command: String): Pair<Int, String> = executeSoftnessCommand(service, command)

            safeFpsTargets.forEach { pkg ->
                if (latestThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
                    remainingFps.add(pkg)
                    log.append("[HEAT HOLD] FPS overlay check skipped: ").append(pkg).append('\n')
                    return@forEach
                }
                try {
                    val (readRc, currentValueRaw) = command("device_config get game_overlay $pkg")
                    val currentValue = currentValueRaw.trim()
                    if (readRc != 0) {
                        remainingFps.add(pkg)
                        log.append("[CHECK FAILED] ").append(pkg).append(" — ")
                            .append(currentValue.lineSequence().firstOrNull().orEmpty())
                            .append(" (exit ").append(readRc).append(")\n")
                        return@forEach
                    }

                    if (currentValue.isBlank() || currentValue == "null") {
                        alreadyClean++
                        log.append("[ALREADY CLEAN] No game_overlay key: ").append(pkg).append('\n')
                        return@forEach
                    }

                    // Only delete the precise value written by Softness v1.7-v1.9.
                    // Preserve OEM/user values and any overlay containing extra settings.
                    val isSoftnessValue = currentValue.matches(
                        Regex("mode=2,fps=(30|40|45|60|90|120)")
                    )
                    if (!isSoftnessValue) {
                        foreignConfig++
                        log.append("[LEFT UNTOUCHED] Non-Softness game_overlay value for ")
                            .append(pkg).append(": ").append(currentValue.take(120)).append('\n')
                        return@forEach
                    }

                    val (deleteRc, deleteOutput) = command("device_config delete game_overlay $pkg")
                    val (verifyRc, verifyValueRaw) = command("device_config get game_overlay $pkg")
                    val verifyValue = verifyValueRaw.trim()
                    val deleted = verifyRc == 0 && (verifyValue.isBlank() || verifyValue == "null")
                    if (deleted) {
                        resetFps++
                        log.append("[RESET] Removed Softness FPS overlay: ").append(pkg)
                            .append(if (deleteOutput.isNotBlank()) " — ${deleteOutput.lineSequence().firstOrNull().orEmpty()}" else "")
                            .append("\n")
                    } else {
                        remainingFps.add(pkg)
                        log.append("[RESET FAILED] ").append(pkg)
                            .append(" — delete exit ").append(deleteRc)
                            .append("; verify exit ").append(verifyRc)
                            .append("; remaining value: ").append(verifyValue.take(120)).append('\n')
                    }
                } catch (error: Throwable) {
                    remainingFps.add(pkg)
                    log.append("[ERROR] FPS reset ").append(pkg).append(" — ")
                        .append(error.message ?: error.javaClass.simpleName).append('\n')
                }
            }

            // The old Softness sequence enabled this system-wide request without preserving
            // a previous value. Reset it to Android's normal dynamic policy; do not touch Game Mode.
            var cpuRemaining = true
            var cpuReset = false
            try {
                val (cpuRc, cpuDetail) = command("cmd power set-fixed-performance-mode-enabled false")
                cpuReset = cpuRc == 0
                cpuRemaining = !cpuReset
                log.append(if (cpuReset) "[RESET] Softness Fixed Performance request disabled" else "[RESET FAILED] CPU request")
                    .append(if (cpuDetail.isNotBlank()) " — ${cpuDetail.lineSequence().firstOrNull().orEmpty()}" else "")
                    .append(" (exit ").append(cpuRc).append(")\n")
            } catch (error: Throwable) {
                cpuRemaining = true
                log.append("[ERROR] CPU reset — ").append(error.message ?: error.javaClass.simpleName).append('\n')
            }

            // Remove only app-private files created by Softness. Never purge game caches or saves.
            val localFiles = listOf(
                File(filesDir, "softness-performance-pack-v1.0.0.zip"),
                File(filesDir, "softness-performance-pack-v1.0.0"),
                File(cacheDir, "softness-performance-pack-v1.0.0.zip.part")
            )
            var localRemoved = 0
            var localDeleteFailures = 0
            localFiles.forEach { file ->
                if (file.exists()) {
                    val deleted = try { if (file.isDirectory) file.deleteRecursively() else file.delete() } catch (_: Throwable) { false }
                    if (deleted) localRemoved++ else {
                        localDeleteFailures++
                        log.append("[LOCAL DELETE FAILED] ").append(file.name).append('\n')
                    }
                }
            }

            val bookkeepingSaved = prefs.edit()
                .putBoolean("post_boot_pending", false)
                .putStringSet("post_boot_targets", emptySet())
                .putStringSet("managed_targets", emptySet())
                .putStringSet("post_boot_fps_targets", remainingFps)
                .putStringSet("managed_fps_targets", remainingFps)
                .putBoolean("post_boot_cpu", cpuRemaining)
                .putBoolean("managed_cpu", cpuRemaining)
                .commit()

            val resetComplete = remainingFps.isEmpty() && !cpuRemaining && localDeleteFailures == 0 && bookkeepingSaved
            if (resetComplete) {
                packPrefs.edit()
                    .clear()
                    .putBoolean("setup_complete", true)
                    .putBoolean("setup_skipped", true)
                    .putBoolean("downloaded", false)
                    .commit()
            }

            log.append("FPS overlays reset: ").append(resetFps).append("; already clean: ").append(alreadyClean)
                .append("; foreign/OEM config left untouched: ").append(foreignConfig)
                .append("; pending: ").append(remainingFps.size).append('\n')
            log.append("CPU policy reset: ").append(if (cpuReset) "yes" else "pending").append('\n')
            log.append("Game Mode selection: NOT CHANGED (no mode command was executed).\n")
            log.append("Softness local pack files removed: ").append(localRemoved)
                .append("; delete failures: ").append(localDeleteFailures).append('\n')
            log.append("Game data, shader caches, app caches and user files were NOT deleted.\n")

            mainHandler.post {
                busy = false
                performancePackReady = false
                boostActive = cpuRemaining
                // UI tracking only; Android's selected Game Mode is deliberately untouched.
                gameModeActive = false
                outputText = log.toString().takeLast(6000)
                statusText = if (resetComplete) {
                    "Reset Softness selesai. FPS overlay milik Softness dihapus dan CPU dikembalikan ke kebijakan dinamis. Pilihan Game Mode tidak diubah."
                } else {
                    "Reset sebagian selesai. ${remainingFps.size} overlay, CPU, atau penyimpanan status masih perlu diperiksa. Pilihan Game Mode tetap tidak diubah."
                }
            }
        }.apply { name = "Softness-Reset-Only-Cleaner" }.start()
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
    displayHzLabel: String,
    stableFrameTargetFps: Int,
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
    onRefreshGames: () -> Unit,
    onApplyDetectedGames: () -> Unit,
    onCleanSoftnessPatches: () -> Unit,
    onDiagnostics: () -> Unit,
    onReboot: () -> Unit
) {
    var showRebootDialog by remember { mutableStateOf(false) }
    var showOptimizeDialog by remember { mutableStateOf(false) }
    var showPatchCleanupDialog by remember { mutableStateOf(false) }
    var gameMenuExpanded by remember { mutableStateOf(false) }
    var gameSearchQuery by remember { mutableStateOf("") }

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
                Text("Softness hanya memeriksa penggunaan RAM. Proses aplikasi, cache shader game, dan cache renderer tidak dipaksa dihapus agar sesi berikutnya tidak perlu membangun cache dari awal.", color = SoftText, fontSize = 11.sp)
                PrimaryAction(
                    "SAFE RAM CHECK • NO CACHE DELETE",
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
                Text("${gameTargets.size} aplikasi terindeks • ${gameTargets.count { it.isGamingTarget }} game/launcher/emulator dikenali", color = SoftText, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    SecondaryAction("RESCAN APPS", Modifier.weight(1f), enabled = !busy, onClick = onRefreshGames)
                    PrimaryAction("APPLY DETECTED (${gameTargets.count { it.isGamingTarget }})", Modifier.weight(1.25f), enabled = permissionGranted && !busy && gameTargets.any { it.isGamingTarget } && thermalStatus < PowerManager.THERMAL_STATUS_SEVERE, onClick = onApplyDetectedGames)
                }
                OutlinedTextField(
                    value = gameSearchQuery,
                    onValueChange = { gameSearchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Cari nama / package game, launcher, emulator") },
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
                        gameTargets.filter { target ->
                            gameSearchQuery.isBlank() || target.label.contains(gameSearchQuery, true) ||
                                target.packageName.contains(gameSearchQuery, true) || target.type.contains(gameSearchQuery, true) ||
                                target.origin.contains(gameSearchQuery, true)
                        }.forEach { target ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(target.label, fontWeight = FontWeight.Bold)
                                        Text("${target.type} • ${target.origin}", fontSize = 9.sp, color = Aqua)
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
                Text("MAX FPS CAP • ${stableFrameTargetFps} FPS • SCREEN ${displayHzLabel}", color = Aqua, fontSize = 10.sp, fontWeight = FontWeight.Black)
                Text("Softness meminta batas atas tertinggi sesuai layar (90 Hz → 90, 120 Hz → 120), bukan menurunkan 90/120 menjadi setengahnya. Ini bukan pengunci atau pengukur FPS; FPS aktual tetap mengikuti kemampuan game, perangkat, dan dukungan Android/OEM.", color = SoftText, fontSize = 10.sp)
            }

            PremiumPanel("PATCH CLEANER", "Detect & remove Softness-managed performance changes") {
                Text(
                    "Pindai catatan Softness. Jika versi lama tidak menyimpan daftar paket, pindai game/launcher/emulator yang dikenali dan kembalikan Game Mode/FPS overlay ke standar. CPU Fixed Performance dipulihkan dan file Performance Pack milik Softness dihapus. Ini membersihkan konfigurasi Softness, bukan memperbaiki firmware atau bug Android yang tidak teridentifikasi.",
                    color = SoftText, fontSize = 11.sp
                )
                PrimaryAction(
                    "SCAN & DELETE SOFTNESS PATCHES",
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = { showPatchCleanupDialog = true }
                )
                Text(
                    "Tidak menghapus game, save, foto, data aplikasi, driver Mali, firmware, atau cache aplikasi lain. Bug Android/firmware tidak dapat dihapus oleh pembersih konfigurasi ini.",
                    color = Color(0xFF7F91A9), fontSize = 10.sp
                )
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
            text = { Text("Softness akan memindai game, launcher, emulator, dan port yang terpasang; meminta CPU / Game Mode Performance untuk paket yang didukung; menjalankan housekeeping RAM / cache yang aman; menyimpan profil post-boot; lalu merestart perangkat. Thermal Guard akan membatalkan urutan jika suhu mencapai level severe. Simpan pekerjaan terlebih dahulu.") },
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
    if (showPatchCleanupDialog) {
        AlertDialog(
            onDismissRequest = { showPatchCleanupDialog = false },
            title = { Text("Hapus semua patch Softness?", fontWeight = FontWeight.Black) },
            text = {
                Text(
                    "Softness hanya akan membaca lalu menghapus FPS overlay yang nilainya persis dibuat Softness, mematikan permintaan Fixed Performance milik Softness, dan menghapus file Performance Pack miliknya. Pilihan Game Mode Android/OEM tidak disentuh dan tidak diganti ke Standard atau Performance. Nilai overlay milik OEM/aplikasi lain dibiarkan. Shizuku diperlukan. Data game, shader cache, dan cache aplikasi tidak dihapus."
                )
            },
            confirmButton = {
                TextButton(onClick = { showPatchCleanupDialog = false; onCleanSoftnessPatches() }) {
                    Text("DELETE SOFTNESS PATCHES", color = Red, fontWeight = FontWeight.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPatchCleanupDialog = false }) { Text("CANCEL") }
            },
            containerColor = Panel,
            titleContentColor = Color.White,
            textContentColor = SoftText
        )
    }

}

@Composable
private fun PerformancePackSetupScreen(
    packReady: Boolean,
    downloading: Boolean,
    progress: Float,
    status: String,
    permissionGranted: Boolean,
    busy: Boolean,
    onDownload: () -> Unit,
    onInstallSchedule: () -> Unit,
    onDirectReboot: () -> Unit,
    onConnectShizuku: () -> Unit,
    onOpenDashboard: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101E35), Ink, Color(0xFF050810))))) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            HeaderCard(0, false)
            PremiumPanel("FIRST RUN • STABLE PERFORMANCE PACK", "Verified configuration • CPU / GPU policy • Frame and memory guard") {
                if (!packReady) {
                    Text(
                        "Softness akan mengunduh paket konfigurasi performa resmi milik Softness, memeriksa SHA-256, lalu memasang profil yang kompatibel. Paket ini bukan firmware atau driver GPU; pembaruan besar untuk launcher/emulator tetap diunduh terpisah dari pengembang aslinya.",
                        color = SoftText, fontSize = 12.sp
                    )
                    if (downloading) {
                        LinearProgressIndicator(progress = progress.coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth().height(8.dp), color = Aqua, trackColor = Color(0xFF26374F))
                        Text("MENGUNDUH ${(progress * 100).toInt()}%", color = Aqua, fontSize = 11.sp, fontWeight = FontWeight.Black)
                    }
                    Text(status, color = SoftText, fontSize = 11.sp)
                    PrimaryAction("DOWNLOAD PERFORMANCE PACK", Modifier.fillMaxWidth(), enabled = !downloading, onClick = onDownload)
                    SecondaryAction("BUKA DASHBOARD TANPA PACK", Modifier.fillMaxWidth(), enabled = !downloading, onClick = onOpenDashboard)
                } else {
                    Text("ANDA SUDAH SIAP", color = Green, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Text(
                        "Performance Pack 1.0.0 sudah terunduh, checksum cocok, dan profil konfigurasi sudah terpasang. Pilih pemasangan jadwal atau langsung terapkan profil lalu reboot sistem.",
                        color = SoftText, fontSize = 12.sp
                    )
                    Text(status, color = SoftText, fontSize = 11.sp)
                    PrimaryAction("INSTALL JADWAL", Modifier.fillMaxWidth(), enabled = !busy, onClick = onInstallSchedule)
                    Button(
                        onClick = onDirectReboot,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        enabled = permissionGranted && !busy,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9E475B), contentColor = Color.White, disabledContainerColor = Color(0xFF31445B), disabledContentColor = SoftText)
                    ) { Text("LANGSUNG REBOOTING SISTEM", fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.4.sp) }
                    if (!permissionGranted) {
                        Text("Untuk reboot langsung, Shizuku harus aktif dan sudah memberi izin ke Softness.", color = Amber, fontSize = 10.sp)
                        SecondaryAction("CONNECT SHIZUKU", Modifier.fillMaxWidth(), enabled = !busy, onClick = onConnectShizuku)
                    }
                }
            }
            PremiumPanel("APA YANG DIPASANG", "Safe non-root performance policy") {
                Text("• CPU: permintaan Fixed Performance Mode melalui Shizuku, bukan overclock.\n• GPU: Android/OEM Game Mode untuk game yang mendukung.\n• Frame: FPS cap tertinggi yang cocok dengan refresh rate dan profil Android; bukan FPS unlocker.\n• Memory: pemantauan RAM dan Thermal Guard; tidak membunuh aplikasi secara agresif.\n• Renderer: tidak mengganti driver Mali atau file sistem.", color = SoftText, fontSize = 11.sp, lineHeight = 17.sp)
            }
            Text("SOFTNESS REBOOT • FIRST-RUN SETUP • Semua intervensi bergantung Android, game, dan firmware.", color = Color(0xFF657890), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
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
