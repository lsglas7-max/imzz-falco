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

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: TextView? = null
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

    private val VI = 0xFF8B5CFF.toInt(); private val CY = 0xFF39E6FF.toInt()
    private val GOLD = 0xFFFFD27A.toInt(); private val DIM = 0xFF8C96B8.toInt()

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
        typeface = if (bold) Typeface.create("sans-serif-condensed", Typeface.BOLD) else Typeface.DEFAULT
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
            if (a) { colors = intArrayOf(VI, 0xFF2D7BFF.toInt()); setStroke(dp(2), CY) }
            else { setColor(0x2EFFFFFF); setStroke(dp(1), 0x33FFFFFF) }
        }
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
            t.background = if (k == i) grad(12, VI, CY) else null
            t.setTextColor(if (k == i) Color.WHITE else DIM)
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
            background = LayerDrawable(arrayOf(grad(22, VI, CY), grad(21, 0xF2090D22.toInt(), 0xF2101640.toInt()))).apply {
                setLayerInset(1, dp(2), dp(2), dp(2), dp(2))
            }
            addView(row(
                txt("KOSMIK TURBOX", 12f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) },
                txt("By Imzyy Lite  ", 10f, GOLD),
                txt("TUTUP", 10f, CY, true).apply { setOnClickListener { stopSelf() } }))
            addView(row(stat("fps", "FPS", CY), stat("gpu", "GPU", VI), stat("cpu", "CPU", GOLD)).apply { setPadding(0, dp(8), 0, dp(4)) })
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

        val b = txt("KT", 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = grad(28, VI, CY).apply { shape = GradientDrawable.OVAL }
            width = dp(52); height = dp(52)
        }
        val bp = lp(dp(8), dp(200)); val pp = lp(dp(8), dp(264))
        body.visibility = View.GONE
        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0; var moved = false
        b.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = bp.x; sy = bp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - dx) > 12 || Math.abs(e.rawY - dy) > 12) moved = true
                    bp.x = sx + (e.rawX - dx).toInt(); bp.y = sy + (e.rawY - dy).toInt()
                    pp.x = bp.x; pp.y = bp.y + dp(60)
                    wm.updateViewLayout(b, bp); wm.updateViewLayout(body, pp)
                }
                MotionEvent.ACTION_UP -> if (!moved) {
                    open = body.visibility == View.GONE
                    body.visibility = if (open) View.VISIBLE else View.GONE
                    if (open) { frames = 0; n = 0; Choreographer.getInstance().postFrameCallback(fcb); h.post(tick) }
                }
            }
            true
        }
        wm.addView(body, pp); wm.addView(b, bp)
        bubble = b; panel = body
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
