package com.imzyy.kosmikturbox

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import kotlin.random.Random

class Step(val t: String, val x: Int, val y: Int, val x2: Int, val y2: Int, val p: Int)

object Macro {
    val steps = mutableStateListOf<Step>()
    @Volatile var running = false
    @Volatile private var proc: Process? = null
    @Volatile private var gen = 0

    /** Slot klasik S1-S3 + slot tambahan untuk tombol makro langsung di layar (MacroPads). */
    const val MAX_SLOT = 24
    fun slot(c: Context) = Engine.prefs(c).getInt("mk_slot", 1).coerceIn(1, MAX_SLOT)
    private fun key(n: Int) = if (n == 1) "macro" else "macro$n"
    fun stepCount(c: Context, n: Int): Int = (Engine.prefs(c).getString(key(n.coerceIn(1, MAX_SLOT)), "") ?: "")
        .split(";").count { it.isNotBlank() }
    fun hasSteps(c: Context, n: Int): Boolean = stepCount(c, n) > 0 || PcMacroStore.hasSteps(c, n)
    fun setSlot(c: Context, n: Int) { stop(); Engine.prefs(c).edit().putInt("mk_slot", n.coerceIn(1, MAX_SLOT)).apply(); load(c) }

    /** All Macro Pad and external M-slot triggers pass through this method. PC CODE runs first when present. */
    fun runSlot(c: Context, n: Int) {
        val no = n.coerceIn(1, MAX_SLOT)
        val tuning = MacroTuningStore.loadConfigured(c, no)
        val hasPcCode = PcMacroStore.hasSteps(c, no)
        val pcModeEnabled = Engine.prefs(c).getBoolean("mpad_mobilador_mode", false)
        if (hasPcCode && pcModeEnabled) {
            setSlot(c, no)
            if (!KeyInjector.available()) {
                Engine.say("PC KEY tidak siap • Shizuku belum terhubung/diizinkan. Makro TOUCH tetap dicoba jika slot ini punya langkah sentuh.")
                if (stepCount(c, no) > 0) runTouchSlot(c, no, tuning)
                return
            }
            PcMacroRunner.runSlot(c, no) { completed ->
                if (stepCount(c, no) > 0) {
                    if (!completed) Engine.say("PC KEY gagal • beralih ke rangkaian TOUCH pada slot yang sama")
                    runTouchSlot(c, no, tuning)
                }
            }
        } else {
            if (hasPcCode && !pcModeEnabled && stepCount(c, no) == 0) {
                Engine.say("Aktifkan MODE PC KEY pada tab PC CODE untuk menjalankan tombol keyboard ini")
            }
            runTouchSlot(c, no, tuning)
        }
    }

    /** Runs the original coordinate/touch macro after optional PC CODE has completed. */
    fun runTouchSlot(c: Context, n: Int, tuning: MacroTuning? = null) {
        setSlot(c, n.coerceIn(1, MAX_SLOT))
        if (steps.isNotEmpty()) start(c, tuning)
    }

    fun clearSlot(c: Context, n: Int) {
        val no = n.coerceIn(1, MAX_SLOT)
        Engine.prefs(c).edit().remove(key(no)).apply()
        PcMacroStore.clear(c, no)
        if (slot(c) == no) steps.clear()
    }

    fun load(c: Context) {
        steps.clear()
        (Engine.prefs(c).getString(key(slot(c)), "") ?: "").split(";").filter { it.isNotBlank() }.forEach {
            try { val a = it.split(","); steps.add(Step(a[0], a[1].toInt(), a[2].toInt(), a[3].toInt(), a[4].toInt(), a[5].toInt())) }
            catch (_: Exception) {}
        }
    }
    fun save(c: Context) = Engine.prefs(c).edit().putString(key(slot(c)),
        steps.joinToString(";") { "${it.t},${it.x},${it.y},${it.x2},${it.y2},${it.p}" }).apply()

    private fun jit(v: Int, j: Int) = if (j <= 0) v else (v + Random.nextInt(-j, j + 1)).coerceAtLeast(0)
    private fun sec(ms: Double) = java.lang.String.format(java.util.Locale.US, "%.3f", ms / 1000.0)

    // satu langkah -> baris perintah shell (jitter = goyang titik biar kayak jari asli)
    private fun line(s: Step, ic: String, j: Int, sp: Float, tapIntervalMs: Int): String {
        val x = jit(s.x, j); val y = jit(s.y, j)
        val d = (s.p / sp).toInt().coerceAtLeast(30)
        return when (s.t) {
            "TAP" -> "$ic tap $x $y"
            "DOUBLE" -> "$ic tap $x $y\nsleep ${sec(s.p / sp.toDouble())}\n$ic tap $x $y"
            "MULTI" -> List(s.p.coerceIn(2, 10)) { "$ic tap $x $y" }
                .joinToString("\nsleep ${sec(tapIntervalMs / sp.toDouble())}\n")
            "TAHAN" -> "$ic swipe $x $y $x $y $d"
            "GESER", "DRAG" -> "$ic swipe $x $y ${jit(s.x2, j)} ${jit(s.y2, j)} $d"
            "SPAM", "FLICKER" -> {
                // Stable sequential taps: use the slot's configurable FLICKER interval.
                val n = if (s.t == "FLICKER") s.p.coerceIn(1, 250) else s.p.coerceIn(1, 50)
                List(n) { "$ic tap ${jit(s.x, j)} ${jit(s.y, j)}" }
                    .joinToString("\nsleep ${sec(tapIntervalMs / sp.toDouble())}\n")
            }
            "TUNGGU" -> "sleep ${sec(s.p / sp.toDouble())}"
            else -> "sleep ${sec(s.p / sp.toDouble())}"
        }
    }

    // satu putaran penuh = SATU proses shell (bukan satu proses per langkah)
    private fun script(list: List<Step>, ic: String, j: Int, sp: Float, gap: Int, tapIntervalMs: Int): String {
        val g = if (gap > 0) "\nsleep ${sec(gap / sp.toDouble())}" else ""
        return "{\n" + list.joinToString("\n") { line(it, ic, j, sp, tapIntervalMs) + g } + "\n} >/dev/null 2>&1"
    }

    private fun pauseMacro(ms: Long, my: Int): Boolean {
        var remaining = ms.coerceAtLeast(0L)
        try {
            while (remaining > 0L && running && gen == my) {
                val slice = minOf(remaining, 40L)
                Thread.sleep(slice)
                remaining -= slice
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return false
        }
        return running && gen == my
    }

    private fun runTouchStep(
        service: TouchControlAccessibilityService,
        step: Step,
        index: Int,
        my: Int,
        jitter: Int,
        speed: Float,
        tapIntervalMs: Int,
        swipeCurvePercent: Int
    ): Boolean {
        val x = jit(step.x, jitter)
        val y = jit(step.y, jitter)
        val delay = { ms: Int -> (ms / speed).toLong().coerceAtLeast(1L) }
        return when (step.t) {
            "TAP" -> service.tapBlocking(x, y)
            "DOUBLE" -> service.tapBlocking(x, y) && pauseMacro(delay(step.p), my) && service.tapBlocking(x, y)
            "MULTI" -> {
                val count = step.p.coerceIn(2, 10)
                var ok = true
                repeat(count) { n ->
                    if (ok && running && gen == my) {
                        ok = service.tapBlocking(x, y)
                        if (ok && n < count - 1) ok = pauseMacro(delay(tapIntervalMs), my)
                    }
                }
                ok
            }
            "TAHAN" -> service.holdBlocking("macro_${my}_$index", x, y, x, y, delay(step.p).toInt().coerceIn(80, 8_000))
            "GESER" -> service.swipeBlocking(
                x, y, jit(step.x2, jitter), jit(step.y2, jitter),
                delay(step.p).toInt().coerceIn(80, 8_000),
                swipeCurvePercent
            )
            "DRAG" -> service.dragBlocking(
                x, y, jit(step.x2, jitter), jit(step.y2, jitter),
                delay(step.p).toInt().coerceIn(80, 8_000),
                swipeCurvePercent
            )
            "SPAM", "FLICKER" -> {
                val count = if (step.t == "FLICKER") step.p.coerceIn(1, 250) else step.p.coerceIn(1, 50)
                var ok = true
                repeat(count) { n ->
                    if (ok && running && gen == my) {
                        ok = service.tapBlocking(jit(step.x, jitter), jit(step.y, jitter))
                        if (ok && n < count - 1) ok = pauseMacro(delay(tapIntervalMs), my)
                    }
                }
                ok
            }
            "TUNGGU" -> pauseMacro(delay(step.p), my)
            else -> false
        }
    }

    // Macro uses Accessibility gestures for touch-first games; Shizuku shell remains a fallback.
    fun start(c: Context, tuning: MacroTuning? = null) {
        if (running) return
        if (steps.isEmpty()) {
            Engine.say("Makro slot ${slot(c)} masih kosong. Tambah blok TAP/SWIPE/DRAG lalu simpan dulu.")
            return
        }
        val touchService = TouchControlAccessibilityService.current
        val useTouch = touchService != null
        if (!useTouch && !Engine.ready()) {
            val enabled = TouchControlAccessibilityService.isEnabled(c)
            Engine.say(if (enabled) {
                "TOUCH ENGINE sudah diaktifkan tetapi belum tersambung. Buka Setelan Aksesibilitas, matikan lalu aktifkan kembali layanan Kosmik TurboX."
            } else {
                "TOUCH ENGINE belum aktif. Aktifkan Kosmik TurboX • Game Touch Controls di Setelan Aksesibilitas Android."
            })
            TouchControlAccessibilityService.openSettings(c)
            return
        }
        if (steps.size > 120) { Engine.say("Racikan terlalu panjang • batas 120 langkah per slot"); return }
        val screen = try { c.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds } catch (_: Throwable) { null }
        if (screen != null) {
            val invalid = steps.indexOfFirst { step ->
                when (step.t) {
                    "TUNGGU" -> false
                    "TAP", "DOUBLE", "MULTI", "SPAM", "FLICKER", "TAHAN" -> step.x !in 0 until screen.width() || step.y !in 0 until screen.height()
                    "GESER", "DRAG" -> step.x !in 0 until screen.width() || step.y !in 0 until screen.height() ||
                        step.x2 !in 0 until screen.width() || step.y2 !in 0 until screen.height()
                    else -> true
                }
            }
            if (invalid >= 0) {
                Engine.say("Langkah ${invalid + 1} di luar layar / jenis aksi tidak dikenal • edit koordinat dulu")
                return
            }
        }
        val pr = Engine.prefs(c)
        val loops = pr.getInt("mk_loop", 1).coerceIn(0, 1000)
        val gap = (tuning?.gapMs ?: pr.getInt("mk_gap", 100)).coerceIn(0, 10000)
        val speed = (tuning?.speed ?: pr.getFloat("mk_speed", 1f)).coerceIn(0.25f, 4f)
        val jitter = pr.getInt("mk_jit", 0)
        val delay = pr.getInt("mk_delay", 0)
        val tapIntervalMs = (tuning?.flickerMs ?: pr.getInt("mk_tap_interval", 80)).coerceIn(0, 3000)
        val swipeCurvePercent = (tuning?.swipeCurvePercent ?: pr.getInt("mk_swipe_curve", 0)).coerceIn(-35, 35)
        val list = steps.toList()
        val my = ++gen
        running = true
        Engine.say(if (useTouch) "Makro jalan • TOUCH ENGINE ▶" else "Makro jalan • SHIZUKU ▶")
        thread(name = "KosmikMacro-$my") {
            var i = 0
            var failed = false
            var failureStep = 0
            if (delay > 0) {
                var left = delay
                while (left > 0 && running && gen == my) {
                    Engine.say("Makro mulai dalam ${left}s ...")
                    if (!pauseMacro(1000L, my)) break
                    left--
                }
            }
            while (running && gen == my && (loops == 0 || i < loops)) {
                Engine.say("Makro jalan ▶ putaran ${i + 1}" + if (loops > 0) "/$loops" else "")
                if (touchService != null) {
                    for ((index, step) in list.withIndex()) {
                        if (!running || gen != my) break
                        val ok = runTouchStep(touchService, step, index, my, jitter, speed, tapIntervalMs, swipeCurvePercent)
                        if (!ok) {
                            failed = true
                            failureStep = index + 1
                            break
                        }
                        if (gap > 0 && step.t != "TUNGGU" && !pauseMacro((gap / speed).toLong(), my)) break
                    }
                } else {
                    val sup = Engine.sh("cmd input 2>&1 | grep -ci swipe").trim().toIntOrNull() ?: 0
                    val ic = if (sup > 0) "cmd input" else "input"
                    val process = Engine.proc(script(list, ic, jitter, speed, gap, tapIntervalMs))
                    proc = process
                    if (process == null) {
                        failed = true
                        failureStep = 0
                    } else {
                        val exitCode = try { process.waitFor() } catch (_: Throwable) { -1 }
                        if (exitCode != 0 && running && gen == my) {
                            failed = true
                            failureStep = 0
                        }
                    }
                    proc = null
                }
                if (failed) break
                i++
            }
            if (gen == my) {
                proc = null
                running = false
                if (failed) {
                    Engine.say(if (failureStep > 0) "Makro berhenti di langkah $failureStep • cek TOUCH ENGINE atau kalibrasi titik" else "Makro gagal dijalankan • cek izin Shizuku / Touch Engine")
                } else {
                    Engine.say("Makro selesai ■ ($i putaran)")
                }
            }
        }
    }

    fun stop() {
        running = false; gen++
        PcMacroRunner.stop()
        TouchControlAccessibilityService.current?.releaseAll()
        try { proc?.destroyForcibly() } catch (_: Throwable) { try { proc?.destroy() } catch (_: Throwable) {} }
        proc = null
    }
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
    var slot by remember { mutableStateOf(Macro.slot(c)) }
    var speed by remember { mutableStateOf(Engine.prefs(c).getFloat("mk_speed", 1f)) }
    var jitter by remember { mutableStateOf(Engine.prefs(c).getInt("mk_jit", 0).toFloat()) }
    var delay by remember { mutableStateOf(Engine.prefs(c).getInt("mk_delay", 0).toFloat()) }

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
        if (Macro.steps.size >= 120) {
            Toast.makeText(c, "Maksimal 120 langkah per slot", Toast.LENGTH_SHORT).show()
            return
        }
        if (type == "GESER" || type == "DRAG") {
            val p0 = pend
            if (p0 == null) pend = sx to sy
            else { Macro.steps.add(Step(type, p0.first, p0.second, sx, sy, par.toInt())); pend = null; Macro.save(c) }
        } else { Macro.steps.add(Step(type, sx, sy, 0, 0, par.toInt())); Macro.save(c) }
    }

    Kartu("ULANGI • LOOP BLOCK") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ULANGI RACIKAN", color = TX, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
                Text(if (loops.toInt() == 0) "FOREVER • berjalan sampai tombol STOP" else "${loops.toInt()} PUTARAN • selesai otomatis", color = DIM, fontSize = 10.sp)
            }
            Tombol(if (loops.toInt() == 0) "∞ FOREVER" else "${loops.toInt()}x") {
                val cycle = listOf(1f, 5f, 10f, 25f, 0f)
                val idx = cycle.indexOf(loops).let { if (it < 0) 0 else it }
                loops = cycle[(idx + 1) % cycle.size]
            }
        }
        FlowRow {
            listOf("1x" to 1f, "5x" to 5f, "10x" to 10f, "25x" to 25f, "FOREVER" to 0f).forEach { (label, value) ->
                Tombol(label, loops == value) { loops = value }
            }
        }
        Text("Loop membungkus seluruh susunan block di bawah. FOREVER hanya berhenti saat kamu menekan STOP.", color = DIM, fontSize = 10.sp)
    }

    Kartu("BLOCK PALETTE • TAMBAH KOMPONEN") {
        Text("Pilih blok untuk diracik, lalu tap screenshot game atau isi koordinat. Setiap blok akan masuk ke urutan dan dieksekusi dari atas ke bawah.", color = TX, fontSize = 11.sp)
        FlowRow {
            MacroBlocks.definitions.forEach { def ->
                Button(
                    onClick = {
                        type = def.type
                        par = def.defaultValue.toFloat()
                        pend = null
                    },
                    modifier = Modifier.padding(end = 6.dp, bottom = 5.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(def.color),
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(def.title, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
                }
            }
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(Color(MacroBlocks.definition(type).color), RoundedCornerShape(3.dp)))
            Spacer(Modifier.width(7.dp))
            Text("BLOCK AKTIF • ${MacroBlocks.definition(type).title}", color = SILVER, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
        }
        Text(MacroBlocks.description(type), color = DIM, fontSize = 10.sp)
        val touchReady = TouchControlAccessibilityService.current != null
        val shellReady = Engine.ready()
        Text(
            "ENGINE • TOUCH ${if (touchReady) "SIAP ✓" else "OFF"} • SHIZUKU ${if (shellReady) "SIAP ✓" else "OFF"}",
            color = if (touchReady || shellReady) SILVER else Color(0xFFFFA0A0),
            fontSize = 9.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
        )
        Button(
            onClick = {
                if (TouchControlAccessibilityService.current == null) {
                    TouchControlAccessibilityService.openSettings(c)
                    Toast.makeText(c, "Aktifkan Kosmik TurboX Touch Controls di Aksesibilitas, lalu kembali ke game.", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(c, "Touch Engine aktif. Kamu bisa tes TAP dan DRAG dari editor tombol M.", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B2D1B)),
            contentPadding = PaddingValues(vertical = 7.dp)
        ) {
            Text(if (touchReady) "TOUCH ENGINE SIAP • TES INPUT" else "AKTIFKAN TOUCH ENGINE", fontSize = 10.sp)
        }
    }

    Kartu("Makro Membantu • Gambar") {
        FlowRow {
            Tombol("Dari galeri") { pick.launch("image/*") }
            Tombol("Screenshot terakhir") { loadShot() }
            Tombol(if (cropMode) "Mode: CROP" else "Mode: TITIK", cropMode) { cropMode = !cropMode; d0 = null; d1 = null }
        }
        Text("Cara pakai: tekan SHOT saat game terbuka atau pilih gambar dari galeri. Pilih block, lalu tap titik pada screenshot. Untuk GESER, tap titik awal lalu titik akhir. Atur durasi/jumlah, susun block, lalu tekan SIMPAN. Setiap slot menyimpan urutannya sendiri; jalankan hanya setelah posisi titik diperiksa.", color = TX, fontSize = 11.sp)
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
                        if (s.t == "GESER" || s.t == "DRAG") drawLine(Color.White, o, Offset(px(s.x2), py(s.y2)), 4f)
                        drawCircle(Color(0xFF21180B), 22f, o); drawCircle(Color.White, 22f, o, style = Stroke(3f))
                    }
                }
                pend?.let { drawCircle(Color.White, 16f, Offset(px(it.first), py(it.second))) }
                val a = d0; val e = d1
                if (cropMode && a != null && e != null)
                    drawRect(Color.White, Offset(minOf(a.x, e.x), minOf(a.y, e.y)),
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

    Kartu("RACIK BLOCK • PARAMETER AKSI") {
        val def = MacroBlocks.definition(type)
        Text("${def.title} • ${def.help}", color = TX, fontSize = 11.sp)
        if (type != "TAP") {
            val lab = when (type) { "DOUBLE" -> "Jeda ketuk kedua"; "MULTI" -> "Jumlah ketukan"; "TAHAN" -> "Lama tahan"; "GESER" -> "Durasi swipe"; "DRAG" -> "Durasi drag"; "SPAM" -> "Jumlah tap"; "FLICKER" -> "Jumlah flicker"; else -> "Lama tunggu" }
            Text("$lab: ${par.toInt()}" + if (type in setOf("MULTI", "SPAM", "FLICKER")) " kali" else " ms", color = SILVER, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Slider(par, { par = it }, valueRange = when (type) { "DOUBLE" -> 40f..2000f; "MULTI" -> 2f..10f; "TAHAN" -> 100f..8000f; "GESER", "DRAG" -> 100f..8000f; "SPAM" -> 1f..50f; "FLICKER" -> 1f..250f; else -> 50f..10000f })
        }
        if (type == "TUNGGU") Tombol("＋ TAMBAH BLOCK JEDA", true) { add(0, 0) }
        else Text(if (type == "GESER" || type == "DRAG") "Di screenshot: tap titik awal, lalu titik akhir. DRAG mengirim satu sentuhan turun → bergerak → terangkat." else "Di screenshot: tap titik tujuan. Setelah block masuk ke urutan, kamu bisa pindah, duplikat, atau hapus.", color = DIM, fontSize = 10.sp)
    }

    Kartu("Slot Makro • simpan sampai 3 racikan") {
        FlowRow { (1..3).forEach { n -> Tombol("Slot $n", slot == n) { slot = n; Macro.setSlot(c, n); pend = null } } }
    }

    Kartu("ASISTEN TRIGGER • tombol cepat") {
        Text("Atur nama tombol dan slot racikan. Tombol ini akan muncul langsung di panel swipe.", color = TX, fontSize = 11.sp)
        (1..3).forEach { n ->
            var label by remember(n) { mutableStateOf(Engine.prefs(c).getString("trigger_${n}_name", "TRIGGER $n") ?: "TRIGGER $n") }
            var target by remember(n) { mutableStateOf(Engine.prefs(c).getInt("trigger_${n}_slot", n).coerceIn(1, 3)) }
            OutlinedTextField(
                value = label,
                onValueChange = { label = it.take(12); Engine.prefs(c).edit().putString("trigger_${n}_name", label).apply() },
                label = { Text("Nama tombol $n") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow {
                (1..3).forEach { s ->
                    Tombol("Jalankan Slot $s", target == s) {
                        target = s
                        Engine.prefs(c).edit().putInt("trigger_${n}_slot", s).apply()
                    }
                }
            }
        }
        Tombol("Terapkan Trigger ke Panel", true) {
            if (Settings.canDrawOverlays(c)) {
                c.startForegroundService(Intent(c, FloatingService::class.java).setAction(FloatingService.ACTION_REBUILD))
                Engine.say("Nama dan slot trigger diterapkan ke panel")
            } else Toast.makeText(c, "Aktifkan izin tampil di atas aplikasi dulu", Toast.LENGTH_LONG).show()
        }
        Text("Ketuk tombol trigger di floating panel untuk menjalankan slot yang dipilih. Pastikan Shizuku aktif.", color = DIM, fontSize = 10.sp)
    }

    Kartu("URUTAN BLOCK • ${Macro.steps.size}/120 • SLOT $slot") {
        if (Macro.steps.isEmpty()) Text("Belum ada block. Pilih komponen, tap screenshot, lalu block akan tersusun di sini.", color = DIM, fontSize = 11.sp)
        Macro.steps.forEachIndexed { i, step ->
            val def = MacroBlocks.definition(step.t)
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(def.color).copy(alpha = 0.22f))
            ) {
                Row(Modifier.fillMaxWidth().padding(9.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Box(Modifier.size(width = 5.dp, height = 42.dp).background(Color(def.color), RoundedCornerShape(4.dp)))
                    Column(Modifier.weight(1f).padding(start = 9.dp)) {
                        Text("${i + 1}. ${def.title}", color = TX, fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black)
                        Text(MacroBlocks.detail(step), color = DIM, fontSize = 9.sp)
                    }
                    Column {
                        Text("↑", color = TX, modifier = Modifier.clickable {
                            if (i > 0) { val item = Macro.steps.removeAt(i); Macro.steps.add(i - 1, item); Macro.save(c) }
                        }.padding(horizontal = 7.dp, vertical = 2.dp))
                        Text("↓", color = TX, modifier = Modifier.clickable {
                            if (i < Macro.steps.lastIndex) { val item = Macro.steps.removeAt(i); Macro.steps.add(i + 1, item); Macro.save(c) }
                        }.padding(horizontal = 7.dp, vertical = 2.dp))
                    }
                    Column {
                        Text("⧉", color = SILVER, modifier = Modifier.clickable {
                            if (Macro.steps.size < 120) { Macro.steps.add(i + 1, Step(step.t, step.x, step.y, step.x2, step.y2, step.p)); Macro.save(c) }
                        }.padding(horizontal = 7.dp, vertical = 2.dp))
                        Text("×", color = Color(0xFFFF9A9A), modifier = Modifier.clickable {
                            Macro.steps.removeAt(i); Macro.save(c)
                        }.padding(horizontal = 7.dp, vertical = 2.dp))
                    }
                }
            }
        }
        if (Macro.steps.isNotEmpty()) FlowRow {
            Tombol("Hapus terakhir") { Macro.steps.removeAt(Macro.steps.lastIndex); Macro.save(c) }
            Tombol("Kosongin semua") { Macro.steps.clear(); Macro.save(c) }
        }
    }

    Kartu("Jalankan Makro • slot $slot") {
        Text("Ulang: " + if (loops.toInt() == 0) "terus sampai Stop" else "${loops.toInt()}x", color = TX, fontSize = 13.sp)
        Slider(loops, { loops = it }, valueRange = 0f..50f, steps = 49)
        Text("Jeda antar langkah: ${gap.toInt()} ms", color = TX, fontSize = 13.sp)
        Slider(gap, { gap = it }, valueRange = 0f..1000f)
        Text("Kecepatan: ${"%.1f".format(speed)}x (jeda & durasi dibagi segini)", color = TX, fontSize = 13.sp)
        Slider(speed, { speed = it }, valueRange = 0.5f..3f)
        Text("Goyang titik (anti kaku): ${jitter.toInt()} px", color = TX, fontSize = 13.sp)
        Slider(jitter, { jitter = it }, valueRange = 0f..30f)
        Text("Mulai setelah: ${delay.toInt()} detik", color = TX, fontSize = 13.sp)
        Slider(delay, { delay = it }, valueRange = 0f..10f, steps = 9)
        FlowRow {
            Tombol("Simpan ✓") {
                Macro.save(c)
                Engine.prefs(c).edit().putInt("mk_loop", loops.toInt()).putInt("mk_gap", gap.toInt())
                    .putFloat("mk_speed", speed).putInt("mk_jit", jitter.toInt()).putInt("mk_delay", delay.toInt()).apply()
                Toast.makeText(c, "Slot $slot tersimpan • ${Macro.steps.size} block", Toast.LENGTH_SHORT).show()
            }
            Tombol("Jalankan ▶", true) {
                Engine.prefs(c).edit().putInt("mk_loop", loops.toInt()).putInt("mk_gap", gap.toInt())
                    .putFloat("mk_speed", speed).putInt("mk_jit", jitter.toInt()).putInt("mk_delay", delay.toInt()).apply()
                Macro.start(c)
            }
            Tombol("Stop") { Macro.stop(); Engine.say("Makro dihentikan ■") }
        }
    }
}
