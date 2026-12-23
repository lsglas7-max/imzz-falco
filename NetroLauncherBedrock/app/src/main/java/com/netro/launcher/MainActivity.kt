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
    private val languageKey = "netro_language"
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
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        val brandMark = TextView(this).apply {
            text = "N"
            textSize = 24f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(white)
            background = rounded(accent, 14)
        }
        brand.addView(brandMark, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(9) })
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandText.addView(TextView(this).apply {
            text = "NETRO"
            setTextColor(ink)
            textSize = 18f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        })
        brandText.addView(TextView(this).apply {
            text = "BEDROCK  ·  IMZYY DEV"
            setTextColor(muted)
            textSize = 8f
            typeface = Typeface.DEFAULT_BOLD
        })
        brand.addView(brandText, LinearLayout.LayoutParams(0, -2, 1f))
        rail.addView(brand, LinearLayout.LayoutParams(-1, dp(64)))
        val navItems = listOf(
            "HOME" to "⌂  Home", "VERSIONS" to "▦  Versions", "PACKS" to "⬡  Packs",
            "WORLDS" to "▣  Worlds", "CONTROLS" to "✣  Controls", "TOOLS" to "⚒  Tools",
            "GUIDE" to "ⓘ  Help"
        )
        navItems.forEach { (key, label) ->
            val nav = TextView(this).apply {
                text = tr(label)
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
            text = "NETRO 1.4.0\nDEVELOPER BY IMZYY"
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
            text = tr("PUSAT KONTROL BEDROCK")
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
        val languageButton = TextView(this).apply {
            text = if (isIndonesian()) "ID  ▾" else "EN  ▾"
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ink)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rounded(white, 18, line)
            setOnClickListener { toggleLanguage() }
        }
        top.addView(languageButton, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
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
            "HOME" -> tr("BEDROCK CONTROL CENTER")
            "VERSIONS" -> tr("VERSION MANAGER")
            "PACKS" -> tr("ADD-ON LIBRARY")
            "WORLDS" -> tr("WORLD MANAGER")
            "CONTROLS" -> tr("HUD PROFILES & CONTROLS")
            "GUIDE" -> tr("NETRO GUIDE")
            else -> tr("TOOLS & CONVERTERS")
        }
        when (activeTab) {
            "HOME" -> pageHome()
            "VERSIONS" -> pageVersions()
            "PACKS" -> pagePacks()
            "WORLDS" -> pageWorlds()
            "CONTROLS" -> pageControls()
            "GUIDE" -> pageGuide()
            else -> pageTools()
        }
    }

    private fun pageHome() {
        val hero = cardContainer().apply { setPadding(dp(22), dp(20), dp(22), dp(20)) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(label("NETRO BEDROCK  ·  IMZYY DEV", 10f, muted, true))
        left.addView(label("YOUR BEDROCK.\nYOUR RULES.", 27f, ink, true).apply { setLineSpacing(dp(1).toFloat(), 0.98f) })
        left.addView(label("Satu pusat untuk versi, dunia, add-on, HUD, dan utilitas saat bermain.", 12f, muted, false))
        left.addView(actionButton("▶  MAIN MINECRAFT") { launchMinecraft() }, LinearLayout.LayoutParams(dp(220), dp(46)).apply { topMargin = dp(14) })
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        val emblem = TextView(this).apply {
            text = "N\n▦"
            gravity = Gravity.CENTER
            textSize = 35f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(white)
            background = rounded(accent, 22)
        }
        row.addView(emblem, LinearLayout.LayoutParams(dp(112), dp(112)).apply { leftMargin = dp(14) })
        hero.addView(row)
        pageHost.addView(hero, matchWrap().apply { bottomMargin = dp(12) })

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        stats.addView(statCard(tr("STATUS GAME"), installedVersionLabel(), tr("TERDETEKSI DARI ANDROID")), weightParams())
        stats.addView(statCard(tr("PUSAT IMPOR"), "3 FORMAT", ".mcpack  ·  .mcaddon  ·  .mcworld"), weightParams())
        stats.addView(statCard(tr("KONTROL HUD"), "12+ TOMBOL", tr("Tombol khusus dapat ditambahkan")), weightParams())
        pageHost.addView(stats, matchWrap().apply { bottomMargin = dp(12) })

        val quick = cardContainer()
        quick.addView(label("AKSES CEPAT", 13f, ink, true))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(miniAction("Impor Add-on", "Resource / behavior pack") { chooseMinecraftFile(false) }, weightParams())
        actions.addView(miniAction("Impor Dunia", "Pilih file .mcworld") { chooseMinecraftFile(true) }, weightParams())
        actions.addView(miniAction("Pusat Kontrol", "Profil dan floating HUD") { activeTab = "CONTROLS"; rebuildRailSelection(); renderPage() }, weightParams())
        quick.addView(actions, matchWrap())
        pageHost.addView(quick, matchWrap().apply { bottomMargin = dp(10) })

        val feature = cardContainer()
        feature.addView(label("FITUR UTAMA NETRO", 13f, ink, true))
        feature.addView(label("• Deteksi instalasi Minecraft yang terlihat oleh Android\n• Impor world, resource pack, dan behavior pack\n• Floating Utility untuk F5, drop, inventory, jump, sneak, dan tombol lain\n• Profil HUD, joystick, dan tombol skill buatan sendiri\n• Konverter aset Java menjadi kerangka resource pack Bedrock\n• Pemeriksaan manifest, UUID, dependency, dan SHA-256", 11f, muted, false))
        pageHost.addView(feature, matchWrap().apply { bottomMargin = dp(10) })

        val credit = cardContainer().apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val n = TextView(this).apply { text = "N"; gravity = Gravity.CENTER; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setTextColor(white); background = rounded(accent, 10) }
        credit.addView(n, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(10) })
        val creditText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        creditText.addView(label("NETRO LAUNCHER BEDROCK  ·  v1.4.0", 10f, muted, true))
        creditText.addView(label("Developer By Imzyy", 15f, ink, true))
        credit.addView(creditText)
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

    private fun pageGuide() {
        val intro = cardContainer()
        intro.addView(label("SELAMAT DATANG DI NETRO", 16f, ink, true))
        intro.addView(label("Netro adalah launcher pendamping Minecraft Bedrock. Pilih menu di samping untuk mengatur game, mengimpor konten, dan menyesuaikan HUD. Setiap fitur memiliki penjelasan serta batas kompatibilitasnya.", 12f, muted, false))
        pageHost.addView(intro, matchWrap().apply { bottomMargin = dp(10) })
        val topics = listOf(
            "DETEKSI GAME" to "Netro memindai aplikasi yang terlihat oleh Android. Jika nama paket game diubah, pilih aplikasi secara manual dari menu Versi. Informasi sumber instalasi bukan bukti asli atau bajakan.",
            "FLOATING UTILITY" to "Aktifkan layanan Netro di Aksesibilitas. Saat Minecraft yang dipilih berada di depan, ketuk chip N untuk membuka panel utilitas. Kalibrasikan setiap target tombol di layar game terlebih dahulu.",
            "TOMBOL F5 / Q / INVENTORY" to "Tombol Netro mengirim tap ke koordinat layar yang kamu kalibrasi. Itu bukan tombol keyboard universal. Fungsinya tergantung susunan kontrol dan versi Minecraft.",
            "RESOURCE PACK & BEHAVIOR PACK" to "Netro memeriksa manifest dan meneruskan file .mcpack, .mcaddon, dan .mcworld ke Minecraft. Status aktif pack tetap dikelola dari pengaturan world Minecraft.",
            "KONVERSI JAVA" to "Netro dapat mengekstrak PNG dan membuat atlas dasar serta template behavior pack. Kode Java, Forge/Fabric, model, animasi, dan shader GLSL tidak dapat dikonversi penuh secara otomatis.",
            "FPS & PERFORMA" to "Android tidak memberi aplikasi pendamping akses umum ke FPS internal Minecraft. Netro dapat menampilkan refresh rate layar dan memberikan rekomendasi pengaturan, bukan mengarang angka FPS game."
        )
        topics.forEach { (title, body) ->
            val card = cardContainer()
            card.addView(label(title, 13f, ink, true))
            card.addView(label(body, 11f, muted, false))
            pageHost.addView(card, matchWrap().apply { bottomMargin = dp(8) })
        }
        val links = cardContainer()
        links.addView(label("DOKUMENTASI RESMI", 13f, ink, true))
        links.addView(secondaryButton("PANDUAN ADD-ON BEDROCK ↗") { openUrl("https://learn.microsoft.com/minecraft/creator/") }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        links.addView(secondaryButton("PANDUAN ANDROID ACCESSIBILITY ↗") { openUrl("https://developer.android.com/reference/android/accessibilityservice/AccessibilityService") }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        pageHost.addView(links)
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
        status.addView(label("Accessibility service: ${if (enabled && active) "CONNECTED" else if (enabled) "WAITING / RECONNECT" else "NOT ENABLED"}\nOverlay: ${if (overlayEnabled) "ON" else "OFF"}\nActive profile: ${NetroProfileStore.activeName(prefs)}\nCalibrated targets: ${calibratedControlCount()} / ${NetroControls.allItems(prefs).size}", 12f, muted, false))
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
        controlsCard.addView(label("12+ MAPPABLE TOUCH CONTROLS", 14f, ink, true))
        controlsCard.addView(label("Tahan tombol Netro di atas game untuk kalibrasi. Setelah itu, ketuk tombol Netro untuk mengirim tap ke lokasi yang sudah disimpan. Label Q/F5/Free Look tidak mengirim keycode keyboard.", 11f, muted, false))
        for (control in NetroControls.allItems(prefs)) {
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

    private fun calibratedControlCount(): Int = NetroControls.allItems(prefs).count {
        prefs.getFloat(NetroControls.targetX(it.id), -1f) >= 0f && prefs.getFloat(NetroControls.targetY(it.id), -1f) >= 0f
    }

    private fun isNetroAccessibilityEnabled(): Boolean {
        val expected = ComponentName(this, NetroAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabledServices.split(':').any { it.equals(expected.flattenToString(), true) || it.equals(expected.flattenToShortString(), true) }
    }

    private fun pageTools() {
        val language = cardContainer()
        language.addView(label("BAHASA / LANGUAGE", 14f, ink, true))
        language.addView(label("Bahasa bawaan Netro adalah Indonesia. Kamu dapat menggantinya ke English kapan saja.", 11f, muted, false))
        language.addView(actionButton(if (isIndonesian()) "SWITCH TO ENGLISH" else "GUNAKAN BAHASA INDONESIA") { toggleLanguage() }, LinearLayout.LayoutParams(dp(230), dp(40)).apply { topMargin = dp(8) })
        pageHost.addView(language, matchWrap().apply { bottomMargin = dp(10) })

        val utility = cardContainer()
        utility.addView(label("FLOATING GAME UTILITY", 14f, ink, true))
        utility.addView(label("Panel mengambang Netro tersedia saat game Minecraft yang dipilih sedang aktif. Ketuk chip N untuk membuka 12 tombol utilitas. Aktifkan Aksesibilitas Netro dan kalibrasikan posisi kontrol di game.", 11f, muted, false))
        utility.addView(actionButton("AKTIFKAN / ATUR FLOATING HUD") { if (isNetroAccessibilityEnabled()) { NetroAccessibilityService.instance?.setOverlayEnabled(true); Toast.makeText(this, "Floating HUD Netro diaktifkan.", Toast.LENGTH_SHORT).show() } else openAccessibilitySettings() }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        utility.addView(secondaryButton("PENGATURAN AKSESIBILITAS") { openAccessibilitySettings() }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) })
        utility.addView(label("FPS GAME: tidak tersedia melalui API Android umum. Netro hanya dapat menampilkan refresh rate layar, bukan FPS internal Minecraft.", 10f, muted, false).apply { setPadding(0, dp(8), 0, 0) })
        pageHost.addView(utility, matchWrap().apply { bottomMargin = dp(10) })

        val skills = cardContainer()
        skills.addView(label("NETRO SKILL BUTTON BUILDER", 14f, ink, true))
        skills.addView(label("Buat tombol skill tambahan seperti SKILL 1, DASH, atau POWER. Tombol akan muncul di HUD Netro dan dapat dikalibrasi ke tombol yang sesuai di layar Minecraft atau add-on Bedrock. Netro tidak dapat mengubah kode mod Java menjadi logika skill Bedrock secara universal.", 11f, muted, false))
        skills.addView(actionButton("＋  BUAT TOMBOL SKILL") { showSkillButtonDialog() }, LinearLayout.LayoutParams(dp(220), dp(42)).apply { topMargin = dp(8) })
        val custom = NetroControls.customItems(prefs)
        if (custom.isEmpty()) skills.addView(label("Belum ada tombol skill tambahan.", 10f, muted, false).apply { setPadding(0, dp(7), 0, 0) })
        custom.forEach { control ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(5), dp(4), dp(5)); background = rounded(0xFFF5F6F7.toInt(), 10, line) }
            row.addView(label("${control.label}  ·  ${control.shortLabel}", 11f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(secondaryButton("HAPUS") { NetroControls.removeCustomControl(prefs, control.id); NetroProfileStore.saveCurrent(prefs); refreshNetroHud(); renderPage() }, LinearLayout.LayoutParams(dp(68), dp(32)))
            skills.addView(row, matchWrap().apply { topMargin = dp(6) })
        }
        pageHost.addView(skills, matchWrap().apply { bottomMargin = dp(10) })

        val c = cardContainer()
        c.addView(label("KONVERTER ASET JAVA → BEDROCK", 14f, ink, true))
        c.addView(label("Pilih arsip Java .jar atau .zip. Netro mengekstrak PNG dari assets/*/textures, memetakan folder tekstur dasar, membuat atlas resource pack, dan menyiapkan template behavior pack di dalam file .mcaddon.", 12f, muted, false))
        c.addView(label("Batas: kode Java, Forge/Fabric, bytecode, model kompleks, animasi, resep, dan shader GLSL tidak diubah menjadi behavior Bedrock otomatis. Skill perlu dibuat ulang dengan API Bedrock yang sesuai; tombol skill Netro dapat dipetakan secara manual.", 11f, muted, false))
        c.addView(actionButton("⇧  PILIH JAVA .JAR / .ZIP") { chooseJavaArchive() }, LinearLayout.LayoutParams(dp(230), dp(44)).apply { topMargin = dp(10) })
        pageHost.addView(c, matchWrap().apply { bottomMargin = dp(10) })

        val shader = cardContainer()
        shader.addView(label("SHADER & JAVA VANILLA TEXTURE LAB", 14f, ink, true))
        shader.addView(label("Shader Java berbasis GLSL tidak dapat dipasang langsung pada Bedrock. Impor arsip resource Java milikmu untuk mengambil tekstur PNG dan membuat kerangka atlas Bedrock. Hasil tekstur tetap perlu pemeriksaan dan mapping per versi.", 11f, muted, false))
        shader.addView(secondaryButton("CARI VISUAL PACK KHUSUS BEDROCK ↗") { openUrl("https://www.curseforge.com/minecraft-bedrock") }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(8) })
        pageHost.addView(shader, matchWrap().apply { bottomMargin = dp(10) })

        val tuning = cardContainer()
        tuning.addView(label("MINECRAFT SETTINGS CENTER", 14f, ink, true))
        tuning.addView(label("Netro dapat membuka halaman info aplikasi game dan pengaturan layar Android. Pengaturan grafis internal, render distance, dan folder privat tetap dikendalikan Minecraft.", 11f, muted, false))
        tuning.addView(actionButton("BUKA PENGATURAN APLIKASI GAME") { openSelectedGameAppSettings() }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(8) })
        tuning.addView(secondaryButton("BUKA PENGATURAN LAYAR") { try { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) } catch (_: Exception) { Toast.makeText(this, "Pengaturan layar tidak tersedia.", Toast.LENGTH_SHORT).show() } }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) })
        tuning.addView(secondaryButton("JALANKAN MINECRAFT") { launchMinecraft() }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(6) })
        pageHost.addView(tuning, matchWrap().apply { bottomMargin = dp(10) })

        val performance = cardContainer()
        val activeProfile = prefs.getString(performanceProfileKey, "Balanced") ?: "Balanced"
        performance.addView(label("PERFORMANCE LAB", 14f, ink, true))
        performance.addView(label("Preset ini mengurangi ukuran dan opacity overlay Netro. Preset tidak mengubah FPS, clock GPU, atau engine Minecraft secara paksa.", 11f, muted, false))
        performance.addView(label("PROFIL AKTIF NETRO  ·  $activeProfile", 11f, ink, true))
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presetRow.addView(actionButton("SMOOTH") { applyPerformancePreset("smooth") }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6); topMargin = dp(8) })
        presetRow.addView(secondaryButton("BALANCED") { applyPerformancePreset("balanced") }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { rightMargin = dp(6); topMargin = dp(8) })
        presetRow.addView(secondaryButton("VISUAL") { applyPerformancePreset("visual") }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { topMargin = dp(8) })
        performance.addView(presetRow)
        performance.addView(label("SARAN OPTIMASI DI DALAM GAME", 11f, ink, true))
        performance.addView(label("Coba turunkan Render Distance, kurangi partikel, matikan opsi visual berat bila tersedia, dan gunakan pack ringan. Pengaturan tersedia dapat berbeda menurut versi Minecraft dan perangkat.", 11f, muted, false))
        performance.addView(label("PERANGKAT  ·  ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}  ·  ANDROID ${android.os.Build.VERSION.RELEASE}", 10f, muted, true))
        pageHost.addView(performance)
    }

    private fun showSkillButtonDialog() {
        val nameInput = EditText(this).apply { hint = "Nama tombol, contoh: Dash"; setSingleLine(true); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS }
        val shortInput = EditText(this).apply { hint = "Label pendek, contoh: DASH"; setSingleLine(true); setText("SKILL") ; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0); addView(nameInput); addView(shortInput) }
        AlertDialog.Builder(this)
            .setTitle("Buat tombol skill Netro")
            .setMessage("Tombol baru akan muncul di HUD. Setelah masuk Minecraft, tahan tombol tersebut untuk mengkalibrasi target tap.")
            .setView(content)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("BUAT") { _, _ ->
                val control = NetroControls.addCustomControl(prefs, nameInput.text.toString(), shortInput.text.toString())
                if (control == null) Toast.makeText(this, "Nama tombol tidak valid atau sudah digunakan.", Toast.LENGTH_LONG).show()
                else {
                    NetroProfileStore.saveCurrent(prefs)
                    refreshNetroHud()
                    Toast.makeText(this, "${control.label} ditambahkan. Kalibrasikan dari HUD saat Minecraft berjalan.", Toast.LENGTH_LONG).show()
                    renderPage()
                }
            }.show()
    }

    private fun isIndonesian(): Boolean = (prefs.getString(languageKey, "id") ?: "id") != "en"

    private fun toggleLanguage() {
        prefs.edit().putString(languageKey, if (isIndonesian()) "en" else "id").apply()
        buildShell()
        renderPage()
        NetroAccessibilityService.instance?.refreshHud()
    }

    private fun tr(value: String): String {
        // Most entries are English -> Indonesian. A small, explicit set uses
        // Indonesian -> English because those source labels are authored in Indonesian.
        if (isIndonesian()) {
            if (value in reversedLocalizationKeys) return value
            var translated = indonesianText[value] ?: value
            val fragments = listOf(
                "Accessibility service:" to "Layanan aksesibilitas:", "CONNECTED" to "TERHUBUNG", "WAITING / RECONNECT" to "MENUNGGU / HUBUNGKAN ULANG", "NOT ENABLED" to "BELUM AKTIF",
                "Overlay:" to "Overlay:", "Active profile:" to "Profil aktif:", "Calibrated targets:" to "Target terkalibrasi:", "TARGET CALIBRATED" to "TARGET TERKALIBRASI", "NEEDS CALIBRATION" to "PERLU KALIBRASI", "HOLD IN GAME" to "TAHAN DI DALAM GAME",
                "Virtual joystick:" to "Joystick virtual:", "Minecraft joystick target:" to "Target joystick Minecraft:", "CALIBRATED" to "TERKALIBRASI", "NOT CALIBRATED" to "BELUM DIKALIBRASI", "Each release sends one calibrated directional swipe. Repeat short swipes to keep moving; this is not continuous analog input." to "Setiap pelepasan mengirim satu swipe arah yang terkalibrasi. Ulangi swipe singkat untuk terus bergerak; ini bukan input analog kontinu."
            )
            fragments.forEach { (from, to) -> translated = translated.replace(from, to) }
            return translated
        }
        if (value in reversedLocalizationKeys) return indonesianText[value] ?: value
        return indonesianText.entries.firstOrNull { it.value == value }?.key ?: value
    }

    private val reversedLocalizationKeys = setOf(
        "DETEKSI GAME", "KONVERSI JAVA", "FPS & PERFORMA", "DOKUMENTASI RESMI", "TOMBOL F5 / Q / INVENTORY",
        "GUNAKAN BAHASA INDONESIA", "AKSES CEPAT", "FITUR UTAMA NETRO", "TERDETEKSI DARI ANDROID",
        "AKTIFKAN / ATUR FLOATING HUD", "PENGATURAN AKSESIBILITAS", "KONVERTER ASET JAVA → BEDROCK",
        "BUKA PENGATURAN APLIKASI GAME", "BUKA PENGATURAN LAYAR", "JALANKAN MINECRAFT", "SARAN OPTIMASI DI DALAM GAME",
        "Tombol khusus dapat ditambahkan",
        "• Deteksi instalasi Minecraft yang terlihat oleh Android\n• Impor world, resource pack, dan behavior pack\n• Floating Utility untuk F5, drop, inventory, jump, sneak, dan tombol lain\n• Profil HUD, joystick, dan tombol skill buatan sendiri\n• Konverter aset Java menjadi kerangka resource pack Bedrock\n• Pemeriksaan manifest, UUID, dependency, dan SHA-256",
        "Netro memindai aplikasi yang terlihat oleh Android. Jika nama paket game diubah, pilih aplikasi secara manual dari menu Versi. Informasi sumber instalasi bukan bukti asli atau bajakan.",
        "Tombol Netro mengirim tap ke koordinat layar yang kamu kalibrasi. Itu bukan tombol keyboard universal. Fungsinya tergantung susunan kontrol dan versi Minecraft.",
        "Netro memeriksa manifest dan meneruskan file .mcpack, .mcaddon, dan .mcworld ke Minecraft. Status aktif pack tetap dikelola dari pengaturan world Minecraft.",
        "Netro dapat mengekstrak PNG dan membuat atlas dasar serta template behavior pack. Kode Java, Forge/Fabric, model, animasi, dan shader GLSL tidak dapat dikonversi penuh secara otomatis.",
        "Bahasa bawaan Netro adalah Indonesia. Kamu dapat menggantinya ke English kapan saja.",
        "Panel mengambang Netro tersedia saat game Minecraft yang dipilih sedang aktif. Ketuk chip N untuk membuka 12 tombol utilitas. Aktifkan Aksesibilitas Netro dan kalibrasikan posisi kontrol di game.",
        "FPS GAME: tidak tersedia melalui API Android umum. Netro hanya dapat menampilkan refresh rate layar, bukan FPS internal Minecraft.",
        "Buat tombol skill tambahan seperti SKILL 1, DASH, atau POWER. Tombol akan muncul di HUD Netro dan dapat dikalibrasi ke tombol yang sesuai di layar Minecraft atau add-on Bedrock. Netro tidak dapat mengubah kode mod Java menjadi logika skill Bedrock secara universal.",
        "Pilih arsip Java .jar atau .zip. Netro mengekstrak PNG dari assets/*/textures, memetakan folder tekstur dasar, membuat atlas resource pack, dan menyiapkan template behavior pack di dalam file .mcaddon.",
        "Batas: kode Java, Forge/Fabric, bytecode, model kompleks, animasi, resep, dan shader GLSL tidak diubah menjadi behavior Bedrock otomatis. Skill perlu dibuat ulang dengan API Bedrock yang sesuai; tombol skill Netro dapat dipetakan secara manual.",
        "Shader Java berbasis GLSL tidak dapat dipasang langsung pada Bedrock. Impor arsip resource Java milikmu untuk mengambil tekstur PNG dan membuat kerangka atlas Bedrock. Hasil tekstur tetap perlu pemeriksaan dan mapping per versi.",
        "Netro dapat membuka halaman info aplikasi game dan pengaturan layar Android. Pengaturan grafis internal, render distance, dan folder privat tetap dikendalikan Minecraft.",
        "Preset ini mengurangi ukuran dan opacity overlay Netro. Preset tidak mengubah FPS, clock GPU, atau engine Minecraft secara paksa.",
        "Coba turunkan Render Distance, kurangi partikel, matikan opsi visual berat bila tersedia, dan gunakan pack ringan. Pengaturan tersedia dapat berbeda menurut versi Minecraft dan perangkat.",
        "Netro adalah launcher pendamping Minecraft Bedrock. Pilih menu di samping untuk mengatur game, mengimpor konten, dan menyesuaikan HUD. Setiap fitur memiliki penjelasan serta batas kompatibilitasnya.",
        "Aktifkan layanan Netro di Aksesibilitas. Saat Minecraft yang dipilih berada di depan, ketuk chip N untuk membuka panel utilitas. Kalibrasikan setiap target tombol di layar game terlebih dahulu.",
        "Android tidak memberi aplikasi pendamping akses umum ke FPS internal Minecraft. Netro dapat menampilkan refresh rate layar dan memberikan rekomendasi pengaturan, bukan mengarang angka FPS game.",
        "Pilih file .mcworld", "Impor Add-on", "Impor Dunia", "Pusat Kontrol", "Jalankan Minecraft", "Jelajahi proyek Bedrock"
    )

    private val indonesianText = mapOf(
        "⌂  Beranda" to "⌂  Beranda", "▦  Versi" to "▦  Versi", "⬡  Add-on" to "⬡  Add-on", "▣  Dunia" to "▣  Dunia", "✣  Kontrol" to "✣  Kontrol", "⚒  Tools" to "⚒  Alat", "ⓘ  Bantuan" to "ⓘ  Bantuan",
        "PUSAT KONTROL BEDROCK" to "PUSAT KONTROL BEDROCK", "PENGELOLA VERSI" to "PENGELOLA VERSI", "PUSTAKA ADD-ON" to "PUSTAKA ADD-ON", "PENGELOLA DUNIA" to "PENGELOLA DUNIA", "PROFIL HUD & KONTROL" to "PROFIL HUD & KONTROL", "PANDUAN NETRO" to "PANDUAN NETRO", "TOOLS & KONVERTER" to "ALAT & KONVERTER",
        "MAIN MINECRAFT" to "MAIN MINECRAFT", "STATUS GAME" to "STATUS GAME", "PUSAT IMPOR" to "PUSAT IMPOR", "KONTROL HUD" to "KONTROL HUD", "TERDETEKSI DARI ANDROID" to "TERDETEKSI DARI ANDROID", "Tombol khusus dapat ditambahkan" to "Tombol khusus dapat ditambahkan", "AKSES CEPAT" to "AKSES CEPAT", "FITUR UTAMA NETRO" to "FITUR UTAMA NETRO",
        "VERSION MANAGER" to "PENGELOLA VERSI", "ADD-ON LIBRARY" to "PUSTAKA ADD-ON", "WORLD MANAGER" to "PENGELOLA DUNIA", "HUD PROFILES & CONTROLS" to "PROFIL HUD & KONTROL", "TOOLS & CONVERTERS" to "ALAT & KONVERTER", "BEDROCK CONTROL CENTER" to "PUSAT KONTROL BEDROCK",
        "RESOURCE PACK MANAGER" to "PENGELOLA RESOURCE PACK", "BEHAVIOR PACK MANAGER" to "PENGELOLA BEHAVIOR PACK", "CREATOR CATALOG" to "KATALOG KREATOR", "IMPORTED PACK HISTORY" to "RIWAYAT IMPOR PACK", "IMPORT .MCWORLD" to "IMPOR .MCWORLD", "BACKUP & RESTORE" to "CADANGKAN & PULIHKAN",
        "SAVED CONTROL PROFILES" to "PROFIL KONTROL TERSIMPAN", "HUD LAYOUT PRESETS" to "PRESET TATA LETAK HUD", "VIRTUAL MOVEMENT JOYSTICK" to "JOYSTICK GERAK VIRTUAL", "NEW PROFILE" to "PROFIL BARU", "SAVE CURRENT" to "SIMPAN SAAT INI", "RESET HUD POSITIONS" to "RESET POSISI HUD", "CREATE HUD PROFILE" to "BUAT PROFIL HUD", "RENAME HUD PROFILE" to "GANTI NAMA PROFIL HUD",
        "AKTIFKAN / ATUR FLOATING HUD" to "ENABLE / CONFIGURE FLOATING HUD", "PENGATURAN AKSESIBILITAS" to "ACCESSIBILITY SETTINGS", "KONVERTER ASET JAVA → BEDROCK" to "JAVA ASSET → BEDROCK CONVERTER", "SHADER & JAVA VANILLA TEXTURE LAB" to "LAB SHADER & TEKSTUR JAVA VANILLA", "PERFORMANCE LAB" to "LAB PERFORMA", "SARAN OPTIMASI DI DALAM GAME" to "IN-GAME OPTIMIZATION TIPS",
        "SMOOTH" to "LANCAR", "BALANCED" to "SEIMBANG", "VISUAL" to "VISUAL", "BROWSE BEDROCK PROJECTS  ↗" to "JELAJAH ADD-ON BEDROCK  ↗", "BROWSE BEDROCK VISUAL PACKS  ↗" to "JELAJAH VISUAL PACK BEDROCK  ↗", "SELECT JAVA .JAR / .ZIP" to "PILIH JAVA .JAR / .ZIP", "OPEN SELECTED GAME APP SETTINGS" to "BUKA PENGATURAN GAME", "OPEN DISPLAY / REFRESH SETTINGS" to "BUKA PENGATURAN LAYAR / REFRESH", "OPEN MINECRAFT" to "BUKA MINECRAFT",
        "ACTIVE INSTALLATION" to "INSTALASI AKTIF", "UNIVERSAL GAME DETECTOR" to "DETEKTOR GAME UNIVERSAL", "SCAN MINECRAFT INSTALLATIONS" to "PINDAI INSTALASI MINECRAFT", "CHOOSE FROM INSTALLED APPS" to "PILIH DARI APLIKASI TERPASANG", "INSTALL / SWITCH BEDROCK VERSION" to "PASANG / GANTI VERSI BEDROCK", "SELECT MINECRAFT APK" to "PILIH APK MINECRAFT", "LAUNCH CURRENT VERSION" to "JALANKAN VERSI AKTIF", "OPEN OFFICIAL STORE" to "BUKA TOKO RESMI",
        "VERIFY MANIFEST + SHA-256" to "PERIKSA MANIFEST + SHA-256", "IMPORT RESOURCE PACK (.MCPACK)" to "IMPOR RESOURCE PACK (.MCPACK)", "IMPORT BEHAVIOR PACK / ADD-ON" to "IMPOR BEHAVIOR PACK / ADD-ON", "DETAILS" to "RINCIAN", "RE-IMPORT" to "IMPOR ULANG", "REMOVE" to "HAPUS", "CLOSE" to "TUTUP", "CANCEL" to "BATAL", "CREATE" to "BUAT", "SAVE" to "SIMPAN", "DELETE" to "HAPUS", "LOAD" to "MUAT", "EDIT" to "EDIT",
        "BEDROCK CONTROL CENTER" to "PUSAT KONTROL BEDROCK", "VERSION MANAGER" to "PENGELOLA VERSI", "ADD-ON LIBRARY" to "PUSTAKA ADD-ON", "WORLD MANAGER" to "PENGELOLA DUNIA", "HUD PROFILES & CONTROLS" to "PROFIL HUD & KONTROL", "NETRO GUIDE" to "PANDUAN NETRO", "TOOLS & CONVERTERS" to "ALAT & KONVERTER",
        "⌂  Home" to "⌂  Beranda", "▦  Versions" to "▦  Versi", "⬡  Packs" to "⬡  Add-on", "▣  Worlds" to "▣  Dunia", "✣  Controls" to "✣  Kontrol", "⚒  Tools" to "⚒  Alat", "ⓘ  Help" to "ⓘ  Bantuan",
        "YOUR BEDROCK.\nYOUR RULES." to "BEDROCK MILIKMU.\nATUR SESUKAMU.", "Satu pusat untuk versi, dunia, add-on, HUD, dan utilitas saat bermain." to "Satu tempat untuk mengatur versi, dunia, add-on, HUD, dan utilitas saat bermain.", "▶  MAIN MINECRAFT" to "▶  JALANKAN MINECRAFT",
        "ACTIVE INSTALLATION" to "INSTALASI AKTIF", "▶  LAUNCH CURRENT VERSION" to "▶  JALANKAN VERSI AKTIF", "OPEN OFFICIAL STORE" to "BUKA TOKO RESMI", "UNIVERSAL GAME DETECTOR" to "DETEKTOR GAME UNIVERSAL", "⌕  SCAN MINECRAFT INSTALLATIONS" to "⌕  PINDAI INSTALASI MINECRAFT", "CHOOSE FROM INSTALLED APPS" to "PILIH DARI APLIKASI TERPASANG", "INSTALL / SWITCH BEDROCK VERSION" to "PASANG / GANTI VERSI BEDROCK", "⇧  SELECT MINECRAFT APK" to "⇧  PILIH APK MINECRAFT", "VERSION STORAGE NOTES" to "CATATAN PENYIMPANAN VERSI",
        "RESOURCE PACK MANAGER" to "PENGELOLA RESOURCE PACK", "Impor .mcpack yang berisi module resources. Netro memeriksa manifest.json, mencatat pack yang pernah diimpor, lalu menyerahkan file ke Minecraft untuk proses instalasi." to "Impor .mcpack berisi module resources. Netro memeriksa manifest.json, mencatat pack yang pernah diimpor, lalu meneruskan file ke Minecraft untuk dipasang.", "＋  IMPORT RESOURCE PACK (.MCPACK)" to "＋  IMPOR RESOURCE PACK (.MCPACK)", "BEHAVIOR PACK MANAGER" to "PENGELOLA BEHAVIOR PACK", "Impor behavior pack atau add-on gabungan. Netro mengenali module data/script/resources berdasarkan manifest, termasuk lebih dari satu pack di dalam .mcaddon." to "Impor behavior pack atau add-on gabungan. Netro mengenali module data, script, dan resources berdasarkan manifest, termasuk beberapa pack dalam satu .mcaddon.", "＋  IMPORT BEHAVIOR PACK / ADD-ON" to "＋  IMPOR BEHAVIOR PACK / ADD-ON", "CREATOR CATALOG" to "KATALOG KREATOR", "Browse resource packs, behavior packs, maps, add-ons and visual packs made by creators. Downloads and creator permissions remain on the original platform." to "Jelajahi resource pack, behavior pack, peta, add-on, dan visual pack buatan kreator. Unduhan dan izin kreator tetap mengikuti platform asal.", "BROWSE BEDROCK PROJECTS  ↗" to "JELAJAH PROYEK BEDROCK  ↗", "IMPORTED PACK HISTORY" to "RIWAYAT IMPOR PACK",
        "WORLD IMPORT" to "IMPOR DUNIA", "Import a .mcworld file through Minecraft. Netro does not read private Minecraft world folders directly because Android restricts access to another app's private data." to "Impor file .mcworld melalui Minecraft. Netro tidak membaca folder privat dunia Minecraft secara langsung karena Android membatasi akses ke data privat aplikasi lain.", "＋  SELECT .MCWORLD" to "＋  PILIH .MCWORLD", "BACKUP & RESTORE" to "CADANGKAN & PULIHKAN", "For a reliable backup, export the world from Minecraft's own world settings, then keep the exported .mcworld file in a folder you control. Restore it here with Import World." to "Untuk cadangan yang aman, ekspor dunia dari pengaturan world Minecraft lalu simpan file .mcworld di folder yang kamu kelola. Pulihkan dengan Impor Dunia.",
        "SAVED CONTROL PROFILES" to "PROFIL KONTROL TERSIMPAN", "＋  NEW PROFILE" to "＋  PROFIL BARU", "SAVE CURRENT" to "SIMPAN SAAT INI", "HUD LAYOUT PRESETS" to "PRESET TATA LETAK HUD", "RESET HUD POSITIONS" to "RESET POSISI HUD", "VIRTUAL MOVEMENT JOYSTICK" to "JOYSTICK GERAK VIRTUAL", "CALIBRATE CENTER" to "KALIBRASI TITIK TENGAH", "IN-GAME TOUCH HUD" to "HUD SENTUH DALAM GAME", "OPEN ACCESSIBILITY SETTINGS" to "BUKA PENGATURAN AKSESIBILITAS", "ENABLE IN-GAME HUD" to "AKTIFKAN HUD DALAM GAME", "HIDE HUD" to "SEMBUNYIKAN HUD", "LAUNCH MINECRAFT" to "JALANKAN MINECRAFT", "12+ MAPPABLE TOUCH CONTROLS" to "12+ TOMBOL SENTUH YANG BISA DIPETAKAN", "TARGET CALIBRATED" to "TARGET TERKALIBRASI", "NEEDS CALIBRATION" to "PERLU KALIBRASI", "HOLD IN GAME" to "TAHAN DI DALAM GAME",
        "LANGUAGE SETTINGS" to "PENGATURAN BAHASA", "BAHASA / LANGUAGE" to "BAHASA", "FLOATING GAME UTILITY" to "UTILITAS GAME MENGAMBANG", "AKTIFKAN / ATUR FLOATING HUD" to "AKTIFKAN / ATUR HUD MENGAMBANG", "PENGATURAN AKSESIBILITAS" to "ACCESSIBILITY SETTINGS", "NETRO SKILL BUTTON BUILDER" to "PEMBUAT TOMBOL SKILL NETRO", "＋  BUAT TOMBOL SKILL" to "＋  BUAT TOMBOL SKILL", "KONVERTER ASET JAVA → BEDROCK" to "JAVA ASSET → BEDROCK CONVERTER", "SHADER & JAVA VANILLA TEXTURE LAB" to "LAB SHADER & TEKSTUR JAVA VANILLA", "MINECRAFT SETTINGS CENTER" to "PUSAT PENGATURAN MINECRAFT", "BUKA PENGATURAN APLIKASI GAME" to "OPEN GAME APP SETTINGS", "BUKA PENGATURAN LAYAR" to "OPEN DISPLAY SETTINGS", "JALANKAN MINECRAFT" to "LAUNCH MINECRAFT", "PERFORMANCE LAB" to "LAB PERFORMA", "SARAN OPTIMASI DI DALAM GAME" to "IN-GAME OPTIMIZATION TIPS",
        "SWITCH TO ENGLISH" to "GANTI KE BAHASA INGGRIS", "GUNAKAN BAHASA INDONESIA" to "USE INDONESIAN", "Bahasa bawaan Netro adalah Indonesia. Kamu dapat menggantinya ke English kapan saja." to "Netro uses Indonesian by default. You can switch to English at any time.",
        "Panel mengambang Netro tersedia saat game Minecraft yang dipilih sedang aktif. Ketuk chip N untuk membuka 12 tombol utilitas. Aktifkan Aksesibilitas Netro dan kalibrasikan posisi kontrol di game." to "Netro's floating panel appears while the selected Minecraft app is active. Tap the N chip to open 12 utility controls. Enable Netro Accessibility and calibrate each game touch target.",
        "FPS GAME: tidak tersedia melalui API Android umum. Netro hanya dapat menampilkan refresh rate layar, bukan FPS internal Minecraft." to "GAME FPS is not exposed through the normal Android API. Netro can show the display refresh rate, not Minecraft's internal FPS.",
        "Buat tombol skill tambahan seperti SKILL 1, DASH, atau POWER. Tombol akan muncul di HUD Netro dan dapat dikalibrasi ke tombol yang sesuai di layar Minecraft atau add-on Bedrock. Netro tidak dapat mengubah kode mod Java menjadi logika skill Bedrock secara universal." to "Create extra skill buttons such as SKILL 1, DASH, or POWER. Buttons appear in the Netro HUD and can be calibrated to the matching Minecraft or Bedrock Add-On screen control. Netro cannot universally translate Java mod code into Bedrock skill logic.",
        "Pilih arsip Java .jar atau .zip. Netro mengekstrak PNG dari assets/*/textures, memetakan folder tekstur dasar, membuat atlas resource pack, dan menyiapkan template behavior pack di dalam file .mcaddon." to "Select a Java .jar or .zip archive. Netro extracts PNG files from assets/*/textures, maps basic texture folders, creates a resource-pack atlas, and adds a behavior-pack template to an .mcaddon file.",
        "Batas: kode Java, Forge/Fabric, bytecode, model kompleks, animasi, resep, dan shader GLSL tidak diubah menjadi behavior Bedrock otomatis. Skill perlu dibuat ulang dengan API Bedrock yang sesuai; tombol skill Netro dapat dipetakan secara manual." to "Limit: Java code, Forge/Fabric hooks, bytecode, complex models, animations, recipes, and GLSL shaders are not automatically converted to Bedrock behavior. Skills must be recreated with supported Bedrock APIs; Netro skill buttons can be mapped manually.",
        "Shader Java berbasis GLSL tidak dapat dipasang langsung pada Bedrock. Impor arsip resource Java milikmu untuk mengambil tekstur PNG dan membuat kerangka atlas Bedrock. Hasil tekstur tetap perlu pemeriksaan dan mapping per versi." to "GLSL-based Java shaders cannot be installed directly on Bedrock. Import your own Java resource archive to extract PNG textures and create a Bedrock atlas scaffold. Texture results still need version-specific review and mapping.",
        "Netro dapat membuka halaman info aplikasi game dan pengaturan layar Android. Pengaturan grafis internal, render distance, dan folder privat tetap dikendalikan Minecraft." to "Netro can open the selected game's app-info page and Android display settings. Internal graphics options, render distance, and private game data remain controlled by Minecraft.",
        "Preset ini mengurangi ukuran dan opacity overlay Netro. Preset tidak mengubah FPS, clock GPU, atau engine Minecraft secara paksa." to "These presets reduce the size and opacity of the Netro overlay. They do not force changes to Minecraft FPS, GPU clocks, or its game engine.",
        "Coba turunkan Render Distance, kurangi partikel, matikan opsi visual berat bila tersedia, dan gunakan pack ringan. Pengaturan tersedia dapat berbeda menurut versi Minecraft dan perangkat." to "Try lowering Render Distance, reducing particles, disabling expensive visual options when available, and using lightweight packs. Options vary by Minecraft version and device.",
        "Netro adalah launcher pendamping Minecraft Bedrock. Pilih menu di samping untuk mengatur game, mengimpor konten, dan menyesuaikan HUD. Setiap fitur memiliki penjelasan serta batas kompatibilitasnya." to "Netro is a companion launcher for Minecraft Bedrock. Use the navigation to manage the game, import content, and customize the HUD. Each feature includes an explanation and compatibility notes.",
        "Aktifkan layanan Netro di Aksesibilitas. Saat Minecraft yang dipilih berada di depan, ketuk chip N untuk membuka panel utilitas. Kalibrasikan setiap target tombol di layar game terlebih dahulu." to "Enable Netro in Accessibility. When the selected Minecraft app is in the foreground, tap the N chip to open the utility panel. Calibrate each button target on the game screen first.",
        "Android tidak memberi aplikasi pendamping akses umum ke FPS internal Minecraft. Netro dapat menampilkan refresh rate layar dan memberikan rekomendasi pengaturan, bukan mengarang angka FPS game." to "Android does not give companion apps general access to Minecraft's internal FPS. Netro can show display refresh rate and recommendations, not invent a game FPS number.",
        "DETEKSI GAME" to "GAME DETECTION", "KONVERSI JAVA" to "JAVA CONVERSION", "FPS & PERFORMA" to "FPS & PERFORMANCE", "DOKUMENTASI RESMI" to "OFFICIAL DOCUMENTATION", "TOMBOL F5 / Q / INVENTORY" to "F5 / Q / INVENTORY BUTTONS",
        "GUNAKAN BAHASA INDONESIA" to "USE INDONESIAN", "AKSES CEPAT" to "QUICK ACTIONS", "FITUR UTAMA NETRO" to "NETRO FEATURES", "TERDETEKSI DARI ANDROID" to "DETECTED BY ANDROID", "Tombol khusus dapat ditambahkan" to "Custom buttons can be added",
        "• Deteksi instalasi Minecraft yang terlihat oleh Android\n• Impor world, resource pack, dan behavior pack\n• Floating Utility untuk F5, drop, inventory, jump, sneak, dan tombol lain\n• Profil HUD, joystick, dan tombol skill buatan sendiri\n• Konverter aset Java menjadi kerangka resource pack Bedrock\n• Pemeriksaan manifest, UUID, dependency, dan SHA-256" to "• Detect Minecraft installs visible to Android\n• Import worlds, resource packs, and behavior packs\n• Floating Utility for camera, drop, inventory, jump, sneak, and more\n• HUD profiles, joystick, and custom skill buttons\n• Convert Java texture assets into a Bedrock resource-pack scaffold\n• Manifest, UUID, dependency, and SHA-256 checks",
        "Netro memindai aplikasi yang terlihat oleh Android. Jika nama paket game diubah, pilih aplikasi secara manual dari menu Versi. Informasi sumber instalasi bukan bukti asli atau bajakan." to "Netro scans apps visible to Android. If the game's package name has changed, select it manually from the Versions page. Installer-source information does not prove whether a copy is genuine or pirated.",
        "Aktifkan layanan Netro di Aksesibilitas. Saat Minecraft yang dipilih berada di depan, ketuk chip N untuk membuka panel utilitas. Kalibrasikan setiap target tombol di layar game terlebih dahulu." to "Enable Netro in Accessibility. When the selected Minecraft app is in the foreground, tap the N chip to open the utility panel. Calibrate each button target on the game screen first.",
        "Tombol Netro mengirim tap ke koordinat layar yang kamu kalibrasi. Itu bukan tombol keyboard universal. Fungsinya tergantung susunan kontrol dan versi Minecraft." to "Netro buttons tap the screen coordinates you calibrate. They are not universal keyboard keys. Their effect depends on the control layout and Minecraft version.",
        "Netro memeriksa manifest dan meneruskan file .mcpack, .mcaddon, dan .mcworld ke Minecraft. Status aktif pack tetap dikelola dari pengaturan world Minecraft." to "Netro checks manifests and hands .mcpack, .mcaddon, and .mcworld files to Minecraft. Active-pack status is still managed from Minecraft world settings.",
        "Netro dapat mengekstrak PNG dan membuat atlas dasar serta template behavior pack. Kode Java, Forge/Fabric, model, animasi, dan shader GLSL tidak dapat dikonversi penuh secara otomatis." to "Netro can extract PNG files and create a basic atlas and behavior-pack template. Java code, Forge/Fabric logic, models, animations, and GLSL shaders cannot be fully converted automatically.",
        "Android tidak memberi aplikasi pendamping akses umum ke FPS internal Minecraft. Netro dapat menampilkan refresh rate layar dan memberikan rekomendasi pengaturan, bukan mengarang angka FPS game." to "Android does not expose Minecraft's internal FPS to ordinary companion apps. Netro can show display refresh rate and setting recommendations, not fabricate a game-FPS value.",
        "Pilih file .mcworld" to "Select a .mcworld file", "Impor Add-on" to "Import Add-On", "Impor Dunia" to "Import World", "Pusat Kontrol" to "Control Center", "Jalankan Minecraft" to "Launch Minecraft", "Jelajahi proyek Bedrock" to "Browse Bedrock Projects"
    )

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
        text = tr(value)
        textSize = size
        setTextColor(color)
        typeface = if (bold) Typeface.create("sans-serif-black", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
        setPadding(0, dp(3), 0, dp(5))
    }

    private fun actionButton(text: String, action: () -> Unit): Button = makeButton(text, accent, white, action)
    private fun secondaryButton(text: String, action: () -> Unit): Button = makeButton(text, 0xFFF3F4F6.toInt(), ink, action)

    private fun makeButton(text: String, bg: Int, fg: Int, action: () -> Unit): Button = Button(this).apply {
        this.text = tr(text)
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
                    pendingExport = createMcaddonScaffold(count)
                    Toast.makeText(this, if (count > 0) "$count tekstur dipetakan. Template resource + behavior pack dibuat; kode Java tidak dikonversi." else "Tidak ada PNG yang cocok. Template behavior/resource pack kosong tetap dibuat untuk porting manual.", Toast.LENGTH_LONG).show()
                    val out = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE, "Netro-Java-Bedrock-Port-Template.mcaddon")
                    }
                    startActivityForResult(out, 103)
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
        val categories = linkedMapOf<String, MutableList<String>>()
        var extracted = 0
        var scannedEntries = 0
        var totalBytes = 0L
        contentResolver.openInputStream(uri).use { raw ->
            requireNotNull(raw) { "File tidak bisa dibaca" }
            ZipInputStream(raw).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    scannedEntries++
                    require(scannedEntries <= 20000) { "Arsip terlalu besar: batas 20.000 entry" }
                    val normalized = entry.name.replace('\\', '/')
                    val parts = normalized.split('/').filter { it.isNotBlank() }
                    val textureIndex = parts.indexOfLast { it.equals("textures", true) }
                    val isAssetTexture = parts.firstOrNull() == "assets" && textureIndex >= 1 && textureIndex < parts.lastIndex
                    if (!entry.isDirectory && isAssetTexture && normalized.lowercase(Locale.ROOT).endsWith(".png")) {
                        val relativeParts = parts.drop(textureIndex + 1)
                        val javaCategory = relativeParts.firstOrNull()?.lowercase(Locale.ROOT) ?: "misc"
                        val bedrockCategory = when (javaCategory) {
                            "block", "blocks" -> "blocks"
                            "item", "items" -> "items"
                            "entity", "entities" -> "entity"
                            "particle", "particles", "effect", "effects" -> "particle"
                            "environment" -> "environment"
                            "gui" -> "ui"
                            else -> "java_imported"
                        }
                        val namespace = parts.getOrNull(1)?.replace(Regex("[^A-Za-z0-9_-]"), "_") ?: "minecraft"
                        val safeTail = relativeParts.drop(1).map { it.replace(Regex("[^A-Za-z0-9._-]"), "_") }
                        val relativeTexture = when {
                            namespace == "minecraft" && safeTail.isNotEmpty() -> safeTail.joinToString("/")
                            safeTail.isNotEmpty() -> (listOf(namespace) + safeTail).joinToString("/")
                            else -> "${namespace}_${relativeParts.lastOrNull()?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "texture.png"}"
                        }
                        if (relativeTexture.isNotBlank() && extracted < 5000) {
                            val bytes = readLimited(zip, 16 * 1024 * 1024)
                            totalBytes += bytes.size
                            require(totalBytes <= 256L * 1024L * 1024L) { "Total tekstur melebihi batas 256 MiB" }
                            val file = File(root, "textures/$bedrockCategory/$relativeTexture")
                            file.parentFile?.mkdirs()
                            file.writeBytes(bytes)
                            val pathWithoutExtension = "textures/$bedrockCategory/$relativeTexture".removeSuffix(".png")
                            if (bedrockCategory == "blocks" || bedrockCategory == "items") {
                                categories.getOrPut(bedrockCategory) { mutableListOf() }.add(pathWithoutExtension)
                            }
                            extracted++
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        require(extracted <= 5000) { "Arsip berisi terlalu banyak tekstur" }
        val resourceHeaderId = UUID.randomUUID().toString()
        val resourceModuleId = UUID.randomUUID().toString()
        val manifest = JSONObject().apply {
            put("format_version", 2)
            put("header", JSONObject().apply {
                put("name", "Netro Java Texture Port")
                put("description", "PNG texture extraction with a starter Bedrock atlas. Review paths and mappings before use.")
                put("uuid", resourceHeaderId)
                put("version", JSONArray().put(1).put(0).put(0))
                put("min_engine_version", JSONArray().put(1).put(20).put(0))
            })
            put("modules", JSONArray().put(JSONObject().apply {
                put("type", "resources")
                put("uuid", resourceModuleId)
                put("version", JSONArray().put(1).put(0).put(0))
            }))
        }
        File(root, "manifest.json").writeText(manifest.toString(2))
        categories["blocks"]?.takeIf { it.isNotEmpty() }?.let { paths ->
            val data = JSONObject()
            paths.distinct().forEach { path ->
                val key = path.substringAfterLast('/').replace(Regex("[^A-Za-z0-9_]+"), "_").removeSuffix("_png")
                data.put(key, JSONObject().put("textures", path))
            }
            File(root, "textures/terrain_texture.json").apply { parentFile?.mkdirs() }.writeText(
                JSONObject().put("resource_pack_name", "netro_java_import").put("texture_name", "atlas.terrain").put("padding", 8).put("num_mip_levels", 4).put("texture_data", data).toString(2)
            )
        }
        categories["items"]?.takeIf { it.isNotEmpty() }?.let { paths ->
            val data = JSONObject()
            paths.distinct().forEach { path ->
                val key = path.substringAfterLast('/').replace(Regex("[^A-Za-z0-9_]+"), "_").removeSuffix("_png")
                data.put(key, JSONObject().put("textures", path))
            }
            File(root, "textures/item_texture.json").apply { parentFile?.mkdirs() }.writeText(
                JSONObject().put("resource_pack_name", "netro_java_import").put("texture_name", "atlas.items").put("texture_data", data).toString(2)
            )
        }
        File(root, "NETRO-IMPORT-NOTES.txt").writeText(
            "Extracted from a user-selected Java .jar/.zip. PNG files were placed in Bedrock-style texture folders where a basic mapping was possible.\n" +
            "This is not a full converter: Java block/item IDs, models, geometry, animation, recipes, entities, code, Forge/Fabric hooks, shader GLSL and world mechanics are not converted. Review atlas keys and Bedrock version compatibility.\\n"
        )
        val report = JSONObject().apply {
            put("source", displayName(uri))
            put("extracted_png", extracted)
            put("block_textures", categories["blocks"]?.size ?: 0)
            put("item_textures", categories["items"]?.size ?: 0)
            put("generated_at_epoch_ms", System.currentTimeMillis())
            put("conversion", "texture extraction + starter atlas only; no Java code or shader conversion")
        }
        File(root, "netro-conversion-report.json").writeText(report.toString(2))
        return extracted
    }

    private fun createMcaddonScaffold(textureCount: Int): File {
        val resourceRoot = File(cacheDir, "netro_java_extract")
        val behaviorRoot = File(cacheDir, "netro_java_behavior_template").apply { deleteRecursively(); mkdirs() }
        val behaviorManifest = JSONObject().apply {
            put("format_version", 2)
            put("header", JSONObject().apply {
                put("name", "Netro Java Mod Port Template")
                put("description", "Starter behavior pack. Java code was not converted; implement supported Bedrock behavior here.")
                put("uuid", UUID.randomUUID().toString())
                put("version", JSONArray().put(1).put(0).put(0))
                put("min_engine_version", JSONArray().put(1).put(20).put(0))
            })
            put("modules", JSONArray().put(JSONObject().apply {
                put("type", "data")
                put("uuid", UUID.randomUUID().toString())
                put("version", JSONArray().put(1).put(0).put(0))
            }))
        }
        File(behaviorRoot, "manifest.json").writeText(behaviorManifest.toString(2))
        val functions = File(behaviorRoot, "functions/netro").apply { mkdirs() }
        File(functions, "skill_1.mcfunction").writeText("# Template only. Add supported Bedrock commands for Skill 1.\n")
        File(functions, "skill_2.mcfunction").writeText("# Template only. Add supported Bedrock commands for Skill 2.\n")
        File(functions, "skill_3.mcfunction").writeText("# Template only. Add supported Bedrock commands for Skill 3.\n")
        File(behaviorRoot, "NETRO-JAVA-PORT-INFO.json").writeText(
            JSONObject().put("source_texture_count", textureCount).put("java_logic_converted", false).put("shader_converted", false).toString(2)
        )
        File(behaviorRoot, "NETRO-SKILL-PORTING-GUIDE.txt").writeText(
            "This is a starter behavior pack, not an automatic Java mod conversion.\n" +
            "Reimplement skill logic using supported Bedrock Add-On features and APIs. Use Netro Skill Button Builder to add touch buttons, then calibrate each button against an existing in-game UI control.\n" +
            "Java bytecode, Forge/Fabric events, Java shaders and Java-only mechanics cannot be translated by renaming files.\\n"
        )
        val output = File(cacheDir, "Netro-Java-Bedrock-Port-Template.mcaddon")
        ZipOutputStream(FileOutputStream(output)).use { zip ->
            fun addDirectory(folder: File, prefix: String) {
                folder.walkTopDown().filter { it.isFile }.forEach { file ->
                    val relative = file.relativeTo(folder).invariantSeparatorsPath
                    zip.putNextEntry(ZipEntry("$prefix/$relative"))
                    file.inputStream().use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            addDirectory(resourceRoot, "NetroJavaResourcePack")
            addDirectory(behaviorRoot, "NetroJavaBehaviorPack")
        }
        return output
    }

    private fun exportPending(uri: Uri) {
        val file = pendingExport ?: return
        try {
            contentResolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
            Toast.makeText(this, "File .mcaddon template berhasil disimpan.", Toast.LENGTH_LONG).show()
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
