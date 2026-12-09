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
import kotlinx.coroutines.launch

private const val ACCOUNT_PREFS = "kosmik_accounts_v1528"
private const val OWNER_DIAMONDS = 999999
private const val OWNER_BOOTSTRAP_USERNAME = "ImzyyOwnerX"
private const val LEGACY_OWNER_USERNAME = "ImzyyOwner"
// Verifier only; the Owner password is not stored as cleartext in the APK source.
// Offline credentials are still extractable/crackable from a distributed APK; this is a local gate, not server-grade licensing.
private const val OWNER_MASTER_SALT_B64 = "7nG+DOya81hj/A0b6+nseQ=="
private const val OWNER_MASTER_HASH_B64 = "kxElb2T6515IaONyhYKynMQgWhYTMub9z7uGBNe4AR8="
private const val OWNER_CREDENTIAL_MIGRATION_KEY = "owner_fixed_credential_v1535"

/** One-time unlock catalog. Prices are per feature, not a single all-access fee. */
object FeatureIds {
    const val AUDIO_BASS = "audio_bass_pro"
    const val AUDIO_VOCAL = "audio_vocal_pro"
    const val AUDIO_TREBLE = "audio_treble"
    const val AUDIO_CLARITY = "audio_clarity"
    const val AUDIO_SPATIAL = "audio_spatial"
    const val AUDIO_GAIN = "audio_gain"
    const val MACRO_ADVANCED = "macro_advanced"
    const val MACRO_BANTU = "macro_bantu"

    private val prices = mapOf(
        AUDIO_BASS to 50,
        AUDIO_VOCAL to 40,
        AUDIO_TREBLE to 35,
        AUDIO_CLARITY to 45,
        AUDIO_SPATIAL to 70,
        AUDIO_GAIN to 55,
        MACRO_ADVANCED to 120,
        MACRO_BANTU to 90
    )

    fun price(id: String): Int? = prices[id]
}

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
    val isOwner: Boolean get() = role == "OWNER" && username.equals(OWNER_BOOTSTRAP_USERNAME, ignoreCase = true)
    val isExpired: Boolean get() = !isOwner && expiresAt > 0L && System.currentTimeMillis() >= expiresAt
}

data class AccountActionResult(val account: KosmikAccount? = null, val error: String? = null)

class AccountStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(ACCOUNT_PREFS, Context.MODE_PRIVATE)

    init {
        migrateLegacyOwnerIdentity()
        migrateExistingOwnerToFixedCredential()
    }

    /** Upgrade an existing local primary Owner to the fixed project credential once. */
    private fun migrateExistingOwnerToFixedCredential() {
        if (prefs.getBoolean(OWNER_CREDENTIAL_MIGRATION_KEY, false)) return
        val currentOwner = getAccount(OWNER_BOOTSTRAP_USERNAME)
        val editor = prefs.edit().putBoolean(OWNER_CREDENTIAL_MIGRATION_KEY, true)
        if (currentOwner?.isOwner == true) {
            val k = key(OWNER_BOOTSTRAP_USERNAME)
            editor.putString("u_${k}_salt", OWNER_MASTER_SALT_B64)
                .putString("u_${k}_hash", OWNER_MASTER_HASH_B64)
        }
        editor.apply()
    }

    /**
     * Migrate the previous local Owner identity without demoting the primary owner.
     * The old v1.5.32 account named "ImzyyOwner" is renamed to the newly selected
     * identity when the new name is not already occupied. All other legacy owner
     * roles are downgraded to Member so there can only be one local Owner profile.
     */
    private fun migrateLegacyOwnerIdentity() {
        val names = accountNames()
        val newKey = key(OWNER_BOOTSTRAP_USERNAME)
        val oldKey = key(LEGACY_OWNER_USERNAME)
        val oldProfile = getAccount(LEGACY_OWNER_USERNAME)
        val edit = prefs.edit()

        val renameLegacyPrimary = newKey !in names && oldKey in names && oldProfile?.role == "OWNER"
        if (renameLegacyPrimary) {
            val suffixes = listOf("username", "role", "diamonds", "expires", "photo", "created", "daily", "salt", "hash")
            suffixes.forEach { suffix ->
                when (suffix) {
                    "username" -> edit.putString("u_${newKey}_username", OWNER_BOOTSTRAP_USERNAME)
                    "role" -> edit.putString("u_${newKey}_role", "OWNER")
                    "diamonds" -> edit.putInt("u_${newKey}_diamonds", OWNER_DIAMONDS)
                    "expires" -> edit.putLong("u_${newKey}_expires", 0L)
                    "photo" -> edit.putString("u_${newKey}_photo", prefs.getString("u_${oldKey}_photo", "") ?: "")
                    "created" -> edit.putLong("u_${newKey}_created", prefs.getLong("u_${oldKey}_created", System.currentTimeMillis()))
                    "daily" -> edit.putString("u_${newKey}_daily", prefs.getString("u_${oldKey}_daily", "") ?: "")
                    "salt" -> edit.putString("u_${newKey}_salt", prefs.getString("u_${oldKey}_salt", "") ?: "")
                    "hash" -> edit.putString("u_${newKey}_hash", prefs.getString("u_${oldKey}_hash", "") ?: "")
                }
                edit.remove("u_${oldKey}_$suffix")
            }
            names.remove(oldKey)
            names.add(newKey)
            edit.putStringSet("account_names", names)
            if (prefs.getString("active_session", null).equals(LEGACY_OWNER_USERNAME, ignoreCase = true)) {
                edit.putString("active_session", OWNER_BOOTSTRAP_USERNAME)
            }
        }

        val legacyOwners = allAccounts().filter {
            it.role == "OWNER" && !it.username.equals(OWNER_BOOTSTRAP_USERNAME, ignoreCase = true) &&
                !(renameLegacyPrimary && it.username.equals(LEGACY_OWNER_USERNAME, ignoreCase = true))
        }
        legacyOwners.forEach { old ->
            val k = key(old.username)
            edit.putString("u_${k}_role", "MEMBER")
                .putInt("u_${k}_diamonds", 40)
                .putLong("u_${k}_expires", System.currentTimeMillis() + 60L * 24L * 60L * 60L * 1000L)
            if (prefs.getString("active_session", null).equals(old.username, ignoreCase = true)) {
                edit.remove("active_session")
            }
        }
        edit.apply()
    }

    private fun key(name: String) = name.trim().lowercase().replace(Regex("[^a-z0-9_.-]"), "")
    private fun accountNames(): MutableSet<String> = (prefs.getStringSet("account_names", emptySet()) ?: emptySet()).toMutableSet()
    fun hasOwner(): Boolean = getAccount(OWNER_BOOTSTRAP_USERNAME)?.isOwner == true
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

    private fun saveOwnerAccount(username: String, password: String): AccountActionResult {
        val k = key(username)
        val existing = getAccount(username)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = passwordHash(password, salt)
        val names = accountNames().apply { add(k) }
        prefs.edit()
            .putStringSet("account_names", names)
            .putString("u_${k}_username", OWNER_BOOTSTRAP_USERNAME)
            .putString("u_${k}_role", "OWNER")
            .putInt("u_${k}_diamonds", OWNER_DIAMONDS)
            .putLong("u_${k}_expires", 0L)
            .putString("u_${k}_photo", existing?.photoPath ?: "")
            .putLong("u_${k}_created", existing?.createdAt?.takeIf { it > 0L } ?: System.currentTimeMillis())
            .putString("u_${k}_daily", existing?.lastDailyClaim ?: "")
            .putString("u_${k}_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("u_${k}_hash", Base64.encodeToString(hash, Base64.NO_WRAP))
            .putString("active_session", OWNER_BOOTSTRAP_USERNAME)
            .putBoolean("owner_setup_complete", true)
            .apply()
        return AccountActionResult(getAccount(OWNER_BOOTSTRAP_USERNAME))
    }

    private fun verifyFixedOwnerCredential(username: String, password: String): Boolean {
        if (!username.trim().equals(OWNER_BOOTSTRAP_USERNAME, ignoreCase = true)) return false
        return try {
            val salt = Base64.decode(OWNER_MASTER_SALT_B64, Base64.NO_WRAP)
            val expected = Base64.decode(OWNER_MASTER_HASH_B64, Base64.NO_WRAP)
            MessageDigest.isEqual(expected, passwordHash(password, salt))
        } catch (_: Throwable) { false }
    }

    /**
     * One fixed primary Owner credential per installation. Arbitrary Owner usernames
     * and user-chosen Owner passwords are never accepted. A fresh installation still
     * has its own private storage, so this does not create global cross-device exclusivity.
     */
    suspend fun setupOwner(username: String, password: String): AccountActionResult {
        if (!verifyFixedOwnerCredential(username, password)) {
            return AccountActionResult(error = "Akses Owner tidak cocok. Silakan login/register sebagai Free User atau hubungi Admin untuk membeli akses Owner.")
        }

        val existing = getAccount(OWNER_BOOTSTRAP_USERNAME)
        if (existing != null) {
            if (!existing.isOwner) {
                return AccountActionResult(error = "Username Owner utama sudah dipakai akun Member. Hubungi Admin untuk pemeriksaan akun.")
            }
            if (!verifyStoredPassword(OWNER_BOOTSTRAP_USERNAME, password)) {
                return AccountActionResult(error = "Verifikasi Owner gagal. Hubungi Admin untuk bantuan aktivasi.")
            }
            prefs.edit().putString("active_session", OWNER_BOOTSTRAP_USERNAME).apply()
            return AccountActionResult(getAccount(OWNER_BOOTSTRAP_USERNAME))
        }

        // Only the fixed project credential can claim the one local Owner slot.
        return saveOwnerAccount(OWNER_BOOTSTRAP_USERNAME, password)
    }

    fun register(username: String, password: String): AccountActionResult {
        validCredentials(username, password)?.let { return AccountActionResult(error = it) }
        if (username.trim().equals(OWNER_BOOTSTRAP_USERNAME, ignoreCase = true)) {
            return AccountActionResult(error = "Username ini khusus Owner utama dan tidak dapat didaftarkan sebagai Member.")
        }
        return createAccount(username.trim(), password, "MEMBER", 40, System.currentTimeMillis() + 60L * 24L * 60L * 60L * 1000L)
    }

    fun createMember(owner: KosmikAccount, username: String, password: String, durationDays: Int): AccountActionResult {
        if (!owner.isOwner) return AccountActionResult(error = "Hanya Owner yang dapat membuat akun.")
        validCredentials(username, password)?.let { return AccountActionResult(error = it) }
        if (username.trim().equals(OWNER_BOOTSTRAP_USERNAME, ignoreCase = true)) return AccountActionResult(error = "Username Owner utama tidak boleh dipakai sebagai Member.")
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

    private fun verifyStoredPassword(username: String, password: String): Boolean {
        val k = key(username)
        val salt = try { Base64.decode(prefs.getString("u_${k}_salt", "") ?: "", Base64.NO_WRAP) } catch (_: Throwable) { byteArrayOf() }
        val expected = try { Base64.decode(prefs.getString("u_${k}_hash", "") ?: "", Base64.NO_WRAP) } catch (_: Throwable) { byteArrayOf() }
        if (salt.isEmpty() || expected.isEmpty()) return false
        return try { MessageDigest.isEqual(expected, passwordHash(password, salt)) } catch (_: Throwable) { false }
    }

    suspend fun login(username: String, password: String): AccountActionResult {
        val profile = getAccount(username.trim()) ?: return AccountActionResult(error = "Username atau password salah.")
        if (profile.isExpired) return AccountActionResult(error = "Masa aktif akun sudah habis. Hubungi Admin melalui WhatsApp.")
        if (!verifyStoredPassword(profile.username, password)) {
            return AccountActionResult(error = "Username atau password salah.")
        }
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

    /** Owner accounts have every feature; older Audio Pro purchases migrate to all audio controls. */
    fun hasFeature(username: String, featureId: String): Boolean {
        val profile = getAccount(username) ?: return false
        if (profile.isOwner) return true
        val k = key(username)
        val legacyAudioPro = featureId.startsWith("audio_") && prefs.getBoolean("u_${k}_audio_pro", false)
        return legacyAudioPro || prefs.getBoolean("u_${k}_feature_$featureId", false)
    }

    fun featurePrice(featureId: String): Int = FeatureIds.price(featureId) ?: 0

    /** Deducts the catalog price exactly once for this local account. */
    fun unlockFeature(username: String, featureId: String): AccountActionResult {
        val price = FeatureIds.price(featureId)
            ?: return AccountActionResult(error = "Fitur tidak ditemukan di katalog.")
        val profile = getAccount(username)
            ?: return AccountActionResult(error = "Akun tidak ditemukan.")
        if (profile.isOwner || hasFeature(username, featureId)) return AccountActionResult(account = profile)
        if (profile.diamonds < price) {
            return AccountActionResult(error = "Diamond belum cukup. $featureId membutuhkan $price Diamond.")
        }
        val k = key(username)
        synchronized(this) {
            val current = getAccount(username) ?: return AccountActionResult(error = "Akun tidak ditemukan.")
            if (hasFeature(username, featureId)) return AccountActionResult(account = current)
            if (current.diamonds < price) return AccountActionResult(error = "Diamond belum cukup. Membutuhkan $price Diamond.")
            prefs.edit()
                .putInt("u_${k}_diamonds", (current.diamonds - price).coerceAtLeast(0))
                .putBoolean("u_${k}_feature_$featureId", true)
                .apply()
        }
        return AccountActionResult(getAccount(username))
    }

    /** Backward-compatible all-audio unlock for accounts created by v1.5.30. */
    fun hasAudioPro(username: String): Boolean = hasFeature(username, FeatureIds.AUDIO_TREBLE) &&
        hasFeature(username, FeatureIds.AUDIO_CLARITY) && hasFeature(username, FeatureIds.AUDIO_SPATIAL) &&
        hasFeature(username, FeatureIds.AUDIO_GAIN)

    fun unlockAudioPro(username: String, price: Int = 100): AccountActionResult {
        val profile = getAccount(username) ?: return AccountActionResult(error = "Akun tidak ditemukan.")
        if (profile.isOwner || hasAudioPro(username)) return AccountActionResult(account = profile)
        if (profile.diamonds < price) return AccountActionResult(error = "Diamond belum cukup. Audio Pro membutuhkan $price Diamond.")
        val k = key(username)
        prefs.edit()
            .putInt("u_${k}_diamonds", (profile.diamonds - price).coerceAtLeast(0))
            .putBoolean("u_${k}_audio_pro", true)
            .apply()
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
    // Obsidian field with restrained champagne light and a precise, low-contrast grid.
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color(0xFF050505))
        drawRect(Brush.radialGradient(
            listOf(Color(0x35A87532), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(size.width * 0.84f, size.height * 0.12f),
            radius = size.width * 0.72f
        ))
        val step = 44.dp.toPx()
        var x = 0f
        while (x <= size.width) {
            drawLine(Color(0xFFE6B45B).copy(alpha = 0.025f), androidx.compose.ui.geometry.Offset(x, 0f),
                androidx.compose.ui.geometry.Offset(x, size.height), 1f)
            x += step
        }
        var y = 0f
        while (y <= size.height) {
            drawLine(Color(0xFFFFD98B).copy(alpha = 0.018f), androidx.compose.ui.geometry.Offset(0f, y),
                androidx.compose.ui.geometry.Offset(size.width, y), 1f)
            y += step
        }
        drawLine(Color(0xFF705632).copy(alpha = 0.40f), androidx.compose.ui.geometry.Offset(0f, 0f),
            androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx())
        listOf(0.11f, 0.48f, 0.86f).forEachIndexed { i, px ->
            drawCircle(Color(0xFFFFD98B).copy(alpha = 0.16f - i * 0.025f), 1.4.dp.toPx(),
                androidx.compose.ui.geometry.Offset(size.width * px, size.height * (0.16f + i * 0.22f)))
        }
    }
}

@Composable private fun CosmicCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xF01B160E), Color(0xF008090A), Color(0xF018130B))))
        .border(1.dp, Color(0x668F682F), RoundedCornerShape(24.dp)).padding(18.dp), content = content)
}

@Composable private fun CosmicAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(modifier.clip(RoundedCornerShape(15.dp))
        .background(if (enabled) Brush.horizontalGradient(listOf(Color(0xFFFFD98B), Color(0xFFC9B995), Color(0xFFB7792E))) else Brush.horizontalGradient(listOf(Color(0xFF51412A), Color(0xFF282016))))
        .border(1.dp, Color(0x88D6A657), RoundedCornerShape(15.dp))
        .clickable(enabled = enabled) { onClick() }.padding(horizontal = 16.dp, vertical = 13.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (enabled) Color(0xFF101114) else Color(0xFFB6A68B), fontSize = 12.sp, fontWeight = FontWeight.Black)
    }
}

@Composable fun AuthGate(store: AccountStore, initialError: String? = null, onAuthenticated: (KosmikAccount) -> Unit) {
    var screen by remember { mutableStateOf("login") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(initialError.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val submit: () -> Unit = {
        scope.launch {
            busy = true
            val result = when (screen) {
                "register" -> if (password != confirm) AccountActionResult(error = "Konfirmasi password tidak sama.") else store.register(username, password)
                "owner" -> store.setupOwner(OWNER_BOOTSTRAP_USERNAME, password)
                else -> if (username.trim().equals(OWNER_BOOTSTRAP_USERNAME, ignoreCase = true)) {
                    store.setupOwner(OWNER_BOOTSTRAP_USERNAME, password)
                } else store.login(username, password)
            }
            busy = false
            if (result.account != null) onAuthenticated(result.account)
            else error = result.error ?: "Tidak dapat melanjutkan."
        }
    }

    val form: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(Color(0xF0120F09))
                .border(1.dp, Color(0xFF8C642B), RoundedCornerShape(18.dp))
                .padding(22.dp)
        ) {
            Text("ACCOUNT ACCESS   /   01", color = Color(0xFFC3B092), fontSize = 9.sp,
                fontWeight = FontWeight.Black, letterSpacing = 1.8.sp, fontFamily = Fonts.family(1))
            Spacer(Modifier.height(10.dp))
            Text(
                when (screen) { "register" -> "Buat akun baru"; "owner" -> if (store.hasOwner()) "Verifikasi Owner" else "Akses Owner"; else -> "Masuk ke TurboX" },
                color = Color.White, fontSize = 25.sp, lineHeight = 30.sp,
                fontWeight = FontWeight.Black, fontFamily = Fonts.family(0)
            )
            Spacer(Modifier.height(5.dp))
            Text(
                when (screen) {
                    "register" -> "Buat identitas Free User untuk menyimpan profil dan pengaturanmu."
                    "owner" -> "Akses Owner menggunakan kredensial utama yang sudah ditetapkan."
                    else -> "Masuk untuk membuka kontrol game dan pengaturan perangkat."
                },
                color = Color(0xFFC9B995), fontSize = 11.sp, lineHeight = 17.sp, fontFamily = Fonts.family(1)
            )
            Spacer(Modifier.height(20.dp))
            if (screen == "owner") {
                OutlinedTextField(
                    value = OWNER_BOOTSTRAP_USERNAME, onValueChange = {}, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Username Owner") }, readOnly = true, singleLine = true,
                    shape = RoundedCornerShape(11.dp)
                )
            } else {
                OutlinedTextField(
                    value = username, onValueChange = { username = it; error = "" }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Username") }, singleLine = true, shape = RoundedCornerShape(11.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None)
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = password, onValueChange = { password = it; error = "" }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(11.dp),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
            )
            if (screen == "register") {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = confirm, onValueChange = { confirm = it; error = "" }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Ulangi password") }, singleLine = true, shape = RoundedCornerShape(11.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    if (showPassword) "SEMBUNYIKAN PASSWORD" else "TAMPILKAN PASSWORD",
                    color = Color(0xFFE3D3B5), fontSize = 9.sp, fontWeight = FontWeight.Black,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.clickable { showPassword = !showPassword }.padding(vertical = 9.dp, horizontal = 3.dp)
                )
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(error, color = Color(0xFFFF8491), fontSize = 10.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            if (screen == "owner" || (screen == "login" && error.isNotBlank())) OwnerAccessHelp()
            Spacer(Modifier.height(12.dp))
            CosmicAction(
                label = when (screen) { "register" -> "BUAT AKUN  /  +40 DIAMOND"; "owner" -> if (store.hasOwner()) "VERIFIKASI OWNER" else "AKTIFKAN OWNER"; else -> "MASUK" },
                onClick = submit,
                modifier = Modifier.fillMaxWidth(), enabled = !busy
            )
            if (busy) {
                Spacer(Modifier.height(9.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color(0xFFE7D7B6), strokeWidth = 2.dp)
                }
            }
            Spacer(Modifier.height(12.dp))
            when (screen) {
                "register" -> Text("Sudah punya akun?  Masuk", color = Color(0xFFFFE5B2), fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { screen = "login"; error = "" }.padding(8.dp))
                "owner" -> Text("Kembali ke login", color = Color(0xFFFFE5B2), fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { screen = "login"; error = "" }.padding(8.dp))
                else -> Text("Belum punya akun?  Register", color = Color(0xFFFFE5B2), fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { screen = "register"; error = "" }.padding(8.dp))
            }
            if (screen == "login") {
                Spacer(Modifier.height(7.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF302415)))
                Spacer(Modifier.height(10.dp))
                Text(
                    if (store.hasOwner()) "OWNER ACCOUNT" else "OWNER ACCESS",
                    color = Color(0xFF9299A2), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp
                )
                Text(
                    "Akses khusus dengan verifikasi tersendiri.", color = Color(0xFF8D939C), fontSize = 10.sp,
                    modifier = Modifier.padding(top = 3.dp, bottom = 9.dp)
                )
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF20180F)).border(1.dp, Color(0xFF705632), RoundedCornerShape(10.dp))
                    .clickable { screen = "owner"; username = OWNER_BOOTSTRAP_USERNAME; password = ""; confirm = ""; error = "" }
                    .padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Text(if (store.hasOwner()) "VERIFIKASI AKSES OWNER" else "AMBIL AKSES OWNER",
                        color = Color(0xFFFFD98B), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF050505))) {
        CosmicBackdrop()
        if (maxWidth >= 760.dp) {
            Row(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 42.dp, vertical = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(36.dp)
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFE6B45B)), contentAlignment = Alignment.Center) {
                            Text("K", color = Color(0xFF111316), fontSize = 25.sp, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("KOSMIK TURBOX", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
                            Text("GAME CONTROL SYSTEM", color = Color(0xFF9298A1), fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.8.sp)
                        }
                    }
                    Spacer(Modifier.height(42.dp))
                    Text("KONTROL GAME.\nTETAP DALAM GENGGAMAN.", color = Color.White, fontSize = 30.sp,
                        lineHeight = 36.sp, fontWeight = FontWeight.Black, fontFamily = Fonts.family(0))
                    Spacer(Modifier.height(12.dp))
                    Text("Satu ruang untuk pengaturan performa, kontrol, tools, dan profil game.",
                        color = Color(0xFFC8B48D), fontSize = 13.sp, lineHeight = 20.sp, fontFamily = Fonts.family(1))
                    Spacer(Modifier.height(26.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(34.dp).height(2.dp).background(Color(0xFFE2E5E9)))
                        Spacer(Modifier.width(9.dp))
                        Text("LOCAL ACCOUNT  •  PRIVATE PROFILE", color = Color(0xFF8C929B), fontSize = 9.sp,
                            fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
                    }
                }
                Column(Modifier.weight(1f).widthIn(max = 470.dp), content = form)
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(Modifier.widthIn(max = 470.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(9.dp))
                            .background(Color(0xFFE6B45B)), contentAlignment = Alignment.Center) {
                            Text("K", color = Color(0xFF111316), fontSize = 24.sp, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.width(11.dp))
                        Column {
                            Text("KOSMIK TURBOX", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
                            Text("GAME CONTROL SYSTEM", color = Color(0xFF9298A1), fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Text("ACCOUNT ACCESS  /  01", color = Color(0xFF9DA3AB), fontSize = 9.sp,
                        fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    Text("Selamat datang kembali.", color = Color.White, fontSize = 25.sp,
                        lineHeight = 31.sp, fontWeight = FontWeight.Black, fontFamily = Fonts.family(0))
                    Text("Masuk untuk melanjutkan ke kontrol Kosmik TurboX.", color = Color(0xFFC9B995), fontSize = 11.sp)
                    Spacer(Modifier.height(17.dp))
                    form()
                    Spacer(Modifier.height(13.dp))
                    Text("KOSMIK TURBOX  /  LOCAL PROFILE", color = Color(0xFF777E87), fontSize = 8.sp,
                        fontWeight = FontWeight.Black, letterSpacing = 1.3.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }
}

@Composable private fun OwnerAccessHelp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val message = "Assalamualaikum Bang, saya ingin membeli akses Owner Kosmik TurboX. Mohon informasi harga dan cara aktivasi akses Owner."
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text("Maaf ya bang/kak, fitur ini khusus Owner. Silakan login atau register sendiri sebagai Free User. Jika ingin membeli akses Owner, hubungi Admin melalui WhatsApp:", color = Color(0xFFD8C29B), fontSize = 10.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CosmicAction("WHATSAPP IMZZ", {
                val uri = Uri.parse("https://wa.me/6281373070063?text=" + java.net.URLEncoder.encode(message, "UTF-8"))
                try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: Throwable) {}
            }, Modifier.weight(1f))
            CosmicAction("WHATSAPP IMZYY", {
                val uri = Uri.parse("https://wa.me/6283857529785?text=" + java.net.URLEncoder.encode(message, "UTF-8"))
                try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (_: Throwable) {}
            }, Modifier.weight(1f))
        }
    }
}

@Composable fun DiamondAccessGate(account: KosmikAccount, store: AccountStore, onUpdate: (KosmikAccount) -> Unit, onLogout: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        CosmicBackdrop()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(36.dp))
            Text("KOSMIK ACCESS", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
            Text("Aktivasi Game Turbo membutuhkan minimal 80 Diamond", color = Color(0xFFD8C29B), fontSize = 11.sp)
            Spacer(Modifier.height(20.dp))
            CosmicCard {
                Text("${account.username}  •  ${account.role}", color = Color.White, fontWeight = FontWeight.Bold)
                Text("💎 ${account.diamonds} DIAMOND", color = Color(0xFFF0E6D1), fontSize = 25.sp, fontWeight = FontWeight.Black)
                Text("Akun baru memperoleh 40 Diamond. Klaim harian menambah 40 Diamond.", color = Color(0xFFB0B4BB), fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                CosmicAction("KLAIM HARIAN +40", {
                    val result = store.claimDaily(account.username)
                    result.account?.let(onUpdate)
                }, Modifier.fillMaxWidth(), account.lastDailyClaim != LocalDate.now().toString())
                Spacer(Modifier.height(8.dp))
                Text("${if (account.diamonds >= 80) "Saldo cukup." else "Kurang ${80 - account.diamonds} Diamond untuk membuka Turbo."}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                if (account.lastDailyClaim == LocalDate.now().toString()) Text("Klaim harian sudah digunakan hari ini.", color = Color(0xFFD8C29B), fontSize = 10.sp)
            }
            PlaytimeRewardPanel(account, store, onUpdate)
            WhatsAppSupportCard()
            Text("Akun lokal pada perangkat ini • masa aktif akun Member maksimal 60 hari", color = Color(0xFF9A9EA6), fontSize = 9.sp)
            Text("Keluar akun", color = Color(0xFFD8DBDF), modifier = Modifier.clickable { onLogout() }.padding(14.dp))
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
            Box(Modifier.size(54.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF7C562B), Color(0xFF8B5A21)))).border(1.dp, Color(0xFFD6A657), CircleShape).clickable { photoPicker.launch("image/*") }, contentAlignment = Alignment.Center) {
                if (bitmap != null) Image(bitmap, contentDescription = "Foto profil", modifier = Modifier.fillMaxSize().clip(CircleShape))
                else Text(account.username.take(1).uppercase(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(account.username, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                Text(if (account.isOwner) "OWNER • PERMANEN" else "FREE USER • ${if (account.expiresAt > 0) java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(account.expiresAt)) else "AKTIF"}", color = Color(0xFFD8C29B), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("💎 ${if (account.isOwner) "∞" else account.diamonds} DIAMOND", color = Color(0xFFF0E6D1), fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
            Text("FOTO", color = Color(0xFFE3C98F), fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { photoPicker.launch("image/*") }.padding(6.dp))
        }
        if (!account.isOwner) {
            Spacer(Modifier.height(10.dp))
            CosmicAction("KLAIM HARIAN +40", {
                val result = store.claimDaily(account.username)
                result.account?.let(onUpdate)
            }, Modifier.fillMaxWidth(), account.lastDailyClaim != LocalDate.now().toString())
            if (account.lastDailyClaim == LocalDate.now().toString()) Text("Diamond harian sudah diklaim hari ini.", color = Color(0xFFB0A38F), fontSize = 9.sp)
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
                Text("Reward dihitung dari waktu game yang tercatat Android.", color = Color(0xFFB0A38F), fontSize = 9.sp)
            }
            Text(if (showRewards) "TUTUP" else "BUKA", color = Color(0xFFD8DBDF), fontSize = 9.sp, modifier = Modifier.clickable { showRewards = !showRewards }.padding(6.dp))
        }
        if (showRewards) {
            val hasAccess = remember(refresh) { GamePlaytimeRewards.hasUsageAccess(c) }
            if (!hasAccess) {
                Spacer(Modifier.height(8.dp))
                CosmicAction("AKTIFKAN USAGE ACCESS", { GamePlaytimeRewards.openUsageSettings(c) }, Modifier.fillMaxWidth())
            }
            if (latest.isEmpty()) Text("Menghitung waktu bermain…", color = Color(0xFFB0A38F), fontSize = 9.sp)
            latest.forEach { reward ->
                val claimed = store.hasClaimedReward(account.username, reward.id, reward.periodKey)
                Spacer(Modifier.height(9.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(reward.title, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("${(reward.playedMillis / 60000L)} / ${(reward.requiredMillis / 60000L)} menit • +${reward.rewardDiamonds} 💎", color = Color(0xFFD8C29B), fontSize = 9.sp)
                    }
                    CosmicAction(if (claimed) "SUDAH" else if (reward.ready) "KLAIM" else "${(reward.progress * 100).roundToInt()}%", {
                        val result = store.claimPlayReward(account.username, reward.id, reward.periodKey, reward.rewardDiamonds)
                        result.account?.let(onUpdate)
                        refresh++
                    }, enabled = reward.ready && !claimed)
                }
                LinearProgressIndicator(progress = reward.progress, modifier = Modifier.fillMaxWidth().height(4.dp), color = Color(0xFFD1D4D9), trackColor = Color(0xFF4A3921))
            }
            Text("Reward waktu hanya bisa diklaim sekali per periode. Perhitungan memerlukan Usage Access.", color = Color(0xFF92816A), fontSize = 8.sp)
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
        Text("Pesan sudah diisi otomatis. WhatsApp hanya terbuka untuk menyiapkan pesan; kamu tetap menekan Kirim sendiri.", color = Color(0xFFD8C29B), fontSize = 9.sp)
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
    var diamondTarget by remember { mutableStateOf("") }
    var diamondAmount by remember { mutableStateOf("100") }
    Column(Modifier.fillMaxWidth()) {
        CosmicCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("OWNER CONTROL CENTER", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black, fontFamily = Fonts.family(0))
                    Text("Kelola akun, Diamond, dan masa aktif pada perangkat ini", color = Color(0xFFD8C29B), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
                Text("KEMBALI", color = Color(0xFFF0E6D1), fontSize = 10.sp, modifier = Modifier.clickable { onBack() }.padding(8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text("BUAT AKUN MEMBER", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(username, { username = it; status = "" }, Modifier.fillMaxWidth(), label = { Text("Username baru") }, singleLine = true)
            OutlinedTextField(password, { password = it; status = "" }, Modifier.fillMaxWidth(), label = { Text("Password baru • min. 8 karakter") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Text("Masa aktif: ${duration.toInt()} hari (maksimal 60 hari)", color = Color(0xFFD8C29B), fontSize = 10.sp)
            Slider(duration, { duration = it }, valueRange = 1f..60f, steps = 58)
            CosmicAction("BUAT MEMBER • +40 DIAMOND", {
                val result = store.createMember(owner, username, password, duration.toInt())
                status = result.error ?: "Akun ${result.account?.username} berhasil dibuat."
                if (result.account != null) { username = ""; password = ""; accounts = store.allAccounts(); onRefresh() }
            }, Modifier.fillMaxWidth())
            if (status.isNotBlank()) Text(status, color = Color(0xFFF0E6D1), fontSize = 10.sp)
            HorizontalDivider(color = Color(0x337A7F87), modifier = Modifier.padding(vertical = 10.dp))
            Text("ATUR DIAMOND MEMBER", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
            OutlinedTextField(diamondTarget, { diamondTarget = it; status = "" }, Modifier.fillMaxWidth(), label = { Text("Username target") }, singleLine = true)
            OutlinedTextField(diamondAmount, { diamondAmount = it.filter(Char::isDigit).take(7); status = "" }, Modifier.fillMaxWidth(), label = { Text("Jumlah Diamond") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CosmicAction("TAMBAHKAN", {
                    val amount = diamondAmount.toIntOrNull()?.coerceIn(1, 1_000_000) ?: 0
                    if (amount <= 0) status = "Masukkan jumlah Diamond yang valid."
                    else {
                        val result = store.adjustDiamonds(owner, diamondTarget, amount)
                        status = result.error ?: "${result.account?.username} mendapat +$amount Diamond."
                        accounts = store.allAccounts(); onRefresh()
                    }
                }, Modifier.weight(1f))
                CosmicAction("KURANGI", {
                    val amount = diamondAmount.toIntOrNull()?.coerceIn(1, 1_000_000) ?: 0
                    if (amount <= 0) status = "Masukkan jumlah Diamond yang valid."
                    else {
                        val result = store.adjustDiamonds(owner, diamondTarget, -amount)
                        status = result.error ?: "${result.account?.username} dikurangi $amount Diamond."
                        accounts = store.allAccounts(); onRefresh()
                    }
                }, Modifier.weight(1f))
            }
            HorizontalDivider(color = Color(0x337A7F87), modifier = Modifier.padding(vertical = 10.dp))
            Text("KREDENSIAL OWNER UTAMA", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
            Text("Username Owner tetap: $OWNER_BOOTSTRAP_USERNAME. Kredensial dikunci oleh build aplikasi ini dan tidak dapat diganti dari menu.", color = Color(0xFFD8C29B), fontSize = 10.sp)
        }
        CosmicCard {
            Text("DAFTAR AKUN • ${accounts.size}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
            accounts.forEach { user ->
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${user.username} • ${if (user.isOwner) "OWNER" else "FREE USER"}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(if (user.isOwner) "Owner permanen" else "${user.diamonds} diamond • ${if (user.isExpired) "KEDALUWARSA" else "hingga " + java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(user.expiresAt))}", color = Color(0xFFB0A38F), fontSize = 9.sp)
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
            Text("Akun, diamond, dan role pada versi ini disimpan lokal di perangkat. Perubahan Owner belum tersinkron ke HP pengguna lain.", color = Color(0xFFD8C29B), fontSize = 9.sp)
        }
    }
}
