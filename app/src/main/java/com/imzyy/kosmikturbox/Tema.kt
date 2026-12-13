package com.imzyy.kosmikturbox

import android.content.Context
import android.graphics.Typeface
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import kotlin.math.abs

// Palet Kosmik Luxury: obsidian, champagne gold, amber dan warm ivory.
val GOLD = Color(0xFFE6B45B)
val GOLD_LIGHT = Color(0xFFFFD98B)
val GOLD_DARK = Color(0xFF83551F)
val DIM = Color(0xFF9B907E)
val STEEL = Color(0xFFD8C6A3)

object Fonts {
    val names = listOf("Poppins", "Rajdhani", "Bungee", "Minecraft")
    private val res = listOf(
        R.font.poppins_medium to R.font.poppins_bold, R.font.rajdhani_medium to R.font.rajdhani_bold,
        R.font.bungee to R.font.bungee, R.font.monocraft_italic to R.font.monocraft_italic)
    fun idx(c: Context) = Engine.prefs(c).getInt("font", 0).coerceIn(0, 3)
    fun tf(c: Context, bold: Boolean): Typeface = try {
        val p = res[idx(c)]; ResourcesCompat.getFont(c, if (bold) p.second else p.first)!!
    } catch (e: Throwable) { Typeface.DEFAULT }
    fun family(i: Int) = when (i) {
        0 -> FontFamily(Font(R.font.poppins_medium, FontWeight.Medium), Font(R.font.poppins_bold, FontWeight.Black))
        1 -> FontFamily(Font(R.font.rajdhani_medium, FontWeight.Medium), Font(R.font.rajdhani_bold, FontWeight.Bold))
        2 -> FontFamily(Font(R.font.bungee, FontWeight.Normal))
        else -> FontFamily(Font(R.font.monocraft_italic, FontWeight.Normal))
    }
    fun style(i: Int) = TextStyle(fontFamily = family(i), fontWeight = FontWeight.Medium)
}

fun Modifier.glass(r: Int = 22, base: Color = Color(0xCC100E0A)): Modifier {
    val s = RoundedCornerShape(r.dp)
    return this.clip(s).background(base)
        .background(Brush.verticalGradient(listOf(Color(0x24FFE7B5), Color(0x06FFFFFF), Color(0x18C18B3D))))
        .border(1.dp, Brush.linearGradient(listOf(Color(0x99F0C66F), Color(0x12FFFFFF), Color(0x668D622D))), s)
}

@Composable fun Aurora() {
    val t by rememberInfiniteTransition(label = "a").animateFloat(
        0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse), label = "t")
    Canvas(Modifier.fillMaxSize()) {
        drawRect(BG)
        fun orb(c: Color, cx: Float, cy: Float, r: Float) =
            drawRect(Brush.radialGradient(listOf(c, Color.Transparent), Offset(cx, cy), r))
        orb(Color(0x35D99B42), size.width * (0.1f + 0.6f * t), size.height * 0.08f, size.width * 0.95f)
        orb(Color(0x1F9B6B2C), size.width * (0.95f - 0.5f * t), size.height * 0.55f, size.width * 0.85f)
        orb(Color(0x18FFE0A2), size.width * 0.2f, size.height * (0.98f - 0.3f * t), size.width * 0.8f)
    }
}

@Composable fun Kartu(judul: String, mod: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(mod.fillMaxWidth().padding(5.dp).glass(22).padding(16.dp)) {
        Text(judul, color = SILVER, fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 0.5.sp)
        Spacer(Modifier.height(10.dp)); content()
    }
}

@Composable fun Tombol(t: String, on: Boolean = false, st: TextStyle = TextStyle.Default, f: () -> Unit) {
    val a by animateFloatAsState(if (on) 1f else 0f, tween(220), label = "b")
    val ip = remember { MutableInteractionSource() }
    val pr by ip.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pr) 0.93f else 1f, spring(dampingRatio = 0.6f), label = "s")
    val s = RoundedCornerShape(14.dp)
    Box(Modifier.padding(end = 6.dp, bottom = 6.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(s)
        .background(Color(0x1AF0C36B))
        .background(Brush.verticalGradient(listOf(GOLD_LIGHT.copy(alpha = a), GOLD.copy(alpha = a))))
        .border(1.dp, GOLD_LIGHT.copy(alpha = 0.18f + 0.5f * a), s)
        .clickable(interactionSource = ip, indication = null) { f() }
        .padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(t, color = lerp(TX, INK, a), fontSize = 13.sp, fontWeight = FontWeight.Bold, style = LocalTextStyle.current.merge(st))
    }
}

@Composable fun Tile(big: String, sub: String, mod: Modifier = Modifier, ic: String? = null, f: () -> Unit) {
    val ip = remember { MutableInteractionSource() }
    val pr by ip.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pr) 0.94f else 1f, spring(dampingRatio = 0.6f), label = "t")
    Box(mod.padding(5.dp).graphicsLayer { scaleX = sc; scaleY = sc }.glass(22)
        .clickable(interactionSource = ip, indication = null) { f() }
        .heightIn(min = if (ic != null) 124.dp else 96.dp).padding(14.dp)) {
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(big, color = TX, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Text(sub, color = DIM, fontSize = 11.sp)
        }
        if (ic != null) Box(Modifier.align(Alignment.TopStart)) { IkonC(ic, 40.dp) }
        Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(GOLD, CircleShape))
    }
}

// ---------- NAVBAR LIQUID GLASS ----------

internal val TABS = listOf("Beranda", "Game", "Grafik", "Makro", "Bantu", "Menyala", "Tools", "Musicx")

@Composable internal fun TabIcon(i: Int, col: Color, mod: Modifier = Modifier) {
    Canvas(mod) {
        val w = size.width; val h = size.height
        val st = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (i) {
            0 -> {
                val p = Path().apply {
                    moveTo(w * 0.12f, h * 0.5f); lineTo(w * 0.5f, h * 0.15f); lineTo(w * 0.88f, h * 0.5f)
                    moveTo(w * 0.24f, h * 0.44f); lineTo(w * 0.24f, h * 0.85f)
                    lineTo(w * 0.76f, h * 0.85f); lineTo(w * 0.76f, h * 0.44f)
                }
                drawPath(p, col, style = st)
            }
            1 -> {
                drawRoundRect(col, Offset(w * 0.08f, h * 0.28f), Size(w * 0.84f, h * 0.48f), CornerRadius(w * 0.24f), style = st)
                drawLine(col, Offset(w * 0.28f, h * 0.52f), Offset(w * 0.44f, h * 0.52f), st.width, StrokeCap.Round)
                drawLine(col, Offset(w * 0.36f, h * 0.44f), Offset(w * 0.36f, h * 0.6f), st.width, StrokeCap.Round)
                drawCircle(col, w * 0.05f, Offset(w * 0.66f, h * 0.47f))
                drawCircle(col, w * 0.05f, Offset(w * 0.78f, h * 0.57f))
            }
            2 -> {
                val ys = listOf(0.25f, 0.5f, 0.75f); val xs = listOf(0.64f, 0.34f, 0.7f)
                ys.forEachIndexed { k, y ->
                    drawLine(col, Offset(w * 0.1f, h * y), Offset(w * 0.9f, h * y), st.width, StrokeCap.Round)
                    drawCircle(col, w * 0.1f, Offset(w * xs[k], h * y))
                }
            }
            3 -> {
                val p = Path().apply {
                    moveTo(w * 0.26f, h * 0.14f); lineTo(w * 0.26f, h * 0.8f); lineTo(w * 0.44f, h * 0.64f)
                    lineTo(w * 0.58f, h * 0.9f); lineTo(w * 0.7f, h * 0.84f); lineTo(w * 0.56f, h * 0.58f)
                    lineTo(w * 0.8f, h * 0.56f); close()
                }
                drawPath(p, col, style = st)
            }
            7 -> {
                // Music note for the dedicated local music and lyrics workspace.
                val p = Path().apply {
                    moveTo(w * 0.62f, h * 0.18f); lineTo(w * 0.62f, h * 0.68f)
                    cubicTo(w * 0.62f, h * 0.82f, w * 0.42f, h * 0.91f, w * 0.31f, h * 0.82f)
                    cubicTo(w * 0.20f, h * 0.72f, w * 0.29f, h * 0.57f, w * 0.46f, h * 0.55f)
                    lineTo(w * 0.62f, h * 0.52f); lineTo(w * 0.62f, h * 0.30f); lineTo(w * 0.86f, h * 0.24f)
                }
                drawPath(p, col, style = st)
                drawLine(col, Offset(w * 0.62f, h * 0.18f), Offset(w * 0.86f, h * 0.12f), st.width, StrokeCap.Round)
                drawLine(col, Offset(w * 0.86f, h * 0.12f), Offset(w * 0.86f, h * 0.49f), st.width, StrokeCap.Round)
                drawCircle(col, w * 0.10f, Offset(w * 0.34f, h * 0.74f), style = st)
            }
            6 -> {
                // Tool/wrench mark for the Tools tab.
                val p = Path().apply {
                    moveTo(w * 0.73f, h * 0.16f)
                    cubicTo(w * 0.91f, h * 0.20f, w * 0.93f, h * 0.39f, w * 0.82f, h * 0.50f)
                    lineTo(w * 0.58f, h * 0.72f)
                    lineTo(w * 0.42f, h * 0.56f)
                    lineTo(w * 0.64f, h * 0.33f)
                    cubicTo(w * 0.53f, h * 0.21f, w * 0.62f, h * 0.10f, w * 0.73f, h * 0.16f)
                }
                drawPath(p, col, style = st)
                drawCircle(col, w * 0.11f, Offset(w * 0.30f, h * 0.72f), style = st)
            }
            5 -> {
                val flame = Path().apply {
                    moveTo(w * 0.52f, h * 0.08f)
                    cubicTo(w * 0.58f, h * 0.30f, w * 0.84f, h * 0.35f, w * 0.76f, h * 0.68f)
                    cubicTo(w * 0.72f, h * 0.92f, w * 0.29f, h * 0.94f, w * 0.22f, h * 0.66f)
                    cubicTo(w * 0.15f, h * 0.44f, w * 0.43f, h * 0.40f, w * 0.52f, h * 0.08f)
                    close()
                }
                drawPath(flame, col, style = st)
                drawCircle(col, w * 0.12f, Offset(w * 0.5f, h * 0.68f), style = st)
            }
            else -> {
                drawCircle(col, w * 0.4f, Offset(w * 0.5f, h * 0.5f), style = st)
                drawLine(col, Offset(w * 0.5f, h * 0.46f), Offset(w * 0.5f, h * 0.68f), st.width, StrokeCap.Round)
                drawCircle(col, w * 0.05f, Offset(w * 0.5f, h * 0.32f))
            }
        }
    }
}

// Badan kaca, kilau yang berjalan, lensa indikator yang mengalir antar tab, dan rim berkilau.
private fun DrawScope.glassDock(pos: Float, target: Int, n: Int, sweep: Float) {
    val w = size.width; val h = size.height; val r = h / 2f
    val rr = CornerRadius(r, r)
    val outline = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, r, r)) }

    drawRoundRect(Brush.verticalGradient(listOf(Color(0xE0271D11), Color(0xF008090A))), size = size, cornerRadius = rr)

    clipPath(outline) {
        // kilau diagonal yang terus berjalan
        val bw = w * 0.16f
        val cx = -w * 0.25f + w * 1.5f * sweep
        drawRect(Brush.linearGradient(
            listOf(Color.Transparent, Color(0x18F5D18A), Color(0x42F5D18A), Color(0x18F5D18A), Color.Transparent),
            start = Offset(cx - bw, 0f), end = Offset(cx + bw, h * 0.5f)))
        // pantulan atas dan bayangan bawah
        drawRect(Brush.verticalGradient(listOf(Color(0x30FFFFFF), Color(0x08FFFFFF), Color.Transparent), startY = 0f, endY = h * 0.6f))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x55000000)), startY = h * 0.55f, endY = h))

        // lensa indikator: melar saat bergerak, lalu mengendap
        val padX = 6.dp.toPx(); val padY = 6.dp.toPx()
        val iw = (w - 2 * padX) / n
        val dist = abs(pos - target).coerceAtMost(1f)
        val pw = iw - 4.dp.toPx() + iw * 0.45f * dist
        val left = padX + (pos + 0.5f) * iw - pw / 2f
        val ph = h - 2 * padY
        val prr = CornerRadius(ph / 2f, ph / 2f)
        drawRoundRect(Brush.verticalGradient(listOf(Color(0x66F4C66F), Color(0x22A87832)), startY = padY, endY = padY + ph),
            Offset(left, padY), Size(pw, ph), prr)
        drawRoundRect(Brush.verticalGradient(listOf(Color(0x88FFE0A1), Color.Transparent), startY = padY, endY = padY + ph * 0.55f),
            Offset(left + ph * 0.14f, padY + 2.dp.toPx()), Size(pw - ph * 0.28f, ph * 0.5f), CornerRadius(ph / 4f, ph / 4f))
        drawRoundRect(Brush.linearGradient(listOf(Color(0xE6FFE3AC), Color(0x14FFFFFF), Color(0x70C58B3E)),
            start = Offset(left, padY), end = Offset(left + pw, padY + ph)),
            Offset(left, padY), Size(pw, ph), prr, style = Stroke(1.2.dp.toPx()))
    }

    // rim kaca + garis specular di tepi atas
    drawRoundRect(Brush.linearGradient(listOf(Color(0xA6F8D58B), Color(0x10FFFFFF), Color(0x40A16B2A)),
        start = Offset(0f, 0f), end = Offset(w, h)), size = size, cornerRadius = rr, style = Stroke(1.dp.toPx()))
    drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xAAF6D08A), Color.Transparent), startX = w * 0.12f, endX = w * 0.88f),
        Offset(r, 1.5.dp.toPx()), Offset(w - r, 1.5.dp.toPx()), strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
}

@Composable fun Dock(tab: Int, mod: Modifier, set: (Int) -> Unit) {
    val n = TABS.size
    val pos = remember { Animatable(tab.toFloat()) }
    LaunchedEffect(tab) { pos.animateTo(tab.toFloat(), spring(dampingRatio = 0.68f, stiffness = 300f)) }
    val sweep = rememberInfiniteTransition(label = "sw").animateFloat(
        0f, 1f, infiniteRepeatable(tween(5600, easing = LinearEasing)), label = "sw")

    Box(mod.fillMaxWidth()
        .background(Brush.verticalGradient(listOf(Color.Transparent, BG.copy(alpha = 0.92f))))
        .padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 12.dp)) {
        Box(Modifier.fillMaxWidth().height(68.dp).drawBehind { glassDock(pos.value, tab, n, sweep.value) }.padding(horizontal = 6.dp)) {
            Row(Modifier.fillMaxSize()) {
                TABS.forEachIndexed { i, t ->
                    val a by animateFloatAsState(if (tab == i) 1f else 0f, tween(240), label = "d")
                    val col = lerp(DIM, GOLD_LIGHT, a)
                    Column(Modifier.weight(1f).fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { set(i) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        TabIcon(i, col, Modifier.size(22.dp))
                        Spacer(Modifier.height(3.dp))
                        Text(t, color = col, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
