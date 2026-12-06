package com.imzyy.kosmikturbox

import android.app.*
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
import android.view.*
import android.widget.*
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt
import android.view.animation.DecelerateInterpolator
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable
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

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: LinearLayout? = null
    private var pointer: View? = null
    private var pointerLp: WindowManager.LayoutParams? = null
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
    private var macroPreview: ImageView? = null
    private var macroStatus: TextView? = null
    private val triggerLabelViews = HashMap<String, TextView>()
    private val h = Handler(Looper.getMainLooper())
    private var open = false
    private var polling = false
    private var rightSide = true
    private var lastHandleDown = 0L
    private var mouseX = 0
    private var mouseY = 0
    private var lastMouseDispatch = 0L
    private val tv = HashMap<String, TextView>()
    private val on = HashSet<String>()
    private val cells = HashMap<String, IkonView>()
    private val segs = ArrayList<TextView>()

    // palet Game Turbo: grafit, abu baja, putih perak (tanpa ungu)
    private val LIGHT = 0xFFF5F6F8.toInt(); private val SILV = 0xFFB4B8BF.toInt(); private val INK = 0xFF0B0B0D.toInt()
    private val CY = 0xFFE6E8EC.toInt(); private val GOLD = 0xFFB4B8BF.toInt(); private val DIM = 0xFF9A9EA6.toInt()

    private val tick = object : Runnable {
        override fun run() {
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
            if (open || monitorOpen || FramePacer.isEnabled(this@FloatingService)) poll()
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
                        return@post
                    }
                    val gameFps = if (isGame) appFps else null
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
                    if (gameFps != null && FramePacer.isEnabled(this@FloatingService)) {
                        FramePacer.onSample(this@FloatingService, appPackage, gameFps)
                    }
                } finally {
                    polling = false
                }
            }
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
        monitorCard = null; monitorLp = null; monitorTexts.clear(); monitorOpen = false
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        pointer = null; pointerLp = null
        try { bubble?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { panel?.let { wm.removeView(it) } } catch (_: Throwable) {}
        bubble = null; panel = null; open = false
        tv.clear(); cells.clear(); segs.clear(); on.clear(); triggerLabelViews.clear()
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
                        p.x = (originX + dx.roundToInt()).coerceIn(0, bounds.width() - dp(44))
                        p.y = (originY + dy.roundToInt()).coerceIn(0, bounds.height() - dp(44))
                        mouseX = p.x + dp(22); mouseY = p.y + dp(22)
                        try { wm.updateViewLayout(v, p) } catch (_: Throwable) {}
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

    private fun movePointer(dx: Float, dy: Float) {
        val b = wm.currentWindowMetrics.bounds
        mouseX = (mouseX + dx.roundToInt()).coerceIn(dp(22), b.width() - dp(22))
        mouseY = (mouseY + dy.roundToInt()).coerceIn(dp(22), b.height() - dp(22))
        ensurePointer()
        pointerLp?.let { p ->
            p.x = mouseX - dp(22); p.y = mouseY - dp(22)
            try { pointer?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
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
            monitorCard = null; monitorLp = null; monitorTexts.clear()
        }
    }

    private fun createMonitorCard() {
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
        card.addView(packageLine)
        val b = wm.currentWindowMetrics.bounds
        val p = lp((b.width() - dp(224) - dp(8)).coerceAtLeast(dp(4)), dp(96)).apply {
            width = dp(224); height = WindowManager.LayoutParams.WRAP_CONTENT
        }
        try { wm.addView(card, p); monitorCard = card; monitorLp = p } catch (_: Throwable) {
            monitorCard = null; monitorLp = null; monitorOpen = false
        }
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
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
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
            gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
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
        val wantedWidth = Engine.prefs(this).getInt("panel_width_dp", 280).coerceIn(260, 288)
        val PW = dp(minOf(wantedWidth, (availableDp - 40).coerceAtLeast(244)))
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

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(1), 0, dp(3), dp(18))
            addView(sec("OPTIMIZE"))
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
            addView(sec("ALAT"))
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
                    if (enabled) { ensurePointer(); Engine.say("Virtual Mouse aktif • seret ikon mouse ke posisi target") }
                    else { removePointer(); Engine.say("Virtual Mouse dimatikan") }
                },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }))
            addView(sec("VIRTUAL MOUSE • TOUCHPAD"))
            val pad = FrameLayout(me).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(66), 1.25f).apply { topMargin = dp(4); rightMargin = dp(5) }
                background = grad(14, 0x332F333A, 0x221B1D21).apply { setStroke(dp(1), 0x66FFFFFF) }
                addView(txt("DRAG TO MOVE", 10f, LIGHT, true).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER })
                var lastX = 0f; var lastY = 0f
                setOnTouchListener { _, e ->
                    when (e.action) {
                        MotionEvent.ACTION_DOWN -> { lastX = e.rawX; lastY = e.rawY; true }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = e.rawX - lastX; val dy = e.rawY - lastY
                            lastX = e.rawX; lastY = e.rawY
                            if (on.contains("vmouse")) {
                                val speed = Engine.prefs(me).getFloat("mouse_speed", 1f).coerceIn(0.5f, 2.5f) * 2.2f
                                val oldX = mouseX; val oldY = mouseY
                                movePointer(dx * speed, dy * speed)
                                val now = SystemClock.uptimeMillis()
                                if (now - lastMouseDispatch >= 105 && (oldX != mouseX || oldY != mouseY)) {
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
                layoutParams = LinearLayout.LayoutParams(0, dp(66), 1f).apply { topMargin = dp(4) }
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
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }))
            addView(sec("MAKRO"))
            addView(row(
                cell("mk", "Makro", true) { if (it) Macro.start(me) else Macro.stop() },
                chipCell("Slot", "S${Macro.slot(me)}") { t ->
                    val n = Macro.slot(me) % 3 + 1
                    Macro.setSlot(me, n); on.remove("mk"); style("mk")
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
            addView(sec("ASISTEN TRIGGER • CONTROL CUSTOM"))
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
            inner.addView(triggerGrid)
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
            inner.addView(addTrigger)

            addView(sec("MAKRO BANTU • RACIK LANGSUNG DI SIDEBAR"))
            val macroEditor = LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(7), dp(6), dp(7), dp(7))
                background = grad(12, 0x22FFFFFF, 0x1013161C).apply { setStroke(dp(1), 0x33FFFFFF) }
            }
            val macroType = Spinner(me).apply {
                adapter = ArrayAdapter(me, android.R.layout.simple_spinner_dropdown_item,
                    arrayOf("TAP", "DOUBLE", "MULTI", "SPAM", "TAHAN", "GESER"))
                setOnTouchListener { _, event -> if (event.action == MotionEvent.ACTION_DOWN) panelInputFocus(true); false }
            }
            macroEditor.addView(txt("Pilih aksi, lalu tap/geser screenshot atau isi koordinat manual.", 7.5f, DIM).apply {
                maxLines = 2; setPadding(0, 0, 0, dp(3))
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
                        else -> "0"
                    }
                    durationField.setText(preset)
                    durationField.hint = if (action == "MULTI" || action == "SPAM") "Jumlah" else "Durasi ms"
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
            var swipeStart: Pair<Int, Int>? = null
            fun addFromPoint(a: Pair<Int, Int>, b: Pair<Int, Int>? = null) {
                val action = macroType.selectedItem?.toString() ?: "TAP"
                val raw = durationField.text.toString().toIntOrNull() ?: 0
                val param = when (action) {
                    "MULTI" -> raw.coerceIn(2, 10)
                    "SPAM" -> raw.coerceIn(1, 50)
                    "DOUBLE" -> raw.coerceIn(30, 2000)
                    "TAHAN", "GESER" -> raw.coerceIn(30, 10000)
                    else -> 0
                }
                val step = if (action == "GESER") {
                    val end = b ?: return
                    Step("GESER", a.first, a.second, end.first, end.second, param)
                } else Step(action, a.first, a.second, 0, 0, param)
                Macro.steps.add(step); Macro.save(me)
                x1Field.setText(a.first.toString()); y1Field.setText(a.second.toString())
                if (b != null) { x2Field.setText(b.first.toString()); y2Field.setText(b.second.toString()) }
                status.text = "Slot ${Macro.slot(me)} • ${Macro.steps.size} langkah • ${step.t} ditambahkan"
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
                        if (start != null && end != null) {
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
                    status.text = "Slot $next dipilih • ${Macro.steps.size} langkah"
                },
                chipCell("Tambah jeda", "+") {
                    val entered = durationField.text.toString().toIntOrNull() ?: 0
                    val ms = if (entered <= 0) 500 else entered.coerceIn(50, 10000)
                    Macro.steps.add(Step("TUNGGU", 0, 0, 0, 0, ms)); Macro.save(me)
                    status.text = "Jeda $ms ms ditambahkan • ${Macro.steps.size} langkah"
                },
                chipCell("Undo", "↶") {
                    if (Macro.steps.isNotEmpty()) { Macro.steps.removeAt(Macro.steps.lastIndex); Macro.save(me) }
                    status.text = "Slot ${Macro.slot(me)} • ${Macro.steps.size} langkah"
                },
                chipCell("Hapus", "×") { Macro.steps.clear(); Macro.save(me); status.text = "Slot dikosongkan" }
            )
            macroEditor.addView(slotButtons)
            val addManual = txt("TAMBAH DARI KOORDINAT", 8f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = grad(9, 0x33FFFFFF, 0x1AFFFFFF).apply { setStroke(dp(1), 0x55FFFFFF) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(4) }
                setOnClickListener {
                    val x = x1Field.text.toString().toIntOrNull(); val y = y1Field.text.toString().toIntOrNull()
                    val x2 = x2Field.text.toString().toIntOrNull() ?: 0; val y2 = y2Field.text.toString().toIntOrNull() ?: 0
                    val action = macroType.selectedItem?.toString() ?: "TAP"
                    val raw = durationField.text.toString().toIntOrNull() ?: 0
                    val param = when (action) {
                        "MULTI" -> raw.coerceIn(2, 10)
                        "SPAM" -> raw.coerceIn(1, 50)
                        "DOUBLE" -> raw.coerceIn(30, 2000)
                        "TAHAN", "GESER" -> raw.coerceIn(30, 10000)
                        else -> 0
                    }
                    if (x == null || y == null) status.text = "Koordinat X/Y belum valid"
                    else {
                        Macro.steps.add(if (action == "GESER") Step("GESER", x, y, x2, y2, param)
                            else Step(action, x, y, 0, 0, param))
                        Macro.save(me); status.text = "${action} ditambahkan • ${Macro.steps.size} langkah"
                    }
                }
            }
            macroEditor.addView(addManual)
            val macroRunRow = row(
                chipCell("Jalankan", "▶") { Macro.start(me) },
                chipCell("Stop", "■") { Macro.stop(); Engine.say("Makro dihentikan") },
                chipCell("Foto ulang", "SHOT") { shot() },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
            )
            macroEditor.addView(macroRunRow)
            inner.addView(macroEditor)

            addView(sec("ATUR TOMBOL TRIGGER DI SINI"))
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
            status.text = "Slot ${Macro.slot(me)} • ${Macro.steps.size} langkah • semua bisa diracik di sidebar"
        }
        val sc = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarSize = dp(2)
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(2) }
            addView(inner)
        }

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
            addView(txt("↓ GESER KE BAWAH • MAKRO & TRIGGER", 7f, DIM, true).apply {
                setPadding(dp(2), dp(3), 0, dp(1))
            })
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
            dp(760),
            (screen().height() * 0.88f).roundToInt(),
            (screen().height() - dp(48)).coerceAtLeast(dp(320))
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
                placeHandle(); placePanel(); body.visibility = View.VISIBLE; body.alpha = 0f; body.translationX = dx0
                body.animate().alpha(1f).translationX(0f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
                handle.animate().alpha(1f).setDuration(100).start()
                poll()
            } else {
                try { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(body.windowToken, 0) } catch (_: Throwable) {}
                panelInputFocus(false)
                body.animate().alpha(0f).translationX(dx0).setDuration(150).withEndAction { if (!open) body.visibility = View.GONE }.start()
                scheduleFade()
            }
        }
        flip = { rightSide = !rightSide; skinHandle(); placeHandle(); if (open) placePanel() }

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
        if (on.contains("monitor")) { createMonitorCard(); monitorOpen = monitorCard != null }
        scheduleFade()
    }

    private fun shot() {
        if (!Engine.ready()) { Engine.say("Shizuku belum aktif, screenshot gagal."); return }
        panel?.visibility = View.INVISIBLE; bubble?.visibility = View.INVISIBLE; pointer?.visibility = View.INVISIBLE; monitorCard?.visibility = View.INVISIBLE
        h.postDelayed({
            thread {
                val b = Engine.shot()
                if (b != null && b.size > 1000) java.io.File(filesDir, "shot.png").writeBytes(b)
                h.post {
                    panel?.visibility = if (open) View.VISIBLE else View.GONE; bubble?.visibility = View.VISIBLE
                    pointer?.visibility = if (on.contains("vmouse")) View.VISIBLE else View.GONE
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
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { monitorCard?.let { wm.removeView(it) } } catch (_: Throwable) {}
        bubble?.let { wm.removeView(it) }; panel?.let { wm.removeView(it) }
        super.onDestroy()
    }
}
