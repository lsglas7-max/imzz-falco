package com.imzyy.kosmikturbox

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

/** Warna aksen tema landscape. Merah mengikuti tampilan panel game booster referensi. */
class RogAccent(val nama: String, val a: Color, val b: Color)

val ROG_ACCENTS = listOf(
    RogAccent("MERAH", Color(0xFFFF2D3F), Color(0xFF8E0A18)),
    RogAccent("PERAK", Color(0xFFE6E8EC), Color(0xFF7F858E)),
    RogAccent("BIRU ES", Color(0xFF38C8FF), Color(0xFF0A5A86))
)

@Composable private fun RogBackdrop(ac: RogAccent) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0A0A0C), Color(0xFF131318), Color(0xFF060607))))
        drawRect(Brush.radialGradient(listOf(ac.b.copy(alpha = 0.38f), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 1.05f), radius = size.width * 0.55f))
        drawRect(Brush.radialGradient(listOf(ac.a.copy(alpha = 0.10f), Color.Transparent),
            center = Offset(size.width * 0.5f, 0f), radius = size.width * 0.42f))
        val step = 14.dp.toPx()
        var x = -size.height
        while (x < size.width) {
            drawLine(Color.White.copy(alpha = 0.025f), Offset(x, size.height), Offset(x + size.height, 0f), 1f)
            x += step
        }
    }
}

/** Bingkai neon miring di sisi kiri/kanan: glow berlapis, blok lampu bersegmen, garis terang tepi dalam. */
private fun DrawScope.rogFrame(ac: RogAccent, edge: Float, right: Boolean) {
    val h = size.height
    val s = if (right) -1f else 1f
    fun px(d: Float) = edge + s * d.dp.toPx()
    val path = Path().apply {
        moveTo(px(-14f), 0f)
        lineTo(px(26f), 58.dp.toPx())
        lineTo(px(26f), h - 92.dp.toPx())
        lineTo(px(-18f), h)
    }
    listOf(30f to 0.07f, 22f to 0.12f, 15f to 0.20f).forEach { (w, a) ->
        drawPath(path, ac.a.copy(alpha = a), style = Stroke(w.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    drawPath(path, Brush.verticalGradient(listOf(ac.a, ac.b, ac.a)),
        style = Stroke(10.dp.toPx(), cap = StrokeCap.Butt, join = StrokeJoin.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(16.dp.toPx(), 4.dp.toPx()))))
    translate(left = s * 8.dp.toPx()) {
        drawPath(path, Color.White.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx(), join = StrokeJoin.Round))
    }
}

@Composable private fun RogGauge(value: String, unit: String, progress: Float, ac: RogAccent, pill: String, onPill: () -> Unit) {
    val anim by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700), label = "rg")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(width = 124.dp, height = 88.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val pad = 6.dp.toPx()
                val tl = Offset(pad, pad)
                val sz = Size(w - 2 * pad, h - 2 * pad)
                drawOval(ac.b.copy(alpha = 0.30f), tl, sz, style = Stroke(7.dp.toPx()))
                drawOval(Color.White.copy(alpha = 0.07f), Offset(pad + 9.dp.toPx(), pad + 7.dp.toPx()),
                    Size(sz.width - 18.dp.toPx(), sz.height - 14.dp.toPx()), style = Stroke(1.dp.toPx()))
                drawArc(Color.White.copy(alpha = 0.10f), 135f, 270f, false, tl, sz, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                if (anim > 0.005f) drawArc(ac.a, 135f, 270f * anim, false, tl, sz, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, maxLines = 1)
                Text(unit, color = DIM, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
        }
        val shape = CutCornerShape(8.dp)
        Box(Modifier.padding(top = 2.dp).clip(shape)
            .background(Brush.horizontalGradient(listOf(ac.b.copy(alpha = 0.55f), ac.a.copy(alpha = 0.30f))))
            .border(1.dp, ac.a, shape)
            .clickable { onPill() }
            .padding(horizontal = 14.dp, vertical = 5.dp)) {
            Text(pill, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
    }
}

@Composable private fun RogRound(selected: Boolean, ac: RogAccent, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(38.dp).clip(CircleShape)
        .background(if (selected) Brush.radialGradient(listOf(ac.a.copy(alpha = 0.75f), ac.b.copy(alpha = 0.55f))) else Brush.radialGradient(listOf(Color(0x33FFFFFF), Color(0x14FFFFFF))))
        .border(1.dp, if (selected) ac.a else Color(0x33FFFFFF), CircleShape)
        .clickable { onClick() }, contentAlignment = Alignment.Center) { content() }
}

@Composable private fun RogChip(text: String, ac: RogAccent, active: Boolean = false, onClick: () -> Unit) {
    val shape = CutCornerShape(7.dp)
    Box(Modifier.clip(shape)
        .background(if (active) ac.b.copy(alpha = 0.55f) else Color(0x22FFFFFF))
        .border(1.dp, if (active) ac.a else Color(0x44FFFFFF), shape)
        .clickable { onClick() }
        .padding(horizontal = 10.dp, vertical = 6.dp)) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable private fun RogListCard(glyph: String, title: String, sub: String, selected: Boolean, ac: RogAccent, onClick: () -> Unit) {
    val shape = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)
    Row(Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(shape)
        .background(Brush.horizontalGradient(listOf(if (selected) ac.b.copy(alpha = 0.50f) else Color(0xCC1A1B20), Color(0xCC111215))))
        .border(1.dp, if (selected) ac.a else Color(0x33FFFFFF), shape)
        .clickable { onClick() }.padding(horizontal = 9.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(if (selected) ac.a.copy(alpha = 0.85f) else Color(0x33FFFFFF)), contentAlignment = Alignment.Center) {
            Text(glyph, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
        }
        Column(Modifier.padding(start = 8.dp).weight(1f)) {
            Text(title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, color = DIM, fontSize = 9.sp, maxLines = 1)
        }
    }
}

@Composable private fun RogOptTile(o: Opt, active: Boolean, ac: RogAccent, modifier: Modifier, onClick: () -> Unit) {
    val run = Engine.busy.value == o.id
    Column(modifier.clickable { onClick() }.padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape)
            .background(Brush.radialGradient(listOf(if (active) ac.b.copy(alpha = 0.7f) else Color(0x33FFFFFF), Color(0x11000000))))
            .border(1.dp, if (active) ac.a else Color(0x44FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
            IkonC(o.ik, 34.dp, active, run)
        }
        Spacer(Modifier.height(3.dp))
        Text(o.nama, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable fun RogLandscape(
    tab: Int, setTab: (Int) -> Unit,
    shizukuOk: Boolean, onShizuku: () -> Unit,
    modeSel: Int, onMode: (Int) -> Unit,
    tg: Map<String, Boolean>, onOpt: (Opt) -> Unit, onAll: () -> Unit,
    onFloat: () -> Unit,
    fontIdx: Int, onFont: () -> Unit,
    accIdx: Int, onAccent: () -> Unit,
    page: @Composable (Int) -> Unit
) {
    val c = LocalContext.current
    val ac = ROG_ACCENTS[accIdx.coerceIn(0, ROG_ACCENTS.lastIndex)]
    val colW = 190.dp
    var ram by remember { mutableStateOf("--" to 0f) }
    var temp by remember { mutableStateOf("--" to 0f) }
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                ram = String.format(Locale.US, "%.2f", mi.availMem / 1073741824.0) to (mi.availMem.toFloat() / mi.totalMem.toFloat())
                val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val t = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
                temp = String.format(Locale.US, "%.0f", t) to ((t - 20f) / 40f).coerceIn(0f, 1f)
            } catch (_: Throwable) {}
            delay(2500)
        }
    }
    val centerScroll = rememberScrollState()
    LaunchedEffect(tab) { centerScroll.scrollTo(0) }

    Box(Modifier.fillMaxSize()) {
        RogBackdrop(ac)
        Canvas(Modifier.fillMaxSize()) {
            val edge = (colW + 6.dp).toPx()
            rogFrame(ac, edge, false)
            rogFrame(ac, size.width - edge, true)
        }
        Column(Modifier.fillMaxSize()) {
            // ---- bar atas: tab bulat • judul • status ----
            Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                TABS.forEachIndexed { i, _ ->
                    RogRound(tab == i, ac, { setTab(i) }) { TabIcon(i, if (tab == i) Color.White else DIM, Modifier.size(20.dp)) }
                    Spacer(Modifier.width(6.dp))
                }
                Spacer(Modifier.weight(1f))
                val pill = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp)
                Row(Modifier.clip(pill).background(Brush.horizontalGradient(listOf(Color(0xCC1A1B20), ac.b.copy(alpha = 0.45f), Color(0xCC1A1B20))))
                    .border(1.dp, ac.a, pill).padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("KOSMIK TURBOX", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, letterSpacing = 1.sp)
                    Text("  •  ${TABS[tab.coerceIn(0, TABS.lastIndex)].uppercase()}", color = ac.a, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Spacer(Modifier.weight(1f))
                RogChip(if (shizukuOk) "● SHIZUKU" else "○ SHIZUKU", ac, shizukuOk, onShizuku)
                Spacer(Modifier.width(6.dp))
                RogChip(Fonts.names[fontIdx.coerceIn(0, Fonts.names.lastIndex)].uppercase(), ac, false, onFont)
                Spacer(Modifier.width(6.dp))
                RogChip("TEMA ${ac.nama}", ac, false, onAccent)
            }
            Row(Modifier.fillMaxSize()) {
                // ---- kolom kiri: gauge RAM + daftar kartu ----
                Column(Modifier.width(colW).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 4.dp, bottom = 10.dp)) {
                    RogGauge(ram.first, "GB RAM BEBAS", ram.second, ac, "BERSIHKAN") { Engine.ram(c, false) }
                    Spacer(Modifier.height(6.dp))
                    RogListCard("S", if (shizukuOk) "Shizuku aktif" else "Aktifkan Shizuku", if (shizukuOk) "siap tempur" else "ketuk untuk izin", shizukuOk, ac, onShizuku)
                    RogListCard("▶", "Panel Swipe", "Game Turbo mengambang", false, ac, onFloat)
                    Engine.modes.forEachIndexed { i, m ->
                        RogListCard(if (i == modeSel) "✓" else "${i + 1}", m.nama, "target ${m.fps} FPS", i == modeSel, ac) { onMode(i) }
                    }
                }
                // ---- tengah: isi tab ----
                Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 40.dp).verticalScroll(centerScroll)) {
                    Text(TABS[tab.coerceIn(0, TABS.lastIndex)].uppercase(), color = Color.White, fontSize = 20.sp,
                        fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, letterSpacing = 2.sp)
                    Box(Modifier.padding(top = 2.dp, bottom = 8.dp).width(64.dp).height(3.dp).background(Brush.horizontalGradient(listOf(ac.a, Color.Transparent))))
                    Crossfade(tab, animationSpec = tween(220), label = "rogtab") { t -> page(t) }
                    Spacer(Modifier.height(16.dp))
                }
                // ---- kolom kanan: gauge suhu + tile optimasi ----
                Column(Modifier.width(colW).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 4.dp, end = 10.dp, bottom = 10.dp)) {
                    RogGauge(temp.first, "°C SUHU BATERAI", temp.second, ac, "PENDINGIN") { Engine.pendingin(c) }
                    Spacer(Modifier.height(6.dp))
                    val allRun = Engine.allRun.value
                    val wide = CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp)
                    Box(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(wide)
                        .background(Brush.horizontalGradient(listOf(ac.b.copy(alpha = 0.65f), ac.a.copy(alpha = 0.35f))))
                        .border(1.dp, ac.a, wide).clickable { onAll() }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(if (allRun) "BERJALAN..." else "OPTIMIZE SEMUA", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    }
                    Engine.opts.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { o -> RogOptTile(o, tg[o.id] == true, ac, Modifier.weight(1f)) { onOpt(o) } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
