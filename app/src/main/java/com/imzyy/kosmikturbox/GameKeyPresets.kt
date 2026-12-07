package com.imzyy.kosmikturbox

import android.content.Context

/**
 * Game-aware PC key recommendations. The preset detects a game family from its installed app
 * label/package; touchscreen positions are intentionally left for PAS-KAN calibration because
 * every game/HUD/resolution can place controls differently.
 */
data class GameKeyPresetItem(
    val id: String,
    val label: String,
    val hint: String,
    val mode: String,
    val joystick: Boolean,
    val spec: String
)

data class GameKeyPreset(
    val id: String,
    val title: String,
    val description: String,
    val keyboardPreferred: Boolean,
    val controls: List<GameKeyPresetItem>,
    val extraKeys: List<String>
)

object GameKeyPresets {
    private fun item(id: String, label: String, hint: String, mode: String, spec: String, joy: Boolean = false) =
        GameKeyPresetItem(id, label, hint, mode, joy, spec)

    private val minecraftBedrock = GameKeyPreset(
        id = "minecraft_bedrock",
        title = "MINECRAFT BEDROCK",
        description = "Preset sentuh: pasang WASD di tengah analog, lalu seret tombol aksi ke kontrol HUD yang terlihat.",
        keyboardPreferred = false,
        controls = listOf(
            item("WASD", "WASD", "JALAN / ANALOG", "JOYSTICK", "W", true),
            item("SPACE", "SPACE", "LOMPAT", "TAP", "SPACE"),
            item("LMB", "KLIK KIRI", "SERANG / HANCURKAN", "HOLD", "LEFT_CLICK"),
            item("RMB", "KLIK KANAN", "PAKAI / PASANG", "TAP", "RIGHT_CLICK"),
            item("SHIFT", "SHIFT", "JONGKOK", "HOLD", "SHIFT"),
            item("E", "E", "INVENTORY", "TAP", "E"),
            item("Q", "Q", "JATUHKAN", "TAP", "Q"),
            item("F", "F", "INTERAKSI", "TAP", "F"),
            item("1", "1", "HOTBAR 1", "TAP", "1"),
            item("2", "2", "HOTBAR 2", "TAP", "2"),
            item("3", "3", "HOTBAR 3", "TAP", "3"),
            item("TAB", "TAB", "MENU / DAFTAR", "TAP", "TAB")
        ),
        extraKeys = listOf("4", "5", "6", "7", "8", "9", "R", "T", "C", "X", "Z", "ESC")
    )

    private val minecraftJava = GameKeyPreset(
        id = "minecraft_java",
        title = "MINECRAFT JAVA / EMULATOR",
        description = "Preset keyboard: tombol layar mengirim key PC melalui Shizuku. Game harus menerima input keyboard.",
        keyboardPreferred = true,
        controls = listOf(
            item("WASD", "WASD", "JALAN", "KEY", "WASD", true),
            item("SPACE", "SPACE", "LOMPAT", "KEY", "SPACE"),
            item("LMB", "KLIK KIRI", "SERANG / HANCURKAN", "KEY", "LEFT_CLICK"),
            item("RMB", "KLIK KANAN", "PAKAI / PASANG", "KEY", "RIGHT_CLICK"),
            item("SHIFT", "SHIFT", "JONGKOK", "KEY", "SHIFT"),
            item("CTRL", "CTRL", "SPRINT", "KEY", "CTRL"),
            item("E", "E", "INVENTORY", "KEY", "E"),
            item("Q", "Q", "JATUHKAN", "KEY", "Q"),
            item("F", "F", "SWAP HAND", "KEY", "F"),
            item("1", "1", "HOTBAR 1", "KEY", "1"),
            item("2", "2", "HOTBAR 2", "KEY", "2"),
            item("3", "3", "HOTBAR 3", "KEY", "3"),
            item("TAB", "TAB", "PLAYER LIST", "KEY", "TAB")
        ),
        extraKeys = listOf("4", "5", "6", "7", "8", "9", "R", "T", "C", "X", "Z", "ESC", "F3", "M")
    )

    private val shooter = GameKeyPreset(
        id = "shooter_touch",
        title = "SHOOTER / BATTLE ROYALE",
        description = "Preset shooter: tempatkan WASD pada joystick; tembak, bidik, reload dan aksi pada tombol HUD yang sesuai.",
        keyboardPreferred = false,
        controls = listOf(
            item("WASD", "WASD", "GERAK / JOYSTICK", "JOYSTICK", "W", true),
            item("LMB", "KLIK KIRI", "TEMBAK", "HOLD", "LEFT_CLICK"),
            item("RMB", "KLIK KANAN", "BIDIK", "HOLD", "RIGHT_CLICK"),
            item("SPACE", "SPACE", "LOMPAT", "TAP", "SPACE"),
            item("SHIFT", "SHIFT", "SPRINT", "HOLD", "SHIFT"),
            item("C", "C", "JONGKOK", "TAP", "C"),
            item("R", "R", "RELOAD", "TAP", "R"),
            item("G", "G", "GRANAT", "TAP", "G"),
            item("F", "F", "INTERAKSI", "TAP", "F"),
            item("1", "1", "SENJATA 1", "TAP", "1"),
            item("2", "2", "SENJATA 2", "TAP", "2"),
            item("M", "M", "PETA", "TAP", "M")
        ),
        extraKeys = listOf("3", "4", "V", "X", "Z", "TAB", "ALT", "Q", "E")
    )

    private val moba = GameKeyPreset(
        id = "moba_touch",
        title = "MOBA / ARENA",
        description = "Preset MOBA: mapping skill Q/W/E/R, battle spell D/F, item 1–3 dan gerak joystick. Cocokkan tiap titik ke HUD game.",
        keyboardPreferred = false,
        controls = listOf(
            item("WASD", "WASD", "GERAK / JOYSTICK", "JOYSTICK", "W", true),
            item("Q", "Q", "SKILL 1", "TAP", "Q"),
            item("E", "E", "SKILL 2", "TAP", "E"),
            item("R", "R", "SKILL 3", "TAP", "R"),
            item("T", "T", "ULTIMATE", "TAP", "T"),
            item("F", "F", "BATTLE SPELL 1", "TAP", "F"),
            item("G", "G", "BATTLE SPELL 2", "TAP", "G"),
            item("1", "1", "ITEM 1", "TAP", "1"),
            item("2", "2", "ITEM 2", "TAP", "2"),
            item("3", "3", "ITEM 3", "TAP", "3"),
            item("B", "B", "RECALL", "TAP", "B"),
            item("SPACE", "SPACE", "KUNCI KAMERA", "TAP", "SPACE")
        ),
        extraKeys = listOf("4", "5", "6", "C", "V", "TAB", "G", "T")
    )

    private val racing = GameKeyPreset(
        id = "racing_touch",
        title = "RACING / DRIVING",
        description = "Preset racing: steering kiri/kanan, gas, rem, nitro dan kamera. Geser tiap tombol ke kontrol kendaraan.",
        keyboardPreferred = false,
        controls = listOf(
            item("A", "A", "BELOK KIRI", "HOLD", "A"),
            item("D", "D", "BELOK KANAN", "HOLD", "D"),
            item("W", "W", "GAS", "HOLD", "W"),
            item("S", "S", "REM / MUNDUR", "HOLD", "S"),
            item("SPACE", "SPACE", "HANDBRAKE", "HOLD", "SPACE"),
            item("SHIFT", "SHIFT", "NITRO", "TAP", "SHIFT"),
            item("C", "C", "GANTI KAMERA", "TAP", "C"),
            item("R", "R", "RESET KENDARAAN", "TAP", "R")
        ),
        extraKeys = listOf("E", "Q", "1", "2", "3", "TAB", "F")
    )

    private val generic = GameKeyPreset(
        id = "generic_touch",
        title = "UNIVERSAL GAME",
        description = "Preset universal: WASD, lompat, interaksi, aksi dan menu. Sesuaikan posisi tombol dengan HUD game.",
        keyboardPreferred = false,
        controls = listOf(
            item("WASD", "WASD", "GERAK / JOYSTICK", "JOYSTICK", "W", true),
            item("SPACE", "SPACE", "LOMPAT / AKSI", "TAP", "SPACE"),
            item("LMB", "KLIK KIRI", "AKSI UTAMA", "TAP", "LEFT_CLICK"),
            item("RMB", "KLIK KANAN", "AKSI KEDUA", "TAP", "RIGHT_CLICK"),
            item("E", "E", "INTERAKSI", "TAP", "E"),
            item("F", "F", "AKSI", "TAP", "F"),
            item("SHIFT", "SHIFT", "SPRINT / TAHAN", "HOLD", "SHIFT"),
            item("TAB", "TAB", "MENU", "TAP", "TAB")
        ),
        extraKeys = listOf("Q", "R", "C", "X", "Z", "1", "2", "3", "ESC")
    )

    fun detect(context: Context, packageName: String): GameKeyPreset {
        val pkg = packageName.lowercase()
        val label = try {
            context.packageManager.getApplicationInfo(packageName, 0).let {
                context.packageManager.getApplicationLabel(it).toString().lowercase()
            }
        } catch (_: Throwable) { "" }
        val haystack = "$pkg $label"
        val javaLauncher = listOf("pojav", "zalith", "mcinabox", "foldcraft", "boardwalk", "minecraftjava", "tungsten.fcl")
            .any { haystack.replace(" ", "").contains(it) }
        val minecraft = haystack.contains("minecraft") || pkg.contains("mojang") || pkg.contains("minecraft")
        if (minecraft && javaLauncher) return minecraftJava
        if (minecraft) return minecraftBedrock
        if (listOf("mobile legends", "mlbb", "wild rift", "arena of valor", "honor of kings", "hok")
                .any { haystack.contains(it) } || listOf("mobile.legends", "aov", "wildrift", "hok")
                .any { pkg.contains(it) }) return moba
        if (listOf("free fire", "freefire", "pubg", "call of duty", "codm", "battle royale", "blood strike", "standoff")
                .any { haystack.contains(it) } || listOf("freefire", "pubg", "codm", "bloodstrike", "standoff")
                .any { pkg.contains(it) }) return shooter
        if (listOf("racing", "asphalt", "carx", "real racing", "need for speed", "drift")
                .any { haystack.contains(it) }) return racing
        return generic
    }
}
