package com.imzyy.kosmikturbox

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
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

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: LinearLayout? = null
    private var pointer: TextView? = null
    private var pointerLp: WindowManager.LayoutParams? = null
    private val h = Handler(Looper.getMainLooper())
    private var open = false
    private var n = 0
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
            if (open) {
                val cap = getSystemService(BatteryManager::class.java)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                tv["bat"]?.text = if (cap in 0..100) "$cap%" else "--"
                val batt = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
                if (tv["therm"]?.text == "--" && batt > 0) tv["therm"]?.text = "${"%.1f".format(batt / 10f)}°"
                tv["fpscap"]?.text = if (FramePacer.isEnabled(this@FloatingService))
                    Engine.prefs(this@FloatingService).getInt("auto_frame_cap", 0).toString() else "OFF"
                tv["mode"]?.text = Engine.modes[Engine.prefs(this@FloatingService).getInt("mode", 1).coerceIn(0, Engine.modes.lastIndex)].nama
                if (on.contains("mk") && !Macro.running) { on.remove("mk"); style("mk") }
            }
            if (n++ % 2 == 0 && (open || FramePacer.isEnabled(this@FloatingService))) poll()
            h.postDelayed(this, 1000)
        }
    }

    private fun poll() {
        if (!Engine.ready() || polling) return
        polling = true
        thread {
            val game = Engine.pkg(this)
            val o = Engine.sh(FrameMonitor.command(game))
            val fps = Regex("FPS:(\\d+)").find(o)?.groupValues?.get(1)?.toIntOrNull()
            val cpu = Regex("CPU:([\\d.]+)").find(o)?.groupValues?.get(1)?.toFloatOrNull()
            val gpu = Regex("GPU:([\\d.]+)").find(o)?.groupValues?.get(1)?.toFloatOrNull()
            val therm = Regex("THERM:([\\d.]+)").find(o)?.groupValues?.get(1)?.toFloatOrNull()
            h.post {
                tv["fps"]?.text = fps?.toString() ?: "--"
                tv["cpu"]?.text = cpu?.let { "${it.roundToInt()}%" } ?: "--"
                tv["gpu"]?.text = gpu?.let { "${it.roundToInt()}%" } ?: "--"
                if (therm != null) tv["therm"]?.text = "${"%.1f".format(therm)}°"
                if (fps != null && FramePacer.isEnabled(this)) FramePacer.onSample(this, fps)
                polling = false
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REBUILD && bubble != null) rebuildUi()
        return START_STICKY
    }

    private fun rebuildUi() {
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        pointer = null; pointerLp = null
        try { bubble?.let { wm.removeView(it) } } catch (_: Throwable) {}
        try { panel?.let { wm.removeView(it) } } catch (_: Throwable) {}
        bubble = null; panel = null; open = false
        tv.clear(); cells.clear(); segs.clear(); on.clear()
        buildUi()
    }

    private fun ensurePointer() {
        if (pointer != null) return
        val bounds = wm.currentWindowMetrics.bounds
        if (mouseX == 0 && mouseY == 0) { mouseX = bounds.width() / 2; mouseY = bounds.height() / 2 }
        val v = TextView(this).apply {
            text = "⊙"; textSize = 25f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xCC111216.toInt()); setStroke(dp(2), 0xFFF5F6F8.toInt())
            }
        }
        val p = lp(mouseX - dp(16), mouseY - dp(16)).apply {
            width = dp(32); height = dp(32)
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        try { wm.addView(v, p); pointer = v; pointerLp = p } catch (_: Throwable) { pointer = null; pointerLp = null }
    }

    private fun movePointer(dx: Float, dy: Float) {
        val b = wm.currentWindowMetrics.bounds
        mouseX = (mouseX + dx.roundToInt()).coerceIn(dp(8), b.width() - dp(8))
        mouseY = (mouseY + dy.roundToInt()).coerceIn(dp(8), b.height() - dp(8))
        ensurePointer()
        pointerLp?.let { p ->
            p.x = mouseX - dp(16); p.y = mouseY - dp(16)
            try { pointer?.let { wm.updateViewLayout(it, p) } } catch (_: Throwable) {}
        }
    }

    private fun removePointer() {
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        pointer = null; pointerLp = null
    }

    private fun injectMouse(command: String) {
        if (!on.contains("vmouse")) { Engine.say("Aktifkan Virtual Mouse dulu"); return }
        if (!Engine.ready()) { Engine.say("Aktifkan Shizuku untuk Virtual Mouse"); return }
        thread { Engine.sh(command) }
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
        addView(c); addView(txt(label, 10f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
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
                cell("shot", "Layar", false) { shot() },
                cell("app", "Buka", false) { startActivity(Intent(me, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }))
            addView(row(
                cell("auto", "Auto FPS", true) { FramePacer.setEnabled(me, it) },
                cell("vmouse", "Mouse", true) { enabled ->
                    Engine.prefs(me).edit().putBoolean("vmouse_enabled", enabled).apply()
                    if (enabled) { ensurePointer(); Engine.say("Virtual Mouse aktif • gerakkan lewat touchpad") }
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
                                val speed = Engine.prefs(me).getFloat("mk_VIRTUAL MOUSE SUPER FAST", 1f).coerceIn(0.25f, 2f) * 2.6f
                                val oldX = mouseX; val oldY = mouseY
                                movePointer(dx * speed, dy * speed)
                                val now = SystemClock.uptimeMillis()
                                if (now - lastMouseDispatch >= 55 && (oldX != mouseX || oldY != mouseY)) {
                                    val sx = oldX.coerceAtLeast(0); val sy = oldY.coerceAtLeast(0)
                                    val ex = mouseX; val ey = mouseY
                                    lastMouseDispatch = now
                                    injectMouse("input swipe $sx $sy $ex $ey 55")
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
                key("KLIK") { injectMouse("input tap $mouseX $mouseY") }
                key("TAHAN") { injectMouse("input swipe $mouseX $mouseY $mouseX $mouseY 650") }
            }
            addView(row(pad, mouseButtons))
            addView(row(
                chipCell("Scroll", "↑") { injectMouse("input swipe $mouseX $mouseY $mouseX ${(mouseY - dp(180)).coerceAtLeast(0)} 230") },
                chipCell("Scroll", "↓") { injectMouse("input swipe $mouseX $mouseY $mouseX ${(mouseY + dp(180)).coerceAtMost(screen().height() - 1)} 230") },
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
            addView(sec("ASISTEN TRIGGER"))
            addView(row(
                cell("trig1", Engine.prefs(me).getString("trigger_1_name", "TRIGGER 1") ?: "TRIGGER 1", false) {
                    Macro.runSlot(me, Engine.prefs(me).getInt("trigger_1_slot", 1))
                },
                cell("trig2", Engine.prefs(me).getString("trigger_2_name", "TRIGGER 2") ?: "TRIGGER 2", false) {
                    Macro.runSlot(me, Engine.prefs(me).getInt("trigger_2_slot", 2))
                },
                cell("trig3", Engine.prefs(me).getString("trigger_3_name", "TRIGGER 3") ?: "TRIGGER 3", false) {
                    Macro.runSlot(me, Engine.prefs(me).getInt("trigger_3_slot", 3))
                },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }))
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
            addView(row(stat("fps", "GAME FPS", CY), stat("gpu", "GPU", 0xFFC4C8CF.toInt()), stat("cpu", "CPU", GOLD),
                stat("bat", "BAT", Color.WHITE)).apply { setPadding(0, dp(6), 0, 0) })
            addView(row(stat("therm", "THERM", Color.WHITE), stat("mode", "MODE", Color.WHITE),
                stat("fpscap", "FRAME CAP", Color.WHITE)).apply { setPadding(0, dp(4), 0, 0) })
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
                n = 0; poll()
            } else {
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
        scheduleFade()
    }

    private fun shot() {
        if (!Engine.ready()) { Engine.say("Shizuku belum aktif, screenshot gagal."); return }
        panel?.visibility = View.INVISIBLE; bubble?.visibility = View.INVISIBLE; pointer?.visibility = View.INVISIBLE
        h.postDelayed({
            thread {
                val b = Engine.shot()
                if (b != null && b.size > 1000) java.io.File(filesDir, "shot.png").writeBytes(b)
                h.post {
                    panel?.visibility = if (open) View.VISIBLE else View.GONE; bubble?.visibility = View.VISIBLE
                    pointer?.visibility = if (on.contains("vmouse")) View.VISIBLE else View.GONE
                    if (b != null && b.size > 1000) startActivity(Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("tab", 4))
                    else Engine.say("Screenshot gagal, cek Shizuku.")
                }
            }
        }, 350)
    }

    override fun onDestroy() {
        open = false; Engine.listener = null; Macro.stop()
        h.removeCallbacksAndMessages(null)
        try { pointer?.let { wm.removeView(it) } } catch (_: Throwable) {}
        bubble?.let { wm.removeView(it) }; panel?.let { wm.removeView(it) }
        super.onDestroy()
    }
}
