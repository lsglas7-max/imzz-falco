package com.imzyy.kosmikturbox

import android.view.KeyEvent

/**
 * Jembatan keyboard fisik (USB / Bluetooth / OTG) -> kontrol sentuh PC KEYS.
 * Hanya tombol yang sudah kamu mapping (mode TAP / HOLD / JOYSTICK / SWIPE / DRAG) yang dicegat.
 * Mode KEYBOARD EVENT tidak dicegat karena keyboard fisik sudah langsung dibaca game.
 * Tombol lain, dan semua app di luar target, tetap lewat normal.
 *
 * Mode jembatan (pref "phys_kbd_mode"): 0 = OFF, 1 = GAME PROFIL (hanya mapping yang terikat package),
 * 2 = SEMUA (mapping tanpa package ikut jalan di app mana pun kecuali Kosmik TurboX sendiri).
 */
class PhysicalKeyBridge(private val service: TouchControlAccessibilityService) {
    private data class Mapped(
        val spec: String, val mode: String,
        val x: Int, val y: Int, val x2: Int, val y2: Int,
        val duration: Int, val pkg: String
    )

    private var rawCache: String? = null
    private var cache: List<Mapped> = emptyList()
    private val down = HashSet<Int>()
    private val holds = HashMap<Int, String>()
    private val physJoy = HashSet<String>()
    private var seq = 0

    private val dirVec = mapOf(
        KeyEvent.KEYCODE_W to (0f to -1f), KeyEvent.KEYCODE_A to (-1f to 0f),
        KeyEvent.KEYCODE_S to (0f to 1f), KeyEvent.KEYCODE_D to (1f to 0f)
    )

    private val dirCodes = mapOf(
        "W" to KeyEvent.KEYCODE_W, "A" to KeyEvent.KEYCODE_A,
        "S" to KeyEvent.KEYCODE_S, "D" to KeyEvent.KEYCODE_D
    )

    private fun controls(): List<Mapped> {
        val raw = Engine.prefs(service.applicationContext).getString("floating_key_controls", "") ?: ""
        if (raw == rawCache) return cache
        rawCache = raw
        cache = raw.lineSequence().mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 3) null else Mapped(
                p[1].uppercase(), p[2],
                p.getOrNull(3)?.toIntOrNull() ?: 0, p.getOrNull(4)?.toIntOrNull() ?: 0,
                p.getOrNull(5)?.toIntOrNull() ?: 0, p.getOrNull(6)?.toIntOrNull() ?: 0,
                p.getOrNull(7)?.toIntOrNull() ?: 650, p.getOrNull(8).orEmpty()
            )
        }.filter { it.mode in setOf("TAP", "HOLD", "JOYSTICK", "SWIPE", "DRAG") && (it.x > 0 || it.y > 0) }.toList()
        return cache
    }

    private fun dirTokens(spec: String): List<String>? {
        val t = spec.split("+").map { it.trim() }
        return if (t.isNotEmpty() && t.size <= 2 && t.all { it in dirCodes }) t else null
    }

    private fun isWasdJoy(m: Mapped) = m.mode == "JOYSTICK" && dirTokens(m.spec) != null

    fun releaseAll() {
        down.clear()
        holds.values.forEach { service.endHold(it) }
        holds.clear()
        physJoy.toList().forEach { service.endHold(it) }
        physJoy.clear()
    }

    fun onKey(event: KeyEvent): Boolean {
        val ctx = service.applicationContext
        val mode = Engine.prefs(ctx).getInt("phys_kbd_mode", 1)
        val pkg = TouchControlAccessibilityService.activePackage
        if (mode == 0 || pkg.isBlank() || pkg == ctx.packageName) {
            if (down.isNotEmpty() || physJoy.isNotEmpty() || holds.isNotEmpty()) releaseAll()
            return false
        }
        val code = event.keyCode
        val list = controls().filter { it.pkg == pkg || (mode == 2 && it.pkg.isBlank()) }
        if (list.isEmpty()) {
            if (down.isNotEmpty() || physJoy.isNotEmpty() || holds.isNotEmpty()) releaseAll()
            return false
        }

        val joys = list.filter { isWasdJoy(it) }
        val joyLetters = joys.flatMap { dirTokens(it.spec).orEmpty() }.toSet()
        val isDir = dirCodes.any { (letter, kc) -> letter in joyLetters && kc == code }
        val single = if (isDir) null else list.firstOrNull { m ->
            !isWasdJoy(m) && !m.spec.contains("+") && KeyMap.code(m.spec)?.let { KeyMap.matches(it, code) } == true
        }
        if (!isDir && single == null) return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) return true // tahan fisik = tidak spam, cukup ditelan
                down.add(code)
                if (isDir) joyDown(code, joys.first())
                else fireDown(code, single!!)
            }
            KeyEvent.ACTION_UP -> {
                down.remove(code)
                if (isDir) joyUp(code)
                else holds.remove(code)?.let { service.endHold(it) }
            }
        }
        return true
    }

    private fun fireDown(code: Int, m: Mapped) {
        when (m.mode) {
            "TAP" -> service.tap(m.x, m.y)
            "SWIPE" -> service.swipe(m.x, m.y, m.x2, m.y2, m.duration)
            "DRAG" -> service.drag(m.x, m.y, m.x2, m.y2, m.duration)
            else -> { // HOLD dan JOYSTICK kustom: ditahan selama tombol fisik ditekan
                holds.remove(code)?.let { service.endHold(it) }
                val id = "phys_${code}_${++seq}"
                val tx = if (m.mode == "JOYSTICK") m.x2 else m.x
                val ty = if (m.mode == "JOYSTICK") m.y2 else m.y
                if (service.beginHold(id, m.x, m.y, tx, ty)) holds[code] = id
            }
        }
    }

    /**
     * W/A/S/D fisik = satu jari joystick yang dibagi bersama tombol layar. Tekan W lalu D = jari yang
     * sama bergeser ke diagonal, bukan jari kedua (yang di Minecraft dibaca sebagai geser kamera).
     */
    private fun joyDown(code: Int, center: Mapped) {
        val v = dirVec[code] ?: return
        val radius = center.duration.takeIf { it in 80..180 } ?: 88
        val id = "phys_dir_$code"
        if (service.beginJoystick(id, center.x, center.y, v.first, v.second, radius)) physJoy.add(id)
    }

    private fun joyUp(code: Int) {
        val id = "phys_dir_$code"
        if (physJoy.remove(id)) service.endHold(id)
    }
}
