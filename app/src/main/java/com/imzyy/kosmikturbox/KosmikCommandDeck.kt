package com.imzyy.kosmikturbox

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Dashboard orisinal Kosmik TurboX. Tidak mengambil aset atau tata letak aplikasi lain. */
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
    onOpenFps: () -> Unit,
    onOpenFiles: () -> Unit,
    onFloat: () -> Unit,
    onBoost: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(5.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF25272D), Color(0xFF111216), Color(0xFF08090B))
                    )
                )
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(Color(0x99FFFFFF), Color(0x16FFFFFF), Color(0x66B4B8BF))),
                    RoundedCornerShape(28.dp)
                )
                .padding(17.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(9.dp).background(
                        if (shizukuReady) Color(0xFF64E6AE) else Color(0xFFFFB85C),
                        CircleShape
                    )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (shizukuReady) "SYSTEM LINK • READY" else "SYSTEM LINK • BASIC MODE",
                    color = if (shizukuReady) Color(0xFF8CF0C0) else Color(0xFFFFD08C),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp
                )
                Spacer(Modifier.weight(1f))
                Text("KTX / CORE", color = Color(0xFF9DA3AD), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "KOSMIK TURBOX",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.1.sp
            )
            Text(
                "COSMIC COMMAND DECK",
                color = Color(0xFFB9BEC7),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.3.sp
            )
            Spacer(Modifier.height(17.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("GAME AKTIF PILIHAN", color = Color(0xFF9298A2), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(gameTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1)
                    Text(
                        if (packageName.isBlank()) "Pilih game untuk mengatur profil" else packageName,
                        color = Color(0xFF9EA4AE), fontSize = 9.sp, maxLines = 1
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("PERFORMA", color = Color(0xFF9298A2), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(performanceMode.uppercase(), color = Color(0xFFE8EBF0), fontSize = 13.sp, fontWeight = FontWeight.Black)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CommandPrimaryButton("BOOST CORE", Modifier.weight(1f), onBoost)
                CommandSecondaryButton("FLOAT HUD", Modifier.weight(1f), onFloat)
            }
        }

        Kartu("KOSMIK FEATURE GRID") {
            Text(
                "Pintasan langsung ke modul Kosmik TurboX yang sudah tersedia.",
                color = DIM, fontSize = 10.sp
            )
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
        }
    }
}

@Composable
private fun KosmikHubTile(
    title: String,
    subtitle: String,
    number: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 430f),
        label = "kosmik-tile-scale"
    )
    Column(
        modifier.padding(4.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF292B31), Color(0xFF15161A))))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .heightIn(min = 77.dp)
    ) {
        Text(number, color = Color(0xFF8E949E), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
        Spacer(Modifier.height(9.dp))
        Text(title, color = Color(0xFFF2F3F5), fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = Color(0xFF9A9EA6), fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun CommandPrimaryButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(42.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFFE8EAEE), Color(0xFF9EA4AE))))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color(0xFF101114), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.9.sp)
    }
}

@Composable
private fun CommandSecondaryButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(42.dp).clip(RoundedCornerShape(14.dp))
            .background(Color(0x1AFFFFFF))
            .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.9.sp)
    }
}
