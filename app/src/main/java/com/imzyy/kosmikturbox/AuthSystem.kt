package com.imzyy.kosmikturbox

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Process
import android.provider.Settings
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ACCOUNT_PREFS = "kosmik_accounts_v1528"
private const val OWNER_DIAMONDS = 999999

/** Local-only account model. Passwords are salted PBKDF2 hashes; plaintext is never persisted. */
data class KosmikAccount(
    val username: String,
    val role: String,
    val diamonds: Int,
    val expiresAt: Long,
    val photoPath: String,
    val createdAt: Long,
    val lastDailyClaim: String
) {
    val isOwner: Boolean get() = role == "OWNER"
    val isExpired: Boolean get() = !isOwner && expiresAt > 0L && System.currentTimeMillis() >= expiresAt
}

data class AccountActionResult(val account: KosmikAccount? = null, val error: String? = null)

class AccountStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(ACCOUNT_PREFS, Context.MODE_PRIVATE)

    private fun key(name: String) = name.trim().lowercase().replace(Regex("[^a-z0-9_.-]"), "")
    private fun accountNames(): MutableSet<String> = (prefs.getStringSet("account_names", emptySet()) ?: emptySet()).toMutableSet()
    fun hasOwner(): Boolean = allAccounts().any { it.isOwner }
    fun allAccounts(): List<KosmikAccount> = accountNames().mapNotNull { getAccount(it) }.sortedBy { it.username.lowercase() }
    fun getAccount(username: String): KosmikAccount? {
        val k = key(username)
        if (k.isBlank() || k !in accountNames()) return null
        return KosmikAccount(
            username = prefs.getString("u_${k}_username", username) ?: username,
            role = prefs.getString("u_${k}_role", "MEMBER") ?: "MEMBER",
            diamonds = prefs.getInt("u_${k}_diamonds", 0),
            expiresAt = prefs.getLong("u_${k}_expires", 0L),
            photoPath = prefs.getString("u_${k}_photo", "") ?: "",
            createdAt = prefs.getLong("u_${k}_created", 0L),
            lastDailyClaim = prefs.getString("u_${k}_daily", "") ?: ""
        )
    }
    fun currentUser(): KosmikAccount? {
        val username = prefs.getString("active_session", null) ?: return null
        val profile = getAccount(username) ?: return null
        if (profile.isExpired) { logout(); return null }
        return profile
    }
    fun logout() { prefs.edit().remove("active_session").apply() }

    private fun validCredentials(username: String, password: String): String? {
        val clean = username.trim()
        if (!clean.matches(Regex("[A-Za-z0-9_.-]{3,20}"))) return "Username harus 3–20 karakter: huruf, angka, titik, _ atau -."
        if (password.length < 8) return "Password minimal 8 karakter."
        return null
    }

    fun setupOwner(username: String, password: String): AccountActionResult {
        if (hasOwner()) return AccountActionResult(error = "Owner sudah pernah disiapkan pada perangkat ini.")
        validCredentials(username, password)?.let { return AccountActionResult(error = it) }
        val created = createAccount(username.trim(), password, "OWNER", OWNER_DIAMONDS, 0L)
        if (created.error == null) prefs.edit().putBoolean("owner_setup_complete", true).apply()
        return created
    }

    fun register(username: String, password: String): AccountActionResult {
        if (!hasOwner()) return AccountActionResult(error = "Siapkan akun Owner terlebih dahulu pada perangkat ini.")
        validCredentials(username, password)?.let { return AccountActionResult(error = it) }
        return createAccount(username.trim(), password, "MEMBER", 40, System.currentTimeMillis() + 60L * 24L * 60L * 60L * 1000L)
    }

    fun createMember(owner: KosmikAccount, username: String, password: String, durationDays: Int): AccountActionResult {
        if (!owner.isOwner) return AccountActionResult(error = "Hanya Owner yang dapat membuat akun.")
        validCredentials(username, password)?.let { return AccountActionResult(error = it) }
        val days = durationDays.coerceIn(1, 60)
        return createAccount(username.trim(), password, "MEMBER", 40,
            System.currentTimeMillis() + days.toLong() * 24L * 60L * 60L * 1000L)
    }

    private fun createAccount(username: String, password: String, role: String, diamonds: Int, expiresAt: Long): AccountActionResult {
        val k = key(username)
        if (k.isBlank()) return AccountActionResult(error = "Username tidak valid.")
        if (k in accountNames()) return AccountActionResult(error = "Username sudah digunakan.")
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = passwordHash(password, salt)
        val names = accountNames().apply { add(k) }
        prefs.edit()
            .putStringSet("account_names", names)
            .putString("u_${k}_username", username)
            .putString("u_${k}_role", role)
            .putInt("u_${k}_diamonds", diamonds)
            .putLong("u_${k}_expires", expiresAt)
            .putString("u_${k}_photo", "")
            .putLong("u_${k}_created", System.currentTimeMillis())
            .putString("u_${k}_daily", "")
            .putString("u_${k}_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("u_${k}_hash", Base64.encodeToString(hash, Base64.NO_WRAP))
            .putString("active_session", username)
            .apply()
        return AccountActionResult(getAccount(username))
    }

    fun login(username: String, password: String): AccountActionResult {
        val profile = getAccount(username.trim()) ?: return AccountActionResult(error = "Username atau password salah.")
        if (profile.isExpired) return AccountActionResult(error = "Masa aktif akun sudah habis. Hubungi Admin melalui WhatsApp.")
        val k = key(username)
        val salt = try { Base64.decode(prefs.getString("u_${k}_salt", "") ?: "", Base64.NO_WRAP) } catch (_: Throwable) { byteArrayOf() }
        val expected = try { Base64.decode(prefs.getString("u_${k}_hash", "") ?: "", Base64.NO_WRAP) } catch (_: Throwable) { byteArrayOf() }
        if (salt.isEmpty() || expected.isEmpty()) return AccountActionResult(error = "Data akun tidak lengkap. Minta Owner mengatur ulang akun.")
        val actual = passwordHash(password, salt)
        if (!MessageDigest.isEqual(expected, actual)) return AccountActionResult(error = "Username atau password salah.")
        prefs.edit().putString("active_session", profile.username).apply()
        return AccountActionResult(getAccount(profile.username))
    }

    fun resetMemberPassword(owner: KosmikAccount, username: String, newPassword: String): String? {
        if (!owner.isOwner) return "Hanya Owner yang dapat mengatur ulang password."
        if (newPassword.length < 8) return "Password minimal 8 karakter."
        val profile = getAccount(username) ?: return "Akun tidak ditemukan."
        if (profile.isOwner) return "Password Owner hanya dapat diganti melalui pengaturan akun Owner."
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = passwordHash(newPassword, salt)
        val k = key(username)
        prefs.edit().putString("u_${k}_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("u_${k}_hash", Base64.encodeToString(hash, Base64.NO_WRAP)).apply()
        return null
    }

    fun adjustDiamonds(owner: KosmikAccount, username: String, delta: Int): AccountActionResult {
        if (!owner.isOwner) return AccountActionResult(error = "Akses Owner diperlukan.")
        val profile = getAccount(username) ?: return AccountActionResult(error = "Akun tidak ditemukan.")
        if (profile.isOwner) return AccountActionResult(error = "Saldo Owner tidak perlu diubah.")
        val k = key(username)
        val newValue = (profile.diamonds + delta).coerceIn(0, 1_000_000)
        prefs.edit().putInt("u_${k}_diamonds", newValue).apply()
        return AccountActionResult(getAccount(username))
    }

    fun claimDaily(username: String): AccountActionResult {
        val profile = getAccount(username) ?: return AccountActionResult(error = "Akun tidak ditemukan.")
        if (profile.isOwner) return AccountActionResult(account = profile)
        val today = LocalDate.now().toString()
        if (profile.lastDailyClaim == today) return AccountActionResult(error = "Diamond harian sudah diklaim hari ini.")
        val k = key(username)
        prefs.edit().putString("u_${k}_daily", today).putInt("u_${k}_diamonds", (profile.diamonds + 40).coerceAtMost(1_000_000)).apply()
        return AccountActionResult(getAccount(username))
    }

    fun hasClaimedReward(username: String, rewardId: String, periodKey: String): Boolean {
        val k = key(username)
        return prefs.getString("u_${k}_reward_${key(rewardId)}", "") == periodKey
    }
    fun claimPlayReward(username: String, rewardId: String, periodKey: String, amount: Int): AccountActionResult {
        val profile = getAccount(username) ?: return AccountActionResult(error = "Akun tidak ditemukan.")
        if (profile.isOwner) return AccountActionResult(account = profile)
        if (hasClaimedReward(username, rewardId, periodKey)) return AccountActionResult(error = "Reward periode ini sudah diklaim.")
        val k = key(username)
        prefs.edit().putString("u_${k}_reward_${key(rewardId)}", periodKey)
            .putInt("u_${k}_diamonds", (profile.diamonds + amount).coerceAtMost(1_000_000)).apply()
        return AccountActionResult(getAccount(username))
    }

    fun savePhoto(username: String, uri: Uri): KosmikAccount? {
        if (getAccount(username) == null) return null
        return try {
            val folder = File(app.filesDir, "profile_photos").apply { mkdirs() }
            val target = File(folder, "${key(username)}.img")
            app.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                ?: return null
            val k = key(username)
            prefs.edit().putString("u_${k}_photo", target.absolutePath).apply()
            getAccount(username)
        } catch (_: Throwable) { null }
    }

    private fun passwordHash(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, 150_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
}

data class PlaytimeReward(
    val id: String,
    val title: String,
    val period: String,
    val rewardDiamonds: Int,
    val requiredMillis: Long,
    val periodKey: String,
    val startMillis: Long,
    val playedMillis: Long
) {
    val progress: Float get() = (playedMillis.toFloat() / requiredMillis.toFloat()).coerceIn(0f, 1f)
    val ready: Boolean get() = playedMillis >= requiredMillis
}

object GamePlaytimeRewards {
    fun hasUsageAccess(context: Context): Boolean = try {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Throwable) { false }

    fun openUsageSettings(context: Context) {
        try { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
    }

    fun rewards(context: Context): List<PlaytimeReward> {
        val now = ZonedDateTime.now()
        val dayStart = now.toLocalDate().atStartOfDay(now.zone)
        val weekStart = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(now.zone)
        val monthStart = YearMonth.from(now).atDay(1).atStartOfDay(now.zone)
        val yearStart = now.toLocalDate().withDayOfYear(1).atStartOfDay(now.zone)
        val specs = listOf(
            Triple("daily15", "15 menit hari ini", 15L * 60L * 1000L) to (5 to dayStart),
            Triple("daily60", "1 jam hari ini", 60L * 60L * 1000L) to (10 to dayStart),
            Triple("weekly", "5 jam minggu ini", 5L * 60L * 60L * 1000L) to (30 to weekStart),
            Triple("monthly", "20 jam bulan ini", 20L * 60L * 60L * 1000L) to (80 to monthStart),
            Triple("yearly", "100 jam tahun ini", 100L * 60L * 60L * 1000L) to (200 to yearStart)
        )
        val access = hasUsageAccess(context)
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val installedGamePackages = try {
            context.packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { Engine.isGamePackage(context, it.packageName) }.map { it.packageName }.toSet()
        } catch (_: Throwable) { emptySet() }
        return specs.map { (spec, amountAndStart) ->
            val (id, title, threshold) = spec
            val (amount, start) = amountAndStart
            val startMs = start.toInstant().toEpochMilli()
            val periodKey = when (id) {
                "daily15", "daily60" -> now.toLocalDate().toString()
                "weekly" -> "${now.get(java.time.temporal.WeekFields.ISO.weekBasedYear())}-W${now.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())}"
                "monthly" -> YearMonth.from(now).toString()
                else -> now.year.toString()
            }
            val played = if (access && installedGamePackages.isNotEmpty()) try {
                manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, now.toInstant().toEpochMilli())
                    .orEmpty().filter { it.packageName in installedGamePackages }.sumOf { it.totalTimeInForeground }
            } catch (_: Throwable) { 0L } else 0L
            PlaytimeReward(id, title, id.substringBefore("ly").uppercase(), amount, threshold, periodKey, startMs, played)
        }
    }
}

@Composable private fun CosmicBackdrop() {
    val transition = rememberInfiniteTransition(label = "cosmic")
    val drift by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Restart), label = "drift")
    val stars = remember { List(88) { Random(it * 31 + 7).nextFloat() to Random(it * 73 + 11).nextFloat() } }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF05050B), Color(0xFF0B1022), Color(0xFF08070E))))
        drawCircle(Brush.radialGradient(listOf(Color(0x663F58A8), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * .20f, size.height * .27f), radius = size.width * .72f), radius = size.width * .72f, center = androidx.compose.ui.geometry.Offset(size.width * .20f, size.height * .27f))
        drawCircle(Brush.radialGradient(listOf(Color(0x554A1F78), Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width * .86f, size.height * .68f), radius = size.width * .75f), radius = size.width * .75f, center = androidx.compose.ui.geometry.Offset(size.width * .86f, size.height * .68f))
        stars.forEachIndexed { i, pair ->
            val y = ((pair.second + drift * (0.025f + (i % 5) * .012f)) % 1f) * size.height
            val x = pair.first * size.width
            val alpha = .24f + ((i * 7) % 8) * .07f
            drawCircle(Color.White.copy(alpha = alpha), radius = if (i % 9 == 0) 2.1f else 1.0f, center = androidx.compose.ui.geometry.Offset(x, y))
        }
    }
}

@Composable private fun CosmicCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xCC202535), Color(0xCC10131E), Color(0xCC17131F))))
        .border(1.dp, Color(0x668A9BCE), RoundedCornerShape(24.dp)).padding(18.dp), content = content)
}

@Composable private fun CosmicAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(modifier.clip(RoundedCornerShape(15.dp))
        .background(if (enabled) Brush.horizontalGradient(listOf(Color(0xFF4A64B8), Color(0xFF9A4CC6), Color(0xFFE45B88))) else Brush.horizontalGradient(listOf(Color.DarkGray, Color(0xFF282832))))
        .clickable(enabled = enabled) { onClick() }.padding(horizontal = 16.dp, vertical = 13.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
    }
}

@Composable fun AuthGate(store: AccountStore, onAuthenticated: (KosmikAccount) -> Unit) {
    var screen by remember { mutableStateOf("login") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        CosmicBackdrop()
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 22.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(28.dp))
            Box(Modifier.size(78.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFFB6C8FF), Color(0xFF584F9E), Color(0xFF171B32)))).border(1.dp, Color(0xFFB7C7FF), CircleShape), contentAlignment = Alignment.Center) {
                Text("✦", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.height(14.dp))
            Text("KOSMIK TURBOX", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
            Text("COSMIC ACCESS • GAME CONTROL SYSTEM", color = Color(0xFFAAB8E2), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(26.dp))
            CosmicCard {
                Text(when (screen) { "register" -> "BUAT AKUN BARU"; "owner" -> "OWNER INITIAL SETUP"; else -> "SELAMAT DATANG KEMBALI" }, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
                Text(when (screen) { "register" -> "Daftarkan username dan password milikmu."; "owner" -> "Pengaturan Owner hanya tersedia sekali pada instalasi ini."; else -> "Login untuk membuka Kosmik TurboX." }, color = Color(0xFFABB2C5), fontSize = 11.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(username, { username = it; error = "" }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(password, { password = it; error = "" }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (screen != "login") {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(confirm, { confirm = it; error = "" }, Modifier.fillMaxWidth(), label = { Text("Ulangi password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(if (showPassword) "SEMBUNYIKAN PASSWORD" else "TAMPILKAN PASSWORD", color = Color(0xFFB7C7FF), fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { showPassword = !showPassword }.padding(6.dp))
                }
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF849A), fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                CosmicAction(
                    label = when (screen) { "register" -> "REGISTER • +40 DIAMOND"; "owner" -> "BUAT OWNER"; else -> "LOGIN" },
                    onClick = {
                        busy = true
                        val result = when (screen) {
                            "register" -> if (password != confirm) AccountActionResult(error = "Konfirmasi password tidak sama.") else store.register(username, password)
                            "owner" -> if (password != confirm) AccountActionResult(error = "Konfirmasi password tidak sama.") else store.setupOwner(username, password)
                            else -> store.login(username, password)
                        }
                        busy = false
                        if (result.account != null) onAuthenticated(result.account) else error = result.error ?: "Tidak dapat melanjutkan."
                    },
                    modifier = Modifier.fillMaxWidth(), enabled = !busy
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    when (screen) {
                        "register" -> Text("Sudah punya akun? Login", color = Color(0xFFD5DDF5), fontSize = 11.sp, modifier = Modifier.clickable { screen = "login"; error = "" }.padding(8.dp))
                        "owner" -> Text("Kembali ke login", color = Color(0xFFD5DDF5), fontSize = 11.sp, modifier = Modifier.clickable { screen = "login"; error = "" }.padding(8.dp))
                        else -> Text("Belum punya akun? Register", color = Color(0xFFD5DDF5), fontSize = 11.sp, modifier = Modifier.clickable { screen = "register"; error = "" }.padding(8.dp))
                    }
                }
                if (screen == "login" && !store.hasOwner()) {
                    CosmicAction("SETUP OWNER PERTAMA KALI", { screen = "owner"; error = "" }, Modifier.fillMaxWidth())
                    Text("Buat Owner hanya pada perangkat yang kamu kuasai. Jangan gunakan password yang pernah dibagikan di chat.", color = Color(0xFF929BB5), fontSize = 9.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("Secure local profile • Password disimpan sebagai hash", color = Color(0xFF7E89A8), fontSize = 9.sp)
        }
    }
}

@Composable fun DiamondAccessGate(account: KosmikAccount, store: AccountStore, onUpdate: (KosmikAccount) -> Unit, onLogout: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        CosmicBackdrop()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(36.dp))
            Text("KOSMIK ACCESS", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
            Text("Aktivasi Game Turbo membutuhkan minimal 80 Diamond", color = Color(0xFFB3BEDD), fontSize = 11.sp)
            Spacer(Modifier.height(20.dp))
            CosmicCard {
                Text("${account.username}  •  ${account.role}", color = Color.White, fontWeight = FontWeight.Bold)
                Text("💎 ${account.diamonds} DIAMOND", color = Color(0xFFFFD780), fontSize = 25.sp, fontWeight = FontWeight.Black)
                Text("Akun baru memperoleh 40 Diamond. Klaim harian menambah 40 Diamond.", color = Color(0xFFADB6CC), fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                CosmicAction("KLAIM HARIAN +40", {
                    val result = store.claimDaily(account.username)
                    result.account?.let(onUpdate)
                }, Modifier.fillMaxWidth(), account.lastDailyClaim != LocalDate.now().toString())
                Spacer(Modifier.height(8.dp))
                Text("${if (account.diamonds >= 80) "Saldo cukup." else "Kurang ${80 - account.diamonds} Diamond untuk membuka Turbo."}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                if (account.lastDailyClaim == LocalDate.now().toString()) Text("Klaim harian sudah digunakan hari ini.", color = Color(0xFFFFC1CC), fontSize = 10.sp)
            }
            PlaytimeRewardPanel(account, store, onUpdate)
            WhatsAppSupportCard()
            Text("Akun lokal pada perangkat ini • masa aktif akun Member maksimal 60 hari", color = Color(0xFF8C96B2), fontSize = 9.sp)
            Text("Keluar akun", color = Color(0xFFCCD3E5), modifier = Modifier.clickable { onLogout() }.padding(14.dp))
        }
    }
}

@Composable fun AccountHomeCard(account: KosmikAccount, store: AccountStore, onUpdate: (KosmikAccount) -> Unit, onLogout: () -> Unit, onOwnerMenu: () -> Unit) {
    val c = androidx.compose.ui.platform.LocalContext.current
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) store.savePhoto(account.username, uri)?.let(onUpdate)
    }
    val bitmap = remember(account.photoPath) {
        try { if (account.photoPath.isNotBlank()) BitmapFactory.decodeFile(account.photoPath)?.asImageBitmap() else null } catch (_: Throwable) { null }
    }
    CosmicCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(54.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF6275C8), Color(0xFF9B4FC6)))).border(1.dp, Color(0xFFAFC4FF), CircleShape).clickable { photoPicker.launch("image/*") }, contentAlignment = Alignment.Center) {
                if (bitmap != null) Image(bitmap, contentDescription = "Foto profil", modifier = Modifier.fillMaxSize().clip(CircleShape))
                else Text(account.username.take(1).uppercase(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(account.username, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                Text(if (account.isOwner) "OWNER • PERMANEN" else "MEMBER • ${if (account.expiresAt > 0) java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(account.expiresAt)) else "AKTIF"}", color = Color(0xFFAAB7D9), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("💎 ${if (account.isOwner) "∞" else account.diamonds} DIAMOND", color = Color(0xFFFFD780), fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
            Text("FOTO", color = Color(0xFFCAD6FF), fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { photoPicker.launch("image/*") }.padding(6.dp))
        }
        if (!account.isOwner) {
            Spacer(Modifier.height(10.dp))
            CosmicAction("KLAIM HARIAN +40", {
                val result = store.claimDaily(account.username)
                result.account?.let(onUpdate)
            }, Modifier.fillMaxWidth(), account.lastDailyClaim != LocalDate.now().toString())
            if (account.lastDailyClaim == LocalDate.now().toString()) Text("Diamond harian sudah diklaim hari ini.", color = Color(0xFF9DA8C2), fontSize = 9.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (account.isOwner) CosmicAction("OWNER MENU", onOwnerMenu, Modifier.weight(1f))
            CosmicAction("KELUAR", onLogout, Modifier.weight(1f))
        }
    }
    if (!account.isOwner) {
        PlaytimeRewardPanel(account, store, onUpdate)
        WhatsAppSupportCard()
    }
}

@Composable private fun PlaytimeRewardPanel(account: KosmikAccount, store: AccountStore, onUpdate: (KosmikAccount) -> Unit) {
    val c = androidx.compose.ui.platform.LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var showRewards by remember { mutableStateOf(true) }
    var latest by remember { mutableStateOf(emptyList<PlaytimeReward>()) }
    LaunchedEffect(refresh) {
        latest = withContext(Dispatchers.IO) { GamePlaytimeRewards.rewards(c) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            refresh++
        }
    }
    CosmicCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PLAYTIME REWARDS", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Text("Reward dihitung dari waktu game yang tercatat Android.", color = Color(0xFF9DA8C2), fontSize = 9.sp)
            }
            Text(if (showRewards) "TUTUP" else "BUKA", color = Color(0xFFB9C8FF), fontSize = 9.sp, modifier = Modifier.clickable { showRewards = !showRewards }.padding(6.dp))
        }
        if (showRewards) {
            val hasAccess = remember(refresh) { GamePlaytimeRewards.hasUsageAccess(c) }
            if (!hasAccess) {
                Spacer(Modifier.height(8.dp))
                CosmicAction("AKTIFKAN USAGE ACCESS", { GamePlaytimeRewards.openUsageSettings(c) }, Modifier.fillMaxWidth())
            }
            if (latest.isEmpty()) Text("Menghitung waktu bermain…", color = Color(0xFF9DA8C2), fontSize = 9.sp)
            latest.forEach { reward ->
                val claimed = store.hasClaimedReward(account.username, reward.id, reward.periodKey)
                Spacer(Modifier.height(9.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(reward.title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("${(reward.playedMillis / 60000L)} / ${(reward.requiredMillis / 60000L)} menit • +${reward.rewardDiamonds} 💎", color = Color(0xFFAAB3C9), fontSize = 9.sp)
                    }
                    CosmicAction(if (claimed) "SUDAH" else if (reward.ready) "KLAIM" else "${(reward.progress * 100).roundToInt()}%", {
                        val result = store.claimPlayReward(account.username, reward.id, reward.periodKey, reward.rewardDiamonds)
                        result.account?.let(onUpdate)
                        refresh++
                    }, enabled = reward.ready && !claimed)
                }
                LinearProgressIndicator(progress = reward.progress, modifier = Modifier.fillMaxWidth().height(4.dp), color = Color(0xFF9C91FF), trackColor = Color(0xFF303447))
            }
            Text("Reward waktu hanya bisa diklaim sekali per periode. Perhitungan memerlukan Usage Access.", color = Color(0xFF8994AE), fontSize = 8.sp)
        }
    }
}

@Composable private fun WhatsAppSupportCard() {
    val c = androidx.compose.ui.platform.LocalContext.current
    val message = "Assalamualaikum Bang aku mau Meminta kode Kosmik TurboX Gratis bang, mohon bantu cek akun saya."
    fun open(phone: String) {
        val url = "https://wa.me/$phone?text=" + java.net.URLEncoder.encode(message, "UTF-8")
        try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Throwable) {}
    }
    CosmicCard {
        Text("BUTUH DIAMOND / BANTUAN?", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
        Text("Pesan sudah diisi otomatis. WhatsApp hanya terbuka untuk menyiapkan pesan; kamu tetap menekan Kirim sendiri.", color = Color(0xFFAAB3C9), fontSize = 9.sp)
        Spacer(Modifier.height(9.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CosmicAction("ADMIN IMZZ", { open("6281373070063") }, Modifier.weight(1f))
            CosmicAction("ADMIN IMZYY", { open("6283857529785") }, Modifier.weight(1f))
        }
    }
}

@Composable fun OwnerConsole(owner: KosmikAccount, store: AccountStore, onBack: () -> Unit, onRefresh: () -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var duration by remember { mutableFloatStateOf(60f) }
    var status by remember { mutableStateOf("") }
    var accounts by remember { mutableStateOf(store.allAccounts()) }
    Column(Modifier.fillMaxWidth()) {
        CosmicCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("OWNER CONTROL CENTER", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                    Text("Kelola akun lokal pada perangkat ini", color = Color(0xFFAAB3C9), fontSize = 9.sp)
                }
                Text("KEMBALI", color = Color(0xFFBDCAFF), fontSize = 10.sp, modifier = Modifier.clickable { onBack() }.padding(8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text("BUAT AKUN MEMBER", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(username, { username = it; status = "" }, Modifier.fillMaxWidth(), label = { Text("Username baru") }, singleLine = true)
            OutlinedTextField(password, { password = it; status = "" }, Modifier.fillMaxWidth(), label = { Text("Password baru • min. 8 karakter") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Text("Masa aktif: ${duration.toInt()} hari (maksimal 60 hari)", color = Color(0xFFCBD3E7), fontSize = 10.sp)
            Slider(duration, { duration = it }, valueRange = 1f..60f, steps = 58)
            CosmicAction("BUAT MEMBER • +40 DIAMOND", {
                val result = store.createMember(owner, username, password, duration.toInt())
                status = result.error ?: "Akun ${result.account?.username} berhasil dibuat."
                if (result.account != null) { username = ""; password = ""; accounts = store.allAccounts(); onRefresh() }
            }, Modifier.fillMaxWidth())
            if (status.isNotBlank()) Text(status, color = Color(0xFFBBCBFF), fontSize = 10.sp)
        }
        CosmicCard {
            Text("DAFTAR AKUN • ${accounts.size}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
            accounts.forEach { user ->
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${user.username} • ${user.role}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(if (user.isOwner) "Owner permanen" else "${user.diamonds} diamond • ${if (user.isExpired) "KEDALUWARSA" else "hingga " + java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(user.expiresAt))}", color = Color(0xFF9DA8C2), fontSize = 9.sp)
                    }
                    if (!user.isOwner) {
                        CosmicAction("+40", {
                            val result = store.adjustDiamonds(owner, user.username, 40)
                            status = result.error ?: "Saldo ${user.username} ditambah 40."
                            accounts = store.allAccounts(); onRefresh()
                        })
                        Spacer(Modifier.width(5.dp))
                        CosmicAction("-40", {
                            val result = store.adjustDiamonds(owner, user.username, -40)
                            status = result.error ?: "Saldo ${user.username} dikurangi 40."
                            accounts = store.allAccounts(); onRefresh()
                        })
                    }
                }
                HorizontalDivider(color = Color(0x335B6684))
            }
            Text("Akun, diamond, dan role pada versi ini disimpan lokal di perangkat. Perubahan Owner belum tersinkron ke HP pengguna lain.", color = Color(0xFFFFD18B), fontSize = 9.sp)
        }
    }
}
