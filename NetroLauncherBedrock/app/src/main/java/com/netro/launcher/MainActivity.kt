package com.netro.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PackageInfo
import android.content.pm.ActivityInfo
import android.content.ComponentName
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class MainActivity : Activity() {
    private val minecraftPackage = "com.mojang.minecraftpe"
    private val gamePackageKey = "active_minecraft_package"
    private val gameNameKey = "active_minecraft_label"
    private val performanceProfileKey = "performance_profile"
    private data class GameCandidate(
        val packageName: String,
        val label: String,
        val versionName: String,
        val installer: String,
        val confidence: Int
    )
    private val ink = 0xFF17191C.toInt()
    private val muted = 0xFF777D85.toInt()
    private val paper = 0xFFF2F3F5.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val line = 0xFFE2E5E9.toInt()
    private val accent = 0xFF25292E.toInt()
    private lateinit var pageHost: LinearLayout
    private lateinit var statusValue: TextView
    private lateinit var headerTitle: TextView
    private var activeTab = "HOME"
    private var pendingExport: File? = null
    private val prefs by lazy { getSharedPreferences(NetroControls.PREFS, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetroProfileStore.ensureInitialized(getSharedPreferences(NetroControls.PREFS, MODE_PRIVATE))
        autoDetectMinecraftPackage()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.statusBarColor = paper
        window.navigationBarColor = paper
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        buildShell()
        renderPage()
    }

    override fun onResume() {
        super.onResume()
        autoDetectMinecraftPackage()
        if (::statusValue.isInitialized) statusValue.text = installedVersionLabel()
        if (::pageHost.isInitialized) renderPage()
    }

    private fun buildShell() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(paper)
        }
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(12), dp(14))
            background = rounded(white, 22)
        }
        val brand = TextView(this).apply {
            text = "N  NETRO\n     BEDROCK"
            setTextColor(ink)
            textSize = 19f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        rail.addView(brand, LinearLayout.LayoutParams(-1, dp(68)))
        val navItems = listOf("HOME" to "⌂  Home", "VERSIONS" to "▦  Versions", "PACKS" to "⬡  Packs", "WORLDS" to "▣  Worlds", "CONTROLS" to "✣  Controls", "TOOLS" to "⚒  Tools")
        navItems.forEach { (key, label) ->
            val nav = TextView(this).apply {
                text = label
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(if (key == activeTab) white else muted)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                background = rounded(if (key == activeTab) accent else 0x00000000, 12)
                setOnClickListener {
                    activeTab = key
                    rebuildRailSelection()
                    renderPage()
                }
                tag = key
            }
            rail.addView(nav, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(5) })
        }
        val spacer = View(this)
        rail.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))
        rail.addView(TextView(this).apply {
            text = "BUILD 1.3.0\nDEVELOPER BY IMZYY"
            textSize = 9f
            setTextColor(muted)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(8))
        }
        headerTitle = TextView(this).apply {
            text = "BEDROCK CONTROL CENTER"
            textSize = 16f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(ink)
        }
        top.addView(headerTitle, LinearLayout.LayoutParams(0, dp(42), 1f))
        val statusLabel = TextView(this).apply {
            text = "MINECRAFT  "
            textSize = 10f
            setTextColor(muted)
            typeface = Typeface.DEFAULT_BOLD
        }
        top.addView(statusLabel)
        statusValue = TextView(this).apply {
            text = installedVersionLabel()
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ink)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = rounded(white, 20, line)
        }
        top.addView(statusValue)
        body.addView(top)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        pageHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3), dp(4), dp(3), dp(14))
        }
        scroll.addView(pageHost)
        body.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(rail, LinearLayout.LayoutParams(dp(174), -1).apply { setMargins(dp(10), dp(10), dp(8), dp(10)) })
        root.addView(body, LinearLayout.LayoutParams(0, -1, 1f))
        setContentView(root)
    }

    private fun rebuildRailSelection() {
        val root = (findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as? LinearLayout) ?: return
        val rail = root.getChildAt(0) as? LinearLayout ?: return
        for (i in 0 until rail.childCount) {
            val v = rail.getChildAt(i)
            val key = v.tag as? String ?: continue
            (v as? TextView)?.apply {
                setTextColor(if (key == activeTab) white else muted)
                background = rounded(if (key == activeTab) accent else 0x00000000, 12)
            }
        }
    }

    private fun renderPage() {
        pageHost.removeAllViews()
        headerTitle.text = when (activeTab) {
            "HOME" -> "BEDROCK CONTROL CENTER"
            "VERSIONS" -> "VERSION MANAGER"
            "PACKS" -> "ADD-ON LIBRARY"
            "WORLDS" -> "WORLD MANAGER"
            "CONTROLS" -> "HUD PROFILES & CONTROLS"
            else -> "TOOLS & CONVERTERS"
        }
        when (activeTab) {
            "HOME" -> pageHome()
            "VERSIONS" -> pageVersions()
            "PACKS" -> pagePacks()
            "WORLDS" -> pageWorlds()
            "CONTROLS" -> pageControls()
            else -> pageTools()
        }
    }

    private fun pageHome() {
        val hero = cardContainer()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(label("NETRO LAUNCHER", 11f, muted, true))
        left.addView(label("YOUR BEDROCK.\nYOUR RULES.", 29f, ink, true).apply { setLineSpacing(dp(1).toFloat(), 0.96f) })
        left.addView(label("A clean command center for worlds, add-ons and your Minecraft setup.", 12f, muted, false))
        val launch = actionButton("▶  PLAY MINECRAFT") { launchMinecraft() }
        left.addView(launch, LinearLayout.LayoutParams(dp(210), dp(46)).apply { topMargin = dp(16) })
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        val emblem = TextView(this).apply {
            text = "N\n▦"
            gravity = Gravity.CENTER
            textSize = 38f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(white)
            background = rounded(accent, 20)
        }
        row.addView(emblem, LinearLayout.LayoutParams(dp(126), dp(126)))
        hero.addView(row)
        pageHost.addView(hero, matchWrap().apply { bottomMargin = dp(12) })

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        stats.addView(statCard("GAME STATUS", installedVersionLabel(), "Detected from Android"), weightParams())
        stats.addView(statCard("IMPORT CENTER", "3 FILE TYPES", ".mcpack  ·  .mcaddon  ·  .mcworld"), weightParams())
        stats.addView(statCard("CONTROL PRESETS", "12 BUTTONS", "Custom layout preview"), weightParams())
        pageHost.addView(stats, matchWrap().apply { bottomMargin = dp(12) })

        val quick = cardContainer()
        quick.addView(label("QUICK ACCESS", 13f, ink, true))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(miniAction("Import Add-on", "Open pack in Minecraft") { chooseMinecraftFile(false) }, weightParams())
        actions.addView(miniAction("Import World", "Open .mcworld file") { chooseMinecraftFile(true) }, weightParams())
        actions.addView(miniAction("Browse Packs", "Community creations") { openUrl("https://www.curseforge.com/minecraft-bedrock") }, weightParams())
        quick.addView(actions, matchWrap())
        pageHost.addView(quick, matchWrap().apply { bottomMargin = dp(10) })

        val credit = cardContainer()
        credit.addView(label("NETRO LAUNCHER BEDROCK  ·  v1.3.0", 10f, muted, true))
        credit.addView(label("Developer By Imzyy", 15f, ink, true))
        pageHost.addView(credit)
    }

    private fun pageVersions() {
        val current = cardContainer()
        current.addView(label("ACTIVE INSTALLATION", 11f, muted, true))
        current.addView(label(installedVersionLabel(), 26f, ink, true))
        current.addView(label(installedVersionDetails(), 11f, muted, false))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(actionButton("▶  LAUNCH CURRENT VERSION") { launchMinecraft() }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(8); topMargin = dp(12) })
        buttons.addView(secondaryButton("OPEN OFFICIAL STORE") { openUrl("https://play.google.com/store/apps/details?id=com.mojang.minecraftpe") }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { topMargin = dp(12) })
        current.addView(buttons)
        pageHost.addView(current, matchWrap().apply { bottomMargin = dp(12) })

        val detector = cardContainer()
        detector.addView(label("UNIVERSAL GAME DETECTOR", 14f, ink, true))
        detector.addView(label("Netro mencari aplikasi yang menampilkan ikon launcher dan memiliki nama atau package terkait Minecraft/Bedrock. Instalasi resmi, preview, dan distribusi toko lain dapat dikenali selama aplikasi terpasang dan terlihat oleh Android. Untuk package dengan nama tidak biasa, pilih manual dari daftar aplikasi yang bisa dibuka.", 11f, muted, false))
        detector.addView(actionButton("⌕  SCAN MINECRAFT INSTALLATIONS") { showGameAppPicker(false) }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(9) })
        detector.addView(secondaryButton("CHOOSE FROM INSTALLED APPS") { showGameAppPicker(true) }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        pageHost.addView(detector, matchWrap().apply { bottomMargin = dp(12) })

        val installer = cardContainer()
        installer.addView(label("INSTALL / SWITCH BEDROCK VERSION", 14f, ink, true))
        installer.addView(label("Pilih APK Minecraft Bedrock yang kamu miliki secara sah. Android akan membuka installer sistem untuk memeriksa tanda tangan, kompatibilitas, dan izin instalasi. Versi lama mungkin ditolak Android sebagai downgrade.", 12f, muted, false))
        installer.addView(actionButton("⇧  SELECT MINECRAFT APK") { chooseMinecraftApk() }, LinearLayout.LayoutParams(dp(230), dp(44)).apply { topMargin = dp(12) })
        pageHost.addView(installer, matchWrap().apply { bottomMargin = dp(12) })

        val note = cardContainer()
        note.addView(label("VERSION STORAGE NOTES", 13f, ink, true))
        note.addView(label("Netro tidak mengunduh atau membundel APK Minecraft. Android biasanya hanya memasang satu aplikasi untuk package ID yang sama; multi-instance berdampingan belum tersedia. Untuk berpindah versi, gunakan APK yang cocok dan biarkan installer Android melakukan validasi. Backup world terlebih dahulu sebelum mengganti versi.", 12f, muted, false))
        pageHost.addView(note)
    }

    private fun installedVersionDetails(): String {
        val selectedPackage = activeGamePackage()
        return try {
            val info = getGamePackageInfo(selectedPackage)
            @Suppress("DEPRECATION")
            val versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            val installed = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(info.firstInstallTime))
            val updated = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(info.lastUpdateTime))
            val installer = installerLabel(selectedPackage)
            "App: ${gameApplicationLabel(selectedPackage)}\nPackage: $selectedPackage\nVersion: ${info.versionName ?: "installed"} ($versionCode)\nInstaller reported by Android: $installer\nFirst installed: $installed · Updated: $updated"
        } catch (_: Exception) {
            "Belum ada instalasi Minecraft yang terpilih. Tekan Scan Minecraft Installations atau pilih aplikasi secara manual."
        }
    }

    private fun getGamePackageInfo(packageName: String): PackageInfo {
        return if (android.os.Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
    }

    private fun gameApplicationLabel(packageName: String): String {
        val info = getGamePackageInfo(packageName)
        return info.applicationInfo?.loadLabel(packageManager)?.toString() ?: packageName
    }

    private fun installerLabel(packageName: String): String {
        return try {
            val installer = if (android.os.Build.VERSION.SDK_INT >= 30) {
                packageManager.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstallerPackageName(packageName)
            }
            installer ?: "Unknown / not reported"
        } catch (_: Exception) {
            "Unknown / not reported"
        }
    }

    private fun queryLaunchableApps(): List<GameCandidate> {
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (android.os.Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(launchIntent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
        }
        return resolved.mapNotNull { resolve ->
            val activityInfo = resolve.activityInfo ?: return@mapNotNull null
            val appInfo = activityInfo.applicationInfo ?: return@mapNotNull null
            val pkg = activityInfo.packageName ?: return@mapNotNull null
            if (pkg == packageName || !appInfo.enabled) return@mapNotNull null
            val label = try { appInfo.loadLabel(packageManager).toString() } catch (_: Exception) { pkg }
            val packageInfo = try { getGamePackageInfo(pkg) } catch (_: Exception) { null }
            GameCandidate(
                packageName = pkg,
                label = label,
                versionName = packageInfo?.versionName ?: "unknown",
                installer = installerLabel(pkg),
                confidence = minecraftMatchScore(pkg, label)
            )
        }.distinctBy { it.packageName }
            .sortedWith(compareByDescending<GameCandidate> { it.confidence }.thenBy { it.label.lowercase(Locale.ROOT) })
    }

    private fun minecraftMatchScore(packageName: String, label: String): Int {
        val pkg = packageName.lowercase(Locale.ROOT)
        val name = label.lowercase(Locale.ROOT)
        var score = 0
        if (pkg == minecraftPackage) score += 100
        if (pkg.contains("minecraft")) score += 80
        if (pkg.contains("bedrock")) score += 70
        if (pkg.contains("mojang")) score += 45
        if (name.contains("minecraft")) score += 90
        if (name.contains("bedrock")) score += 70
        return score
    }

    private fun autoDetectMinecraftPackage() {
        val current = prefs.getString(gamePackageKey, null)
        if (!current.isNullOrBlank()) {
            try {
                getGamePackageInfo(current)
                return
            } catch (_: Exception) {
                prefs.edit().remove(gamePackageKey).remove(gameNameKey).apply()
            }
        }
        val detected = queryLaunchableApps().firstOrNull { it.confidence > 0 }
        if (detected != null) {
            prefs.edit().putString(gamePackageKey, detected.packageName).putString(gameNameKey, detected.label).apply()
        }
    }

    private fun activeGamePackage(): String {
        val selected = prefs.getString(gamePackageKey, null)
        if (!selected.isNullOrBlank()) {
            try { getGamePackageInfo(selected); return selected } catch (_: Exception) { }
        }
        autoDetectMinecraftPackage()
        return prefs.getString(gamePackageKey, minecraftPackage) ?: minecraftPackage
    }

    private fun showGameAppPicker(includeAllApps: Boolean) {
        val all = queryLaunchableApps()
        val candidates = if (includeAllApps) all else all.filter { it.confidence > 0 }
        if (candidates.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Minecraft tidak ditemukan")
                .setMessage("Tidak ada aplikasi launcher dengan nama Minecraft/Bedrock yang terdeteksi. Pastikan game terpasang, atau pilih daftar aplikasi lain untuk memilih package yang namanya sudah diubah.")
                .setPositiveButton("PILIH APLIKASI LAIN") { _, _ -> showGameAppPicker(true) }
                .setNegativeButton("TUTUP", null)
                .show()
            return
        }
        val labels = candidates.map { candidate ->
            "${candidate.label}  ·  ${candidate.versionName}\n${candidate.packageName}\nInstaller: ${candidate.installer}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (includeAllApps) "Pilih aplikasi terpasang" else "Minecraft installations")
            .setItems(labels) { _, which ->
                val selected = candidates[which]
                prefs.edit().putString(gamePackageKey, selected.packageName).putString(gameNameKey, selected.label).apply()
                if (::statusValue.isInitialized) statusValue.text = installedVersionLabel()
                renderPage()
                Toast.makeText(this, "${selected.label} dipilih sebagai game aktif.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun openSelectedGameAppSettings() {
        val pkg = activeGamePackage()
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        } catch (_: Exception) {
            Toast.makeText(this, "Pengaturan aplikasi tidak tersedia pada perangkat ini.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyPerformancePreset(profile: String) {
        val values = when (profile) {
            "smooth" -> Triple(0.84f, 0.62f, "Smooth")
            "visual" -> Triple(1.08f, 0.96f, "Visual")
            else -> Triple(0.96f, 0.82f, "Balanced")
        }
        prefs.edit()
            .putString(performanceProfileKey, values.third)
            .putFloat(NetroControls.KEY_HUD_SCALE, values.first)
            .putFloat(NetroControls.KEY_HUD_OPACITY, values.second)
            .apply()
        NetroAccessibilityService.instance?.refreshHud()
        Toast.makeText(this, "Profil ${values.third} Netro diterapkan. Pengaturan grafis Minecraft tetap diatur di dalam game.", Toast.LENGTH_LONG).show()
        if (::pageHost.isInitialized && activeTab == "TOOLS") renderPage()
    }

    private fun pagePacks() {
        val import = cardContainer()
        import.addView(label("RESOURCE PACK MANAGER", 14f, ink, true))
        import.addView(label("Impor .mcpack yang berisi module resources. Netro memeriksa manifest.json, mencatat pack yang pernah diimpor, lalu menyerahkan file ke Minecraft untuk proses instalasi.", 12f, muted, false))
        import.addView(actionButton("＋  IMPORT RESOURCE PACK (.MCPACK)") { chooseMinecraftFile(false) }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        import.addView(secondaryButton("VERIFY MANIFEST + SHA-256") { choosePackForReview() }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(7) })
        pageHost.addView(import, matchWrap().apply { bottomMargin = dp(10) })

        val behavior = cardContainer()
        behavior.addView(label("BEHAVIOR PACK MANAGER", 14f, ink, true))
        behavior.addView(label("Impor behavior pack atau add-on gabungan. Netro mengenali module data/script/resources berdasarkan manifest, termasuk lebih dari satu pack di dalam .mcaddon.", 12f, muted, false))
        behavior.addView(actionButton("＋  IMPORT BEHAVIOR PACK / ADD-ON") { chooseMinecraftFile(false) }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        pageHost.addView(behavior, matchWrap().apply { bottomMargin = dp(10) })

        val catalog = cardContainer()
        catalog.addView(label("CREATOR CATALOG", 14f, ink, true))
        catalog.addView(label("Browse resource packs, behavior packs, maps, add-ons and visual packs made by creators. Downloads and creator permissions remain on the original platform.", 12f, muted, false))
        catalog.addView(secondaryButton("BROWSE BEDROCK PROJECTS  ↗") { openUrl("https://www.curseforge.com/minecraft-bedrock") }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        pageHost.addView(catalog, matchWrap().apply { bottomMargin = dp(10) })

        val history = cardContainer()
        history.addView(label("IMPORTED PACK HISTORY", 14f, ink, true))
        history.addView(label("Daftar ini adalah riwayat file yang dipilih di Netro, bukan daftar pack aktif dalam world. Aktifkan atau nonaktifkan pack melalui pengaturan Resource Packs / Behavior Packs di Minecraft.", 11f, muted, false))
        val items = loadPackHistory()
        if (items.length() == 0) {
            history.addView(label("Belum ada pack yang diimpor melalui Netro.", 11f, muted, false))
        } else {
            for (i in items.length() - 1 downTo 0) {
                val item = items.optJSONObject(i) ?: continue
                val itemCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(9), dp(10), dp(9))
                    background = rounded(0xFFF6F7F8.toInt(), 12, line)
                }
                itemCard.addView(label(item.optString("name", "Bedrock Pack"), 12f, ink, true))
                itemCard.addView(label("${item.optString("kind", "UNKNOWN")} · ${item.optString("version", "unknown version")} · ${item.optString("date", "")}", 10f, muted, false))
                itemCard.addView(label("${item.optInt("manifest_count", 0)} manifest(s) · ${item.optString("modules", "module info unavailable")} · ${item.optString("file_size", "size unknown")}", 9f, muted, false))
                val hash = item.optString("sha256", "")
                if (hash.isNotBlank()) itemCard.addView(label("SHA-256: ${hash.take(24)}…", 9f, muted, false))
                val validation = item.optString("validation", "NOT VERIFIED")
                itemCard.addView(label(validation, 9f, if (validation == "VALID") 0xFF2E7D46.toInt() else 0xFF9A642B.toInt(), true))
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(secondaryButton("DETAILS") {
                    val details = buildString {
                        append("Name: ${item.optString("name")}\n")
                        append("Type: ${item.optString("kind")}\n")
                        append("Modules: ${item.optString("modules")}\n")
                        append("Pack version: ${item.optString("version")}\n")
                        append("Minimum engine: ${item.optString("min_engine", "not specified")}\n")
                        append("Dependencies: ${item.optString("dependencies", "none")}\n")
                        append("UUIDs: ${item.optString("uuid_list", "not available")}\n")
                        append("\nValidation: ${item.optString("validation")}\n")
                        append(item.optString("errors", "No validation warnings."))
                        append("\n\nSHA-256: ${item.optString("sha256", "not available")}")
                    }
                    AlertDialog.Builder(this@MainActivity).setTitle("PACK DETAILS").setMessage(details).setPositiveButton("CLOSE", null).show()
                }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(5) })
                actions.addView(secondaryButton("RE-IMPORT") {
                    val uriText = item.optString("uri", "")
                    if (uriText.isNotBlank()) importIntoMinecraft(Uri.parse(uriText), false)
                    else Toast.makeText(this@MainActivity, "Lokasi dokumen tidak tersimpan. Pilih file lagi.", Toast.LENGTH_LONG).show()
                }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(5) })
                actions.addView(secondaryButton("REMOVE") { removePackHistory(item.optString("uri", "")); renderPage() }, LinearLayout.LayoutParams(0, dp(36), 1f))
                itemCard.addView(actions)
                history.addView(itemCard, matchWrap().apply { topMargin = dp(7) })
            }
        }
        pageHost.addView(history)
    }

    private fun pageWorlds() {
        val c = cardContainer()
        c.addView(label("WORLD IMPORT", 14f, ink, true))
        c.addView(label("Import a .mcworld file through Minecraft. Netro does not read private Minecraft world folders directly because Android restricts access to another app's private data.", 12f, muted, false))
        c.addView(actionButton("＋  SELECT .MCWORLD") { chooseMinecraftFile(true) }, LinearLayout.LayoutParams(dp(220), dp(44)).apply { topMargin = dp(12) })
        pageHost.addView(c, matchWrap().apply { bottomMargin = dp(12) })
        val b = cardContainer()
        b.addView(label("BACKUP & RESTORE", 14f, ink, true))
        b.addView(label("For a reliable backup, export the world from Minecraft's own world settings, then keep the exported .mcworld file in a folder you control. Restore it here with Import World.", 12f, muted, false))
        pageHost.addView(b)
    }

    private fun pageControls() {
        NetroProfileStore.ensureInitialized(prefs)
        val profiles = NetroProfileStore.all(prefs)
        val profileCard = cardContainer()
        profileCard.addView(label("SAVED CONTROL PROFILES", 14f, ink, true))
        profileCard.addView(label("Setiap profil menyimpan layout HUD, posisi 12 tombol, target kalibrasi, serta posisi dan target joystick secara terpisah. Profil tersimpan lokal di perangkat.", 11f, muted, false))
        val profileActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profileActions.addView(actionButton("＋  NEW PROFILE") { showProfileNameDialog(null) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(6); topMargin = dp(8) })
        profileActions.addView(secondaryButton("SAVE CURRENT") {
            NetroProfileStore.saveCurrent(prefs)
            Toast.makeText(this, "Profil ${NetroProfileStore.activeName(prefs)} disimpan.", Toast.LENGTH_SHORT).show()
            renderPage()
        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { topMargin = dp(8) })
        profileCard.addView(profileActions)
        profiles.forEach { profile ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(8), dp(8))
                background = rounded(if (profile.active) 0xFFF0F2F4.toInt() else 0xFFF8F9FA.toInt(), 12, line)
            }
            val meta = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            meta.addView(label(profile.name + if (profile.active) "  ·  ACTIVE" else "", 11f, ink, true))
            val layoutTitle = NetroProfileStore.layouts.firstOrNull { it.id == profile.layout }?.title ?: profile.layout.uppercase()
            meta.addView(label(layoutTitle, 9f, muted, false))
            row.addView(meta, LinearLayout.LayoutParams(0, -2, 1f))
            if (!profile.active) {
                row.addView(secondaryButton("LOAD") {
                    NetroProfileStore.activate(prefs, profile.id)
                    refreshNetroHud()
                    Toast.makeText(this, "Profil ${profile.name} diaktifkan.", Toast.LENGTH_SHORT).show()
                    renderPage()
                }, LinearLayout.LayoutParams(dp(66), dp(34)).apply { rightMargin = dp(5) })
            }
            row.addView(secondaryButton("EDIT") { showProfileNameDialog(profile) }, LinearLayout.LayoutParams(dp(66), dp(34)))
            if (profiles.size > 1) {
                row.addView(secondaryButton("×") {
                    AlertDialog.Builder(this)
                        .setTitle("Hapus profil ${profile.name}?")
                        .setMessage("Profil ini akan dihapus dari penyimpanan Netro. Profil lain tidak berubah.")
                        .setNegativeButton("CANCEL", null)
                        .setPositiveButton("DELETE") { _, _ ->
                            NetroProfileStore.delete(prefs, profile.id)
                            refreshNetroHud()
                            renderPage()
                        }.show()
                }, LinearLayout.LayoutParams(dp(42), dp(34)).apply { leftMargin = dp(5) })
            }
            profileCard.addView(row, matchWrap().apply { topMargin = dp(7) })
        }
        pageHost.addView(profileCard, matchWrap().apply { bottomMargin = dp(10) })

        val layoutCard = cardContainer()
        layoutCard.addView(label("HUD LAYOUT PRESETS", 14f, ink, true))
        layoutCard.addView(label("Pilih susunan awal. Mengganti layout akan mereset posisi visual tombol dan joystick untuk profil aktif, tetapi mempertahankan target kalibrasinya.", 11f, muted, false))
        val activeLayout = prefs.getString(NetroProfileStore.KEY_LAYOUT, "classic") ?: "classic"
        NetroProfileStore.layouts.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { layout ->
                val selected = layout.id == activeLayout
                val button = makeButton(if (selected) "✓  ${layout.title}" else layout.title, if (selected) accent else 0xFFF3F4F6.toInt(), if (selected) white else ink) {
                    NetroProfileStore.setLayout(prefs, layout.id)
                    refreshNetroHud()
                    renderPage()
                }
                row.addView(button, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6); topMargin = dp(7) })
            }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, dp(42), 1f))
            layoutCard.addView(row)
        }
        NetroProfileStore.layouts.firstOrNull { it.id == activeLayout }?.let {
            layoutCard.addView(label(it.description, 10f, muted, false).apply { setPadding(0, dp(9), 0, 0) })
        }
        layoutCard.addView(secondaryButton("RESET HUD POSITIONS") {
            NetroProfileStore.setLayout(prefs, activeLayout)
            refreshNetroHud()
            Toast.makeText(this, "Posisi HUD dikembalikan ke preset ${activeLayout.uppercase()}.", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(9) })
        pageHost.addView(layoutCard, matchWrap().apply { bottomMargin = dp(10) })

        val joystickCard = cardContainer()
        joystickCard.addView(label("VIRTUAL MOVEMENT JOYSTICK", 14f, ink, true))
        val joystickEnabled = prefs.getBoolean(NetroProfileStore.KEY_JOYSTICK_ENABLED, true)
        val joystickCalibrated = prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_X, -1f) >= 0f && prefs.getFloat(NetroProfileStore.KEY_JOYSTICK_TARGET_Y, -1f) >= 0f
        joystickCard.addView(label("Virtual joystick: ${if (joystickEnabled) "ON" else "OFF"}\nMinecraft joystick target: ${if (joystickCalibrated) "CALIBRATED" else "NOT CALIBRATED"}\nEach release sends one calibrated directional swipe. Repeat short swipes to keep moving; this is not continuous analog input.", 11f, muted, false))
        val joystickActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        joystickActions.addView(actionButton(if (joystickEnabled) "DISABLE JOYSTICK" else "ENABLE JOYSTICK") {
            prefs.edit().putBoolean(NetroProfileStore.KEY_JOYSTICK_ENABLED, !joystickEnabled).apply()
            NetroProfileStore.saveCurrent(prefs)
            refreshNetroHud()
            renderPage()
        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(6); topMargin = dp(8) })
        joystickActions.addView(secondaryButton("CALIBRATE CENTER") {
            val service = NetroAccessibilityService.instance
            if (service == null) {
                Toast.makeText(this, "Aktifkan layanan aksesibilitas Netro terlebih dahulu.", Toast.LENGTH_LONG).show()
                openAccessibilitySettings()
            } else service.startJoystickCalibration()
        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { topMargin = dp(8) })
        joystickCard.addView(joystickActions)
        joystickCard.addView(label("Geser thumb virtual ke arah yang diinginkan lalu lepaskan untuk mengirim satu swipe terkalibrasi. Ulangi untuk melanjutkan gerak. Untuk memindahkan panel, tahan sekitar setengah detik lalu geser. Kalibrasikan pusatnya tepat pada joystick Minecraft.", 10f, muted, false))
        pageHost.addView(joystickCard, matchWrap().apply { bottomMargin = dp(10) })

        val status = cardContainer()
        status.addView(label("IN-GAME TOUCH HUD", 14f, ink, true))
        val enabled = isNetroAccessibilityEnabled()
        val active = NetroAccessibilityService.instance != null
        val overlayEnabled = prefs.getBoolean(NetroControls.KEY_OVERLAY, false)
        status.addView(label("Accessibility service: ${if (enabled && active) "CONNECTED" else if (enabled) "WAITING / RECONNECT" else "NOT ENABLED"}\nOverlay: ${if (overlayEnabled) "ON" else "OFF"}\nActive profile: ${NetroProfileStore.activeName(prefs)}\nCalibrated targets: ${calibratedControlCount()} / 12", 12f, muted, false))
        status.addView(label("Netro uses Android Accessibility Gesture API. It does not read game text or capture screenshots. Tap targets are user-calibrated; the joystick uses a held touchscreen stroke on supported Android versions.", 11f, muted, false))
        status.addView(actionButton("OPEN ACCESSIBILITY SETTINGS") { openAccessibilitySettings() }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
        val overlayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        overlayRow.addView(actionButton("ENABLE IN-GAME HUD") {
            val service = NetroAccessibilityService.instance
            if (service == null) {
                Toast.makeText(this, "Aktifkan Netro Launcher Bedrock pada Accessibility Settings, lalu kembali ke sini.", Toast.LENGTH_LONG).show()
                openAccessibilitySettings()
            } else {
                service.setOverlayEnabled(true)
                Toast.makeText(this, "HUD aktif. Buka Minecraft untuk menggunakannya.", Toast.LENGTH_LONG).show()
                renderPage()
            }
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6); topMargin = dp(7) })
        overlayRow.addView(secondaryButton("HIDE HUD") {
            NetroAccessibilityService.instance?.setOverlayEnabled(false)
            renderPage()
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { topMargin = dp(7) })
        status.addView(overlayRow)
        status.addView(secondaryButton("LAUNCH MINECRAFT") { launchMinecraft() }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(7) })
        pageHost.addView(status, matchWrap().apply { bottomMargin = dp(10) })

        val controlsCard = cardContainer()
        controlsCard.addView(label("12 MAPPABLE TOUCH CONTROLS", 14f, ink, true))
        controlsCard.addView(label("Tahan tombol Netro di atas game untuk kalibrasi. Setelah itu, ketuk tombol Netro untuk mengirim tap ke lokasi yang sudah disimpan. Label Q/F5/Free Look tidak mengirim keycode keyboard.", 11f, muted, false))
        for (control in NetroControls.items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(5), dp(7), dp(5))
                background = rounded(0xFFF6F7F8.toInt(), 10, line)
            }
            val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(label(control.label, 11f, ink, true))
            val calibrated = prefs.getFloat(NetroControls.targetX(control.id), -1f) >= 0f && prefs.getFloat(NetroControls.targetY(control.id), -1f) >= 0f
            textCol.addView(label(if (calibrated) "TARGET CALIBRATED" else "NEEDS CALIBRATION", 9f, if (calibrated) 0xFF2E7D46.toInt() else muted, true))
            row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(if (calibrated) "READY" else "HOLD IN GAME", 9f, if (calibrated) 0xFF2E7D46.toInt() else muted, true))
            controlsCard.addView(row, matchWrap().apply { topMargin = dp(6) })
        }
        pageHost.addView(controlsCard)
    }

    private fun showProfileNameDialog(profile: NetroProfileStore.Profile?) {
        val input = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            hint = "Nama profil"
            if (profile != null) setText(profile.name)
        }
        AlertDialog.Builder(this)
            .setTitle(if (profile == null) "Create HUD Profile" else "Rename HUD Profile")
            .setMessage("Profil menyimpan posisi tombol, target tap, layout, dan joystick.")
            .setView(input)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton(if (profile == null) "CREATE" else "SAVE") { _, _ ->
                val ok = if (profile == null) NetroProfileStore.create(prefs, input.text.toString())
                    else NetroProfileStore.rename(prefs, profile.id, input.text.toString())
                if (!ok) Toast.makeText(this, "Nama kosong atau sudah dipakai. Gunakan nama berbeda.", Toast.LENGTH_LONG).show()
                if (profile == null && ok) refreshNetroHud()
                renderPage()
            }.show()
    }

    private fun refreshNetroHud() {
        NetroProfileStore.saveCurrent(prefs)
        NetroAccessibilityService.instance?.refreshHud()
    }

    private fun openAccessibilitySettings() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        catch (_: Exception) { Toast.makeText(this, "Pengaturan aksesibilitas tidak tersedia.", Toast.LENGTH_LONG).show() }
    }

    private fun calibratedControlCount(): Int = NetroControls.items.count {
        prefs.getFloat(NetroControls.targetX(it.id), -1f) >= 0f && prefs.getFloat(NetroControls.targetY(it.id), -1f) >= 0f
    }

    private fun isNetroAccessibilityEnabled(): Boolean {
        val expected = ComponentName(this, NetroAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabledServices.split(':').any { it.equals(expected.flattenToString(), true) || it.equals(expected.flattenToShortString(), true) }
    }

    private fun pageTools() {
        val c = cardContainer()
        c.addView(label("JAVA → BEDROCK TEXTURE EXTRACTOR", 14f, ink, true))
        c.addView(label("Select a Java .jar or .zip. Netro extracts PNG textures found under assets/*/textures and packages them in a Bedrock resource-pack scaffold (.mcpack).", 12f, muted, false))
        c.addView(label("LIMIT: this does not convert Java code, Forge/Fabric logic, entities, block models, recipes, animations or shader pipelines. Extracted textures may still need Bedrock JSON mappings before they appear in-game.", 11f, muted, false))
        c.addView(actionButton("⇧  SELECT JAVA .JAR / .ZIP") { chooseJavaArchive() }, LinearLayout.LayoutParams(dp(230), dp(44)).apply { topMargin = dp(12) })
        pageHost.addView(c, matchWrap().apply { bottomMargin = dp(12) })

        val shader = cardContainer()
        shader.addView(label("SHADER LAB", 14f, ink, true))
        shader.addView(label("Java shader packs (OptiFine/Iris style) cannot be installed on Bedrock as-is. Bedrock uses a different rendering pipeline and support depends on the game version and device. Browse visual packs specifically marked for Bedrock.", 12f, muted, false))
        shader.addView(secondaryButton("BROWSE BEDROCK VISUAL PACKS  ↗") { openUrl("https://www.curseforge.com/minecraft-bedrock") }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        pageHost.addView(shader, matchWrap().apply { bottomMargin = dp(12) })

        val tuning = cardContainer()
        tuning.addView(label("MINECRAFT SETTINGS CENTER", 14f, ink, true))
        tuning.addView(label("Akses cepat ke pengaturan aplikasi game yang dipilih. Android mengizinkan Netro membuka halaman info aplikasi, tetapi pengaturan grafis internal, render distance, dan konfigurasi privat tetap harus diubah dari Minecraft.", 11f, muted, false))
        tuning.addView(actionButton("OPEN SELECTED GAME APP SETTINGS") { openSelectedGameAppSettings() }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        tuning.addView(secondaryButton("OPEN DISPLAY / REFRESH SETTINGS") {
            try { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
            catch (_: Exception) { Toast.makeText(this, "Display settings tidak tersedia.", Toast.LENGTH_SHORT).show() }
        }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        tuning.addView(secondaryButton("OPEN MINECRAFT") { launchMinecraft() }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        pageHost.addView(tuning, matchWrap().apply { bottomMargin = dp(12) })

        val performance = cardContainer()
        val activeProfile = prefs.getString(performanceProfileKey, "Balanced") ?: "Balanced"
        performance.addView(label("PERFORMANCE LAB", 14f, ink, true))
        performance.addView(label("Pilih preset untuk mengurangi ukuran dan opacity overlay Netro. Ini mengurangi beban UI pendamping, bukan memaksa FPS/GPU Minecraft berubah.", 11f, muted, false))
        performance.addView(label("ACTIVE NETRO PROFILE  ·  $activeProfile", 11f, ink, true))
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presetRow.addView(actionButton("SMOOTH") { applyPerformancePreset("smooth") }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6); topMargin = dp(8) })
        presetRow.addView(secondaryButton("BALANCED") { applyPerformancePreset("balanced") }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6); topMargin = dp(8) })
        presetRow.addView(secondaryButton("VISUAL") { applyPerformancePreset("visual") }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { topMargin = dp(8) })
        performance.addView(presetRow)
        performance.addView(label("RECOMMENDED IN-GAME TUNING", 11f, ink, true))
        performance.addView(label("Untuk perangkat yang terasa berat: turunkan Render Distance, matikan Fancy Graphics/Clouds bila tersedia, kurangi Particles, gunakan texture pack ringan, dan nonaktifkan pack visual yang berat. Nama opsi dapat berbeda menurut versi Minecraft.", 11f, muted, false))
        performance.addView(label("DEVICE  ·  ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}  ·  ANDROID ${android.os.Build.VERSION.RELEASE}", 10f, muted, true))
        pageHost.addView(performance)
    }

    private fun cardContainer(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(white, 18, line)
    }

    private fun statCard(title: String, value: String, detail: String): View = cardContainer().apply {
        addView(label(title, 9f, muted, true))
        addView(label(value, 17f, ink, true))
        addView(label(detail, 9f, muted, false))
    }

    private fun miniAction(title: String, sub: String, action: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(11), dp(10), dp(8), dp(10))
        background = rounded(0xFFF6F7F8.toInt(), 12, line)
        addView(label(title, 12f, ink, true))
        addView(label(sub, 9f, muted, false))
        setOnClickListener { action() }
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = if (bold) Typeface.create("sans-serif-black", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
        setPadding(0, dp(3), 0, dp(5))
    }

    private fun actionButton(text: String, action: () -> Unit): Button = makeButton(text, accent, white, action)
    private fun secondaryButton(text: String, action: () -> Unit): Button = makeButton(text, 0xFFF3F4F6.toInt(), ink, action)

    private fun makeButton(text: String, bg: Int, fg: Int, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 10f
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        setTextColor(fg)
        isAllCaps = false
        background = rounded(bg, 12, if (bg == accent) accent else line)
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { action() }
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = dp(8) }
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)

    private fun rounded(color: Int, radius: Int, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun installedVersionLabel(): String {
        return try { "v${getGamePackageInfo(activeGamePackage()).versionName ?: "installed"}" }
        catch (_: Exception) { "NOT DETECTED" }
    }

    private fun launchMinecraft() {
        val selectedPackage = activeGamePackage()
        val intent = packageManager.getLaunchIntentForPackage(selectedPackage)
        if (intent == null) {
            Toast.makeText(this, "Game belum terdeteksi. Scan instalasi atau pilih aplikasi secara manual.", Toast.LENGTH_LONG).show()
            showGameAppPicker(true)
            return
        }
        try { startActivity(intent) } catch (_: Exception) {
            Toast.makeText(this, "Aplikasi game tidak dapat dibuka.", Toast.LENGTH_LONG).show()
        }
    }

    private fun chooseMinecraftFile(worldOnly: Boolean) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, if (worldOnly) arrayOf("application/octet-stream", "application/zip") else arrayOf("application/octet-stream", "application/zip", "application/x-zip-compressed"))
        }
        startActivityForResult(i, if (worldOnly) 101 else 100)
    }

    private fun chooseJavaArchive() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/java-archive", "application/zip", "application/octet-stream"))
        }
        startActivityForResult(i, 102)
    }

    private fun chooseMinecraftApk() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
        }
        startActivityForResult(i, 104)
    }

    private fun installSelectedApk(uri: Uri) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Izinkan Netro memasang aplikasi dari sumber ini, lalu pilih APK sekali lagi.", Toast.LENGTH_LONG).show()
            try { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { Toast.makeText(this, "Pengaturan izin instalasi tidak dapat dibuka.", Toast.LENGTH_LONG).show() }
            return
        }
        try {
            val install = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(install)
        } catch (e: Exception) {
            Toast.makeText(this, "Installer Android tidak dapat membuka APK: ${e.message ?: "file tidak valid"}", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Handled for broad Android API compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        when (requestCode) {
            100, 101 -> importIntoMinecraft(uri, requestCode == 101)
            102 -> {
                try {
                    val count = extractJavaTextures(uri)
                    if (count <= 0) {
                        Toast.makeText(this, "Tidak ditemukan PNG di folder assets/*/textures pada arsip ini.", Toast.LENGTH_LONG).show()
                    } else {
                        pendingExport = createMcpackScaffold(count)
                        val out = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/zip"
                            putExtra(Intent.EXTRA_TITLE, "Netro-Java-Textures.mcpack")
                        }
                        startActivityForResult(out, 103)
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "Gagal membaca arsip: ${e.message ?: "format tidak didukung"}", Toast.LENGTH_LONG).show()
                }
            }
            103 -> exportPending(uri)
            104 -> installSelectedApk(uri)
            105 -> inspectAndReviewPack(uri)
        }
    }

    private fun importIntoMinecraft(uri: Uri, isWorld: Boolean = false) {
        val originalName = displayName(uri)
        val name = originalName.lowercase()
        if (!isWorld) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            Thread {
                savePackImportHistory(uri, originalName)
                runOnUiThread {
                    if (!isFinishing && activeTab == "PACKS") renderPage()
                }
            }.start()
        }
        val mime = when {
            name.endsWith(".mcworld") -> "application/octet-stream"
            name.endsWith(".mcaddon") -> "application/octet-stream"
            name.endsWith(".mcpack") -> "application/octet-stream"
            else -> contentResolver.getType(uri) ?: "application/octet-stream"
        }
        val targeted = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            setPackage(activeGamePackage())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(targeted)
            Toast.makeText(this, "File dikirim ke Minecraft untuk diimpor.", Toast.LENGTH_LONG).show()
        } catch (_: ActivityNotFoundException) {
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try { startActivity(Intent.createChooser(fallback, "Buka dengan Minecraft")) }
            catch (_: Exception) { Toast.makeText(this, "Minecraft tidak ditemukan. Periksa instalasi game.", Toast.LENGTH_LONG).show() }
        } catch (_: Exception) {
            Toast.makeText(this, "Tidak dapat membuka file ini dengan Minecraft.", Toast.LENGTH_LONG).show()
        }
    }

    private data class PackManifestInfo(
        val name: String,
        val kind: String,
        val version: String,
        val manifestCount: Int,
        val modules: String,
        val uuids: String,
        val minEngine: String,
        val dependencies: String,
        val validation: String,
        val errors: String,
        val sha256: String,
        val fileSize: Long
    )

    private fun choosePackForReview() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/zip", "application/x-zip-compressed"))
        }
        startActivityForResult(intent, 105)
    }

    private fun inspectAndReviewPack(uri: Uri) {
        val fileName = displayName(uri)
        Toast.makeText(this, "Memeriksa manifest dan SHA-256…", Toast.LENGTH_SHORT).show()
        Thread {
            val result = try { inspectPackFile(uri, fileName) }
            catch (e: Exception) {
                PackManifestInfo(fileName, "UNVERIFIED", "unknown", 0, "unknown", "unknown", "unknown", "unknown", "INVALID", e.message ?: "File tidak dapat diperiksa", "", 0L)
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val details = buildString {
                    append("Name: ${result.name}\n")
                    append("Type: ${result.kind}\n")
                    append("Manifest files: ${result.manifestCount}\n")
                    append("Modules: ${result.modules}\n")
                    append("UUIDs: ${result.uuids}\n")
                    append("Pack version: ${result.version}\n")
                    append("Minimum engine: ${result.minEngine}\n")
                    append("Dependencies: ${result.dependencies}\n")
                    append("File size: ${formatBytes(result.fileSize)}\n")
                    append("Validation: ${result.validation}\n")
                    if (result.errors.isNotBlank()) append("\nChecks / warnings:\n${result.errors}\n")
                    if (result.sha256.isNotBlank()) append("\nSHA-256:\n${result.sha256}")
                }
                AlertDialog.Builder(this)
                    .setTitle("NETRO PACK INSPECTOR")
                    .setMessage(details)
                    .setNegativeButton("CLOSE", null)
                    .setPositiveButton("OPEN WITH MINECRAFT") { _, _ -> importIntoMinecraft(uri, false) }
                    .show()
            }
        }.start()
    }

    private fun inspectPackFile(uri: Uri, fallbackName: String): PackManifestInfo {
        val manifests = mutableListOf<JSONObject>()
        val scanWarnings = mutableListOf<String>()
        var scannedEntries = 0

        fun collectArchive(zip: ZipInputStream, nested: Boolean = false) {
            var entry = zip.nextEntry
            while (entry != null && scannedEntries < 10000 && manifests.size < 40) {
                scannedEntries++
                val entryName = entry.name.lowercase()
                if (!entry.isDirectory && entryName.substringAfterLast('/') == "manifest.json") {
                    try {
                        val data = readLimited(zip, 512 * 1024)
                        manifests.add(JSONObject(String(data, Charsets.UTF_8)))
                    } catch (e: Exception) {
                        scanWarnings.add("${entry.name}: ${e.message ?: "manifest invalid"}")
                    }
                } else if (!entry.isDirectory && entryName.endsWith(".mcpack") && !nested) {
                    try {
                        val nestedBytes = readLimited(zip, 32 * 1024 * 1024)
                        ZipInputStream(java.io.ByteArrayInputStream(nestedBytes)).use { nestedZip -> collectArchive(nestedZip, true) }
                    } catch (e: Exception) {
                        scanWarnings.add("${entry.name}: nested pack could not be inspected")
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        contentResolver.openInputStream(uri).use { raw ->
            requireNotNull(raw) { "File tidak bisa dibaca" }
            ZipInputStream(raw).use { zip -> collectArchive(zip) }
        }

        val moduleTypes = linkedSetOf<String>()
        val allUuids = mutableSetOf<String>()
        val duplicateUuids = linkedSetOf<String>()
        val names = mutableListOf<String>()
        val versions = mutableListOf<String>()
        val engines = mutableListOf<String>()
        val dependencies = linkedSetOf<String>()
        val errors = mutableListOf<String>()
        errors.addAll(scanWarnings)

        fun validUuid(value: String): Boolean = try { java.util.UUID.fromString(value); true } catch (_: Exception) { false }
        fun versionText(array: JSONArray?): String = if (array == null || array.length() == 0) "unknown" else
            (0 until array.length()).joinToString(".") { array.optInt(it).toString() }

        manifests.forEachIndexed { manifestIndex, manifest ->
            val header = manifest.optJSONObject("header")
            if (header == null) {
                errors.add("Manifest ${manifestIndex + 1}: header object missing")
            } else {
                val packName = header.optString("name", "").trim()
                if (packName.isNotBlank()) names.add(packName)
                versions.add(versionText(header.optJSONArray("version")))
                val headerUuid = header.optString("uuid", "")
                if (!validUuid(headerUuid)) errors.add("Manifest ${manifestIndex + 1}: header UUID is missing or invalid")
                else if (!allUuids.add(headerUuid.lowercase())) duplicateUuids.add(headerUuid)
                val engine = versionText(header.optJSONArray("min_engine_version"))
                if (engine != "unknown") engines.add(engine)
            }

            val modules = manifest.optJSONArray("modules")
            if (modules == null || modules.length() == 0) {
                errors.add("Manifest ${manifestIndex + 1}: modules array missing or empty")
            } else {
                for (i in 0 until modules.length()) {
                    val module = modules.optJSONObject(i) ?: continue
                    val type = module.optString("type", "unknown").lowercase()
                    moduleTypes.add(type)
                    val moduleUuid = module.optString("uuid", "")
                    if (!validUuid(moduleUuid)) errors.add("Manifest ${manifestIndex + 1}: module ${i + 1} UUID is invalid")
                    else if (!allUuids.add(moduleUuid.lowercase())) duplicateUuids.add(moduleUuid)
                    if (module.optJSONArray("version") == null) errors.add("Manifest ${manifestIndex + 1}: module ${i + 1} version missing")
                }
            }

            val dependencyArray = manifest.optJSONArray("dependencies")
            if (dependencyArray != null) {
                for (i in 0 until dependencyArray.length()) {
                    val dependency = dependencyArray.optJSONObject(i) ?: continue
                    val id = dependency.optString("uuid", "")
                    val version = versionText(dependency.optJSONArray("version"))
                    if (!validUuid(id)) errors.add("Manifest ${manifestIndex + 1}: dependency ${i + 1} UUID invalid")
                    else dependencies.add("${id.take(8)}…@$version")
                }
            }
        }

        if (manifests.isEmpty()) errors.add("No manifest.json found. File may not be a valid Bedrock pack archive.")
        if (scannedEntries >= 10000) errors.add("Archive entry scan limit reached; inspection may be incomplete.")
        if (manifests.size >= 40) errors.add("Manifest inspection limit reached; inspection may be incomplete.")
        if (duplicateUuids.isNotEmpty()) errors.add("Duplicate UUID(s): ${duplicateUuids.joinToString()}")

        val kind = when {
            moduleTypes.contains("resources") && (moduleTypes.contains("data") || moduleTypes.contains("script")) -> "RESOURCE + BEHAVIOR"
            moduleTypes.contains("resources") -> "RESOURCE PACK"
            moduleTypes.contains("data") || moduleTypes.contains("script") -> "BEHAVIOR PACK"
            fallbackName.lowercase().endsWith(".mcaddon") -> "ADD-ON CONTAINER"
            else -> "UNKNOWN PACK TYPE"
        }
        val hashAndSize = try { computeSha256(uri) } catch (e: Exception) { "" to 0L }.let { it }
        if (hashAndSize.first.isBlank()) errors.add("SHA-256 unavailable or file exceeds the 512 MiB inspection limit.")
        val validation = if (manifests.isNotEmpty() && errors.isEmpty()) "VALID" else "REVIEW REQUIRED"
        val modulesText = moduleTypes.joinToString(", ").ifBlank { "unknown" }
        return PackManifestInfo(
            names.distinct().joinToString(" + ").ifBlank { fallbackName.substringBeforeLast('.') },
            kind,
            versions.firstOrNull { it != "unknown" } ?: "unknown",
            manifests.size,
            modulesText,
            allUuids.joinToString(", ").ifBlank { "not available" },
            engines.firstOrNull() ?: "not specified",
            dependencies.joinToString(", ").ifBlank { "none" },
            validation,
            errors.distinct().joinToString("\n"),
            hashAndSize.first,
            hashAndSize.second
        )
    }

    private fun computeSha256(uri: Uri): Pair<String, Long> {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var total = 0L
        contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "File tidak bisa dibaca" }
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                require(total <= 512L * 1024L * 1024L) { "File melebihi batas inspeksi 512 MiB" }
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } to total
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "unknown"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format(Locale.US, "%.2f MiB", mb) else "${bytes / 1024} KiB"
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            require(total <= maxBytes) { "Entry arsip terlalu besar untuk diperiksa" }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun savePackImportHistory(uri: Uri, fallbackName: String) {
        val info = try { inspectPackFile(uri, fallbackName) }
        catch (e: Exception) {
            PackManifestInfo(fallbackName, "UNVERIFIED PACK", "unknown", 0, "unknown", "unknown", "unknown", "unknown", "REVIEW REQUIRED", e.message ?: "inspection failed", "", 0L)
        }
        val history = loadPackHistory()
        val item = JSONObject().apply {
            put("uri", uri.toString())
            put("name", info.name)
            put("kind", info.kind)
            put("version", info.version)
            put("date", SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date()))
            put("timestamp", System.currentTimeMillis())
            put("manifest_count", info.manifestCount)
            put("modules", info.modules)
            put("uuid_list", info.uuids)
            put("min_engine", info.minEngine)
            put("dependencies", info.dependencies)
            put("validation", info.validation)
            put("errors", info.errors)
            put("sha256", info.sha256)
            put("file_size", formatBytes(info.fileSize))
        }
        val updated = JSONArray()
        for (i in 0 until history.length()) {
            val old = history.optJSONObject(i) ?: continue
            if (old.optString("uri") != uri.toString()) updated.put(old)
        }
        updated.put(item)
        val limited = JSONArray()
        val start = (updated.length() - 30).coerceAtLeast(0)
        for (i in start until updated.length()) limited.put(updated.getJSONObject(i))
        prefs.edit().putString("pack_import_history", limited.toString()).apply()
    }

    private fun loadPackHistory(): JSONArray = try {
        JSONArray(prefs.getString("pack_import_history", "[]") ?: "[]")
    } catch (_: Exception) { JSONArray() }

    private fun removePackHistory(uri: String) {
        val current = loadPackHistory()
        val updated = JSONArray()
        for (i in 0 until current.length()) {
            val item = current.optJSONObject(i) ?: continue
            if (item.optString("uri") != uri) updated.put(item)
        }
        prefs.edit().putString("pack_import_history", updated.toString()).apply()
    }

    private fun displayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0) ?: "file"
        }
        return uri.lastPathSegment ?: "file"
    }

    private fun extractJavaTextures(uri: Uri): Int {
        val root = File(cacheDir, "netro_java_extract").apply { deleteRecursively(); mkdirs() }
        var extracted = 0
        contentResolver.openInputStream(uri).use { raw ->
            requireNotNull(raw) { "File tidak bisa dibaca" }
            ZipInputStream(raw).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    val normalized = entry.name.replace('\\', '/')
                    val marker = "/textures/"
                    val idx = normalized.indexOf(marker)
                    val validPrefix = normalized.startsWith("assets/") && idx >= 0
                    if (!entry.isDirectory && validPrefix && normalized.lowercase().endsWith(".png")) {
                        val relative = normalized.substring(idx + marker.length)
                        val safe = relative.split('/').filter { it.isNotBlank() && it != "." && it != ".." }.joinToString("/")
                        if (safe.isNotBlank()) {
                            val out = File(root, "textures/java_imported/$safe")
                            out.parentFile?.mkdirs()
                            FileOutputStream(out).use { output -> zip.copyTo(output) }
                            extracted++
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        require(extracted < 10000) { "Arsip berisi terlalu banyak file tekstur" }
        val manifest = """{
  "format_version": 2,
  "header": {
    "name": "Netro Java Texture Extract",
    "description": "Extracted PNG assets. Bedrock mappings may still be required.",
    "uuid": "${UUID.randomUUID()}",
    "version": [1, 0, 0],
    "min_engine_version": [1, 20, 0]
  },
  "modules": [
    {
      "type": "resources",
      "uuid": "${UUID.randomUUID()}",
      "version": [1, 0, 0]
    }
  ]
}"""
        File(root, "manifest.json").writeText(manifest)
        File(root, "NETRO-IMPORT-NOTES.txt").writeText("PNG textures extracted from a Java archive into textures/java_imported/. Java code, models, block/item mappings, animations and shaders were not converted. Add Bedrock JSON mappings before expecting textures to appear in-game.\n")
        return extracted
    }

    private fun createMcpackScaffold(count: Int): File {
        val root = File(cacheDir, "netro_java_extract")
        val output = File(cacheDir, "Netro-Java-Textures.mcpack")
        ZipOutputStream(FileOutputStream(output)).use { zip ->
            root.walkTopDown().filter { it.isFile }.forEach { file ->
                val path = file.relativeTo(root).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        Toast.makeText(this, "$count tekstur diekstrak. Kerangka .mcpack dibuat.", Toast.LENGTH_LONG).show()
        return output
    }

    private fun exportPending(uri: Uri) {
        val file = pendingExport ?: return
        try {
            contentResolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
            Toast.makeText(this, "File .mcpack berhasil disimpan.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ekspor gagal: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
        } finally {
            pendingExport = null
        }
    }

    private fun openUrl(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: Exception) { Toast.makeText(this, "Browser tidak tersedia.", Toast.LENGTH_SHORT).show() }
    }
}
