package com.imzyy.kosmikturbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.concurrent.thread

class Step(val t: String, val x: Int, val y: Int, val x2: Int, val y2: Int, val p: Int)

object Macro {
    val steps = mutableStateListOf<Step>()
    @Volatile var running = false

    fun load(c: Context) {
        steps.clear()
        (Engine.prefs(c).getString("macro", "") ?: "").split(";").filter { it.isNotBlank() }.forEach {
            val a = it.split(","); steps.add(Step(a[0], a[1].toInt(), a[2].toInt(), a[3].toInt(), a[4].toInt(), a[5].toInt()))
        }
    }
    fun save(c: Context) = Engine.prefs(c).edit().putString("macro",
        steps.joinToString(";") { "${it.t},${it.x},${it.y},${it.x2},${it.y2},${it.p}" }).apply()

    fun cmd(s: Step) = when (s.t) {
        "TAP" -> "input tap ${s.x} ${s.y}"
        "TAHAN" -> "input swipe ${s.x} ${s.y} ${s.x} ${s.y} ${s.p}"
        "GESER" -> "input swipe ${s.x} ${s.y} ${s.x2} ${s.y2} ${s.p}"
        "SPAM" -> List(s.p.coerceIn(1, 50)) { "input tap ${s.x} ${s.y}" }.joinToString("; ")
        else -> "sleep ${s.p / 1000.0}"
    }

    fun start(c: Context) {
        if (running) return
        if (!Engine.ready()) { Engine.log.value = "Shizuku belum aktif, makro nggak bisa jalan."; return }
        if (steps.isEmpty()) { Engine.log.value = "Makro masih kosong. Racik dulu di tab Bantu."; return }
        val loops = Engine.prefs(c).getInt("mk_loop", 1); val gap = Engine.prefs(c).getInt("mk_gap", 100)
        val list = steps.toList(); running = true; Engine.log.value = "Makro jalan ▶"
        thread {
            var i = 0
            while (running && (loops == 0 || i < loops)) {
                for (s in list) { if (!running) break; Engine.sh(cmd(s)); Thread.sleep(gap.toLong()) }
                i++
            }
            running = false; Engine.log.value = "Makro selesai ■"
        }
    }
    fun stop() { running = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun Bantu() {
    val c = androidx.compose.ui.platform.LocalContext.current
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var fromShot by remember { mutableStateOf(true) }
    var crop by remember { mutableStateOf(listOf(0, 0, 1, 1)) }
    var type by remember { mutableStateOf("TAP") }
    var par by remember { mutableStateOf(0f) }
    var cropMode by remember { mutableStateOf(false) }
    var pend by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var d0 by remember { mutableStateOf<Offset?>(null) }
    var d1 by remember { mutableStateOf<Offset?>(null) }
    var cs by remember { mutableStateOf(IntSize(1, 1)) }
    var loops by remember { mutableStateOf(Engine.prefs(c).getInt("mk_loop", 1).toFloat()) }
    var gap by remember { mutableStateOf(Engine.prefs(c).getInt("mk_gap", 100).toFloat()) }

    fun setBmp(b: Bitmap?, shot: Boolean) { bmp = b; fromShot = shot; if (b != null) crop = listOf(0, 0, b.width, b.height) }
    fun loadShot() { File(c.filesDir, "shot.png").takeIf { it.exists() }?.let { setBmp(BitmapFactory.decodeFile(it.path), true) } }
    LaunchedEffect(Unit) { Macro.load(c); loadShot() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        u?.let { setBmp(c.contentResolver.openInputStream(it)?.use { s -> BitmapFactory.decodeStream(s) }, false) }
    }

    val bd = c.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
    val big = maxOf(bd.width(), bd.height()); val sm = minOf(bd.width(), bd.height())
    val b = bmp
    val kx = if (b == null || fromShot) 1f else (if (b.width > b.height) big else sm).toFloat() / b.width
    val ky = if (b == null || fromShot) 1f else (if (b.width > b.height) sm else big).toFloat() / b.height

    fun add(sx: Int, sy: Int) {
        if (type == "GESER") {
            val p0 = pend
            if (p0 == null) pend = sx to sy
            else { Macro.steps.add(Step("GESER", p0.first, p0.second, sx, sy, par.toInt())); pend = null; Macro.save(c) }
        } else { Macro.steps.add(Step(type, sx, sy, 0, 0, par.toInt())); Macro.save(c) }
    }

    Kartu("Makro Membantu • Gambar") {
        FlowRow {
            Tombol("Dari galeri") { pick.launch("image/*") }
            Tombol("Screenshot terakhir") { loadShot() }
            Tombol(if (cropMode) "Mode: CROP" else "Mode: TITIK", cropMode) { cropMode = !cropMode; d0 = null; d1 = null }
        }
        Text("Ambil screenshot dari tombol SHOT di floating window, atau masukin gambar dari galeri.", color = TX, fontSize = 11.sp)
        if (b == null) Text("Belum ada gambar.", color = TX) else {
            val img = remember(b) { b.asImageBitmap() }
            val cl = crop[0]; val ct = crop[1]; val cw = crop[2]; val chh = crop[3]
            Spacer(Modifier.height(8.dp))
            Canvas(Modifier.fillMaxWidth().aspectRatio(cw.toFloat() / chh).onSizeChanged { cs = it }
                .pointerInput(cropMode, type, crop, par, kx, ky, pend) {
                    if (cropMode) detectDragGestures(onDragStart = { d0 = it; d1 = it }, onDrag = { ch, _ -> d1 = ch.position })
                    else detectTapGestures { o ->
                        add(((cl + o.x / size.width * cw) * kx).toInt(), ((ct + o.y / size.height * chh) * ky).toInt())
                    }
                }) {
                drawImage(img, srcOffset = IntOffset(cl, ct), srcSize = IntSize(cw, chh),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium)
                fun px(x: Int) = (x / kx - cl) / cw * size.width
                fun py(y: Int) = (y / ky - ct) / chh * size.height
                Macro.steps.forEach { s ->
                    if (s.t != "TUNGGU") {
                        val o = Offset(px(s.x), py(s.y))
                        if (s.t == "GESER") drawLine(Color(0xFFFFD27A), o, Offset(px(s.x2), py(s.y2)), 4f)
                        drawCircle(Color(0xFF8B5CFF), 22f, o); drawCircle(Color(0xFF39E6FF), 22f, o, style = Stroke(3f))
                    }
                }
                pend?.let { drawCircle(Color.White, 16f, Offset(px(it.first), py(it.second))) }
                val a = d0; val e = d1
                if (cropMode && a != null && e != null)
                    drawRect(Color(0xFF39E6FF), Offset(minOf(a.x, e.x), minOf(a.y, e.y)),
                        Size(Math.abs(a.x - e.x), Math.abs(a.y - e.y)), style = Stroke(4f))
            }
            if (cropMode) FlowRow {
                Tombol("Terapkan crop", true) {
                    val a = d0; val e = d1
                    if (a != null && e != null) {
                        val l = cl + (minOf(a.x, e.x).coerceAtLeast(0f) / cs.width * cw).toInt()
                        val t = ct + (minOf(a.y, e.y).coerceAtLeast(0f) / cs.height * chh).toInt()
                        val w = (Math.abs(a.x - e.x) / cs.width * cw).toInt().coerceAtLeast(40).coerceAtMost(b.width - l)
                        val h = (Math.abs(a.y - e.y) / cs.height * chh).toInt().coerceAtLeast(40).coerceAtMost(b.height - t)
                        crop = listOf(l, t, w, h); d0 = null; d1 = null; cropMode = false
                    }
                }
                Tombol("Reset crop") { crop = listOf(0, 0, b.width, b.height); d0 = null; d1 = null }
            }
        }
    }

    Kartu("Tombol Makro (tambah sesuka lu)") {
        FlowRow {
            listOf("TAP", "TAHAN", "GESER", "SPAM", "TUNGGU").forEach { t ->
                Tombol(t, type == t) {
                    type = t; pend = null
                    par = when (t) { "TAHAN" -> 500f; "GESER" -> 300f; "SPAM" -> 10f; "TUNGGU" -> 500f; else -> 0f }
                }
            }
        }
        if (type != "TAP") {
            val lab = when (type) { "TAHAN" -> "Lama tahan"; "GESER" -> "Durasi geser"; "SPAM" -> "Jumlah tap"; else -> "Lama tunggu" }
            Text("$lab: ${par.toInt()}" + if (type == "SPAM") "x" else " ms", color = TX, fontSize = 13.sp)
            Slider(par, { par = it }, valueRange = when (type) { "TAHAN" -> 100f..3000f; "GESER" -> 100f..1500f; "SPAM" -> 2f..50f; else -> 50f..3000f })
        }
        if (type == "TUNGGU") Tombol("Tambah jeda", true) { add(0, 0) }
        else Text(if (type == "GESER") "Tap titik awal, lalu titik akhir di gambar." else "Tap gambar buat nambah titik.", color = TX, fontSize = 11.sp)
    }

    Kartu("Urutan Makro (${Macro.steps.size}) • tap baris buat hapus") {
        Macro.steps.forEachIndexed { i, s ->
            val d = when (s.t) { "TUNGGU" -> "${s.p} ms"; "GESER" -> "${s.x},${s.y} → ${s.x2},${s.y2} (${s.p} ms)"; else -> "${s.x},${s.y}" + if (s.t == "TAP") "" else " (${s.p})" }
            Text("${i + 1}. ${s.t}  $d", color = TX, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().clickable { Macro.steps.removeAt(i); Macro.save(c) }.padding(vertical = 5.dp))
        }
        if (Macro.steps.isNotEmpty()) Tombol("Kosongin semua") { Macro.steps.clear(); Macro.save(c) }
    }

    Kartu("Jalankan Makro") {
        Text("Ulang: " + if (loops.toInt() == 0) "terus sampai Stop" else "${loops.toInt()}x", color = TX, fontSize = 13.sp)
        Slider(loops, { loops = it }, valueRange = 0f..50f, steps = 49)
        Text("Jeda antar langkah: ${gap.toInt()} ms", color = TX, fontSize = 13.sp)
        Slider(gap, { gap = it }, valueRange = 0f..1000f)
        FlowRow {
            Tombol("Jalankan ▶", true) {
                Engine.prefs(c).edit().putInt("mk_loop", loops.toInt()).putInt("mk_gap", gap.toInt()).apply(); Macro.start(c)
            }
            Tombol("Stop") { Macro.stop() }
        }
    }
}
