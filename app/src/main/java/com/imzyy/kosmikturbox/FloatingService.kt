package com.imzyy.kosmikturbox

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.*
import android.view.*
import android.widget.*
import kotlin.concurrent.thread
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: LinearLayout? = null
    private val h = Handler(Looper.getMainLooper())
    private var open = false
    private var frames = 0
    private var n = 0
    private var polling = false
    private val tv = HashMap<String, TextView>()
    private val on = HashSet<String>()
    private val cells = HashMap<String, TextView>()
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
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).toString()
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
        text = s; textSize = sz; setTextColor(col)
        typeface = Fonts.tf(this@FloatingService, bold)
    }

    private fun stat(id: String, label: String, col: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        addView(txt(label, 10f, DIM))
        addView(txt("--", 17f, col, true).also { tv[id] = it })
    }

    private fun big(id: String, unit: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        addView(txt("--", 34f, Color.WHITE, true).also { tv[id] = it })
        addView(txt(" $unit", 10f, DIM).apply { setPadding(0, dp(14), 0, 0) })
    }

    private fun style(id: String) {
        val a = on.contains(id)
        cells[id]?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (a) { colors = intArrayOf(LIGHT, SILV); setStroke(dp(2), 0xFFFFFFFF.toInt()) }
            else { setColor(0x2EFFFFFF); setStroke(dp(1), 0x33FFFFFF) }
        }
        cells[id]?.setTextColor(if (a) INK else Color.WHITE)
    }

    private fun cell(id: String, ic: String, label: String, toggle: Boolean, f: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { topMargin = dp(8) }
        val c = txt(ic, 12f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            setOnClickListener {
                if (toggle) { if (!on.remove(id)) on.add(id); style(id); f(on.contains(id)) } else f(true)
            }
        }
        cells[id] = c; style(id)
        addView(c); addView(txt(label, 10f, DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
    }

    private fun row(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; v.forEach { addView(it) }
    }

    private fun selectSeg(i: Int) {
        segs.forEachIndexed { k, t ->
            t.background = if (k == i) grad(12, LIGHT, SILV) else null
            t.setTextColor(if (k == i) INK else DIM)
        }
    }

    private fun buildUi() {
        val me = this
        val sc = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            background = grad(14, 0x22FFFFFF, 0x22FFFFFF)
            val ll = LinearLayout(context).apply { setPadding(dp(3), dp(3), dp(3), dp(3)) }
            Engine.modes.forEachIndexed { i, m ->
                ll.addView(txt(m.nama, 12f, DIM, true).apply {
                    setPadding(dp(14), dp(9), dp(14), dp(9)); gravity = Gravity.CENTER
                    setOnClickListener { Engine.prefs(me).edit().putInt("mode", i).apply(); selectSeg(i); Engine.applyMode(me, m) }
                }.also { segs.add(it) })
            }
            addView(ll)
        }
        selectSeg(Engine.prefs(this).getInt("mode", 1))
        val hp = if (Engine.brand(this) == "samsung") "Samsung" else "HP Lain"

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; minimumWidth = dp(300); setPadding(dp(14), dp(10), dp(14), dp(12))
            background = LayerDrawable(arrayOf(grad(22, 0x99FFFFFF.toInt(), 0x22FFFFFF), grad(21, 0xF2101012.toInt(), 0xF21B1C1F.toInt()))).apply {
                setLayerInset(1, dp(2), dp(2), dp(2), dp(2))
            }
            addView(row(
                txt("KOSMIK TURBOX", 12f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) },
                txt("By Imzyy Lite  ", 10f, GOLD),
                txt("TUTUP", 10f, CY, true).apply { setOnClickListener { stopSelf() } }))
            addView(row(stat("fps", "FPS", CY), stat("gpu", "GPU", 0xFFC4C8CF.toInt()), stat("cpu", "CPU", GOLD)).apply { setPadding(0, dp(8), 0, dp(4)) })
            addView(row(big("ping", "ms jaringan"), big("bat", "% baterai")))
            addView(sc.apply { (layoutParams as? LinearLayout.LayoutParams) })
            addView(row(
                cell("net", "NET", "Jaringan", true) {
                    Engine.run("Prioritas jaringan", if (it) "cmd netpolicy set restrict-background false\nsettings put global mobile_data_always_on 1" else "settings put global mobile_data_always_on 0") },
                cell("cool", "COOL", "Pendingin", false) { Engine.pendingin(me) },
                cell("dnd", "DND", "Notifikasi", true) {
                    Engine.run("Mode DND", if (it) "cmd notification set_dnd priority" else "cmd notification set_dnd off") },
                cell("rot", "LOCK", "Kunci Rotasi", true) {
                    Engine.run("Kunci rotasi", "settings put system accelerometer_rotation ${if (it) 0 else 1}") }))
            addView(row(
                cell("hdr", "HDR", "HDR Boost", true) { Engine.grafik(me, if (it) "Bagus Banget" else "Standar") },
                cell("ram", "RAM", "Bersihin", false) { Engine.bersihkan() },
                cell("pix", "PIXEL", "Kotak", true) {
                    Engine.blok(me, if (it) Engine.prefs(me).getInt("lv_" + Engine.pkg(me), 2) else 0) },
                cell("hp", "HP", hp, false) { Engine.opsiHp(me) }))
            addView(row(
                cell("mk", "MAKRO", "Makro", true) { if (it) Macro.start(me) else Macro.stop() },
                cell("shot", "SHOT", "Screenshot", false) { shot() },
                cell("app", "BUKA", "Buka App", false) { startActivity(Intent(me, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                View(me).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }))
        }

        val SW = dp(54)
        fun screen() = wm.currentWindowMetrics.bounds
        fun circle(fill: Int, st: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill); setStroke(dp(1), st) }
        fun actv() = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(LIGHT, SILV)).apply { shape = GradientDrawable.OVAL; setStroke(dp(1), 0xFFFFFFFF.toInt()) }
        val sp = lp(0, dp(220)); val pp = lp(0, dp(220))
        fun isRight() = sp.x + SW / 2 > screen().width() / 2
        fun placePanel() {
            val sc = screen(); body.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val pw = maxOf(body.measuredWidth, dp(300)); val ph = body.measuredHeight
            pp.x = if (isRight()) sp.x - pw - dp(8) else sp.x + SW + dp(8)
            pp.y = sp.y.coerceAtMost(sc.height() - ph - dp(8)).coerceAtLeast(0)
            if (body.isAttachedToWindow) wm.updateViewLayout(body, pp)
        }
        fun togglePanel() {
            open = !open
            val dx0 = if (isRight()) 48f else -48f
            if (open) {
                placePanel(); body.visibility = View.VISIBLE; body.alpha = 0f; body.translationX = dx0
                body.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
                frames = 0; n = 0; Choreographer.getInstance().postFrameCallback(fcb); h.post(tick)
            } else body.animate().alpha(0f).translationX(dx0).setDuration(160).withEndAction { if (!open) body.visibility = View.GONE }.start()
        }
        fun mini(t: String, f: (TextView) -> Unit) = txt(t, 9f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = circle(0x33FFFFFF, 0x44FFFFFF)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { topMargin = dp(6) }
            setOnClickListener { v ->
                v.animate().scaleX(.82f).scaleY(.82f).setDuration(70).withEndAction { v.animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start()
                f(this)
            }
        }
        val grip = txt("KT", 14f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setTextColor(INK)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(LIGHT, SILV)).apply { shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        val modeBtn = mini(Engine.modes[Engine.prefs(this).getInt("mode", 1)].nama.take(3).uppercase()) { v ->
            val i = (Engine.prefs(me).getInt("mode", 1) + 1) % Engine.modes.size
            Engine.prefs(me).edit().putInt("mode", i).apply(); selectSeg(i)
            v.text = Engine.modes[i].nama.take(3).uppercase(); Engine.applyMode(me, Engine.modes[i])
        }
        val mkBtn = mini("MK") { v ->
            if (Macro.running) Macro.stop() else Macro.start(me)
            v.background = if (Macro.running) actv() else circle(0x33FFFFFF, 0x44FFFFFF)
            v.setTextColor(if (Macro.running) INK else Color.WHITE)
        }
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; minimumWidth = SW
            setPadding(dp(7), dp(8), dp(7), dp(8))
            background = grad(22, 0xDD0E0E10.toInt(), 0xDD1E1F23.toInt()).apply { setStroke(dp(1), 0x55FFFFFF) }
            addView(grip); addView(modeBtn)
            addView(mini("RAM") { Engine.bersihkan() }); addView(mini("COOL") { Engine.pendingin(me) }); addView(mkBtn)
        }
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        grip.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = sp.x; sy = sp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - dx) > 12 || Math.abs(e.rawY - dy) > 12) moved = true
                    if (moved) {
                        sp.x = sx + (e.rawX - dx).toInt(); sp.y = sy + (e.rawY - dy).toInt()
                        wm.updateViewLayout(side, sp); if (open) placePanel()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) togglePanel() else {
                    val sc = screen(); val to = if (sp.x + SW / 2 > sc.width() / 2) sc.width() - SW else 0
                    sp.y = sp.y.coerceIn(0, maxOf(0, sc.height() - side.height))
                    android.animation.ValueAnimator.ofInt(sp.x, to).apply {
                        duration = 280; interpolator = OvershootInterpolator(0.6f)
                        addUpdateListener { sp.x = it.animatedValue as Int; wm.updateViewLayout(side, sp); if (open) placePanel() }
                    }.start()
                }
            }
            true
        }
        body.visibility = View.GONE
        placePanel()
        wm.addView(body, pp); wm.addView(side, sp)
        bubble = side; panel = body
    }

    private fun shot() {
        if (!Engine.ready()) { Engine.log.value = "Shizuku belum aktif, screenshot gagal."; return }
        panel?.visibility = View.INVISIBLE; bubble?.visibility = View.INVISIBLE
        h.postDelayed({
            thread {
                val b = Engine.shot()
                if (b != null && b.size > 1000) java.io.File(filesDir, "shot.png").writeBytes(b)
                h.post {
                    panel?.visibility = View.VISIBLE; bubble?.visibility = View.VISIBLE
                    if (b != null && b.size > 1000) startActivity(Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra("tab", 4))
                    else Engine.log.value = "Screenshot gagal, cek Shizuku."
                }
            }
        }, 350)
    }

    override fun onDestroy() {
        open = false
        bubble?.let { wm.removeView(it) }; panel?.let { wm.removeView(it) }
        super.onDestroy()
    }
}
