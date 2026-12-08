package com.imzyy.kosmikturbox

import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import kotlin.concurrent.thread
import rikka.shizuku.Shizuku

class Mode(val nama: String, val gm: String, val scale: Double, val fps: Int, val extra: String = "")
class Opt(val id: String, val nama: String, val ket: String, val ik: String = id)

object Engine {
    val log = mutableStateOf("Siap, bro. Aktifin Shizuku dulu biar sakti.")
    val busy = mutableStateOf("")          // id optimize yang lagi jalan
    val allRun = mutableStateOf(false)     // "Optimize Semua" lagi jalan
    @Volatile var listener: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private const val T = "/data/local/tmp/kt"

    val modes = listOf(
        Mode("Hemat", "battery", 0.7, 30),
        Mode("Seimbang", "standard", 1.0, 60),
        Mode("Performa", "performance", 1.0, 90),
        Mode("Ultra", "performance", 0.9, 120),
        Mode("Anti Freeze", "performance", 0.75, 60,
            "device_config put activity_manager max_phantom_processes 2147483647\n" +
            "settings put global settings_enable_monitor_phantom_procs false\n" +
            "settings put global cached_apps_freezer disabled\nam kill-all")
    )

    val opts = listOf(
        Opt("ram", "RAM", "Bersih cepat"),
        Opt("ramx", "RAM DALAM", "Tutup paksa"),
        Opt("cache", "CACHE", "Buang cache"),
        Opt("cool", "COOL", "Pendingin"),
        Opt("net", "NET", "Jaringan"),
        Opt("dnd", "DND", "Notif"),
        Opt("hp", "HP", "Opsi HP")
    )

    fun changed() { main.post { listener?.invoke() } }
    fun say(s: String) { log.value = s; changed() }

    fun prefs(c: Context) = c.getSharedPreferences("kt", 0)
    fun pkg(c: Context) = prefs(c).getString("pkg", "") ?: ""

    /** Level tekstur disimpan per game agar pilihan di halaman Grafik dan floating panel selalu sama. */
    fun graphicsLevel(c: Context): Int {
        val p = pkg(c)
        if (p.isBlank()) return 0
        return prefs(c).getInt("lv_$p", 2).coerceIn(0, 4)
    }

    fun graphicsEnabled(c: Context): Boolean {
        val p = pkg(c)
        return p.isNotBlank() && prefs(c).getBoolean("pix_enabled_$p", false)
    }

    /** Memvalidasi target dan Shizuku sebelum mengubah profil Grafik Kotak. */
    fun applyGraphicsLevel(c: Context, level: Int): Boolean {
        val p = pkg(c)
        if (p.isBlank()) {
            say("Pilih game dulu di tab Game sebelum mengubah Grafik Kotak.")
            return false
        }
        if (!ready()) {
            say("Aktifkan Shizuku dan izinkan Kosmik TurboX terlebih dahulu.")
            return false
        }
        val safeLevel = level.coerceIn(0, 4)
        prefs(c).edit()
            .putInt("lv_$p", safeLevel)
            .putBoolean("pix_enabled_$p", safeLevel > 0)
            .apply()
        blok(c, safeLevel)
        return true
    }

    @Volatile private var cachedHomePackage = ""

    /** Recognizes game apps and game-specific launchers, but never the device HOME launcher. */
    fun isGamePackage(c: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return try {
            var home = cachedHomePackage
            if (home.isBlank()) {
                home = c.packageManager.resolveActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY
                )?.activityInfo?.packageName.orEmpty()
                cachedHomePackage = home
            }
            if (packageName == home) return false
            if (packageName == pkg(c)) return true
            val app = c.packageManager.getApplicationInfo(packageName, 0)
            val label = c.packageManager.getApplicationLabel(app).toString().lowercase()
            val p = packageName.lowercase()
            val gameHints = listOf("roblox", "minecraft", "pubg", "freefire", "free fire", "mobile legends", "mlbb", "genshin", "call of duty", "codm")
            // Android Java-game launchers (e.g. Pojav/Zalith/Fold Craft) are game frontends,
            // not replacement HOME launchers; the HOME package was excluded above.
            val javaGameLauncherHints = listOf("pojav", "zalith", "mcinabox", "foldcraft", "tungsten.fcl", "boardwalk", "minecraftjava")
            (app.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0 ||
                app.category == android.content.pm.ApplicationInfo.CATEGORY_GAME ||
                label.contains("game") || label.contains("gaming") ||
                p.contains("game") || p.contains("gaming") ||
                gameHints.any { label.contains(it) || p.contains(it.replace(" ", "")) } ||
                javaGameLauncherHints.any { label.replace(" ", "").contains(it) || p.contains(it) } ||
                hasGameEngine(app)
        } catch (_: Throwable) { false }
    }

    /** Game dari Galaxy Store / Palm Store / Vivo / APK manual sering tanpa flag game: kenali dari mesin game di dalamnya. */
    private val engineLibs = listOf("libunity", "libil2cpp", "libUE4", "libUnreal", "libcocos", "libgodot", "libyoyo",
        "libSDL2", "libgdx", "libGameMaker", "libpojav", "libgl4es", "liblwjgl", "libopenal", "libffmpeg_game")
    private fun hasGameEngine(app: android.content.pm.ApplicationInfo): Boolean = try {
        java.io.File(app.nativeLibraryDir).list()?.any { n -> engineLibs.any { n.startsWith(it) } } == true
    } catch (_: Throwable) { false }

    fun ready() = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    fun brand(c: Context): String {
        val p = prefs(c).getString("brand", "auto")
        return if (p != "auto") p!! else if (Build.MANUFACTURER.equals("samsung", true)) "samsung" else "lain"
    }

    fun proc(cmd: String): Process? = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
    } catch (e: Throwable) { null }

    fun sh(cmd: String): String = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val o = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        p.waitFor(); o.trim()
    } catch (e: Throwable) { "ERROR: ${e.cause?.message ?: e.message}" }

    fun run(label: String, cmd: String) {
        if (!ready()) { say("Shizuku belum aktif, bro. Aktifin dulu di tab Beranda."); return }
        say("$label ...")
        thread { val r = sh(cmd); say("$label selesai ✔\n" + r.take(250)) }
    }

    /** Tugas optimize satu-satu: ada indikator "lagi jalan" + hasil terformat. */
    fun task(id: String, label: String, cmd: String, fmt: (String) -> String = { it.take(250) }) {
        if (!ready()) { say("Shizuku belum aktif, bro. Aktifin dulu di tab Beranda."); return }
        if (busy.value.isNotEmpty() || allRun.value) { say("Masih jalan, tunggu bentar ya."); return }
        busy.value = id; say("$label ...")
        thread { val r = sh(cmd); busy.value = ""; say("$label selesai ✔\n" + fmt(r)) }
    }

    // ---------- RAM ----------
    // Alur: catat RAM bebas -> cari app pihak ketiga yang prosesnya hidup (kecuali game, launcher,
    // keyboard, sistem, Shizuku, daftar "keep") -> tutup -> kill cache proses -> hitung RAM bebas lagi.
    private fun ramScript(c: Context, deep: Boolean): String {
        val extra = (prefs(c).getString("keep", "") ?: "").split(",").map { it.trim() }
        val keep = (listOf(pkg(c), c.packageName, "moe.shizuku.privileged.api", "com.android.systemui",
            "com.android.phone", "com.google.android.gms") + extra).filter { it.isNotBlank() }.joinToString(" ")
        val act = if (deep) "am force-stop" else "am kill"
        val dp = if (deep) "sync; echo 3 > /proc/sys/vm/drop_caches 2>/dev/null" else ""
        return """
mkdir -p ${T}
memav() { awk '/MemAvailable/{print int(§2/1024)}' /proc/meminfo; }
B=§(memav)
pm list packages -3 | cut -d: -f2 | sort -u > ${T}/p3
ps -A -o NAME= 2>/dev/null | cut -d: -f1 | sort -u > ${T}/live
HL=§(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n1 | cut -d/ -f1)
IM=§(settings get secure default_input_method 2>/dev/null | cut -d/ -f1)
{ echo "§HL"; echo "§IM"; printf '%s\n' ${keep}; } | sort -u > ${T}/keep
grep -Fxf ${T}/live ${T}/p3 | grep -vFxf ${T}/keep > ${T}/kill
N=§(wc -l < ${T}/kill)
while read -r p; do ${act} §p >/dev/null 2>&1; done < ${T}/kill
am kill-all >/dev/null 2>&1
${dp}
sleep 1
A=§(memav)
echo "RAM|§B|§A|§N"
""".replace('§', '$')
    }

    private fun fmtRam(r: String): String {
        val l = r.lines().lastOrNull { it.startsWith("RAM|") } ?: return r.take(200)
        val p = l.split("|")
        if (p.size < 4) return r.take(200)
        val b = p[1].trim().toIntOrNull() ?: 0; val a = p[2].trim().toIntOrNull() ?: 0; val n = p[3].trim().toIntOrNull() ?: 0
        val d = a - b
        return "RAM bebas $a MB (" + (if (d >= 0) "+$d" else "$d") + " MB) • $n app ditutup"
    }

    fun ram(c: Context, deep: Boolean) =
        task("ram", if (deep) "RAM dalam" else "RAM", ramScript(c, deep)) { fmtRam(it) }

    // ---------- CACHE ----------
    private fun cacheScript() = """
fr() { df -k /data | tail -n1 | awk '{print int(§4/1024)}'; }
B=§(fr)
cmd package trim-caches 999G >/dev/null 2>&1
sync
A=§(fr)
echo "CACHE|§B|§A"
""".replace('§', '$')

    private fun fmtCache(r: String): String {
        val l = r.lines().lastOrNull { it.startsWith("CACHE|") } ?: return r.take(200)
        val p = l.split("|")
        if (p.size < 3) return r.take(200)
        val d = (p[2].trim().toIntOrNull() ?: 0) - (p[1].trim().toIntOrNull() ?: 0)
        return if (d > 0) "Cache dibuang $d MB" else "Cache sudah bersih"
    }

    fun cache() = task("cache", "Cache", cacheScript()) { fmtCache(it) }

    // ---------- lainnya ----------
    private fun modeCmd(c: Context, m: Mode, packageName: String = pkg(c), changePowerSave: Boolean = true): String {
        var cmd = if (changePowerSave) "settings put global low_power 0\n" else ""
        if (packageName.matches(Regex("[A-Za-z0-9_.]+"))) {
            val manualCap = prefs(c).getInt("manual_frame_cap", 0)
            val manualCapPackage = prefs(c).getString("auto_frame_pkg", "").orEmpty()
            val useManualCap = prefs(c).getBoolean("manual_frame_cap_enabled", false) &&
                manualCapPackage == packageName && manualCap in 30..120
            val fpsCap = if (useManualCap) manualCap else m.fps
            cmd += "cmd game set --mode ${m.gm} --downscale ${m.scale} --fps $fpsCap $packageName\n"
        }
        return cmd + m.extra
    }

    fun applyMode(c: Context, m: Mode) = run("Mode ${m.nama}", modeCmd(c, m))

    /** Applies a saved profile to a detected foreground game without changing the user's selected game. */
    fun applyModeForPackage(c: Context, packageName: String, m: Mode): Boolean {
        if (!packageName.matches(Regex("[A-Za-z0-9_.]+"))) {
            say("Auto Profile dibatalkan: package game tidak valid.")
            return false
        }
        if (!ready()) {
            say("Auto Profile menunggu Shizuku aktif dan diizinkan.")
            return false
        }
        run("Auto Profile • ${m.nama}", modeCmd(c, m, packageName, changePowerSave = false))
        return true
    }

    // Network toggle is Wi-Fi-only. Never disable Data Saver or force mobile data to stay active.
    private fun netCmd(on: Boolean) =
        if (on) "cmd wifi force-low-latency-mode enabled 2>/dev/null"
        else "cmd wifi force-low-latency-mode disabled 2>/dev/null"

    fun net(on: Boolean) = run("Latensi Wi-Fi", netCmd(on))
    fun dnd(on: Boolean) = run("Mode DND", if (on) "cmd notification set_dnd priority" else "cmd notification set_dnd off")

    private fun hpCmd(c: Context) =
        if (brand(c) == "samsung") "settings put secure game_auto_temperature_control 0\nsettings put global cached_apps_freezer disabled"
        else "settings put global adaptive_battery_management_enabled 0\nsettings put global cached_apps_freezer disabled"

    fun opsiHp(c: Context) = run(if (brand(c) == "samsung") "Opsi Samsung" else "Opsi HP lain", hpCmd(c))

    /** Optimize semua: RAM, cache, DND, opsi HP, lalu mode terpilih. Tidak mengubah kebijakan data. */
    fun semua(c: Context, done: () -> Unit = {}) {
        if (!ready()) { say("Shizuku belum aktif, bro. Aktifin dulu di tab Beranda."); return }
        if (busy.value.isNotEmpty() || allRun.value) { say("Masih jalan, tunggu bentar ya."); return }
        val md = modes[prefs(c).getInt("mode", 1).coerceIn(0, modes.size - 1)]
        allRun.value = true; changed()
        thread {
            val out = ArrayList<String>()
            val steps = listOf("ram" to "RAM", "cache" to "Cache", "dnd" to "Notif", "hp" to "Opsi HP", "hp2" to "Mode ${md.nama}")
            steps.forEachIndexed { i, st ->
                busy.value = if (st.first == "hp2") "" else st.first
                say("Optimize ${i + 1}/${steps.size} • ${st.second} ...")
                val r = when (st.first) {
                    "ram" -> fmtRam(sh(ramScript(c, false)))
                    "cache" -> fmtCache(sh(cacheScript()))
                    "dnd" -> { sh("cmd notification set_dnd priority"); "DND ON" }
                    "hp" -> { sh(hpCmd(c)); "Opsi HP diterapkan" }
                    else -> { sh(modeCmd(c, md)); "Mode ${md.nama} aktif" }
                }
                out.add("✔ $r")
            }
            busy.value = ""; allRun.value = false
            say("Optimize semua selesai ✔\n" + out.joinToString("\n"))
            main.post { done() }
        }
    }

    fun blok(c: Context, level: Int) {
        val p = pkg(c)
        if (p.isBlank()) { say("Pilih game dulu di tab Game."); return }
        if (level <= 0) {
            run("Grafik kotak OFF",
                "settings delete global angle_gl_driver_selection_pkgs\n" +
                "settings delete global angle_gl_driver_selection_values\n" +
                "setprop debug.angle.feature_overrides_enabled ''\nam force-stop $p")
        } else run("Grafik kotak lv$level",
            "settings put global angle_gl_driver_selection_pkgs $p\n" +
            "settings put global angle_gl_driver_selection_values angle\n" +
            "setprop debug.angle.feature_overrides_enabled " +
            "'forceTextureLodOffset$level:forceNearest*:disableAniso*:forceFragment*:compress*:convert*'\n" +
            "am force-stop $p")
    }

    fun pendingin(c: Context) {
        val p = pkg(c)
        run("Pendingin (kurangin beban)",
            "am kill-all\n" + if (p.isNotBlank()) "cmd game set --mode battery --downscale 0.8 --fps 45 $p" else "")
    }

    fun grafik(c: Context, nama: String) {
        val p = pkg(c); if (p.isBlank()) { say("Pilih game dulu."); return }
        val (s, f) = when (nama) { "Standar" -> 1.0 to 60; "Bagus" -> 1.0 to 90; else -> 1.0 to 120 }
        run("Grafik $nama", "cmd game set --mode performance --downscale $s --fps $f $p")
    }

    fun makro(c: Context, v: Map<String, Float>) {
        val sp = ((v["VIRTUAL MOUSE SUPER FAST"] ?: 1f) - 1f) * 7f
        run("Makro licin", "settings put system pointer_speed ${sp.coerceIn(-7f, 7f)}\n" +
            "settings put secure long_press_timeout ${(250 / (v["LICINNYA"] ?: 1f).coerceAtLeast(0.3f)).toInt()}")
    }

    fun shot(): ByteArray? = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", "screencap -p"), null, null) as Process
        val b = p.inputStream.readBytes(); p.waitFor(); b
    } catch (e: Throwable) { null }
}
