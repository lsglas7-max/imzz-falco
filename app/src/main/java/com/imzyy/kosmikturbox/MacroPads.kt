package com.imzyy.kosmikturbox

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * TOMBOL MAKRO LANGSUNG.
 *
 * Satu ketukan "＋ TOMBOL MAKRO" langsung memunculkan tombol bulat di atas game (bisa diseret ke mana saja).
 * Tombol baru berstatus ✎ RACIK: ketuk tombolnya → editor kecil terbuka di layar, racik urutan aksi
 * (KLIK, TAHAN, GESER, JEDA, dst) langsung di situ, tekan SELESAI. Setelah itu tombol berstatus ▶ MAIN:
 * ketuk = jalan / berhenti, tahan lama = racik lagi. Memakai runner [Macro] yang sama dengan menu Makro.
 */
class MacroPads(private val ctx: Context, private val wm: WindowManager) {
    private class Pad(val slot: Int, var fx: Int, var fy: Int, var edit: Boolean, var color: Int)

    private val h = Handler(Looper.getMainLooper())
    private val pads = ArrayList<Pad>()
    private val views = HashMap<Int, TextView>()
    private val lps = HashMap<Int, WindowManager.LayoutParams>()
    private var started = false
    private var hidden = false
    private var userVisible = true
    private var editorView: View? = null
    private var editorSlot = -1
    private var pickerView: View? = null
    private var stepList: LinearLayout? = null
    private var countLabel: TextView? = null
    private var lastW = 0
    private var lastH = 0

    private companion object {
        const val KEY = "mpads_v1"
        const val MAX_STEPS = 120
        val COLORS = listOf(
            0xFFFF344B.toInt() to 0xFF8D1020.toInt(),
            0xFFE6E8EC.toInt() to 0xFF7F858E.toInt(),
            0xFF38C8FF.toInt() to 0xFF0A5A86.toInt(),
            0xFFFFB02E.toInt() to 0xFF9A5A00.toInt(),
            0xFF38E08A.toInt() to 0xFF0F6B3C.toInt()
        )
        val LOOPS = listOf(1, 3, 5, 10, 0)
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).roundToInt()
    private fun toast(s: String) { try { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }
    private fun prefs() = Engine.prefs(ctx)

    // ---------------------------------------------------------------- lifecycle

    fun start() {
        if (started) return
        started = true
        userVisible = prefs().getBoolean("mpads_visible", true)
        load()
        val b = wm.currentWindowMetrics.bounds
        lastW = b.width(); lastH = b.height()
        pads.forEach { createPad(it) }
        h.postDelayed(ticker, 700)
    }

    fun destroy() {
        started = false
        h.removeCallbacksAndMessages(null)
        closeEditor(); closePicker()
        views.values.forEach { try { wm.removeView(it) } catch (_: Throwable) {} }
        views.clear(); lps.clear()
    }

    /** Dipanggil saat panel utama dibuka/ditutup: tombol disembunyikan selama panel terbuka. */
    fun setHidden(value: Boolean) {
        hidden = value
        applyVisibility()
    }

    fun toggleVisible(): Boolean {
        userVisible = !userVisible
        prefs().edit().putBoolean("mpads_visible", userVisible).apply()
        applyVisibility()
        toast(if (userVisible) "Tombol makro ditampilkan" else "Tombol makro disembunyikan")
        return userVisible
    }

    fun count(): Int = pads.size

    fun reposition() {
        if (!started) return
        val b = wm.currentWindowMetrics.bounds
        if (b.width() == lastW && b.height() == lastH) return
        lastW = b.width(); lastH = b.height()
        closeEditor(); closePicker()
        pads.forEach { p ->
            val v = views[p.slot] ?: return@forEach
            val lp = lps[p.slot] ?: return@forEach
            val n = padLp(p, lp.width)
            lp.x = n.x; lp.y = n.y
            try { wm.updateViewLayout(v, lp) } catch (_: Throwable) {}
        }
    }

    /** Tambah tombol makro baru di layar dan langsung buka editor racik di dalamnya. */
    fun addNew(): Boolean {
        if (!started) start()
        val used = pads.map { it.slot }.toSet()
        val slot = (4..Macro.MAX_SLOT).firstOrNull { it !in used && !Macro.hasSteps(ctx, it) }
            ?: (1..3).firstOrNull { it !in used && !Macro.hasSteps(ctx, it) }
        if (slot == null) { toast("Slot makro penuh (${Macro.MAX_SLOT}) • hapus tombol lama dulu"); return false }
        val n = pads.size
        val pad = Pad(slot, (840 - (n % 5) * 110).coerceAtLeast(60), (260 + (n / 5) * 170).coerceAtMost(800), true, n % COLORS.size)
        pads.add(pad)
        save()
        if (!userVisible) { userVisible = true; prefs().edit().putBoolean("mpads_visible", true).apply() }
        createPad(pad)
        applyVisibility()
        openEditor(slot)
        return true
    }

    // ---------------------------------------------------------------- storage

    private fun load() {
        pads.clear()
        val raw = prefs().getString(KEY, "") ?: ""
        raw.split(";").filter { it.isNotBlank() }.forEach {
            try {
                val a = it.split(",")
                val slot = a[0].toInt().coerceIn(1, Macro.MAX_SLOT)
                if (pads.none { p -> p.slot == slot }) {
                    pads.add(Pad(slot, a[1].toInt().coerceIn(0, 1000), a[2].toInt().coerceIn(0, 1000), a[3] == "1", a[4].toInt().coerceIn(0, COLORS.lastIndex)))
                }
            } catch (_: Exception) {}
        }
    }

    private fun save() {
        prefs().edit().putString(KEY, pads.joinToString(";") { "${it.slot},${it.fx},${it.fy},${if (it.edit) 1 else 0},${it.color}" }).apply()
    }

    // ---------------------------------------------------------------- pad views

    private val ticker = object : Runnable {
        override fun run() {
            if (!started) return
            refresh()
            h.postDelayed(this, 700)
        }
    }

    private fun applyVisibility() {
        val v = if (hidden || !userVisible) View.GONE else View.VISIBLE
        views.values.forEach { it.visibility = v }
        if (pickerView == null) editorView?.visibility = if (hidden) View.GONE else View.VISIBLE
    }

    private fun refresh() {
        pads.forEach { p -> views[p.slot]?.let { skin(p, it) } }
    }

    private fun skin(p: Pad, v: TextView) {
        val running = Macro.running && Macro.slot(ctx) == p.slot
        val n = Macro.stepCount(ctx, p.slot)
        val (a, b) = COLORS[p.color.coerceIn(0, COLORS.lastIndex)]
        val fill = if (p.edit && !running) intArrayOf(0xEE20242C.toInt(), 0xEE0E1014.toInt()) else intArrayOf(a, b)
        val d = GradientDrawable(GradientDrawable.Orientation.TL_BR, fill).apply { shape = GradientDrawable.OVAL }
        when {
            running -> d.setStroke(dp(3), Color.WHITE)
            p.edit -> d.setStroke(dp(2), 0xFFFFB02E.toInt(), dp(4).toFloat(), dp(3).toFloat())
            else -> d.setStroke(dp(1), 0x99FFFFFF.toInt())
        }
        v.background = d
        val glyph = if (running) "■" else if (p.edit) "✎" else "▶"
        v.text = "$glyph\nM${p.slot}·$n"
    }

    private fun padLp(p: Pad, size: Int): WindowManager.LayoutParams {
        val b = wm.currentWindowMetrics.bounds
        val rangeX = (b.width() - size).coerceAtLeast(0)
        val rangeY = (b.height() - size).coerceAtLeast(0)
        return WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (p.fx / 1000f * rangeX).roundToInt().coerceIn(0, rangeX)
            y = (p.fy / 1000f * rangeY).roundToInt().coerceIn(0, rangeY)
        }
    }

    private fun createPad(p: Pad) {
        if (views.containsKey(p.slot)) return
        val size = dp(prefs().getInt("pad_size_dp", 54).coerceIn(46, 72))
        val v = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textSize = 9f
            setTextColor(Color.WHITE)
            typeface = Fonts.tf(ctx, true)
            maxLines = 2
            includeFontPadding = false
            elevation = dp(8).toFloat()
            visibility = if (hidden || !userVisible) View.GONE else View.VISIBLE
        }
        val lp = padLp(p, size)
        skin(p, v)
        attachTouch(p, v, lp)
        try {
            wm.addView(v, lp)
            views[p.slot] = v
            lps[p.slot] = lp
        } catch (_: Throwable) {}
    }

    private fun removePad(slot: Int) {
        closeEditor(); closePicker()
        views.remove(slot)?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        lps.remove(slot)
        pads.removeAll { it.slot == slot }
        save()
        Macro.clearSlot(ctx, slot)
        prefs().edit().remove("mpad_loop_$slot").apply()
        toast("Tombol M$slot dihapus")
    }

    private fun attachTouch(p: Pad, v: TextView, lp: WindowManager.LayoutParams) {
        val slop = dp(7)
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longFired = false
        val longRun = Runnable {
            if (!moved) {
                longFired = true
                try { v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) } catch (_: Throwable) {}
                openEditor(p.slot)
            }
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longFired = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).start()
                    h.postDelayed(longRun, 480)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) { moved = true; h.removeCallbacks(longRun) }
                    if (moved) {
                        val b = wm.currentWindowMetrics.bounds
                        lp.x = (startX + dx).roundToInt().coerceIn(0, (b.width() - lp.width).coerceAtLeast(0))
                        lp.y = (startY + dy).roundToInt().coerceIn(0, (b.height() - lp.height).coerceAtLeast(0))
                        try { wm.updateViewLayout(v, lp) } catch (_: Throwable) {}
                    }
                }
                MotionEvent.ACTION_UP -> {
                    h.removeCallbacks(longRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    if (moved) {
                        val b = wm.currentWindowMetrics.bounds
                        val rx = (b.width() - lp.width).coerceAtLeast(1)
                        val ry = (b.height() - lp.height).coerceAtLeast(1)
                        p.fx = (lp.x * 1000f / rx).roundToInt().coerceIn(0, 1000)
                        p.fy = (lp.y * 1000f / ry).roundToInt().coerceIn(0, 1000)
                        save()
                    } else if (!longFired) onTap(p)
                }
                MotionEvent.ACTION_CANCEL -> {
                    h.removeCallbacks(longRun)
                    v.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                }
            }
            true
        }
    }

    private fun onTap(p: Pad) {
        if (Macro.running) {
            Macro.stop()
            toast("Makro dihentikan ■")
            refresh()
            return
        }
        if (p.edit || Macro.stepCount(ctx, p.slot) == 0) {
            openEditor(p.slot)
            return
        }
        runPad(p)
    }

    private fun runPad(p: Pad) {
        val loop = prefs().getInt("mpad_loop_${p.slot}", 1)
        prefs().edit().putInt("mk_loop", loop).apply()
        Macro.runSlot(ctx, p.slot)
        h.postDelayed({
            if (!Macro.running) toast(Engine.log.value.take(120))
            refresh()
        }, 450)
    }

    // ---------------------------------------------------------------- editor (racik di dalam tombol)

    private fun chip(label: String, fill: Int, sizeSp: Float = 9f, onClick: (TextView) -> Unit): TextView = TextView(ctx).apply {
        text = label
        textSize = sizeSp
        setTextColor(Color.WHITE)
        typeface = Fonts.tf(ctx, true)
        gravity = Gravity.CENTER
        maxLines = 1
        setPadding(dp(4), 0, dp(4), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat(); setColor(fill); setStroke(dp(1), 0x55FFFFFF)
        }
        setOnClickListener { onClick(this) }
    }

    private fun weighted(v: View, height: Int, left: Int = 2, right: Int = 2): View {
        v.layoutParams = LinearLayout.LayoutParams(0, height, 1f).apply { leftMargin = dp(left); rightMargin = dp(right) }
        return v
    }

    private fun shortName(t: String) = when (t) {
        "TAP" -> "KLIK"
        "DOUBLE" -> "2x KLIK"
        "MULTI" -> "MULTI"
        "TAHAN" -> "TAHAN"
        "GESER" -> "GESER"
        "SPAM" -> "SPAM"
        else -> "JEDA"
    }

    private fun closeEditor() {
        editorView?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        editorView = null; stepList = null; countLabel = null; editorSlot = -1
    }

    private fun closePicker() {
        pickerView?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        pickerView = null
    }

    private fun openEditor(slot: Int) {
        val p = pads.firstOrNull { it.slot == slot } ?: return
        closeEditor(); closePicker()
        p.edit = true
        save()
        Macro.setSlot(ctx, slot)
        editorSlot = slot
        refresh()

        val b = wm.currentWindowMetrics.bounds
        val cardW = minOf(dp(440), b.width() - dp(16))
        val listH = minOf(dp(176), (b.height() * 0.30f).roundToInt())

        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        stepList = list
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(-1, listH).apply { topMargin = dp(4); bottomMargin = dp(4) }
            background = GradientDrawable().apply { cornerRadius = dp(9).toFloat(); setColor(0x66000000) }
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(list)
        }
        val count = TextView(ctx).apply {
            textSize = 8f; setTextColor(0xFF9A9EA6.toInt()); typeface = Fonts.tf(ctx, true)
        }
        countLabel = count

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(TextView(ctx).apply {
                text = "RACIK • TOMBOL M$slot"; textSize = 10.5f; setTextColor(Color.WHITE)
                typeface = Fonts.tf(ctx, true); letterSpacing = 0.05f
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(count)
            addView(chip("✕", 0x66303640, 11f) { closeEditor() }.apply {
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(26)).apply { leftMargin = dp(6) }
            })
        }

        fun paletteRow(types: List<String>): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            types.forEach { t ->
                val def = MacroBlocks.definition(t)
                addView(weighted(chip(shortName(t), def.color, 8.8f) { addBlock(t) }, dp(32)))
            }
        }

        val help = TextView(ctx).apply {
            text = "Ketuk blok → ketuk titik di game. − / + ubah durasi atau jumlah."
            textSize = 7.4f; setTextColor(0xFF9A9EA6.toInt()); typeface = Fonts.tf(ctx, false)
            setPadding(dp(2), dp(4), dp(2), 0)
        }

        var armed = false
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            addView(weighted(chip("▶ TES", 0xFF168C69.toInt(), 8.6f) {
                closeEditor()
                h.postDelayed({ pads.firstOrNull { it.slot == slot }?.let { runPad(it) } }, 260)
            }, dp(34)))
            addView(weighted(chip(loopLabel(slot), 0x663A4150, 8.6f) { t ->
                val cur = prefs().getInt("mpad_loop_$slot", 1)
                val next = LOOPS[(LOOPS.indexOf(cur).let { if (it < 0) 0 else it } + 1) % LOOPS.size]
                prefs().edit().putInt("mpad_loop_$slot", next).apply()
                t.text = loopLabel(slot)
            }, dp(34)))
            addView(weighted(chip("WARNA", 0x663A4150, 8.6f) {
                p.color = (p.color + 1) % COLORS.size
                save(); refresh()
            }, dp(34)))
            addView(weighted(chip("HAPUS", 0xFF5A1620.toInt(), 8.6f) { t ->
                if (!armed) {
                    armed = true
                    t.text = "YAKIN?"
                    h.postDelayed({ armed = false; t.text = "HAPUS" }, 2500)
                } else removePad(slot)
            }, dp(34)))
            addView(weighted(chip("✓ SELESAI", 0xFFFF344B.toInt(), 8.6f) {
                p.edit = false
                save()
                closeEditor()
                refresh()
                toast(if (Macro.stepCount(ctx, slot) == 0) "Tombol M$slot masih kosong • tetap mode racik" else "Tombol M$slot siap • ketuk = jalan • tahan = racik lagi")
                if (Macro.stepCount(ctx, slot) == 0) { p.edit = true; save(); refresh() }
            }, dp(34)))
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(8))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xF20A0B10.toInt(), 0xEE15171D.toInt())).apply {
                cornerRadius = dp(16).toFloat(); setStroke(dp(1), 0xDDFF344B.toInt())
            }
            elevation = dp(12).toFloat()
            addView(header)
            addView(paletteRow(listOf("TAP", "DOUBLE", "MULTI", "TAHAN")))
            addView(paletteRow(listOf("GESER", "SPAM", "TUNGGU")))
            addView(help)
            addView(scroll)
            addView(footer)
        }

        val lp = WindowManager.LayoutParams(
            cardW, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((b.width() - cardW) / 2).coerceAtLeast(0)
            y = dp(8)
        }
        try {
            wm.addView(card, lp)
            editorView = card
            renderSteps()
        } catch (_: Throwable) {
            editorView = null; stepList = null; countLabel = null
            toast("Gagal membuka editor • cek izin tampil di atas aplikasi")
        }
    }

    private fun loopLabel(slot: Int): String {
        val v = prefs().getInt("mpad_loop_$slot", 1)
        return if (v == 0) "LOOP ∞" else "LOOP ${v}x"
    }

    private fun renderSteps() {
        val list = stepList ?: return
        list.removeAllViews()
        countLabel?.text = "${Macro.steps.size}/$MAX_STEPS LANGKAH"
        if (Macro.steps.isEmpty()) {
            list.addView(TextView(ctx).apply {
                text = "Belum ada langkah.\nTekan blok di atas lalu ketuk titik di game."
                textSize = 9f; setTextColor(0xFF9A9EA6.toInt()); gravity = Gravity.CENTER
                typeface = Fonts.tf(ctx, false)
                setPadding(dp(8), dp(14), dp(8), dp(14))
            })
            return
        }
        Macro.steps.toList().forEachIndexed { i, s -> list.addView(stepRow(i, s)) }
    }

    private fun small(label: String, visible: Boolean = true, onClick: () -> Unit): View {
        val t = chip(label, 0x55343A45, 10f) { onClick() }
        t.layoutParams = LinearLayout.LayoutParams(dp(27), dp(26)).apply { leftMargin = dp(2) }
        t.setPadding(0, 0, 0, 0)
        if (!visible) { t.visibility = View.INVISIBLE; t.isClickable = false }
        return t
    }

    private fun stepRow(i: Int, s: Step): View {
        val def = MacroBlocks.definition(s.t)
        val adjustable = s.t != "TAP"
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(2), dp(3), dp(2))
            layoutParams = LinearLayout.LayoutParams(-1, dp(34)).apply { bottomMargin = dp(3) }
            background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0x33FFFFFF) }
            addView(TextView(ctx).apply {
                text = "${i + 1}"; textSize = 8f; setTextColor(0xFF9A9EA6.toInt()); gravity = Gravity.CENTER
                typeface = Fonts.tf(ctx, true)
                layoutParams = LinearLayout.LayoutParams(dp(18), -2)
            })
            addView(TextView(ctx).apply {
                text = shortName(s.t); textSize = 7.6f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                typeface = Fonts.tf(ctx, true); maxLines = 1
                background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(def.color) }
                layoutParams = LinearLayout.LayoutParams(dp(50), dp(22))
            })
            addView(TextView(ctx).apply {
                text = MacroBlocks.detail(s); textSize = 7.6f; setTextColor(0xFFE6E8EC.toInt())
                typeface = Fonts.tf(ctx, false); maxLines = 2
                setPadding(dp(5), 0, dp(2), 0)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(small("−", adjustable) { nudge(i, -1) })
            addView(small("+", adjustable) { nudge(i, 1) })
            addView(small("▲") { move(i, -1) })
            addView(small("▼") { move(i, 1) })
            addView(small("✕") { remove(i) })
        }
    }

    private fun nudge(i: Int, dir: Int) {
        val s = Macro.steps.getOrNull(i) ?: return
        val (inc, lo, hi) = when (s.t) {
            "DOUBLE" -> Triple(20, 40, 1000)
            "MULTI" -> Triple(1, 2, 10)
            "SPAM" -> Triple(if (s.p >= 10) 5 else 1, 1, 50)
            "TAHAN" -> Triple(100, 100, 8000)
            "GESER" -> Triple(50, 80, 3000)
            "TUNGGU" -> Triple(100, 50, 60000)
            else -> return
        }
        val np = (s.p + dir * inc).coerceIn(lo, hi)
        Macro.steps[i] = Step(s.t, s.x, s.y, s.x2, s.y2, np)
        Macro.save(ctx)
        renderSteps()
    }

    private fun move(i: Int, dir: Int) {
        val j = i + dir
        if (i !in Macro.steps.indices || j !in Macro.steps.indices) return
        val item = Macro.steps.removeAt(i)
        Macro.steps.add(j, item)
        Macro.save(ctx)
        renderSteps()
    }

    private fun remove(i: Int) {
        if (i !in Macro.steps.indices) return
        Macro.steps.removeAt(i)
        Macro.save(ctx)
        renderSteps()
        refresh()
    }

    private fun addBlock(type: String) {
        if (Macro.steps.size >= MAX_STEPS) { toast("Batas $MAX_STEPS langkah per tombol"); return }
        val def = MacroBlocks.definition(type)
        when (type) {
            "TUNGGU" -> {
                Macro.steps.add(Step("TUNGGU", 0, 0, 0, 0, def.defaultValue))
                Macro.save(ctx); renderSteps(); refresh()
            }
            "GESER" -> pick(true) { x, y, x2, y2 ->
                Macro.steps.add(Step("GESER", x, y, x2, y2, def.defaultValue))
                Macro.save(ctx); renderSteps(); refresh()
            }
            else -> pick(false) { x, y, _, _ ->
                Macro.steps.add(Step(type, x, y, 0, 0, def.defaultValue))
                Macro.save(ctx); renderSteps(); refresh()
            }
        }
    }

    /** Pemilih titik layar sendiri (tidak membuka panel utama), lengkap dengan tombol BATAL. */
    private fun pick(needsEnd: Boolean, done: (Int, Int, Int, Int) -> Unit) {
        closePicker()
        editorView?.visibility = View.GONE
        val b = wm.currentWindowMetrics.bounds
        val guide = TextView(ctx).apply {
            text = if (needsEnd) "GESER • 1/2\nKetuk TITIK AWAL di game" else "Ketuk TITIK TARGET di game"
            textSize = 10f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Fonts.tf(ctx, true)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat(); setColor(0xEE15191F.toInt()); setStroke(dp(1), 0xFFFF344B.toInt())
            }
        }
        val cancel = chip("BATAL", 0xFF5A1620.toInt(), 9f) {
            closePicker()
            editorView?.visibility = if (hidden) View.GONE else View.VISIBLE
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(guide)
            addView(cancel, LinearLayout.LayoutParams(dp(110), dp(34)).apply { topMargin = dp(6) })
        }
        val root = FrameLayout(ctx).apply {
            setBackgroundColor(0x33000000)
            addView(box, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(24) })
        }
        var first: Pair<Int, Int>? = null
        root.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val x = e.rawX.roundToInt().coerceAtLeast(0)
                val y = e.rawY.roundToInt().coerceAtLeast(0)
                val f = first
                if (needsEnd && f == null) {
                    first = x to y
                    guide.text = "AWAL: $x, $y\nKetuk TITIK AKHIR"
                } else {
                    closePicker()
                    editorView?.visibility = if (hidden) View.GONE else View.VISIBLE
                    if (f == null) done(x, y, x, y) else done(f.first, f.second, x, y)
                }
            }
            true
        }
        val params = WindowManager.LayoutParams(
            b.width(), b.height(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 0 }
        try {
            wm.addView(root, params)
            pickerView = root
        } catch (_: Throwable) {
            pickerView = null
            editorView?.visibility = View.VISIBLE
            toast("Gagal membuka pemilih titik • cek izin tampil di atas aplikasi")
        }
    }
}
