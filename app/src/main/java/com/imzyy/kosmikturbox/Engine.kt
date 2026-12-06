package com.imzyy.kosmikturbox

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import kotlin.concurrent.thread
import rikka.shizuku.Shizuku

class Mode(val nama: String, val gm: String, val scale: Double, val fps: Int, val extra: String = "")

object Engine {
    val log = mutableStateOf("Siap, bro. Aktifin Shizuku dulu biar sakti.")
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

    fun prefs(c: Context) = c.getSharedPreferences("kt", 0)
    fun pkg(c: Context) = prefs(c).getString("pkg", "") ?: ""

    fun ready() = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    fun brand(c: Context): String {
        val p = prefs(c).getString("brand", "auto")
        return if (p != "auto") p!! else if (Build.MANUFACTURER.equals("samsung", true)) "samsung" else "lain"
    }

    fun sh(cmd: String): String = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val o = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        p.waitFor(); o.trim()
    } catch (e: Throwable) { "ERROR: ${e.cause?.message ?: e.message}" }

    fun run(label: String, cmd: String) {
        if (!ready()) { log.value = "Shizuku belum aktif, bro. Aktifin dulu di tab Beranda."; return }
        log.value = "$label ..."
        thread { val r = sh(cmd); log.value = "$label selesai ✔\n" + r.take(250) }
    }

    fun applyMode(c: Context, m: Mode) {
        val p = pkg(c)
        var cmd = "settings put global low_power 0\n"
        if (p.isNotBlank()) cmd += "cmd game set --mode ${m.gm} --downscale ${m.scale} --fps ${m.fps} $p\n"
        run("Mode ${m.nama}", cmd + m.extra)
    }

    fun blok(c: Context, level: Int) {
        val p = pkg(c)
        if (p.isBlank()) { log.value = "Pilih game dulu di tab Game."; return }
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

    fun bersihkan() = run("Bersihin memori + cache", "am kill-all\ncmd package trim-caches 999G\nsync")

    fun pendingin(c: Context) {
        val p = pkg(c)
        run("Pendingin (kurangin beban)",
            "am kill-all\n" + if (p.isNotBlank()) "cmd game set --mode battery --downscale 0.8 --fps 45 $p" else "")
    }

    fun grafik(c: Context, nama: String) {
        val p = pkg(c); if (p.isBlank()) { log.value = "Pilih game dulu."; return }
        val (s, f) = when (nama) { "Standar" -> 1.0 to 60; "Bagus" -> 1.0 to 90; else -> 1.0 to 120 }
        run("Grafik $nama", "cmd game set --mode performance --downscale $s --fps $f $p")
    }

    fun opsiHp(c: Context) {
        if (brand(c) == "samsung")
            run("Opsi Samsung", "settings put secure game_auto_temperature_control 0\n" +
                "settings put global cached_apps_freezer disabled")
        else
            run("Opsi HP lain", "settings put global adaptive_battery_management_enabled 0\n" +
                "settings put global cached_apps_freezer disabled")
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
