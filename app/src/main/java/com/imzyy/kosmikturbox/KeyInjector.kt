package com.imzyy.kosmikturbox

import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import java.lang.reflect.Method

/**
 * Keyboard + mouse PC ASLI lewat Shizuku (InputManager.injectInputEvent).
 * Beda dengan `input keyevent` (cuma ketuk), di sini key bisa DITAHAN: tekan = key turun, lepas = key naik,
 * persis keyboard fisik. Semua lewat refleksi; bila perangkat menolak event, hasilnya FALSE dan UI
 * menampilkan kegagalan. Tidak ada fallback palsu yang mengaku berhasil.
 */
object KeyInjector {
    private var service: Any? = null
    private var injectM: Method? = null
    private var lastTry = 0L
    private val downAt = HashMap<Int, Long>()
    private val order = ArrayList<Int>()
    private var mouseBtn = 0
    private var mouseDownTime = 0L

    @Synchronized private fun init(): Boolean {
        if (injectM != null) return true
        val now = SystemClock.elapsedRealtime()
        if (now - lastTry < 3000L) return false
        lastTry = now
        return try {
            try {
                val c = Class.forName("org.lsposed.hiddenapibypass.HiddenApiBypass")
                c.getMethod("addHiddenApiExemptions", Array<String>::class.java).invoke(null, arrayOf("L"))
            } catch (_: Throwable) {}
            val helper = Class.forName("rikka.shizuku.SystemServiceHelper")
            val binder = helper.getMethod("getSystemService", String::class.java).invoke(null, "input") as IBinder
            val wrapped = Class.forName("rikka.shizuku.ShizukuBinderWrapper")
                .getConstructor(IBinder::class.java).newInstance(binder) as IBinder
            val stub = Class.forName("android.hardware.input.IInputManager\$Stub")
            service = stub.getMethod("asInterface", IBinder::class.java).invoke(null, wrapped)
            injectM = Class.forName("android.hardware.input.IInputManager")
                .getMethod("injectInputEvent", InputEvent::class.java, java.lang.Integer.TYPE)
            true
        } catch (_: Throwable) { service = null; injectM = null; false }
    }

    fun available(): Boolean = Engine.ready() && init()

    private fun send(ev: InputEvent): Boolean = try {
        (injectM?.invoke(service, ev, 0) as? Boolean) == true
    } catch (_: Throwable) { false }

    private fun metaNow(): Int {
        var m = 0
        if (downAt.containsKey(KeyEvent.KEYCODE_SHIFT_LEFT) || downAt.containsKey(KeyEvent.KEYCODE_SHIFT_RIGHT)) m = m or KeyEvent.META_SHIFT_ON
        if (downAt.containsKey(KeyEvent.KEYCODE_CTRL_LEFT) || downAt.containsKey(KeyEvent.KEYCODE_CTRL_RIGHT)) m = m or KeyEvent.META_CTRL_ON
        if (downAt.containsKey(KeyEvent.KEYCODE_ALT_LEFT) || downAt.containsKey(KeyEvent.KEYCODE_ALT_RIGHT)) m = m or KeyEvent.META_ALT_ON
        return m
    }

    @Synchronized private fun key(code: Int, down: Boolean): Boolean {
        if (down && downAt.containsKey(code)) return true
        if (!down && !downAt.containsKey(code)) return true
        val now = SystemClock.uptimeMillis()
        val t0 = if (down) now else (downAt[code] ?: now)
        val src = if (code in KeyEvent.KEYCODE_BUTTON_A..KeyEvent.KEYCODE_BUTTON_MODE) InputDevice.SOURCE_GAMEPAD else InputDevice.SOURCE_KEYBOARD
        val ev = KeyEvent(t0, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0, metaNow(), -1, 0, 0, src)
        val ok = send(ev)
        if (ok) {
            if (down) {
                downAt[code] = now
                if (code !in order) order.add(code)
            } else {
                downAt.remove(code)
                order.remove(code)
            }
        }
        // On rejected key-up, keep the pressed state so RELEASE ALL can retry instead of
        // forgetting a key that may still be down in the target input pipeline.
        return ok
    }

    @Synchronized private fun mouse(button: Int, down: Boolean, px: Float, py: Float): Boolean {
        val now = SystemClock.uptimeMillis()
        val before = mouseBtn
        mouseBtn = if (down) mouseBtn or button else mouseBtn and button.inv()
        if (before == 0 && mouseBtn != 0) mouseDownTime = now
        val action = when {
            before == 0 && mouseBtn != 0 -> MotionEvent.ACTION_DOWN
            before != 0 && mouseBtn == 0 -> MotionEvent.ACTION_UP
            else -> MotionEvent.ACTION_MOVE
        }
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { x = px; y = py; pressure = if (mouseBtn != 0) 1f else 0f; size = 1f })
        val ev = MotionEvent.obtain(mouseDownTime, now, action, 1, props, coords, metaNow(), mouseBtn, 1f, 1f, -1, 0, InputDevice.SOURCE_MOUSE, 0)
        val ok = send(ev)
        ev.recycle()
        if (!ok) {
            // Restore our bookkeeping on failure; a later RELEASE ALL may retry the release.
            mouseBtn = before
        }
        return ok
    }

    private fun scroll(up: Boolean, px: Float, py: Float): Boolean {
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            x = px; y = py; setAxisValue(MotionEvent.AXIS_VSCROLL, if (up) 1f else -1f)
        })
        val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, props, coords, 0, 0, 1f, 1f, -1, 0, InputDevice.SOURCE_MOUSE, 0)
        val ok = send(ev)
        ev.recycle()
        return ok
    }

    /** spec: "W", "SPACE", "CTRL+C", "LEFT_CLICK", "RIGHT_CLICK", "SCROLL_UP". down=true tekan, false lepas. */
    fun press(spec: String, down: Boolean, x: Int, y: Int): Boolean {
        if (!available()) return false
        val tokens = if (spec.equals("WASD", true)) listOf("W", "A", "S", "D")
            else spec.uppercase().split("+").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        val list = if (down) tokens else tokens.reversed()
        var ok = true
        val pressed = ArrayList<String>()
        for (t in list) {
            val r = when (t) {
                "LEFT_CLICK" -> mouse(MotionEvent.BUTTON_PRIMARY, down, x.toFloat(), y.toFloat())
                "RIGHT_CLICK" -> mouse(MotionEvent.BUTTON_SECONDARY, down, x.toFloat(), y.toFloat())
                "SCROLL_UP" -> if (down) scroll(true, x.toFloat(), y.toFloat()) else true
                "SCROLL_DOWN" -> if (down) scroll(false, x.toFloat(), y.toFloat()) else true
                else -> KeyMap.code(t)?.let { key(it, down) } ?: false
            }
            if (r && down) pressed.add(t)
            if (!r) {
                ok = false
                // A chord is all-or-nothing: release earlier keys if a later key was rejected.
                if (down) {
                    pressed.asReversed().forEach { token ->
                        when (token) {
                            "LEFT_CLICK" -> mouse(MotionEvent.BUTTON_PRIMARY, false, x.toFloat(), y.toFloat())
                            "RIGHT_CLICK" -> mouse(MotionEvent.BUTTON_SECONDARY, false, x.toFloat(), y.toFloat())
                            else -> KeyMap.code(token)?.let { key(it, false) }
                        }
                    }
                    break
                }
            }
        }
        return ok
    }

    @Synchronized fun releaseAll() {
        if (injectM == null) return
        order.toList().reversed().forEach { try { key(it, false) } catch (_: Throwable) {} }
        if (mouseBtn != 0) {
            val b = mouseBtn
            listOf(MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_SECONDARY).forEach { if (b and it != 0) try { mouse(it, false, 1f, 1f) } catch (_: Throwable) {} }
        }
    }
}
