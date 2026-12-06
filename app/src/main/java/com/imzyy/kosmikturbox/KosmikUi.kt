package com.imzyy.kosmikturbox

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.View
import kotlin.math.min

/** Cincin gauge ala dashboard game, warna perak Kosmik TurboX. progress 0..1. */
class GaugeRingView(context: Context) : View(context) {
    var progress: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0x26FFFFFF }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val box = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val s = min(w, h) * 0.10f
        track.strokeWidth = s; arc.strokeWidth = s
        val pad = s
        box.set(pad, pad, w - pad, h - pad)
        arc.shader = SweepGradient(w / 2f, h / 2f, intArrayOf(0xFF7C8088.toInt(), 0xFFE6E8EC.toInt(), 0xFFFFFFFF.toInt()), floatArrayOf(0f, 0.6f, 1f))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.rotate(90f, width / 2f, height / 2f) // mulai dari bawah-kiri, buka di bawah
        canvas.drawArc(box, 45f, 270f, false, track)
        if (progress > 0.005f) canvas.drawArc(box, 45f, 270f * progress, false, arc)
        canvas.restore()
    }
}
