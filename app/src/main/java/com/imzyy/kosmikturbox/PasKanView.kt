package com.imzyy.kosmikturbox

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

/**
 * Satu tombol PC yang bisa diseret ke atas tombol / analog game.
 * x,y = titik pusat dalam koordinat LAYAR (sama dengan koordinat gesture Touch Engine).
 */
class PasKanItem(
    val id: String,
    val label: String,
    val hint: String,
    val mode: String,
    val joy: Boolean,
    val spec: String,
    var x: Float,
    var y: Float,
    var placed: Boolean = false
)

/** Kanvas PAS-KAN: gambar semua tombol, seret untuk memindah, lingkaran jarak untuk WASD. */
class PasKanView(context: Context, private val items: List<PasKanItem>, private val screenW: Float, private val screenH: Float) : View(context) {
    var ringPx = 88f
        set(value) { field = value; invalidate() }
    var onChange: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private var drag: PasKanItem? = null
    private var offX = 0f
    private var offY = 0f
    private val loc = IntArray(2)
    private val rect = RectF()

    private val fillOff = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEE2A2F36.toInt(); style = Paint.Style.FILL }
    private val fillOn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2F5F6F8.toInt(); style = Paint.Style.FILL }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f * d }
    private val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22FFFFFF; style = Paint.Style.FILL }
    private val textOff = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 12f * d; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val textOn = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0B0B0D.toInt(); textSize = 12f * d; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 8.5f * d; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
        setShadowLayer(3f * d, 0f, 0f, Color.BLACK)
    }
    private val dirPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 11f * d; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
        setShadowLayer(3f * d, 0f, 0f, Color.BLACK)
    }

    private fun halfW(item: PasKanItem): Float {
        val w = (if (item.placed) textOn else textOff).measureText(item.label)
        return maxOf(26f * d, w / 2f + 10f * d)
    }

    private val halfH get() = 19f * d

    private fun hit(item: PasKanItem, rx: Float, ry: Float): Boolean {
        val pad = 8f * d
        return rx >= item.x - halfW(item) - pad && rx <= item.x + halfW(item) + pad &&
            ry >= item.y - halfH - pad && ry <= item.y + halfH + pad
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        getLocationOnScreen(loc)
        val ox = loc[0].toFloat()
        val oy = loc[1].toFloat()
        // Lingkaran jarak joystick dulu (di bawah tombol) supaya bisa dicocokkan dengan analog game.
        items.filter { it.joy && it.placed }.forEach { item ->
            val cx = item.x - ox
            val cy = item.y - oy
            canvas.drawCircle(cx, cy, ringPx, ringFill)
            canvas.drawCircle(cx, cy, ringPx, ring)
            val gap = 12f * d
            canvas.drawText("W", cx, cy - ringPx - gap + 8f * d, dirPaint)
            canvas.drawText("S", cx, cy + ringPx + gap + 4f * d, dirPaint)
            canvas.drawText("A", cx - ringPx - gap, cy + 4f * d, dirPaint)
            canvas.drawText("D", cx + ringPx + gap, cy + 4f * d, dirPaint)
        }
        // Yang sedang diseret digambar paling atas.
        val order = items.filter { it !== drag } + listOfNotNull(drag)
        order.forEach { item ->
            val cx = item.x - ox
            val cy = item.y - oy
            val hw = halfW(item)
            rect.set(cx - hw, cy - halfH, cx + hw, cy + halfH)
            canvas.drawRoundRect(rect, 10f * d, 10f * d, if (item.placed) fillOn else fillOff)
            canvas.drawRoundRect(rect, 10f * d, 10f * d, edge)
            val tp = if (item.placed) textOn else textOff
            canvas.drawText(item.label, cx, cy + 4.5f * d, tp)
            if (item.hint.isNotBlank()) canvas.drawText(item.hint, cx, cy + halfH + 11f * d, hintPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val rx = event.rawX
                val ry = event.rawY
                val found = items.lastOrNull { hit(it, rx, ry) } ?: return true
                drag = found
                offX = found.x - rx
                offY = found.y - ry
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val item = drag ?: return true
                item.x = (event.rawX + offX).coerceIn(0f, (screenW - 1f).coerceAtLeast(0f))
                item.y = (event.rawY + offY).coerceIn(0f, (screenH - 1f).coerceAtLeast(0f))
                item.placed = true
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (drag != null) { drag = null; invalidate(); onChange?.invoke() }
            }
        }
        return true
    }
}
