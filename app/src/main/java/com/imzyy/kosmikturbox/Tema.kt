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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat

val DIM = Color(0xFF8C96B8)
val GOLD = Color(0xFFFFD27A)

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

fun Modifier.glass(r: Int = 22, base: Color = Color(0x66101840)): Modifier {
    val s = RoundedCornerShape(r.dp)
    return this.clip(s).background(base)
        .background(Brush.linearGradient(listOf(Color(0x2EFFFFFF), Color(0x0AFFFFFF))))
        .border(1.dp, Brush.linearGradient(listOf(Color(0x80FFFFFF), Color(0x0FFFFFFF), Color(0x6639E6FF))), s)
}

@Composable fun Aurora() {
    val t by rememberInfiniteTransition(label = "a").animateFloat(
        0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse), label = "t")
    Canvas(Modifier.fillMaxSize()) {
        drawRect(BG)
        fun orb(c: Color, cx: Float, cy: Float, r: Float) =
            drawRect(Brush.radialGradient(listOf(c, Color.Transparent), Offset(cx, cy), r))
        orb(Color(0x778B5CFF), size.width * (0.1f + 0.5f * t), size.height * 0.12f, size.width * 0.9f)
        orb(Color(0x5539E6FF), size.width * (0.95f - 0.4f * t), size.height * 0.55f, size.width * 0.8f)
        orb(Color(0x55FF4FA3), size.width * 0.2f, size.height * (0.95f - 0.25f * t), size.width * 0.8f)
    }
}

@Composable fun Kartu(judul: String, mod: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(mod.fillMaxWidth().padding(5.dp).glass(22).padding(16.dp)) {
        Text(judul, color = CY, fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 0.5.sp)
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
        .background(Color(0x1AFFFFFF))
        .background(Brush.horizontalGradient(listOf(VI.copy(alpha = a), Color(0xFF2D7BFF).copy(alpha = a))))
        .border(1.dp, Color.White.copy(alpha = 0.12f + 0.3f * a), s)
        .clickable(interactionSource = ip, indication = null) { f() }
        .padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(t, color = TX, fontSize = 13.sp, fontWeight = FontWeight.Bold, style = LocalTextStyle.current.merge(st))
    }
}

@Composable fun Tile(big: String, sub: String, mod: Modifier = Modifier, f: () -> Unit) {
    val ip = remember { MutableInteractionSource() }
    val pr by ip.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pr) 0.94f else 1f, spring(dampingRatio = 0.6f), label = "t")
    Box(mod.padding(5.dp).graphicsLayer { scaleX = sc; scaleY = sc }.glass(22)
        .clickable(interactionSource = ip, indication = null) { f() }.padding(14.dp)) {
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(big, color = TX, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Text(sub, color = DIM, fontSize = 11.sp)
        }
        Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(CY, CircleShape))
    }
}

@Composable fun Dock(tab: Int, mod: Modifier, set: (Int) -> Unit) {
    Row(mod.padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth().glass(26, Color(0xE60B1230)).padding(5.dp)) {
        listOf("Beranda", "Game", "Grafik", "Makro", "Bantu").forEachIndexed { i, t ->
            val a by animateFloatAsState(if (tab == i) 1f else 0f, tween(260), label = "d")
            Box(Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                .background(Brush.horizontalGradient(listOf(VI.copy(alpha = a), CY.copy(alpha = a * 0.8f))))
                .clickable { set(i) }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                Text(t, color = if (tab == i) Color.White else DIM, fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1)
            }
        }
    }
}
