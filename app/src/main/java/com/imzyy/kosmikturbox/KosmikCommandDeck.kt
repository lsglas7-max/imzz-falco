package com.imzyy.kosmikturbox

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Signature dashboard Kosmik: obsidian black, symmetric amber rails and restrained glass. */
@Composable
fun KosmikCommandDeck(
    gameTitle: String,
    packageName: String,
    performanceMode: String,
    shizukuReady: Boolean,
    onOpenGame: () -> Unit,
    onOpenGraphics: () -> Unit,
    onOpenMacro: () -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenMenyala: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenFps: () -> Unit,
    onOpenFiles: () -> Unit,
    onFloat: () -> Unit,
    onBoost: () -> Unit
) {
    val glow = rememberInfiniteTransition(label = "kosmik-deck-glow")
    val sweep by glow.animateFloat(0f, 1f, infiniteRepeatable(tween(6400, easing = LinearEasing), RepeatMode.Reverse), label = "deck-sweep")
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().padding(5.dp).heightIn(min = 244.dp)
                .clip(RoundedCornerShape(25.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF19140D), Color(0xFF080808), Color(0xFF11100D))))
                .border(1.dp, Brush.linearGradient(listOf(Color(0xFFE8BD70), Color(0x334D3A22), Color(0xFF8C5D2B))), RoundedCornerShape(25.dp))
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val gold = Color(0xFFE6B45B)
                val l = Path().apply {
                    moveTo(0f, size.height * .10f)
                    lineTo(size.width * .13f, size.height * .27f)
                    lineTo(size.width * .13f, size.height * .74f)
                    lineTo(0f, size.height * .91f)
                }
                val r = Path().apply {
                    moveTo(size.width, size.height * .10f)
                    lineTo(size.width * .87f, size.height * .27f)
                    lineTo(size.width * .87f, size.height * .74f)
                    lineTo(size.width, size.height * .91f)
                }
                drawPath(l, gold.copy(alpha = .08f + .08f * sweep), style = Stroke(18.dp.toPx(), cap = StrokeCap.Round))
                drawPath(r, gold.copy(alpha = .08f + .08f * sweep), style = Stroke(18.dp.toPx(), cap = StrokeCap.Round))
                drawPath(l, Brush.verticalGradient(listOf(Color(0xFFFFE1A3), Color(0xFF8C5B22))), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawPath(r, Brush.verticalGradient(listOf(Color(0xFFFFE1A3), Color(0xFF8C5B22))), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawLine(Color(0x44F1D18F), Offset(size.width * .16f, size.height * .5f), Offset(size.width * .84f, size.height * .5f), 1.dp.toPx())
                val cx = size.width * (.18f + .64f * sweep)
                drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Color(0x44F2C879), Color.Transparent)), Offset(cx - 38.dp.toPx(), 0f), Offset(cx + 38.dp.toPx(), 0f), 2.dp.toPx())
                drawCircle(Color(0x22E9BD70), size.minDimension * .28f, Offset(size.width * .5f, size.height * .48f))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (shizukuReady) Color(0xFF9BE0B6) else GOLD, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(if (shizukuReady) "SYSTEM LINK • READY" else "SYSTEM LINK • BASIC MODE", color = if (shizukuReady) Color(0xFF9BE0B6) else GOLD_LIGHT, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
                    Spacer(Modifier.weight(1f))
                    Text("KTX / 01", color = DIM, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                }
                Spacer(Modifier.height(9.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("KOSMIK TURBOX", color = Color(0xFFFFE7B2), fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                        Text("OBSIDIAN PERFORMANCE DECK", color = Color(0xFFB19A73), fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                    }
                    Box(Modifier.size(46.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFFFFE1A2), Color(0xFF8F5B23), Color(0xFF21170B))))
                        .border(1.dp, Color(0xFFDBAC5D), CircleShape), contentAlignment = Alignment.Center) {
                        Text("KX", color = Color(0xFF150F07), fontSize = 17.sp, fontWeight = FontWeight.Black)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    DeckMetric("ACTIVE GAME", gameTitle, packageName.ifBlank { "Pilih game untuk membuat profil" }, Modifier.weight(1f))
                    Box(Modifier.width(1.dp).height(50.dp).background(Brush.verticalGradient(listOf(Color.Transparent, GOLD.copy(alpha = .75f), Color.Transparent))))
                    DeckMetric("PERFORMANCE PROFILE", performanceMode.uppercase(), "Per-game tuning profile", Modifier.weight(1f), Alignment.End)
                }
                Spacer(Modifier.height(13.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeckPrimaryButton("BOOST CORE", Modifier.weight(1f), onBoost)
                    DeckSecondaryButton("FLOAT HUD", Modifier.weight(1f), onFloat)
                }
                Spacer(Modifier.height(5.dp))
                Text("BLACK CHASSIS  /  CHAMPAGNE RAILS  /  LOW-LIGHT INTERFACE", color = Color(0xFF87775D), fontSize = 6.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
            }
        }

        Kartu("KOSMIK FEATURE MATRIX") {
            Text("Setiap modul memakai satu bahasa visual: obsidian, champagne metal, dan warm glass.", color = DIM, fontSize = 10.sp)
            Spacer(Modifier.height(5.dp))
            Row(Modifier.fillMaxWidth()) {
                KosmikHubTile("GAME LIBRARY", "Pilih game & profil", "01", Modifier.weight(1f), onOpenGame)
                KosmikHubTile("GRAPHICS LAB", "Atur visual game", "02", Modifier.weight(1f), onOpenGraphics)
            }
            Row(Modifier.fillMaxWidth()) {
                KosmikHubTile("MACRO LAB", "Racik aksi & tombol", "03", Modifier.weight(1f), onOpenMacro)
                KosmikHubTile("GAME ASSIST", "Bantuan sesuai game", "04", Modifier.weight(1f), onOpenAssistant)
            }
            Row(Modifier.fillMaxWidth()) {
                KosmikHubTile("MENYALA", "Statistik pemakaian", "05", Modifier.weight(1f), onOpenMenyala)
                KosmikHubTile("AUDIO LAB", "Pengaturan suara", "06", Modifier.weight(1f), onOpenAudio)
            }
            Row(Modifier.fillMaxWidth()) {
                KosmikHubTile("FPS MONITOR", "Pantau tampilan FPS", "07", Modifier.weight(1f), onOpenFps)
                KosmikHubTile("FILE CENTER", "Kelola file game", "08", Modifier.weight(1f), onOpenFiles)
            }
            Row(Modifier.fillMaxWidth()) {
                KosmikHubTile("IMZZ MUSICX", "Playlist & lirik sinkron", "09", Modifier.weight(1f), onOpenMusic)
                KosmikHubTile("AUDIO CONTROL", "Mix & pengaturan suara", "10", Modifier.weight(1f), onOpenAudio)
            }
        }
    }
}

@Composable
private fun DeckMetric(label: String, value: String, detail: String, modifier: Modifier, align: Alignment.Horizontal = Alignment.Start) {
    Column(modifier.padding(horizontal = 8.dp), horizontalAlignment = align) {
        Text(label, color = Color(0xFF9E8A69), fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = Color(0xFFFFD98B), fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Text(detail, color = DIM, fontSize = 7.sp, maxLines = 1)
    }
}

@Composable
private fun KosmikHubTile(title: String, subtitle: String, number: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .965f else 1f, spring(dampingRatio = .62f, stiffness = 430f), label = "kosmik-tile-scale")
    Column(modifier.padding(4.dp).graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(RoundedCornerShape(16.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF251E13), Color(0xFF100F0C))))
        .border(1.dp, Color(0x558E672F), RoundedCornerShape(16.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(horizontal = 11.dp, vertical = 11.dp).heightIn(min = 70.dp)) {
        Text(number, color = GOLD, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(8.dp))
        Text(title, color = Color(0xFFF4E8D0), fontSize = 10.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = Color(0xFF9B907E), fontSize = 8.sp, maxLines = 1)
    }
}

@Composable
private fun DeckPrimaryButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.height(40.dp).clip(RoundedCornerShape(12.dp))
        .background(Brush.horizontalGradient(listOf(Color(0xFFFFD98B), Color(0xFFB7792E))))
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = Color(0xFF191108), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}

@Composable
private fun DeckSecondaryButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.height(40.dp).clip(RoundedCornerShape(12.dp))
        .background(Color(0x221F1A11)).border(1.dp, Color(0x88986C34), RoundedCornerShape(12.dp))
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = Color(0xFFFFD98B), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}
