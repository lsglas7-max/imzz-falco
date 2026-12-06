package com.imzyy.kosmikturbox

import android.app.*
import android.app.usage.UsageStatsManager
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

private data class FloatingKeyControl(val name: String, val spec: String)
private data class ExternalControl(val type: String, val label: String, val payload: String, val scope: String)
private data class FloatingGameUsage(val packageName: String, val label: String, val millis: Long)
private data class FloatingMenyalaUsage(val todayMillis: Long, val games: List<FloatingGameUsage>, val evolutionMillis: Long)

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: LinearLayout? = null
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
    private val displayManager by lazy { getSystemService(DISPLAY_SERVICE) as DisplayManager }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) { h.postDelayed({ repositionFloatingControls() }, 140) }
    }
    private val pointerRestore = Runnable {
        pointerLp?.let { p ->
            p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            try { pointer?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
    }
    private var monitorCard: LinearLayout? = null
    private var monitorLp: WindowManager.LayoutParams? = null
    private var monitorOpen = false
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
    private var externalToggleText: TextView? = null
    private var refreshExternalRowsAction: (() -> Unit)? = null
    private var refreshFloatingOptionsAction: (() -> Unit)? = null
    private var foregroundPackage = ""
    private var foregroundIsGame = false
    private var foregroundPollPending = false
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
    private val LIGHT = 0xFFF5F6F8.toInt(); private val SILV = 0xFFB4B8BF.toInt(); private val INK = 0xFF0B0B0D.toInt()
    private val CY = 0xFFE6E8EC.toInt(); private val GOLD = 0xFFB4B8BF.toInt(); private val DIM = 0xFF9A9EA6.toInt()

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
            monitorTexts["package"]?.text = "Shizuku belum diberi izin"
            foregroundPackage = ""
            foregroundIsGame = false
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
                        foregroundPackage = ""
                        foregroundIsGame = false
                        syncExternalControls()
                        return@post
                    }
                    if (appPackage.isNotBlank()) {
                        foregroundPackage = appPackage
                        foregroundIsGame = isGame
                        syncExternalControls()
                    }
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

    private fun pollForegroundOnly() {
        if (foregroundPollPending) return
        if (!Engine.ready()) {
            foregroundPackage = ""
            foregroundIsGame = false
            syncExternalControls()
            return
        }
        foregroundPollPending = true
        FrameMonitor.stopCapture()
        thread {
            val output = try { Engine.sh(FrameMonitor.foregroundPackageCommand()) } catch (_: Throwable) { "" }
            val pkg = Regex("FOREGROUND_PKG:([A-Za-z0-9_.]+)").find(output)?.groupValues?.get(1).orEmpty()
            h.post {
                foregroundPackage = pkg
                foregroundIsGame = pkg.isNotBlank() && Engine.isGamePackage(this@FloatingService, pkg)
                syncExternalControls()
                foregroundPollPending = false
            }
        }
    }

    private fun readExternalControls(): MutableList<ExternalControl> {
        val raw = Engine.prefs(this).getString("external_controls", "") ?: ""
        return raw.lineSequence().mapNotNull { line ->
            val p = line.split("|", limit = 4)
            if (p.size != 4) null else ExternalControl(p[0], p[1].take(18), p[2], p[3])
        }.filter { item ->
            item.label.isNotBlank() && item.scope in setOf("ALL", "GAME", "APPS") &&
                ((item.type == "M" && item.payload.toIntOrNull() in 1..3) ||
                 (item.type == "K" && validKeySpec(item.payload)) ||
                 (item.type == "B" && item.payload == "bantu") ||
                 (item.type == "S" && item.payload == "stop"))
        }.take(12).toMutableList()
    }

    private fun saveExternalControls(items: List<ExternalControl>) {
        val raw = items.take(12).joinToString("\n") { item ->
            val label = item.label.replace("|", " ").replace("\n", " ").take(18)
            "${item.type}|$label|${item.payload}|${item.scope}"
        }
        Engine.prefs(this).edit().putString("external_controls", raw).apply()
        externalBarSignature = ""
        syncExternalControls()
    }

    private fun targetScopeSpinner(prefKey: String): Spinner {
        val values = arrayOf("GAME SAJA", "APP / UI HP SAJA", "SEMUA APLIKASI")
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@FloatingService, android.R.layout.simple_spinner_dropdown_item, values)
            layoutParams = LinearLayout.LayoutParams(-1, dp(38))
        }
        val saved = Engine.prefs(this).getString(prefKey, "GAME") ?: "GAME"
        spinner.setSelection(when (saved) { "APPS" -> 1; "ALL" -> 2; else -> 0 }, false)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val scope = when (position) { 0 -> "GAME"; 1 -> "APPS"; else -> "ALL" }
                Engine.prefs(this@FloatingService).edit().putString(prefKey, scope).apply()
            }
        }
        return spinner
    }

    private fun selectedScope(spinner: Spinner): String = when (spinner.selectedItemPosition) {
        0 -> "GAME"; 1 -> "APPS"; else -> "ALL"
    }

    /** Adds a real launchable control to the external overlay from its own editor section. */
    private fun addExternalControlFromSection(control: ExternalControl, source: String) {
        val current = readExternalControls()
        if (current.any { it.type == control.type && it.label.equals(control.label, true) && it.payload == control.payload && it.scope == control.scope }) {
            Engine.say("${control.label} sudah ada di tombol luar • ubah target atau pakai tombol yang tersimpan")
            return
        }
        if (current.size >= 12) {
            Engine.say("Quick Controls penuh • hapus satu tombol dulu (maksimal 12)")
            return
        }
        current.add(control)
        Engine.prefs(this).edit().putBoolean("external_controls_enabled", true).apply()
        saveExternalControls(current)
        externalToggleText?.text = "QUICK BAR: ON • KETUK UNTUK SEMBUNYIKAN"
        refreshExternalRowsAction?.invoke()
        refreshFloatingOptionsAction?.invoke()
        if (Engine.ready()) {
            pollForegroundOnly()
            Engine.say("${control.label} dari $source ditambahkan • target ${control.scope} • tutup sidebar untuk pakai")
        } else {
            Engine.say("${control.label} disimpan • izinkan Shizuku agar deteksi game dan kontrol bisa aktif")
        }
    }

    private fun scopeAllows(scope: String): Boolean = when (scope) {
        "GAME" -> foregroundPackage.isNotBlank() && foregroundIsGame
        "APPS" -> foregroundPackage.isNotBlank() && !foregroundIsGame
        else -> true
    }

    private fun removeExternalControlBar() {
        try { externalBar?.let { wm.removeView(it) } } catch (_: Throwable) {}
        externalBar = null
        externalBarLp = null
        externalBarSignature = ""
    }

    private fun syncExternalControls() {
        if (!::wm.isInitialized) return
        if (!externalControlsArmed()) {
            removeExternalControlBar()
            return
        }
        val all = readExternalControls()
        val visible = all.filter { scopeAllows(it.scope) }
        if (open || visible.isEmpty()) {
            externalBar?.visibility = View.GONE
            return
        }
        val signature = visible.joinToString(";") { "${it.type}:${it.label}:${it.payload}:${it.scope}" }
        if (externalBar != null && externalBarSignature == signature) {
            externalBar?.visibility = View.VISIBLE
            return
        }
        removeExternalControlBar()
        createExternalControlBar(visible, signature)
    }

    private fun createExternalControlBar(items: List<ExternalControl>, signature: String) {
        val bounds = wm.currentWindowMetrics.bounds
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(5), dp(7), dp(6))
            background = LayerDrawable(arrayOf(grad(13, 0xAAFFFFFF.toInt(), 0x22FFFFFF), grad(12, 0xF20E0F12.toInt(), 0xF21D1E22.toInt()))).apply {
                setLayerInset(1, dp(1), dp(1), dp(1), dp(1))
            }
            elevation = dp(14).toFloat()
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val grip = txt("⠿ QUICK CONTROLS • DRAG", 7.2f, SILV, true).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(24), 1f)
            gravity = Gravity.CENTER_VERTICAL
        }
        val hide = txt("×", 15f, Color.WHITE, true).apply {
            setPadding(dp(7), 0, dp(3), 0)
            setOnClickListener {
                Engine.prefs(this@FloatingService).edit().putBoolean("external_controls_enabled", false).apply()
                externalToggleText?.text = "QUICK BAR: OFF • KETUK UNTUK TAMPILKAN"
                removeExternalControlBar()
                Engine.say("Tombol luar disembunyikan • aktifkan lagi dari menu QUICK")
            }
        }
        header.addView(grip); header.addView(hide); root.addView(header)
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        items.forEach { item ->
            val button: View = if (item.type == "K") {
                // Minecraft-Java-inspired raised keycap: visible name on top, actual key chord below.
                txt("${item.label.uppercase().take(9)}\n${item.payload.uppercase().take(11)}", 7.8f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(3), dp(4), dp(3))
                    setLineSpacing(-dp(1).toFloat(), 1f)
                    layoutParams = LinearLayout.LayoutParams(dp(58), dp(48)).apply { rightMargin = dp(5) }
                    background = grad(7, 0xFF59616B.toInt(), 0xFF343B45.toInt(), 0xFF20252C.toInt()).apply {
                        setStroke(dp(2), 0xFFB5BDC7.toInt())
                    }
                    elevation = dp(4).toFloat()
                    contentDescription = "PC key ${item.label}, ${item.payload}. Ketuk untuk tekan, tahan untuk long press."
                    tooltipText = "${item.label} • ${item.payload}"
                    setOnClickListener {
                        if (!scopeAllows(item.scope)) Engine.say("${item.label} hanya aktif pada target ${item.scope}")
                        else if (!Engine.ready()) Engine.say("Izinkan Shizuku dulu untuk menjalankan PC Key")
                        else { dispatchFloatingKey(FloatingKeyControl(item.label, item.payload)); clickTone(item.payload) }
                    }
                    setOnLongClickListener {
                        if (!scopeAllows(item.scope)) Engine.say("${item.label} hanya aktif pada target ${item.scope}")
                        else if (!Engine.ready()) Engine.say("Izinkan Shizuku dulu untuk menjalankan PC Key")
                        else { dispatchFloatingKey(FloatingKeyControl(item.label, item.payload), hold = true); clickTone(item.payload) }
                        true
                    }
                }
            } else {
                val label = when (item.type) { "M" -> "▶ ${item.label}"; "B" -> "✎ ${item.label}"; "S" -> "■ ${item.label}"; else -> item.label }
                txt(label, 8.5f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(11), dp(8), dp(11), dp(8))
                    layoutParams = LinearLayout.LayoutParams(-2, dp(36)).apply { rightMargin = dp(5) }
                    background = grad(9, 0x554A535F, 0x33252A31).apply { setStroke(dp(1), 0x88FFFFFF.toInt()) }
                    setOnClickListener {
                        if (!scopeAllows(item.scope)) {
                            Engine.say("Tombol ${item.label} tidak aktif untuk aplikasi ini")
                        } else when (item.type) {
                            "B" -> {
                                openPanelAction?.invoke()
                                h.postDelayed({ scrollSectionAction?.invoke("bantu") }, 260)
                            }
                            "S" -> {
                                Macro.stop()
                                Engine.say("Makro dihentikan dari Quick Controls ■")
                            }
                            "M" -> {
                                val slotNo = item.payload.toIntOrNull() ?: 1
                                if (!Macro.hasSteps(this@FloatingService, slotNo)) showMacroComposer(slotNo)
                                else if (!Engine.ready()) Engine.say("Izinkan Shizuku dulu untuk menjalankan makro")
                                else Macro.runSlot(this@FloatingService, slotNo)
                            }
                        }
                    }
                    setOnLongClickListener {
                        openPanelAction?.invoke()
                        h.postDelayed({ scrollSectionAction?.invoke(when (item.type) { "M", "S" -> "macro"; "B" -> "bantu"; else -> "keys" }) }, 250)
                        true
                    }
                }
            }
            buttons.addView(button)
        }
        scroller.addView(buttons); root.addView(scroller)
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
        if (intent?.action == ACTION_REBUILD && bubble != null) rebuildUi()
        return START_STICKY
    }

    private fun rebuildUi() {
        val keepMonitor = Engine.prefs(this).getBoolean("monitor_enabled", false)
        try { monitorCard?.let { wm.removeView(it) } } catch (_: Throwable) {}
        monitorCard = null; monitorLp = null; monitorTexts.clear(); monitorIcon = null; monitorIconPackage = ""; monitorOpen = false
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { cursorOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        pointer = null; pointerLp = null; cursorOverlay = null; cursorLp = null
        macroEditorCard = null; macroScrollView = null; macroEditorStatus = null
        openPanelAction = null; scrollMacroAction = null; scrollSectionAction = null; refreshMacroStepsAction = null
        externalToggleText = null
        refreshExternalRowsAction = null; refreshFloatingOptionsAction = null
        removeExternalControlBar()
        menyalaMotionAnimator?.cancel(); menyalaMotionAnimator = null
        try { bubble?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { panel?.let { wm.removeView(it) } } catch (_: Throwable) {}
        bubble = null; panel = null; open = false
        tv.clear(); cells.clear(); segs.clear(); on.clear(); triggerLabelViews.clear(); macroSlotViews.clear()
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

    private fun readFloatingKeys(): MutableList<FloatingKeyControl> {
        val raw = Engine.prefs(this).getString("floating_key_controls", "") ?: ""
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size != 2) null else FloatingKeyControl(parts[0].take(16), parts[1].uppercase())
        }.filter { it.name.isNotBlank() && validKeySpec(it.spec) }.take(16).toMutableList()
    }

    private fun saveFloatingKeys(items: List<FloatingKeyControl>) {
        val encoded = items.take(16).joinToString("\n") {
            "${it.name.replace("|", "").replace("\n", " ").take(16)}|${it.spec}"
        }
        Engine.prefs(this).edit().putString("floating_key_controls", encoded).apply()
    }

    private val keyCodes = mapOf(
        "SPACE" to 62, "ENTER" to 66, "ESC" to 111, "TAB" to 61, "SHIFT" to 59,
        "CTRL" to 113, "ALT" to 57, "BACK" to 4, "UP" to 19, "DOWN" to 20,
        "LEFT" to 21, "RIGHT" to 22, "BACKSPACE" to 67, "DELETE" to 112,
        "HOME" to 3, "END" to 123, "PAGEUP" to 92, "PAGEDOWN" to 93,
        "F1" to 131, "F2" to 132, "F3" to 133, "F4" to 134, "F5" to 135, "F6" to 136,
        "F7" to 137, "F8" to 138, "F9" to 139, "F10" to 140, "F11" to 141, "F12" to 142,
        "GAMEPAD_A" to 96, "GAMEPAD_B" to 97,
        "GAMEPAD_X" to 99, "GAMEPAD_Y" to 100
    )

    private fun keyCode(token: String): Int? {
        val t = token.uppercase()
        keyCodes[t]?.let { return it }
        if (t.length == 1 && t[0] in 'A'..'Z') return 29 + (t[0] - 'A')
        if (t.length == 1 && t[0] in '0'..'9') return if (t[0] == '0') 7 else 7 + (t[0] - '1') + 1
        return null
    }

    private fun validKeySpec(spec: String): Boolean {
        if (spec.uppercase() == "WASD") return true
        val tokens = spec.uppercase().split("+").map { it.trim() }
        if (tokens.isEmpty() || tokens.size > 4 || tokens.any { it.isBlank() }) return false
        if (tokens.size > 1 && tokens.any { it in setOf("LEFT_CLICK", "RIGHT_CLICK", "SCROLL_UP", "SCROLL_DOWN") }) return false
        return tokens.all { it in setOf("LEFT_CLICK", "RIGHT_CLICK", "SCROLL_UP", "SCROLL_DOWN") || keyCode(it) != null }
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
        if (!Engine.ready()) { Engine.say("Shizuku belum aktif • izinkan dulu biar tombol PC jalan"); return }
        val tokens = if (control.spec.equals("WASD", true)) listOf("W", "A", "S", "D")
            else control.spec.uppercase().split("+").map { it.trim() }
        val script = when {
            tokens.size == 1 && tokens[0] == "LEFT_CLICK" -> "input mouse tap $mouseX $mouseY"
            tokens.size == 1 && tokens[0] == "RIGHT_CLICK" -> "input gamepad keyevent 97"
            tokens.size == 1 && tokens[0] == "SCROLL_UP" -> "input mouse scroll $mouseX $mouseY --axis VSCROLL,2"
            tokens.size == 1 && tokens[0] == "SCROLL_DOWN" -> "input mouse scroll $mouseX $mouseY --axis VSCROLL,-2"
            else -> {
                val codes = tokens.mapNotNull { keyCode(it) }
                if (codes.isEmpty()) return
                val codeList = codes.joinToString(" ")
                val gamepad = tokens.all { it.startsWith("GAMEPAD_") }
                when {
                    gamepad -> "input gamepad keyevent $codeList"
                    codes.size == 1 && hold -> {
                        // Android 16+ accepts a specific key-down duration; older builds use longpress.
                        "SDK=\$(getprop ro.build.version.sdk); if [ \"\$SDK\" -ge 36 ]; then input keyevent --duration 650 ${codes.first()}; else input keyevent --longpress ${codes.first()}; fi"
                    }
                    codes.size == 1 -> "input keyevent ${codes.first()}"
                    else -> {
                        // Android 14+ supports keycombination so one custom button can send a chord.
                        "SDK=\$(getprop ro.build.version.sdk); if [ \"\$SDK\" -ge 34 ]; then input keycombination -t 55 $codeList; else " +
                            codes.joinToString("; ") { "input keyevent $it" } + "; fi"
                    }
                }
            }
        }
        thread { Engine.sh(script) }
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
            button.background = if (selected) grad(7, 0xFFE6E8EC.toInt(), 0xFFB4B8BF.toInt())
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

    companion object { const val ACTION_REBUILD = "com.imzyy.kosmikturbox.REBUILD_FLOATING_PANEL" }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("kt", "Kosmik TurboX", NotificationManager.IMPORTANCE_LOW))
        val nt = Notification.Builder(this, "kt").setContentTitle("Kosmik TurboX aktif")
            .setSmallIcon(android.R.drawable.ic_menu_compass).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, nt, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, nt)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        displayManager.registerDisplayListener(displayListener, h)
        buildUi()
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

    private fun style(id: String) { cells[id]?.active = on.contains(id) }

    private fun View.pop() {
        animate().cancel(); scaleX = 0.86f; scaleY = 0.86f
        animate().scaleX(1f).scaleY(1f).setDuration(160).start()
    }

    private fun cell(id: String, label: String, toggle: Boolean, onLong: (() -> Unit)? = null, f: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(4) }
        val c = IkonView(this@FloatingService, id).apply {
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setOnClickListener { v ->
                v.pop()
                if (toggle) { if (!on.remove(id)) on.add(id); style(id); f(on.contains(id)) } else f(true)
            }
            if (onLong != null) setOnLongClickListener { v -> v.pop(); onLong(); true }
        }
        cells[id] = c; style(id)
        val title = txt(label, 10f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) }
        if (id.startsWith("trig")) triggerLabelViews[id] = title
        addView(c); addView(title)
    }

    private fun chipCell(label: String, awal: String, tap: (TextView) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(6) }
        val t = txt(awal, 11f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            background = grad(12, 0x1AFFFFFF, 0x0DFFFFFF).apply { setStroke(dp(1), 0x44FFFFFF) }
            setOnClickListener { v -> v.pop(); tap(this) }
        }
        addView(t); addView(txt(label, 8.5f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
    }

    private fun sec(s: String) = txt(s, 7.5f, DIM, true).apply { setPadding(dp(2), dp(6), 0, 0); letterSpacing = 0.12f }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; v.forEach { addView(it) }
    }

    private fun selectSeg(i: Int) {
        segs.forEachIndexed { k, t ->
            t.background = if (k == i) grad(10, LIGHT, SILV) else null
            t.setTextColor(if (k == i) INK else DIM)
        }
    }

    private fun buildUi() {
        val me = this
        fun screen() = wm.currentWindowMetrics.bounds
        val density = resources.displayMetrics.density
        val availableDp = (screen().width() / density).roundToInt()
        val wantedWidth = Engine.prefs(this).getInt("panel_width_dp", 248).coerceIn(240, 256)
        val PW = dp(minOf(wantedWidth, (availableDp - 36).coerceAtLeast(232)))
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
        if (FramePacer.isEnabled(this)) on.add("auto")
        if (Engine.prefs(this).getBoolean("vmouse_enabled", false)) on.add("vmouse")
        if (Engine.prefs(this).getBoolean("cursor_enabled", false)) on.add("cursor")
        if (Engine.prefs(this).getBoolean("pc_key_preview_enabled", true)) on.add("dock")
        if (Engine.prefs(this).getBoolean("monitor_enabled", false)) on.add("monitor")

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
                    Engine.blok(me, if (it) Engine.prefs(me).getInt("lv_" + Engine.pkg(me), 2) else 0) }))
            addView(anchoredSection("tools", "ALAT"))
            addView(row(
                cell("rot", "Rotasi", true) {
                    Engine.run("Kunci rotasi", "settings put system accelerometer_rotation ${if (it) 0 else 1}") },
                cell("shot", "Shot", false) { shot() },
                cell("app", "Buka", false) { startActivity(Intent(me, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                cell("monitor", "Monitor", true) { showMonitor(it) }))
            addView(row(
                cell("auto", "Auto FPS", true) { FramePacer.setEnabled(me, it) },
                cell("vmouse", "Mouse", true) { enabled ->
                    Engine.prefs(me).edit().putBoolean("vmouse_enabled", enabled).apply()
                    if (enabled) { ensurePointer(); Engine.say("Virtual Mouse aktif • drag ikon untuk pindah, tap untuk klik") }
                    else { removePointer(); Engine.say("Virtual Mouse dimatikan") }
                },
                cell("cursor", "Cursor", true) { enabled ->
                    Engine.prefs(me).edit().putBoolean("cursor_enabled", enabled).apply()
                    if (enabled) { ensureCursor(); syncCursorPosition(); Engine.say("Cursor-only aktif • gerakkan lewat touchpad, Virtual Mouse tidak perlu dinyalakan") }
                    else { removeCursor(); Engine.say("Cursor disembunyikan") }
                },
                cell("dock", "Key Preview", true) { enabled ->
                    Engine.prefs(me).edit().putBoolean("pc_key_preview_enabled", enabled).apply()
                    pcKeyPreviewContainer?.visibility = if (enabled) View.VISIBLE else View.GONE
                    Engine.say(if (enabled) "Preview kontrol PC ditampilkan" else "Preview kontrol PC disembunyikan")
                }))
            addView(anchoredSection("mouse", "VIRTUAL MOUSE • TOUCHPAD / CURSOR-ONLY"))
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
            addView(row(
                chipCell("Scroll", "↑") { injectMouse("input mouse scroll $mouseX $mouseY --axis VSCROLL,2") },
                chipCell("Scroll", "↓") { injectMouse("input mouse scroll $mouseX $mouseY --axis VSCROLL,-2") },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }))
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
                },
                chipCell("Suara tombol", if (Engine.prefs(me).getBoolean("key_sounds_enabled", true)) "ON" else "OFF") { t ->
                    val next = !Engine.prefs(me).getBoolean("key_sounds_enabled", true)
                    Engine.prefs(me).edit().putBoolean("key_sounds_enabled", next).apply(); t.text = if (next) "ON" else "OFF"
                },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }))
            addView(anchoredSection("keys", "CUSTOM PC KEYS • MINECRAFT JAVA CONTROL EDITOR"))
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
            val savedKeyRows = LinearLayout(me).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(3), 0, 0) }
            val pcQuickScope = targetScopeSpinner("pc_keys_quick_scope").apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(3) }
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
            var refreshExternalOptions: (() -> Unit)? = null
            val saveKeyButton = txt("＋ SIMPAN & TAMPILKAN TOMBOL", 8f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = grad(9, 0x443B424C, 0x221C2027).apply { setStroke(dp(1), 0x77FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(35)).apply { topMargin = dp(3) }
            }
            fun renderSavedKeys() {
                savedKeyRows.removeAllViews()
                readFloatingKeys().forEachIndexed { index, control ->
                    val name = txt("${control.name}  •  ${control.spec}  ·  EDIT", 8f, Color.WHITE, true).apply {
                        layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f); gravity = Gravity.CENTER_VERTICAL
                        setOnClickListener {
                            editingKeyIndex = index
                            keyNameField.setText(control.name)
                            keySpecField.setText(control.spec)
                            saveKeyButton.text = "SIMPAN PERUBAHAN TOMBOL"
                            Engine.say("Mode edit ${control.name} • ubah nama atau kode lalu simpan")
                        }
                    }
                    val run = txt("▶", 9f, Color.WHITE, true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(8), dp(4), dp(8), dp(4))
                        background = grad(7, 0x333A4A3A, 0x22151F18).apply { setStroke(dp(1), 0x6677DD99) }
                        setOnClickListener { dispatchFloatingKey(control); clickTone(control.spec) }
                    }
                    val addOutside = txt("＋ LUAR", 7.2f, Color.WHITE, true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(6), dp(5), dp(6), dp(5))
                        background = grad(7, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                        setOnClickListener {
                            val scope = selectedScope(pcQuickScope)
                            addExternalControlFromSection(ExternalControl("K", control.name, control.spec, scope), "PC Keys")
                        }
                    }
                    val delete = txt("HAPUS", 7.5f, 0xFFFFB7B7.toInt(), true).apply {
                        gravity = Gravity.CENTER; setPadding(dp(8), dp(5), dp(8), dp(5))
                        background = grad(7, 0x332D1518, 0x22150D0F).apply { setStroke(dp(1), 0x66FF7777) }
                        setOnClickListener {
                            val next = readFloatingKeys(); if (index in next.indices) next.removeAt(index)
                            if (editingKeyIndex == index) {
                                editingKeyIndex = -1; keyNameField.setText(""); keySpecField.setText("")
                                saveKeyButton.text = "＋ SIMPAN & TAMPILKAN TOMBOL"
                            } else if (editingKeyIndex > index) editingKeyIndex--
                            saveFloatingKeys(next); renderSavedKeys(); refreshExternalOptions?.invoke()
                            Engine.say("Tombol ${control.name} dihapus • daftar Quick Buttons diperbarui")
                        }
                    }
                    savedKeyRows.addView(row(name, run, addOutside, delete))
                }
                savedKeyRows.visibility = if (Engine.prefs(me).getBoolean("pc_saved_controls_visible", true)) View.VISIBLE else View.GONE
            }
            addView(row(keyNameField, keySpecField).apply { setPadding(0, dp(3), 0, 0) })
            addView(keyPreviewBox)
            addView(savedControlsToggle)
            addView(txt("TARGET PC KEYS LUAR • pilih GAME agar keycap hanya muncul saat game yang dikenali sedang aktif", 7f, SILV, true).apply { setPadding(dp(2), dp(5), dp(2), 0) })
            addView(pcQuickScope)
            addView(txt("Dari Imzyy: ketuk keycap untuk meracik kombinasi, misalnya C lalu V jadi C+V. Isi nama tombol dan SIMPAN. Di daftar tombol, tekan ＋ LUAR untuk memasukkannya ke overlay; pilih GAME SAJA supaya muncul hanya ketika package game terdeteksi. EDIT untuk ubah, HAPUS untuk buang. Di keycap luar: ketuk = kirim key, tahan = long press sekitar 650 ms. Game harus menerima input keyboard eksternal agar tombol bisa dipakai.", 7f, DIM).apply {
                maxLines = 6; setPadding(dp(2), dp(3), dp(2), dp(3))
            })
            saveKeyButton.setOnClickListener {
                val label = keyNameField.text.toString().trim().replace("|", "").take(16)
                val spec = keySpecField.text.toString().trim().uppercase().replace(" ", "")
                if (label.isBlank()) { Engine.say("Kasih nama tombol dulu, bro") }
                else if (!validKeySpec(spec)) { Engine.say("Kode tombol belum valid • contoh SPACE atau C+V") }
                else {
                    val items = readFloatingKeys()
                    if (editingKeyIndex in items.indices) {
                        items[editingKeyIndex] = FloatingKeyControl(label, spec)
                        saveFloatingKeys(items); Engine.say("Tombol $label diperbarui")
                    } else if (items.size >= 16) {
                        Engine.say("Maksimal 16 tombol custom")
                    } else {
                        items.add(FloatingKeyControl(label, spec)); saveFloatingKeys(items)
                        Engine.say("Tombol $label disimpan • gunakan dari QUICK KEYS di sidebar")
                    }
                    editingKeyIndex = -1
                    saveKeyButton.text = "＋ SIMPAN & TAMPILKAN TOMBOL"
                    renderSavedKeys(); keyNameField.setText(""); keySpecField.setText("")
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
            externalCard.addView(txt("Dari Imzyy: ini tempat bikin tombol luar sidebar. Pilih S1-S3 buat menjalankan makro; slot kosong akan langsung membuka BUILDER. Pilih BANTU buat buka editor, STOP buat menghentikan racikan, atau PC Key tersimpan buat kirim tombol. Tentukan target GAME / APP-UI / SEMUA, tekan TAMBAH, aktifkan Quick Bar, lalu tutup sidebar. Bar bisa digeser; × menyembunyikan.", 7f, DIM).apply { maxLines = 6; setPadding(0, 0, 0, dp(5)) })
            val externalOptions = ArrayList<Pair<String, ExternalControl>>()
            (1..3).forEach { slotNo ->
                externalOptions.add("MAKRO • SLOT $slotNo" to ExternalControl("M", "S$slotNo", slotNo.toString(), "GAME"))
            }
            externalOptions.add("MAKRO BANTU • BUKA EDITOR" to ExternalControl("B", "BANTU", "bantu", "ALL"))
            externalOptions.add("MAKRO • STOP / HENTIKAN" to ExternalControl("S", "STOP", "stop", "ALL"))
            readFloatingKeys().forEach { key ->
                externalOptions.add("PC KEY • ${key.name} [${key.spec}]" to ExternalControl("K", key.name, key.spec, "GAME"))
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
                externalOptions.add("MAKRO • STOP / HENTIKAN" to ExternalControl("S", "STOP", "stop", "ALL"))
                readFloatingKeys().forEach { key ->
                    externalOptions.add("PC KEY • ${key.name} [${key.spec}]" to ExternalControl("K", key.name, key.spec, "GAME"))
                }
                externalPicker.adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    externalOptions.map { it.first }.ifEmpty { listOf("Buat PC Key dulu di menu KEYS") })
            }
            refreshFloatingOptionsAction = { refreshExternalOptions?.invoke() }
            val externalScope = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    arrayOf("GAME SAJA", "APLIKASI / UI HP SAJA", "SEMUA APLIKASI"))
                layoutParams = LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(3) }
            }
            externalCard.addView(externalPicker)
            externalCard.addView(externalScope)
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
                            val scope = when (externalScope.selectedItemPosition) { 0 -> "GAME"; 1 -> "APPS"; else -> "ALL" }
                            val current = readExternalControls()
                            if (current.size >= 12) Engine.say("Maksimal 12 tombol luar")
                            else if (current.any { it.type == template.type && it.label.equals(template.label, true) && it.payload == template.payload && it.scope == scope }) {
                                Engine.say("Tombol itu sudah ada di daftar")
                            } else {
                                current.add(template.copy(scope = scope))
                                saveExternalControls(current)
                                externalEnabledButton.text = "QUICK BAR: ON"
                                Engine.prefs(me).edit().putBoolean("external_controls_enabled", true).apply()
                                Engine.say("${template.label} ditambahkan • tutup sidebar untuk melihat tombol luar")
                                syncExternalControls()
                            }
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
                    val scopeName = when (item.scope) { "GAME" -> "GAME"; "APPS" -> "APP/UI"; else -> "ALL" }
                    val itemType = when (item.type) { "M" -> "MACRO S${item.payload}"; "B" -> "EDITOR BANTU"; "S" -> "STOP MACRO"; else -> "PC ${item.payload}" }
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
                                val newScope = when (old.scope) { "GAME" -> "APPS"; "APPS" -> "ALL"; else -> "GAME" }
                                next[index] = old.copy(scope = newScope)
                                saveExternalControls(next); renderExternalRows()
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
                    externalRows.addView(row(title, scopeButton, deleteExternal))
                }
                externalEnabledButton.text = if (Engine.prefs(me).getBoolean("external_controls_enabled", false))
                    "QUICK BAR: ON • KETUK UNTUK SEMBUNYIKAN" else "QUICK BAR: OFF • KETUK UNTUK TAMPILKAN"
            }
            refreshExternalRowsAction = { renderExternalRows() }
            externalCard.addView(externalRows)
            renderExternalRows()
            addView(externalCard)

            addView(anchoredSection("macro", "MAKRO • SLOT & RACIKAN"))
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
            val macroQuickScope = targetScopeSpinner("macro_quick_scope").apply {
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
            addView(row(
                cell("mk", "Makro", true) { if (it) Macro.start(me) else Macro.stop() },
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
            val macroEditor = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(7), dp(6), dp(7), dp(7))
                background = grad(12, 0x22FFFFFF, 0x1013161C).apply { setStroke(dp(1), 0x33FFFFFF) }
            }
            val macroType = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    arrayOf("TAP", "DOUBLE", "MULTI", "SPAM", "TAHAN", "GESER", "TUNGGU"))
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
            }
            macroEditor.addView(txt("DARI IMZYY: BUILDER INI BUAT NYUSUN URUTAN, BUKAN TOMBOL PAJANGAN. 1) Pilih SLOT S1/S2/S3. 2) Tekan SHOT saat game terlihat untuk mengambil screenshot. 3) Pilih TAP/DOUBLE/MULTI/SPAM/TAHAN/GESER/TUNGGU. 4) TAP gambar untuk koordinat; GESER perlu titik awal dan akhir. 5) Atur durasi/jumlah, lalu TAMBAH. 6) Cek daftar langkah; pakai ↑/↓ untuk urutkan, ⧉ untuk duplikat, × untuk hapus. 7) Tekan SIMPAN. Untuk menjalankan, tutup sidebar lalu ketuk tombol S1/S2/S3 di Quick Bar atau tekan MAKRO di menu. Slot kosong membuka builder otomatis. Tombol STOP menghentikan proses.", 7.2f, LIGHT).apply {
                maxLines = 10; setPadding(0, 0, 0, dp(5))
            })
            val bantuQuickScope = targetScopeSpinner("bantu_quick_scope").apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { rightMargin = dp(4) }
            }
            val addBantuQuick = txt("＋ RACIKAN S${Macro.slot(me)} KE LAYAR", 7.2f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(6), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
                background = grad(8, 0x33404C3C, 0x22192319).apply { setStroke(dp(1), 0x6677DD99) }
                setOnClickListener {
                    val slotNo = Macro.slot(me)
                    text = "＋ RACIKAN S$slotNo KE LAYAR"
                    addExternalControlFromSection(
                        ExternalControl("M", "BANTU S$slotNo", slotNo.toString(), selectedScope(bantuQuickScope)),
                        "Macro Bantu"
                    )
                }
            }
            macroEditor.addView(txt("TOMBOL RACIKAN BANTU DI LUAR SIDEBAR", 7f, SILV, true).apply { setPadding(0, 0, 0, dp(2)) })
            macroEditor.addView(row(bantuQuickScope, addBantuQuick))
            macroEditor.addView(txt("Dari Imzyy: tombol BANTU Sx di luar akan menjalankan slot yang sedang lu racik. Kalau slot masih kosong, tombol itu bakal membuka Builder supaya lu bisa isi dulu.", 6.8f, DIM).apply {
                maxLines = 3; setPadding(0, dp(3), 0, dp(4))
            })
            macroEditor.addView(txt("PANDUAN CEPAT: TAP = sekali ketuk. DOUBLE = dua ketuk dengan jeda ms. MULTI = jumlah ketukan 2–10. SPAM = 1–50 ketukan berulang teratur. TAHAN = tekan lokasi beberapa ms. GESER = swipe dari X/Y ke X2/Y2. TUNGGU = jeda sebelum langkah berikutnya. Batas 120 langkah per slot; koordinat di luar layar akan ditolak sebelum makro dijalankan.", 7f, DIM).apply {
                maxLines = 6; setPadding(0, 0, 0, dp(5))
            })
            macroEditor.addView(macroType, LinearLayout.LayoutParams(-1, dp(38)))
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
                        "TAHAN", "GESER" -> "350"
                        "TUNGGU" -> "500"
                        else -> "0"
                    }
                    durationField.setText(preset)
                    durationField.hint = if (action == "MULTI" || action == "SPAM") "Jumlah" else if (action == "TUNGGU") "Jeda ms" else "Durasi ms"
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
            macroEditor.addView(txt("URUTAN LANGKAH • DUPLIKAT / PINDAH / HAPUS", 7f, SILV, true).apply { setPadding(0, dp(4), 0, dp(2)) })
            macroEditor.addView(macroSummary)
            macroEditor.addView(macroStepRows)
            fun renderMacroSteps() {
                macroStepRows.removeAllViews()
                macroSlotViews.forEach { (n, view) -> view.text = "S$n • ${Macro.stepCount(me, n)}" }
                val tapCount = Macro.steps.count { it.t == "TAP" || it.t == "DOUBLE" || it.t == "MULTI" || it.t == "SPAM" }
                val dragCount = Macro.steps.count { it.t == "GESER" }
                val waitCount = Macro.steps.count { it.t == "TUNGGU" }
                macroSummary.text = "${Macro.steps.size} / 120 LANGKAH • TAP $tapCount • GESER $dragCount • JEDA $waitCount • SLOT ${Macro.slot(me)}"
                if (Macro.steps.isEmpty()) {
                    macroStepRows.addView(txt("Belum ada langkah. Tambahkan dari screenshot, koordinat, atau tombol TUNGGU.", 7f, DIM).apply { maxLines = 2 })
                } else {
                    Macro.steps.forEachIndexed { index, step ->
                        val detail = if (step.t == "TUNGGU") "${step.p} ms" else if (step.t == "GESER")
                            "${step.x},${step.y} → ${step.x2},${step.y2} • ${step.p} ms"
                        else "${step.x},${step.y}" + if (step.p > 0) " • ${step.p}" else ""
                        val label = txt("${index + 1}. ${step.t} • $detail", 7f, Color.WHITE, true).apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(29), 1f)
                            gravity = Gravity.CENTER_VERTICAL; maxLines = 1
                        }
                        val up = txt("↑", 10f, LIGHT, true).apply {
                            setPadding(dp(6), dp(4), dp(6), dp(4))
                            setOnClickListener {
                                if (index > 0) {
                                    val item = Macro.steps.removeAt(index); Macro.steps.add(index - 1, item); Macro.save(me)
                                    renderMacroSteps(); status.text = "Langkah dipindah ke atas"
                                }
                            }
                        }
                        val down = txt("↓", 10f, LIGHT, true).apply {
                            setPadding(dp(6), dp(4), dp(6), dp(4))
                            setOnClickListener {
                                if (index < Macro.steps.lastIndex) {
                                    val item = Macro.steps.removeAt(index); Macro.steps.add(index + 1, item); Macro.save(me)
                                    renderMacroSteps(); status.text = "Langkah dipindah ke bawah"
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
                                    status.text = "Langkah ${index + 1} berhasil diduplikat"
                                }
                            }
                        }
                        val deleteStep = txt("×", 12f, 0xFFFFB7B7.toInt(), true).apply {
                            setPadding(dp(6), dp(4), dp(3), dp(4))
                            setOnClickListener {
                                Macro.steps.removeAt(index); Macro.save(me); renderMacroSteps()
                                status.text = "Langkah ${index + 1} dihapus • ${Macro.steps.size} tersisa"
                            }
                        }
                        macroStepRows.addView(row(label, up, down, duplicateStep, deleteStep).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            if (index % 2 == 0) background = grad(6, 0x221F252D, 0x1115191F)
                            setPadding(dp(3), 0, dp(2), 0)
                        })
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
                chipCell("Stop", "■") { Macro.stop(); Engine.say("Makro dihentikan") },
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

        val cosmicNav = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(5) }
            background = grad(12, 0x33292D34, 0x2214161B)
        }
        val cosmicNavRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(3), dp(2), dp(3), dp(2)) }
        val cosmicNavItems = listOf("✦ TURBO" to "turbo", "◉ TOOLS" to "tools", "⌖ MOUSE" to "mouse", "⌘ PC KEYS" to "keys", "▤ QUICK" to "floating", "▣ MACRO" to "macro", "✧ BUILDER" to "bantu", "◎ TRIGGER" to "trigger", "🔥 MENYALA" to "menyala")
        val cosmicNavViews = LinkedHashMap<String, TextView>()
        var selectedNav = "turbo"
        fun styleCosmicNav() {
            cosmicNavViews.forEach { (key, view) ->
                val selected = key == selectedNav
                view.background = if (selected) grad(9, 0xFFE6E8EC.toInt(), 0xFFB4B8BF.toInt()) else grad(9, 0x22383D46, 0x11191D24)
                view.setTextColor(if (selected) INK else LIGHT)
            }
        }
        cosmicNavItems.forEach { (label, key) ->
            val navItem = txt(label, 7.2f, LIGHT, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(5), dp(9), dp(5))
                layoutParams = LinearLayout.LayoutParams(-2, -1).apply { rightMargin = dp(3) }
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
            cosmicNavRow.addView(navItem)
        }
        cosmicNav.addView(cosmicNavRow)
        styleCosmicNav()

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(9), dp(7), dp(9), dp(8))
            background = LayerDrawable(arrayOf(grad(20, 0x99FFFFFF.toInt(), 0x22FFFFFF), grad(19, 0xF2101012.toInt(), 0xF21B1C1F.toInt()))).apply {
                setLayerInset(1, dp(1), dp(1), dp(1), dp(1))
            }
            addView(row(
                txt("KOSMIK TURBOX", 10f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) },
                txt("⇄", 14f, CY, true).apply { setPadding(dp(8), dp(2), dp(8), dp(2)); setOnClickListener { flip() } },
                txt("✕", 13f, CY, true).apply { setPadding(dp(8), dp(2), dp(2), dp(2)); setOnClickListener { stopSelf() } }
            ).apply { gravity = Gravity.CENTER_VERTICAL })
            addView(row(stat("fps", "GAME FPS", CY), stat("appfps", "APP FPS", Color.WHITE),
                stat("cpu", "CPU", GOLD), stat("gpu", "GPU", 0xFFC4C8CF.toInt())).apply { setPadding(0, dp(6), 0, 0) })
            addView(row(stat("bat", "BAT", Color.WHITE), stat("therm", "THERM", Color.WHITE),
                stat("mode", "MODE", Color.WHITE), stat("fpscap", "FRAME CAP", Color.WHITE)).apply { setPadding(0, dp(4), 0, 0) })
            addView(seg)
            addView(allBtn)
            addView(res)
            addView(cosmicNav)
            addView(sc)
        }

        Engine.listener = {
            res.text = Engine.log.value.take(160)
            val b = Engine.busy.value
            cells.forEach { (k, v) ->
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
        val panelHeight = minOf(
            dp(520),
            (screen().height() * 0.64f).roundToInt(),
            (screen().height() - dp(120)).coerceAtLeast(dp(320))
        )
        val pp = lp(0, 0).apply {
            width = PW
            height = panelHeight
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }

        fun placeHandle() {
            val scr = screen()
            hl.x = if (rightSide) scr.width() - HW else 0
            hl.y = hl.y.coerceIn(0, maxOf(0, scr.height() - HH))
            if (handle.isAttachedToWindow) wm.updateViewLayout(handle, hl)
        }
        fun placePanel() {
            val scr = screen()
            pp.width = PW
            pp.height = minOf(panelHeight, (scr.height() - dp(24)).coerceAtLeast(dp(280)))
            pp.x = if (rightSide) scr.width() - HW - PW - dp(4) else HW + dp(4)
            pp.y = (hl.y + HH / 2 - pp.height / 2).coerceIn(0, maxOf(0, scr.height() - pp.height))
            if (body.isAttachedToWindow) wm.updateViewLayout(body, pp)
        }
        val fade = Runnable { if (!open) handle.animate().alpha(0.4f).setDuration(400).start() }
        fun scheduleFade() { h.removeCallbacks(fade); h.postDelayed(fade, 2500) }
        fun togglePanel() {
            open = !open
            val dx0 = dp(28).toFloat() * (if (rightSide) 1 else -1)
            if (open) {
                externalBar?.visibility = View.GONE
                placeHandle(); placePanel(); body.visibility = View.VISIBLE; body.alpha = 0f; body.translationX = dx0
                body.animate().alpha(1f).translationX(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
                handle.animate().alpha(1f).setDuration(100).start()
                poll()
                if (menyalaCurrentSection) { startMenyalaMotion(); refreshMenyalaData() }
            } else {
                try { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(body.windowToken, 0) } catch (_: Throwable) {}
                panelInputFocus(false)
                stopMenyalaMotion()
                body.animate().alpha(0f).translationX(dx0).setDuration(150).withEndAction {
                    if (!open) body.visibility = View.GONE
                    syncExternalControls()
                }.start()
                scheduleFade()
            }
        }
        flip = { rightSide = !rightSide; skinHandle(); placeHandle(); if (open) placePanel() }
        openPanelAction = { if (!open) togglePanel() }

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
        // tap di luar panel = tutup (abaikan kalau yang disentuh adalah handle)
        body.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) h.postDelayed({
                if (open && SystemClock.uptimeMillis() - lastHandleDown > 400) togglePanel()
            }, 80)
            false
        }

        body.visibility = View.GONE
        skinHandle(); placeHandle(); placePanel()
        wm.addView(body, pp); wm.addView(handle, hl)
        bubble = handle; panel = body
        if (on.contains("vmouse")) ensurePointer()
        if (on.contains("cursor")) { ensureCursor(); syncCursorPosition() }
        if (on.contains("monitor")) { createMonitorCard(); monitorOpen = monitorCard != null }
        syncExternalControls()
        scheduleFade()
    }

    private fun shot() {
        if (!Engine.ready()) { Engine.say("Shizuku belum aktif, screenshot gagal."); return }
        panel?.visibility = View.INVISIBLE; bubble?.visibility = View.INVISIBLE; pointer?.visibility = View.INVISIBLE
        cursorOverlay?.visibility = View.INVISIBLE; monitorCard?.visibility = View.INVISIBLE
        h.postDelayed({
            thread {
                val b = Engine.shot()
                if (b != null && b.size > 1000) java.io.File(filesDir, "shot.png").writeBytes(b)
                h.post {
                    panel?.visibility = if (open) View.VISIBLE else View.GONE; bubble?.visibility = View.VISIBLE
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
        open = false; Engine.listener = null; Macro.stop(); FrameMonitor.stopCapture()
        h.removeCallbacksAndMessages(null)
        stopMenyalaMotion()
        removeExternalControlBar()
        try { displayManager.unregisterDisplayListener(displayListener) } catch (_: Throwable) {}
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { cursorOverlay?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { monitorCard?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { toneGenerator?.release() } catch (_: Throwable) {}
        bubble?.let { wm.removeView(it) }; panel?.let { wm.removeView(it) }
        super.onDestroy()
    }
}
