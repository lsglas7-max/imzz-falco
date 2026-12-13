package com.imzyy.kosmikturbox

import android.content.Context
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ikon buatan sendiri (Kosmik TurboX): bingkai oktagon berfacet + glyph garis metalik.
 * Digambar murni dengan Path, jadi nggak ada aset pasaran / icon pack.
 */
object Ikon {
    private class G(val line: Path, val fill: Path)
    private val cache = HashMap<String, G>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private fun g(k: String): G = cache.getOrPut(k) { build(k) }

    private fun poly(path: Path, close: Boolean, vararg v: Float) {
        path.moveTo(v[0], v[1]); var i = 2
        while (i + 1 < v.size) { path.lineTo(v[i], v[i + 1]); i += 2 }
        if (close) path.close()
    }
    private fun seg(path: Path, x0: Float, y0: Float, x1: Float, y1: Float) { path.moveTo(x0, y0); path.lineTo(x1, y1) }
    private fun ang(path: Path, cx: Float, cy: Float, a: Double, r0: Float, r1: Float) =
        seg(path, (cx + r0 * Math.cos(a)).toFloat(), (cy + r0 * Math.sin(a)).toFloat(),
            (cx + r1 * Math.cos(a)).toFloat(), (cy + r1 * Math.sin(a)).toFloat())

    private fun build(k: String): G {
        val l = Path(); val f = Path()
        when (k) {
            "ram", "ramx" -> {
                l.addRoundRect(RectF(5f, 7f, 19f, 17f), 2f, 2f, Path.Direction.CW)
                for (x in listOf(8f, 12f, 16f)) { seg(l, x, 4f, x, 7f); seg(l, x, 17f, x, 20f) }
                if (k == "ram") poly(f, true, 13.2f, 8.8f, 10f, 12.8f, 12.6f, 12.8f, 10.8f, 15.6f, 14.2f, 11.4f, 11.6f, 11.4f)
                else {
                    f.addRect(8f, 12.5f, 10f, 15f, Path.Direction.CW)
                    f.addRect(11f, 10.7f, 13f, 15f, Path.Direction.CW)
                    f.addRect(14f, 8.9f, 16f, 15f, Path.Direction.CW)
                }
            }
            "cache" -> {
                poly(l, true, 10.5f, 6.5f, 11.9f, 12.1f, 17.5f, 13.5f, 11.9f, 14.9f, 10.5f, 20.5f, 9.1f, 14.9f, 3.5f, 13.5f, 9.1f, 12.1f)
                poly(f, true, 19f, 3f, 19.7f, 5.3f, 22f, 6f, 19.7f, 6.7f, 19f, 9f, 18.3f, 6.7f, 16f, 6f, 18.3f, 5.3f)
            }
            "net" -> {
                for (r in listOf(4.5f, 8.5f, 12.5f)) l.arcTo(RectF(12f - r, 19f - r, 12f + r, 19f + r), 225f, 90f, true)
                f.addCircle(12f, 19f, 1.7f, Path.Direction.CW)
            }
            "cool" -> {
                for (i in 0..5) {
                    val a = Math.toRadians(i * 60.0)
                    ang(l, 12f, 12f, a, 0f, 9f)
                    val ex = (12 + 9 * Math.cos(a)).toFloat(); val ey = (12 + 9 * Math.sin(a)).toFloat()
                    for (s in listOf(-0.65, 0.65)) {
                        val b = a + Math.PI + s
                        seg(l, ex, ey, (ex + 2.8 * Math.cos(b)).toFloat(), (ey + 2.8 * Math.sin(b)).toFloat())
                    }
                }
                f.addCircle(12f, 12f, 1.6f, Path.Direction.CW)
            }
            "dnd" -> {
                val o = Path().apply { addCircle(12f, 12f, 8f, Path.Direction.CW) }
                val c = Path().apply { addCircle(16f, 9f, 6.5f, Path.Direction.CW) }
                l.op(o, c, Path.Op.DIFFERENCE)
                f.addCircle(18f, 17f, 1.2f, Path.Direction.CW)
            }
            "rot" -> {
                l.arcTo(RectF(5f, 5f, 19f, 19f), -50f, 280f, true)
                poly(f, true, 9.95f, 4.6f, 8.98f, 8.4f, 6.02f, 4.88f)
                f.addCircle(12f, 12f, 1.5f, Path.Direction.CW)
            }
            "hdr" -> {
                l.addCircle(12f, 12f, 3.6f, Path.Direction.CW)
                for (i in 0..7) ang(l, 12f, 12f, Math.toRadians(i * 45.0), 6.4f, 8.8f)
                f.addCircle(12f, 12f, 1.5f, Path.Direction.CW)
            }
            "pix" -> {
                f.addRoundRect(RectF(4f, 4f, 10f, 10f), 1f, 1f, Path.Direction.CW)
                f.addRoundRect(RectF(14f, 14f, 20f, 20f), 1f, 1f, Path.Direction.CW)
                l.addRoundRect(RectF(14f, 4f, 20f, 10f), 1f, 1f, Path.Direction.CW)
                l.addRoundRect(RectF(4f, 14f, 10f, 20f), 1f, 1f, Path.Direction.CW)
            }
            "hp" -> {
                l.addRoundRect(RectF(7f, 3f, 17f, 21f), 2.4f, 2.4f, Path.Direction.CW)
                seg(l, 10.5f, 18.2f, 13.5f, 18.2f)
                poly(l, false, 9.6f, 13.4f, 12f, 10.4f, 14.4f, 13.4f)
                f.addCircle(12f, 6.2f, 0.9f, Path.Direction.CW)
            }
            "mk" -> {
                poly(l, true, 6f, 3.5f, 6f, 17.5f, 9.6f, 14.2f, 12.2f, 20f, 14.4f, 19f, 11.9f, 13.4f, 16.8f, 13.4f)
                l.arcTo(RectF(10f, 5f, 18f, 13f), 300f, 60f, true)
                l.arcTo(RectF(7f, 2f, 21f, 16f), 300f, 60f, true)
            }
            "shot" -> {
                poly(l, false, 4f, 9f, 4f, 4f, 9f, 4f); poly(l, false, 15f, 4f, 20f, 4f, 20f, 9f)
                poly(l, false, 20f, 15f, 20f, 20f, 15f, 20f); poly(l, false, 9f, 20f, 4f, 20f, 4f, 15f)
                f.addCircle(12f, 12f, 2.4f, Path.Direction.CW)
            }
            "app" -> {
                poly(l, false, 10f, 5f, 5f, 5f, 5f, 19f, 19f, 19f, 19f, 14f)
                seg(l, 11f, 13f, 19f, 5f); poly(l, false, 14f, 5f, 19f, 5f, 19f, 10f)
            }
            "file" -> {
                poly(l, true, 6f, 3f, 14f, 3f, 19f, 8f, 19f, 21f, 6f, 21f)
                seg(l, 14f, 3f, 14f, 8f); seg(l, 14f, 8f, 19f, 8f)
                seg(l, 9f, 12f, 16f, 12f); seg(l, 9f, 15f, 16f, 15f); seg(l, 9f, 18f, 14f, 18f)
            }
            "float" -> {
                l.addRoundRect(RectF(3f, 5f, 21f, 19f), 2.5f, 2.5f, Path.Direction.CW)
                seg(l, 7f, 10f, 13f, 10f); seg(l, 7f, 14f, 11f, 14f)
                f.addRoundRect(RectF(16.4f, 9f, 18.4f, 15f), 1f, 1f, Path.Direction.CW)
            }
            "all" -> {
                poly(l, true, 13.6f, 2.5f, 5.5f, 13.2f, 11f, 13.2f, 9.6f, 21.5f, 18.5f, 10.2f, 12.8f, 10.2f)
                poly(f, true, 13.6f, 2.5f, 5.5f, 13.2f, 11f, 13.2f, 9.6f, 21.5f, 18.5f, 10.2f, 12.8f, 10.2f)
            }
            else -> f.addCircle(12f, 12f, 5f, Path.Direction.CW)
        }
        return G(l, f)
    }

    fun draw(cv: Canvas, k: String, s: Float, active: Boolean, busy: Boolean, t: Long) {
        if (s <= 0f) return
        val gl = g(k)
        val i = s * 0.04f; val ch = s * 0.22f
        val fr = Path()
        poly(fr, true, i + ch, i, s - i - ch, i, s - i, i + ch, s - i, s - i - ch,
            s - i - ch, s - i, i + ch, s - i, i, s - i - ch, i, i + ch)
        val soft = CornerPathEffect(s * 0.07f)

        // badan bingkai
        p.style = Paint.Style.FILL; p.pathEffect = soft
        p.shader = if (active) LinearGradient(0f, 0f, 0f, s, 0xFFFFFFFF.toInt(), 0xFFB4B8BF.toInt(), Shader.TileMode.CLAMP)
        else LinearGradient(0f, 0f, 0f, s, 0xFF2D2F35.toInt(), 0xFF0F1012.toInt(), Shader.TileMode.CLAMP)
        cv.drawPath(fr, p)

        // kilau kaca di separuh atas
        cv.save(); cv.clipPath(fr)
        p.pathEffect = null
        p.shader = LinearGradient(0f, 0f, 0f, s * 0.55f, if (active) 0x66FFFFFF else 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, s, s * 0.55f, p)
        cv.restore()

        // rim luar + cincin dalam tipis
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.035f; p.pathEffect = soft
        p.shader = LinearGradient(0f, 0f, s, s,
            intArrayOf(0xFFFFFFFF.toInt(), 0x22FFFFFF, 0x99FFFFFF.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        cv.drawPath(fr, p)
        cv.save(); cv.scale(0.84f, 0.84f, s / 2f, s / 2f)
        p.shader = null; p.color = if (active) 0x33000000 else 0x1FFFFFFF
        p.strokeWidth = s * 0.02f
        cv.drawPath(fr, p)
        cv.restore()

        // glyph
        val gs = s * 0.56f / 24f
        cv.save(); cv.translate(s * 0.22f, s * 0.22f); cv.scale(gs, gs)
        p.pathEffect = null
        p.shader = if (active) LinearGradient(0f, 0f, 0f, 24f, 0xFF16171A.toInt(), 0xFF0B0B0D.toInt(), Shader.TileMode.CLAMP)
        else LinearGradient(0f, 0f, 0f, 24f, 0xFFFFFFFF.toInt(), 0xFFA6AAB2.toInt(), Shader.TileMode.CLAMP)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.7f
        p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        cv.drawPath(gl.line, p)
        p.style = Paint.Style.FILL
        cv.drawPath(gl.fill, p)
        cv.restore()

        // cincin putar saat tugas jalan
        if (busy) {
            val a = (t % 900L) / 900f * 360f
            rect.set(s * 0.1f, s * 0.1f, s * 0.9f, s * 0.9f)
            p.shader = null; p.color = if (active) 0xFF0B0B0D.toInt() else 0xFFFFFFFF.toInt()
            p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.055f; p.strokeCap = Paint.Cap.ROUND
            cv.drawArc(rect, a, 80f, false, p)
        }
        p.shader = null; p.pathEffect = null
    }
}

/** Versi View buat floating panel (overlay). */
class IkonView(c: Context, val kode: String) : View(c) {
    var active = false
        set(v) { field = v; invalidate() }
    var busy = false
        set(v) { field = v; invalidate() }

    override fun onDraw(canvas: Canvas) {
        Ikon.draw(canvas, kode, minOf(width, height).toFloat(), active, busy, SystemClock.uptimeMillis())
        if (busy) postInvalidateOnAnimation()
    }
}

/** Versi Compose buat app. */
@Composable fun IkonC(kode: String, ukuran: Dp, active: Boolean = false, busy: Boolean = false) {
    var t by remember { mutableStateOf(0L) }
    if (busy) LaunchedEffect(Unit) { while (true) { withFrameMillis { t = it } } }
    androidx.compose.foundation.Canvas(Modifier.size(ukuran)) {
        val tick = t
        drawIntoCanvas { Ikon.draw(it.nativeCanvas, kode, this.size.minDimension, active, busy, tick) }
    }
}

@Composable fun OptBtn(o: Opt, active: Boolean = false, f: () -> Unit) {
    val run = Engine.busy.value == o.id
    val ip = remember { MutableInteractionSource() }
    val pr by ip.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pr) 0.9f else 1f, spring(dampingRatio = 0.6f), label = "o")
    Column(Modifier.padding(end = 4.dp, bottom = 8.dp).width(76.dp).graphicsLayer { scaleX = sc; scaleY = sc }
        .clickable(interactionSource = ip, indication = null) { f() },
        horizontalAlignment = Alignment.CenterHorizontally) {
        IkonC(o.ik, 56.dp, active, run)
        Spacer(Modifier.height(4.dp))
        Text(o.nama, color = TX, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(o.ket, color = DIM, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable fun OptAllBar(f: () -> Unit) {
    val run = Engine.allRun.value
    val ip = remember { MutableInteractionSource() }
    val pr by ip.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pr) 0.97f else 1f, spring(dampingRatio = 0.6f), label = "oa")
    Row(Modifier.fillMaxWidth().graphicsLayer { scaleX = sc; scaleY = sc }.glass(18)
        .clickable(interactionSource = ip, indication = null) { f() }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IkonC("all", 52.dp, false, run)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(if (run) "BERJALAN..." else "OPTIMIZE SEMUA", color = TX, fontWeight = FontWeight.Black, fontSize = 16.sp)
            Text("RAM • Cache • Jaringan • DND • Opsi HP • Mode", color = DIM, fontSize = 10.sp)
        }
    }
}
