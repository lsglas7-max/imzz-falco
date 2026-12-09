package com.imzyy.kosmikturbox

import android.app.*
import android.app.usage.UsageStatsManager
import android.app.usage.UsageEvents
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.*
import android.provider.Settings
import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.*
import android.widget.*
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.PI
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable
import java.util.Calendar
import java.util.Locale
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

/** Small, recognizable mouse glyph used by the movable system-wide cursor. */
private class MouseGlyphView(context: android.content.Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF16171B.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f }
    private val wheel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5F6570.toInt(); strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val body = RectF(w * .19f, h * .08f, w * .81f, h * .92f)
        canvas.drawRoundRect(body, w * .30f, w * .30f, fill)
        canvas.drawRoundRect(body, w * .30f, w * .30f, edge)
        canvas.drawLine(w * .5f, h * .10f, w * .5f, h * .39f, edge)
        canvas.drawLine(w * .5f, h * .19f, w * .5f, h * .31f, wheel)
    }
}

/** Independent, non-touchable arrow cursor that follows the virtual pointer position. */
private class CursorGlyphView(context: android.content.Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111318.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.2f; strokeJoin = Paint.Join.ROUND }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val path = android.graphics.Path().apply {
            moveTo(w * .12f, h * .06f)
            lineTo(w * .82f, h * .66f)
            lineTo(w * .52f, h * .69f)
            lineTo(w * .68f, h * .96f)
            lineTo(w * .51f, h * 1.0f)
            lineTo(w * .34f, h * .74f)
            lineTo(w * .18f, h * .93f)
            close()
        }
        canvas.drawPath(path, fill)
        canvas.drawPath(path, edge)
    }
}

private data class FloatingKeyControl(
    val name: String,
    val spec: String,
    val mode: String = "KEY",
    val x: Int = 0,
    val y: Int = 0,
    val x2: Int = 0,
    val y2: Int = 0,
    val duration: Int = 650,
    val profilePackage: String = ""
) {
    fun externalPayload(): String = listOf(mode, spec, x, y, x2, y2, duration, profilePackage).joinToString(",")
}
private data class ExternalControl(
    val type: String,
    val label: String,
    val payload: String,
    val scope: String,
    val visible: Boolean = true,
    /** Exact package binding for GAME INI SAJA; blank keeps category/all-app scope behavior. */
    val targetPackage: String = ""
)
private data class FloatingGameUsage(val packageName: String, val label: String, val millis: Long)
private data class FloatingMenyalaUsage(val todayMillis: Long, val games: List<FloatingGameUsage>, val evolutionMillis: Long)

class FloatingService : Service() {
    private var accountAccessDenied = false
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: LinearLayout? = null
    /** Jendela kanan terpisah agar area tengah game benar-benar tidak tertutup saat landscape. */
    private var rightPanel: View? = null
    private var rightPanelLp: WindowManager.LayoutParams? = null
    /** Non-touchable center chevrons that complete the RedMagic-style landscape frame. */
    private var landscapeFrame: View? = null
    private var pointer: View? = null
    private var pointerLp: WindowManager.LayoutParams? = null
    private var cursorOverlay: View? = null
    private var cursorLp: WindowManager.LayoutParams? = null
    private var macroEditorCard: View? = null
    private var macroScrollView: ScrollView? = null
    private var macroEditorStatus: TextView? = null
    private var openPanelAction: (() -> Unit)? = null
    private var scrollMacroAction: (() -> Unit)? = null
    private var scrollSectionAction: ((String) -> Unit)? = null
    private var toneGenerator: ToneGenerator? = null
    private val h = Handler(Looper.getMainLooper())
    private var builtWide: Boolean? = null
    private var macroPads: MacroPads? = null
    private var topStrip: TopStrip? = null
    private val displayManager by lazy { getSystemService(DISPLAY_SERVICE) as DisplayManager }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            h.postDelayed({
                repositionFloatingControls()
                macroPads?.reposition()
                val wideNow = isWideNow()
                if (builtWide != null && builtWide != wideNow && bubble != null) rebuildUi()
            }, 140)
        }
    }
    /** Layout ROG 3 kolom dipakai di tablet DAN di HP yang diputar landscape (dulu cuma lebar >= 600dp, jadi HP tidak pernah berubah). */
    private fun isWideNow(): Boolean {
        val b = wm.currentWindowMetrics.bounds
        val dpW = b.width() / resources.displayMetrics.density
        return dpW >= 600f || (b.width() > b.height() && dpW >= 440f)
    }
    private val cellMirrors = ArrayList<Pair<String, IkonView>>()

    private val pointerRestore = Runnable {
        pointerLp?.let { p ->
            p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            try { pointer?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
    }
    private var monitorCard: LinearLayout? = null
    private var monitorLp: WindowManager.LayoutParams? = null
    private var monitorOpen = false
    private var wideSystemMonitorVisible = true
    private val monitorTexts = HashMap<String, TextView>()
    private var monitorIcon: ImageView? = null
    private var monitorIconPackage = ""
    private var macroPreview: ImageView? = null
    private var pcKeyPreviewContainer: View? = null
    private var menyalaIntroText: TextView? = null
    private var menyalaStageText: TextView? = null
    private var menyalaIconText: TextView? = null
    private var menyalaProgressText: TextView? = null
    private var menyalaSummaryText: TextView? = null
    private var menyalaHistoryRows: LinearLayout? = null
    private var menyalaRefreshAt = 0L
    private var menyalaPeriod = "Hari"
    private var menyalaIntroAnimator: ValueAnimator? = null
    private var menyalaIntroGeneration = 0
    private var menyalaRefreshGeneration = 0
    private var menyalaLastStage = -1
    private var menyalaCurrentSection = false
    private val menyalaPeriodButtons = LinkedHashMap<String, TextView>()
    private var macroStatus: TextView? = null
    private val macroSlotViews = HashMap<Int, TextView>()
    private var refreshMacroStepsAction: (() -> Unit)? = null
    private var externalBar: LinearLayout? = null
    private var externalBarLp: WindowManager.LayoutParams? = null
    private var externalBarSignature = ""
    private val activeExternalTouchHolds = LinkedHashSet<String>()
    private val externalKeyButtonStyles = HashMap<String, (Boolean) -> Unit>()
    /** Tombol PC bebas: tiap tombol punya jendela overlay sendiri yang bisa ditaruh di mana saja. */
    private val padViews = ArrayList<View>()
    private var padEditMode = false
    private var closePanelAction: (() -> Unit)? = null
    private var externalToggleText: TextView? = null
    private var touchCalibrationOverlay: View? = null
    private var pasKanOverlay: View? = null
    private var refreshExternalRowsAction: (() -> Unit)? = null
    private var refreshFloatingOptionsAction: (() -> Unit)? = null
    private var foregroundPackage = ""
    private var foregroundIsGame = false
    private var foregroundPollPending = false
    private var foregroundRefreshedAt = 0L
    private var menyalaMotionAnimator: ValueAnimator? = null
    private var menyalaGlowView: View? = null
    private var menyalaGlowOuterView: View? = null
    private var menyalaMotionParticles = emptyList<TextView>()
    private var menyalaCurrentStage = 0
    private var menyalaMotionStage = -1
    private val triggerLabelViews = HashMap<String, TextView>()
    private var open = false
    private var polling = false
    private var rightSide = true
    private var lastHandleDown = 0L
    private var mouseX = 0
    private var mouseY = 0
    private var lastMouseDispatch = 0L
    private var lastDetectedGamePackage = ""
    private val tv = HashMap<String, TextView>()
    private val on = HashSet<String>()
    private val cells = HashMap<String, IkonView>()
    private val segs = ArrayList<TextView>()

    // palet Game Turbo: grafit, abu baja, putih perak (tanpa ungu)
    private val LIGHT = 0xFFFFF4DE.toInt(); private val SILV = 0xFFFFD27A.toInt(); private val INK = 0xFF0B0906.toInt()
    private val CY = 0xFFE6A846.toInt(); private val GOLD = 0xFFFFE0A1.toInt(); private val DIM = 0xFF9B907E.toInt()
    private val ROG_RED = 0xFFBD7D2E.toInt()

    private val tick = object : Runnable {
        override fun run() {
            // Macro dan Macro Bantu tetap berada di sidebar; tidak ada dock overlay terpisah.
            if (open || monitorOpen) {
                val cap = getSystemService(BatteryManager::class.java)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val batteryText = if (cap in 0..100) "$cap%" else "--"
                tv["bat"]?.text = batteryText
                monitorTexts["bat"]?.text = batteryText
                tv["fpscap"]?.text = if (FramePacer.isEnabled(this@FloatingService))
                    Engine.prefs(this@FloatingService).getInt("auto_frame_cap", 0).toString() else "OFF"
                tv["mode"]?.text = Engine.modes[Engine.prefs(this@FloatingService).getInt("mode", 1).coerceIn(0, Engine.modes.lastIndex)].nama
                if (on.contains("mk") && !Macro.running) { on.remove("mk"); style("mk") }
            }
            if (open && menyalaCurrentSection && SystemClock.elapsedRealtime() - menyalaRefreshAt >= 60_000L) refreshMenyalaData()
            val externalArmed = externalControlsArmed()
            if (open || monitorOpen || FramePacer.isEnabled(this@FloatingService)) poll()
            else if (externalArmed) pollForegroundOnly()
            else FrameMonitor.stopCapture()
            h.postDelayed(this, 1000)
        }
    }

    private fun poll() {
        if (polling) return
        if (!Engine.ready()) {
            tv["fps"]?.text = "--"; tv["appfps"]?.text = "--"; tv["cpu"]?.text = "--"; tv["gpu"]?.text = "--"
            monitorTexts["game"]?.text = "--"; monitorTexts["app"]?.text = "--"
            monitorTexts["cpu"]?.text = "--"; monitorTexts["gpu"]?.text = "--"
            monitorTexts["package"]?.text = "Shizuku belum diberi izin • Touch Engine tetap bisa mendeteksi aplikasi"
            updateForegroundPackage(force = true)
            syncExternalControls()
            polling = false
            return
        }
        polling = true
        thread {
            var output = ""
            var appPackage = ""
            var appFps: Int? = null
            var isGame = false
            var cpu: Float? = null
            var gpu: Float? = null
            var therm: Float? = null
            var battery = -1
            var appLabel = "Aplikasi tidak terdeteksi"
            var error = ""
            try {
                output = Engine.sh(FrameMonitor.command(Engine.pkg(this@FloatingService)))
                if (output.startsWith("ERROR:") || output.isBlank()) {
                    error = output.ifBlank { "Shizuku tidak mengembalikan data monitor" }
                } else {
                    appPackage = Regex("APP_PKG:([A-Za-z0-9_.]+)").find(output)?.groupValues?.get(1).orEmpty()
                    appFps = Regex("APP_FPS:(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()
                    isGame = appPackage.isNotBlank() && Engine.isGamePackage(this@FloatingService, appPackage)
                    cpu = Regex("CPU:([\\d.]+)").find(output)?.groupValues?.get(1)?.toFloatOrNull()
                    gpu = Regex("GPU:([\\d.]+)").find(output)?.groupValues?.get(1)?.toFloatOrNull()
                    therm = Regex("THERM:([\\d.]+)").find(output)?.groupValues?.get(1)?.toFloatOrNull()
                    battery = getSystemService(BatteryManager::class.java)
                        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    appLabel = try {
                        if (appPackage.isBlank()) "Aplikasi tidak terdeteksi"
                        else packageManager.getApplicationLabel(packageManager.getApplicationInfo(appPackage, 0)).toString()
                    } catch (_: Throwable) { appPackage.ifBlank { "Aplikasi tidak terdeteksi" } }
                }
            } catch (t: Throwable) {
                error = t.message ?: t.javaClass.simpleName
            }
            h.post {
                try {
                    if (error.isNotBlank()) {
                        tv["fps"]?.text = "--"; tv["appfps"]?.text = "--"
                        tv["cpu"]?.text = "--"; tv["gpu"]?.text = "--"
                        monitorTexts["game"]?.text = "--"; monitorTexts["app"]?.text = "--"
                        monitorTexts["cpu"]?.text = "--"; monitorTexts["gpu"]?.text = "--"
                        monitorTexts["package"]?.text = "Monitor error: ${error.take(90)}"
                        updateForegroundPackage(force = true)
                        syncExternalControls()
                        return@post
                    }
                    val resolvedForeground = updateForegroundPackage(appPackage, force = true)
                    syncExternalControls()
                    val gameFps = if (isGame) appFps else null
                    if (isGame && appPackage.isNotBlank() && appPackage != lastDetectedGamePackage) {
                        lastDetectedGamePackage = appPackage
                        if (Engine.prefs(this@FloatingService).getBoolean("menyala_sound", true)) {
                            try {
                                if (toneGenerator == null) toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 52)
                                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 130)
                            } catch (_: Throwable) {}
                        }
                        tv["fps"]?.animate()?.cancel()
                        tv["fps"]?.scaleX = 0.9f; tv["fps"]?.scaleY = 0.9f
                        tv["fps"]?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(240)?.start()
                        monitorIcon?.animate()?.cancel()
                        monitorIcon?.scaleX = 0.65f; monitorIcon?.scaleY = 0.65f
                        monitorIcon?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(260)?.start()
                    } else if (!isGame) {
                        lastDetectedGamePackage = ""
                    }
                    val appValue = appFps?.let { "$it" } ?: "--"
                    val gameValue = gameFps?.let { "$it" } ?: "--"
                    val cpuValue = cpu?.let { "${it.roundToInt().coerceIn(0, 100)}%" } ?: "--"
                    val gpuValue = gpu?.let { "${it.roundToInt().coerceIn(0, 100)}%" } ?: "--"
                    val batteryValue = if (battery in 0..100) "$battery%" else "--"
                    val thermValue = therm?.let { "${"%.1f".format(it)}°" }
                    tv["appfps"]?.text = appValue; tv["fps"]?.text = gameValue
                    tv["cpu"]?.text = cpuValue; tv["gpu"]?.text = gpuValue
                    tv["bat"]?.text = batteryValue
                    tv["therm"]?.text = thermValue ?: "--"
                    monitorTexts["app"]?.text = appValue; monitorTexts["game"]?.text = gameValue
                    monitorTexts["cpu"]?.text = cpuValue; monitorTexts["gpu"]?.text = gpuValue
                    monitorTexts["bat"]?.text = batteryValue
                    monitorTexts["therm"]?.text = thermValue ?: "--"
                    monitorTexts["package"]?.text = if (appPackage.isBlank()) "Aplikasi tidak terdeteksi"
                        else "$appLabel • ${if (isGame) "GAME / GAME LAUNCHER" else "APLIKASI"} • $appPackage"
                    if (monitorIconPackage != appPackage) {
                        monitorIconPackage = appPackage
                        val drawable = if (isGame && appPackage.isNotBlank()) try {
                            packageManager.getApplicationIcon(appPackage)
                        } catch (_: Throwable) { null } else null
                        monitorIcon?.setImageDrawable(drawable)
                        monitorIcon?.visibility = if (drawable != null) View.VISIBLE else View.GONE
                    }
                    if (gameFps != null && FramePacer.isEnabled(this@FloatingService)) {
                        FramePacer.onSample(this@FloatingService, appPackage, gameFps)
                    }
                } finally {
                    polling = false
                }
            }
        }
    }

    private fun externalControlsArmed(): Boolean =
        Engine.prefs(this).getBoolean("external_controls_enabled", false) && readExternalControls().isNotEmpty()

    /**
     * Resolve the app underneath the overlay. A fresh Shizuku top-resumed snapshot wins;
     * UsageEvents and Accessibility are fallbacks. Never infer a target from the overlay UI.
     */
    private fun resolveForegroundPackage(shellCandidate: String = ""): String {
        val shell = shellCandidate.trim()
        if (shell.isNotBlank()) return shell
        if (hasMenyalaUsageAccess()) {
            try {
                val manager = getSystemService(UsageStatsManager::class.java)
                val now = System.currentTimeMillis()
                val events = manager?.queryEvents(now - 30L * 60L * 1000L, now)
                if (events != null) {
                    val event = UsageEvents.Event()
                    var latestTime = 0L
                    var latestPackage = ""
                    while (events.hasNextEvent()) {
                        events.getNextEvent(event)
                        if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                            event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                            if (event.timeStamp >= latestTime) {
                                latestTime = event.timeStamp
                                latestPackage = event.packageName?.toString().orEmpty()
                            }
                        }
                    }
                    if (latestTime > 0L && latestPackage.isNotBlank()) return latestPackage
                }
            } catch (_: Throwable) { }
        }
        val access = TouchControlAccessibilityService.activePackage.trim()
        if (access.isNotBlank()) return access
        // If Accessibility emitted no new window event, keep a very recent shell snapshot.
        // This matters when the sidebar is open: the overlay itself must not erase the game package.
        if (foregroundPackage.isNotBlank() &&
            SystemClock.elapsedRealtime() - foregroundRefreshedAt <= 3_000L) return foregroundPackage
        return ""
    }

    /** Update the cached foreground package at most once per second unless forced. */
    private fun updateForegroundPackage(shellCandidate: String = "", force: Boolean = false): String {
        val now = SystemClock.elapsedRealtime()
        if (shellCandidate.isBlank() && !force && now - foregroundRefreshedAt < 900L) return foregroundPackage
        val resolved = resolveForegroundPackage(shellCandidate)
        foregroundPackage = resolved
        foregroundIsGame = resolved.isNotBlank() && Engine.isGamePackage(this, resolved)
        foregroundRefreshedAt = now
        return resolved
    }

    private fun pollForegroundOnly() {
        if (foregroundPollPending) return
        if (!Engine.ready()) {
            updateForegroundPackage(force = true)
            syncExternalControls()
            return
        }
        foregroundPollPending = true
        FrameMonitor.stopCapture()
        thread {
            val output = try { Engine.sh(FrameMonitor.foregroundPackageCommand()) } catch (_: Throwable) { "" }
            val shellPkg = Regex("FOREGROUND_PKG:([A-Za-z0-9_.]+)").find(output)?.groupValues?.get(1).orEmpty()
            h.post {
                updateForegroundPackage(shellPkg, force = true)
                syncExternalControls()
                foregroundPollPending = false
            }
        }
    }

    private fun decodeFloatingKey(label: String, payload: String): FloatingKeyControl? {
        val parts = payload.split(",")
        return try {
            if (parts.size >= 7 && parts[0] in setOf("KEY", "TAP", "HOLD", "JOYSTICK", "SWIPE", "DRAG")) {
                FloatingKeyControl(
                    label,
                    parts[1].uppercase(),
                    parts[0],
                    parts[2].toInt(), parts[3].toInt(), parts[4].toInt(), parts[5].toInt(),
                    parts[6].toInt().coerceIn(80, 8_000), parts.getOrNull(7).orEmpty()
                )
            } else {
                // v1.5.10 and earlier stored only the keyboard key/chord.
                FloatingKeyControl(label, payload.uppercase(), "KEY")
            }
        } catch (_: Throwable) { null }
    }

    private fun validFloatingKey(control: FloatingKeyControl): Boolean {
        val validStart = control.x >= 0 && control.y >= 0 && (control.x > 0 || control.y > 0)
        val validEnd = control.x2 >= 0 && control.y2 >= 0 && (control.x2 > 0 || control.y2 > 0) &&
            (control.x != control.x2 || control.y != control.y2)
        return when (control.mode) {
            "KEY" -> validKeySpec(control.spec)
            "TAP", "HOLD" -> validStart
            // Directional W/A/S/D mappings only need the joystick center. A custom vector can
            // still use the two-point calibration for a non-WASD control.
            "JOYSTICK" -> validStart && (joystickVector(control.spec) != null || validEnd)
            "SWIPE", "DRAG" -> validStart && validEnd
            else -> false
        }
    }

    private fun readFloatingKeys(): MutableList<FloatingKeyControl> {
        val raw = Engine.prefs(this).getString("floating_key_controls", "") ?: ""
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size < 2) null else try {
                FloatingKeyControl(
                    parts[0].take(16), parts[1].uppercase(),
                    parts.getOrNull(2) ?: "KEY",
                    parts.getOrNull(3)?.toIntOrNull() ?: 0,
                    parts.getOrNull(4)?.toIntOrNull() ?: 0,
                    parts.getOrNull(5)?.toIntOrNull() ?: 0,
                    parts.getOrNull(6)?.toIntOrNull() ?: 0,
                    parts.getOrNull(7)?.toIntOrNull()?.coerceIn(80, 8_000) ?: 650,
                    parts.getOrNull(8).orEmpty()
                )
            } catch (_: Throwable) { null }
        }.filter { it.name.isNotBlank() && validFloatingKey(it) }.take(40).toMutableList()
    }

    private fun saveFloatingKeys(items: List<FloatingKeyControl>) {
        val encoded = items.take(40).joinToString("\n") {
            val safeName = it.name.replace("|", " ").replace("\n", " ").take(16)
            "$safeName|${it.spec}|${it.mode}|${it.x}|${it.y}|${it.x2}|${it.y2}|${it.duration}|${it.profilePackage}"
        }
        Engine.prefs(this).edit().putString("floating_key_controls", encoded).apply()
    }

    private fun readExternalControls(): MutableList<ExternalControl> {
        val raw = Engine.prefs(this).getString("external_controls", "") ?: ""
        return raw.lineSequence().mapNotNull { line ->
            val p = line.split("|", limit = 6)
            if (p.size < 4) null else ExternalControl(
                p[0], p[1].take(18), p[2], p[3], p.getOrNull(4)?.toBooleanStrictOrNull() ?: true,
                p.getOrNull(5).orEmpty()
            )
        }.filter { item ->
            item.label.isNotBlank() && item.scope in setOf("ALL", "GAME", "APPS", "PACKAGE") &&
                ((item.type == "M" && item.payload.toIntOrNull() in 1..3) ||
                 (item.type == "K" && decodeFloatingKey(item.label, item.payload)?.let { validFloatingKey(it) } == true) ||
                 (item.type == "B" && item.payload == "bantu") ||
                 (item.type == "R" && item.payload.toIntOrNull() in 1..3) ||
                 (item.type == "S" && item.payload == "stop"))
        }.take(30).toMutableList()
    }

    private fun saveExternalControls(items: List<ExternalControl>) {
        val raw = items.take(30).joinToString("\n") { item ->
            val label = item.label.replace("|", " ").replace("\n", " ").take(18)
            "${item.type}|$label|${item.payload}|${item.scope}|${item.visible}|${item.targetPackage}"
        }
        Engine.prefs(this).edit().putString("external_controls", raw).apply()
        externalBarSignature = ""
        syncExternalControls()
    }

    private fun targetScopeSpinner(prefKey: String): Spinner {
        val values = arrayOf("GAME TERDETEKSI", "GAME INI SAJA", "APP / UI HP", "SEMUA APLIKASI")
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@FloatingService, android.R.layout.simple_spinner_dropdown_item, values)
            layoutParams = LinearLayout.LayoutParams(-1, dp(38))
        }
        val saved = Engine.prefs(this).getString(prefKey, "PACKAGE") ?: "PACKAGE"
        spinner.setSelection(when (saved) { "PACKAGE" -> 1; "APPS" -> 2; "ALL" -> 3; else -> 0 }, false)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val scope = when (position) { 0 -> "GAME"; 1 -> "PACKAGE"; 2 -> "APPS"; else -> "ALL" }
                Engine.prefs(this@FloatingService).edit().putString(prefKey, scope).apply()
            }
        }
        return spinner
    }

    private fun selectedScope(spinner: Spinner): String = when (spinner.selectedItemPosition) {
        0 -> "GAME"; 1 -> "PACKAGE"; 2 -> "APPS"; else -> "ALL"
    }

    /** Adds a real launchable control to the external overlay from its own editor section. */
    private fun addExternalControlFromSection(control: ExternalControl, source: String) {
        val activePackage = updateForegroundPackage(force = true)
        val savedKeyProfile = if (control.type == "K")
            decodeFloatingKey(control.label, control.payload)?.profilePackage.orEmpty() else ""
        val effectiveScope = if (savedKeyProfile.isNotBlank()) "PACKAGE" else control.scope
        val exactTarget = savedKeyProfile.ifBlank {
            if (effectiveScope == "PACKAGE") activePackage else control.targetPackage
        }
        if (effectiveScope == "PACKAGE" && exactTarget.isBlank()) {
            Engine.say("Buka game target dulu • package aktif belum terdeteksi. Aktifkan Usage Access atau Touch Engine.")
            return
        }
        if (effectiveScope == "PACKAGE" && exactTarget == packageName) {
            Engine.say("Package Kosmik TurboX terdeteksi • buka game target dulu sebelum membuat profil GAME INI SAJA")
            return
        }
        val finalControl = control.copy(scope = effectiveScope, targetPackage = exactTarget)
        val current = readExternalControls()
        if (current.any { it.type == finalControl.type && it.label.equals(finalControl.label, true) && it.payload == finalControl.payload && it.scope == finalControl.scope && it.targetPackage == finalControl.targetPackage && it.visible }) {
            Engine.say("${finalControl.label} sudah ada di tombol luar • ubah target atau pakai tombol yang tersimpan")
            return
        }
        if (current.size >= 30) {
            Engine.say("Quick Controls penuh • hapus satu tombol dulu (maksimal 30)")
            return
        }
        current.add(finalControl)
        Engine.prefs(this).edit().putBoolean("external_controls_enabled", true).apply()
        saveExternalControls(current)
        externalToggleText?.text = "QUICK BAR: ON • KETUK UNTUK SEMBUNYIKAN"
        refreshExternalRowsAction?.invoke()
        refreshFloatingOptionsAction?.invoke()
        pollForegroundOnly()
        val targetLabel = if (finalControl.scope == "PACKAGE") "${finalControl.targetPackage}" else finalControl.scope
        if (finalControl.type == "K" && decodeFloatingKey(finalControl.label, finalControl.payload)?.mode != "KEY") {
            Engine.say("${finalControl.label} ditambahkan • target $targetLabel • pastikan Touch Engine aktif")
        } else {
            Engine.say("${finalControl.label} dari $source ditambahkan • target $targetLabel • tutup sidebar untuk pakai")
        }
    }

    private fun scopeAllows(scope: String): Boolean = when (scope) {
        "GAME" -> foregroundPackage.isNotBlank() && foregroundIsGame
        "APPS" -> foregroundPackage.isNotBlank() && !foregroundIsGame
        "PACKAGE" -> false // handled by exact package match in externalControlAllowed
        else -> true
    }

    private fun externalControlAllowed(item: ExternalControl, key: FloatingKeyControl? = null): Boolean {
        updateForegroundPackage()
        val exactPackage = item.targetPackage.ifBlank { key?.profilePackage.orEmpty() }
        if (exactPackage.isNotBlank()) return exactPackage == foregroundPackage
        return scopeAllows(item.scope)
    }

    private fun externalHoldId(item: ExternalControl): String =
        "quick_${item.label}_${item.payload.hashCode()}"

    private fun injX(): Int = if (mouseX > 0) mouseX else wm.currentWindowMetrics.bounds.width() / 2
    private fun injY(): Int = if (mouseY > 0) mouseY else wm.currentWindowMetrics.bounds.height() / 2

    private fun releaseExternalTouchHolds() {
        try { KeyInjector.releaseAll() } catch (_: Throwable) {}
        val service = TouchControlAccessibilityService.current
        activeExternalTouchHolds.toList().forEach { id -> service?.endHold(id) }
        activeExternalTouchHolds.clear()
        externalKeyButtonStyles.values.forEach { style -> try { style(false) } catch (_: Throwable) {} }
    }

    private fun padPosKey(item: ExternalControl) = "pad_pos_${item.targetPackage}_${item.label}"

    private fun externalVisible(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        externalBar?.visibility = v
        padViews.forEach { it.visibility = v }
    }

    private fun padLpFor(pos: Pair<Int, Int>?, w: Int, h: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_SPLIT_TOUCH,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = pos?.first ?: dp(12); y = pos?.second ?: dp(12) }

    /**
     * Posisi awal tombol layar bebas. Tombol TIDAK boleh menutupi titik tombol game: sentuhan yang
     * dikirim Touch Engine akan mengenai jendela tombol kita sendiri, bukan game. Jadi tiap tombol
     * dicarikan ruang kosong (W/A/S/D dibentuk silang), dan posisi yang sudah disimpan dipakai lagi.
     */
    private fun computePadPositions(items: List<ExternalControl>, sw: Int, sh: Int, w: Int, h: Int, out: MutableMap<String, Pair<Int, Int>>) {
        val prefs = Engine.prefs(this)
        val gap = dp(8)
        val avoid = ArrayList<android.graphics.Rect>()
        val keyItems = items.filter { it.type == "K" }
        keyItems.forEach { item ->
            decodeFloatingKey(item.label, item.payload)?.takeIf { it.mode != "KEY" }?.let { c ->
                val half = dp(30)
                avoid.add(android.graphics.Rect(c.x - half, c.y - half, c.x + half, c.y + half))
            }
        }
        val pending = ArrayList<ExternalControl>()
        keyItems.forEach { item ->
            val saved = prefs.getString(padPosKey(item), null)?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
            if (saved != null && saved.size == 2) {
                val px = saved[0].coerceIn(0, (sw - w).coerceAtLeast(0))
                val py = saved[1].coerceIn(0, (sh - h).coerceAtLeast(0))
                out[externalHoldId(item)] = px to py
                avoid.add(android.graphics.Rect(px, py, px + w, py + h))
            } else pending.add(item)
        }
        fun spot(rw: Int, rh: Int): Pair<Int, Int> {
            val cols = ((sw - rw - gap) / (rw + gap)).coerceAtLeast(0)
            val order = (0..cols).sortedBy { abs(it - cols / 2) }
            var y = sh - rh - dp(14)
            while (y >= dp(8)) {
                for (c in order) {
                    val x = gap + c * (rw + gap)
                    val r = android.graphics.Rect(x - gap, y - gap, x + rw + gap, y + rh + gap)
                    if (avoid.none { android.graphics.Rect.intersects(it, r) }) return x to y
                }
                y -= rh + gap
            }
            return dp(12) to dp(12)
        }
        val wasd = listOf("W", "A", "S", "D").map { n -> pending.firstOrNull { it.label.equals(n, true) } }
        if (wasd.all { it != null }) {
            val cw = w * 3 + gap * 2
            val ch = h * 2 + gap
            val (cx, cy) = spot(cw, ch)
            val cells = listOf((w + gap) to 0, 0 to (h + gap), (w + gap) to (h + gap), (2 * (w + gap)) to (h + gap))
            wasd.forEachIndexed { i, ctl -> out[externalHoldId(ctl!!)] = (cx + cells[i].first) to (cy + cells[i].second) }
            avoid.add(android.graphics.Rect(cx, cy, cx + cw, cy + ch))
            pending.removeAll { p -> wasd.any { it === p } }
        }
        pending.forEach { item ->
            val (x, y) = spot(w, h)
            out[externalHoldId(item)] = x to y
            avoid.add(android.graphics.Rect(x, y, x + w, y + h))
        }
    }

    private fun removeExternalControlBar() {
        releaseExternalTouchHolds()
        padViews.forEach { try { wm.removeView(it) } catch (_: Throwable) {} }
        padViews.clear()
        try { externalBar?.let { wm.removeView(it) } } catch (_: Throwable) {}
        externalBar = null
        externalBarLp = null
        externalBarSignature = ""
        externalKeyButtonStyles.clear()
    }

    private fun syncExternalControls() {
        if (!::wm.isInitialized) return
        updateForegroundPackage()
        if (!externalControlsArmed()) {
            removeExternalControlBar()
            return
        }
        val touchService = TouchControlAccessibilityService.current
        val staleHolds = activeExternalTouchHolds.filter { id -> touchService?.isHolding(id) != true }
        staleHolds.forEach { id ->
            activeExternalTouchHolds.remove(id)
            externalKeyButtonStyles[id]?.invoke(false)
        }
        val all = readExternalControls()
        val hideAllPcKeys = Engine.prefs(this).getBoolean("pc_keys_all_hidden", false)
        val visible = all.filter { item ->
            val key = if (item.type == "K") decodeFloatingKey(item.label, item.payload) else null
            item.visible && !(hideAllPcKeys && item.type == "K") &&
                externalControlAllowed(item, key)
        }
        val allowedHoldIds = visible.filter { item ->
            item.type == "K" && (decodeFloatingKey(item.label, item.payload)?.mode == "JOYSTICK" ||
                decodeFloatingKey(item.label, item.payload)?.mode == "HOLD")
        }.map { externalHoldId(it) }.toSet()
        (activeExternalTouchHolds - allowedHoldIds).toList().forEach { id ->
            TouchControlAccessibilityService.current?.endHold(id)
            activeExternalTouchHolds.remove(id)
        }
        if (open || visible.isEmpty()) {
            releaseExternalTouchHolds()
            externalVisible(false)
            return
        }
        val labelOnly = Engine.prefs(this).getBoolean("pc_keys_label_only", false)
        val signature = "labelOnly=$labelOnly;pad=${Engine.prefs(this).getBoolean("pad_free", true)}:${Engine.prefs(this).getInt("pad_size_dp", 54)}:${Engine.prefs(this).getInt("pad_alpha", 85)};" + visible.joinToString(";") { "${it.type}:${it.label}:${it.payload}:${it.scope}:${it.visible}:${it.targetPackage}" }
        if (externalBar != null && externalBarSignature == signature) {
            externalVisible(true)
            return
        }
        removeExternalControlBar()
        createExternalControlBar(visible, signature)
    }

    private fun createExternalControlBar(items: List<ExternalControl>, signature: String) {
        externalKeyButtonStyles.clear()
        val bounds = wm.currentWindowMetrics.bounds
        val padFree = Engine.prefs(this).getBoolean("pad_free", true)
        val padSize = Engine.prefs(this).getInt("pad_size_dp", 54).coerceIn(36, 80)
        val padAlpha = Engine.prefs(this).getInt("pad_alpha", 85).coerceIn(30, 100)
        val padW = dp(padSize)
        val padH = (padW * 0.88f).roundToInt()
        val padPositions = HashMap<String, Pair<Int, Int>>()
        val padLpByHold = HashMap<String, WindowManager.LayoutParams>()
        val padTargets = items.filter { it.type == "K" }.mapNotNull { decodeFloatingKey(it.label, it.payload) }.filter { it.mode != "KEY" }.map { c ->
            val half = dp(30)
            android.graphics.Rect(c.x - half, c.y - half, c.x + half, c.y + half)
        }
        if (padFree) computePadPositions(items, bounds.width(), bounds.height(), padW, padH, padPositions)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(5), dp(7), dp(6))
            background = LayerDrawable(arrayOf(grad(13, 0xAAFFFFFF.toInt(), 0x22FFFFFF), grad(12, 0xF20E0F12.toInt(), 0xF21D1E22.toInt()))).apply {
                setLayerInset(1, dp(1), dp(1), dp(1), dp(1))
            }
            elevation = dp(14).toFloat()
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val grip = txt(if (padFree) "⠿ PAPAN TOMBOL • DRAG" else "⠿ QUICK CONTROLS • DRAG", 7.2f, SILV, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(24), 1f)
            gravity = Gravity.CENTER_VERTICAL
        }
        val hide = txt("×", 15f, Color.WHITE, true).apply {
            setPadding(dp(7), 0, dp(3), 0)
            setOnClickListener {
                releaseExternalTouchHolds()
                Engine.prefs(this@FloatingService).edit().putBoolean("external_controls_enabled", false).apply()
                externalToggleText?.text = "QUICK BAR: OFF • KETUK UNTUK TAMPILKAN"
                removeExternalControlBar()
                Engine.say("Tombol luar disembunyikan • aktifkan lagi dari menu QUICK")
            }
        }
        val release = txt("⏹", 10f, SILV, true).apply {
            setPadding(dp(7), 0, dp(7), 0)
            tooltipText = "Lepas semua tombol joystick yang sedang aktif"
            setOnClickListener {
                releaseExternalTouchHolds()
                Engine.say("Semua tombol arah dilepas")
            }
        }
        val editBtn = txt(if (padEditMode) "SELESAI" else "ATUR", 7.6f, 0xFFFFD36B.toInt(), true).apply {
            setPadding(dp(7), 0, dp(7), 0)
            setOnClickListener {
                padEditMode = !padEditMode
                releaseExternalTouchHolds()
                text = if (padEditMode) "SELESAI" else "ATUR"
                Engine.say(if (padEditMode) "Mode ATUR: seret tombol ke posisi bebas • jangan tutupi titik tombol game • tekan SELESAI" else "Tata letak tombol disimpan")
            }
        }
        val resetBtn = txt("RAPIKAN", 7.6f, SILV, true).apply {
            setPadding(dp(7), 0, dp(7), 0)
            setOnClickListener {
                val ed = Engine.prefs(this@FloatingService).edit()
                items.filter { it.type == "K" }.forEach { ed.remove(padPosKey(it)) }
                ed.apply()
                padEditMode = false
                h.post { externalBarSignature = ""; syncExternalControls() }
                Engine.say("Tata letak tombol dirapikan • W A S D dibentuk silang, tombol lain di ruang kosong • tekan ATUR untuk geser lagi")
            }
        }
        header.addView(grip); if (padFree) { header.addView(resetBtn); header.addView(editBtn) }; header.addView(release); header.addView(hide); root.addView(header)
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        items.forEach { item ->
            val button: View = if (item.type == "K") {
                val keyControl = decodeFloatingKey(item.label, item.payload)
                val labelOnly = Engine.prefs(this@FloatingService).getBoolean("pc_keys_label_only", false)
                val holdId = externalHoldId(item)
                val padLp: WindowManager.LayoutParams? = if (padFree) padLpFor(padPositions[holdId], padW, padH) else null
                if (padLp != null) padLpByHold[holdId] = padLp
                val sameName = item.label.equals(keyControl?.spec, true)
                val baseText = if (labelOnly) item.label.uppercase().take(12)
                    else if (sameName) item.label.uppercase().take(9)
                    else "${item.label.uppercase().take(9)}\n${(keyControl?.spec ?: "TOUCH").uppercase().take(11)}"
                val keyButton = txt(baseText, if (sameName && !labelOnly) 11f else 7.8f, Color.WHITE, true)
                fun styleKeyButton(active: Boolean) {
                    // LABEL-ONLY must remain frameless even while a joystick key is active.
                    keyButton.text = when {
                        labelOnly && active -> "${item.label.uppercase().take(12)} ✓"
                        labelOnly -> item.label.uppercase().take(12)
                        active -> "${item.label.uppercase().take(9)}\nAKTIF ✓"
                        else -> baseText
                    }
                    keyButton.background = when {
                        labelOnly -> android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                        active -> grad(7, 0xFF42634D.toInt(), 0xFF243D30.toInt()).apply {
                            setStroke(dp(2), 0xFF9BE5AE.toInt())
                        }
                        padFree && padEditMode -> grad(7, 0xFF59616B.toInt(), 0xFF343B45.toInt(), 0xFF20252C.toInt()).apply {
                            setStroke(dp(2), 0xFFFFD36B.toInt())
                        }
                        else -> grad(7, 0xFF59616B.toInt(), 0xFF343B45.toInt(), 0xFF20252C.toInt()).apply {
                            setStroke(dp(2), 0xFFB5BDC7.toInt())
                        }
                    }
                    keyButton.elevation = if (labelOnly) 0f else dp(4).toFloat()
                    keyButton.setPadding(if (labelOnly) dp(3) else dp(7), if (labelOnly) dp(2) else dp(5),
                        if (labelOnly) dp(3) else dp(7), if (labelOnly) dp(2) else dp(5))
                    keyButton.alpha = if (active || (padFree && padEditMode)) 1f else if (padFree) padAlpha / 100f else 0.92f
                }
                externalKeyButtonStyles[holdId] = { active -> styleKeyButton(active) }
                keyButton.apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(7), dp(5), dp(7), dp(5))
                    setLineSpacing(-dp(1).toFloat(), 1f)
                    layoutParams = LinearLayout.LayoutParams(
                        if (labelOnly) LinearLayout.LayoutParams.WRAP_CONTENT else dp(58),
                        if (labelOnly) dp(34) else dp(48)
                    ).apply { rightMargin = dp(5) }
                    styleKeyButton(TouchControlAccessibilityService.current?.isHolding(holdId) == true)
                    contentDescription = "PC control ${item.label}. ${keyControl?.mode ?: "KEY"}. TOUCH HOLD dan JOYSTICK: ketuk sekali untuk tahan, ketuk lagi untuk melepas."
                    tooltipText = "${item.label} • ${keyControl?.mode ?: "KEY"}"
                    var downAt = 0L
                    var acceptedDown = false
                    var heldByFinger = false
                    var injectHeld = false
                    var padDX = 0f; var padDY = 0f; var padSX = 0; var padSY = 0
                    fun startTouchHold(control: FloatingKeyControl): Boolean {
                        val service = TouchControlAccessibilityService.current ?: return false
                        activeExternalTouchHolds.add(holdId)
                        val vec = if (control.mode == "JOYSTICK") joystickVector(control.spec) else null
                        val ok = when {
                            vec != null -> service.beginJoystick(holdId, control.x, control.y, vec.first, vec.second, joystickRadius(control))
                            control.mode == "JOYSTICK" -> {
                                val target = joystickTarget(control)
                                service.beginHold(holdId, control.x, control.y, target.first, target.second)
                            }
                            else -> service.beginHold(holdId, control.x, control.y, control.x, control.y)
                        }
                        if (ok) styleKeyButton(true) else { activeExternalTouchHolds.remove(holdId); styleKeyButton(false) }
                        return ok
                    }
                    fun stopTouchHold() {
                        activeExternalTouchHolds.remove(holdId)
                        TouchControlAccessibilityService.current?.endHold(holdId)
                        styleKeyButton(false)
                    }
                    setOnTouchListener { v, event ->
                        if (padLp != null && padEditMode) {
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> { padDX = event.rawX; padDY = event.rawY; padSX = padLp.x; padSY = padLp.y }
                                MotionEvent.ACTION_MOVE -> {
                                    val b2 = wm.currentWindowMetrics.bounds
                                    padLp.x = (padSX + event.rawX - padDX).roundToInt().coerceIn(0, (b2.width() - padLp.width).coerceAtLeast(0))
                                    padLp.y = (padSY + event.rawY - padDY).roundToInt().coerceIn(0, (b2.height() - padLp.height).coerceAtLeast(0))
                                    try { wm.updateViewLayout(v, padLp) } catch (_: Throwable) {}
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    val r = android.graphics.Rect(padLp.x, padLp.y, padLp.x + padLp.width, padLp.y + padLp.height)
                                    if (padTargets.any { android.graphics.Rect.intersects(it, r) }) {
                                        padLp.x = padSX; padLp.y = padSY
                                        try { wm.updateViewLayout(v, padLp) } catch (_: Throwable) {}
                                        Engine.say("${item.label}: menutupi titik tombol game • dikembalikan, taruh di area kosong")
                                    } else {
                                        Engine.prefs(this@FloatingService).edit().putString(padPosKey(item), "${padLp.x},${padLp.y}").apply()
                                    }
                                }
                            }
                            return@setOnTouchListener true
                        }
                        val control = keyControl
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                downAt = SystemClock.uptimeMillis()
                                acceptedDown = control != null && externalControlAllowed(item, control)
                                if (!acceptedDown) Engine.say("${item.label} tidak aktif untuk target ${item.scope}")
                                else if (control!!.mode != "KEY" && TouchControlAccessibilityService.current == null) {
                                    acceptedDown = false
                                    Engine.say("Touch Engine belum aktif • buka PC KEYS lalu aktifkan izin Aksesibilitas")
                                }
                                v.isPressed = true
                                // KEYBOARD PC asli: ditekan = key turun, dilepas = key naik (Shizuku).
                                // Jika InputManager menolak, tampilkan status gagal; jangan berpura-pura memakai keyevent biasa.
                                if (acceptedDown && control != null && control.mode == "KEY" &&
                                    Engine.prefs(this@FloatingService).getBoolean("key_real_inject", true)) {
                                    injectHeld = KeyInjector.press(control.spec, true, injX(), injY())
                                    if (injectHeld) { styleKeyButton(true); clickTone(control.spec) }
                                }
                                // Gaya TAHAN: seperti keyboard PC, ditekan = jalan, dilepas = berhenti.
                                val fingerStyle = Engine.prefs(this@FloatingService).getInt("key_hold_style", 0) == 1
                                if (acceptedDown && fingerStyle && control != null &&
                                    (control.mode == "JOYSTICK" || control.mode == "HOLD") &&
                                    TouchControlAccessibilityService.current?.isHolding(holdId) != true) {
                                    heldByFinger = startTouchHold(control)
                                    if (!heldByFinger) Engine.say("Touch Engine menolak input • coba kalibrasi ulang")
                                }
                                true
                            }
                            MotionEvent.ACTION_UP -> {
                                if (injectHeld) {
                                    injectHeld = false
                                    acceptedDown = false
                                    v.isPressed = false
                                    v.performClick()
                                    KeyInjector.press(control?.spec.orEmpty(), false, injX(), injY())
                                    styleKeyButton(false)
                                    return@setOnTouchListener true
                                }
                                if (heldByFinger) {
                                    heldByFinger = false
                                    acceptedDown = false
                                    v.isPressed = false
                                    v.performClick()
                                    stopTouchHold()
                                    return@setOnTouchListener true
                                }
                                val shouldRun = acceptedDown && control != null
                                val pressDuration = SystemClock.uptimeMillis() - downAt
                                acceptedDown = false
                                v.isPressed = false
                                v.performClick()
                                // Run injected input on the next main-loop turn, after ACTION_UP has finished.
                                h.post {
                                    if (!shouldRun || control == null || !externalControlAllowed(item, control)) return@post
                                    when (control.mode) {
                                        "JOYSTICK", "HOLD" -> {
                                            val service = TouchControlAccessibilityService.current
                                            if (service == null) {
                                                Engine.say("Touch Engine belum tersambung • buka PC KEYS dan aktifkan Accessibility")
                                            } else if (service.isHolding(holdId)) {
                                                activeExternalTouchHolds.remove(holdId)
                                                service.endHold(holdId)
                                                styleKeyButton(false)
                                                Engine.say("${item.label} dilepas")
                                            } else {
                                                if (startTouchHold(control)) Engine.say("${item.label} ditahan • ketuk lagi untuk lepas")
                                                else Engine.say("Touch Engine menolak input • coba kalibrasi ulang")
                                            }
                                        }
                                        else -> {
                                            // A legacy JALAN=W profile is a keyboard event, not a Bedrock joystick.
                                            // Route the user to the calibration editor instead of pretending it moved.
                                            if (control.mode == "KEY" && control.spec.equals("W", true) && item.label.contains("JALAN", true)) {
                                                Engine.say("JALAN masih KEYBOARD W • Minecraft Bedrock perlu TOUCH JOYSTICK. Pilih TOUCH pada baris JALAN, kalibrasi ulang, SIMPAN, lalu tambah ＋ LUAR lagi.")
                                                openPanelAction?.invoke()
                                                h.postDelayed({ scrollSectionAction?.invoke("keys") }, 280)
                                            } else {
                                                dispatchFloatingKey(control, hold = pressDuration >= 520)
                                                clickTone(control.spec)
                                            }
                                        }
                                    }
                                }
                                true
                            }
                            MotionEvent.ACTION_CANCEL -> {
                                acceptedDown = false
                                v.isPressed = false
                                if (injectHeld) {
                                    injectHeld = false
                                    KeyInjector.press(control?.spec.orEmpty(), false, injX(), injY())
                                    styleKeyButton(false)
                                }
                                if (heldByFinger) { heldByFinger = false; stopTouchHold() }
                                else if ((control?.mode == "JOYSTICK" || control?.mode == "HOLD") && TouchControlAccessibilityService.current?.isHolding(holdId) == true) {
                                    TouchControlAccessibilityService.current?.endHold(holdId)
                                    activeExternalTouchHolds.remove(holdId)
                                    styleKeyButton(false)
                                }
                                true
                            }
                            else -> true
                        }
                    }
                }
                keyButton
            } else {
                val label = when (item.type) { "M" -> "▶ ${item.label}"; "R" -> "▶ ${item.label}"; "B" -> "✎ ${item.label}"; "S" -> "■ ${item.label}"; else -> item.label }
                txt(label, 8.5f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(11), dp(8), dp(11), dp(8))
                    layoutParams = LinearLayout.LayoutParams(-2, dp(36)).apply { rightMargin = dp(5) }
                    background = grad(9, 0x554A535F, 0x33252A31).apply { setStroke(dp(1), 0x88FFFFFF.toInt()) }
                    setOnClickListener {
                        if (!externalControlAllowed(item)) {
                            Engine.say("Tombol ${item.label} tidak aktif untuk aplikasi/package ini")
                        } else when (item.type) {
                            "B" -> {
                                openPanelAction?.invoke()
                                h.postDelayed({ scrollSectionAction?.invoke("bantu") }, 260)
                            }
                            "S" -> {
                                Macro.stop()
                                releaseExternalTouchHolds()
                                Engine.say("Makro dihentikan • semua arah dilepas ■")
                            }
                            "M", "R" -> {
                                val slotNo = (item.payload.toIntOrNull() ?: 1).coerceIn(1, 3)
                                if (!Macro.hasSteps(this@FloatingService, slotNo)) {
                                    showMacroComposer(slotNo)
                                    Engine.say(if (item.type == "R") "Racikan Bantu S$slotNo masih kosong • editor dibuka" else "Macro S$slotNo masih kosong • builder dibuka")
                                } else {
                                    // BANTU is the composer for the same persisted slot; it uses the
                                    // exact same Macro runner as the normal S1-S3 external controls.
                                    Macro.runSlot(this@FloatingService, slotNo)
                                    if (item.type == "R") Engine.say("Macro Bantu S$slotNo dipanggil dari Quick Controls")
                                }
                            }
                        }
                    }
                    setOnLongClickListener {
                        openPanelAction?.invoke()
                        h.postDelayed({ scrollSectionAction?.invoke(when (item.type) { "M", "R", "S" -> "macro"; "B" -> "bantu"; else -> "keys" }) }, 250)
                        true
                    }
                }
            }
            val freeLp = if (item.type == "K") padLpByHold[externalHoldId(item)] else null
            if (freeLp != null) {
                try { wm.addView(button, freeLp); padViews.add(button) } catch (_: Throwable) {}
            } else buttons.addView(button)
        }
        if (!padFree || buttons.childCount > 0) { scroller.addView(buttons); root.addView(scroller) }
        val lp = lp(
            Engine.prefs(this).getInt("external_bar_x", dp(12)).coerceIn(0, (bounds.width() - dp(170)).coerceAtLeast(0)),
            Engine.prefs(this).getInt("external_bar_y", (bounds.height() - dp(100)).coerceAtLeast(dp(8))).coerceIn(0, (bounds.height() - dp(70)).coerceAtLeast(0))
        ).apply { width = WindowManager.LayoutParams.WRAP_CONTENT; height = WindowManager.LayoutParams.WRAP_CONTENT }
        var downX = 0f; var downY = 0f; var startX = lp.x; var startY = lp.y; var moved = false
        grip.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; startX = lp.x; startY = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX; val dy = event.rawY - downY
                    if (abs(dx) > dp(3) || abs(dy) > dp(3)) moved = true
                    if (moved) {
                        lp.x = (startX + dx).roundToInt().coerceIn(0, (wm.currentWindowMetrics.bounds.width() - dp(160)).coerceAtLeast(0))
                        lp.y = (startY + dy).roundToInt().coerceIn(0, (wm.currentWindowMetrics.bounds.height() - dp(65)).coerceAtLeast(0))
                        try { wm.updateViewLayout(root, lp) } catch (_: Throwable) {}
                    }; true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) Engine.prefs(this).edit().putInt("external_bar_x", lp.x).putInt("external_bar_y", lp.y).apply()
                    true
                }
                else -> true
            }
        }
        try {
            wm.addView(root, lp)
            externalBar = root; externalBarLp = lp; externalBarSignature = signature
        } catch (_: Throwable) {
            externalBar = null; externalBarLp = null; externalBarSignature = ""
        }
    }

    override fun onBind(i: Intent?): IBinder? = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun panelInputFocus(enabled: Boolean) {
        val root = panel ?: return
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        params.flags = if (enabled) {
            (params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()) or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        try { wm.updateViewLayout(root, params) } catch (_: Throwable) {}
    }

    private fun finishPanelEditing(view: View) {
        try {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Throwable) {}
        view.clearFocus()
        panelInputFocus(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (accountAccessDenied) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_REBUILD -> {
                if (bubble != null) rebuildUi() else buildUi()
            }
            ACTION_OPEN_PANEL -> {
                if (bubble == null) buildUi()
                h.post { openPanelAction?.invoke() }
            }
        }
        return START_STICKY
    }

    private fun rebuildUi() {
        val keepMonitor = Engine.prefs(this).getBoolean("monitor_enabled", false)
        try { monitorCard?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { rightPanel?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { landscapeFrame?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { topStrip?.destroy() } catch (_: Throwable) {}
        topStrip = null
        rightPanel = null; rightPanelLp = null; landscapeFrame = null
        monitorCard = null; monitorLp = null; monitorTexts.clear(); monitorIcon = null; monitorIconPackage = ""; monitorOpen = false
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { cursorOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        pointer = null; pointerLp = null; cursorOverlay = null; cursorLp = null
        macroEditorCard = null; macroScrollView = null; macroEditorStatus = null
        openPanelAction = null; closePanelAction = null; scrollMacroAction = null; scrollSectionAction = null; refreshMacroStepsAction = null
        externalToggleText = null
        refreshExternalRowsAction = null; refreshFloatingOptionsAction = null
        removePasKan()
        removeExternalControlBar()
        menyalaMotionAnimator?.cancel(); menyalaMotionAnimator = null
        try { bubble?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { panel?.let { wm.removeView(it) } } catch (_: Throwable) {}
        bubble = null; panel = null; open = false
        tv.clear(); cells.clear(); cellMirrors.clear(); segs.clear(); on.clear(); triggerLabelViews.clear(); macroSlotViews.clear()
        buildUi()
        if (keepMonitor) showMonitor(true)
    }

    private fun ensurePointer() {
        if (pointer != null) return
        val bounds = wm.currentWindowMetrics.bounds
        if (mouseX == 0 && mouseY == 0) { mouseX = bounds.width() / 2; mouseY = bounds.height() / 2 }
        val v = MouseGlyphView(this).apply {
            contentDescription = "Virtual mouse • seret untuk pindah, ketuk untuk klik, tahan untuk hold"
            elevation = dp(8).toFloat()
        }
        val p = lp(mouseX - dp(22), mouseY - dp(22)).apply {
            width = dp(44); height = dp(44)
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        var downRawX = 0f; var downRawY = 0f
        var startX = 0; var startY = 0; var originX = 0; var originY = 0
        var moved = false; var longPress = false; var downAt = 0L
        val holdCheck = Runnable {
            if (!moved && SystemClock.uptimeMillis() - downAt >= 520) longPress = true
        }
        v.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX; downRawY = event.rawY
                    startX = mouseX; startY = mouseY
                    originX = p.x; originY = p.y
                    moved = false; longPress = false; downAt = SystemClock.uptimeMillis()
                    h.postDelayed(holdCheck, 520)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX; val dy = event.rawY - downRawY
                    if (!moved && (abs(dx) > dp(7) || abs(dy) > dp(7))) {
                        moved = true; h.removeCallbacks(holdCheck)
                    }
                    if (moved) {
                        val currentBounds = wm.currentWindowMetrics.bounds
                        p.x = (originX + dx.roundToInt()).coerceIn(0, currentBounds.width() - dp(44))
                        p.y = (originY + dy.roundToInt()).coerceIn(0, currentBounds.height() - dp(44))
                        mouseX = p.x + dp(22); mouseY = p.y + dp(22)
                        try { wm.updateViewLayout(v, p) } catch (_: Throwable) {}
                        syncCursorPosition()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    h.removeCallbacks(holdCheck)
                    if (event.action == MotionEvent.ACTION_UP) {
                        when {
                            moved -> injectMouse("input mouse swipe $startX $startY $mouseX $mouseY 320")
                            longPress || SystemClock.uptimeMillis() - downAt >= 520 -> injectMouse("input mouse swipe $mouseX $mouseY $mouseX $mouseY 650")
                            else -> injectMouse(mousePrimaryCommand())
                        }
                    }
                    true
                }
                else -> true
            }
        }
        try { wm.addView(v, p); pointer = v; pointerLp = p } catch (_: Throwable) { pointer = null; pointerLp = null }
    }

    private fun ensureCursor() {
        if (cursorOverlay != null) return
        val bounds = wm.currentWindowMetrics.bounds
        if (mouseX == 0 && mouseY == 0) { mouseX = bounds.width() / 2; mouseY = bounds.height() / 2 }
        val v = CursorGlyphView(this).apply {
            contentDescription = "Cursor Kosmik • mengikuti gerakan Virtual Mouse"
            elevation = dp(14).toFloat()
        }
        val size = dp(30)
        val p = lp((mouseX + dp(5)).coerceIn(0, bounds.width() - size),
            (mouseY + dp(5)).coerceIn(0, bounds.height() - size)).apply {
            width = size; height = size
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        try { wm.addView(v, p); cursorOverlay = v; cursorLp = p } catch (_: Throwable) {
            cursorOverlay = null; cursorLp = null
        }
    }

    private fun syncCursorPosition() {
        if (!on.contains("cursor")) return
        ensureCursor()
        val b = wm.currentWindowMetrics.bounds
        val size = dp(30)
        cursorLp?.let { p ->
            p.x = (mouseX + dp(5)).coerceIn(0, b.width() - size)
            p.y = (mouseY + dp(5)).coerceIn(0, b.height() - size)
            try { cursorOverlay?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
    }

    private fun removeCursor() {
        try { cursorOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        cursorOverlay = null; cursorLp = null
    }

    private fun movePointer(dx: Float, dy: Float) {
        val b = wm.currentWindowMetrics.bounds
        mouseX = (mouseX + dx.roundToInt()).coerceIn(dp(22), b.width() - dp(22))
        mouseY = (mouseY + dy.roundToInt()).coerceIn(dp(22), b.height() - dp(22))
        if (on.contains("vmouse")) {
            ensurePointer()
            pointerLp?.let { p ->
                p.x = mouseX - dp(22); p.y = mouseY - dp(22)
                try { pointer?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
            }
        }
        syncCursorPosition()
    }

    private var touchFollower: TouchFollower? = null
    private var followTx = 0
    private var followTy = 0
    private var followTicking = false
    private val followTick = object : Runnable {
        override fun run() {
            val dx = followTx - mouseX; val dy = followTy - mouseY
            if (abs(dx) <= 1 && abs(dy) <= 1) {
                mouseX = followTx; mouseY = followTy; syncCursorPosition(); followTicking = false; return
            }
            val stepX = (dx * 0.6f).roundToInt().let { if (it == 0) (if (dx > 0) 1 else -1) else it }
            val stepY = (dy * 0.6f).roundToInt().let { if (it == 0) (if (dy > 0) 1 else -1) else it }
            mouseX += stepX; mouseY += stepY
            syncCursorPosition()
            h.postDelayed(this, 16)
        }
    }

    private fun onFollowPoint(nx: Float, ny: Float) {
        val b = wm.currentWindowMetrics.bounds
        val w = b.width().toFloat(); val hh = b.height().toFloat()
        val rot = try { displayManager.getDisplay(Display.DEFAULT_DISPLAY).rotation } catch (_: Throwable) { Surface.ROTATION_0 }
        val (sx, sy) = when (rot) {
            Surface.ROTATION_90 -> (ny * w) to ((1f - nx) * hh)
            Surface.ROTATION_180 -> ((1f - nx) * w) to ((1f - ny) * hh)
            Surface.ROTATION_270 -> ((1f - ny) * w) to (nx * hh)
            else -> (nx * w) to (ny * hh)
        }
        followTx = sx.roundToInt().coerceIn(0, b.width() - 1)
        followTy = sy.roundToInt().coerceIn(0, b.height() - 1)
        if (!followTicking) { followTicking = true; h.post(followTick) }
    }

    private fun startTouchFollow() {
        if (touchFollower != null) return
        if (!Engine.ready()) { Engine.say("Shizuku belum aktif • Cursor ikut jari butuh Shizuku"); return }
        val f = TouchFollower { nx, ny -> h.post { onFollowPoint(nx, ny) } }
        touchFollower = f
        f.start { msg -> h.post { Engine.say(msg); if (touchFollower === f) touchFollower = null } }
    }

    private fun stopTouchFollow() {
        touchFollower?.stop(); touchFollower = null
        h.removeCallbacks(followTick); followTicking = false
    }

    private fun refreshTouchFollow() {
        if (on.contains("cursor") && Engine.prefs(this).getBoolean("cursor_follow_touch", false)) startTouchFollow()
        else stopTouchFollow()
    }

    private fun removePointer() {
        h.removeCallbacks(pointerRestore)
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        pointer = null; pointerLp = null
    }

    private fun mousePrimaryCommand(): String {
        return when (Engine.prefs(this).getInt("mouse_primary_action", 0).coerceIn(0, 2)) {
            1 -> "input mouse tap $mouseX $mouseY; sleep 0.06; input mouse tap $mouseX $mouseY"
            2 -> "input mouse swipe $mouseX $mouseY $mouseX $mouseY 650"
            else -> "input mouse tap $mouseX $mouseY"
        }
    }

    private fun injectMouse(command: String) {
        if (!on.contains("vmouse")) { Engine.say("Aktifkan Virtual Mouse dulu"); return }
        if (!Engine.ready()) { Engine.say("Aktifkan Shizuku untuk Virtual Mouse"); return }
        pointerLp?.let { p ->
            p.flags = p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            try { pointer?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
        h.removeCallbacks(pointerRestore)
        thread {
            Engine.sh(command)
            h.postDelayed(pointerRestore, 180)
        }
    }

    private fun keyCode(token: String): Int? = KeyMap.code(token)

    private fun validKeySpec(spec: String): Boolean {
        if (spec.uppercase() == "WASD") return true
        val tokens = spec.uppercase().split("+").map { it.trim() }
        if (tokens.isEmpty() || tokens.size > 4 || tokens.any { it.isBlank() }) return false
        if (tokens.size > 1 && tokens.any { it in setOf("LEFT_CLICK", "RIGHT_CLICK", "SCROLL_UP", "SCROLL_DOWN") }) return false
        return tokens.all { it in setOf("LEFT_CLICK", "RIGHT_CLICK", "SCROLL_UP", "SCROLL_DOWN") || keyCode(it) != null }
    }

    /** W/A/S/D are directions on a virtual joystick, not four manually-entered end points. */
    private fun joystickVector(spec: String): Pair<Float, Float>? {
        val tokens = spec.uppercase().split("+").map { it.trim() }
        if (tokens.isEmpty() || tokens.size > 2 || tokens.any { it !in setOf("W", "A", "S", "D") }) return null
        val dx = (if ("D" in tokens) 1f else 0f) - (if ("A" in tokens) 1f else 0f)
        val dy = (if ("S" in tokens) 1f else 0f) - (if ("W" in tokens) 1f else 0f)
        val magnitude = kotlin.math.sqrt(dx * dx + dy * dy)
        if (magnitude <= 0f) return null
        return (dx / magnitude) to (dy / magnitude)
    }

    private fun joystickRadius(control: FloatingKeyControl): Int = control.duration.takeIf { it in 80..180 } ?: 88

    /** Derive a distinct endpoint for each W/A/S/D direction from one calibrated joystick center. */
    private fun joystickTarget(control: FloatingKeyControl): Pair<Int, Int> {
        val vector = joystickVector(control.spec) ?: return control.x2 to control.y2
        // Old builds stored 650 ms in this field. Treat that legacy value as the safe default radius.
        val radius = control.duration.takeIf { it in 80..180 } ?: 88
        val bounds = if (::wm.isInitialized) wm.currentWindowMetrics.bounds else android.graphics.Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        val tx = (control.x + vector.first * radius).roundToInt().coerceIn(0, (bounds.width() - 1).coerceAtLeast(0))
        val ty = (control.y + vector.second * radius).roundToInt().coerceIn(0, (bounds.height() - 1).coerceAtLeast(0))
        return tx to ty
    }

    private fun clickTone(spec: String) {
        if (!Engine.prefs(this).getBoolean("key_sounds_enabled", true)) return
        try {
            if (toneGenerator == null) toneGenerator = ToneGenerator(AudioManager.STREAM_SYSTEM, 24)
            val tone = when {
                spec.contains("+") -> ToneGenerator.TONE_PROP_ACK
                spec.contains("CLICK") -> ToneGenerator.TONE_PROP_PROMPT
                spec in setOf("SPACE", "ENTER") -> ToneGenerator.TONE_PROP_BEEP
                spec in setOf("UP", "DOWN", "LEFT", "RIGHT", "W", "A", "S", "D") -> ToneGenerator.TONE_PROP_ACK
                else -> ToneGenerator.TONE_PROP_NACK
            }
            toneGenerator?.startTone(tone, 42)
        } catch (_: Throwable) {}
    }

    private fun dispatchFloatingKey(control: FloatingKeyControl, hold: Boolean = false) {
        when (control.mode) {
            "TAP" -> {
                val service = TouchControlAccessibilityService.current
                if (service == null) Engine.say("Aktifkan TOUCH ENGINE di menu PC KEYS untuk kontrol sentuh")
                else thread {
                    val ok = service.tapBlocking(control.x, control.y)
                    if (!ok) Engine.say("Touch Engine gagal mengirim TAP • cek izin, titik, dan game target")
                }
            }
            "SWIPE", "DRAG" -> {
                val service = TouchControlAccessibilityService.current
                if (service == null) Engine.say("Aktifkan TOUCH ENGINE di menu PC KEYS untuk kontrol sentuh")
                else thread {
                    val ok = if (control.mode == "DRAG") {
                        service.dragBlocking(control.x, control.y, control.x2, control.y2, control.duration)
                    } else {
                        service.swipeBlocking(control.x, control.y, control.x2, control.y2, control.duration)
                    }
                    if (!ok) Engine.say("Touch Engine gagal mengirim ${control.mode} • cek izin, titik, dan game target")
                }
            }
            "HOLD", "JOYSTICK" -> {
                val service = TouchControlAccessibilityService.current
                if (service == null) Engine.say("Aktifkan TOUCH ENGINE di menu PC KEYS untuk kontrol sentuh")
                else {
                    val id = "pc_test_${SystemClock.uptimeMillis()}"
                    val vec = if (control.mode == "JOYSTICK") joystickVector(control.spec) else null
                    val accepted = if (vec != null) {
                        service.beginJoystick(id, control.x, control.y, vec.first, vec.second, joystickRadius(control))
                    } else {
                        val target = if (control.mode == "JOYSTICK") joystickTarget(control) else control.x to control.y
                        service.beginHold(id, control.x, control.y, target.first, target.second)
                    }
                    if (accepted) {
                        val releaseAfter = if (control.mode == "JOYSTICK") 700L else control.duration.toLong()
                        h.postDelayed({ TouchControlAccessibilityService.current?.endHold(id) }, releaseAfter)
                    } else Engine.say("Touch Engine menolak HOLD • batas pointer atau gesture sedang sibuk")
                }
            }
            "KEY" -> {
                // A real PC-style key event needs Shizuku's InputManager injection. Do not claim
                // success via `input keyevent`, which cannot maintain a key-down state for a hold.
                if (!KeyInjector.available()) {
                    Engine.say("Keyboard event gagal • aktifkan Shizuku dan izinkan Kosmik TurboX")
                    return
                }
                thread {
                    val downOk = KeyInjector.press(control.spec, true, mouseX, mouseY)
                    if (downOk) {
                        try { Thread.sleep(if (hold) 420L else 65L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                        val upOk = KeyInjector.press(control.spec, false, mouseX, mouseY)
                        if (!upOk) Engine.say("Key-up ${control.spec} gagal • tekan RELEASE ALL pada panel PC Keys")
                    } else Engine.say("Gagal mengirim key ${control.spec} • perangkat menolak InputManager injection")
                }
            }
        }
    }

    private fun repositionFloatingControls() {
        if (!::wm.isInitialized) return
        val b = wm.currentWindowMetrics.bounds
        val pointerSize = dp(44)
        pointerLp?.let { p ->
            p.x = p.x.coerceIn(0, (b.width() - pointerSize).coerceAtLeast(0))
            p.y = p.y.coerceIn(0, (b.height() - pointerSize).coerceAtLeast(0))
            mouseX = p.x + dp(22); mouseY = p.y + dp(22)
            try { pointer?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
        syncCursorPosition()
        externalBarLp?.let { p ->
            p.x = p.x.coerceIn(0, (b.width() - dp(160)).coerceAtLeast(0))
            p.y = p.y.coerceIn(0, (b.height() - dp(65)).coerceAtLeast(0))
            try { externalBar?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
    }

    private fun removePasKan() {
        try { pasKanOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        pasKanOverlay = null
    }

    /**
     * PAS-KAN: seret tombol PC (WASD, SPACE, klik kiri/kanan, SHIFT, E, R, dst) ke atas tombol / analog
     * di game. Titik tempat tombol dilepas = titik sentuh yang dikirim Touch Engine. Setelah SIMPAN,
     * keyboard fisik langsung jalan dan tombol layar muncul di QUICK BAR untuk game itu.
     */
    private fun startPasKan() {
        val pkg = updateForegroundPackage(force = true)
        if (pkg.isBlank() || pkg == packageName) {
            Engine.say("Buka game target dulu lalu tekan PAS-KAN • package game belum terdeteksi")
            return
        }
        removePasKan()
        try { touchCalibrationOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        touchCalibrationOverlay = null
        if (open) closePanelAction?.invoke()

        val b = wm.currentWindowMetrics.bounds
        val sw = b.width().toFloat()
        val sh = b.height().toFloat()
        // Auto-detect the installed game and build a matching recommended control tray.
        // Exact HUD coordinates are never guessed: the player aligns each suggested key to the
        // visible in-game control once, then the package-scoped profile is saved and auto-applied.
        var preset = GameKeyPresets.detect(this, pkg)
        val modePrefKey = "paskan_kbd_$pkg"
        val hadGameMode = Engine.prefs(this).contains(modePrefKey)
        var kbdMode = if (hadGameMode) Engine.prefs(this).getBoolean(modePrefKey, preset.keyboardPreferred)
            else preset.keyboardPreferred
        Engine.prefs(this).edit().putString("pc_key_preset_$pkg", preset.id).apply()
        val defs = preset.controls
        var trayX = dp(64).toFloat()
        var trayY = sh - dp(62)
        val items = defs.map { d ->
            if (trayX > sw - dp(78)) { trayX = dp(64).toFloat(); trayY -= dp(62) }
            val item = PasKanItem(d.id, d.label, d.hint, d.mode, d.joystick, d.spec, trayX, trayY)
            trayX += if (d.label.length <= 3) dp(64) else dp(92)
            item
        }.toMutableList()
        fun modeLabel() = if (kbdMode) "MODE: KEYBOARD" else "MODE: SENTUH"
        fun baseGuideText() = if (kbdMode)
            "${preset.title} • PRESET TERDETEKSI\nPAS-KAN • KEYBOARD PC ASLI\nSeret keycap ke area kosong tempat tombol layar akan muncul. Tekan = key turun, lepas = key naik. Perlu Shizuku + dukungan keyboard dari game.\n${preset.description}\nYang tidak dipindah tidak disimpan."
        else
            "${preset.title} • PRESET TERDETEKSI\nPAS-KAN • TOUCH MAPPING\nSeret setiap blok ke tombol HUD yang sesuai. WASD diletakkan di pusat analog; arah dihitung otomatis.\n${preset.description}\nPosisi HUD tiap game bisa berbeda, jadi cocokkan sekali sebelum SIMPAN."

        fun guideText() = baseGuideText() + "\nAUTO LETAK = semua tombol langsung ditaruh di posisi umum game (landscape), lalu geser tiap tombol agar pas di HUD. JENIS = ganti pola game."

        val canvas = PasKanView(this, items, sw, sh)
        val ringChip = TextView(this)
        fun chip(label: String, onClick: () -> Unit) = txt(label, 9f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = grad(9, 0xDD343B45.toInt(), 0xDD1B1F25.toInt()).apply { setStroke(dp(1), 0xAAFFFFFF.toInt()) }
            layoutParams = LinearLayout.LayoutParams(-2, dp(38)).apply { rightMargin = dp(5) }
            setOnClickListener { onClick() }
        }
        fun ringLabel() = "RING ${canvas.ringPx.roundToInt()}"
        val guide = txt(guideText(), 9f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = grad(10, 0xEE15191F.toInt(), 0xDD252B34.toInt()).apply { setStroke(dp(1), 0xFF8FA3B8.toInt()) }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }
        val ringMinus = chip("−") { canvas.ringPx = (canvas.ringPx - 10f).coerceAtLeast(80f); ringChip.text = ringLabel() }
        ringChip.apply {
            text = ringLabel()
            textSize = 9f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(8), dp(7), dp(8))
            background = grad(9, 0xDD343B45.toInt(), 0xDD1B1F25.toInt()).apply { setStroke(dp(1), 0xAAFFFFFF.toInt()) }
            layoutParams = LinearLayout.LayoutParams(-2, dp(38)).apply { rightMargin = dp(5) }
        }
        val ringPlus = chip("+") { canvas.ringPx = (canvas.ringPx + 10f).coerceAtMost(180f); ringChip.text = ringLabel() }
        val cancel = chip("BATAL") {
            removePasKan()
            externalVisible(true)
            if (!open) openPanelAction?.invoke()
            Engine.say("PAS-KAN dibatalkan • tidak ada yang disimpan")
        }
        val save = chip("SIMPAN • APPLY") {
            val placed = items.filter { it.placed }
            if (kbdMode && !KeyInjector.available()) {
                Engine.say("KEYBOARD PC belum siap • aktifkan Shizuku dan izinkan Kosmik TurboX sebelum Apply")
            } else if (!kbdMode && TouchControlAccessibilityService.current == null) {
                Engine.say("TOUCH ENGINE belum aktif • aktifkan Aksesibilitas Kosmik TurboX dulu, lalu Apply preset")
            } else if (placed.isEmpty()) {
                Engine.say("Belum ada kontrol yang dipas-kan • seret blok ke HUD game dulu")
            } else {
                val radius = canvas.ringPx.roundToInt().coerceIn(80, 180)
                val newKeys = ArrayList<FloatingKeyControl>()
                val padPos = HashMap<String, Pair<Int, Int>>()
                val padW = dp(Engine.prefs(this@FloatingService).getInt("pad_size_dp", 54).coerceIn(36, 80))
                val padH = (padW * 0.88f).roundToInt()
                val gp = dp(6)
                fun clampPad(px: Int, py: Int) = px.coerceIn(0, (b.width() - padW).coerceAtLeast(0)) to py.coerceIn(0, (b.height() - padH).coerceAtLeast(0))
                placed.forEach { item ->
                    val x = item.x.roundToInt().coerceAtLeast(1)
                    val y = item.y.roundToInt().coerceAtLeast(1)
                    if (kbdMode) {
                        // KEYBOARD: titik jatuh = tempat tombol layar muncul, tombolnya kirim key PC asli.
                        if (item.joy) {
                            listOf("W", "A", "S", "D").forEach { letter -> newKeys.add(FloatingKeyControl(letter, letter, "KEY", 0, 0, 0, 0, 650, pkg)) }
                            padPos["W"] = clampPad(x - padW / 2, y - padH - gp / 2)
                            padPos["A"] = clampPad(x - padW - padW / 2 - gp, y + gp / 2)
                            padPos["S"] = clampPad(x - padW / 2, y + gp / 2)
                            padPos["D"] = clampPad(x + padW / 2 + gp, y + gp / 2)
                        } else {
                            val nm = item.label.take(16)
                            newKeys.add(FloatingKeyControl(nm, item.spec, "KEY", 0, 0, 0, 0, 650, pkg))
                            padPos[nm] = clampPad(x - padW / 2, y - padH / 2)
                        }
                    } else if (item.joy) {
                        listOf("W", "A", "S", "D").forEach { letter ->
                            newKeys.add(FloatingKeyControl(letter, letter, "JOYSTICK", x, y, x, y, radius, pkg))
                        }
                    } else {
                        newKeys.add(FloatingKeyControl(item.label.take(16), item.spec, item.mode, x, y, x, y, 650, pkg))
                    }
                }
                val keys = readFloatingKeys()
                keys.removeAll { k -> k.profilePackage == pkg && newKeys.any { it.name.equals(k.name, true) } }
                keys.addAll(newKeys)
                saveFloatingKeys(keys)
                val ext = readExternalControls()
                ext.removeAll { e -> e.type == "K" && e.scope == "PACKAGE" && e.targetPackage == pkg && newKeys.any { it.name.equals(e.label, true) } }
                newKeys.forEach { ext.add(ExternalControl("K", it.name, it.externalPayload(), "PACKAGE", true, pkg)) }
                val sp = Engine.prefs(this@FloatingService)
                val spEdit = sp.edit().putBoolean("external_controls_enabled", true).putBoolean("pad_free", true)
                // Pertama kali: tombol layar bebas + gaya TAHAN supaya terasa seperti keyboard PC.
                if (!sp.contains("key_hold_style")) spEdit.putInt("key_hold_style", 1)
                newKeys.forEach { k ->
                    val pp0 = padPos[k.name]
                    if (kbdMode && pp0 != null) spEdit.putString("pad_pos_${pkg}_${k.name}", "${pp0.first},${pp0.second}")
                    else spEdit.remove("pad_pos_${pkg}_${k.name}")
                }
                spEdit.apply()
                saveExternalControls(ext)
                externalToggleText?.text = "QUICK BAR: ON • KETUK UNTUK SEMBUNYIKAN"
                refreshExternalRowsAction?.invoke()
                refreshFloatingOptionsAction?.invoke()
                pollForegroundOnly()
                removePasKan()
                val touchOn = TouchControlAccessibilityService.current != null
                if (kbdMode) Engine.say("PRESET ${preset.title} diterapkan • ${newKeys.size} keycap aktif untuk ${pkg.split('.').takeLast(2).joinToString(".")} • tekan keycap untuk mengirim keyboard event")
                else Engine.say("PRESET ${preset.title} diterapkan • ${newKeys.size} kontrol touch aktif untuk ${pkg.split('.').takeLast(2).joinToString(".")} • keyboard fisik juga terhubung ke mapping")
            }
        }
        lateinit var modeChipRef: TextView
        val modeChip = chip(modeLabel()) {
            val nextMode = !kbdMode
            if (nextMode && !KeyInjector.available()) {
                Engine.say("Mode KEYBOARD PC perlu Shizuku aktif dan izin Kosmik TurboX • tetap di MODE SENTUH")
                return@chip
            }
            kbdMode = nextMode
            Engine.prefs(this@FloatingService).edit()
                .putBoolean("paskan_kbd", kbdMode)
                .putBoolean(modePrefKey, kbdMode)
                .apply()
            modeChipRef.text = modeLabel(); guide.text = guideText()
        }
        modeChipRef = modeChip
        val extraKeys = (preset.extraKeys + listOf("G", "V", "X", "Z", "T", "B", "M", "N", "1", "2", "3", "4", "5", "ESC", "ALT", "H", "J", "K", "L", "Y", "U", "I", "O", "P")).distinct()
        var extraIdx = 0
        lateinit var extraChipRef: TextView
        val extraChip = chip("＋ ${extraKeys[0]}") {
            var tries = 0
            while (tries < extraKeys.size && items.any { it.id == "X_${extraKeys[extraIdx % extraKeys.size]}" }) { extraIdx++; tries++ }
            val k = extraKeys[extraIdx % extraKeys.size]
            if (items.none { it.id == "X_$k" }) {
                if (trayX > sw - dp(70)) { trayX = dp(64).toFloat(); trayY -= dp(62) }
                items.add(PasKanItem("X_$k", k, "", if (k == "ALT") "HOLD" else "TAP", false, k, trayX, trayY))
                trayX += dp(64)
                canvas.invalidate()
            }
            extraIdx++
            extraChipRef.text = "＋ ${extraKeys[extraIdx % extraKeys.size]}"
        }
        extraChipRef = extraChip
        fun fillTray() {
            items.clear()
            var tx = dp(64).toFloat()
            var ty = sh - dp(62)
            preset.controls.forEach { d ->
                if (tx > sw - dp(78)) { tx = dp(64).toFloat(); ty -= dp(62) }
                items.add(PasKanItem(d.id, d.label, d.hint, d.mode, d.joystick, d.spec, tx, ty))
                tx += if (d.label.length <= 3) dp(64) else dp(92)
            }
            trayX = tx; trayY = ty
        }
        fun autoLetak() {
            var extra = 0
            val edgePad = dp(26).toFloat()
            items.forEach { it0 ->
                val f = GameKeyPresets.autoLayout(preset.id, it0.id)
                val px: Float
                val py: Float
                if (f != null) { px = sw * f.first; py = sh * f.second }
                else { px = sw * (0.28f + 0.075f * (extra % 6)); py = sh * (0.20f + 0.12f * (extra / 6)); extra++ }
                it0.x = px.coerceIn(edgePad, (sw - edgePad).coerceAtLeast(edgePad))
                it0.y = py.coerceIn(edgePad, (sh - edgePad).coerceAtLeast(edgePad))
                it0.placed = true
            }
            canvas.invalidate()
            Engine.say(if (sw < sh) "AUTO LETAK dipakai di layar portrait • putar game ke landscape lalu AUTO LETAK lagi biar pas"
                else "AUTO LETAK: ${items.size} tombol ditaruh di posisi umum ${preset.title} • geser yang kurang pas, lalu SIMPAN")
        }
        lateinit var jenisChipRef: TextView
        fun jenisLabel() = "JENIS: ${preset.title.take(16)}"
        val jenisChip = chip(jenisLabel()) {
            val list = GameKeyPresets.all
            val cur = list.indexOfFirst { it.id == preset.id }
            preset = list[(cur + 1) % list.size]
            Engine.prefs(this@FloatingService).edit().putString("pc_key_preset_$pkg", preset.id).apply()
            fillTray()
            jenisChipRef.text = jenisLabel()
            guide.text = guideText()
            canvas.invalidate()
        }
        jenisChipRef = jenisChip
        val autoChip = chip("AUTO LETAK") { autoLetak() }.apply {
            background = grad(9, 0xFFE6A846.toInt(), 0xFF704319.toInt()).apply { setStroke(dp(1), 0xAAFFFFFF.toInt()) }
        }
        val bar2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
            addView(autoChip); addView(jenisChip)
        }
        bar.addView(modeChip); bar.addView(extraChip)
        bar.addView(ringMinus); bar.addView(ringChip); bar.addView(ringPlus); bar.addView(cancel); bar.addView(save)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(guide, LinearLayout.LayoutParams(-2, -2))
            addView(bar, LinearLayout.LayoutParams(-2, -2))
            addView(bar2, LinearLayout.LayoutParams(-2, -2))
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0x44000000)
            addView(canvas, FrameLayout.LayoutParams(-1, -1))
            addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(18) })
        }
        val params = WindowManager.LayoutParams(
            b.width(), b.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START; x = 0; y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            wm.addView(root, params)
            pasKanOverlay = root
            externalVisible(false)
            Engine.say("PAS-KAN dibuka • seret tombol ke tombol game, lalu SIMPAN")
        } catch (_: Throwable) {
            pasKanOverlay = null
            Engine.say("Gagal membuka PAS-KAN • cek izin tampil di atas aplikasi")
            if (!open) openPanelAction?.invoke()
        }
    }

    /** Tutup panel lalu munculkan tombol makro baru di layar; editor racik terbuka langsung di tombolnya. */
    private fun addMacroPad() {
        if (open) closePanelAction?.invoke()
        h.postDelayed({ macroPads?.addNew() }, 380)
    }

    private fun startTouchCalibration(needsEndPoint: Boolean, onPicked: (Int, Int, Int, Int) -> Unit) {
        try { touchCalibrationOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        touchCalibrationOverlay = null
        if (open) closePanelAction?.invoke()

        val guide = txt(
            if (needsEndPoint) "KALIBRASI TOUCH\n1 • KETUK TITIK AWAL\n2 • KETUK TITIK ARAH\n(titik diambil dalam pixel layar)"
            else "KALIBRASI TOUCH\nKETUK TITIK KONTROL DI GAME\n(titik diambil dalam pixel layar)",
            10f, Color.WHITE, true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = grad(12, 0xEE15191F.toInt(), 0xDD252B34.toInt()).apply { setStroke(dp(1), 0xFF8FA3B8.toInt()) }
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0x22000000)
            addView(guide, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(36) })
            isClickable = true
        }
        var first: Pair<Int, Int>? = null
        root.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val x = event.rawX.roundToInt().coerceAtLeast(0)
                val y = event.rawY.roundToInt().coerceAtLeast(0)
                if (first == null) {
                    first = x to y
                    if (needsEndPoint) guide.text = "TITIK AWAL TERSIMPAN: $x, $y\nSEKARANG KETUK TITIK ARAH GERAK"
                    else {
                        try { wm.removeView(root) } catch (_: Throwable) {}
                        touchCalibrationOverlay = null
                        if (!open) openPanelAction?.invoke()
                        h.postDelayed({ onPicked(x, y, x, y) }, 180)
                    }
                } else {
                    val start = first!!
                    try { wm.removeView(root) } catch (_: Throwable) {}
                    touchCalibrationOverlay = null
                    if (!open) openPanelAction?.invoke()
                    h.postDelayed({ onPicked(start.first, start.second, x, y) }, 180)
                }
            }
            true
        }
        val b = wm.currentWindowMetrics.bounds
        val params = WindowManager.LayoutParams(
            b.width(), b.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 0 }
        try {
            wm.addView(root, params)
            touchCalibrationOverlay = root
            Engine.say("Kalibrasi dibuka • ketuk titik di kontrol game yang mau dipetakan")
        } catch (_: Throwable) {
            touchCalibrationOverlay = null
            Engine.say("Gagal membuka kalibrasi • cek izin tampil di atas aplikasi")
            if (!open) openPanelAction?.invoke()
        }
    }

    private fun showMacroComposer(slot: Int?) {
        if (slot != null) Macro.setSlot(this, slot)
        if (!open) openPanelAction?.invoke()
        h.postDelayed({
            scrollMacroAction?.invoke()
            refreshMacroStepsAction?.invoke()
            macroEditorStatus?.text = "Dari Imzyy: slot ${Macro.slot(this)} • ${Macro.steps.size} langkah. Pilih aksi, atur titik/durasi, lalu TAMBAH dan SIMPAN."
        }, 320)
    }

    private fun showMonitor(show: Boolean) {
        if (isWideNow()) {
            wideSystemMonitorVisible = show
            Engine.prefs(this).edit().putBoolean("system_monitor_panel_visible", show).apply()
            if (show) {
                if (open) {
                    rightPanel?.let { side ->
                        side.visibility = View.VISIBLE
                        side.alpha = 0f
                        side.translationX = dp(12).toFloat()
                        side.animate().alpha(1f).translationX(0f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
                    }
                }
            } else {
                rightPanel?.animate()?.alpha(0f)?.translationX(dp(12).toFloat())?.setDuration(140)?.withEndAction {
                    rightPanel?.visibility = View.GONE
                }?.start()
            }
            return
        }
        if (show) {
            if (monitorCard == null) createMonitorCard()
            monitorOpen = monitorCard != null
            if (monitorOpen) {
                monitorCard?.visibility = View.VISIBLE
                on.add("monitor")
                Engine.prefs(this).edit().putBoolean("monitor_enabled", true).apply()
                style("monitor")
                poll()
            }
        } else {
            monitorOpen = false; on.remove("monitor"); style("monitor")
            Engine.prefs(this).edit().putBoolean("monitor_enabled", false).apply()
            try { monitorCard?.let { wm.removeView(it) } } catch (_: Throwable) {}
            monitorCard = null; monitorLp = null; monitorTexts.clear(); monitorIcon = null; monitorIconPackage = ""
        }
    }

    private fun createMonitorCard() {
        monitorIconPackage = ""
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(9))
            background = LayerDrawable(arrayOf(grad(17, 0xAAFFFFFF.toInt(), 0x22FFFFFF), grad(16, 0xF20E0F12.toInt(), 0xF21D1E22.toInt()))).apply {
                setLayerInset(1, dp(1), dp(1), dp(1), dp(1))
            }
            elevation = dp(12).toFloat()
        }
        val header = row(
            txt("PERFORMANCE MONITOR", 8.5f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) },
            txt("×", 16f, Color.WHITE, true).apply {
                setPadding(dp(8), dp(1), dp(2), dp(1))
                setOnClickListener { showMonitor(false) }
            }
        ).apply { gravity = Gravity.CENTER_VERTICAL }
        var downX = 0f; var downY = 0f; var baseX = 0; var baseY = 0
        header.getChildAt(0).setOnTouchListener { _, e ->
            val p = monitorLp
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; baseX = p?.x ?: 0; baseY = p?.y ?: 0; true }
                MotionEvent.ACTION_MOVE -> {
                    if (p != null) {
                        p.x = (baseX + e.rawX - downX).roundToInt().coerceIn(0, wm.currentWindowMetrics.bounds.width() - dp(220))
                        p.y = (baseY + e.rawY - downY).roundToInt().coerceIn(0, wm.currentWindowMetrics.bounds.height() - dp(120))
                        try { wm.updateViewLayout(card, p) } catch (_: Throwable) {}
                    }; true
                }
                else -> true
            }
        }
        card.addView(header)
        fun metric(id: String, label: String): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER;
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(5) }
                addView(txt(label, 7f, DIM, true))
                addView(txt("--", 14f, Color.WHITE, true).also { monitorTexts[id] = it })
            }
        }
        card.addView(row(metric("game", "GAME FPS"), metric("app", "APP FPS"), metric("cpu", "CPU")))
        card.addView(row(metric("gpu", "GPU"), metric("bat", "BATTERY"), metric("therm", "THERMAL")))
        val packageLine = txt("Menunggu aplikasi aktif…", 7.5f, DIM).apply {
            maxLines = 2; setPadding(dp(2), dp(5), dp(2), 0)
        }
        monitorTexts["package"] = packageLine
        val appIcon = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(7) }
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        monitorIcon = appIcon
        card.addView(row(appIcon, packageLine).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(3), 0, 0) })
        val b = wm.currentWindowMetrics.bounds
        val p = lp((b.width() - dp(224) - dp(8)).coerceAtLeast(dp(4)), dp(96)).apply {
            width = dp(224); height = WindowManager.LayoutParams.WRAP_CONTENT
        }
        try { wm.addView(card, p); monitorCard = card; monitorLp = p } catch (_: Throwable) {
            monitorCard = null; monitorLp = null; monitorOpen = false
        }
    }

    private fun hasMenyalaUsageAccess(): Boolean = try {
        // Project minSdk is 30, so the public Q+ app-op check is available.
        val ops = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) { false }

    private fun menyalaPeriodStart(now: Long, period: String): Long = Calendar.getInstance().apply {
        timeInMillis = now
        when (period) {
            "Menit" -> add(Calendar.MINUTE, -1)
            "Jam" -> add(Calendar.HOUR_OF_DAY, -1)
            "Minggu" -> add(Calendar.DAY_OF_YEAR, -6)
            "Bulan" -> add(Calendar.MONTH, -1)
            "Tahun" -> add(Calendar.YEAR, -1)
            else -> { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        }
    }.timeInMillis

    private fun menyalaDayStart(time: Long): Long = Calendar.getInstance().apply {
        timeInMillis = time
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun readFloatingMenyala(period: String): FloatingMenyalaUsage {
        val manager = getSystemService(UsageStatsManager::class.java)
            ?: return FloatingMenyalaUsage(0L, emptyList(), 0L)
        val now = System.currentTimeMillis()
        val todayStart = menyalaDayStart(now)
        fun query(start: Long): List<FloatingGameUsage> {
            val stats = try { manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now) } catch (_: Throwable) { null }
                ?: return emptyList()
            return stats.asSequence()
                .filter { it.totalTimeInForeground > 0L && Engine.isGamePackage(this, it.packageName) }
                .groupBy { it.packageName }
                .mapNotNull { (pkg, rows) ->
                    val millis = rows.sumOf { it.totalTimeInForeground }
                    if (millis <= 0L) null else {
                        val label = try {
                            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                        } catch (_: Throwable) { pkg }
                        FloatingGameUsage(pkg, label, millis)
                    }
                }.sortedByDescending { it.millis }
        }
        val today = query(todayStart)
        val selected = query(menyalaPeriodStart(now, period))
        val yearStart = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -365) }.timeInMillis
        val yearly = try { manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, yearStart, now) ?: emptyList() }
            catch (_: Throwable) { emptyList() }
        val evolution = yearly.asSequence()
            .filter { it.totalTimeInForeground > 0L && Engine.isGamePackage(this, it.packageName) }
            .groupBy { menyalaDayStart(it.lastTimeUsed) }.values
            .sumOf { dayRows -> dayRows.sumOf { it.totalTimeInForeground }.coerceAtMost(30L * 60_000L) }
        return FloatingMenyalaUsage(today.sumOf { it.millis }, selected, evolution)
    }

    private fun formatMenyalaTime(millis: Long): String {
        val minutes = (millis / 60_000L).coerceAtLeast(0L)
        val years = minutes / 525_600L
        val months = (minutes % 525_600L) / 43_800L
        val weeks = (minutes % 43_800L) / 10_080L
        val days = (minutes % 10_080L) / 1_440L
        val hours = (minutes % 1_440L) / 60L
        val mins = minutes % 60L
        return when {
            years > 0 -> "${years} th ${months} bln"
            months > 0 -> "${months} bln ${days} hr"
            weeks > 0 -> "${weeks} mgg ${days} hr"
            days > 0 -> "${days} hr ${hours} jam"
            hours > 0 -> "${hours} jam ${mins} mnt"
            else -> "${mins} menit"
        }
    }

    private fun stageForMenyala(millis: Long): Int = when {
        millis >= 4L * 60L * 60_000L -> 3
        millis >= 90L * 60_000L -> 2
        millis >= 30L * 60_000L -> 1
        else -> 0
    }

    private fun styleMenyalaGlow(stage: Int) {
        val tint = when (stage) {
            0 -> 0xFF83D9FF.toInt()
            1 -> 0xFF65C9F2.toInt()
            2 -> 0xFFFFA24D.toInt()
            else -> 0xFFFF654D.toInt()
        }
        val outerTint = (tint and 0x00FFFFFF) or (0x55 shl 24)
        menyalaGlowOuterView?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x082D3540)
            setStroke(dp(1), outerTint)
        }
        menyalaGlowView?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x182D3540)
            setStroke(dp(if (stage >= 2) 2 else 1), tint)
        }
        menyalaMotionParticles.forEachIndexed { index, particle ->
            particle.setTextColor(if (stage < 2) tint else if (index % 2 == 0) 0xFFFFD58A.toInt() else tint)
        }
    }

    private fun startMenyalaMotion() {
        if (menyalaMotionAnimator?.isRunning == true && menyalaMotionStage == menyalaCurrentStage) return
        menyalaMotionAnimator?.cancel()
        val icon = menyalaIconText ?: return
        val ring = menyalaGlowView ?: return
        val outer = menyalaGlowOuterView ?: return
        val particles = menyalaMotionParticles
        val stage = menyalaCurrentStage
        menyalaMotionStage = stage
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = when (stage) { 0 -> 2200L; 1 -> 1700L; 2 -> 720L; else -> 920L }
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener { value ->
                val phase = value.animatedValue as Float
                val wave = sin(phase * 2.0 * PI).toFloat()
                val stageNow = menyalaCurrentStage
                val amplitude = when (stageNow) { 0 -> 0.028f; 1 -> 0.052f; 2 -> 0.105f; else -> 0.085f }
                icon.scaleX = 1f + amplitude * wave
                icon.scaleY = 1f + amplitude * wave
                icon.rotation = when (stageNow) {
                    0 -> 2.5f * wave
                    1 -> 4.5f * wave
                    2 -> 3.8f * wave + 1.2f * sin(phase * 7.0 * PI).toFloat()
                    else -> 7f * wave + 1.8f * sin(phase * 11.0 * PI).toFloat()
                }
                icon.translationY = when (stageNow) { 0 -> -dp(1) * wave; 1 -> dp(3) * wave; 2 -> -dp(3) * wave; else -> dp(2) * wave }
                val pulse = 0.5f + 0.5f * wave
                ring.alpha = 0.36f + 0.42f * pulse
                ring.scaleX = 0.90f + 0.16f * pulse
                ring.scaleY = ring.scaleX
                outer.alpha = 0.22f + 0.38f * (1f - pulse)
                outer.scaleX = 0.88f + 0.22f * pulse
                outer.scaleY = outer.scaleX
                particles.forEachIndexed { index, particle ->
                    val angle = phase * 2.0 * PI * (if (stageNow >= 2) 1.8 else 0.8) + index * (2.0 * PI / particles.size)
                    val radius = dp(12 + if (stageNow == 3) 7 else if (stageNow == 2) 4 else 1).toFloat()
                    val orbitX = cos(angle).toFloat() * radius
                    val orbitY = sin(angle).toFloat() * radius
                    val flicker = (0.5f + 0.5f * sin(angle * (if (stageNow >= 2) 3.0 else 1.0))).toFloat()
                    particle.alpha = when (stageNow) {
                        0 -> 0.22f + 0.30f * flicker
                        1 -> 0.30f + 0.48f * flicker
                        2 -> 0.25f + 0.72f * flicker
                        else -> 0.18f + 0.82f * flicker
                    }
                    particle.translationX = orbitX
                    particle.translationY = orbitY
                    particle.rotation = (phase * 260f + index * 57f) % 360f
                    val size = 0.72f + 0.45f * flicker
                    particle.scaleX = size
                    particle.scaleY = size
                }
            }
        }
        menyalaMotionAnimator = animator
        styleMenyalaGlow(menyalaCurrentStage)
        animator.start()
    }

    private fun stopMenyalaMotion() {
        menyalaMotionAnimator?.cancel()
        menyalaMotionAnimator = null
        menyalaMotionStage = -1
        menyalaIconText?.apply { scaleX = 1f; scaleY = 1f; rotation = 0f; translationY = 0f }
        menyalaGlowView?.apply { alpha = 0.35f; scaleX = 1f; scaleY = 1f }
        menyalaGlowOuterView?.apply { alpha = 0.25f; scaleX = 1f; scaleY = 1f }
        menyalaMotionParticles.forEach { it.alpha = 0f; it.translationY = 0f; it.translationX = 0f; it.rotation = 0f }
    }

    private fun styleMenyalaPeriods() {
        menyalaPeriodButtons.forEach { (period, button) ->
            val selected = period == menyalaPeriod
            button.background = if (selected) grad(7, 0xFFFFD98B.toInt(), 0xFF8B5A21.toInt())
                else grad(7, 0x222D333B, 0x11191D23)
            button.setTextColor(if (selected) INK else LIGHT)
        }
    }

    private fun refreshMenyalaData() {
        val rowsView = menyalaHistoryRows ?: return
        val generation = ++menyalaRefreshGeneration
        val period = menyalaPeriod
        menyalaRefreshAt = SystemClock.elapsedRealtime()
        rowsView.removeAllViews()
        if (!hasMenyalaUsageAccess()) {
            menyalaSummaryText?.text = "Usage Access belum aktif • statistik game belum bisa dibaca"
            rowsView.addView(txt("Aktifkan Usage Access supaya Kosmik bisa membaca durasi aplikasi game dan menampilkan ikonnya. Data tetap lokal di perangkat.", 7.2f, DIM).apply { maxLines = 4 })
            rowsView.addView(txt("BUKA PENGATURAN USAGE ACCESS", 7.5f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = grad(8, 0x333A414A, 0x221A1E24).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(4) }
                setOnClickListener {
                    try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    catch (_: Throwable) { Engine.say("Pengaturan Usage Access tidak bisa dibuka") }
                }
            })
            return
        }
        rowsView.addView(txt("Memuat riwayat $period…", 7.2f, DIM))
        thread {
            val data = readFloatingMenyala(period)
            h.post {
                if (generation != menyalaRefreshGeneration || period != menyalaPeriod) return@post
                val history = menyalaHistoryRows ?: return@post
                history.removeAllViews()
                val todayMinutes = data.todayMillis / 60_000L
                val creditedToday = todayMinutes.coerceAtMost(30L)
                val stage = stageForMenyala(data.evolutionMillis)
                menyalaCurrentStage = stage
                styleMenyalaGlow(stage)
                if (open && menyalaCurrentSection) startMenyalaMotion()
                val stageName = when (stage) { 0 -> "ICE CORE"; 1 -> "MELTING ICE"; 2 -> "FLAME CORE"; else -> "COSMIC VOLCANO" }
                val stageIcon = when (stage) { 0 -> "🧊"; 1 -> "💧"; 2 -> "🔥"; else -> "🌋" }
                menyalaStageText?.text = stageName
                menyalaIconText?.text = stageIcon
                menyalaProgressText?.text = "Progress hari ini: $creditedToday / 30 menit • statistik aktual ${formatMenyalaTime(data.todayMillis)}"
                menyalaSummaryText?.text = "Periode $period • ${data.games.size} game • total ${formatMenyalaTime(data.games.sumOf { it.millis })}"
                if (stage != menyalaLastStage) {
                    menyalaLastStage = stage
                    menyalaIconText?.animate()?.cancel()
                    menyalaIconText?.scaleX = 0.7f; menyalaIconText?.scaleY = 0.7f
                    menyalaIconText?.animate()?.scaleX(1f)?.scaleY(1f)?.rotationBy(if (stage == 3) 18f else 0f)?.setDuration(380)?.start()
                    if (stage > 0 && Engine.prefs(this@FloatingService).getBoolean("menyala_sound", true)) clickTone("MENYALA")
                }
                if (data.games.isEmpty()) {
                    history.addView(txt("Belum ada game yang tercatat pada periode ini. Coba pilih periode lain atau cek Usage Access.", 7.1f, DIM).apply { maxLines = 3 })
                } else {
                    data.games.take(8).forEachIndexed { index, game ->
                        val line = LinearLayout(this@FloatingService).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(3), dp(4), dp(3), dp(4))
                            if (index % 2 == 0) background = grad(6, 0x221F252D, 0x1115191F)
                        }
                        val icon = ImageView(this@FloatingService).apply {
                            layoutParams = LinearLayout.LayoutParams(dp(27), dp(27)).apply { rightMargin = dp(7) }
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            try { setImageDrawable(packageManager.getApplicationIcon(game.packageName)) } catch (_: Throwable) {}
                        }
                        val nameCol = LinearLayout(this@FloatingService).apply {
                            orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                            addView(txt(game.label, 7.4f, Color.WHITE, true).apply { maxLines = 1 })
                            addView(txt(game.packageName, 6.2f, DIM).apply { maxLines = 1 })
                        }
                        line.addView(icon); line.addView(nameCol)
                        line.addView(txt(formatMenyalaTime(game.millis), 7f, SILV, true))
                        history.addView(line)
                    }
                }
            }
        }
    }

    private fun startMenyalaIntroIfNeeded() {
        if (Engine.prefs(this).getBoolean("menyala_intro_seen", false)) return
        if (menyalaIntroAnimator?.isRunning == true) return
        val textView = menyalaIntroText ?: return
        menyalaIntroGeneration++
        val generation = menyalaIntroGeneration
        val lines = listOf(
            "Selamat datang, cuy!",
            "Ini menu Menyala, ya Boy/Girl!",
            "Lu bisa cek riwayat game langsung dari sidebar ini.",
            "Nikmati animasinya, jangan lupa istirahat juga."
        )
        fun showLine(index: Int) {
            if (generation != menyalaIntroGeneration) return
            if (index >= lines.size) {
                textView.text = "Menyala siap • history ada di bawah."
                Engine.prefs(this).edit().putBoolean("menyala_intro_seen", true).apply()
                menyalaIntroAnimator = null
                return
            }
            val line = lines[index]
            if (Engine.prefs(this).getBoolean("menyala_sound", true)) clickTone("INTRO")
            val animator = ValueAnimator.ofInt(0, line.length).apply {
                duration = (line.length * 30L).coerceAtLeast(420L)
                addUpdateListener { value -> if (generation == menyalaIntroGeneration) textView.text = line.take(value.animatedValue as Int) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (generation == menyalaIntroGeneration) h.postDelayed({ showLine(index + 1) }, 420L)
                    }
                })
            }
            menyalaIntroAnimator = animator
            animator.start()
        }
        showLine(0)
    }

    companion object {
        const val ACTION_REBUILD = "com.imzyy.kosmikturbox.REBUILD_FLOATING_PANEL"
        const val ACTION_OPEN_PANEL = "com.imzyy.kosmikturbox.OPEN_FLOATING_PANEL"
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("kt", "Kosmik TurboX", NotificationManager.IMPORTANCE_LOW))
        val nt = Notification.Builder(this, "kt").setContentTitle("Kosmik TurboX aktif")
            .setSmallIcon(android.R.drawable.ic_menu_compass).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, nt, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, nt)
        val signedIn = AccountStore(this).currentUser()
        if (signedIn == null) {
            accountAccessDenied = true
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        displayManager.registerDisplayListener(displayListener, h)
        buildUi()
        macroPads = MacroPads(this, wm).also { it.start() }
        h.post(tick)
    }

    private fun lp(x: Int, y: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

    private fun grad(r: Int, vararg c: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, c).apply { cornerRadius = dp(r).toFloat() }
    private fun txt(s: String, sz: Float, col: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = sz; setTextColor(col); maxLines = 1
        typeface = Fonts.tf(this@FloatingService, bold)
    }

    private fun stat(id: String, label: String, col: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        addView(txt("--", 12f, col, true).also { tv[id] = it })
        addView(txt(label, 7.5f, DIM))
    }

    private fun style(id: String) {
        cells[id]?.active = on.contains(id)
        cellMirrors.forEach { if (it.first == id) it.second.active = on.contains(id) }
    }

    private fun View.pop() {
        animate().cancel(); scaleX = 0.86f; scaleY = 0.86f
        animate().scaleX(1f).scaleY(1f).setDuration(160).start()
    }

    private fun cell(id: String, label: String, toggle: Boolean, onLong: (() -> Unit)? = null, mirror: Boolean = false, f: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(4); leftMargin = dp(2); rightMargin = dp(2) }
        background = grad(13, 0x2E2C313A, 0x1A14161B).apply { setStroke(dp(1), 0x33FFFFFF) }
        setPadding(0, dp(5), 0, dp(4))
        val iconSide = if (::wm.isInitialized && isWideNow()) dp(30) else dp(38)
        val c = IkonView(this@FloatingService, id).apply { layoutParams = LinearLayout.LayoutParams(iconSide, iconSide) }
        if (mirror) { cellMirrors.add(id to c); c.active = on.contains(id) } else { cells[id] = c; style(id) }
        val title = txt(label, if (::wm.isInitialized && isWideNow()) 8.5f else 10f, DIM).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0); isClickable = false
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        if (id.startsWith("trig")) triggerLabelViews[id] = title
        addView(c); addView(title)
        // Seluruh kartu menerima tap, bukan hanya ikon kecil di tengah.
        isClickable = true
        setOnClickListener { v ->
            v.pop()
            if (toggle) {
                if (!on.remove(id)) on.add(id)
                style(id)
                f(on.contains(id))
            } else f(true)
        }
        if (onLong != null) setOnLongClickListener { v -> v.pop(); onLong(); true }
    }

    private fun chipCell(label: String, awal: String, tap: (TextView) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(6); leftMargin = dp(2); rightMargin = dp(2) }
        background = grad(13, 0x2E2C313A, 0x1A14161B).apply { setStroke(dp(1), 0x33FFFFFF) }
        setPadding(0, dp(5), 0, dp(4))
        val t = txt(awal, 11f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            background = grad(12, 0x1AFFFFFF, 0x0DFFFFFF).apply { setStroke(dp(1), 0x44FFFFFF) }
            isClickable = false
        }
        val action = { t.pop(); tap(t) }
        setOnClickListener { action() }
        addView(t); addView(txt(label.uppercase(), 7.8f, DIM).apply {
            gravity = Gravity.CENTER; maxLines = 2; minHeight = dp(22)
            setPadding(dp(2), dp(2), dp(2), 0)
        })
    }

    private fun sec(s: String) = txt("▍ $s", 8f, SILV, true).apply { setPadding(dp(2), dp(9), 0, dp(2)); letterSpacing = 0.12f }

    /** Kartu CARA PAKAI yang bisa dibuka/ditutup: langkah singkat per menu. */
    private fun howTo(title: String, steps: List<String>): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3); bottomMargin = dp(3) }
        background = grad(12, 0x2A2C313A, 0x1A14161B).apply { setStroke(dp(1), 0x33FFFFFF) }
        setPadding(dp(9), dp(6), dp(9), dp(6))
        val head = txt("❓ CARA PAKAI • $title   ▾", 8f, LIGHT, true)
        val bodyBox = LinearLayout(this@FloatingService).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(0, dp(5), 0, 0)
            steps.forEachIndexed { i, st ->
                addView(txt("${i + 1}. $st", 8f, SILV).apply { maxLines = 6; setPadding(0, 0, 0, dp(3)) })
            }
        }
        head.setOnClickListener {
            val show = bodyBox.visibility != View.VISIBLE
            bodyBox.visibility = if (show) View.VISIBLE else View.GONE
            head.text = "❓ CARA PAKAI • $title   " + (if (show) "▴" else "▾")
        }
        addView(head); addView(bodyBox)
    }

    /** Gauge cincin ala dashboard game; angka di tengah tetap lewat tv[id] seperti stat biasa. */
    private fun gauge(id: String, label: String, maxVal: Float, col: Int, size: Int = 52): View {
        val ring = GaugeRingView(this).apply { layoutParams = FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER) }
        val value = txt("--", if (size > 56) 14f else 10.5f, col, true).also { tv[id] = it }
        value.gravity = Gravity.CENTER
        value.layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)
        value.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val n = Regex("-?\\d+(\\.\\d+)?").find(s?.toString().orEmpty())?.value?.toFloatOrNull()
                ring.progress = if (n == null) 0f else n / maxVal
            }
        })
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(2); rightMargin = dp(2) }
            background = grad(14, 0x332C313A, 0x2214161B).apply { setStroke(dp(1), 0x22FFFFFF) }
            setPadding(dp(2), dp(5), dp(2), dp(4))
            addView(FrameLayout(this@FloatingService).apply {
                layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
                addView(ring); addView(value)
            })
            addView(txt(label, 7f, DIM).apply { gravity = Gravity.CENTER })
        }
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; v.forEach { addView(it) }
    }

    private fun selectSeg(i: Int) {
        segs.forEachIndexed { k, t ->
            t.background = if (k == i) grad(10, LIGHT, SILV) else null
            t.setTextColor(if (k == i) INK else DIM)
        }
    }

    /** Compact horizontal HUD for portrait screens. The handset stays upright; only this overlay is wide. */
    private fun buildPortraitCinematicUi() {
        val bounds = wm.currentWindowMetrics.bounds
        val screenW = bounds.width()
        val screenH = bounds.height()
        val margin = dp(9)
        val panelW = (screenW - margin * 2).coerceAtLeast(dp(260))
        val panelH = dp(190)
        Macro.load(this)

        fun launchTab(target: Int) {
            try {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    putExtra("tab", target)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (t: Throwable) {
                Toast.makeText(this, "Tidak bisa membuka Kosmik: ${t.message}", Toast.LENGTH_SHORT).show()
            }
        }

        fun metric(label: String, key: String, value: String, large: Boolean = false): LinearLayout {
            val number = txt(value, if (large) 24f else 16f, if (large) GOLD else LIGHT, true)
            number.maxLines = 1
            tv[key] = number
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(7), dp(3), dp(7), dp(3))
                addView(number)
                addView(txt(label, 7f, DIM, true))
            }
        }

        fun action(label: String, detail: String, primary: Boolean = false, click: () -> Unit): TextView = txt("$label\n$detail", 9f, if (primary) INK else LIGHT, true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(4), dp(6), dp(4), dp(6))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                if (primary) intArrayOf(0xFFFFD98B.toInt(), 0xFFB7792E.toInt())
                else intArrayOf(0x332F281B, 0x22110E09)).apply {
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), if (primary) 0xFFFFE8B6.toInt() else 0x668D672F)
            }
            isClickable = true
            setOnClickListener { pop(); click() }
        }

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xF31B160E.toInt(), 0xF008090A.toInt(), 0xF31A1309.toInt())).apply {
                cornerRadius = dp(19).toFloat()
                setStroke(dp(1), 0xD9D5A04E.toInt())
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(5))
        }
        val mark = txt("K", 13f, INK, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFFFE5A7.toInt(), 0xFFB77A2C.toInt())).apply { shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(27), dp(27))
        }
        header.addView(mark)
        val title = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(txt("KOSMIK TURBOX", 9f, LIGHT, true))
            addView(txt("OBSIDIAN HUD  •  PORTRAIT MODE", 6.5f, DIM, true))
        }
        header.addView(title)
        header.addView(txt("● LIVE", 7f, GOLD, true))
        val close = txt("×", 17f, GOLD, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(3), 0)
            setOnClickListener { closePanelAction?.invoke() }
        }
        header.addView(close)
        shell.addView(header)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val metrics = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -1, 1.05f)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x552C2112, 0x22110E09)).apply {
                cornerRadius = dp(13).toFloat()
                setStroke(dp(1), 0x447D5B2C)
            }
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        val topMetrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        topMetrics.addView(metric("GAME FPS", "fps", "--", true), LinearLayout.LayoutParams(0, -2, 1f))
        topMetrics.addView(metric("CPU LOAD", "cpu", "--", true), LinearLayout.LayoutParams(0, -2, 1f))
        metrics.addView(topMetrics)
        val lowerMetrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        lowerMetrics.addView(metric("GPU", "gpu", "--"), LinearLayout.LayoutParams(0, -2, 1f))
        lowerMetrics.addView(metric("BATTERY", "bat", "--"), LinearLayout.LayoutParams(0, -2, 1f))
        metrics.addView(lowerMetrics)
        metrics.addView(txt("KOSMIK PERFORMANCE CORE", 6.2f, GOLD, true).apply {
            setPadding(dp(7), dp(4), 0, 0)
            letterSpacing = 0.08f
        })
        content.addView(metrics)
        val divider = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x00E6B45B, 0xD9E6B45B.toInt(), 0x00E6B45B))
            layoutParams = LinearLayout.LayoutParams(dp(2), dp(118)).apply { leftMargin = dp(7); rightMargin = dp(7) }
        }
        content.addView(divider)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -1, 0.95f)
            gravity = Gravity.CENTER
        }
        val actionRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow1.addView(action("BOOST", "CORE", true) {
            Engine.semua(this@FloatingService) { Engine.say("Kosmik boost selesai") }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(4); bottomMargin = dp(4) })
        actionRow1.addView(action("MACRO", "EDITOR") { launchTab(3) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(4); bottomMargin = dp(4) })
        val actionRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow2.addView(action("MUSICX", "PLAYLIST") { launchTab(7) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(4); topMargin = dp(4) })
        actionRow2.addView(action("TOOLS", "CENTER") { launchTab(6) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(4); topMargin = dp(4) })
        actions.addView(actionRow1); actions.addView(actionRow2)
        content.addView(actions)
        shell.addView(content)
        shell.addView(txt("NO DPI CHANGE  •  NO RESOLUTION CHANGE  •  TOUCH-THROUGH OUTSIDE HUD", 6f, DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        })

        val pp = lp(((screenW - panelW) / 2).coerceAtLeast(0), ((screenH - panelH) / 2).coerceAtLeast(dp(24))).apply {
            width = panelW
            height = panelH
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        shell.visibility = View.GONE
        shell.alpha = 0f
        shell.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && open) {
                closePanelAction?.invoke()
            }
            false
        }

        var dragStartX = 0f
        var dragStartY = 0f
        var panelStartX = pp.x
        var panelStartY = pp.y
        title.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = event.rawX; dragStartY = event.rawY
                    panelStartX = pp.x; panelStartY = pp.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxX = (screenW - panelW).coerceAtLeast(0)
                    val maxY = (screenH - panelH).coerceAtLeast(0)
                    pp.x = (panelStartX + event.rawX - dragStartX).toInt().coerceIn(0, maxX)
                    pp.y = (panelStartY + event.rawY - dragStartY).toInt().coerceIn(0, maxY)
                    try { wm.updateViewLayout(shell, pp) } catch (_: Throwable) {}
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }

        val handle = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFFFD98B.toInt(), 0xFF8F5B22.toInt())).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(1), 0xFFFFE8B6.toInt())
            }
            addView(txt("K", 14f, INK, true).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(-1, -1)
            })
            elevation = dp(10).toFloat()
        }
        val handleSize = dp(45)
        val hp = lp((screenW - handleSize - dp(5)).coerceAtLeast(0), (screenH * 0.46f).toInt()).apply {
            width = handleSize; height = handleSize
        }
        var handleDownX = 0f
        var handleDownY = 0f
        var handleStartX = hp.x
        var handleStartY = hp.y
        var handleMoved = false
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    handleDownX = event.rawX; handleDownY = event.rawY
                    handleStartX = hp.x; handleStartY = hp.y; handleMoved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - handleDownX; val dy = event.rawY - handleDownY
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(7)) handleMoved = true
                    if (handleMoved) {
                        hp.x = (handleStartX + dx).toInt().coerceIn(0, (screenW - handleSize).coerceAtLeast(0))
                        hp.y = (handleStartY + dy).toInt().coerceIn(0, (screenH - handleSize).coerceAtLeast(0))
                        try { wm.updateViewLayout(handle, hp) } catch (_: Throwable) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!handleMoved) openPanelAction?.invoke()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }

        fun setOpen(show: Boolean) {
            open = show
            if (show) {
                handle.visibility = View.GONE
                shell.visibility = View.VISIBLE
                shell.animate().cancel(); shell.alpha = 0f; shell.scaleX = 0.97f; shell.scaleY = 0.97f
                shell.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(190).start()
                macroPads?.setHidden(true)
                poll()
            } else {
                shell.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f).setDuration(140).withEndAction {
                    if (!open) shell.visibility = View.GONE
                }.start()
                handle.visibility = View.VISIBLE
                macroPads?.setHidden(false)
            }
        }
        openPanelAction = { if (!open) setOpen(true) }
        closePanelAction = { if (open) setOpen(false) }

        try {
            wm.addView(shell, pp)
            wm.addView(handle, hp)
            panel = shell
            bubble = handle
        } catch (t: Throwable) {
            try { wm.removeView(shell) } catch (_: Throwable) {}
            try { wm.removeView(handle) } catch (_: Throwable) {}
            panel = null; bubble = null
            Toast.makeText(this, "HUD overlay gagal dibuat: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun buildUi() {
        // v1.5.54: Portrait now uses the complete native in-game drawer.
        // The old cinematic mini-HUD sent Macro/Music/Tools back to MainActivity.
        Engine.prefs(this).edit().putBoolean("floating_cinematic_portrait", false).apply()
        val me = this
        fun screen() = wm.currentWindowMetrics.bounds
        val density = resources.displayMetrics.density
        val availableDp = (screen().width() / density).roundToInt()
        val wide = isWideNow()
        builtWide = wide
        wideSystemMonitorVisible = if (wide) Engine.prefs(this).getBoolean("system_monitor_panel_visible", true) else false
        val wantedWidth = if (wide) minOf(availableDp - 20, 900) else Engine.prefs(this).getInt("panel_width_dp", 216).coerceIn(200, 220)
        val PW = dp(minOf(wantedWidth, (availableDp - (if (wide) 20 else 36)).coerceAtLeast(180)))
        val HW = dp(Engine.prefs(this).getInt("handle_width_dp", 32).coerceIn(24, 48))
        val HH = dp(104)
        val swipeThreshold = dp(Engine.prefs(this).getInt("swipe_threshold_dp", 14).coerceIn(8, 36))
        val tapAction = Engine.prefs(this).getString("handle_tap_action", "toggle") ?: "toggle"
        val swipeClose = Engine.prefs(this).getBoolean("swipe_to_close", true)
        var flip: () -> Unit = {}

        // ---- panel sidebar kecil ----
        val seg = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            background = grad(12, 0x22FFFFFF, 0x22FFFFFF)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
            val ll = LinearLayout(context).apply { setPadding(dp(2), dp(2), dp(2), dp(2)) }
            Engine.modes.forEachIndexed { i, m ->
                ll.addView(txt(m.nama, 9f, DIM, true).apply {
                    setPadding(dp(8), dp(5), dp(8), dp(5)); gravity = Gravity.CENTER
                    setOnClickListener { Engine.prefs(me).edit().putInt("mode", i).apply(); selectSeg(i); Engine.applyMode(me, m) }
                }.also { segs.add(it) })
            }
            addView(ll)
        }
        selectSeg(Engine.prefs(this).getInt("mode", 1))
        val hpName = if (Engine.brand(this) == "samsung") "Samsung" else "HP Lain"

        // pilihan chip makro (disimpan di prefs yang sama dengan tab Bantu)
        val loopVals = listOf(1, 5, 10, 25, 0)
        val spdVals = listOf(0.5f, 1f, 1.5f, 2f, 3f)
        fun loopLbl(v: Int) = if (v == 0) "∞" else "${v}x"
        Macro.load(this)
        var selectedPixelLevel = Engine.graphicsLevel(this)
        val pixelLevelButtons = ArrayList<Pair<Int, TextView>>()
        fun refreshPixelLevelButtons() {
            pixelLevelButtons.forEach { (level, view) ->
                val selected = level == selectedPixelLevel
                view.background = if (selected) grad(8, ROG_RED, 0xFF8B5C25.toInt()) else grad(8, 0x33262A31, 0x2213161B)
                view.setTextColor(if (selected) Color.WHITE else DIM)
            }
        }
        fun applyPixelLevel(level: Int) {
            val next = level.coerceIn(0, 4)
            if (Engine.applyGraphicsLevel(me, next)) {
                selectedPixelLevel = next
                if (next > 0) on.add("pix") else on.remove("pix")
                style("pix")
                refreshPixelLevelButtons()
            }
        }
        fun pixelLevelChooser(): View = LinearLayout(me).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(3); bottomMargin = dp(3) }
            for (level in 0..4) {
                val chip = txt(if (level == 0) "OFF" else "$level", 8.5f, DIM, true).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = dp(2); rightMargin = dp(2) }
                    setOnClickListener { applyPixelLevel(level) }
                }
                pixelLevelButtons.add(level to chip)
                addView(chip)
            }
            refreshPixelLevelButtons()
        }
        if (Engine.graphicsEnabled(this)) on.add("pix")
        if (FramePacer.isEnabled(this)) on.add("auto")
        if (Engine.prefs(this).getBoolean("vmouse_enabled", false)) on.add("vmouse")
        if (Engine.prefs(this).getBoolean("cursor_enabled", false)) on.add("cursor")
        if (Engine.prefs(this).getBoolean("pc_key_preview_enabled", true)) on.add("dock")
        if (!wide && Engine.prefs(this).getBoolean("monitor_enabled", false)) on.add("monitor")
        if (wide && wideSystemMonitorVisible) on.add("monitor")

        val allT = txt("OPTIMIZE SEMUA", 10f, Color.WHITE, true)
        val allBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(5), dp(8), dp(5))
            background = grad(16, 0x33FFFFFF, 0x12FFFFFF).apply { setStroke(dp(1), 0x66FFFFFF) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            addView(IkonView(me, "all").also { cells["all"] = it; it.layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)) })
            addView(LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0)
                addView(allT); addView(txt("RAM • Cache • DND • HP • Mode", 7.5f, DIM))
            })
            setOnClickListener { v -> v.pop(); Engine.semua(me) { on.add("dnd"); style("dnd") } }
        }
        val res = txt(Engine.log.value.take(160), 8f, DIM).apply { maxLines = 2; setPadding(dp(2), dp(4), dp(2), 0) }

        val sectionAnchors = LinkedHashMap<String, View>()
        fun anchoredSection(key: String, label: String): View = sec(label).also {
            if (!sectionAnchors.containsKey(key)) sectionAnchors[key] = it
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(1), 0, dp(3), dp(18))
            addView(anchoredSection("turbo", "OPTIMIZE"))
            addView(row(
                cell("ram", "Bersih", false, onLong = { Engine.ram(me, true) }) { Engine.ram(me, false) },
                cell("cache", "Cache", false) { Engine.cache() },
                cell("cool", "Dingin", false) { Engine.pendingin(me) },
                cell("net", "Wi-Fi", true) { Engine.net(it) }))
            addView(sec("GAME"))
            addView(row(
                cell("dnd", "Notif", true) { Engine.dnd(it) },
                cell("hp", hpName, false) { Engine.opsiHp(me) },
                cell("hdr", "HDR", true) { Engine.grafik(me, if (it) "Bagus Banget" else "Standar") },
                cell("pix", "Kotak", true) {
                    val next = if (it) selectedPixelLevel.coerceAtLeast(1) else 0
                    if (!Engine.applyGraphicsLevel(me, next)) {
                        if (Engine.graphicsEnabled(me)) on.add("pix") else on.remove("pix")
                        style("pix")
                    } else {
                        selectedPixelLevel = next
                        refreshPixelLevelButtons()
                    }
                }))
            addView(txt("PIXEL TEXTURE • OFF / LEVEL 1–4", 7.5f, SILV, true).apply { setPadding(dp(3), dp(5), 0, 0) })
            addView(pixelLevelChooser())
            addView(anchoredSection("tools", "ALAT"))
            addView(row(
                cell("rot", "Rotasi", true) {
                    Engine.run("Kunci rotasi", "settings put system accelerometer_rotation ${if (it) 0 else 1}") },
                cell("shot", "Shot", false) { shot() },
                cell("openfiles", "File", false) { openFiles() },
                cell("monitor", "Monitor", true) { showMonitor(it) }))
            addView(row(
                cell("auto", "Auto FPS", true) { FramePacer.setEnabled(me, it) }))

            // Compact, tabbed game assistant: profile, title-specific guide search and direct downloads.
            addView(anchoredSection("assistant", "TOOLS PEMBANTU • GAME GUIDE"))
            val assistantCard = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3); bottomMargin = dp(4) }
                setPadding(dp(6), dp(5), dp(6), dp(5))
                background = grad(12, 0x2B303741, 0x17191D24).apply { setStroke(dp(1), 0x44FFFFFF) }
            }
            val assistantGame = txt("GAME AKTIF • MEMINDAI...", 8f, LIGHT, true).apply { maxLines = 2; setPadding(0, 0, 0, dp(2)) }
            val assistantStatus = txt("Scan game untuk menyusun panduan khusus judul ini.", 7f, DIM).apply { maxLines = 2; setPadding(0, dp(1), 0, dp(3)) }
            fun assistantField(hintText: String): EditText = EditText(me).apply {
                hint = hintText
                setSingleLine(true)
                textSize = 8.5f
                setTextColor(Color.WHITE)
                setHintTextColor(DIM)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                background = grad(7, 0x22FFFFFF, 0x11000000).apply { setStroke(dp(1), 0x44FFFFFF) }
                setPadding(dp(7), 0, dp(7), 0)
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(3) }
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
            }
            val assistantTopic = assistantField("Cari karakter, item, quest, build, map...")
            val assistantDownloadUrl = assistantField("Tautan HTTPS langsung ke file...").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            }
            fun assistantAction(label: String, action: () -> Unit): TextView = txt(label, 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(7, 0x443C424C, 0x2221262D).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(0, dp(28), 1f).apply { topMargin = dp(3); leftMargin = dp(2); rightMargin = dp(2) }
                setOnClickListener { pop(); action() }
            }
            fun refreshAssistantGame(): Pair<String, String> {
                val active = updateForegroundPackage(force = true).takeUnless { it == packageName }.orEmpty()
                val label = if (active.isBlank()) "Belum ada game di depan" else try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(active, 0)).toString()
                } catch (_: Throwable) { active }
                assistantGame.text = "GAME AKTIF • $label"
                return label to active
            }
            val profilePanel = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL }
            val guidePanel = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val downloadPanel = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val assistantPanelContent = FrameLayout(me).apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
                addView(profilePanel, FrameLayout.LayoutParams(-1, -2))
                addView(guidePanel, FrameLayout.LayoutParams(-1, -2))
                addView(downloadPanel, FrameLayout.LayoutParams(-1, -2))
            }
            val guideResults = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(2), 0, 0) }
            val assistantTabButtons = LinkedHashMap<String, TextView>()
            fun selectAssistantTab(key: String) {
                profilePanel.visibility = if (key == "profile") View.VISIBLE else View.GONE
                guidePanel.visibility = if (key == "guide") View.VISIBLE else View.GONE
                downloadPanel.visibility = if (key == "download") View.VISIBLE else View.GONE
                assistantTabButtons.forEach { (tab, button) ->
                    val selected = tab == key
                    button.background = if (selected) grad(7, ROG_RED, 0xFF704319.toInt()) else grad(7, 0x22383D46, 0x11191D24)
                    button.setTextColor(if (selected) Color.WHITE else DIM)
                }
            }
            val assistantTabs = LinearLayout(me).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(2), dp(2), dp(2), dp(2))
                background = grad(9, 0x33292D34, 0x2214161B)
            }
            listOf("PROFILE" to "profile", "PANDUAN" to "guide", "DOWNLOAD" to "download").forEach { (label, key) ->
                val button = txt(label, 7f, DIM, true).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, dp(27), 1f).apply { leftMargin = dp(1); rightMargin = dp(1) }
                    setOnClickListener { selectAssistantTab(key) }
                }
                assistantTabButtons[key] = button
                assistantTabs.addView(button)
            }
            val tipResults = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(2), 0, 0) }
            val quickTopics = HorizontalScrollView(me).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(2) }
            }
            val quickTopicRow = LinearLayout(me).apply { orientation = LinearLayout.HORIZONTAL }
            quickTopics.addView(quickTopicRow)
            fun runAssistantGuideSearch(rawTopic: String) {
                val (gameName, activePackage) = refreshAssistantGame()
                val topic = rawTopic.trim().ifBlank { "panduan pemula dan tips" }
                if (activePackage.isBlank()) {
                    assistantStatus.text = "Game belum terdeteksi • aktifkan Usage Access dan buka game."
                } else {
                    assistantStatus.text = "Mencari $topic untuk $gameName di dalam aplikasi..."
                    guideResults.removeAllViews()
                    UniversalGameAssistant.search(gameName, topic) { entries, error ->
                        if (error != null) assistantStatus.text = "Pencarian • $error"
                        else {
                            assistantStatus.text = "${entries.orEmpty().size} artikel cocok • sumber ${entries.orEmpty().firstOrNull()?.source ?: "wiki"}"
                            guideResults.removeAllViews()
                            entries.orEmpty().take(3).forEach { entry ->
                                guideResults.addView(LinearLayout(me).apply {
                                    orientation = LinearLayout.VERTICAL
                                    background = grad(7, 0x222E333B, 0x11191C22)
                                    setPadding(dp(6), dp(5), dp(6), dp(5))
                                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) }
                                    addView(txt(entry.title, 7f, LIGHT, true).apply { maxLines = 2 })
                                    addView(txt(entry.extract, 6.4f, DIM).apply { maxLines = 4; setPadding(0, dp(2), 0, 0) })
                                    addView(txt("SUMBER • ${entry.source}", 6f, SILV, true).apply { setPadding(0, dp(2), 0, 0) })
                                })
                            }
                        }
                    }
                }
                finishPanelEditing(assistantTopic)
            }
            fun renderAssistantTips(gameName: String, pkg: String) {
                tipResults.removeAllViews()
                UniversalGameAssistant.tips(gameName, pkg).take(2).forEachIndexed { index, tip ->
                    tipResults.addView(LinearLayout(me).apply {
                        orientation = LinearLayout.VERTICAL
                        background = grad(7, 0x222E333B, 0x11191C22)
                        setPadding(dp(6), dp(4), dp(6), dp(4))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
                        addView(txt("${index + 1}. ${tip.title}", 7f, LIGHT, true))
                        addView(txt(tip.detail, 6.4f, DIM).apply { maxLines = 2; setPadding(0, dp(1), 0, 0) })
                    })
                }
                quickTopicRow.removeAllViews()
                UniversalGameAssistant.topicSuggestions(gameName, pkg).take(6).forEach { topic ->
                    quickTopicRow.addView(txt(topic.uppercase(Locale.ROOT), 6.2f, LIGHT, true).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(7), dp(4), dp(7), dp(4))
                        background = grad(7, 0x333D4652, 0x22191F27)
                        layoutParams = LinearLayout.LayoutParams(-2, dp(25)).apply { rightMargin = dp(4) }
                        setOnClickListener {
                            assistantTopic.setText(topic)
                            selectAssistantTab("guide")
                            runAssistantGuideSearch(topic)
                        }
                    })
                }
            }
            val scanButton = assistantAction("SCAN / REBUILD", {
                val (gameName, activePackage) = refreshAssistantGame()
                if (activePackage.isBlank()) assistantStatus.text = "Belum ada game aktif • perlu izin Usage Access."
                else {
                    assistantStatus.text = "Scan Lu Sudah Siap Bang • REBUILD $gameName"
                    renderAssistantTips(gameName, activePackage)
                    tipResults.alpha = 0f; tipResults.translationY = dp(5).toFloat()
                    tipResults.animate().alpha(1f).translationY(0f).setDuration(280).start()
                }
            })
            val openGuideButton = assistantAction("BUKA PANDUAN", {
                val (gameName, activePackage) = refreshAssistantGame()
                if (activePackage.isBlank()) assistantStatus.text = "Buka game dulu atau aktifkan Usage Access."
                else {
                    val topic = UniversalGameAssistant.topicSuggestions(gameName, activePackage).firstOrNull().orEmpty()
                    assistantTopic.setText(topic)
                    selectAssistantTab("guide")
                    runAssistantGuideSearch(topic)
                }
            })
            profilePanel.addView(row(scanButton, openGuideButton))
            profilePanel.addView(quickTopics)
            profilePanel.addView(tipResults)

            val guideSearchButton = assistantAction("CARI PANDUAN UNTUK GAME INI", {
                runAssistantGuideSearch(assistantTopic.text.toString())
            })
            guidePanel.addView(assistantTopic)
            guidePanel.addView(guideSearchButton)
            guidePanel.addView(guideResults)

            val pasteLinkButton = assistantAction("TEMPEL LINK", {
                try {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = clipboard.primaryClip
                    val pasted = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(me).toString().trim() else ""
                    if (pasted.startsWith("https://", ignoreCase = true)) {
                        assistantDownloadUrl.setText(pasted)
                        assistantStatus.text = "Link HTTPS siap diunduh ke File Center."
                    } else assistantStatus.text = "Clipboard belum berisi tautan HTTPS."
                } catch (t: Throwable) { assistantStatus.text = "Clipboard tidak tersedia: ${t.message}" }
            })
            val downloadButton = assistantAction("DOWNLOAD", {
                val link = assistantDownloadUrl.text.toString().trim()
                if (link.isBlank()) assistantStatus.text = "Tempel tautan HTTPS langsung ke file."
                else {
                    assistantStatus.text = "Mengunduh ke File Center..."
                    downloadButtonProgress(assistantStatus, link)
                }
                finishPanelEditing(assistantDownloadUrl)
            })
            val fileCenterButton = assistantAction("FILE PICKER", {
                // Android owns the document picker; no Game Turbo Activity is launched.
                openFiles()
                assistantStatus.text = "Pemilih berkas Android dibuka."
            })
            val assistantResourceQuery = assistantField("Minecraft Java: mod, shader, pack...")
            val assistantResourceType = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item, listOf("mod", "shader", "resourcepack", "modpack"))
                layoutParams = LinearLayout.LayoutParams(0, dp(31), 1f).apply { topMargin = dp(2) }
            }
            val assistantResourceResults = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(2), 0, 0) }
            val resourceSearchButton = assistantAction("CARI RESOURCE", {
                val (gameName, activePackage) = refreshAssistantGame()
                val isMinecraft = (gameName + " " + activePackage).contains("minecraft", ignoreCase = true) ||
                    (gameName + " " + activePackage).contains("pojav", ignoreCase = true) ||
                    (gameName + " " + activePackage).contains("zalith", ignoreCase = true)
                val query = assistantResourceQuery.text.toString().trim()
                val type = assistantResourceType.selectedItem?.toString() ?: "mod"
                if (!isMinecraft) assistantStatus.text = "Katalog ini khusus resource Minecraft Java. Game lain gunakan URL file tepercaya."
                else if (query.isBlank()) assistantStatus.text = "Masukkan nama mod, shader, resource pack, atau modpack."
                else {
                    assistantStatus.text = "Mencari katalog resource..."
                    assistantResourceResults.removeAllViews()
                    ModrinthClient.search(query, type) { projects, error ->
                        if (error != null) assistantStatus.text = "Pencarian resource gagal • $error"
                        else {
                            val hits = projects.orEmpty()
                            assistantStatus.text = "${hits.size} resource ditemukan • unduh tanpa browser"
                            assistantResourceResults.removeAllViews()
                            hits.take(5).forEach { project ->
                                assistantResourceResults.addView(LinearLayout(me).apply {
                                    orientation = LinearLayout.VERTICAL
                                    background = grad(7, 0x222E333B, 0x11191C22)
                                    setPadding(dp(6), dp(4), dp(6), dp(4))
                                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
                                    addView(txt(project.title, 7f, LIGHT, true).apply { maxLines = 2 })
                                    addView(txt("${project.author} • ${project.downloads} unduhan", 6.2f, DIM))
                                    addView(txt(project.summary, 6.2f, DIM).apply { maxLines = 2; setPadding(0, dp(1), 0, 0) })
                                    addView(txt("↓ SIMPAN KE FILE CENTER", 6.5f, SILV, true).apply {
                                        gravity = Gravity.CENTER
                                        background = grad(6, 0x443C424C, 0x2221262D)
                                        setPadding(dp(4), dp(5), dp(4), dp(5))
                                        setOnClickListener { view ->
                                            view.pop()
                                            assistantStatus.text = "Download ${project.title} dimulai..."
                                            ModrinthClient.download(project, onProgress = { copied, total ->
                                                assistantStatus.text = if (total > 0L) "${project.title} • ${(copied * 100L / total).coerceIn(0, 100)}% • ${copied / 1024L} KB"
                                                else "${project.title} • ${copied / 1024L} KB"
                                            }, callback = { file, downloadError ->
                                                assistantStatus.text = if (file != null) "Tersimpan • ${file.name}" else "Download gagal • $downloadError"
                                            })
                                        }
                                    })
                                })
                            }
                        }
                    }
                }
                finishPanelEditing(assistantResourceQuery)
            })
            downloadPanel.addView(assistantDownloadUrl)
            downloadPanel.addView(row(pasteLinkButton, downloadButton, fileCenterButton))
            downloadPanel.addView(txt("KATALOG RESOURCE • MINECRAFT JAVA", 6.6f, SILV, true).apply { setPadding(dp(1), dp(5), 0, 0) })
            downloadPanel.addView(row(assistantResourceType, resourceSearchButton))
            downloadPanel.addView(assistantResourceQuery)
            downloadPanel.addView(assistantResourceResults)

            assistantCard.addView(assistantGame)
            assistantCard.addView(assistantStatus)
            assistantCard.addView(row(
                assistantAction("PAS-KAN KEYS") { startPasKan() },
                assistantAction("MAKRO ＋") { addMacroPad() },
                assistantAction("BERSIH RAM") { Engine.ram(me, false) },
                assistantAction("SHOT") { shot() }
            ))
            assistantCard.addView(assistantTabs)
            assistantCard.addView(assistantPanelContent)
            addView(assistantCard)
            selectAssistantTab("profile")
            refreshAssistantGame()

            addView(anchoredSection("mouse", "MOUSE • VIRTUAL MOUSE / CURSOR"))
            addView(row(
                cell("vmouse", "Virtual Mouse", true) { enabled ->
                    Engine.prefs(me).edit().putBoolean("vmouse_enabled", enabled).apply()
                    if (enabled) { ensurePointer(); Engine.say("Virtual Mouse aktif • seret ikon mouse untuk memindahkan pointer") }
                    else { removePointer(); Engine.say("Virtual Mouse dimatikan") }
                },
                cell("cursor", "Cursor", true) { enabled ->
                    Engine.prefs(me).edit().putBoolean("cursor_enabled", enabled).apply()
                    if (enabled) { ensureCursor(); syncCursorPosition(); Engine.say("Cursor aktif • mengikuti touchpad di menu MOUSE") }
                    else { removeCursor(); Engine.say("Cursor disembunyikan") }
                    refreshTouchFollow()
                },
                chipCell("Ikut jari", if (Engine.prefs(me).getBoolean("cursor_follow_touch", false)) "ON" else "OFF") { t ->
                    val next = !Engine.prefs(me).getBoolean("cursor_follow_touch", false)
                    Engine.prefs(me).edit().putBoolean("cursor_follow_touch", next).apply()
                    t.text = if (next) "ON" else "OFF"
                    Engine.say(if (!next) "Cursor ikut jari dimatikan" else if (on.contains("cursor")) "Cursor ikut jari aktif • panah mengikuti sentuhanmu" else "Nyalakan ikon Cursor dulu supaya panahnya muncul")
                    refreshTouchFollow()
                }))
            addView(howTo("CURSOR", listOf(
                "Nyalakan ikon Cursor → panah putih muncul di layar.",
                "Nyalakan Ikut jari → panah mengikuti jarimu di layar mana pun, termasuk di dalam game. Butuh Shizuku aktif.",
                "Jari diangkat, panah tetap di titik terakhir. Tombol klik di bawah mengklik di titik itu.",
                "Mau manual? Matikan Ikut jari, lalu gerakkan lewat kotak GERAKKAN CURSOR atau seret ikon Virtual Mouse."
            )))
            addView(txt("Dari Imzyy: Ikut jari membaca posisi sentuhan layar lewat Shizuku, jadi panah bisa mengikuti jarimu di game tanpa menghalangi sentuhan. Tanpa Ikut jari, pakai touchpad di bawah atau seret ikon Mouse.", 7f, DIM).apply { maxLines = 3; setPadding(dp(2), dp(3), 0, 0) })
            val pad = FrameLayout(me).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(56), 1.25f).apply { topMargin = dp(4); rightMargin = dp(5) }
                background = grad(14, 0x332F333A, 0x221B1D21).apply { setStroke(dp(1), 0x66FFFFFF) }
                addView(txt("GERAKKAN CURSOR / MOUSE", 8.5f, LIGHT, true).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER })
                var lastX = 0f; var lastY = 0f
                setOnTouchListener { _, e ->
                    when (e.action) {
                        MotionEvent.ACTION_DOWN -> { lastX = e.rawX; lastY = e.rawY; true }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = e.rawX - lastX; val dy = e.rawY - lastY
                            lastX = e.rawX; lastY = e.rawY
                            if (on.contains("vmouse") || on.contains("cursor")) {
                                val speed = Engine.prefs(me).getFloat("mouse_speed", 1f).coerceIn(0.5f, 2.5f) * 2.2f
                                val oldX = mouseX; val oldY = mouseY
                                movePointer(dx * speed, dy * speed)
                                val now = SystemClock.uptimeMillis()
                                if (on.contains("vmouse") && now - lastMouseDispatch >= 105 && (oldX != mouseX || oldY != mouseY)) {
                                    val sx = oldX.coerceAtLeast(0); val sy = oldY.coerceAtLeast(0)
                                    val ex = mouseX; val ey = mouseY
                                    lastMouseDispatch = now
                                    injectMouse("input mouse swipe $sx $sy $ex $ey 85")
                                }
                            }
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                        else -> true
                    }
                }
            }
            val mouseButtons = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply { topMargin = dp(4) }
                fun key(label: String, action: () -> Unit) {
                    addView(txt(label, 10f, Color.WHITE, true).apply {
                        gravity = Gravity.CENTER; background = grad(10, 0x332F333A, 0x221B1D21).apply { setStroke(dp(1), 0x55FFFFFF) }
                        layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(2) }
                        setOnClickListener { pop(); action() }
                    })
                }
                key("KLIK") { injectMouse(mousePrimaryCommand()) }
                key("TAHAN") { injectMouse("input mouse swipe $mouseX $mouseY $mouseX $mouseY 650") }
            }
            addView(row(pad, mouseButtons))
            addView(txt("Dari Imzyy: Cursor bisa aktif sendiri. Matikan tombol Mouse untuk mode cursor-only; gerakkan touchpad ini untuk menggeser kursor tanpa mengirim klik atau swipe ke game.", 7f, DIM).apply { maxLines = 3; setPadding(dp(2), dp(3), dp(2), 0) })
            addView(sec("SCROLL • NAIK / TURUN"))
            addView(row(
                chipCell("Scroll atas", "↑") { injectMouse("input mouse scroll $mouseX $mouseY --axis VSCROLL,2") },
                chipCell("Scroll bawah", "↓") { injectMouse("input mouse scroll $mouseX $mouseY --axis VSCROLL,-2") }))
            addView(sec("AKSI POINTER • TAP / DOUBLE / TAHAN"))
            addView(row(
                chipCell("Mode klik", listOf("TAP", "DOUBLE", "TAHAN")[Engine.prefs(me).getInt("mouse_primary_action", 0).coerceIn(0, 2)]) { t ->
                    val next = (Engine.prefs(me).getInt("mouse_primary_action", 0) + 1) % 3
                    Engine.prefs(me).edit().putInt("mouse_primary_action", next).apply()
                    t.text = listOf("TAP", "DOUBLE", "TAHAN")[next]
                },
                chipCell("Speed mouse", "${Engine.prefs(me).getFloat("mouse_speed", 1f)}x") { t ->
                    val speeds = listOf(0.5f, 1f, 1.5f, 2f, 2.5f)
                    val current = Engine.prefs(me).getFloat("mouse_speed", 1f)
                    val next = speeds[(speeds.indexOf(current).coerceAtLeast(0) + 1) % speeds.size]
                    Engine.prefs(me).edit().putFloat("mouse_speed", next).apply(); t.text = "${next}x"
                }))
            addView(sec("INPUT & AUDIO TOMBOL"))
            addView(row(
                chipCell("Suara tombol", if (Engine.prefs(me).getBoolean("key_sounds_enabled", true)) "ON" else "OFF") { t ->
                    val next = !Engine.prefs(me).getBoolean("key_sounds_enabled", true)
                    Engine.prefs(me).edit().putBoolean("key_sounds_enabled", next).apply(); t.text = if (next) "ON" else "OFF"
                },
                chipCell("Keyboard fisik", listOf("OFF", "GAME", "SEMUA")[Engine.prefs(me).getInt("phys_kbd_mode", 1).coerceIn(0, 2)]) { t ->
                    val next = (Engine.prefs(me).getInt("phys_kbd_mode", 1) + 1) % 3
                    Engine.prefs(me).edit().putInt("phys_kbd_mode", next).apply()
                    t.text = listOf("OFF", "GAME", "SEMUA")[next]
                    Engine.say(when (next) { 0 -> "Keyboard fisik: OFF"; 1 -> "Keyboard fisik: hanya mapping terikat game"; else -> "Keyboard fisik: semua mapping aktif di app mana pun" })
                }))
            addView(sec("TOMBOL LAYAR & PAPAN KEY"))
            addView(row(
                chipCell("Tombol layar", if (Engine.prefs(me).getInt("key_hold_style", 0) == 1) "TAHAN" else "TOGGLE") { t ->
                    val next = if (Engine.prefs(me).getInt("key_hold_style", 0) == 1) 0 else 1
                    Engine.prefs(me).edit().putInt("key_hold_style", next).apply()
                    t.text = if (next == 1) "TAHAN" else "TOGGLE"
                    Engine.say(if (next == 1) "Tombol layar: TAHAN • ditekan = jalan, dilepas = berhenti (kayak keyboard PC)" else "Tombol layar: TOGGLE • ketuk sekali untuk tahan, ketuk lagi untuk lepas")
                },
                chipCell("Papan tombol", if (Engine.prefs(me).getBoolean("pad_free", true)) "BEBAS" else "BAR") { t ->
                    val next = !Engine.prefs(me).getBoolean("pad_free", true)
                    val ed = Engine.prefs(me).edit().putBoolean("pad_free", next)
                    if (next) ed.putInt("key_hold_style", 1)
                    ed.apply()
                    t.text = if (next) "BEBAS" else "BAR"
                    externalBarSignature = ""; syncExternalControls()
                    Engine.say(if (next) "Papan tombol BEBAS • tiap tombol jadi jendela sendiri, tekan ATUR di strip untuk menggeser • gaya TAHAN aktif" else "Papan tombol BAR • semua tombol di satu bar geser")
                }))
            addView(sec("TAMPILAN TOMBOL"))
            addView(row(
                chipCell("Ukuran tombol", "${Engine.prefs(me).getInt("pad_size_dp", 54)} dp") { t ->
                    val sizes = listOf(40, 48, 54, 62, 70)
                    val cur = Engine.prefs(me).getInt("pad_size_dp", 54)
                    val next = sizes[(sizes.indexOf(cur).let { if (it < 0) 2 else it } + 1) % sizes.size]
                    Engine.prefs(me).edit().putInt("pad_size_dp", next).apply()
                    t.text = "$next dp"
                    externalBarSignature = ""; syncExternalControls()
                },
                chipCell("Transparan", "${Engine.prefs(me).getInt("pad_alpha", 85)}%") { t ->
                    val levels = listOf(100, 85, 65, 45)
                    val cur = Engine.prefs(me).getInt("pad_alpha", 85)
                    val next = levels[(levels.indexOf(cur).let { if (it < 0) 1 else it } + 1) % levels.size]
                    Engine.prefs(me).edit().putInt("pad_alpha", next).apply(); t.text = "$next%"
                    externalBarSignature = ""; syncExternalControls()
                }))
            addView(txt("TAP = klik sekali  •  DOUBLE = klik dua kali  •  TAHAN = tahan klik  •  SCROLL = gulir  •  KEY = input keyboard", 7.2f, LIGHT).apply {
                maxLines = 4; setPadding(dp(3), dp(4), dp(3), dp(2))
            })
            addView(howTo("MOUSE • BACA MODE INPUT", listOf(
                "TAP = klik satu kali. DOUBLE = klik dua kali. TAHAN = tahan klik sampai aksi dilepas.",
                "SCROLL atas/bawah menggeser halaman atau daftar game. Speed Mouse mengubah kecepatan gerak pointer.",
                "KEYBOARD fisik OFF = nonaktif, GAME = hanya mapping game aktif, SEMUA = mapping berlaku di aplikasi lain juga.",
                "Tombol layar TOGGLE = ketuk untuk tahan/lepas. TAHAN = tombol bekerja hanya selama ditekan.",
                "Papan tombol BEBAS membuat setiap tombol dapat dipindah sendiri; BAR menyatukan tombol dalam satu strip."
            )))
            addView(anchoredSection("keys", "PC KEYS • CUSTOM GAME CONTROL"))
            addView(txt("METODE INPUT: KEYBOARD EVENT • TOUCH TAP • TOUCH HOLD • JOYSTICK • SWIPE • DRAG", 7f, LIGHT, true).apply {
                maxLines = 3; setPadding(dp(2), dp(3), dp(2), dp(3))
            })
            addView(howTo("PC KEYS", listOf(
                "Isi NAMA tombol dan KODE key. Contoh: SPACE, C+V, W.",
                "Pilih metode: KEYBOARD EVENT (game yang menerima keyboard), TOUCH TAP, TOUCH HOLD, JOYSTICK HOLD (WASD), TOUCH SWIPE, atau TOUCH DRAG.",
                "Mode TOUCH / JOYSTICK: nyalakan TOUCH ENGINE (izin Aksesibilitas), tekan ◎ PILIH TITIK DI LAYAR GAME, lalu ketuk posisi tombol di game.",
                "SIMPAN, lalu tekan ＋ LUAR supaya tombolnya muncul di layar game. Pilih GAME INI SAJA kalau mau per game.",
                "Punya keyboard fisik? Colok, set chip Keyboard fisik = GAME. Tombol yang sudah kamu mapping langsung jalan, W/A/S/D jadi joystick.",
                "Chip Tombol layar: TOGGLE = ketuk sekali tahan, ketuk lagi lepas. TAHAN = kayak keyboard PC, ditekan jalan, dilepas berhenti. W+D dari dua tombol digabung jadi satu jari joystick diagonal."
            )))
            addView(sec("1 • NAMA TOMBOL & KODE KEY"))
            val keyNameField = EditText(me).apply {
                hint = "Nama tombol • contoh: Lompat"; setSingleLine(true); textSize = 9f
                setTextColor(Color.WHITE); setHintTextColor(DIM); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                background = grad(8, 0x22FFFFFF, 0x11000000).apply { setStroke(dp(1), 0x33FFFFFF) }
                setPadding(dp(7), dp(2), dp(7), dp(2)); layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) }
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
            }
            val keySpecField = EditText(me).apply {
                hint = "SPACE / C+V / W+A+S+D"; setSingleLine(true); textSize = 9f
                setTextColor(Color.WHITE); setHintTextColor(DIM); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                background = grad(8, 0x22FFFFFF, 0x11000000).apply { setStroke(dp(1), 0x33FFFFFF) }
                setPadding(dp(7), dp(2), dp(7), dp(2)); layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
            }
            val keyModeNames = arrayOf("KEYBOARD EVENT", "TOUCH TAP", "TOUCH HOLD", "JOYSTICK HOLD", "TOUCH SWIPE", "TOUCH DRAG")
            val keyModeValues = listOf("KEY", "TAP", "HOLD", "JOYSTICK", "SWIPE", "DRAG")
            val keyModeSpinner = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item, keyModeNames)
                layoutParams = LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(3) }
                prompt = "PILIH METODE INPUT"
            }
            fun coordinateField(hintText: String) = EditText(me).apply {
                hint = hintText; setSingleLine(true); textSize = 8.5f
                inputType = InputType.TYPE_CLASS_NUMBER
                setTextColor(Color.WHITE); setHintTextColor(DIM)
                background = grad(8, 0x22FFFFFF, 0x11000000).apply { setStroke(dp(1), 0x33FFFFFF) }
                setPadding(dp(7), dp(2), dp(7), dp(2))
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(4) }
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
            }
            val touchXField = coordinateField("X awal px")
            val touchYField = coordinateField("Y awal px")
            val touchX2Field = coordinateField("X arah px")
            val touchY2Field = coordinateField("Y arah px")
            val touchDurationField = coordinateField("Durasi ms").apply { setText("650") }
            val touchPointRow = row(touchXField, touchYField)
            val touchEndPointRow = row(touchX2Field, touchY2Field)
            val touchDurationRow = row(touchDurationField, View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            val touchModeHelp = txt(
                "Dari Imzyy: untuk JOYSTICK, isi kode W=MAJU, A=KIRI, S=MUNDUR, D=KANAN (W+A untuk diagonal). Cukup kalibrasi SATU TITIK di tengah joystick; arah dihitung otomatis. Angka JARAK mengatur seberapa jauh joystick digeser. TOUCH TAP untuk ketuk, TOUCH HOLD untuk tahan tombol HUD, TOUCH SWIPE untuk sapuan dan TOUCH DRAG untuk sentuh-tahan-gerak-lepas. KEYBOARD EVENT hanya untuk game yang menerima keyboard. Colok keyboard fisik (USB/Bluetooth): tombol yang dimapping TAP/HOLD/JOYSTICK/SWIPE/DRAG otomatis jalan, W/A/S/D fisik jadi joystick, tahan tombol = tahan layar. Atur lewat chip Keyboard fisik.",
                6.9f, DIM
            ).apply { maxLines = 8; setPadding(dp(2), dp(3), dp(2), dp(2)) }
            val joystickDirectionHint = txt("W ↑ MAJU  •  A ← KIRI  •  S ↓ MUNDUR  •  D → KANAN", 7f, 0xFF9BE5AE.toInt(), true).apply {
                gravity = Gravity.CENTER; setPadding(dp(2), dp(3), dp(2), dp(2)); visibility = View.GONE
            }
            val calibrateTouchButton = txt("◎ PILIH TITIK DI LAYAR GAME", 7.5f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(2) }
            }
            val touchEngineButton = txt(
                if (TouchControlAccessibilityService.current != null || TouchControlAccessibilityService.isEnabled(me)) "TOUCH ENGINE: AKTIF ✓" else "AKTIFKAN TOUCH ENGINE • IZIN AKSESIBILITAS",
                7.2f, Color.WHITE, true
            ).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x332F3944, 0x17171E24).apply { setStroke(dp(1), 0x556C9FC5) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(2) }
                setOnClickListener {
                    TouchControlAccessibilityService.openSettings(me)
                    Engine.say("Aktifkan Kosmik TurboX • Game Touch Controls di Aksesibilitas Android. Izin Shizuku saja tidak mengaktifkan Touch Engine.")
                }
            }
            val testTouchButton = txt("▶ TEST KONTROL", 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x332C4538, 0x171A201D).apply { setStroke(dp(1), 0x5577DD99) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(2) }
            }
            fun currentKeyMode(): String = keyModeValues.getOrElse(keyModeSpinner.selectedItemPosition) { "KEY" }
            fun updateTouchForm() {
                val mode = currentKeyMode()
                val touch = mode != "KEY"
                val vectorJoystick = mode == "JOYSTICK" && joystickVector(keySpecField.text.toString()) != null
                if (vectorJoystick && touchXField.text.isNullOrBlank() && touchYField.text.isNullOrBlank()) {
                    val active = updateForegroundPackage().takeUnless { it == packageName }.orEmpty()
                    val suffix = active.ifBlank { "global" }
                    val prefs = Engine.prefs(me)
                    val centerX = prefs.getInt("pc_joystick_center_${suffix}_x", 0)
                    val centerY = prefs.getInt("pc_joystick_center_${suffix}_y", 0)
                    if (centerX > 0 || centerY > 0) {
                        touchXField.setText(centerX.toString())
                        touchYField.setText(centerY.toString())
                    }
                }
                touchPointRow.visibility = if (touch) View.VISIBLE else View.GONE
                // Directional joystick mappings need only the center; W/A/S/D supplies the vector.
                touchEndPointRow.visibility = if (mode == "SWIPE" || mode == "DRAG" || (mode == "JOYSTICK" && !vectorJoystick)) View.VISIBLE else View.GONE
                touchDurationRow.visibility = if (mode == "SWIPE" || mode == "DRAG" || mode == "HOLD" || mode == "JOYSTICK") View.VISIBLE else View.GONE
                touchDurationField.hint = if (vectorJoystick) "Jarak joystick px (80-180)" else "Durasi ms"
                if (vectorJoystick && (touchDurationField.text.toString().toIntOrNull() ?: 0) !in 80..180) {
                    touchDurationField.setText("88")
                }
                joystickDirectionHint.visibility = if (vectorJoystick) View.VISIBLE else View.GONE
                val directionText = when (keySpecField.text.toString().uppercase().replace(" ", "")) {
                    "W" -> "W ↑ MAJU / ATAS"
                    "A" -> "A ← KIRI"
                    "S" -> "S ↓ MUNDUR / BAWAH"
                    "D" -> "D → KANAN"
                    "W+A", "A+W" -> "W+A ↖ DIAGONAL KIRI-ATAS"
                    "W+D", "D+W" -> "W+D ↗ DIAGONAL KANAN-ATAS"
                    "S+A", "A+S" -> "S+A ↙ DIAGONAL KIRI-BAWAH"
                    "S+D", "D+S" -> "S+D ↘ DIAGONAL KANAN-BAWAH"
                    else -> "Arah joystick dari kode W/A/S/D"
                }
                joystickDirectionHint.text = directionText + " • kalibrasi pusat sekali"
                touchModeHelp.visibility = if (touch) View.VISIBLE else View.GONE
                calibrateTouchButton.visibility = if (touch) View.VISIBLE else View.GONE
                touchEngineButton.visibility = if (touch) View.VISIBLE else View.GONE
                testTouchButton.visibility = if (touch) View.VISIBLE else View.GONE
                keySpecField.hint = if (mode == "JOYSTICK") "W / A / S / D / W+A" else if (touch) "Nama key opsional: SPACE / E" else "SPACE / C+V / W+A+S+D"
            }
            keyModeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { updateTouchForm() }
            }
            keySpecField.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { updateTouchForm() }
                override fun afterTextChanged(s: Editable?) {}
            })
            calibrateTouchButton.setOnClickListener {
                if (currentKeyMode() == "KEY") Engine.say("Pilih mode TOUCH dulu") else {
                    val mode = currentKeyMode()
                    val twoPoints = mode == "SWIPE" || mode == "DRAG" || (mode == "JOYSTICK" && joystickVector(keySpecField.text.toString()) == null)
                    startTouchCalibration(twoPoints) { x, y, x2, y2 ->
                        touchXField.setText(x.toString()); touchYField.setText(y.toString())
                        touchX2Field.setText(x2.toString()); touchY2Field.setText(y2.toString())
                        if (mode == "JOYSTICK" && !twoPoints) {
                            val active = updateForegroundPackage(force = true).takeUnless { it == packageName }.orEmpty()
                            val suffix = active.ifBlank { "global" }
                            Engine.prefs(me).edit()
                                .putInt("pc_joystick_center_${suffix}_x", x)
                                .putInt("pc_joystick_center_${suffix}_y", y)
                                .apply()
                        }
                        Engine.say(if (mode == "JOYSTICK" && !twoPoints) "Pusat joystick tersimpan • W/A/S/D akan memakai titik ini dengan arah masing-masing" else "Titik tersimpan • X:$x Y:$y" + if (twoPoints) " → X:$x2 Y:$y2" else "")
                    }
                }
            }
            testTouchButton.setOnClickListener {
                val mode = currentKeyMode()
                val spec = keySpecField.text.toString().trim().uppercase().replace(" ", "")
                val temp = FloatingKeyControl(
                    keyNameField.text.toString().ifBlank { "TEST" }, spec, mode,
                    touchXField.text.toString().toIntOrNull() ?: 0,
                    touchYField.text.toString().toIntOrNull() ?: 0,
                    touchX2Field.text.toString().toIntOrNull() ?: 0,
                    touchY2Field.text.toString().toIntOrNull() ?: 0,
                    (touchDurationField.text.toString().toIntOrNull() ?: if (mode == "JOYSTICK") 88 else 650).let {
                        if (mode == "JOYSTICK" && joystickVector(spec) != null) it.coerceIn(80, 180) else it.coerceIn(80, 8_000)
                    }
                )
                if (!validFloatingKey(temp)) Engine.say("Mapping belum lengkap • kalibrasi titik dulu") else {
                    closePanelAction?.invoke()
                    h.postDelayed({ dispatchFloatingKey(temp) }, 280)
                    Engine.say("Test dimulai setelah sidebar ditutup • cek kontrol game")
                }
            }
            val savedKeyRows = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(3), 0, 0) }
            val pcQuickScope = targetScopeSpinner("pc_keys_quick_scope_v1513").apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(3) }
            }
            val pcGameProfileToggle = txt(
                if (Engine.prefs(me).getBoolean("pc_keys_current_game_only", false)) "PROFILE PACKAGE: GAME INI SAJA" else "TOUCH PROFILE: SEMUA GAME",
                7.2f, Color.WHITE, true
            ).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x332D333B, 0x11191E24).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(3) }
                setOnClickListener {
                    val next = !Engine.prefs(me).getBoolean("pc_keys_current_game_only", false)
                    if (next) {
                        val pkg = updateForegroundPackage(force = true).takeUnless { it == packageName }.orEmpty()
                        if (pkg.isBlank()) {
                            Engine.say("Buka game target dulu • jangan di layar Kosmik TurboX. Aktifkan Usage Access atau Touch Engine.")
                            return@setOnClickListener
                        }
                        pcQuickScope.setSelection(1)
                        Engine.prefs(me).edit().putBoolean("pc_keys_current_game_only", true).apply()
                        text = "PROFILE PACKAGE: ${pkg.take(24)}"
                        Engine.say("Profil PC Keys dikunci ke $pkg • semua mode KEY dan TOUCH ikut tersimpan per game")
                    } else {
                        Engine.prefs(me).edit().putBoolean("pc_keys_current_game_only", false).apply()
                        text = "TOUCH PROFILE: SEMUA GAME"
                        Engine.say("Profil package dimatikan • mapping baru dapat dipakai lintas game sesuai target")
                    }
                }
            }
            val bedrockPresetButton = txt("⚡ PRESET TOUCH JOYSTICK • MINECRAFT BEDROCK", 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(3) }
                setOnClickListener {
                    keyNameField.setText("JALAN")
                    keySpecField.setText("W")
                    keyModeSpinner.setSelection(keyModeValues.indexOf("JOYSTICK").coerceAtLeast(0))
                    touchXField.setText(""); touchYField.setText("")
                    touchX2Field.setText(""); touchY2Field.setText("")
                    touchDurationField.setText("88")
                    updateTouchForm()
                    pcQuickScope.setSelection(1)
                    Engine.say("Preset JALAN siap • aktifkan Touch Engine, kalibrasi SATU TITIK di tengah joystick. Kode W otomatis mengarah ke atas. SIMPAN lalu ＋ LUAR.")
                }
            }
            var editingKeyIndex = -1
            val keyPreviewBox = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(5), dp(5), dp(5), dp(5))
                background = grad(10, 0x332B3038, 0x11171B21).apply { setStroke(dp(1), 0x55FFFFFF) }
            }
            fun appendPreviewKey(token: String) {
                val current = keySpecField.text.toString().trim().uppercase().replace(" ", "")
                val next = when { current.isBlank() -> token; current.split("+").size >= 4 -> current; else -> "$current+$token" }
                keySpecField.setText(next)
                if (keyNameField.text.isNullOrBlank()) keyNameField.setText(when (token) { "SPACE" -> "Lompat"; "SHIFT" -> "Sneak"; "CTRL" -> "Sprint"; "LEFT_CLICK" -> "Attack"; "RIGHT_CLICK" -> "Use Item"; "W" -> "Maju"; "A" -> "Kiri"; "S" -> "Mundur"; "D" -> "Kanan"; else -> token })
            }
            fun keycapRow(tokens: List<Pair<String, String>>, rowNo: Int) {
                val line = LinearLayout(me).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                tokens.forEach { (label, token) ->
                    val cap = txt(label, 7.5f, Color.WHITE, true).apply {
                        gravity = Gravity.CENTER
                        background = grad(6, 0xFF363B44.toInt(), 0xFF1B1F25.toInt()).apply { setStroke(dp(1), 0x88FFFFFF.toInt()) }
                        layoutParams = LinearLayout.LayoutParams(if (token == "SPACE") dp(74) else dp(24), dp(27)).apply { rightMargin = dp(2); topMargin = dp(3) }
                        setOnClickListener { appendPreviewKey(token); Engine.say("Key $token masuk ke racikan tombol • simpan untuk dipakai") }
                    }
                    line.addView(cap)
                }
                keyPreviewBox.addView(line)
            }
            keyPreviewBox.addView(txt("PREVIEW CONTROL • MINECRAFT JAVA", 7.5f, SILV, true).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(2)) })
            keycapRow(listOf("Q" to "Q", "W" to "W", "E" to "E", "R" to "R", "T" to "T", "1" to "1", "2" to "2", "3" to "3"), 0)
            keycapRow(listOf("CTRL" to "CTRL", "A" to "A", "S" to "S", "D" to "D", "F" to "F", "G" to "G"), 1)
            keycapRow(listOf("SHIFT" to "SHIFT", "Z" to "Z", "X" to "X", "C" to "C", "V" to "V", "B" to "B"), 2)
            keycapRow(listOf("SPACE" to "SPACE", "LMB" to "LEFT_CLICK", "RMB" to "RIGHT_CLICK"), 3)
            val keyPreviewToggle = txt("TAP KEYCAP UNTUK SUSUN KOMBINASI • RESET SPEC", 7f, LIGHT, true).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(5), 0, dp(2))
                setOnClickListener { keySpecField.setText(""); Engine.say("Racikan key direset") }
            }
            keyPreviewBox.addView(keyPreviewToggle)
            pcKeyPreviewContainer = keyPreviewBox
            keyPreviewBox.visibility = if (Engine.prefs(me).getBoolean("pc_key_preview_enabled", true)) View.VISIBLE else View.GONE
            val savedControlsToggle = txt(if (Engine.prefs(me).getBoolean("pc_saved_controls_visible", true)) "SEMBUNYIKAN QUICK KEYS" else "TAMPILKAN QUICK KEYS", 7.5f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = grad(8, 0x332D333B, 0x11191E24).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(4) }
            }
            savedControlsToggle.setOnClickListener {
                val visible = !Engine.prefs(me).getBoolean("pc_saved_controls_visible", true)
                Engine.prefs(me).edit().putBoolean("pc_saved_controls_visible", visible).apply()
                savedKeyRows.visibility = if (visible) View.VISIBLE else View.GONE
                savedControlsToggle.text = if (visible) "SEMBUNYIKAN QUICK KEYS" else "TAMPILKAN QUICK KEYS"
            }
            val keyAppearanceToggle = txt(
                if (Engine.prefs(me).getBoolean("pc_keys_label_only", false)) "FRAME: HIDE • LABEL SAJA" else "FRAME: SHOW • KEYCAP",
                7.2f, Color.WHITE, true
            ).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x332D333B, 0x11191E24).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(3) }
                setOnClickListener {
                    val next = !Engine.prefs(me).getBoolean("pc_keys_label_only", false)
                    Engine.prefs(me).edit().putBoolean("pc_keys_label_only", next).apply()
                    text = if (next) "FRAME: HIDE • LABEL SAJA" else "FRAME: SHOW • KEYCAP"
                    externalBarSignature = ""; syncExternalControls()
                }
            }
            val hideAllPcKeysToggle = txt(
                if (Engine.prefs(me).getBoolean("pc_keys_all_hidden", false)) "HIDE ALL PC KEYS • OFF" else "HIDE ALL PC KEYS • ON",
                7.2f, Color.WHITE, true
            ).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x332D333B, 0x11191E24).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(3) }
                setOnClickListener {
                    val next = !Engine.prefs(me).getBoolean("pc_keys_all_hidden", false)
                    Engine.prefs(me).edit().putBoolean("pc_keys_all_hidden", next).apply()
                    text = if (next) "HIDE ALL PC KEYS • OFF" else "HIDE ALL PC KEYS • ON"
                    syncExternalControls()
                }
            }
            var refreshExternalOptions: (() -> Unit)? = null
            val saveKeyButton = txt("＋ SIMPAN & TAMPILKAN TOMBOL", 8f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = grad(9, 0x443B424C, 0x221C2027).apply { setStroke(dp(1), 0x77FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(35)).apply { topMargin = dp(3) }
            }
            fun renderSavedKeys() {
                savedKeyRows.removeAllViews()
                readFloatingKeys().forEachIndexed { index, control ->
                    val profileHint = control.profilePackage.takeIf { it.isNotBlank() }?.split('.')?.takeLast(2)?.joinToString(".")?.let { " • ${it.take(22)}" }.orEmpty()
                    val name = txt("${control.name}  •  ${control.mode} ${control.spec}$profileHint  ·  EDIT", 8f, Color.WHITE, true).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f); gravity = Gravity.CENTER_VERTICAL
                        setOnClickListener {
                            editingKeyIndex = index
                            keyNameField.setText(control.name)
                            keySpecField.setText(control.spec)
                            keyModeSpinner.setSelection(keyModeValues.indexOf(control.mode).coerceAtLeast(0), false)
                            touchXField.setText(control.x.toString()); touchYField.setText(control.y.toString())
                            touchX2Field.setText(control.x2.toString()); touchY2Field.setText(control.y2.toString())
                            touchDurationField.setText(control.duration.toString())
                            updateTouchForm()
                            saveKeyButton.text = "SIMPAN PERUBAHAN TOMBOL"
                            Engine.say("Mode edit ${control.name} • ubah nama atau kode lalu simpan")
                        }
                    }
                    val run = txt("▶", 9f, Color.WHITE, true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(8), dp(4), dp(8), dp(4))
                        background = grad(7, 0x333A4A3A, 0x22151F18).apply { setStroke(dp(1), 0x6677DD99) }
                        setOnClickListener { dispatchFloatingKey(control); clickTone(control.spec) }
                    }
                    val convertTouch = if (control.mode == "KEY" && control.spec.equals("W", true) && control.name.contains("JALAN", true)) {
                        txt("TOUCH", 6.8f, 0xFF9BE5AE.toInt(), true).apply {
                            gravity = Gravity.CENTER; setPadding(dp(5), dp(5), dp(5), dp(5))
                            background = grad(7, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                            setOnClickListener {
                                editingKeyIndex = index
                                keyNameField.setText(control.name); keySpecField.setText(control.spec)
                                keyModeSpinner.setSelection(keyModeValues.indexOf("JOYSTICK").coerceAtLeast(0))
                                touchXField.setText(""); touchYField.setText(""); touchX2Field.setText(""); touchY2Field.setText("")
                                updateTouchForm(); saveKeyButton.text = "SIMPAN MAPPING TOUCH"
                                Engine.say("JALAN diubah ke JOYSTICK HOLD • kalibrasi titik tengah sekali; kode W otomatis mengarah ke atas")
                            }
                        }
                    } else null
                    val addOutside = txt("＋ LUAR", 7.2f, Color.WHITE, true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(6), dp(5), dp(6), dp(5))
                        background = grad(7, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                        setOnClickListener {
                            val scope = selectedScope(pcQuickScope)
                            addExternalControlFromSection(ExternalControl("K", control.name, control.externalPayload(), scope), "PC Keys")
                        }
                    }
                    val delete = txt("HAPUS", 7.5f, 0xFFFFB7B7.toInt(), true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(8), dp(5), dp(8), dp(5))
                        background = grad(7, 0x332D1518, 0x22150D0F).apply { setStroke(dp(1), 0x66FF7777) }
                        setOnClickListener {
                            val next = readFloatingKeys(); if (index in next.indices) next.removeAt(index)
                            val externalBefore = readExternalControls()
                            val keyPayload = control.externalPayload()
                            val externalAfter = externalBefore.filterNot { item ->
                                item.type == "K" && item.label.equals(control.name, true) && item.payload == keyPayload
                            }
                            if (externalAfter.size != externalBefore.size) saveExternalControls(externalAfter)
                            if (editingKeyIndex == index) {
                                editingKeyIndex = -1; keyNameField.setText(""); keySpecField.setText("")
                                touchXField.setText(""); touchYField.setText(""); touchX2Field.setText(""); touchY2Field.setText("")
                                keyModeSpinner.setSelection(0, false); updateTouchForm()
                                saveKeyButton.text = "＋ SIMPAN & TAMPILKAN TOMBOL"
                            } else if (editingKeyIndex > index) editingKeyIndex--
                            saveFloatingKeys(next); renderSavedKeys(); refreshExternalOptions?.invoke()
                            Engine.say("Tombol ${control.name} dihapus • daftar Quick Buttons diperbarui")
                        }
                    }
                    savedKeyRows.addView(if (convertTouch != null) row(name, run, convertTouch, addOutside, delete) else row(name, run, addOutside, delete))
                }
                savedKeyRows.visibility = if (Engine.prefs(me).getBoolean("pc_saved_controls_visible", true)) View.VISIBLE else View.GONE
            }
            addView(row(keyNameField, keySpecField).apply { setPadding(0, dp(3), 0, 0) })
            addView(keyPreviewBox)
            addView(row(cell("dock", "Key Preview", true) { enabled ->
                Engine.prefs(me).edit().putBoolean("pc_key_preview_enabled", enabled).apply()
                pcKeyPreviewContainer?.visibility = if (enabled) View.VISIBLE else View.GONE
                Engine.say(if (enabled) "Preview kontrol PC ditampilkan" else "Preview kontrol PC disembunyikan")
            }))
            addView(sec("2 • PILIH MODE INPUT"))
            addView(keyModeSpinner)
            addView(bedrockPresetButton)
            addView(howTo("PAS-KAN", listOf(
                "CEPAT: tekan PAS-KAN lalu AUTO LETAK. Semua tombol PC langsung ditaruh di posisi umum game itu (JENIS bisa diganti: Shooter, MOBA, Racing, Minecraft, Universal). Geser yang kurang pas, SIMPAN. Tanpa keyboard fisik, preset sentuh tetap dapat dipakai di game apa saja.",
                "Buka game dulu, tekan tombol PAS-KAN di bawah. Kosmik langsung menutup panel dan menampilkan rak tombol PC.",
                "MODE SENTUH: seret tombol PC ke atas tombol / analog di game (untuk game HP biasa). MODE KEYBOARD: seret ke mana saja, tombol layar muncul di situ dan mengirim key PC asli (Minecraft Java, emulator, game yang dukung keyboard).",
                "WASD = satu kotak, taruh di tengah analog (sentuh) atau di mana kamu mau (keyboard). ＋ KEY menambah tombol lain (G, V, 1-5, ESC, dst).",
                "Tekan SIMPAN. Tombol langsung muncul di atas game, tanpa setting lagi. ATUR = geser, RAPIKAN = susun ulang otomatis.",
                "Berlaku untuk game dari Play Store, Galaxy Store, Palm Store, Vivo, APK manual, dll. Satu profil per game."
            )))
            val detectedGamePackage = updateForegroundPackage(force = true).takeUnless { it == packageName }.orEmpty()
            val detectedPreset = detectedGamePackage.takeIf { it.isNotBlank() }?.let { GameKeyPresets.detect(me, it) }
            addView(txt(
                if (detectedPreset != null) "GAME TERDETEKSI • ${detectedPreset.title}\n${detectedGamePackage.take(54)}\n${detectedPreset.description}"
                else "GAME BELUM TERDETEKSI • buka game target dulu, lalu tekan AUTO DETECT.",
                7f, SILV, true
            ).apply { maxLines = 4; setPadding(dp(3), dp(5), dp(3), dp(4)) })
            val inputHealth = txt("INPUT ENGINE • SHIZUKU: ${if (Engine.ready()) "SIAP" else "OFF"} • TOUCH: ${if (TouchControlAccessibilityService.current != null) "SIAP" else "OFF"}", 7f, LIGHT, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(5), dp(6), dp(5), dp(6))
                background = grad(7, 0x332D333B, 0x11191E24)
                layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(3) }
                setOnClickListener {
                    val keyReady = KeyInjector.available()
                    val touchReady = TouchControlAccessibilityService.current != null
                    text = "INPUT ENGINE • KEY: ${if (keyReady) "READY ✓" else "OFF"} • TOUCH: ${if (touchReady) "READY ✓" else "OFF"}"
                    Engine.say(if (keyReady || touchReady) "Input check selesai • Key ${if (keyReady) "siap" else "belum aktif"}, Touch ${if (touchReady) "siap" else "belum aktif"}" else "Tidak ada input engine aktif • aktifkan Shizuku atau Touch Engine")
                }
            }
            addView(inputHealth)
            addView(txt("AUTO APPLY = deteksi jenis game + siapkan layout key yang sesuai. Untuk game sentuh, PAS-KAN tetap perlu dicocokkan ke posisi HUD yang terlihat karena tiap game dapat mengubah letak tombol.", 6.8f, DIM).apply {
                maxLines = 4; setPadding(dp(2), dp(3), dp(2), dp(4))
            })
            addView(txt("▦ AUTO DETECT GAME • APPLY PC KEY PRESET", 7.6f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x44566A52, 0x22222E22).apply { setStroke(dp(1), 0x8877DD99.toInt()) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(4) }
                setOnClickListener { startPasKan() }
            })
            addView(sec("3 • MAPPING / KALIBRASI"))
            addView(joystickDirectionHint)
            addView(touchPointRow)
            addView(touchEndPointRow)
            addView(touchDurationRow)
            addView(touchModeHelp)
            addView(calibrateTouchButton)
            addView(touchEngineButton)
            addView(testTouchButton)
            updateTouchForm()
            addView(sec("4 • KEY YANG TERSIMPAN"))
            addView(savedControlsToggle)
            addView(keyAppearanceToggle)
            addView(hideAllPcKeysToggle)
            addView(txt("TARGET PC KEYS LUAR • GAME = kategori terdeteksi • GAME INI = package aktif • APP/UI = aplikasi biasa • ALL = semua", 7f, SILV, true).apply { setPadding(dp(2), dp(5), 0, 0) })
            addView(pcQuickScope)
            addView(pcGameProfileToggle)
            addView(txt("PROFILE PER GAME: pilih GAME INI SAJA sebelum menyimpan untuk mengikat key ke package aktif. Simpan mapping berbeda saat berpindah game; key dengan package berbeda akan tetap jadi profil terpisah.", 7f, DIM).apply {
                maxLines = 3; setPadding(dp(2), dp(3), dp(2), dp(2))
            })
            addView(txt("Dari Imzyy: mapping game tidak peduli dipasang dari Play Store, Galaxy Store, Palm Store, atau APK mod/sideload. Pilih GAME INI SAJA saat game target terbuka. Untuk joystick: W=atas, A=kiri, S=bawah, D=kanan; kalibrasi pusat sekali. Saat membuat A/S/D untuk game yang sama, titik pusat otomatis dipakai lagi. Jarak joystick dapat diatur 40–180 px. Tombol lompat/serang gunakan TOUCH TAP/HOLD dan kalibrasi titik tombolnya.", 7f, DIM).apply {
                maxLines = 6; setPadding(dp(2), dp(3), dp(2), dp(3))
            })
            saveKeyButton.setOnClickListener {
                val label = keyNameField.text.toString().trim().replace("|", "").take(16)
                val spec = keySpecField.text.toString().trim().uppercase().replace(" ", "")
                val mode = currentKeyMode()
                val currentGameOnly = Engine.prefs(me).getBoolean("pc_keys_current_game_only", false)
                val scopeForKey = selectedScope(pcQuickScope)
                val previousProfile = readFloatingKeys().getOrNull(editingKeyIndex)?.profilePackage.orEmpty()
                val activePkgForProfile = updateForegroundPackage(force = true).takeUnless { it == packageName }.orEmpty()
                val needsPackageProfile = currentGameOnly || scopeForKey == "PACKAGE"
                val profilePackage = if (needsPackageProfile) activePkgForProfile.ifBlank { previousProfile } else ""
                val control = FloatingKeyControl(
                    label, spec, mode,
                    touchXField.text.toString().toIntOrNull() ?: 0,
                    touchYField.text.toString().toIntOrNull() ?: 0,
                    touchX2Field.text.toString().toIntOrNull() ?: 0,
                    touchY2Field.text.toString().toIntOrNull() ?: 0,
                    (touchDurationField.text.toString().toIntOrNull() ?: if (mode == "JOYSTICK") 88 else 650).let {
                        if (mode == "JOYSTICK" && joystickVector(spec) != null) it.coerceIn(80, 180) else it.coerceIn(80, 8_000)
                    },
                    profilePackage
                )
                if (label.isBlank()) { Engine.say("Kasih nama tombol dulu, bro") }
                else if (needsPackageProfile && profilePackage.isBlank()) {
                    Engine.say("Buka game target dulu • package belum terbaca. Mapping per-game belum bisa disimpan tanpa package.")
                }
                else if (mode == "KEY" && !validKeySpec(spec)) { Engine.say("Kode keyboard belum valid • contoh SPACE atau C+V") }
                else if (!validFloatingKey(control)) { Engine.say("Mapping touch belum lengkap • tekan PILIH TITIK DI LAYAR GAME") }
                else {
                    val items = readFloatingKeys()
                    if (editingKeyIndex in items.indices) {
                        val oldControl = items[editingKeyIndex]
                        val oldName = oldControl.name
                        val oldPayload = oldControl.externalPayload()
                        items[editingKeyIndex] = control
                        saveFloatingKeys(items)
                        val external = readExternalControls()
                        var externalChanged = false
                        for (i in external.indices) {
                            val savedExternalKey = if (external[i].type == "K") decodeFloatingKey(external[i].label, external[i].payload) else null
                            if (external[i].type == "K" && external[i].label.equals(oldName, true) &&
                                (external[i].payload == oldPayload || savedExternalKey == oldControl)) {
                                external[i] = external[i].copy(
                                    label = label,
                                    payload = control.externalPayload(),
                                    scope = if (control.profilePackage.isNotBlank()) "PACKAGE" else scopeForKey,
                                    targetPackage = control.profilePackage
                                )
                                externalChanged = true
                            }
                        }
                        if (externalChanged) saveExternalControls(external)
                        Engine.say("Tombol $label diperbarui • mapping luar ikut diperbarui • mode $mode")
                    } else if (items.size >= 40) {
                        Engine.say("Maksimal 40 tombol custom per instalasi")
                    } else {
                        items.add(control); saveFloatingKeys(items)
                        Engine.say("Tombol $label disimpan • mode $mode • tekan ＋ LUAR")
                    }
                    editingKeyIndex = -1
                    saveKeyButton.text = "＋ SIMPAN & TAMPILKAN TOMBOL"
                    renderSavedKeys(); keyNameField.setText(""); keySpecField.setText("")
                    touchXField.setText(""); touchYField.setText(""); touchX2Field.setText(""); touchY2Field.setText("")
                    updateTouchForm()
                    finishPanelEditing(keySpecField)
                    refreshExternalOptions?.invoke()
                }
            }
            addView(saveKeyButton)
            addView(savedKeyRows)
            renderSavedKeys()

            // External shortcut configuration: each macro/key gets its own app/game scope.
            addView(anchoredSection("floating", "FLOATING BUTTONS • TOMBOL DI LUAR SIDEBAR"))
            val externalCard = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(7), dp(6), dp(7), dp(7))
                background = grad(11, 0x252D343D, 0x12171C22).apply { setStroke(dp(1), 0x44FFFFFF) }
            }
            externalCard.addView(txt("Dari Imzyy: tombol M S1-S3 menjalankan slot Macro dari luar sidebar. Tombol R BANTU S1-S3 menjalankan racikan Macro Bantu pada slot yang sama; tombol B membuka editor Bantu, dan S menghentikan semua langkah/hold. Slot kosong membuka Builder, bukan tombol palsu. PC Keys luar memakai profil package yang disimpan pada key. Pilih GAME TERDETEKSI / GAME INI SAJA / APP-UI / SEMUA, tekan TAMBAH, lalu tutup sidebar. Setiap tombol memeriksa target lagi saat ditekan.", 7f, DIM).apply { maxLines = 7; setPadding(0, 0, 0, dp(5)) })
            val externalOptions = ArrayList<Pair<String, ExternalControl>>()
            (1..3).forEach { slotNo ->
                externalOptions.add("MAKRO • SLOT $slotNo" to ExternalControl("M", "S$slotNo", slotNo.toString(), "GAME"))
            }
            externalOptions.add("MAKRO BANTU • BUKA EDITOR" to ExternalControl("B", "BANTU", "bantu", "ALL"))
            (1..3).forEach { slotNo -> externalOptions.add("MAKRO BANTU • JALANKAN S$slotNo" to ExternalControl("R", "BANTU S$slotNo", slotNo.toString(), "GAME")) }
            externalOptions.add("MAKRO • STOP / HENTIKAN" to ExternalControl("S", "STOP", "stop", "ALL"))
            readFloatingKeys().forEach { key ->
                externalOptions.add("PC KEY • ${key.name} [${key.mode}]" to ExternalControl("K", key.name, key.externalPayload(), "GAME"))
            }
            val externalPicker = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    externalOptions.map { it.first }.ifEmpty { listOf("Buat PC Key dulu di menu KEYS") })
                layoutParams = LinearLayout.LayoutParams(-1, dp(38))
            }
            refreshExternalOptions = {
                externalOptions.clear()
                (1..3).forEach { slotNo ->
                    externalOptions.add("MAKRO • SLOT $slotNo" to ExternalControl("M", "S$slotNo", slotNo.toString(), "GAME"))
                }
                externalOptions.add("MAKRO BANTU • BUKA EDITOR" to ExternalControl("B", "BANTU", "bantu", "ALL"))
                (1..3).forEach { slotNo -> externalOptions.add("MAKRO BANTU • JALANKAN S$slotNo" to ExternalControl("R", "BANTU S$slotNo", slotNo.toString(), "GAME")) }
                externalOptions.add("MAKRO • STOP / HENTIKAN" to ExternalControl("S", "STOP", "stop", "ALL"))
                readFloatingKeys().forEach { key ->
                    externalOptions.add("PC KEY • ${key.name} [${key.mode}]" to ExternalControl("K", key.name, key.externalPayload(), "GAME"))
                }
                externalPicker.adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    externalOptions.map { it.first }.ifEmpty { listOf("Buat PC Key dulu di menu KEYS") })
            }
            refreshFloatingOptionsAction = { refreshExternalOptions?.invoke() }
            val externalScope = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    arrayOf("GAME TERDETEKSI", "GAME INI SAJA • PACKAGE AKTIF", "APLIKASI / UI HP SAJA", "SEMUA APLIKASI"))
                setSelection(1, false)
                layoutParams = LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(3) }
            }
            externalCard.addView(externalPicker)
            externalCard.addView(externalScope)
            val hideAllKeysExternal = txt(
                if (Engine.prefs(me).getBoolean("pc_keys_all_hidden", false)) "SEMUA PC KEYS: HIDE" else "SEMUA PC KEYS: SHOW",
                7f, LIGHT, true
            ).apply {
                gravity = Gravity.CENTER; background = grad(8, 0x332D333B, 0x11191E24).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(3) }
                setOnClickListener {
                    val next = !Engine.prefs(me).getBoolean("pc_keys_all_hidden", false)
                    Engine.prefs(me).edit().putBoolean("pc_keys_all_hidden", next).apply()
                    text = if (next) "SEMUA PC KEYS: HIDE" else "SEMUA PC KEYS: SHOW"
                    hideAllPcKeysToggle.text = if (next) "HIDE ALL PC KEYS • OFF" else "HIDE ALL PC KEYS • ON"
                    syncExternalControls()
                }
            }
            externalCard.addView(hideAllKeysExternal)
            lateinit var externalEnabledButton: TextView
            val addExternal = txt("＋ TAMBAH KE FLOATING BUTTONS", 8f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x443B424C, 0x221C2027).apply { setStroke(dp(1), 0x66FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(3) }
                setOnClickListener {
                    if (externalOptions.isEmpty()) {
                        Engine.say("Buat dan simpan PC Key dulu di menu KEYS")
                    } else {
                        val template = externalOptions.getOrNull(externalPicker.selectedItemPosition)?.second
                        if (template == null) Engine.say("Pilih tombol yang valid dulu") else {
                            val scope = when (externalScope.selectedItemPosition) { 0 -> "GAME"; 1 -> "PACKAGE"; 2 -> "APPS"; else -> "ALL" }
                            addExternalControlFromSection(template.copy(scope = scope), "Floating Buttons")
                            externalEnabledButton.text = if (Engine.prefs(me).getBoolean("external_controls_enabled", false)) "QUICK BAR: ON" else "QUICK BAR: OFF"
                            syncExternalControls()
                        }
                    }
                }
            }
            externalCard.addView(addExternal)
            externalEnabledButton = txt(
                if (Engine.prefs(me).getBoolean("external_controls_enabled", false)) "QUICK BAR: ON • KETUK UNTUK SEMBUNYIKAN" else "QUICK BAR: OFF • KETUK UNTUK TAMPILKAN",
                7.5f, LIGHT, true
            ).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x33343C46, 0x1A1A2028).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(3) }
                setOnClickListener {
                    val next = !Engine.prefs(me).getBoolean("external_controls_enabled", false)
                    Engine.prefs(me).edit().putBoolean("external_controls_enabled", next).apply()
                    text = if (next) "QUICK BAR: ON • KETUK UNTUK SEMBUNYIKAN" else "QUICK BAR: OFF • KETUK UNTUK TAMPILKAN"
                    if (next) pollForegroundOnly() else removeExternalControlBar()
                    Engine.say(if (next) "Quick Bar diaktifkan • sidebar ditutup untuk menampilkan" else "Quick Bar disembunyikan")
                }
            }
            externalToggleText = externalEnabledButton
            externalCard.addView(externalEnabledButton)
            val externalRows = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, 0) }
            fun renderExternalRows() {
                externalRows.removeAllViews()
                readExternalControls().forEachIndexed { index, item ->
                    val keyProfile = if (item.type == "K") decodeFloatingKey(item.label, item.payload)?.profilePackage.orEmpty() else ""
                    val scopeName = if (keyProfile.isNotBlank()) "GAME • ${keyProfile.split('.').takeLast(2).joinToString(".").take(16)}" else when (item.scope) { "GAME" -> "GAME"; "PACKAGE" -> "THIS GAME"; "APPS" -> "APP/UI"; else -> "ALL" }
                    val itemType = when (item.type) {
                        "M" -> "MACRO S${item.payload}"
                        "B" -> "EDITOR BANTU"
                        "R" -> "JALANKAN BANTU S${item.payload}"
                        "S" -> "STOP MACRO"
                        else -> decodeFloatingKey(item.label, item.payload)?.let { "PC ${it.mode} ${it.spec}" } ?: "PC KEY"
                    }
                    val title = txt("${item.label}  •  $itemType", 7.5f, Color.WHITE, true).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
                        gravity = Gravity.CENTER_VERTICAL; maxLines = 1
                    }
                    val scopeButton = txt(scopeName, 7f, SILV, true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(6), dp(4), dp(6), dp(4))
                        background = grad(7, 0x333A414A, 0x221A1E24)
                        setOnClickListener {
                            val next = readExternalControls()
                            if (index in next.indices) {
                                val old = next[index]
                                val keyProfile = if (old.type == "K") decodeFloatingKey(old.label, old.payload)?.profilePackage.orEmpty() else ""
                                if (old.type == "K" && keyProfile.isNotBlank()) {
                                    Engine.say("PC Key ${old.label} terikat ke $keyProfile • edit mapping dari menu PC Keys untuk mengganti game target")
                                    return@setOnClickListener
                                }
                                val nextScope = when (old.scope) { "GAME" -> "PACKAGE"; "PACKAGE" -> "APPS"; "APPS" -> "ALL"; else -> "GAME" }
                                val activePkg = if (nextScope == "PACKAGE") updateForegroundPackage(force = true).takeUnless { it == packageName }.orEmpty() else ""
                                val target = if (nextScope == "PACKAGE") activePkg else ""
                                if (nextScope == "PACKAGE" && target.isBlank()) {
                                    Engine.say("Buka game target dulu sebelum memilih GAME INI SAJA")
                                    return@setOnClickListener
                                }
                                next[index] = old.copy(scope = nextScope, targetPackage = target)
                                saveExternalControls(next); renderExternalRows()
                            }
                        }
                    }
                    val visibilityButton = txt(if (item.visible) "HIDE" else "SHOW", 6.5f, if (item.visible) 0xFFFFB0B0.toInt() else 0xFF8FE0B0.toInt(), true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(5), dp(4), dp(5), dp(4))
                        background = grad(7, 0x222C333C, 0x15191F26)
                        setOnClickListener {
                            val next = readExternalControls()
                            if (index in next.indices) {
                                next[index] = next[index].copy(visible = !next[index].visible)
                                saveExternalControls(next); renderExternalRows()
                                Engine.say(if (next[index].visible) "${item.label} ditampilkan lagi" else "${item.label} disembunyikan dari Quick Bar")
                            }
                        }
                    }
                    val deleteExternal = txt("×", 14f, 0xFFFFB7B7.toInt(), true).apply {
                        setPadding(dp(7), dp(3), dp(3), dp(3))
                        setOnClickListener {
                            val next = readExternalControls(); if (index in next.indices) next.removeAt(index)
                            saveExternalControls(next); renderExternalRows()
                            Engine.say("Tombol luar dihapus")
                        }
                    }
                    externalRows.addView(row(title, scopeButton, visibilityButton, deleteExternal))
                }
                externalEnabledButton.text = if (Engine.prefs(me).getBoolean("external_controls_enabled", false))
                    "QUICK BAR: ON • KETUK UNTUK SEMBUNYIKAN" else "QUICK BAR: OFF • KETUK UNTUK TAMPILKAN"
            }
            refreshExternalRowsAction = { renderExternalRows() }
            externalCard.addView(externalRows)
            renderExternalRows()
            addView(externalCard)

            addView(anchoredSection("macro", "MAKRO • SLOT & RACIKAN"))
            addView(howTo("MAKRO", listOf(
                "Pilih slot S1 / S2 / S3. Angka di sebelahnya = jumlah langkah yang tersimpan.",
                "Slot masih kosong? Racik dulu di MAKRO BANTU (menu di bawah), lalu SIMPAN.",
                "Atur ULANG (berapa putaran) dan SPEED (kecepatan).",
                "Nyalakan ikon Makro → sidebar menutup dan makro jalan. Matikan lagi untuk STOP.",
                "Mau tombol langsung di layar game? Pilih target, tekan ＋ SLOT AKTIF KE LAYAR."
            )))
            var refreshMacroRows: (() -> Unit)? = null
            addView(txt("Dari Imzyy: pilih S1, S2, atau S3 dulu. Setelah itu masuk ke MAKRO BANTU untuk menyusun urutan aksi. Tiap slot punya racikan sendiri. SIMPAN setelah selesai, lalu pilih slot itu dan tekan MAKRO untuk menjalankan. ULANG mengatur jumlah putaran, SPEED mengatur jeda/kecepatan, dan STOP langsung menghentikan rangkaian. Slot kosong memang tidak menjalankan apa-apa.", 7f, DIM).apply { maxLines = 6; setPadding(dp(2), dp(2), dp(2), dp(3)) })
            val macroSlotsRow = LinearLayout(me).apply { orientation = LinearLayout.HORIZONTAL }
            (1..3).forEach { slotNo ->
                val slotButton = txt("S$slotNo • ${Macro.stepCount(me, slotNo)}", 8f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; background = grad(8, 0x33363D46, 0x221A1D23).apply { setStroke(dp(1), 0x66FFFFFF) }
                    layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(3) }
                    setOnClickListener {
                        Macro.setSlot(me, slotNo)
                        macroEditorStatus?.text = "Dari Imzyy: Slot $slotNo dipilih • ${Macro.steps.size} langkah. Pilih aksi, tambah urutan, lalu SIMPAN."
                        refreshMacroRows?.invoke()
                        Engine.say("Slot $slotNo dipilih • ${Macro.stepCount(me, slotNo)} langkah")
                    }
                }
                macroSlotViews[slotNo] = slotButton
                macroSlotsRow.addView(slotButton)
            }
            addView(macroSlotsRow)
            val macroQuickScope = targetScopeSpinner("macro_quick_scope_v1513").apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) }
            }
            val addMacroQuick = txt("＋ SLOT AKTIF KE LAYAR", 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(7), dp(4), dp(7), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
                background = grad(8, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                setOnClickListener {
                    val slotNo = Macro.slot(me)
                    addExternalControlFromSection(
                        ExternalControl("M", "MACRO S$slotNo", slotNo.toString(), selectedScope(macroQuickScope)),
                        "Menu Makro"
                    )
                }
            }
            addView(txt("TOMBOL MAKRO DI LUAR SIDEBAR • TARGET", 7f, SILV, true).apply { setPadding(dp(2), dp(4), 0, 0) })
            addView(row(macroQuickScope, addMacroQuick))
            addView(txt("TOMBOL MAKRO LANGSUNG • RACIK DI DALAM TOMBOL", 7f, SILV, true).apply { setPadding(dp(2), dp(6), 0, 0) })
            addView(row(
                txt("＋ TOMBOL MAKRO BARU", 7.6f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(4) }
                    background = grad(8, 0x44566A52, 0x22222E22).apply { setStroke(dp(1), 0x8877DD99.toInt()) }
                    setOnClickListener { addMacroPad() }
                },
                txt("TAMPIL / SEMBUNYI", 7.2f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
                    background = grad(8, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                    setOnClickListener { macroPads?.toggleVisible() }
                }
            ))
            addView(howTo("TOMBOL MAKRO LANGSUNG", listOf(
                "Tekan ＋ TOMBOL MAKRO BARU: panel menutup dan tombol bulat langsung muncul di layar.",
                "Ketuk tombolnya (status ✎) → editor kecil terbuka. Pilih blok KLIK / TAHAN / GESER / JEDA, lalu ketuk titik di game.",
                "Tekan ✓ SELESAI. Tombol jadi ▶: ketuk = jalan / berhenti, tahan lama = racik lagi. Seret tombol untuk memindah posisinya.",
                "Tiap tombol punya racikan, loop, dan warna sendiri. TOUCH memakai Touch Engine; PC CODE memakai tab PC CODE + PC KEY MODE + Shizuku. Maksimal ${Macro.MAX_SLOT} slot."
            )))
            addView(row(
                cell("mk", "Makro", true) {
                    if (it) {
                        val slotNo = Macro.slot(me)
                        if (!Macro.hasSteps(me, slotNo)) {
                            showMacroComposer(slotNo)
                            Engine.say("Slot S$slotNo masih kosong • racik dulu di Macro Bantu")
                        } else {
                            closePanelAction?.invoke()
                            h.postDelayed({ Macro.runSlot(me, slotNo) }, 280)
                        }
                    } else {
                        Macro.stop()
                        releaseExternalTouchHolds()
                    }
                },
                chipCell("Slot", "S${Macro.slot(me)}") { t ->
                    val n = Macro.slot(me) % 3 + 1
                    Macro.setSlot(me, n); on.remove("mk"); style("mk")
                    refreshMacroRows?.invoke()
                    t.text = "S$n"; Engine.say("Makro slot $n • ${Macro.steps.size} langkah")
                },
                chipCell("Ulang", loopLbl(Engine.prefs(me).getInt("mk_loop", 1))) { t ->
                    val cur = loopVals.indexOf(Engine.prefs(me).getInt("mk_loop", 1))
                    val v = loopVals[(cur + 1) % loopVals.size]
                    Engine.prefs(me).edit().putInt("mk_loop", v).apply(); t.text = loopLbl(v)
                },
                chipCell("Speed", "${Engine.prefs(me).getFloat("mk_speed", 1f)}x") { t ->
                    val cur = spdVals.indexOf(Engine.prefs(me).getFloat("mk_speed", 1f))
                    val v = spdVals[(cur + 1) % spdVals.size]
                    Engine.prefs(me).edit().putFloat("mk_speed", v).apply(); t.text = "${v}x"
                }))
            addView(anchoredSection("trigger", "ASISTEN TRIGGER • CONTROL CUSTOM"))
            val triggerCount = Engine.prefs(me).getInt("trigger_count", 3).coerceIn(3, 6)
            val triggerButtons = ArrayList<View>()
            val triggerRows = ArrayList<View>()
            val triggerSettingsRows = ArrayList<View>()
            val triggerGrid = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL }
            for (base in listOf(1, 4)) {
                val items = (base..(base + 2)).map { triggerNo ->
                    val initialName = Engine.prefs(me).getString("trigger_${triggerNo}_name", "TRIGGER $triggerNo") ?: "TRIGGER $triggerNo"
                    val button = cell("trig$triggerNo", initialName, false) {
                        Macro.runSlot(me, Engine.prefs(me).getInt("trigger_${triggerNo}_slot", triggerNo.coerceAtMost(3)))
                    }
                    button.visibility = if (triggerNo <= triggerCount) View.VISIBLE else View.INVISIBLE
                    triggerButtons.add(button)
                    button
                }
                val triggerRow = row(*items.toTypedArray()).apply {
                    visibility = if (base <= triggerCount) View.VISIBLE else View.GONE
                }
                triggerRows.add(triggerRow)
                triggerGrid.addView(triggerRow)
            }
            addView(triggerGrid)
            val addTrigger = txt("＋ TAMBAH CONTROL BARU", 8f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = grad(9, 0x33FFFFFF, 0x1AFFFFFF).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(3) }
                text = if (triggerCount >= 6) "BATAS 6 CONTROL" else "＋ TAMBAH CONTROL BARU"
                setOnClickListener {
                    val current = Engine.prefs(me).getInt("trigger_count", 3).coerceIn(3, 6)
                    if (current < 6) {
                        val next = current + 1
                        Engine.prefs(me).edit().putInt("trigger_count", next).apply()
                        triggerButtons[next - 1].visibility = View.VISIBLE
                        triggerRows[(next - 1) / 3].visibility = View.VISIBLE
                        triggerSettingsRows[next - 1].visibility = View.VISIBLE
                        text = if (next >= 6) "BATAS 6 CONTROL" else "＋ TAMBAH CONTROL BARU"
                        Engine.say("Control Trigger $next ditambahkan • atur nama dan slot di bawah")
                    }
                }
            }
            addView(addTrigger)

            addView(anchoredSection("bantu", "MAKRO BANTU • EDITOR RACIKAN DI SIDEBAR"))
            addView(howTo("MAKRO BANTU", listOf(
                "Pilih slot S1 / S2 / S3 dulu (di menu Makro).",
                "Buka game sampai terlihat, tekan SHOT untuk mengambil gambar layar.",
                "Pilih jenis aksi: TAP, DOUBLE, MULTI, FLICKER, SPAM, TAHAN, GESER, atau TUNGGU.",
                "Ketuk titik di gambar untuk mengisi koordinat. GESER butuh titik awal lalu titik akhir. Atur durasi atau jumlah.",
                "Tekan TAMBAH. Urutkan dengan ↑ ↓, duplikat dengan ⧉, hapus dengan ×. Selesai → SIMPAN.",
                "Jalankan dengan ▶ JALANKAN RACIKAN, atau pasang tombol BANTU Sx di layar lewat ＋ RACIKAN KE LAYAR."
            )))
            val macroEditor = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(7), dp(6), dp(7), dp(7))
                background = grad(12, 0x22FFFFFF, 0x1013161C).apply { setStroke(dp(1), 0x33FFFFFF) }
            }
            val macroType = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    arrayOf("TAP", "DOUBLE", "MULTI", "FLICKER", "SPAM", "TAHAN", "GESER", "TUNGGU"))
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
            }
            macroEditor.addView(txt("DARI IMZYY: BUILDER INI BUAT NYUSUN URUTAN, BUKAN TOMBOL PAJANGAN. 1) Pilih SLOT S1/S2/S3. 2) Tekan SHOT saat game terlihat untuk mengambil screenshot. 3) Pilih TAP/DOUBLE/MULTI/SPAM/TAHAN/GESER/TUNGGU. 4) TAP gambar untuk koordinat; GESER perlu titik awal dan akhir. 5) Atur durasi/jumlah, lalu TAMBAH. 6) Cek daftar langkah; pakai ↑/↓ untuk urutkan, ⧉ untuk duplikat, × untuk hapus. 7) Tekan SIMPAN. Untuk menjalankan, tutup sidebar lalu ketuk tombol S1/S2/S3 di Quick Bar atau tekan MAKRO di menu. Slot kosong membuka builder otomatis. Tombol STOP menghentikan proses.", 7.2f, LIGHT).apply {
                maxLines = 10; setPadding(0, 0, 0, dp(5))
            })
            val bantuQuickScope = targetScopeSpinner("bantu_quick_scope_v1513").apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) }
            }
            val addBantuQuick = txt("＋ RACIKAN S${Macro.slot(me)} KE LAYAR", 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(6), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
                background = grad(8, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                setOnClickListener {
                    val slotNo = Macro.slot(me)
                    text = "＋ BANTU S$slotNo KE LAYAR"
                    addExternalControlFromSection(
                        ExternalControl("R", "BANTU S$slotNo", slotNo.toString(), selectedScope(bantuQuickScope)),
                        "Macro Bantu"
                    )
                }
            }
            macroEditor.addView(txt("TOMBOL RACIKAN BANTU DI LUAR SIDEBAR", 7f, SILV, true).apply { setPadding(0, 0, 0, dp(2)) })
            macroEditor.addView(row(bantuQuickScope, addBantuQuick))
            val runBantuSlot = txt("▶ JALANKAN RACIKAN S${Macro.slot(me)}", 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x333B4B3E, 0x171B241B).apply { setStroke(dp(1), 0x6677DD99) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(3) }
                setOnClickListener {
                    val slotNo = Macro.slot(me)
                    if (!Macro.hasSteps(me, slotNo)) {
                        Engine.say("Racikan S$slotNo masih kosong • tambah langkah dan SIMPAN dulu")
                        showMacroComposer(slotNo)
                    } else {
                        closePanelAction?.invoke()
                        h.postDelayed({ Macro.runSlot(me, slotNo) }, 280)
                        Engine.say("Racikan S$slotNo disiapkan • sidebar ditutup, makro mulai")
                    }
                }
            }
            macroEditor.addView(runBantuSlot)
            val addBantuEditorOutside = txt("＋ EDITOR BANTU KE LAYAR", 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = grad(8, 0x332D3641, 0x171B2228).apply { setStroke(dp(1), 0x66FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(3) }
                setOnClickListener { addExternalControlFromSection(ExternalControl("B", "BANTU", "bantu", "ALL"), "Menu Macro Bantu") }
            }
            macroEditor.addView(addBantuEditorOutside)
            macroEditor.addView(txt("Dari Imzyy: tombol BANTU Sx di luar menjalankan racikan slot yang dipilih. Tombol EDITOR BANTU hanya membuka builder. Slot kosong akan membuka builder dulu, jadi tidak menjalankan langkah kosong.", 6.8f, DIM).apply {
                maxLines = 3; setPadding(0, dp(3), 0, dp(4))
            })
            macroEditor.addView(txt("PANDUAN CEPAT: TAP = sekali ketuk. DOUBLE = dua ketuk dengan jeda ms. MULTI = jumlah ketukan 2–10. FLICKER = 1–250 tap dengan interval dari menu PELICIN. SPAM = 1–50 ketukan berulang teratur. TAHAN = tekan lokasi beberapa ms. GESER = swipe dari X/Y ke X2/Y2. TUNGGU = jeda sebelum langkah berikutnya. Batas 120 langkah per slot; koordinat di luar layar akan ditolak sebelum makro dijalankan.", 7f, DIM).apply {
                maxLines = 6; setPadding(0, 0, 0, dp(5))
            })
            macroEditor.addView(macroType, LinearLayout.LayoutParams(-1, dp(38)))
            val macroActionHelp = txt(MacroBlocks.description("TAP"), 7.1f, LIGHT).apply {
                maxLines = 3; setPadding(dp(3), dp(3), dp(3), dp(4))
            }
            fun macroBlockChip(title: String, type: String): TextView = txt(title, 6.7f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(2), dp(6), dp(2), dp(6))
                tooltipText = MacroBlocks.description(type)
                background = grad(8, MacroBlocks.definition(type).color, 0xFF1C2026.toInt()).apply {
                    setStroke(dp(1), 0x66FFFFFF)
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f).apply { rightMargin = dp(3); bottomMargin = dp(3) }
                setOnClickListener {
                    val index = listOf("TAP", "DOUBLE", "MULTI", "FLICKER", "SPAM", "TAHAN", "GESER", "TUNGGU").indexOf(type)
                    if (index >= 0) macroType.setSelection(index)
                    macroActionHelp.text = "${MacroBlocks.definition(type).title} • ${MacroBlocks.description(type)}"
                    Engine.say("Block ${MacroBlocks.definition(type).title} dipilih • ${MacroBlocks.description(type)}")
                }
            }
            fun paletteRow(items: List<Pair<String, String>>): LinearLayout = LinearLayout(me).apply {
                orientation = LinearLayout.HORIZONTAL
                items.forEach { (type, title) -> addView(macroBlockChip(title, type)) }
            }
            val blockPaletteRow1 = paletteRow(listOf("TAP" to "KLIK", "DOUBLE" to "DOUBLE", "MULTI" to "MULTI"))
            val blockPaletteRow2 = paletteRow(listOf("TAHAN" to "TAHAN", "GESER" to "GESER", "SPAM" to "M. TEKAN"))
            val blockPaletteRow3 = paletteRow(listOf("FLICKER" to "FLICKER", "TUNGGU" to "JEDA"))
            macroEditor.addView(txt("TAMBAH KOMPONEN • PILIH BLOCK, LALU TAP SCREENSHOT / ISI KOORDINAT", 7f, SILV, true).apply {
                setPadding(dp(2), dp(4), 0, dp(3))
            })
            macroEditor.addView(blockPaletteRow1)
            macroEditor.addView(blockPaletteRow2)
            macroEditor.addView(blockPaletteRow3)
            macroEditor.addView(macroActionHelp)
            fun field(hint: String, initial: String, weight: Float = 1f) = EditText(me).apply {
                this.hint = hint; setSingleLine(true); setText(initial); textSize = 10f
                inputType = InputType.TYPE_CLASS_NUMBER
                setTextColor(Color.WHITE); setHintTextColor(DIM)
                background = grad(8, 0x22FFFFFF, 0x11000000).apply { setStroke(dp(1), 0x33FFFFFF) }
                setPadding(dp(7), dp(2), dp(7), dp(2))
                imeOptions = EditorInfo.IME_ACTION_DONE
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
                setOnEditorActionListener { view, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_DONE) { finishPanelEditing(view); true } else false
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(38), weight).apply { rightMargin = dp(4) }
            }
            val x1Field = field("X", "0")
            val y1Field = field("Y", "0")
            val x2Field = field("X2", "0")
            val y2Field = field("Y2", "0")
            macroEditor.addView(row(x1Field, y1Field))
            macroEditor.addView(row(x2Field, y2Field).apply { setPadding(0, dp(3), 0, 0) })
            val durationField = field("Durasi / jumlah", "0")
            durationField.inputType = InputType.TYPE_CLASS_NUMBER
            macroType.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val action = macroType.selectedItem?.toString() ?: "TAP"
                    val preset = when (action) {
                        "DOUBLE" -> "100"
                        "MULTI" -> "3"
                        "SPAM" -> "10"
                        "FLICKER" -> "12"
                        "TAHAN", "GESER" -> "350"
                        "TUNGGU" -> "500"
                        else -> "0"
                    }
                    durationField.setText(preset)
                    durationField.hint = if (action == "MULTI" || action == "SPAM" || action == "FLICKER") "Jumlah" else if (action == "TUNGGU") "Jeda ms" else "Durasi ms"
                    macroActionHelp.text = MacroBlocks.description(action)
                }
            }
            macroEditor.addView(row(durationField, txt("Durasi / jeda (ms)", 7.5f, DIM).apply {
                gravity = Gravity.CENTER_VERTICAL; layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
            }))
            val preview = ImageView(me).apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(112)).apply { topMargin = dp(5) }
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = grad(9, 0x22FFFFFF, 0x11000000).apply { setStroke(dp(1), 0x33FFFFFF) }
                val file = java.io.File(filesDir, "shot.png")
                if (file.exists()) setImageBitmap(BitmapFactory.decodeFile(file.path))
                contentDescription = "Screenshot untuk racik titik macro"
            }
            macroPreview = preview
            val status = txt(if (preview.drawable == null) "Ambil screenshot lewat tombol SHOT untuk panduan titik." else "Tap/geser gambar untuk menambahkan langkah.", 7.5f, DIM).apply {
                maxLines = 3; setPadding(dp(1), dp(4), dp(1), dp(2))
            }
            macroStatus = status
            macroEditorStatus = status
            macroEditorCard = macroEditor
            val macroStepRows = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val macroSummary = txt("0 / 120 LANGKAH • SLOT ${Macro.slot(me)}", 7f, SILV, true).apply {
                setPadding(0, dp(3), 0, dp(2))
            }
            macroEditor.addView(txt("RACIKAN BLOCK • SEPERTI WORKFLOW", 7f, SILV, true).apply { setPadding(0, dp(4), 0, dp(2)) })
            macroEditor.addView(macroSummary)
            val macroLoopBlock = txt("ULANGI • ${loopLbl(Engine.prefs(me).getInt("mk_loop", 1))} PUTARAN", 7.6f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = grad(9, 0xFFD17B2B.toInt(), 0xFF8F4B24.toInt()).apply { setStroke(dp(1), 0x88FFFFFF.toInt()) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(3); bottomMargin = dp(4) }
                setOnClickListener {
                    val current = Engine.prefs(me).getInt("mk_loop", 1)
                    val index = loopVals.indexOf(current).let { if (it < 0) 0 else it }
                    val next = loopVals[(index + 1) % loopVals.size]
                    Engine.prefs(me).edit().putInt("mk_loop", next).apply()
                    text = "ULANGI • ${loopLbl(next)} PUTARAN"
                    Engine.say(if (next == 0) "Loop Forever aktif • hentikan dengan STOP" else "Loop ${next} putaran")
                }
            }
            macroEditor.addView(macroLoopBlock)
            macroEditor.addView(txt("URUTAN LANGKAH • TIAP KARTU ADALAH SATU BLOCK YANG AKAN DIJALANKAN BERURUTAN", 6.8f, SILV, true).apply { setPadding(0, dp(2), 0, dp(2)) })
            macroEditor.addView(macroStepRows)
            fun renderMacroSteps() {
                macroStepRows.removeAllViews()
                macroSlotViews.forEach { (n, view) -> view.text = "S$n • ${Macro.stepCount(me, n)}" }
                val tapCount = Macro.steps.count { it.t == "TAP" || it.t == "DOUBLE" || it.t == "MULTI" || it.t == "SPAM" || it.t == "FLICKER" }
                val dragCount = Macro.steps.count { it.t == "GESER" }
                val waitCount = Macro.steps.count { it.t == "TUNGGU" }
                macroSummary.text = "${Macro.steps.size} / 120 BLOCK • TAP $tapCount • GESER $dragCount • JEDA $waitCount • SLOT ${Macro.slot(me)}"
                macroLoopBlock.text = "ULANGI • ${loopLbl(Engine.prefs(me).getInt("mk_loop", 1))} PUTARAN"
                if (Macro.steps.isEmpty()) {
                    macroStepRows.addView(txt("Belum ada langkah. Tambahkan dari screenshot, koordinat, atau tombol TUNGGU.", 7f, DIM).apply { maxLines = 2 })
                } else {
                    Macro.steps.forEachIndexed { index, step ->
                        val blockDef = MacroBlocks.definition(step.t)
                        val card = LinearLayout(me).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(7), dp(5), dp(5), dp(5))
                            background = grad(8, blockDef.color, 0xFF191D23.toInt()).apply { setStroke(dp(1), 0x55FFFFFF) }
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
                        }
                        val label = txt("${index + 1}  •  ${blockDef.title}", 7.5f, Color.WHITE, true).apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(26), 1f)
                            gravity = Gravity.CENTER_VERTICAL; maxLines = 1
                        }
                        val up = txt("↑", 10f, LIGHT, true).apply {
                            setPadding(dp(6), dp(4), dp(6), dp(4))
                            setOnClickListener {
                                if (index > 0) {
                                    val item = Macro.steps.removeAt(index); Macro.steps.add(index - 1, item); Macro.save(me)
                                    renderMacroSteps(); status.text = "Block dipindah ke atas"
                                }
                            }
                        }
                        val down = txt("↓", 10f, LIGHT, true).apply {
                            setPadding(dp(6), dp(4), dp(6), dp(4))
                            setOnClickListener {
                                if (index < Macro.steps.lastIndex) {
                                    val item = Macro.steps.removeAt(index); Macro.steps.add(index + 1, item); Macro.save(me)
                                    renderMacroSteps(); status.text = "Block dipindah ke bawah"
                                }
                            }
                        }
                        val duplicateStep = txt("⧉", 9f, LIGHT, true).apply {
                            setPadding(dp(5), dp(4), dp(5), dp(4))
                            setOnClickListener {
                                if (Macro.steps.size >= 120) status.text = "Batas 120 langkah per slot sudah tercapai"
                                else {
                                    Macro.steps.add(index + 1, Step(step.t, step.x, step.y, step.x2, step.y2, step.p))
                                    Macro.save(me); renderMacroSteps()
                                    status.text = "Block ${index + 1} berhasil diduplikat"
                                }
                            }
                        }
                        val deleteStep = txt("×", 12f, 0xFFFFB7B7.toInt(), true).apply {
                            setPadding(dp(6), dp(4), dp(3), dp(4))
                            setOnClickListener {
                                Macro.steps.removeAt(index); Macro.save(me); renderMacroSteps()
                                status.text = "Block ${index + 1} dihapus • ${Macro.steps.size} tersisa"
                            }
                        }
                        card.addView(row(label, up, down, duplicateStep, deleteStep).apply { gravity = Gravity.CENTER_VERTICAL })
                        card.addView(txt(MacroBlocks.detail(step), 6.8f, LIGHT).apply { setPadding(0, dp(2), 0, 0) })
                        macroStepRows.addView(card)
                    }
                }
            }
            refreshMacroRows = { renderMacroSteps() }
            refreshMacroStepsAction = refreshMacroRows
            renderMacroSteps()
            var swipeStart: Pair<Int, Int>? = null
            fun addFromPoint(a: Pair<Int, Int>, b: Pair<Int, Int>? = null) {
                if (Macro.steps.size >= 120) {
                    status.text = "Batas 120 langkah per slot sudah tercapai • hapus langkah dulu"
                    return
                }
                val action = macroType.selectedItem?.toString() ?: "TAP"
                val raw = durationField.text.toString().toIntOrNull() ?: 0
                val param = when (action) {
                    "MULTI" -> raw.coerceIn(2, 10)
                    "SPAM" -> raw.coerceIn(1, 50)
                    "FLICKER" -> raw.coerceIn(1, 250)
                    "DOUBLE" -> raw.coerceIn(30, 2000)
                    "TAHAN", "GESER" -> raw.coerceIn(30, 10000)
                    "TUNGGU" -> raw.coerceIn(50, 10000)
                    else -> 0
                }
                val step = when (action) {
                    "GESER" -> { val end = b ?: return; Step("GESER", a.first, a.second, end.first, end.second, param) }
                    "TUNGGU" -> Step("TUNGGU", 0, 0, 0, 0, param)
                    else -> Step(action, a.first, a.second, 0, 0, param)
                }
                Macro.steps.add(step); Macro.save(me); renderMacroSteps()
                if (action != "TUNGGU") { x1Field.setText(a.first.toString()); y1Field.setText(a.second.toString()) }
                if (b != null) { x2Field.setText(b.first.toString()); y2Field.setText(b.second.toString()) }
                status.text = "Dari Imzyy: ${step.t} masuk • Slot ${Macro.slot(me)} sekarang ${Macro.steps.size} langkah. Tambah lagi atau tekan Jalankan."
            }
            preview.setOnTouchListener { view, event ->
                val bmp = (preview.drawable as? BitmapDrawable)?.bitmap
                if (bmp == null) return@setOnTouchListener false
                val scale = minOf(view.width.toFloat() / bmp.width, view.height.toFloat() / bmp.height)
                val offX = (view.width - bmp.width * scale) / 2f
                val offY = (view.height - bmp.height * scale) / 2f
                fun point(): Pair<Int, Int>? {
                    val px = (event.x - offX) / scale; val py = (event.y - offY) / scale
                    if (px !in 0f..bmp.width.toFloat() || py !in 0f..bmp.height.toFloat()) return null
                    return px.toInt().coerceIn(0, bmp.width - 1) to py.toInt().coerceIn(0, bmp.height - 1)
                }
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> { swipeStart = point(); true }
                    MotionEvent.ACTION_UP -> {
                        val end = point(); val start = swipeStart; swipeStart = null
                        if (macroType.selectedItem?.toString() == "TUNGGU") {
                            status.text = "TUNGGU tidak butuh titik • atur Jeda ms lalu tekan TAMBAH DARI KOORDINAT."
                        } else if (start != null && end != null) {
                            if (macroType.selectedItem?.toString() == "GESER") addFromPoint(start, end) else addFromPoint(end)
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> { swipeStart = null; true }
                    else -> true
                }
            }
            macroEditor.addView(preview); macroEditor.addView(status)
            val slotButtons = row(
                chipCell("Slot", "S${Macro.slot(me)}") { chip ->
                    val next = Macro.slot(me) % 3 + 1; Macro.setSlot(me, next); chip.text = "S$next"
                    renderMacroSteps(); status.text = "Slot $next dipilih • ${Macro.steps.size} langkah"
                },
                chipCell("Tambah jeda", "+") {
                    if (Macro.steps.size >= 120) status.text = "Batas 120 langkah per slot sudah tercapai"
                    else {
                        val entered = durationField.text.toString().toIntOrNull() ?: 0
                        val ms = if (entered <= 0) 500 else entered.coerceIn(50, 10000)
                        Macro.steps.add(Step("TUNGGU", 0, 0, 0, 0, ms)); Macro.save(me); renderMacroSteps()
                        status.text = "Jeda $ms ms ditambahkan • ${Macro.steps.size} langkah"
                    }
                },
                chipCell("Undo", "↶") {
                    if (Macro.steps.isNotEmpty()) { Macro.steps.removeAt(Macro.steps.lastIndex); Macro.save(me) }
                    renderMacroSteps(); status.text = "Slot ${Macro.slot(me)} • ${Macro.steps.size} langkah"
                },
                chipCell("Hapus", "×") { Macro.steps.clear(); Macro.save(me); renderMacroSteps(); status.text = "Slot dikosongkan" }
            )
            macroEditor.addView(slotButtons)
            val addManual = txt("TAMBAH DARI KOORDINAT", 8f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = grad(9, 0x33FFFFFF, 0x1AFFFFFF).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(4) }
                setOnClickListener {
                    val action = macroType.selectedItem?.toString() ?: "TAP"
                    val raw = durationField.text.toString().toIntOrNull() ?: 0
                    if (action == "TUNGGU") {
                        if (Macro.steps.size >= 120) { status.text = "Batas 120 langkah per slot sudah tercapai"; return@setOnClickListener }
                        val ms = raw.coerceIn(50, 10000)
                        Macro.steps.add(Step("TUNGGU", 0, 0, 0, 0, ms)); Macro.save(me); renderMacroSteps()
                        status.text = "Jeda $ms ms ditambahkan • ${Macro.steps.size} langkah"
                        return@setOnClickListener
                    }
                    val x = x1Field.text.toString().toIntOrNull(); val y = y1Field.text.toString().toIntOrNull()
                    val x2 = x2Field.text.toString().toIntOrNull() ?: 0; val y2 = y2Field.text.toString().toIntOrNull() ?: 0
                    val param = when (action) {
                        "MULTI" -> raw.coerceIn(2, 10)
                        "SPAM" -> raw.coerceIn(1, 50)
                        "FLICKER" -> raw.coerceIn(1, 250)
                        "DOUBLE" -> raw.coerceIn(30, 2000)
                        "TAHAN", "GESER" -> raw.coerceIn(30, 10000)
                        else -> 0
                    }
                    if (x == null || y == null) status.text = "Koordinat X/Y belum valid"
                    else if (Macro.steps.size >= 120) status.text = "Batas 120 langkah per slot sudah tercapai"
                    else {
                        Macro.steps.add(if (action == "GESER") Step("GESER", x, y, x2, y2, param)
                            else Step(action, x, y, 0, 0, param))
                        Macro.save(me); renderMacroSteps(); status.text = "${action} ditambahkan • ${Macro.steps.size} langkah"
                    }
                }
            }
            macroEditor.addView(addManual)
            val macroRunRow = row(
                chipCell("Simpan", "✓") { Macro.save(me); status.text = "Dari Imzyy: Slot ${Macro.slot(me)} tersimpan • ${Macro.steps.size} langkah" },
                chipCell("Jalankan", "▶") { Macro.save(me); Macro.start(me) },
                chipCell("Stop", "■") { Macro.stop(); releaseExternalTouchHolds(); Engine.say("Makro dihentikan • semua arah dilepas") },
                chipCell("Foto ulang", "SHOT") { shot() }
            )
            macroEditor.addView(macroRunRow)
            addView(macroEditor)

            addView(anchoredSection("trigger", "ATUR TOMBOL TRIGGER DI SINI"))
            (1..6).forEach { triggerNo ->
                val prefName = "trigger_${triggerNo}_name"
                val prefSlot = "trigger_${triggerNo}_slot"
                val nameEdit = EditText(me).apply {
                    setSingleLine(true); textSize = 9f; setText(Engine.prefs(me).getString(prefName, "TRIGGER $triggerNo"))
                    hint = "Nama tombol $triggerNo"; setTextColor(Color.WHITE); setHintTextColor(DIM)
                    background = grad(8, 0x22FFFFFF, 0x11000000).apply { setStroke(dp(1), 0x33FFFFFF) }
                    setPadding(dp(6), dp(2), dp(6), dp(2)); layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(5) }
                    imeOptions = EditorInfo.IME_ACTION_DONE
                    setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
                    setOnEditorActionListener { view, actionId, _ ->
                        if (actionId == EditorInfo.IME_ACTION_DONE) { finishPanelEditing(view); true } else false
                    }
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                            val value = s?.toString()?.take(12).orEmpty()
                            Engine.prefs(me).edit().putString(prefName, value).apply()
                            triggerLabelViews["trig$triggerNo"]?.text = value.ifBlank { "TRIGGER $triggerNo" }
                        }
                        override fun afterTextChanged(s: Editable?) {}
                    })
                }
                val slotSpinner = Spinner(me).apply {
                    adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item, arrayOf("Slot 1", "Slot 2", "Slot 3"))
                    setSelection((Engine.prefs(me).getInt(prefSlot, triggerNo) - 1).coerceIn(0, 2))
                    onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                            Engine.prefs(me).edit().putInt(prefSlot, position + 1).apply()
                        }
                    }
                    setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
                    layoutParams = LinearLayout.LayoutParams(dp(86), dp(36))
                }
                val settingsRow = row(nameEdit, slotSpinner).apply { setPadding(0, dp(3), 0, 0) }
                settingsRow.visibility = if (triggerNo <= triggerCount) View.VISIBLE else View.GONE
                triggerSettingsRows.add(settingsRow)
                macroEditor.addView(settingsRow)
            }
            status.text = "Dari Imzyy: Slot ${Macro.slot(me)} • ${Macro.steps.size} langkah. Racik titik, simpan, lalu tekan Jalankan."
        }

        // Menyala native section: lives entirely inside this swipe sidebar; never launches MainActivity.
        inner.addView(anchoredSection("menyala", "MENYALA • GAME HISTORY & EVOLUSI"))
        val menyalaCard = LinearLayout(me).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(7), dp(8), dp(8))
            background = grad(12, 0x33272E38, 0x1115191F).apply { setStroke(dp(1), 0x55FFFFFF) }
        }
        val introLine = txt("Selamat datang, cuy!", 8.5f, Color.WHITE, true).apply {
            maxLines = 3; setPadding(0, 0, dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        menyalaIntroText = introLine
        val soundButton = txt(if (Engine.prefs(me).getBoolean("menyala_sound", true)) "SFX ON" else "SFX OFF", 7.5f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = grad(7, 0x333A414A, 0x221A1E24).apply { setStroke(dp(1), 0x55FFFFFF) }
            setPadding(dp(8), dp(5), dp(8), dp(5))
            setOnClickListener {
                val next = !Engine.prefs(me).getBoolean("menyala_sound", true)
                Engine.prefs(me).edit().putBoolean("menyala_sound", next).apply()
                text = if (next) "SFX ON" else "SFX OFF"
            }
        }
        val skipIntro = txt("SKIP INTRO", 7.5f, SILV, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(8), dp(5), dp(8), dp(5))
            background = grad(7, 0x222D333B, 0x11191D23).apply { setStroke(dp(1), 0x44FFFFFF) }
            setOnClickListener {
                menyalaIntroGeneration++; menyalaIntroAnimator?.cancel(); menyalaIntroAnimator = null
                introLine.text = "Intro dilewati • langsung cek Menyala lu."
                Engine.prefs(me).edit().putBoolean("menyala_intro_seen", true).apply()
            }
        }
        menyalaCard.addView(row(introLine, soundButton, skipIntro).apply { gravity = Gravity.CENTER_VERTICAL })
        val stageRow = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(2)) }
        val stageVisual = FrameLayout(me).apply { layoutParams = LinearLayout.LayoutParams(dp(66), dp(66)).apply { rightMargin = dp(8) } }
        val outerRing = View(me).apply { background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(0x082D3540); setStroke(dp(1), 0x5583D9FF)
        } }
        menyalaGlowOuterView = outerRing
        stageVisual.addView(outerRing, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER))
        val glowRing = View(me).apply { background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(0x182D3540); setStroke(dp(1), 0xFF83D9FF.toInt())
        } }
        menyalaGlowView = glowRing
        stageVisual.addView(glowRing, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER))
        val stageIcon = txt("🧊", 29f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
        menyalaIconText = stageIcon
        stageVisual.addView(stageIcon, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
        val particles = listOf("✦", "✧", "•", "✹", "✧", "·").mapIndexed { index, glyph ->
            txt(glyph, if (index % 3 == 0) 12f else 9f, if (index % 2 == 0) 0xFFFFD08A.toInt() else 0xFFFF9A62.toInt(), true).apply {
                alpha = 0f
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
            }.also { stageVisual.addView(it) }
        }
        menyalaMotionParticles = particles
        stageRow.addView(stageVisual)
        val stageColumn = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        val stageLabel = txt("ICE CORE", 10f, Color.WHITE, true)
        menyalaStageText = stageLabel
        val progressLabel = txt("Progress visual hari ini: 0 / 30 menit", 7f, DIM)
        menyalaProgressText = progressLabel
        stageColumn.addView(stageLabel); stageColumn.addView(progressLabel); stageRow.addView(stageColumn)
        menyalaCard.addView(stageRow)
        val summary = txt("Riwayat game: menunggu izin Usage Access…", 7f, DIM).apply { maxLines = 2; setPadding(0, dp(2), 0, dp(4)) }
        menyalaSummaryText = summary; menyalaCard.addView(summary)
        val periods = LinearLayout(me).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        menyalaPeriodButtons.clear()
        listOf("Menit", "Jam", "Hari", "Minggu", "Bulan", "Tahun").forEach { period ->
            val b = txt(period, 6.5f, LIGHT, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(5), dp(5), dp(5), dp(5))
                layoutParams = LinearLayout.LayoutParams(0, dp(28), 1f).apply { rightMargin = dp(2) }
                setOnClickListener { menyalaPeriod = period; styleMenyalaPeriods(); refreshMenyalaData() }
            }
            menyalaPeriodButtons[period] = b; periods.addView(b)
        }
        menyalaCard.addView(periods)
        val historyRows = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, 0) }
        menyalaHistoryRows = historyRows; menyalaCard.addView(historyRows)
        val usageHelp = txt("Riwayat lokal • butuh Usage Access. Total sesi tercatat; animasi evolusi dibatasi agar nggak mendorong main kelamaan.", 6.8f, DIM).apply { maxLines = 3; setPadding(0, dp(5), 0, 0) }
        menyalaCard.addView(usageHelp)
        val refreshMenyala = txt("↻ REFRESH RIWAYAT", 7.5f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = grad(8, 0x333A414A, 0x221A1E24).apply { setStroke(dp(1), 0x55FFFFFF) }
            layoutParams = LinearLayout.LayoutParams(-1, dp(30)).apply { topMargin = dp(5) }
            setOnClickListener { refreshMenyalaData() }
        }
        menyalaCard.addView(refreshMenyala)
        inner.addView(menyalaCard)
        styleMenyalaPeriods()
        refreshMenyalaData()

        // IMZZ MUSICX — native overlay controls: search, preview, lyrics and playlist.
        KtxMusicPlayer.initialize(me)
        inner.addView(anchoredSection("musicx", "IMZZ MUSICX • CASSETTE / MUSIC DECK"))
        val musicCard = LinearLayout(me).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = grad(13, 0x33251A0D, 0xEE0B0906.toInt()).apply { setStroke(dp(1), 0x887C592C.toInt()) }
        }
        val musicReels = LinearLayout(me).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(3))
        }
        val musicReelLeft = txt("◉", 22f, GOLD, true).apply { gravity = Gravity.CENTER }
        val musicReelRight = txt("◉", 22f, GOLD, true).apply { gravity = Gravity.CENTER }
        val musicTapeLabel = txt("IMZZ\nMUSICX", 8f, LIGHT, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), 0)
        }
        musicReels.addView(musicReelLeft, LinearLayout.LayoutParams(dp(48), dp(42)))
        musicReels.addView(musicTapeLabel, LinearLayout.LayoutParams(0, dp(42), 1f))
        musicReels.addView(musicReelRight, LinearLayout.LayoutParams(dp(48), dp(42)))
        val musicSpinLeft = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2100L; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { musicReelLeft.rotation = it.animatedValue as Float }
        }
        val musicSpinRight = ValueAnimator.ofFloat(360f, 0f).apply {
            duration = 2100L; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { musicReelRight.rotation = it.animatedValue as Float }
        }
        val musicNowTitle = txt("BELUM ADA LAGU DIPILIH", 8.5f, GOLD, true).apply { maxLines = 1 }
        val musicNowArtist = txt("Cari lagu SoundCloud dari floating window", 7f, DIM).apply { maxLines = 1 }
        val musicTime = txt("0:00 / 0:00", 7f, LIGHT, true)
        val musicLyricLine = txt("Lirik lagu aktif akan tampil di sini.", 8f, LIGHT, true).apply {
            maxLines = 2; setPadding(dp(5), dp(5), dp(5), dp(5))
            background = grad(8, 0x33271C0E, 0x22100C07)
        }
        val musicStatus = txt("IMZZ MUSICX siap • cari, putar, simpan, dan cari lirik.", 6.8f, DIM).apply { maxLines = 2 }
        val musicQuery = EditText(me).apply {
            hint = "Judul lagu atau artis"
            setSingleLine(true)
            textSize = 9f
            setTextColor(LIGHT)
            setHintTextColor(DIM)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = grad(8, 0x33251B0E, 0x22100C07).apply { setStroke(dp(1), 0x665C4628) }
            setPadding(dp(8), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(4); bottomMargin = dp(4) }
            setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
        }
        val musicSearchResults = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL }
        val musicLyricsResults = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL }
        val musicPlaylistRows = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL }

        fun musicAction(label: String, action: () -> Unit): TextView = txt(label, 6.8f, GOLD, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = grad(7, 0x33291D0D, 0x22110C07).apply { setStroke(dp(1), 0x775C4628) }
            isClickable = true
            setOnClickListener { pop(); action() }
        }
        fun musicTimeLabel(ms: Int): String {
            val seconds = ms.coerceAtLeast(0) / 1000
            return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
        }
        fun musicLrcLine(raw: String, atMs: Int): String {
            if (raw.isBlank()) return "Belum ada lirik untuk lagu ini."
            val pattern = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?](.*)""")
            val lines = raw.lines().mapNotNull { line ->
                val match = pattern.find(line.trim()) ?: return@mapNotNull null
                val fraction = match.groupValues[3].padEnd(3, '0').take(3).toIntOrNull() ?: 0
                val stamp = (match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()) * 1000 + fraction
                stamp to match.groupValues[4].trim()
            }.sortedBy { it.first }
            if (lines.isEmpty()) return raw.lines().firstOrNull { it.isNotBlank() } ?: "♪"
            return lines.lastOrNull { it.first <= atMs }?.second?.ifBlank { "♪" } ?: "♪"
        }
        fun addMusicButtonRow(parent: LinearLayout, vararg labelsAndActions: Pair<String, () -> Unit>) {
            val buttonRow = LinearLayout(me).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            labelsAndActions.forEachIndexed { index, item ->
                val button = musicAction(item.first, item.second)
                val params = LinearLayout.LayoutParams(0, dp(29), 1f)
                if (index > 0) params.leftMargin = dp(4)
                buttonRow.addView(button, params)
            }
            parent.addView(buttonRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3); bottomMargin = dp(3) })
        }
        fun renderMusicPlaylist() {
            musicPlaylistRows.removeAllViews()
            if (KtxMusicPlayer.tracks.isEmpty()) {
                musicPlaylistRows.addView(txt("Playlist masih kosong. Cari lagu lalu tekan + PLAYLIST.", 6.8f, DIM).apply {
                    setPadding(dp(2), dp(5), dp(2), dp(5))
                })
                return
            }
            KtxMusicPlayer.tracks.forEachIndexed { index, track ->
                val itemRow = LinearLayout(me).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(3), dp(2), dp(3))
                    background = if (index == KtxMusicPlayer.currentIndex) grad(7, 0x55452D10, 0x22201308) else grad(7, 0x221D1810, 0x110A0907)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
                }
                val info = LinearLayout(me).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(3), dp(2), dp(3), dp(2))
                    addView(txt(track.title, 7f, LIGHT, true).apply { maxLines = 1 })
                    addView(txt(track.artist + if (track.playable) "" else " • SOURCE ONLY", 6f, DIM).apply { maxLines = 1 })
                    setOnClickListener {
                        if (track.playable) {
                            KtxMusicPlayer.play(index)
                            musicStatus.text = "Memutar ${track.title}."
                        } else musicStatus.text = "Preview tidak tersedia untuk lagu ini."
                    }
                }
                itemRow.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                val play = musicAction(if (track.playable) "PLAY" else "OPEN") {
                    if (track.playable) {
                        KtxMusicPlayer.play(index)
                        musicStatus.text = "Memutar ${track.title}."
                    } else if (track.sourceUrl.isNotBlank()) {
                        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(track.sourceUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        catch (_: Throwable) { musicStatus.text = "Sumber lagu tidak bisa dibuka." }
                    } else musicStatus.text = "Sumber lagu tidak tersedia."
                }
                itemRow.addView(play, LinearLayout.LayoutParams(dp(38), dp(27)).apply { leftMargin = dp(2) })
                val remove = txt("×", 13f, DIM, true).apply {
                    gravity = Gravity.CENTER
                    setOnClickListener { KtxMusicPlayer.remove(index); renderMusicPlaylist(); musicStatus.text = "Track dihapus dari playlist." }
                }
                itemRow.addView(remove, LinearLayout.LayoutParams(dp(24), dp(27)))
                musicPlaylistRows.addView(itemRow)
            }
        }
        fun saveMusicHit(hit: RanzSoundCloudHit, playNow: Boolean) {
            val index = KtxMusicPlayer.addRemoteResult(hit.previewUrl, hit.sourceUrl, hit.title, hit.artist)
            if (index < 0) {
                musicStatus.text = "Lagu tidak bisa disimpan dari hasil ini."
            } else if (playNow && hit.previewUrl != null) {
                KtxMusicPlayer.play(index)
                musicStatus.text = "Memutar preview • ${hit.title}"
            } else if (hit.previewUrl == null) {
                musicStatus.text = "Lagu disimpan • preview tidak tersedia."
            } else {
                musicStatus.text = "${hit.title} ditambahkan ke playlist."
            }
            renderMusicPlaylist()
        }

        val musicPlayerButtons = LinearLayout(me).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(
            musicAction("PREV") { KtxMusicPlayer.previous(); musicStatus.text = "Track sebelumnya." },
            musicAction("PLAY / PAUSE") { KtxMusicPlayer.toggle(); musicStatus.text = "Kontrol pemutar diperbarui." },
            musicAction("NEXT") { KtxMusicPlayer.next(); musicStatus.text = "Track berikutnya." }
        ).forEachIndexed { index, button ->
            val params = LinearLayout.LayoutParams(0, dp(30), 1f)
            if (index > 0) params.leftMargin = dp(4)
            musicPlayerButtons.addView(button, params)
        }
        val musicSearchButton = musicAction("CARI SOUNDCLOUD") {
            val query = musicQuery.text.toString().trim()
            if (query.isBlank()) {
                musicStatus.text = "Masukkan judul lagu atau artis."
            } else {
                musicSearchResults.removeAllViews()
                musicStatus.text = "Sedang mencari musik..."
                RanzzajaahMusicApi.searchSoundCloud(query) { result ->
                    musicSearchResults.removeAllViews()
                    result.onSuccess { hits ->
                        musicStatus.text = if (hits.isEmpty()) "Belum ada hasil musik yang cocok." else "${hits.size} hasil musik ditemukan."
                        hits.take(7).forEach { hit ->
                            val hitRow = LinearLayout(me).apply {
                                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(4), dp(3), dp(2), dp(3))
                                background = grad(7, 0x22271B0C, 0x110A0907)
                                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
                            }
                            val details = LinearLayout(me).apply {
                                orientation = LinearLayout.VERTICAL
                                addView(txt(hit.title, 6.8f, LIGHT, true).apply { maxLines = 2 })
                                addView(txt(hit.artist, 5.8f, DIM).apply { maxLines = 1 })
                                addView(txt(if (hit.previewUrl != null) "PREVIEW READY" else "SOURCE ONLY", 5.5f, GOLD, true))
                            }
                            hitRow.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
                            hitRow.addView(musicAction(if (hit.previewUrl != null) "PLAY" else "SAVE") { saveMusicHit(hit, hit.previewUrl != null) }, LinearLayout.LayoutParams(dp(38), dp(27)).apply { leftMargin = dp(2) })
                            hitRow.addView(musicAction("＋") { saveMusicHit(hit, false) }, LinearLayout.LayoutParams(dp(30), dp(27)).apply { leftMargin = dp(2) })
                            musicSearchResults.addView(hitRow)
                        }
                        renderMusicPlaylist()
                    }.onFailure {
                        musicStatus.text = "Pencarian musik sedang tidak tersedia. Coba lagi."
                    }
                }
            }
            finishPanelEditing(musicQuery)
        }
        val musicLyricsButton = musicAction("CARI LIRIK") {
            val query = musicQuery.text.toString().trim()
            if (query.isBlank()) {
                musicStatus.text = "Masukkan judul lagu atau artis untuk mencari lirik."
            } else {
                musicLyricsResults.removeAllViews()
                musicStatus.text = "Sedang mencari lirik..."
                RanzzajaahMusicApi.searchLyrics(query) { result ->
                    musicLyricsResults.removeAllViews()
                    result.onSuccess { hits ->
                        musicStatus.text = if (hits.isEmpty()) "Lirik belum ditemukan untuk kata kunci ini." else "${hits.size} hasil lirik ditemukan."
                        hits.take(6).forEach { hit ->
                            val lyricRow = LinearLayout(me).apply {
                                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                                setPadding(dp(4), dp(3), dp(2), dp(3))
                                background = grad(7, 0x22271B0C, 0x110A0907)
                                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
                            }
                            val detail = LinearLayout(me).apply {
                                orientation = LinearLayout.VERTICAL
                                addView(txt(hit.title, 6.6f, LIGHT, true).apply { maxLines = 1 })
                                addView(txt(hit.artist.ifBlank { "Lyrics result" }, 5.8f, DIM).apply { maxLines = 1 })
                                addView(txt(if (hit.synced) "SYNCED LYRICS" else "PLAIN LYRICS", 5.4f, GOLD, true))
                            }
                            lyricRow.addView(detail, LinearLayout.LayoutParams(0, -2, 1f))
                            lyricRow.addView(musicAction("PAKAI") {
                                if (KtxMusicPlayer.currentIndex >= 0) {
                                    KtxMusicPlayer.setLyrics(KtxMusicPlayer.currentIndex, hit.lyrics)
                                    musicStatus.text = if (hit.synced) "Lirik tersinkron diterapkan ke track aktif." else "Lirik diterapkan • timestamp tidak tersedia."
                                } else musicStatus.text = "Pilih atau putar lagu dari playlist dahulu."
                            }, LinearLayout.LayoutParams(dp(48), dp(28)))
                            musicLyricsResults.addView(lyricRow)
                        }
                    }.onFailure {
                        musicStatus.text = "Pencarian lirik sedang tidak tersedia. Coba lagi."
                    }
                }
            }
            finishPanelEditing(musicQuery)
        }
        musicCard.addView(musicReels)
        musicCard.addView(musicNowTitle)
        musicCard.addView(musicNowArtist)
        musicCard.addView(musicTime)
        musicCard.addView(musicLyricLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(3) })
        musicCard.addView(musicPlayerButtons)
        musicCard.addView(musicQuery)
        addMusicButtonRow(musicCard, "SOUNDCLOUD" to { musicSearchButton.performClick() }, "LYRICS" to { musicLyricsButton.performClick() })
        musicCard.addView(musicStatus)
        musicCard.addView(txt("SEARCH RESULTS", 6.2f, GOLD, true).apply { setPadding(0, dp(4), 0, dp(2)) })
        musicCard.addView(musicSearchResults)
        musicCard.addView(musicLyricsResults)
        musicCard.addView(txt("PLAYLIST / LIBRARY", 6.2f, GOLD, true).apply { setPadding(0, dp(5), 0, dp(2)) })
        musicCard.addView(musicPlaylistRows)
        inner.addView(musicCard)
        fun refreshMusicPlayerState() {
            val track = KtxMusicPlayer.current()
            musicNowTitle.text = track?.title ?: "BELUM ADA LAGU DIPILIH"
            musicNowArtist.text = track?.artist ?: "Cari lagu SoundCloud dari floating window"
            musicTime.text = "${musicTimeLabel(KtxMusicPlayer.positionMs)} / ${musicTimeLabel(KtxMusicPlayer.durationMs)}"
            musicLyricLine.text = musicLrcLine(track?.lyrics.orEmpty(), KtxMusicPlayer.positionMs)
            if (KtxMusicPlayer.playing) {
                if (!musicSpinLeft.isStarted) musicSpinLeft.start()
                if (!musicSpinRight.isStarted) musicSpinRight.start()
            } else {
                if (musicSpinLeft.isStarted) musicSpinLeft.cancel()
                if (musicSpinRight.isStarted) musicSpinRight.cancel()
                musicReelLeft.rotation = 0f; musicReelRight.rotation = 0f
            }
        }
        val musicStateTicker = object : Runnable {
            override fun run() {
                if (!musicCard.isAttachedToWindow) return
                refreshMusicPlayerState()
                h.postDelayed(this, 450L)
            }
        }
        musicCard.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                h.removeCallbacks(musicStateTicker)
                h.post(musicStateTicker)
                renderMusicPlaylist()
            }
            override fun onViewDetachedFromWindow(view: View) {
                h.removeCallbacks(musicStateTicker)
                musicSpinLeft.cancel(); musicSpinRight.cancel()
            }
        })
        renderMusicPlaylist()
        refreshMusicPlayerState()

        val sc = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarSize = dp(2)
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(2) }
            addView(inner)
        }
        macroScrollView = sc
        scrollMacroAction = { sc.post { macroEditorCard?.let { sc.smoothScrollTo(0, it.top) } } }
        scrollSectionAction = { key -> sectionAnchors[key]?.let { anchor -> sc.post { sc.smoothScrollTo(0, anchor.top.coerceAtLeast(0)) } } }

        val cosmicNav: ViewGroup = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = if (wide) LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(4) }
                else LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(3) }
            background = grad(12, 0x33292D34, 0x2214161B)
        }
        val cosmicNavRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(3), dp(2), dp(3), dp(2)) }
        val cosmicNavItems = listOf("✦ TURBO" to "turbo", "◉ TOOLS" to "tools", "✧ HELP" to "assistant", "⌖ MOUSE" to "mouse", "⌘ PC KEYS" to "keys", "▤ QUICK" to "floating", "▣ MACRO" to "macro", "✧ BUILDER" to "bantu", "◎ TRIGGER" to "trigger", "♫ MUSICX" to "musicx", "🔥 MENYALA" to "menyala")
        val cosmicNavViews = LinkedHashMap<String, TextView>()
        var selectedNav = "turbo"
        fun styleCosmicNav() {
            cosmicNavViews.forEach { (key, view) ->
                val selected = key == selectedNav
                view.background = if (selected) grad(9, ROG_RED, 0xFF704319.toInt()) else grad(9, 0x22383D46, 0x11191D24)
                view.setTextColor(if (selected) Color.WHITE else LIGHT)
            }
        }
        cosmicNavItems.forEach { (label, key) ->
            val navItem = txt(label.substringBefore(' '), 15f, LIGHT, true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(36), if (wide) dp(23) else dp(25))
                setOnClickListener {
                    selectedNav = key; styleCosmicNav()
                    sectionAnchors[key]?.let { anchor -> sc.post { sc.smoothScrollTo(0, anchor.top.coerceAtLeast(0)) } }
                    if (key == "menyala") {
                        menyalaCurrentSection = true
                        startMenyalaIntroIfNeeded()
                        startMenyalaMotion()
                        refreshMenyalaData()
                    } else {
                        menyalaCurrentSection = false
                        stopMenyalaMotion()
                    }
                }
            }
            cosmicNavViews[key] = navItem
            cosmicNavRow.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(if (wide) dp(56) else dp(43), -1).apply { rightMargin = dp(1) }
                addView(navItem)
                addView(txt(label.substringAfter(' '), 5.6f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, 0) })
                setOnClickListener { navItem.performClick() }
            })
        }
        cosmicNav.addView(cosmicNavRow)
        styleCosmicNav()

        fun panelSurface(): GradientDrawable = grad(17, 0xF00A0B10.toInt(), 0xE915171D.toInt()).apply {
            setStroke(dp(1), if (wide) 0xDDE6B45B.toInt() else 0x66A77A3D.toInt())
        }

        // Landscape dibuat sebagai DUA window samping. Area tengah tidak memiliki window overlay,
        // jadi game tetap terlihat dan sentuhan di area tengah tetap diteruskan ke game.
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(5), dp(5), dp(5), dp(5))
            background = panelSurface()
            addView(row(
                txt("KOSMIK TURBOX", if (wide) 9f else 10f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) },
                txt("⇄", 14f, CY, true).apply { setPadding(dp(7), dp(2), dp(7), dp(2)); setOnClickListener { flip() } },
                txt("✕", 13f, CY, true).apply { setPadding(dp(7), dp(2), dp(2), dp(2)); contentDescription = "Tutup panel"; setOnClickListener { if (open) closePanelAction?.invoke() } }
            ).apply { gravity = Gravity.CENTER_VERTICAL })
            if (wide) {
                // Panel kiri khusus kontrol dan navigasi Kosmik TurboX.
                // Seluruh metrik perangkat dipindahkan ke panel System Monitor kanan.
                addView(cosmicNav)
                addView(sc)
            } else {
                addView(row(gauge("fps", "GAME FPS", 120f, CY, 42), gauge("cpu", "CPU", 100f, GOLD, 42),
                    gauge("gpu", "GPU", 100f, 0xFFC4C8CF.toInt(), 42), gauge("bat", "BAT", 100f, Color.WHITE, 42)).apply { setPadding(0, dp(3), 0, 0) })
                addView(row(stat("appfps", "APP FPS", Color.WHITE), stat("therm", "THERM", Color.WHITE),
                    stat("mode", "MODE", Color.WHITE), stat("fpscap", "FRAME CAP", Color.WHITE)).apply { setPadding(0, dp(3), 0, 0) })
                addView(seg)
                addView(allBtn)
                addView(res)
                addView(cosmicNav)
                addView(sc)
            }
        }

        val rightBody: LinearLayout? = if (wide) LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(7), dp(7), dp(7), dp(7))
            background = panelSurface()
            addView(row(
                txt("SYSTEM MONITOR", 8.5f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f); letterSpacing = 0.08f },
                txt("● LIVE", 7f, 0xFFFFD27A.toInt(), true)
            ).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(1), dp(2), dp(4)) })
            addView(txt("▍ REAL-TIME DEVICE METRICS", 7.3f, SILV, true).apply {
                setPadding(dp(2), dp(4), 0, dp(1)); letterSpacing = 0.10f
            })
            addView(row(gauge("fps", "GAME FPS", 120f, CY, 58), gauge("cpu", "CPU", 100f, GOLD, 58)).apply { setPadding(0, dp(2), 0, 0) })
            addView(row(gauge("gpu", "GPU", 100f, 0xFFC4C8CF.toInt(), 58), gauge("bat", "BATTERY", 100f, Color.WHITE, 58)).apply { setPadding(0, dp(2), 0, 0) })
            addView(txt("▍ PERFORMANCE STATUS", 7.3f, SILV, true).apply {
                setPadding(dp(2), dp(5), 0, dp(1)); letterSpacing = 0.10f
            })
            addView(row(stat("appfps", "APP FPS", Color.WHITE), stat("therm", "THERM", Color.WHITE),
                stat("mode", "MODE", Color.WHITE), stat("fpscap", "FRAME CAP", Color.WHITE)).apply { setPadding(0, dp(2), 0, dp(1)) })
            addView(txt("▍ PERFORMANCE PROFILE", 7.3f, SILV, true).apply {
                setPadding(dp(2), dp(5), 0, dp(1)); letterSpacing = 0.10f
            })
            addView(seg)
            addView(allBtn)
            addView(res)
            addView(txt("▍ QUICK CONTROLS", 8f, SILV, true).apply { setPadding(dp(2), dp(6), 0, dp(1)); letterSpacing = 0.12f })
            val quickScroll = ScrollView(me).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(1) }
                isFillViewport = false
            }
            val quickItems = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                addView(row(
                    cell("ram", "Bersih", false, onLong = { Engine.ram(me, true) }, mirror = true) { Engine.ram(me, false) },
                    cell("cache", "Cache", false, mirror = true) { Engine.cache() }))
                addView(row(
                    cell("cool", "Dingin", false, mirror = true) { Engine.pendingin(me) },
                    cell("net", "Wi-Fi", true, mirror = true) { Engine.net(it) }))
                addView(row(
                    cell("dnd", "Notif", true, mirror = true) { Engine.dnd(it) },
                    cell("hp", hpName, false, mirror = true) { Engine.opsiHp(me) }))
                addView(row(
                    cell("hdr", "HDR", true, mirror = true) { Engine.grafik(me, if (it) "Bagus Banget" else "Standar") },
                    cell("pix", "Kotak", true, mirror = true) {
                        val next = if (it) selectedPixelLevel.coerceAtLeast(1) else 0
                        if (!Engine.applyGraphicsLevel(me, next)) {
                            if (Engine.graphicsEnabled(me)) on.add("pix") else on.remove("pix")
                            style("pix")
                        } else {
                            selectedPixelLevel = next
                            refreshPixelLevelButtons()
                        }
                    }))
                addView(txt("PIXEL TEXTURE • LEVEL", 8f, SILV, true).apply { setPadding(dp(2), dp(5), 0, dp(1)) })
                addView(pixelLevelChooser())
                addView(row(
                    cell("rot", "Rotasi", true, mirror = true) { Engine.run("Kunci rotasi", "settings put system accelerometer_rotation ${if (it) 0 else 1}") },
                    cell("shot", "Shot", false, mirror = true) { shot() }))
                addView(row(
                    cell("auto", "Auto FPS", true, mirror = true) { FramePacer.setEnabled(me, it) },
                    cell("file", "File", false, mirror = true) { openFiles() }))
                addView(row(
                    cell("float", "Makro ＋", false, mirror = true) { addMacroPad() },
                    cell("mk", "Tampil/Sembunyi", false, mirror = true) { macroPads?.toggleVisible() }))
            }
            quickScroll.addView(quickItems)
            addView(quickScroll)
        } else null

        Engine.listener = {
            res.text = Engine.log.value.take(160)
            val b = Engine.busy.value
            cells.forEach { (k, v) ->
                v.busy = (k == b) || (k == "all" && Engine.allRun.value) || (k == "mk" && Macro.running)
            }
            cellMirrors.forEach { (k, v) ->
                v.busy = (k == b) || (k == "all" && Engine.allRun.value) || (k == "mk" && Macro.running)
            }
            allT.text = if (Engine.allRun.value) "BERJALAN..." else "OPTIMIZE SEMUA"
        }

        // ---- handle tipis di tepi layar (swipe / klik untuk buka) ----
        val bar = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(LIGHT, DIM)).apply {
                cornerRadius = dp(3).toFloat(); setStroke(dp(1), 0x55000000)
            }
        }
        val handle = FrameLayout(this).apply { addView(bar); alpha = 0.9f }
        fun skinHandle() {
            bar.layoutParams = FrameLayout.LayoutParams(dp(6), dp(64),
                (if (rightSide) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL)
        }

        val hl = lp(0, dp(220)).apply { width = HW; height = HH }
        val safePanelMargin = dp(if (wide) 12 else 5)
        val panelHeight = if (wide) (screen().height() - dp(24)).coerceAtLeast(dp(200)) else minOf(
            dp(400),
            (screen().height() * 0.72f).roundToInt(),
            (screen().height() - dp(72)).coerceAtLeast(dp(280))
        )
        // Two balanced, independent rails. Reserve a predictable touch-through game lane
        // between Kosmik controls (left) and System Monitor (right).
        val centerReserveDp = when {
            availableDp >= 1100 -> 280
            availableDp >= 900 -> 250
            availableDp >= 760 -> 220
            availableDp >= 660 -> 176
            else -> 136
        }
        val railGuttersDp = 40 // outer margins + gap between the panels
        val railSpaceDp = (availableDp - centerReserveDp - railGuttersDp).coerceAtLeast(320)
        val leftRailDp = (railSpaceDp * 0.49f).roundToInt().coerceIn(168, 330)
        val rightRailDp = (railSpaceDp - leftRailDp).coerceIn(176, 340)
        val wideLeftWidth = dp(leftRailDp)
        val wideRightWidth = dp(rightRailDp)
        val pp = lp(0, 0).apply {
            width = if (wide) wideLeftWidth else PW
            height = panelHeight
            flags = if (wide) {
                (flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH) and
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS.inv()
            } else flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        val rpp = if (wide) lp(0, 0).apply {
            width = wideRightWidth
            height = panelHeight
            // Touches outside both rails pass through to the game and are observed to dismiss the overlay.
            flags = (flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH) and
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS.inv()
        } else null
        val frameView: View? = if (wide && rpp != null) {
            val totalWidth = screen().width().toFloat().coerceAtLeast(1f)
            val frameLeft = ((safePanelMargin + wideLeftWidth + dp(8)).toFloat() / totalWidth).coerceIn(0.12f, 0.48f)
            val frameRight = ((screen().width() - safePanelMargin - wideRightWidth - dp(8)).toFloat() / totalWidth).coerceIn(0.52f, 0.88f)
            RogFrameView(this, frameLeft, frameRight).apply {
                visibility = View.INVISIBLE
                isClickable = false
                isFocusable = false
            }
        } else null
        val frameWindowParams = if (frameView != null) WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START } else null

        try { topStrip?.destroy() } catch (_: Throwable) {}
        topStrip = if (wide && frameView != null) {
            val laneL = safePanelMargin + wideLeftWidth + dp(8)
            val laneR = screen().width() - safePanelMargin - wideRightWidth - dp(8)
            TopStrip(
                this, wm, laneL, (laneR - laneL).coerceAtLeast(dp(120)), safePanelMargin + dp(2),
                {
                    foregroundPackage.takeIf { it.isNotBlank() && it != packageName }?.let { pkg ->
                        try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }
                        catch (_: Throwable) { pkg.substringAfterLast('.') }
                    } ?: ""
                },
                { closePanelAction?.invoke() }
            )
        } else null

        fun placeHandle() {
            val scr = screen()
            hl.x = if (rightSide) scr.width() - HW else 0
            hl.y = hl.y.coerceIn(0, maxOf(0, scr.height() - HH))
            if (handle.isAttachedToWindow) wm.updateViewLayout(handle, hl)
        }
        fun placePanel() {
            val scr = screen()
            pp.height = if (wide) panelHeight.coerceAtMost((scr.height() - dp(8)).coerceAtLeast(dp(200))) else minOf(panelHeight, (scr.height() - dp(56)).coerceAtLeast(dp(260)))
            if (wide) {
                pp.width = wideLeftWidth
                pp.x = safePanelMargin
                pp.y = safePanelMargin
                rpp?.let { rightLp ->
                    rightLp.width = wideRightWidth
                    rightLp.height = pp.height
                    rightLp.x = (scr.width() - wideRightWidth - safePanelMargin).coerceAtLeast(wideLeftWidth + dp(24))
                    rightLp.y = safePanelMargin
                    try { rightBody?.let { if (it.isAttachedToWindow) wm.updateViewLayout(it, rightLp) } } catch (_: Throwable) {}
                }
            } else {
                pp.width = PW
                pp.x = if (rightSide) (scr.width() - HW - PW - dp(4)).coerceAtLeast(0) else HW + dp(4)
                pp.y = (hl.y + HH / 2 - pp.height / 2).coerceIn(0, maxOf(0, scr.height() - pp.height))
            }
            try { if (body.isAttachedToWindow) wm.updateViewLayout(body, pp) } catch (_: Throwable) {}
        }
        val fade = Runnable { if (!open) handle.animate().alpha(0.4f).setDuration(400).start() }
        fun scheduleFade() { h.removeCallbacks(fade); h.postDelayed(fade, 2500) }
        fun togglePanel() {
            open = !open
            val leftOffset = if (rightSide) -dp(28).toFloat() else dp(28).toFloat()
            val rightOffset = -leftOffset
            if (open) {
                externalVisible(false)
                macroPads?.setHidden(true)
                placeHandle(); placePanel()
                handle.visibility = View.GONE
                frameView?.visibility = View.VISIBLE
                frameView?.invalidate()
                topStrip?.show()
                body.visibility = View.VISIBLE; body.alpha = 0f; body.translationX = leftOffset
                body.animate().alpha(1f).translationX(0f).setDuration(210).setInterpolator(DecelerateInterpolator()).start()
                rightPanel?.let { side ->
                    if (wideSystemMonitorVisible) {
                        side.visibility = View.VISIBLE; side.alpha = 0f; side.translationX = rightOffset
                        side.animate().alpha(1f).translationX(0f).setDuration(210).setInterpolator(DecelerateInterpolator()).start()
                    } else side.visibility = View.GONE
                }
                poll()
                if (menyalaCurrentSection) { startMenyalaMotion(); refreshMenyalaData() }
            } else {
                try { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(body.windowToken, 0) } catch (_: Throwable) {}
                panelInputFocus(false)
                stopMenyalaMotion()
                frameView?.visibility = View.GONE
                topStrip?.hide()
                body.animate().alpha(0f).translationX(leftOffset).setDuration(155).withEndAction {
                    if (!open) body.visibility = View.GONE
                    syncExternalControls()
                    macroPads?.setHidden(open)
                }.start()
                rightPanel?.animate()?.alpha(0f)?.translationX(rightOffset)?.setDuration(155)?.withEndAction {
                    if (!open) rightPanel?.visibility = View.GONE
                }?.start()
                handle.visibility = View.VISIBLE
                scheduleFade()
            }
        }
        flip = { rightSide = !rightSide; skinHandle(); placeHandle(); if (open) placePanel() }
        openPanelAction = { if (!open) togglePanel() }
        closePanelAction = { if (open) togglePanel() }

        var dX = 0f; var dY = 0f; var sY = 0; var moved = false; var swiped = false
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastHandleDown = SystemClock.uptimeMillis()
                    dX = e.rawX; dY = e.rawY; sY = hl.y; moved = false; swiped = false
                    h.removeCallbacks(fade); handle.animate().alpha(1f).setDuration(100).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - dX; val dy = e.rawY - dY
                    val inward = if (rightSide) -dx else dx
                    if (!swiped && !moved && abs(dx) > abs(dy) && abs(dx) > swipeThreshold) {
                        swiped = true
                        if (inward > 0 && !open) togglePanel() else if (inward < 0 && open && swipeClose) togglePanel()
                    } else if (!swiped && abs(dy) > dp(8)) {
                        moved = true
                        hl.y = (sY + dy).toInt().coerceIn(0, maxOf(0, screen().height() - HH))
                        wm.updateViewLayout(handle, hl); if (open) placePanel()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && !swiped) when (tapAction) {
                        "toggle" -> togglePanel()
                        "open" -> if (!open) togglePanel()
                    }
                    scheduleFade()
                }
                MotionEvent.ACTION_CANCEL -> scheduleFade()
            }
            true
        }
        // Tap in the empty game area closes the overlay. A tap on the opposite rail must
        // not close it, because the left and right rails are separate pass-through windows.
        var lastOutsideDismissAt = 0L
        val outsideListener = View.OnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) {
                val x = e.rawX.toInt()
                val y = e.rawY.toInt()
                fun inside(lp: WindowManager.LayoutParams?): Boolean = lp != null &&
                    x >= lp.x && x < lp.x + lp.width && y >= lp.y && y < lp.y + lp.height
                val touchedAnotherRail = wide && (inside(pp) || inside(rpp))
                val now = SystemClock.uptimeMillis()
                if (!touchedAnotherRail && open && !(wide && TopStrip.pinned(this@FloatingService)) && now - lastHandleDown > 400 && now - lastOutsideDismissAt > 260) {
                    lastOutsideDismissAt = now
                    h.postDelayed({ if (open) togglePanel() }, 70)
                }
            }
            false
        }
        body.setOnTouchListener(outsideListener)
        if (wide) rightBody?.setOnTouchListener(outsideListener)

        body.visibility = View.GONE
        rightBody?.visibility = View.GONE
        skinHandle(); placeHandle(); placePanel()
        if (frameView != null && frameWindowParams != null) {
            try {
                wm.addView(frameView, frameWindowParams)
                landscapeFrame = frameView
            } catch (_: Throwable) { landscapeFrame = null }
        } else landscapeFrame = null
        wm.addView(body, pp)
        if (rightBody != null && rpp != null) {
            try {
                wm.addView(rightBody, rpp)
                rightPanel = rightBody
                rightPanelLp = rpp
            } catch (_: Throwable) { rightPanel = null; rightPanelLp = null }
        }
        wm.addView(handle, hl)
        bubble = handle; panel = body
        if (on.contains("vmouse")) ensurePointer()
        if (on.contains("cursor")) { ensureCursor(); syncCursorPosition(); refreshTouchFollow() }
        if (on.contains("monitor") && !wide) { createMonitorCard(); monitorOpen = monitorCard != null }
        if (wide && !wideSystemMonitorVisible) rightBody?.visibility = View.GONE
        syncExternalControls()
        scheduleFade()
    }

    private fun downloadButtonProgress(statusView: TextView, link: String) {
        thread(name = "Kosmik-Floating-Direct-Download") {
            try {
                val file = FileCenterStore.downloadDirect(this@FloatingService, link) { copied, total ->
                    val now = if (total > 0L) "${(copied * 100L / total).coerceIn(0, 100)}%" else "${copied / 1024L} KB"
                    h.post { statusView.text = "Download berjalan • $now" }
                }
                h.post {
                    statusView.text = "Download selesai • ${file.name} • tersimpan di File Center"
                    Engine.say("File berhasil disimpan ke File Center")
                }
            } catch (t: Throwable) {
                h.post { statusView.text = "Download gagal • ${t.message ?: "periksa tautan"}" }
            }
        }
    }

    /** Membuka pemilih file sistem Android (SAF), tanpa meminta izin akses semua file. */
    private fun openFiles() {
        if (open) closePanelAction?.invoke()
        val filesApp = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_FILES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(filesApp)
        } catch (_: Throwable) {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(picker)
            } catch (_: Throwable) {
                try {
                    startActivity(Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "*/*"
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                } catch (_: Throwable) {
                    Engine.say("Aplikasi File dan pemilih berkas tidak tersedia pada perangkat ini.")
                }
            }
        }
    }

    private fun shot() {
        if (!Engine.ready()) { Engine.say("Shizuku belum aktif, screenshot gagal."); return }
        panel?.visibility = View.INVISIBLE; rightPanel?.visibility = View.INVISIBLE; landscapeFrame?.visibility = View.INVISIBLE
        bubble?.visibility = View.INVISIBLE; pointer?.visibility = View.INVISIBLE
        cursorOverlay?.visibility = View.INVISIBLE; monitorCard?.visibility = View.INVISIBLE
        h.postDelayed({
            thread {
                val b = Engine.shot()
                if (b != null && b.size > 1000) java.io.File(filesDir, "shot.png").writeBytes(b)
                h.post {
                    panel?.visibility = if (open) View.VISIBLE else View.GONE
                    rightPanel?.visibility = if (open) View.VISIBLE else View.GONE
                    landscapeFrame?.visibility = if (open) View.VISIBLE else View.GONE
                    bubble?.visibility = View.VISIBLE
                    pointer?.visibility = if (on.contains("vmouse")) View.VISIBLE else View.GONE
                    cursorOverlay?.visibility = if (on.contains("cursor")) View.VISIBLE else View.GONE
                    monitorCard?.visibility = if (monitorOpen) View.VISIBLE else View.GONE
                    if (b != null && b.size > 1000) {
                        val saved = java.io.File(filesDir, "shot.png")
                        macroPreview?.setImageBitmap(BitmapFactory.decodeFile(saved.path))
                        macroStatus?.text = "Screenshot tersimpan • tap titik atau geser di gambar untuk menambah langkah"
                        Engine.say("Screenshot tersimpan • lanjut racik makro langsung dari sidebar")
                    } else Engine.say("Screenshot gagal, cek Shizuku.")
                }
            }
        }, 350)
    }

    override fun onDestroy() {
        open = false; Engine.listener = null; Macro.stop(); FrameMonitor.stopCapture(); stopTouchFollow()
        h.removeCallbacksAndMessages(null)
        stopMenyalaMotion()
        removeExternalControlBar()
        try { macroPads?.destroy() } catch (_: Throwable) {}
        macroPads = null
        try { topStrip?.destroy() } catch (_: Throwable) {}
        topStrip = null
        try { displayManager.unregisterDisplayListener(displayListener) } catch (_: Throwable) {}
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { cursorOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { monitorCard?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { touchCalibrationOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        TouchControlAccessibilityService.current?.releaseAll()
        try { toneGenerator?.release() } catch (_: Throwable) {}
        try { rightPanel?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { landscapeFrame?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { bubble?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { panel?.let { wm.removeView(it) } } catch (_: Throwable) {}
        super.onDestroy()
    }
}
