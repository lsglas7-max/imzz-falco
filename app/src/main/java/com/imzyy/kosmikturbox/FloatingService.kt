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
import android.view.animation.DecelerateInterpolator

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: LinearLayout? = null
    private val h = Handler(Looper.getMainLooper())
    private var open = false
    private var frames = 0
    private var n = 0
    private var polling = false
    private var rightSide = true
    private var lastHandleDown = 0L
    private val tv = HashMap<String, TextView>()
    private val on = HashSet<String>()
    private val cells = HashMap<String, IkonView>()
    private val segs = ArrayList<TextView>()

    // palet Game Turbo: grafit, abu baja, putih perak (tanpa ungu)
    private val LIGHT = 0xFFF5F6F8.toInt(); private val SILV = 0xFFB4B8BF.toInt(); private val INK = 0xFF0B0B0D.toInt()
    private val CY = 0xFFE6E8EC.toInt(); private val GOLD = 0xFFB4B8BF.toInt(); private val DIM = 0xFF9A9EA6.toInt()

    private val fcb = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) { frames++; if (open) Choreographer.getInstance().postFrameCallback(this) }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!open) return
            tv["fps"]?.text = "$frames"; frames = 0
            tv["bat"]?.text = getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toString() + "%"
            if (on.contains("mk") && !Macro.running) { on.remove("mk"); style("mk") }
            if (n++ % 3 == 0) poll()
            h.postDelayed(this, 1000)
        }
    }

    private fun poll() {
        if (!Engine.ready() || polling) return
        polling = true
        thread {
            val o = Engine.sh("dumpsys cpuinfo | grep -m1 TOTAL; for f in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/kernel/gpu/gpu_busy; do [ -r \$f ] && { echo GPU:\$(cat \$f); break; }; done; ping -c1 -W1 8.8.8.8 | grep -o 'time=[0-9.]*'")
            val cpu = Regex("([\\d.]+)% TOTAL").find(o)?.groupValues?.get(1)?.toFloatOrNull()?.toInt()
            val gpu = Regex("GPU:(\\d+)").find(o)?.groupValues?.get(1)
            val ping = Regex("time=([\\d.]+)").find(o)?.groupValues?.get(1)?.toFloatOrNull()?.toInt()
            h.post {
                tv["cpu"]?.text = cpu?.let { "$it%" } ?: "--"
                tv["gpu"]?.text = gpu?.let { "$it%" } ?: "--"
                tv["ping"]?.text = ping?.toString() ?: "--"
                polling = false
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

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
        addView(txt("--", 13f, col, true).also { tv[id] = it })
        addView(txt(label, 8f, DIM))
    }

    private fun style(id: String) { cells[id]?.active = on.contains(id) }

    private fun View.pop() {
        animate().cancel(); scaleX = 0.86f; scaleY = 0.86f
        animate().scaleX(1f).scaleY(1f).setDuration(160).start()
    }

    private fun cell(id: String, label: String, toggle: Boolean, onLong: (() -> Unit)? = null, f: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(6) }
        val c = IkonView(this@FloatingService, id).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { v ->
                v.pop()
                if (toggle) { if (!on.remove(id)) on.add(id); style(id); f(on.contains(id)) } else f(true)
            }
            if (onLong != null) setOnLongClickListener { v -> v.pop(); onLong(); true }
        }
        cells[id] = c; style(id)
        addView(c); addView(txt(label, 9f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
    }

    private fun chipCell(label: String, awal: String, tap: (TextView) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(6) }
        val t = txt(awal, 11f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            background = grad(12, 0x1AFFFFFF, 0x0DFFFFFF).apply { setStroke(dp(1), 0x44FFFFFF) }
            setOnClickListener { v -> v.pop(); tap(this) }
        }
        addView(t); addView(txt(label, 9f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
    }

    private fun sec(s: String) = txt(s, 8f, DIM, true).apply { setPadding(dp(2), dp(8), 0, 0); letterSpacing = 0.15f }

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
        val PW = dp(236); val HW = dp(22); val HH = dp(76)
        fun screen() = wm.currentWindowMetrics.bounds
        var flip: () -> Unit = {}

        // ---- panel sidebar kecil ----
        val seg = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            background = grad(12, 0x22FFFFFF, 0x22FFFFFF)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            val ll = LinearLayout(context).apply { setPadding(dp(2), dp(2), dp(2), dp(2)) }
            Engine.modes.forEachIndexed { i, m ->
                ll.addView(txt(m.nama, 10f, DIM, true).apply {
                    setPadding(dp(10), dp(6), dp(10), dp(6)); gravity = Gravity.CENTER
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

        val allT = txt("OPTIMIZE SEMUA", 11f, Color.WHITE, true)
        val allBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(10), dp(6))
            background = grad(16, 0x33FFFFFF, 0x12FFFFFF).apply { setStroke(dp(1), 0x66FFFFFF) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            addView(IkonView(me, "all").also { cells["all"] = it; it.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)) })
            addView(LinearLayout(me).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0)
                addView(allT); addView(txt("RAM • Cache • Net • DND • HP • Mode", 8f, DIM))
            })
            setOnClickListener { v -> v.pop(); Engine.semua(me) { on.add("net"); on.add("dnd"); style("net"); style("dnd") } }
        }
        val res = txt(Engine.log.value.take(160), 9f, DIM).apply { maxLines = 3; setPadding(dp(2), dp(6), dp(2), 0) }

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(sec("OPTIMIZE"))
            addView(row(
                cell("ram", "Bersih", false, onLong = { Engine.ram(me, true) }) { Engine.ram(me, false) },
                cell("cache", "Cache", false) { Engine.cache() },
                cell("cool", "Dingin", false) { Engine.pendingin(me) },
                cell("net", "Jaringan", true) { Engine.net(it) }))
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
        }
        val sc = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            addView(inner)
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(10))
            background = LayerDrawable(arrayOf(grad(20, 0x99FFFFFF.toInt(), 0x22FFFFFF), grad(19, 0xF2101012.toInt(), 0xF21B1C1F.toInt()))).apply {
                setLayerInset(1, dp(1), dp(1), dp(1), dp(1))
            }
            addView(row(
                txt("KOSMIK TURBOX", 11f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) },
                txt("⇄", 14f, CY, true).apply { setPadding(dp(8), dp(2), dp(8), dp(2)); setOnClickListener { flip() } },
                txt("✕", 13f, CY, true).apply { setPadding(dp(8), dp(2), dp(2), dp(2)); setOnClickListener { stopSelf() } }
            ).apply { gravity = Gravity.CENTER_VERTICAL })
            addView(row(stat("fps", "FPS", CY), stat("gpu", "GPU", 0xFFC4C8CF.toInt()), stat("cpu", "CPU", GOLD),
                stat("ping", "PING ms", Color.WHITE), stat("bat", "BAT", Color.WHITE)).apply { setPadding(0, dp(8), 0, 0) })
            addView(seg)
            addView(allBtn)
            addView(res)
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
            bar.layoutParams = FrameLayout.LayoutParams(dp(5), dp(48),
                (if (rightSide) Gravity.END else Gravity.START) or Gravity.CENTER_VERTICAL)
        }

        val hl = lp(0, dp(220)).apply { width = HW; height = HH }
        val pp = lp(0, 0).apply { width = PW; flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH }

        fun placeHandle() {
            val scr = screen()
            hl.x = if (rightSide) scr.width() - HW else 0
            hl.y = hl.y.coerceIn(0, maxOf(0, scr.height() - HH))
            if (handle.isAttachedToWindow) wm.updateViewLayout(handle, hl)
        }
        fun placePanel() {
            val scr = screen()
            val avail = scr.height() - dp(16)
            val ws = View.MeasureSpec.makeMeasureSpec(PW, View.MeasureSpec.EXACTLY)
            val us = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            val slp = sc.layoutParams as LinearLayout.LayoutParams
            slp.height = -2
            body.measure(ws, us)
            var ph = body.measuredHeight
            if (ph > avail) {   // layar pendek (landscape): bagian bawah panel jadi bisa di-scroll
                slp.height = (sc.measuredHeight - (ph - avail)).coerceAtLeast(dp(110))
                body.measure(ws, us); ph = body.measuredHeight
            }
            sc.requestLayout()
            pp.x = if (rightSide) scr.width() - HW - PW - dp(4) else HW + dp(4)
            pp.y = (hl.y + HH / 2 - ph / 2).coerceIn(0, maxOf(0, scr.height() - ph))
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
                frames = 0; n = 0; Choreographer.getInstance().postFrameCallback(fcb); h.post(tick)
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
                    if (!swiped && !moved && abs(dx) > abs(dy) && abs(dx) > dp(16)) {
                        swiped = true
                        if (inward > 0 && !open) togglePanel() else if (inward < 0 && open) togglePanel()
                    } else if (!swiped && abs(dy) > dp(8)) {
                        moved = true
                        hl.y = (sY + dy).toInt().coerceIn(0, maxOf(0, screen().height() - HH))
                        wm.updateViewLayout(handle, hl); if (open) placePanel()
                    }
                }
                MotionEvent.ACTION_UP -> { if (!moved && !swiped) togglePanel(); scheduleFade() }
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
        scheduleFade()
    }

    private fun shot() {
        if (!Engine.ready()) { Engine.say("Shizuku belum aktif, screenshot gagal."); return }
        panel?.visibility = View.INVISIBLE; bubble?.visibility = View.INVISIBLE
        h.postDelayed({
            thread {
                val b = Engine.shot()
                if (b != null && b.size > 1000) java.io.File(filesDir, "shot.png").writeBytes(b)
                h.post {
                    panel?.visibility = if (open) View.VISIBLE else View.GONE; bubble?.visibility = View.VISIBLE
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
        bubble?.let { wm.removeView(it) }; panel?.let { wm.removeView(it) }
        super.onDestroy()
    }
}
