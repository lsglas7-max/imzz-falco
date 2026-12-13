package com.imzyy.kosmikturbox

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.AccessibilityService.GestureResultCallback
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import java.util.ArrayDeque
import kotlin.math.roundToInt
import kotlin.math.sqrt
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Touch bridge for games that do not consume Android keyboard key events.
 * It only sends gestures explicitly configured by the user; it does not read window content.
 */
class TouchControlAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var current: TouchControlAccessibilityService? = null
            private set

        /** Last foreground package reported by window-state events; no UI text/nodes are read. */
        @Volatile var activePackage: String = ""
            private set

        fun isEnabled(context: Context): Boolean {
            return try {
                val expected = ComponentName(context, TouchControlAccessibilityService::class.java)
                    .flattenToString()
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
                enabled.split(':').any { it.equals(expected, ignoreCase = true) }
            } catch (_: Throwable) { false }
        }

        fun openSettings(context: Context) {
            try {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) {}
        }

        private const val SEGMENT_MS = 180L
        /** Jari joystick: DOWN diam dulu di pusat (dibaca game sebagai sentuhan joystick), baru digeser. */
        private const val PRESS_MS = 90L
        private const val MOVE_MS = 110L
        private const val RELEASE_MS = 30L
        private const val TAP_MS = 65L
        private const val MAX_HELD = 6
        private const val MAX_PENDING = 24
    }

    private data class HeldTouch(
        val id: String,
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int
    )

    private data class OneShot(
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
        val durationMs: Long,
        val curvePercent: Int = 0,
        val done: ((Boolean) -> Unit)? = null
    )

    /** Satu arah joystick (W/A/S/D) dari satu pemilik: tombol layar atau keyboard fisik. */
    private data class JoyOwner(val cx: Int, val cy: Int, val dx: Float, val dy: Float, val radius: Int)

    private val main = Handler(Looper.getMainLooper())
    private val joyOwners = LinkedHashMap<String, JoyOwner>()
    private var joyId: String? = null
    private var joySeq = 0
    private val wantedHeld = LinkedHashMap<String, HeldTouch>()
    @Volatile private var heldIdsSnapshot: Set<String> = emptySet()
    private var continuedStrokes = LinkedHashMap<String, GestureDescription.StrokeDescription>()
    private val lastPoints = HashMap<String, Pair<Int, Int>>()
    private val pending = ArrayDeque<OneShot>()
    private var dispatching = false

    private val keyBridge by lazy { PhysicalKeyBridge(this) }

    override fun onServiceConnected() {
        super.onServiceConnected()
        current = this
        try {
            serviceInfo = serviceInfo?.apply { flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS }
        } catch (_: Throwable) {}
    }

    /** Keyboard fisik -> kontrol sentuh yang sudah dimapping. Tombol yang tidak dimapping tetap lewat. */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        return try { keyBridge.onKey(event) } catch (_: Throwable) { false }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Read only the package identifier for app/game scoping. Never inspect text or window nodes.
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            val cls = event.className?.toString().orEmpty()
            // Panel/overlay Kosmik sendiri dan panel sistem (volume, shade) tidak boleh menghapus package game
            // yang sedang dimainkan; kalau tidak, keyboard fisik mati sampai window game berganti lagi.
            val ownOverlay = pkg == packageName && !cls.endsWith("MainActivity")
            val systemPanel = pkg == "com.android.systemui"
            if (pkg.isNotBlank() && !ownOverlay && !systemPanel) {
                if (pkg != activePackage) { try { keyBridge.releaseAll() } catch (_: Throwable) {} }
                activePackage = pkg
            }
        }
    }

    override fun onInterrupt() {
        try { keyBridge.releaseAll() } catch (_: Throwable) {}
        releaseAll()
    }

    override fun onDestroy() {
        releaseAll()
        if (current === this) {
            current = null
            activePackage = ""
        }
        super.onDestroy()
    }

    fun isHolding(id: String): Boolean = heldIdsSnapshot.contains(id)

    private fun publishHeldIds() {
        heldIdsSnapshot = wantedHeld.keys.toSet() + joyOwners.keys
    }

    fun tap(x: Int, y: Int): Boolean = enqueue(OneShot(x, y, x, y, TAP_MS))

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): Boolean =
        enqueue(OneShot(x1, y1, x2, y2, durationMs.coerceIn(80, 8_000).toLong()))

    /** Queues a real DRAG touch (ACTION_DOWN -> MOVE -> ACTION_UP) without blocking the accessibility thread. */
    fun drag(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): Boolean =
        enqueue(OneShot(x1, y1, x2, y2, durationMs.coerceIn(120, 8_000).toLong()))

    private fun addHeldTouchOnMain(id: String, x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        if (id.isBlank() || (wantedHeld.size >= MAX_HELD && !wantedHeld.containsKey(id))) return false
        wantedHeld[id] = HeldTouch(id, x1, y1, x2, y2)
        publishHeldIds()
        lastPoints[id] = x1 to y1
        dispatchNext()
        return true
    }

    fun beginHold(id: String, x1: Int, y1: Int, x2: Int = x1, y2: Int = y1): Boolean {
        if (id.isBlank()) return false
        // Quick Controls normally calls this on the main thread. Handle that path synchronously
        // so the UI only lights up after the hold has actually been queued by the service.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return addHeldTouchOnMain(id, x1, y1, x2, y2)
        }
        val latch = CountDownLatch(1)
        var accepted = false
        main.post {
            accepted = addHeldTouchOnMain(id, x1, y1, x2, y2)
            latch.countDown()
        }
        return try { latch.await(900, TimeUnit.MILLISECONDS) && accepted }
        catch (_: InterruptedException) { Thread.currentThread().interrupt(); false }
    }

    fun endHold(id: String) {
        main.post {
            wantedHeld.remove(id)
            if (joyOwners.remove(id) != null) syncJoystick()
            publishHeldIds()
            dispatchNext()
        }
    }

    fun releaseAll() {
        main.post {
            wantedHeld.clear()
            joyOwners.clear()
            joyId = null
            publishHeldIds()
            dispatchNext()
        }
    }

    private fun <T> onMainSync(default: T, block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val latch = CountDownLatch(1)
        var out = default
        main.post { out = block(); latch.countDown() }
        return try { if (latch.await(900, TimeUnit.MILLISECONDS)) out else default }
        catch (_: InterruptedException) { Thread.currentThread().interrupt(); default }
    }

    /**
     * Joystick W/A/S/D digabung jadi SATU jari: tombol layar dan keyboard fisik berbagi pointer yang sama.
     * Tekan W lalu D = jari yang sama bergeser ke diagonal (tidak ada jari kedua yang dibaca game sebagai
     * kamera). Lepas semua arah = jari diangkat.
     */
    fun beginJoystick(id: String, cx: Int, cy: Int, dx: Float, dy: Float, radius: Int): Boolean =
        onMainSync(false) {
            if (id.isBlank()) return@onMainSync false
            joyOwners[id] = JoyOwner(cx, cy, dx, dy, radius)
            val ok = syncJoystick()
            if (!ok) joyOwners.remove(id)
            publishHeldIds()
            ok
        }

    private fun syncJoystick(): Boolean {
        val cur = joyId
        var sx = 0f
        var sy = 0f
        joyOwners.values.forEach { sx += it.dx; sy += it.dy }
        val mag = sqrt(sx * sx + sy * sy)
        if (joyOwners.isEmpty() || mag < 0.01f) {
            if (cur != null) wantedHeld.remove(cur)
            joyId = null
            publishHeldIds()
            dispatchNext()
            return true
        }
        if (mag > 1f) { sx /= mag; sy /= mag }
        val first = joyOwners.values.first()
        val dm = resources.displayMetrics
        val tx = (first.cx + sx * first.radius).roundToInt().coerceIn(0, (dm.widthPixels - 1).coerceAtLeast(0))
        val ty = (first.cy + sy * first.radius).roundToInt().coerceIn(0, (dm.heightPixels - 1).coerceAtLeast(0))
        val existing = cur?.let { wantedHeld[it] }
        if (cur != null && existing != null && existing.x1 == first.cx && existing.y1 == first.cy) {
            wantedHeld[cur] = existing.copy(x2 = tx, y2 = ty)
        } else {
            if (cur != null) wantedHeld.remove(cur)
            if (wantedHeld.size >= MAX_HELD) { joyId = null; return false }
            val nid = "__joy_${++joySeq}"
            wantedHeld[nid] = HeldTouch(nid, first.cx, first.cy, tx, ty)
            lastPoints[nid] = first.cx to first.cy
            joyId = nid
        }
        publishHeldIds()
        dispatchNext()
        return true
    }

    fun tapBlocking(x: Int, y: Int, timeoutMs: Long = 4_000): Boolean =
        enqueueBlocking(OneShot(x, y, x, y, TAP_MS), timeoutMs)

    fun swipeBlocking(
        x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int,
        curvePercent: Int = 0, timeoutMs: Long = 10_000
    ): Boolean = enqueueBlocking(
        OneShot(x1, y1, x2, y2, durationMs.coerceIn(80, 8_000).toLong(), curvePercent.coerceIn(-35, 35)),
        timeoutMs
    )

    /** Real touchscreen drag: ACTION_DOWN at start, MOVE along the path, ACTION_UP at end. */
    fun dragBlocking(
        x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int,
        curvePercent: Int = 0, timeoutMs: Long = 12_000
    ): Boolean = enqueueBlocking(
        OneShot(x1, y1, x2, y2, durationMs.coerceIn(120, 8_000).toLong(), curvePercent.coerceIn(-35, 35)),
        timeoutMs
    )

    fun holdBlocking(id: String, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): Boolean {
        // Macro hold has a known duration, so use one finite stroke and wait for its result.
        // The live Quick Bar uses beginHold/endHold to keep a joystick pointer down until release.
        if (id.isBlank()) return false
        val duration = durationMs.coerceIn(80, 8_000).toLong()
        return enqueueBlocking(OneShot(x1, y1, x2, y2, duration), duration + 5_000L)
    }

    private fun enqueue(item: OneShot): Boolean {
        main.post {
            if (pending.size >= MAX_PENDING) return@post
            pending.addLast(item)
            dispatchNext()
        }
        return true
    }

    private fun enqueueBlocking(item: OneShot, timeoutMs: Long): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        val latch = CountDownLatch(1)
        var result = false
        main.post {
            if (pending.size >= MAX_PENDING) {
                latch.countDown()
            } else {
                pending.addLast(item.copy(done = { ok -> result = ok; latch.countDown() }))
                dispatchNext()
            }
        }
        return try { latch.await(timeoutMs, TimeUnit.MILLISECONDS) && result }
        catch (_: InterruptedException) { Thread.currentThread().interrupt(); false }
    }

    /**
     * Continued strokes keep touch pointers down between short gesture batches. This lets a
     * button remain held until ACTION_UP and permits several configured keys to be held together.
     */
    private fun needsMove(): Boolean = wantedHeld.any { (id, w) ->
        continuedStrokes.containsKey(id) &&
            lastPoints[id]?.let { it.first != w.x2 || it.second != w.y2 } == true
    }

    private fun dispatchNext() {
        if (dispatching) return

        // A continued pointer remains DOWN after its first stroke completes. Do not resend
        // empty 180 ms gestures continuously: that would interrupt a player's other finger.
        // Dispatch again only when a pointer is added/released/moved or a one-shot action is queued.
        val hasNewHeld = wantedHeld.keys.any { !continuedStrokes.containsKey(it) }
        val hasReleasedHeld = continuedStrokes.keys.any { !wantedHeld.containsKey(it) }
        if (pending.isEmpty() && !hasNewHeld && !hasReleasedHeld && !needsMove()) return

        val ids = LinkedHashSet<String>().apply {
            addAll(continuedStrokes.keys)
            addAll(wantedHeld.keys)
        }
        val builder = GestureDescription.Builder()
        val nextStrokes = LinkedHashMap<String, GestureDescription.StrokeDescription>()
        val ends = HashMap<String, Pair<Int, Int>>()
        var strokeCount = 0

        ids.forEach { id ->
            if (strokeCount >= GestureDescription.getMaxStrokeCount()) return@forEach
            val wanted = wantedHeld[id]
            val previous = continuedStrokes[id]
            if (wanted == null && previous == null) return@forEach

            val path = Path()
            val stroke = when {
                previous == null && wanted != null -> {
                    // Tekan dulu di titik awal (pusat joystick / tombol) tanpa bergerak. Game membaca ini
                    // sebagai sentuhan di tombol, bukan swipe kamera. Geser ke arah target menyusul.
                    path.moveTo(wanted.x1.toFloat(), wanted.y1.toFloat())
                    path.lineTo(wanted.x1.toFloat(), wanted.y1.toFloat())
                    ends[id] = wanted.x1 to wanted.y1
                    GestureDescription.StrokeDescription(path, 0, PRESS_MS, true)
                }
                previous != null -> {
                    val from = lastPoints[id] ?: if (wanted != null) (wanted.x1 to wanted.y1) else return@forEach
                    val dest = if (wanted != null) (wanted.x2 to wanted.y2) else from
                    path.moveTo(from.first.toFloat(), from.second.toFloat())
                    path.lineTo(dest.first.toFloat(), dest.second.toFloat())
                    ends[id] = dest
                    val duration = when {
                        wanted == null -> RELEASE_MS
                        dest != from -> MOVE_MS
                        else -> SEGMENT_MS
                    }
                    previous.continueStroke(path, 0, duration, wanted != null)
                }
                else -> return@forEach
            }
            builder.addStroke(stroke)
            strokeCount++
            if (wanted != null) nextStrokes[id] = stroke
        }

        val sent = ArrayList<OneShot>()
        while (pending.isNotEmpty() && strokeCount < GestureDescription.getMaxStrokeCount()) {
            val item = pending.removeFirst()
            val path = Path().apply {
                moveTo(item.x1.toFloat(), item.y1.toFloat())
                val dx = (item.x2 - item.x1).toFloat()
                val dy = (item.y2 - item.y1).toFloat()
                val length = sqrt(dx * dx + dy * dy)
                val bend = length * (item.curvePercent.coerceIn(-35, 35) / 100f)
                if (kotlin.math.abs(bend) >= 1f && length > 1f) {
                    // Quadratic path keeps the exact start/end but adds a user-selected gentle arc.
                    val nx = -dy / length
                    val ny = dx / length
                    val cx = (item.x1 + item.x2) / 2f + nx * bend
                    val cy = (item.y1 + item.y2) / 2f + ny * bend
                    quadTo(cx, cy, item.x2.toFloat(), item.y2.toFloat())
                } else {
                    lineTo(item.x2.toFloat(), item.y2.toFloat())
                }
            }
            builder.addStroke(GestureDescription.StrokeDescription(path, 0, item.durationMs.coerceAtLeast(1L)))
            sent.add(item)
            strokeCount++
        }

        if (strokeCount == 0) return
        dispatching = true
        val accepted = try {
            dispatchGesture(builder.build(), object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    dispatching = false
                    continuedStrokes = nextStrokes
                    ends.forEach { (id, point) -> if (nextStrokes.containsKey(id)) lastPoints[id] = point }
                    sent.forEach { it.done?.invoke(true) }
                    lastPoints.keys.retainAll(continuedStrokes.keys + wantedHeld.keys)
                    // Processes any press/release/move queued while this gesture was in flight.
                    dispatchNext()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    dispatching = false
                    continuedStrokes.clear()
                    lastPoints.clear()
                    wantedHeld.clear()
                    joyOwners.clear()
                    joyId = null
                    publishHeldIds()
                    sent.forEach { it.done?.invoke(false) }
                    while (pending.isNotEmpty()) pending.removeFirst().done?.invoke(false)
                    Toast.makeText(applicationContext, "Touch Engine: gesture dibatalkan oleh sistem atau aplikasi", Toast.LENGTH_SHORT).show()
                }
            }, main)
        } catch (_: Throwable) { false }

        if (!accepted) {
            dispatching = false
            continuedStrokes.clear()
            lastPoints.clear()
            wantedHeld.clear()
            joyOwners.clear()
            joyId = null
            publishHeldIds()
            sent.forEach { it.done?.invoke(false) }
            while (pending.isNotEmpty()) pending.removeFirst().done?.invoke(false)
            Toast.makeText(applicationContext, "Touch Engine: gesture tidak diterima", Toast.LENGTH_SHORT).show()
        }
    }

}
