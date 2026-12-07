package com.imzyy.kosmikturbox

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View

/** Bingkai neon miring ala panel ROG, warna perak Kosmik TurboX. Garis kiri/kanan mengapit kolom tengah. */
class RogFrameView(context: Context, private val leftFrac: Float, private val rightFrac: Float) : View(context) {
    private val d = resources.displayMetrics.density
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 9f * d; color = 0x44FF243D
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val led = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4.5f * d; color = 0xFFFF354D.toInt()
        strokeJoin = Paint.Join.ROUND; pathEffect = DashPathEffect(floatArrayOf(9f * d, 3f * d), 0f)
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x99FF9AA5.toInt()
    }

    private fun chevron(x: Float, dir: Float, h: Float): Path = Path().apply {
        moveTo(x - dir * 10f * d, 0f)
        lineTo(x + dir * 5f * d, h * 0.14f)
        lineTo(x + dir * 5f * d, h * 0.86f)
        lineTo(x - dir * 10f * d, h)
    }

    private val vignette = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        // Vignette tipis di sisi luar chevron: rail lebih terbaca, tengah (area game) tetap bening.
        val lx = w * leftFrac
        val rx = w * rightFrac
        vignette.shader = LinearGradient(lx, 0f, lx + 46f * d, 0f, 0x55FF1A33, 0x00FF1A33, Shader.TileMode.CLAMP)
        canvas.drawRect(lx, 0f, lx + 46f * d, h, vignette)
        vignette.shader = LinearGradient(rx, 0f, rx - 46f * d, 0f, 0x55FF1A33, 0x00FF1A33, Shader.TileMode.CLAMP)
        canvas.drawRect(rx - 46f * d, 0f, rx, h, vignette)
        val l = chevron(lx, 1f, h)
        val r = chevron(rx, -1f, h)
        listOf(l, r).forEach { canvas.drawPath(it, glow); canvas.drawPath(it, led) }
        canvas.save(); canvas.translate(7f * d, 0f); canvas.drawPath(l, edge); canvas.restore()
        canvas.save(); canvas.translate(-7f * d, 0f); canvas.drawPath(r, edge); canvas.restore()
        // Garis aksen atas & bawah di tengah, seperti bar panel ROG.
        bar.shader = LinearGradient(lx, 0f, rx, 0f,
            intArrayOf(0x00FF354D, 0xCCFF354D.toInt(), 0x00FF354D), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(lx + 16f * d, 2f * d, rx - 16f * d, 4f * d, bar)
        canvas.drawRect(lx + 16f * d, h - 4f * d, rx - 16f * d, h - 2f * d, bar)
    }
}
