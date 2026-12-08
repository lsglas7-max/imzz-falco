package com.imzyy.kosmikturbox

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import rikka.shizuku.Shizuku
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity

val BG = Color(0xFF050506); val CARD = Color(0xFF141416); val SILVER = Color(0xFFE6E8EC)
val INK = Color(0xFF0B0B0D); val TX = Color(0xFFF2F3F5)

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = 0xFF050506.toInt(); window.navigationBarColor = 0xFF050506.toInt()
        setContent { App() }
    }
}

@Composable fun App() {
    MaterialTheme(colorScheme = darkColorScheme(primary = SILVER, onPrimary = INK, secondary = STEEL,
        background = BG, surface = CARD, onSurface = TX, surfaceVariant = Color(0xFF3A3C41))) {
        val c = androidx.compose.ui.platform.LocalContext.current
        val accountStore = remember { AccountStore(c) }
        var activeAccount by remember { mutableStateOf<KosmikAccount?>(null) }
        var startupReady by remember { mutableStateOf(false) }
        var authNotice by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(accountStore) {
            // Local account mode: restore the saved session without contacting any cloud service.
            activeAccount = accountStore.currentUser()
            startupReady = true
        }
        if (!startupReady) {
            Box(Modifier.fillMaxSize().background(BG), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("KOSMIK TURBOX", color = TX, fontSize = 21.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(12.dp))
                    CircularProgressIndicator(color = SILVER, strokeWidth = 2.dp)
                    Spacer(Modifier.height(8.dp))
                    Text("Memuat sesi akun lokal…", color = DIM, fontSize = 10.sp)
                }
            }
        } else if (activeAccount == null) {
            AuthGate(accountStore, authNotice) { activeAccount = it; authNotice = null }
        } else {
            val user = activeAccount!!
            if (!user.isOwner && user.diamonds < 80) {
                DiamondAccessGate(user, accountStore, { activeAccount = it }, {
                    accountStore.logout()
                    c.stopService(Intent(c, FloatingService::class.java))
                    activeAccount = null
                })
            } else {
                AppMain(user, accountStore) {
                    accountStore.logout()
                    c.stopService(Intent(c, FloatingService::class.java))
                    activeAccount = null
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun AppMain(initialUser: KosmikAccount, accountStore: AccountStore, onLogout: () -> Unit) {
    val c = androidx.compose.ui.platform.LocalContext.current
    var currentUser by remember(initialUser.username) { mutableStateOf(accountStore.getAccount(initialUser.username) ?: initialUser) }
    var ownerMenuOpen by remember { mutableStateOf(false) }
    val refreshAccount: () -> Unit = {
        accountStore.getAccount(initialUser.username)?.let { currentUser = it }
    }
    KosmikAppContext.app = c.applicationContext
    var tab by remember { mutableStateOf((c as? android.app.Activity)?.intent?.getIntExtra("tab", 0) ?: 0) }
    var toolsSection by remember { mutableStateOf((c as? android.app.Activity)?.intent?.getStringExtra("tools_section") ?: "helper") }
    var ok by remember { mutableStateOf(Engine.ready()) }
    var pkg by remember { mutableStateOf(Engine.pkg(c)) }
    var brand by remember { mutableStateOf(Engine.brand(c)) }
    var modeSel by remember {
        val savedGame = Engine.pkg(c)
        val key = if (savedGame.isBlank()) "mode" else "mode_$savedGame"
        mutableStateOf(Engine.prefs(c).getInt(key, Engine.prefs(c).getInt("mode", 1)).coerceIn(0, Engine.modes.lastIndex))
    }
    var grafSel by remember { mutableStateOf("Standar") }
    var fontIdx by remember { mutableStateOf(Fonts.idx(c)) }
    var dockH by remember { mutableStateOf(0) }
    val tg = remember { mutableStateMapOf<String, Boolean>() }
    val dockDp = with(LocalDensity.current) { dockH.toDp() }
    val scroll = rememberScrollState()
    LaunchedEffect(tab) { scroll.scrollTo(0) }
    DisposableEffect(Unit) {
        val l = Shizuku.OnRequestPermissionResultListener { _, r -> ok = r == android.content.pm.PackageManager.PERMISSION_GRANTED }
        try { Shizuku.addRequestPermissionResultListener(l) } catch (_: Throwable) {}
        onDispose { try { Shizuku.removeRequestPermissionResultListener(l) } catch (_: Throwable) {} }
    }
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var accIdx by remember { mutableStateOf(Engine.prefs(c).getInt("rog_accent", 0).coerceIn(0, ROG_ACCENTS.lastIndex)) }
    val shizukuClick: () -> Unit = {
        try {
            if (!Shizuku.pingBinder()) Toast.makeText(c, "Buka app Shizuku & start dulu, bro", Toast.LENGTH_LONG).show()
            else if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(7)
            else ok = true
        } catch (e: Throwable) { Toast.makeText(c, "Shizuku nggak kedeteksi", Toast.LENGTH_SHORT).show() }
    }
    val floatClick: () -> Unit = {
        if (!Settings.canDrawOverlays(c)) {
            c.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")))
            Toast.makeText(c, "Izinkan tampil di atas aplikasi, lalu tekan FLOAT lagi.", Toast.LENGTH_LONG).show()
        } else {
            c.startForegroundService(Intent(c, FloatingService::class.java).setAction(FloatingService.ACTION_OPEN_PANEL))
        }
    }
    val filesClick: () -> Unit = {
        toolsSection = "files"
        tab = 6
    }
    val modeClick: (Int) -> Unit = { i ->
        modeSel = i
        val editor = Engine.prefs(c).edit().putInt("mode", i)
        if (pkg.isNotBlank()) editor.putInt("mode_$pkg", i)
        editor.apply()
        Engine.applyMode(c, Engine.modes[i])
    }
    val optClick: (Opt) -> Unit = { o ->
        when (o.id) {
            "ram" -> Engine.ram(c, false)
            "ramx" -> Engine.ram(c, true)
            "cache" -> Engine.cache()
            "cool" -> Engine.pendingin(c)
            "net" -> { val v = tg["net"] != true; tg["net"] = v; Engine.net(v) }
            "dnd" -> { val v = tg["dnd"] != true; tg["dnd"] = v; Engine.dnd(v) }
            else -> Engine.opsiHp(c)
        }
    }
    val page: @Composable (Int) -> Unit = { t ->
        Column {
            if (ownerMenuOpen) {
                OwnerConsole(currentUser, accountStore, onBack = { ownerMenuOpen = false }, onRefresh = { refreshAccount() })
            } else when (t) {
                                0 -> {
                                    AccountHomeCard(currentUser, accountStore,
                                        onUpdate = { currentUser = it },
                                        onLogout = onLogout,
                                        onOwnerMenu = { ownerMenuOpen = true })
                                    val selectedGameTitle = remember(pkg) {
                                        if (pkg.isBlank()) "Belum ada game" else try {
                                            c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
                                        } catch (_: Throwable) { pkg.substringAfterLast('.') }
                                    }
                                    KosmikCommandDeck(
                                        gameTitle = selectedGameTitle,
                                        packageName = pkg,
                                        performanceMode = Engine.modes[modeSel.coerceIn(0, Engine.modes.lastIndex)].nama,
                                        shizukuReady = ok,
                                        onOpenGame = { tab = 1 },
                                        onOpenGraphics = { tab = 2 },
                                        onOpenMacro = { tab = 3 },
                                        onOpenAssistant = { tab = 6; toolsSection = "helper" },
                                        onOpenMenyala = { tab = 5 },
                                        onOpenAudio = { tab = 6; toolsSection = "audio" },
                                        onOpenFps = { tab = 6; toolsSection = "fps" },
                                        onOpenFiles = { tab = 6; toolsSection = "files" },
                                        onFloat = floatClick,
                                        onBoost = { Engine.semua(c) { tg["net"] = true; tg["dnd"] = true } }
                                    )
                                    Kartu("Shizuku") {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.size(10.dp).background(if (ok) Color(0xFF3DFFA2) else Color(0xFFFF5C7A), CircleShape))
                                            Spacer(Modifier.width(10.dp))
                                            Text(if (ok) "Aktif • siap tempur" else "Belum aktif • start Shizuku dulu", color = TX, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        Tombol(if (ok) "Cek ulang" else "Aktifkan Shizuku", ok) { shizukuClick() }
                                    }
                                    Kartu("HP Kamu") {
                                        Text(Build.MANUFACTURER.uppercase(), color = TX, fontWeight = FontWeight.Black, fontSize = 20.sp)
                                        Text("${Build.MODEL} • Android ${Build.VERSION.RELEASE}", color = DIM, fontSize = 11.sp)
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow {
                                            Tombol("Samsung", brand == "samsung") { brand = "samsung"; Engine.prefs(c).edit().putString("brand", "samsung").apply() }
                                            Tombol("HP Lain", brand == "lain") { brand = "lain"; Engine.prefs(c).edit().putString("brand", "lain").apply() }
                                            Tombol("Auto") { Engine.prefs(c).edit().putString("brand", "auto").apply(); brand = Engine.brand(c) }
                                            Tombol("Terapkan") { Engine.opsiHp(c) }
                                        }
                                    }
                                    Kartu("Font") {
                                        FlowRow {
                                            Fonts.names.forEachIndexed { i, n ->
                                                Tombol(n, fontIdx == i, Fonts.style(i)) { fontIdx = i; Engine.prefs(c).edit().putInt("font", i).apply() }
                                            }
                                        }
                                    }
                                    Kartu("Optimize") {
                                        OptAllBar { Engine.semua(c) { tg["net"] = true; tg["dnd"] = true } }
                                        Spacer(Modifier.height(12.dp))
                                        FlowRow {
                                            Engine.opts.forEach { o ->
                                                OptBtn(o, tg[o.id] == true) { optClick(o) }
                                            }
                                        }
                                        Text("Tahan ikon RAM di panel swipe buat bersih dalam. Optimize bisa semua sekaligus atau satu-satu.", color = DIM, fontSize = 11.sp)
                                    }
                                    Row(Modifier.fillMaxWidth()) {
                                        Tile("FLOAT", "Panel swipe Game Turbo", Modifier.weight(1f), "float") { floatClick() }
                                        Tile("FILE", "Buka File Center", Modifier.weight(1f), "file") { filesClick() }
                                    }
                                    Kartu("Panel Swipe • ukuran & gesture") {
                                        var panelWidth by remember { mutableStateOf(Engine.prefs(c).getInt("panel_width_dp", 216).coerceIn(200, 220).toFloat()) }
                                        var handleWidth by remember { mutableStateOf(Engine.prefs(c).getInt("handle_width_dp", 32).toFloat()) }
                                        var swipePower by remember { mutableStateOf(Engine.prefs(c).getInt("swipe_threshold_dp", 14).toFloat()) }
                                        var tapAction by remember { mutableStateOf(Engine.prefs(c).getString("handle_tap_action", "toggle") ?: "toggle") }
                                        var swipeClose by remember { mutableStateOf(Engine.prefs(c).getBoolean("swipe_to_close", true)) }
                                        Text("Lebar panel: ${panelWidth.toInt()} dp", color = TX, fontSize = 12.sp)
                                        Slider(panelWidth, { panelWidth = it }, valueRange = 200f..220f, steps = 3)
                                        Text("Lebar area swipe: ${handleWidth.toInt()} dp", color = TX, fontSize = 12.sp)
                                        Slider(handleWidth, { handleWidth = it }, valueRange = 24f..48f, steps = 5)
                                        Text("Sensitivitas swipe: ${swipePower.toInt()} dp (lebih kecil = lebih sensitif)", color = TX, fontSize = 12.sp)
                                        Slider(swipePower, { swipePower = it }, valueRange = 8f..36f, steps = 6)
                                        Text("Aksi ketuk handle", color = TX, fontSize = 12.sp)
                                        FlowRow {
                                            Tombol("Buka/tutup", tapAction == "toggle") { tapAction = "toggle" }
                                            Tombol("Buka saja", tapAction == "open") { tapAction = "open" }
                                            Tombol("Nonaktif", tapAction == "none") { tapAction = "none" }
                                        }
                                        Tombol("Geser keluar untuk tutup", swipeClose) { swipeClose = !swipeClose }
                                        Tombol("Simpan & Terapkan Panel", true) {
                                            Engine.prefs(c).edit()
                                                .putInt("panel_width_dp", panelWidth.toInt().coerceIn(200, 220))
                                                .putInt("handle_width_dp", handleWidth.toInt())
                                                .putInt("swipe_threshold_dp", swipePower.toInt())
                                                .putString("handle_tap_action", tapAction)
                                                .putBoolean("swipe_to_close", swipeClose).apply()
                                            if (Settings.canDrawOverlays(c)) {
                                                c.startForegroundService(Intent(c, FloatingService::class.java).setAction(FloatingService.ACTION_REBUILD))
                                                Toast.makeText(c, "Pengaturan panel diterapkan", Toast.LENGTH_SHORT).show()
                                            } else Toast.makeText(c, "Aktifkan izin tampil di atas aplikasi dulu", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                    Kartu("Mode Performa" + if (pkg.isNotBlank()) " • $pkg" else " • pilih game dulu") {
                                        FlowRow { Engine.modes.forEachIndexed { i, m -> Tombol(m.nama, modeSel == i) { modeClick(i) } } }
                                    }
                                }
                    1 -> {
                        val games = remember {
                            val pm = c.packageManager
                            pm.getInstalledApplications(0).filter {
                                pm.getLaunchIntentForPackage(it.packageName) != null &&
                                Engine.isGamePackage(c, it.packageName)
                            }.map { pm.getApplicationLabel(it).toString() to it.packageName }.sortedBy { it.first }
                        }
                        var lvl by remember(pkg) { mutableStateOf(Engine.prefs(c).getInt("lv_$pkg", 2).toFloat()) }
                        Kartu("Game Terdeteksi (${games.size})") {
                            if (games.isEmpty()) Text("Belum ada game kedeteksi.", color = TX)
                            games.forEach { (n, p) ->
                                val gameIcon = remember(p) {
                                    try { c.packageManager.getApplicationIcon(p).toBitmap(96, 96).asImageBitmap() }
                                    catch (_: Throwable) { null }
                                }
                                Row(Modifier.fillMaxWidth().clickable {
                                    pkg = p
                                    val prefs = Engine.prefs(c)
                                    val restoredMode = prefs.getInt("mode_$p", prefs.getInt("mode", 1)).coerceIn(0, Engine.modes.lastIndex)
                                    modeSel = restoredMode
                                    prefs.edit().putString("pkg", p).apply()
                                    if (Engine.ready()) Engine.applyMode(c, Engine.modes[restoredMode])
                                    else Engine.say("Game dipilih. Profil ${Engine.modes[restoredMode].nama} tersimpan; aktifkan Shizuku untuk menerapkannya.")
                                }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (gameIcon != null) Image(gameIcon, contentDescription = "$n icon", modifier = Modifier.size(38.dp))
                                    else Box(Modifier.size(38.dp).background(CARD, CircleShape), contentAlignment = Alignment.Center) { Text("🎮") }
                                    Column(Modifier.weight(1f).padding(start = 9.dp)) {
                                        Text((if (p == pkg) "▶ " else "• ") + n, color = if (p == pkg) Color.White else STEEL, fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold)
                                        Text(p, color = DIM, fontSize = 9.sp)
                                    }
                                }
                            }
                        }
                        if (pkg.isNotBlank()) {
                            Kartu("PROFIL PER GAME • ${Engine.modes[modeSel.coerceIn(0, Engine.modes.lastIndex)].nama}") {
                                Text("Mode performa disimpan untuk game yang sedang dipilih. Game lain dapat memakai profil berbeda.", color = DIM, fontSize = 10.sp)
                                FlowRow {
                                    Engine.modes.forEachIndexed { i, mode ->
                                        Tombol(mode.nama, modeSel == i) { modeClick(i) }
                                    }
                                }
                            }
                            Kartu("Grafik Kotak: level ${lvl.toInt()} (0 = mati, 4 = paling kotak)") {
                                Slider(lvl, { lvl = it }, valueRange = 0f..4f, steps = 3)
                                Tombol("Terapkan ke game ini", true) { Engine.applyGraphicsLevel(c, lvl.toInt()) }
                            }
                        }
                    }
                    2 -> {
                        Kartu("Asli vs Kotak-kotak") { Compare() }
                        Kartu("Mode Grafik") {
                            FlowRow { listOf("Standar", "Bagus", "Bagus Banget").forEach { g -> Tombol(g, grafSel == g) { grafSel = g; Engine.grafik(c, g) } } }
                        }
                    }
                    3 -> if (!currentUser.isOwner && !accountStore.hasFeature(currentUser.username, FeatureIds.MACRO_ADVANCED)) {
                        Kartu("MACRO ADVANCED • 120 DIAMOND") {
                            Text("Buka pengaturan lanjutan mouse virtual: FLIKER, LICINNYA, FLASHER, VIRTUAL MOUSE SUPER FAST, dan KELICINAN. Pembelian satu kali untuk akun ini.", color = TX, fontSize = 12.sp)
                            Text("Saldo: ${currentUser.diamonds} 💎  •  Harga: ${accountStore.featurePrice(FeatureIds.MACRO_ADVANCED)} 💎", color = SILVER, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Tombol("BUKA MACRO ADVANCED • ${accountStore.featurePrice(FeatureIds.MACRO_ADVANCED)} 💎", false) {
                                val result = accountStore.unlockFeature(currentUser.username, FeatureIds.MACRO_ADVANCED)
                                if (result.account != null) currentUser = result.account
                                else Toast.makeText(c, result.error ?: "Pembelian gagal", Toast.LENGTH_LONG).show()
                            }
                        }
                    } else {
                        val names = listOf("FLIKER", "LICINNYA", "FLASHER", "VIRTUAL MOUSE SUPER FAST", "KELICINAN")
                        val def = mapOf("FLIKER" to 0.85f, "LICINNYA" to 1f, "FLASHER" to 0.9f, "VIRTUAL MOUSE SUPER FAST" to 1f, "KELICINAN" to 1f)
                        val v = remember { mutableStateMapOf<String, Float>().apply { names.forEach { n -> put(n, Engine.prefs(c).getFloat("mk_$n", def[n]!!)) } } }
                        Kartu("Makro Mouse Virtual") {
                            names.forEach { n ->
                                Text("$n : ${"%.2f".format(v[n])}", color = TX, fontSize = 13.sp)
                                Slider(v[n]!!, { v[n] = it }, valueRange = 0f..2f)
                            }
                            Tombol("Simpan & Terapkan", true) {
                                Engine.prefs(c).edit().apply { names.forEach { putFloat("mk_$it", v[it]!!) } }.apply(); Engine.makro(c, v.toMap())
                            }
                        }
                    }
                    4 -> if (!currentUser.isOwner && !accountStore.hasFeature(currentUser.username, FeatureIds.MACRO_BANTU)) {
                        Kartu("MACRO BANTU • 90 DIAMOND") {
                            Text("Buka Builder Macro Bantu, trigger cepat, slot racikan, pengaturan jeda, kecepatan, dan pengelolaan langkah. Pembelian satu kali untuk akun ini.", color = TX, fontSize = 12.sp)
                            Text("Saldo: ${currentUser.diamonds} 💎  •  Harga: ${accountStore.featurePrice(FeatureIds.MACRO_BANTU)} 💎", color = SILVER, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Tombol("BUKA MACRO BANTU • ${accountStore.featurePrice(FeatureIds.MACRO_BANTU)} 💎", false) {
                                val result = accountStore.unlockFeature(currentUser.username, FeatureIds.MACRO_BANTU)
                                if (result.account != null) currentUser = result.account
                                else Toast.makeText(c, result.error ?: "Pembelian gagal", Toast.LENGTH_LONG).show()
                            }
                        }
                    } else Bantu()
                    5 -> MenyalaPage()
                    6 -> ToolsHub(toolsSection, { toolsSection = it }, currentUser, accountStore) { currentUser = it }
            }
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = SILVER, onPrimary = INK, secondary = STEEL,
        background = BG, surface = CARD, onSurface = TX, surfaceVariant = Color(0xFF3A3C41))) {
        CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.merge(Fonts.style(fontIdx))) {
            if (landscape) RogLandscape(
                tab = tab, setTab = { tab = it },
                shizukuOk = ok, onShizuku = shizukuClick,
                modeSel = modeSel, onMode = modeClick,
                tg = tg, onOpt = optClick, onAll = { Engine.semua(c) { tg["net"] = true; tg["dnd"] = true } },
                onFloat = floatClick,
                fontIdx = fontIdx, onFont = { fontIdx = (fontIdx + 1) % Fonts.names.size; Engine.prefs(c).edit().putInt("font", fontIdx).apply() },
                accIdx = accIdx, onAccent = { accIdx = (accIdx + 1) % ROG_ACCENTS.size; Engine.prefs(c).edit().putInt("rog_accent", accIdx).apply() },
                page = page
            ) else Box(Modifier.fillMaxSize()) {
                Aurora()
                Column(Modifier.fillMaxSize().padding(horizontal = 9.dp).verticalScroll(scroll)) {
                    Column(Modifier.padding(start = 6.dp, top = 12.dp, bottom = 8.dp)) {
                        Text("KOSMIK TURBOX", style = LocalTextStyle.current.copy(
                            brush = Brush.horizontalGradient(listOf(Color.White, Color(0xFFC9CDD3), Color(0xFF7F858E))), fontSize = 28.sp, fontWeight = FontWeight.Black))
                        Text("GAME TURBO • BY IMZYY LITE", color = DIM, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    }
                    Crossfade(tab, animationSpec = tween(260), label = "tab") { t -> page(t) }
                    Kartu("Log") { Text(Engine.log.value, color = TX, fontSize = 12.sp) }
                    Spacer(Modifier.height(dockDp + 8.dp))
                }
                Dock(tab, Modifier.align(Alignment.BottomCenter).onSizeChanged { dockH = it.height }) { tab = it }
            }
        }
    }
}

fun scene(w: Int, h: Int): Bitmap {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF15161A.toInt(), 0xFF8A8F98.toInt(), Shader.TileMode.CLAMP)
    cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
    p.color = 0xFFF2F3F5.toInt(); cv.drawCircle(w * .7f, h * .4f, h * .16f, p)
    p.color = 0xFF24262B.toInt(); val path = Path(); path.moveTo(0f, h.toFloat()); path.lineTo(0f, h * .7f)
    path.lineTo(w * .3f, h * .5f); path.lineTo(w * .55f, h * .72f); path.lineTo(w * .8f, h * .55f); path.lineTo(w.toFloat(), h * .7f)
    path.lineTo(w.toFloat(), h.toFloat()); path.close(); cv.drawPath(path, p)
    p.color = 0xFFD0D3D8.toInt(); p.strokeWidth = h / 90f
    for (i in 0..14) cv.drawLine(0f, h * .78f + i * h * .015f, w.toFloat(), h * .78f + i * h * .015f, p)
    return b
}

@Composable fun Compare() {
    val big = remember { scene(640, 360) }
    val small = remember { Bitmap.createScaledBitmap(big, 64, 36, false) }
    var pos by remember { mutableStateOf(0.5f) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(16f / 9f).pointerInput(Unit) {
        detectHorizontalDragGestures { ch, _ -> pos = (ch.position.x / size.width).coerceIn(0f, 1f) }
    }) {
        val x = size.width * pos; val sz = IntSize(size.width.toInt(), size.height.toInt())
        clipRect(0f, 0f, x, size.height) { drawImage(big.asImageBitmap(), dstSize = sz, filterQuality = FilterQuality.High) }
        clipRect(x, 0f, size.width, size.height) { drawImage(small.asImageBitmap(), dstSize = sz, filterQuality = FilterQuality.None) }
        drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 4f)
        drawCircle(Color.White, 18f, Offset(x, size.height / 2))
    }
    Text("◀ ASLI   |   KOTAK ▶  (geser)", color = TX, fontSize = 12.sp)
}
