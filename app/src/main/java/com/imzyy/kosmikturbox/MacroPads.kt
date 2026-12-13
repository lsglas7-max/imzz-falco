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
import android.widget.EditText
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.InputType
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
    private class Pad(val slot: Int, var fx: Int, var fy: Int, var edit: Boolean, var color: Int, var targetPackage: String = "")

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
    private var pcStepList: LinearLayout? = null
    private var pcCountLabel: TextView? = null
    private var touchStatusLabel: TextView? = null
    private var lastW = 0
    private var lastH = 0

    private companion object {
        const val KEY = "mpads_v1"
        const val MAX_STEPS = 120
        val COLORS = listOf(
            0xFFFFD98B.toInt() to 0xFF8B5A21.toInt(),
            0xFFE6B45B.toInt() to 0xFF704319.toInt(),
            0xFFF3E4C4.toInt() to 0xFF80633A.toInt(),
            0xFFFFB64A.toInt() to 0xFF8F571B.toInt(),
            0xFF38E08A.toInt() to 0xFF0F6B3C.toInt()
        )
        val LOOPS = listOf(1, 3, 5, 10, 0)
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).roundToInt()
    private fun toast(s: String) { try { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }
    private fun prefs() = Engine.prefs(ctx)

    /** Foreground game wins; the selected game in the Game tab is the manual fallback. */
    private fun currentGamePackage(): String {
        val active = TouchControlAccessibilityService.activePackage.trim()
        if (active.isNotBlank() && active != ctx.packageName &&
            active != "com.android.systemui" && active != "com.android.settings") return active
        val selected = Engine.pkg(ctx).trim()
        return selected.takeIf { it.isNotBlank() && it != ctx.packageName }.orEmpty()
    }

    private fun isVisibleForGame(p: Pad): Boolean {
        if (p.targetPackage.isBlank()) return true
        return currentGamePackage().equals(p.targetPackage, ignoreCase = true)
    }

    private fun targetSummary(p: Pad): String =
        if (p.targetPackage.isBlank()) "GLOBAL • semua aplikasi" else "GAME • ${p.targetPackage}"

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
        val target = currentGamePackage()
        val pad = Pad(slot, (840 - (n % 5) * 110).coerceAtLeast(60), (260 + (n / 5) * 170).coerceAtMost(800), true, n % COLORS.size, target)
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
                    val target = a.getOrNull(5)?.take(180).orEmpty()
                    pads.add(Pad(slot, a[1].toInt().coerceIn(0, 1000), a[2].toInt().coerceIn(0, 1000), a[3] == "1", a[4].toInt().coerceIn(0, COLORS.lastIndex), target))
                }
            } catch (_: Exception) {}
        }
    }

    private fun save() {
        prefs().edit().putString(KEY, pads.joinToString(";") { "${it.slot},${it.fx},${it.fy},${if (it.edit) 1 else 0},${it.color},${it.targetPackage}" }).apply()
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
        pads.forEach { p ->
            val visible = !hidden && userVisible && isVisibleForGame(p)
            views[p.slot]?.visibility = if (visible) View.VISIBLE else View.GONE
        }
        if (pickerView == null) editorView?.visibility = if (hidden) View.GONE else View.VISIBLE
    }

    private fun refresh() {
        pads.forEach { p -> views[p.slot]?.let { skin(p, it) } }
        val connected = TouchControlAccessibilityService.current != null
        val enabled = TouchControlAccessibilityService.isEnabled(ctx)
        touchStatusLabel?.apply {
            text = when {
                connected -> "TOUCH ENGINE • TERHUBUNG ✓ • TAP/SWIPE/DRAG SIAP"
                enabled -> "TOUCH ENGINE • AKTIF DI SETELAN, BELUM TERSAMBUNG"
                else -> "TOUCH ENGINE • NONAKTIF — IZIN AKSESIBILITAS DIPERLUKAN"
            }
            setTextColor(if (connected) 0xFF7DE0AD.toInt() else 0xFFFFB36A.toInt())
        }
        applyVisibility()
    }

    private fun skin(p: Pad, v: TextView) {
        val running = (Macro.running && Macro.slot(ctx) == p.slot) || (PcMacroRunner.running && Macro.slot(ctx) == p.slot)
        val n = Macro.stepCount(ctx, p.slot) + PcMacroStore.count(ctx, p.slot)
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
            visibility = if (hidden || !userVisible || !isVisibleForGame(p)) View.GONE else View.VISIBLE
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
        if (Macro.running || PcMacroRunner.running) {
            Macro.stop()
            toast("Makro dihentikan • semua key dilepas ■")
            refresh()
            return
        }
        if (p.edit || !Macro.hasSteps(ctx, p.slot)) {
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
            if (!Macro.running && !PcMacroRunner.running) toast(Engine.log.value.take(120))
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
        "GESER" -> "SWIPE"
        "DRAG" -> "DRAG"
        "SPAM" -> "SPAM"
        "FLICKER" -> "FLICKER"
        else -> "JEDA"
    }

    private fun closeEditor() {
        editorView?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        editorView = null; stepList = null; countLabel = null; touchStatusLabel = null; editorSlot = -1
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
        val cardW = minOf(dp(340), (b.width() - dp(20)).coerceAtLeast(dp(260)))
        val listH = minOf(dp(118), (b.height() * 0.22f).roundToInt().coerceAtLeast(dp(76)))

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
            textSize = 7.4f; setTextColor(0xFF9B907E.toInt()); typeface = Fonts.tf(ctx, true)
        }
        countLabel = count

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(TextView(ctx).apply {
                text = "RACIK • M$slot"; textSize = 9f; setTextColor(Color.WHITE)
                typeface = Fonts.tf(ctx, true); letterSpacing = 0.05f
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            addView(count)
            addView(chip(if (userVisible) "HIDE" else "SHOW", 0x66303640, 6.8f) {
                toggleVisible()
                it.text = if (userVisible) "HIDE" else "SHOW"
                if (!userVisible) closeEditor()
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(38), dp(24)).apply { leftMargin = dp(4) } })
            addView(chip("✕", 0x66303640, 9f) { closeEditor() }.apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { leftMargin = dp(4) }
            })
        }

        fun paletteRow(types: List<String>): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
            types.forEach { t ->
                val def = MacroBlocks.definition(t)
                addView(weighted(chip(shortName(t), def.color, 7.8f) { addBlock(t) }, dp(28)))
            }
        }

        val help = TextView(ctx).apply {
            text = "TAP = ketuk layar • SWIPE = sapuan satu jari • DRAG = sentuh-tahan-gerak-lepas. Makro mengirim input sentuh, bukan menaikkan FPS. Titik memakai piksel layar saat ini; tidak mengubah DPI/resolusi."
            textSize = 6.7f; setTextColor(0xFF9B907E.toInt()); typeface = Fonts.tf(ctx, false)
            setPadding(dp(2), dp(4), dp(2), 0)
        }

        // Per-slot PELICIN controls: presets are starting points, every numeric value stays editable.
        var tuningProfile = MacroTuningStore.load(ctx, slot).profile
        val savedTuning = MacroTuningStore.load(ctx, slot)
        fun numberField(value: String, hintText: String, decimals: Boolean = false, signed: Boolean = false): EditText = EditText(ctx).apply {
            setSingleLine(true)
            textSize = 8f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF91846E.toInt())
            hint = hintText
            setText(value)
            inputType = InputType.TYPE_CLASS_NUMBER or
                (if (decimals) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0) or
                (if (signed) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
            gravity = Gravity.CENTER
            setPadding(dp(3), 0, dp(3), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat(); setColor(0xFF21180B.toInt()); setStroke(dp(1), 0x668A642F)
            }
            layoutParams = LinearLayout.LayoutParams(-1, dp(28))
        }
        val flickerField = numberField(savedTuning.flickerMs.toString(), "ms")
        val speedField = numberField(String.format(java.util.Locale.US, "%.2f", savedTuning.speed), "x", decimals = true)
        val gapField = numberField(savedTuning.gapMs.toString(), "ms")
        val curveField = numberField(savedTuning.swipeCurvePercent.toString(), "%", signed = true)
        fun setTuningFields(value: MacroTuning) {
            flickerField.setText(value.flickerMs.toString())
            speedField.setText(String.format(java.util.Locale.US, "%.2f", value.speed))
            gapField.setText(value.gapMs.toString())
            curveField.setText(value.swipeCurvePercent.toString())
            tuningProfile = value.profile
        }
        fun tuningField(label: String, edit: EditText): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(2); rightMargin = dp(2) }
            addView(TextView(ctx).apply {
                text = label; textSize = 6.2f; setTextColor(0xFF9B907E.toInt())
                typeface = Fonts.tf(ctx, true); gravity = Gravity.CENTER
            })
            addView(edit)
        }
        var tuningToggleRef: TextView? = null
        val tuningPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) }
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat(); setColor(0x55262C36); setStroke(dp(1), 0x554F5B6B)
            }
            fun presetRow(names: List<String>) {
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(-1, dp(25)).apply { bottomMargin = dp(3) }
                    names.forEach { name ->
                        addView(weighted(chip(name, 0xFF5A472A.toInt(), 6.2f) {
                            if (name == "CUSTOM") tuningProfile = "CUSTOM"
                            else setTuningFields(MacroTuningStore.preset(name))
                            tuningToggleRef?.text = "PELICIN ▾ • $tuningProfile"
                            toast("Template $name dimuat • tekan SIMPAN SETELAN")
                        }, dp(24), 1, 1))
                    }
                })
            }
            presetRow(listOf("FLICKER", "ULTRAMEN", "LOYO"))
            presetRow(listOf("FLASHER", "LAMBAT", "CUSTOM"))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(tuningField("FLICKER ms", flickerField))
                addView(tuningField("SPEED x", speedField))
                addView(tuningField("GAP ms", gapField))
                addView(tuningField("SWIPE ARC %", curveField))
            })
            addView(chip("SIMPAN SETELAN PELICIN", 0xFF80551F.toInt(), 7f) {
                val value = MacroTuning(
                    profile = tuningProfile,
                    flickerMs = (flickerField.text?.toString()?.toIntOrNull() ?: 80).coerceIn(0, 3000),
                    speed = (speedField.text?.toString()?.toFloatOrNull() ?: 1f).coerceIn(0.25f, 4f),
                    gapMs = (gapField.text?.toString()?.toIntOrNull() ?: 80).coerceIn(0, 5000),
                    swipeCurvePercent = (curveField.text?.toString()?.toIntOrNull() ?: 0).coerceIn(-35, 35)
                )
                MacroTuningStore.save(ctx, slot, value)
                tuningProfile = value.profile
                tuningToggleRef?.text = "PELICIN ▾ • ${value.profile}"
                toast("Pelicin M$slot tersimpan • ${value.profile}")
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, dp(25)).apply { topMargin = dp(3) } })
            addView(TextView(ctx).apply {
                text = "FLICKER = jeda antar-ketuk • SPEED = pengali durasi • GAP = jeda blok • SWIPE ARC = lengkung jalur (-35 s/d +35). 0 = swipe lurus; lengkung perlu TOUCH ENGINE."
                textSize = 6.2f; setTextColor(0xFF9B907E.toInt()); typeface = Fonts.tf(ctx, false)
                setPadding(dp(2), dp(3), dp(2), 0); maxLines = 3
            })
        }
        val tuningToggle = chip("PELICIN ▾ • ${savedTuning.profile}", 0xFF302416.toInt(), 7f) {
            tuningPanel.visibility = if (tuningPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            it.text = if (tuningPanel.visibility == View.VISIBLE) "PELICIN ▴ • ${tuningProfile}" else "PELICIN ▾ • ${tuningProfile}"
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, dp(25)).apply { topMargin = dp(3) } }
        tuningToggleRef = tuningToggle

        val targetLabel = TextView(ctx).apply {
            text = "TARGET • ${targetSummary(p)}"
            textSize = 6.8f; setTextColor(0xFFB8C1CC.toInt()); typeface = Fonts.tf(ctx, true)
            setPadding(dp(2), dp(4), dp(2), dp(2)); maxLines = 2
        }
        val targetActions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(weighted(chip("IKAT GAME AKTIF", 0xFF80551F.toInt(), 6.8f) {
                val target = currentGamePackage()
                if (target.isBlank()) {
                    toast("Game belum terdeteksi • buka game atau pilih game di tab GAME")
                } else {
                    p.targetPackage = target
                    save(); targetLabel.text = "TARGET • ${targetSummary(p)}"
                    applyVisibility()
                    toast("M$slot terikat ke $target")
                }
            }, dp(25)))
            addView(weighted(chip("GLOBAL", 0xFF5A472A.toInt(), 6.8f) {
                p.targetPackage = ""
                save(); targetLabel.text = "TARGET • ${targetSummary(p)}"
                applyVisibility()
                toast("M$slot berlaku global")
            }, dp(25)))
        }

        val touchStatus = TextView(ctx).apply {
            textSize = 6.6f; typeface = Fonts.tf(ctx, true); setPadding(dp(2), dp(4), dp(2), dp(2))
        }
        touchStatusLabel = touchStatus
        refresh()
        val touchActions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(weighted(chip("AKTIFKAN", 0xFF5A472A.toInt(), 6.8f) {
                TouchControlAccessibilityService.openSettings(ctx)
                toast("Setelan Aksesibilitas: aktifkan Kosmik TurboX Touch Controls")
            }, dp(25)))
            addView(weighted(chip("TES TAP", 0xFFB7792E.toInt(), 6.8f) {
                val service = TouchControlAccessibilityService.current
                if (service == null) {
                    TouchControlAccessibilityService.openSettings(ctx)
                    toast("Aktifkan Touch Engine dahulu, lalu buka editor lagi untuk tes")
                } else pick(false) { x, y, _, _ ->
                    kotlin.concurrent.thread(name = "KosmikTouchTapTest") {
                        val ok = service.tapBlocking(x, y)
                        h.post { toast(if (ok) "TEST TAP BERHASIL • $x,$y" else "TEST TAP GAGAL • cek Touch Engine") }
                    }
                }
            }, dp(25)))
            addView(weighted(chip("TES DRAG", 0xFF9B6A2F.toInt(), 6.8f) {
                val service = TouchControlAccessibilityService.current
                if (service == null) {
                    TouchControlAccessibilityService.openSettings(ctx)
                    toast("Aktifkan Touch Engine dahulu, lalu buka editor lagi untuk tes")
                } else pick(true) { x, y, x2, y2 ->
                    kotlin.concurrent.thread(name = "KosmikTouchDragTest") {
                        val ok = service.dragBlocking(x, y, x2, y2, 550)
                        h.post { toast(if (ok) "TEST DRAG BERHASIL" else "TEST DRAG GAGAL • cek Touch Engine") }
                    }
                }
            }, dp(25)))
        }

        var armed = false
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            addView(weighted(chip("▶ TES", 0xFFB7792E.toInt(), 7.4f) {
                closeEditor()
                h.postDelayed({ pads.firstOrNull { it.slot == slot }?.let { runPad(it) } }, 260)
            }, dp(28)))
            addView(weighted(chip(loopLabel(slot), 0x663A4150, 7.4f) { t ->
                val cur = prefs().getInt("mpad_loop_$slot", 1)
                val next = LOOPS[(LOOPS.indexOf(cur).let { if (it < 0) 0 else it } + 1) % LOOPS.size]
                prefs().edit().putInt("mpad_loop_$slot", next).apply()
                t.text = loopLabel(slot)
            }, dp(28)))
            addView(weighted(chip("WARNA", 0x663A4150, 7.4f) {
                p.color = (p.color + 1) % COLORS.size
                save(); refresh()
            }, dp(28)))
            addView(weighted(chip("HAPUS", 0xFF5A1620.toInt(), 7.4f) { t ->
                if (!armed) {
                    armed = true
                    t.text = "YAKIN?"
                    h.postDelayed({ armed = false; t.text = "HAPUS" }, 2500)
                } else removePad(slot)
            }, dp(28)))
            addView(weighted(chip("✓ OK", 0xFFE6B45B.toInt(), 7.4f) {
                p.edit = false
                save()
                closeEditor()
                refresh()
                toast(if (!Macro.hasSteps(ctx, slot)) "Tombol M$slot masih kosong • tetap mode racik" else "Tombol M$slot siap • ketuk = jalan • tahan = racik lagi")
                if (!Macro.hasSteps(ctx, slot)) { p.edit = true; save(); refresh() }
            }, dp(28)))
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(6), dp(7), dp(7))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xF20A0B10.toInt(), 0xEE15171D.toInt())).apply {
                cornerRadius = dp(13).toFloat(); setStroke(dp(1), 0xDDFF344B.toInt())
            }
            elevation = dp(12).toFloat()
            addView(header)
            addView(targetLabel)
            addView(targetActions)

            val touchScroll = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(paletteRow(listOf("TAP", "DOUBLE", "MULTI", "TAHAN")))
                addView(paletteRow(listOf("GESER", "DRAG", "SPAM", "FLICKER")))
                addView(paletteRow(listOf("TUNGGU")))
                addView(help)
                addView(touchStatus)
                addView(touchActions)
                addView(tuningToggle)
                addView(tuningPanel)
                addView(scroll)
            }

            val pcScroll = ScrollView(ctx).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                layoutParams = LinearLayout.LayoutParams(-1, listH).apply { topMargin = dp(4); bottomMargin = dp(3) }
                background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0x66000000) }
                setPadding(dp(3), dp(3), dp(3), dp(3))
            }
            val pcList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            pcStepList = pcList
            pcScroll.addView(pcList)
            val pcCount = TextView(ctx).apply {
                textSize = 7f; setTextColor(0xFF9B907E.toInt()); typeface = Fonts.tf(ctx, true)
            }
            pcCountLabel = pcCount

            val pcSection = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            val pcKeyModeButton = chip(
                if (prefs().getBoolean("mpad_mobilador_mode", false)) "PC KEY MODE • ON" else "PC KEY MODE • OFF",
                if (prefs().getBoolean("mpad_mobilador_mode", false)) 0xFF80551F.toInt() else 0xFF4A3921.toInt(), 7.5f
            ) { t ->
                val enabled = !prefs().getBoolean("mpad_mobilador_mode", false)
                prefs().edit().putBoolean("mpad_mobilador_mode", enabled).apply()
                t.text = if (enabled) "PC KEY MODE • ON" else "PC KEY MODE • OFF"
                t.background = GradientDrawable().apply {
                    cornerRadius = dp(7).toFloat()
                    setColor(if (enabled) 0xFF80551F.toInt() else 0xFF4A3921.toInt())
                    setStroke(dp(1), 0x55FFFFFF)
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, dp(26)).apply { topMargin = dp(4) } }
            val pcHelp = TextView(ctx).apply {
                text = "PC KEY mengirim event keyboard melalui Shizuku InputManager. Sakelar ini hanya mengaktifkan runner PC CODE; bukan koneksi API resmi ke aplikasi keymapper pihak ketiga. Shizuku harus diberi izin dan game harus menerima input keyboard. Untuk tap/swipe/drag layar, pilih tab TOUCH dan aktifkan Accessibility Touch Engine."
                textSize = 6.6f; setTextColor(0xFF9B907E.toInt()); typeface = Fonts.tf(ctx, false)
                setPadding(dp(2), dp(3), dp(2), dp(2)); maxLines = 4
            }
            val pcStatus = chip(
                if (Engine.ready()) "SHIZUKU • SIAP" else "CEK SHIZUKU • OFF",
                if (Engine.ready()) 0xFF80551F.toInt() else 0xFF5A2730.toInt(), 6.8f
            ) { t ->
                val ready = KeyInjector.available()
                t.text = if (ready) "PC INPUT • SIAP ✓" else "PC INPUT • TIDAK TERSEDIA"
                t.background = GradientDrawable().apply {
                    cornerRadius = dp(7).toFloat()
                    setColor(if (ready) 0xFF80551F.toInt() else 0xFF5A2730.toInt())
                    setStroke(dp(1), 0x55FFFFFF)
                }
                toast(if (ready) "PC KEY siap • Shizuku InputManager terhubung" else "PC KEY tidak siap • jalankan Shizuku dan beri izin Kosmik TurboX")
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, dp(25)).apply { topMargin = dp(3) } }
            val actionSpinner = Spinner(ctx).apply {
                adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item,
                    listOf("KLIK KEY", "TAHAN KEY", "JEDA"))
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1.15f).apply { rightMargin = dp(3) }
            }
            val keyInput = EditText(ctx).apply {
                setSingleLine(true); textSize = 8f; setTextColor(Color.WHITE); setHintTextColor(0xFF91846E.toInt())
                hint = "KEY / CTRL+W"; setText("W"); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setPadding(dp(5), 0, dp(5), 0)
                background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setColor(0xFF21180B.toInt()); setStroke(dp(1), 0x668A642F) }
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply { rightMargin = dp(3) }
            }
            val durationInput = EditText(ctx).apply {
                setSingleLine(true); textSize = 8f; setTextColor(Color.WHITE); setHintTextColor(0xFF91846E.toInt())
                hint = "ms"; setText("120"); inputType = InputType.TYPE_CLASS_NUMBER
                gravity = Gravity.CENTER; setPadding(dp(2), 0, dp(2), 0)
                background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setColor(0xFF21180B.toInt()); setStroke(dp(1), 0x668A642F) }
                layoutParams = LinearLayout.LayoutParams(dp(43), dp(34)).apply { rightMargin = dp(3) }
            }
            val addPcStep = chip("＋", 0xFFB7792E.toInt(), 10f) {
                val action = when (actionSpinner.selectedItemPosition) {
                    1 -> "HOLD"; 2 -> "WAIT"; else -> "TAP"
                }
                val spec = keyInput.text?.toString()?.trim()?.uppercase() ?: ""
                val duration = (durationInput.text?.toString()?.toIntOrNull() ?: 120).coerceIn(40, 8000)
                if (action in setOf("TAP", "HOLD") && !PcMacroStore.validKeySpec(spec)) {
                    toast("KEY tidak dikenal • isi contoh W, SPACE, atau CTRL+W")
                } else {
                    val current = PcMacroStore.load(ctx, slot).toMutableList()
                    if (current.size >= MAX_STEPS) toast("Batas $MAX_STEPS langkah PC CODE")
                    else {
                        current.add(PcMacroStep(action, spec, duration))
                        PcMacroStore.save(ctx, slot, current)
                        renderPcSteps()
                    }
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(35), dp(34)) }
            val pcBuilderRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) }
                addView(actionSpinner); addView(keyInput); addView(durationInput); addView(addPcStep)
            }
            val pcSummary = TextView(ctx).apply {
                text = "PC CODE tersimpan per tombol M$slot • 120 langkah maksimal • urutan dijalankan dari atas."
                textSize = 6.5f; setTextColor(0xFF9B907E.toInt()); typeface = Fonts.tf(ctx, false)
                setPadding(dp(2), dp(3), dp(2), 0)
            }
            pcSection.addView(pcKeyModeButton)
            pcSection.addView(pcHelp)
            pcSection.addView(pcStatus)
            pcSection.addView(pcBuilderRow)
            pcSection.addView(pcCount)
            pcSection.addView(pcScroll)
            pcSection.addView(pcSummary)

            val tabRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }
                addView(weighted(chip("TOUCH", 0xFFB7792E.toInt(), 7.5f) {
                    touchScroll.visibility = View.VISIBLE; pcSection.visibility = View.GONE
                }, dp(25)))
                addView(weighted(chip("PC CODE", 0xFF302416.toInt(), 7.5f) {
                    touchScroll.visibility = View.GONE; pcSection.visibility = View.VISIBLE
                }, dp(25)))
            }
            addView(tabRow)
            addView(touchScroll)
            addView(pcSection)
            addView(footer)
        }

        val lp = WindowManager.LayoutParams(
            cardW, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((b.width() - cardW) / 2).coerceAtLeast(0)
            y = dp(10)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        try {
            wm.addView(card, lp)
            editorView = card
            renderSteps()
            renderPcSteps()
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
        countLabel?.text = "${Macro.steps.size + PcMacroStore.count(ctx, editorSlot.coerceAtLeast(1))}/$MAX_STEPS"
        if (Macro.steps.isEmpty()) {
            list.addView(TextView(ctx).apply {
                text = "Belum ada langkah.\nTekan blok di atas lalu ketuk titik di game."
                textSize = 9f; setTextColor(0xFF9B907E.toInt()); gravity = Gravity.CENTER
                typeface = Fonts.tf(ctx, false)
                setPadding(dp(8), dp(14), dp(8), dp(14))
            })
            return
        }
        Macro.steps.toList().forEachIndexed { i, s -> list.addView(stepRow(i, s)) }
    }


    private fun renderPcSteps() {
        val list = pcStepList ?: return
        val slot = editorSlot.takeIf { it in 1..Macro.MAX_SLOT } ?: return
        val steps = PcMacroStore.load(ctx, slot)
        list.removeAllViews()
        pcCountLabel?.text = "${steps.size}/$MAX_STEPS PC STEPS"
        if (steps.isEmpty()) {
            list.addView(TextView(ctx).apply {
                text = "// BELUM ADA KODE\n// Tambah KEY / WAIT di atas."
                textSize = 8f; setTextColor(0xFF9B907E.toInt()); typeface = android.graphics.Typeface.MONOSPACE
                setPadding(dp(7), dp(9), dp(7), dp(9))
            })
            return
        }
        steps.forEachIndexed { index, step ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(3), dp(2), dp(3), dp(2))
                layoutParams = LinearLayout.LayoutParams(-1, dp(27)).apply { bottomMargin = dp(2) }
                background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(0x332E7D67) }
                addView(TextView(ctx).apply {
                    text = "%02d".format(index + 1); textSize = 7f; setTextColor(0xFFC9B995.toInt())
                    typeface = android.graphics.Typeface.MONOSPACE
                    layoutParams = LinearLayout.LayoutParams(dp(24), -2)
                })
                addView(TextView(ctx).apply {
                    text = PcMacroStore.codeLine(step); textSize = 7f; setTextColor(0xFFF0E6D1.toInt())
                    typeface = android.graphics.Typeface.MONOSPACE; maxLines = 1
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                addView(chip("×", 0x665A2730, 9f) {
                    val next = PcMacroStore.load(ctx, slot).toMutableList()
                    if (index in next.indices) next.removeAt(index)
                    PcMacroStore.save(ctx, slot, next)
                    renderPcSteps()
                }.apply { layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)) })
            }
            list.addView(row)
        }
    }

    private fun small(label: String, visible: Boolean = true, onClick: () -> Unit): View {
        val t = chip(label, 0x55343A45, 10f) { onClick() }
        t.layoutParams = LinearLayout.LayoutParams(dp(23), dp(22)).apply { leftMargin = dp(2) }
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
            layoutParams = LinearLayout.LayoutParams(-1, dp(29)).apply { bottomMargin = dp(2) }
            background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0x33FFFFFF) }
            addView(TextView(ctx).apply {
                text = "${i + 1}"; textSize = 8f; setTextColor(0xFF9B907E.toInt()); gravity = Gravity.CENTER
                typeface = Fonts.tf(ctx, true)
                layoutParams = LinearLayout.LayoutParams(dp(18), -2)
            })
            addView(TextView(ctx).apply {
                text = shortName(s.t); textSize = 7.6f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                typeface = Fonts.tf(ctx, true); maxLines = 1
                background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(def.color) }
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(20))
            })
            addView(TextView(ctx).apply {
                text = MacroBlocks.detail(s) + if (s.t == "TUNGGU") "" else "  ✎"
                textSize = 7.6f; setTextColor(0xFFFFD98B.toInt())
                typeface = Fonts.tf(ctx, false); maxLines = 2
                setPadding(dp(5), 0, dp(2), 0)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener {
                    if (i !in Macro.steps.indices || s.t == "TUNGGU") return@setOnClickListener
                    if (s.t == "GESER" || s.t == "DRAG") {
                        pick(true) { x, y, x2, y2 ->
                            Macro.steps[i] = Step(s.t, x, y, x2, y2, s.p)
                            Macro.save(ctx); renderSteps(); refresh()
                        }
                    } else {
                        pick(false) { x, y, _, _ ->
                            Macro.steps[i] = Step(s.t, x, y, 0, 0, s.p)
                            Macro.save(ctx); renderSteps(); refresh()
                        }
                    }
                }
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
            "FLICKER" -> Triple(1, 1, 250)
            "TAHAN" -> Triple(100, 100, 8000)
            "GESER", "DRAG" -> Triple(50, 80, 8000)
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
            "GESER", "DRAG" -> pick(true) { x, y, x2, y2 ->
                Macro.steps.add(Step(type, x, y, x2, y2, def.defaultValue))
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
                cornerRadius = dp(12).toFloat(); setColor(0xEE15191F.toInt()); setStroke(dp(1), 0xFFE6B45B.toInt())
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
