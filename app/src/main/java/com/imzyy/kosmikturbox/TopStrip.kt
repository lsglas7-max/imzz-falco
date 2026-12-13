package com.imzyy.kosmikturbox

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Bar status tipis di tengah-atas saat landscape (di antara dua rail), mirip bar "Pengaturan Cepat" panel ROG:
 * nama game, jam, baterai, suhu, tombol BERDIRI (panel tetap tampil walau game disentuh) dan tombol tutup.
 * Jendelanya hanya selebar isi sehingga area game di bawahnya tetap menerima sentuhan.
 */
class TopStrip(
    private val ctx: Context,
    private val wm: WindowManager,
    private val laneLeft: Int,
    private val laneWidth: Int,
    private val topY: Int,
    private val gameLabel: () -> String,
    private val onClose: () -> Unit
) {
    companion object {
        const val PIN_KEY = "wide_pin"
        /** Default AKTIF: panel landscape "berdiri" terus seperti HUD, ditutup lewat tombol ✕. */
        fun pinned(c: Context): Boolean = Engine.prefs(c).getBoolean(PIN_KEY, true)
    }

    private val h = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var gameText: TextView? = null
    private var infoText: TextView? = null
    private var pinText: TextView? = null
    private var running = false

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).roundToInt()

    private fun label(sizeSp: Float, color: Int, bold: Boolean = true) = TextView(ctx).apply {
        textSize = sizeSp; setTextColor(color); maxLines = 1
        typeface = Fonts.tf(ctx, bold)
        gravity = Gravity.CENTER_VERTICAL
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            update()
            h.postDelayed(this, 1000)
        }
    }

    private fun styleChip(t: TextView, active: Boolean) {
        t.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (active) intArrayOf(0xFFFF344B.toInt(), 0xFF8D1020.toInt()) else intArrayOf(0x33383D46, 0x22191D24)
        ).apply { cornerRadius = dp(8).toFloat(); setStroke(dp(1), if (active) 0xFFFF7180.toInt() else 0x55FFFFFF) }
    }

    private fun build(): LinearLayout {
        val wide = laneWidth >= dp(250)
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(3), dp(5), dp(3))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xEE0B0C10.toInt(), 0xEE1A0A0E.toInt(), 0xEE0B0C10.toInt())
            ).apply { cornerRadius = dp(12).toFloat(); setStroke(dp(1), 0xCCFF344B.toInt()) }
            elevation = dp(10).toFloat()
        }
        if (wide) {
            val g = label(8.2f, 0xFFFFB02E.toInt())
            g.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            g.ellipsize = android.text.TextUtils.TruncateAt.END
            gameText = g
            bar.addView(g)
        } else {
            gameText = null
            bar.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        }
        val info = label(8.2f, Color.WHITE)
        info.setPadding(dp(6), 0, dp(6), 0)
        infoText = info
        bar.addView(info)

        val pin = label(7.6f, Color.WHITE)
        pin.gravity = Gravity.CENTER
        pin.setPadding(dp(7), 0, dp(7), 0)
        pin.layoutParams = LinearLayout.LayoutParams(-2, dp(24)).apply { leftMargin = dp(2) }
        pin.setOnClickListener {
            val now = !pinned(ctx)
            Engine.prefs(ctx).edit().putBoolean(PIN_KEY, now).apply()
            updatePin()
            Engine.say(if (now) "Panel BERDIRI • tetap tampil saat kamu main, tutup lewat ✕" else "Panel biasa • ketuk area game untuk menutup")
        }
        pinText = pin
        bar.addView(pin)

        val close = label(11f, Color.WHITE)
        close.text = "✕"
        close.gravity = Gravity.CENTER
        close.layoutParams = LinearLayout.LayoutParams(dp(28), dp(24)).apply { leftMargin = dp(3) }
        styleChip(close, false)
        close.contentDescription = "Tutup panel"
        close.setOnClickListener { onClose() }
        bar.addView(close)
        updatePin()
        return bar
    }

    private fun updatePin() {
        val on = pinned(ctx)
        pinText?.let { it.text = if (on) "● BERDIRI" else "○ BERDIRI"; styleChip(it, on) }
    }

    private fun update() {
        try {
            val b: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) (level * 100f / scale).roundToInt() else -1
            val temp = ((b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f).roundToInt()
            val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val batt = if (pct >= 0) "${if (charging) "⚡" else ""}$pct%" else "--"
            infoText?.text = "$time  $batt  ${temp}°C"
            gameText?.text = gameLabel().ifBlank { "KOSMIK TURBOX" }.uppercase(Locale.getDefault())
        } catch (_: Throwable) {}
    }

    fun show() {
        if (root != null) { root?.visibility = View.VISIBLE; running = true; h.removeCallbacks(tick); h.post(tick); return }
        val v = build()
        val w = minOf(laneWidth, dp(330)).coerceAtLeast(dp(150))
        val lp = WindowManager.LayoutParams(
            w, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = laneLeft + ((laneWidth - w) / 2).coerceAtLeast(0)
            y = topY
        }
        try {
            wm.addView(v, lp)
            root = v
            running = true
            update()
            h.removeCallbacks(tick); h.postDelayed(tick, 1000)
        } catch (_: Throwable) { root = null }
    }

    fun hide() {
        running = false
        h.removeCallbacks(tick)
        root?.visibility = View.GONE
    }

    fun destroy() {
        running = false
        h.removeCallbacksAndMessages(null)
        root?.let { try { wm.removeView(it) } catch (_: Throwable) {} }
        root = null
    }
}
