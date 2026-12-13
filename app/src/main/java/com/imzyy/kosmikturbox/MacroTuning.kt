package com.imzyy.kosmikturbox

import android.content.Context
import java.util.Locale

/** Per-Macro-Pad speed and swipe tuning. Each M slot keeps its own independent values. */
data class MacroTuning(
    val profile: String = "CUSTOM",
    val flickerMs: Int = 80,
    val speed: Float = 1f,
    val gapMs: Int = 80,
    val swipeCurvePercent: Int = 0
) {
    fun safe(): MacroTuning = copy(
        profile = profile.uppercase(Locale.ROOT).take(24),
        flickerMs = flickerMs.coerceIn(0, 3000),
        speed = speed.coerceIn(0.25f, 4f),
        gapMs = gapMs.coerceIn(0, 5000),
        swipeCurvePercent = swipeCurvePercent.coerceIn(-35, 35)
    )
}

object MacroTuningStore {
    private const val PREFIX = "mpad_tuning_"

    val profiles = listOf("FLICKER", "ULTRAMEN", "LOYO", "FLASHER FLICKED", "LAMBAT KALI", "CUSTOM")

    fun preset(name: String): MacroTuning = when (name.uppercase(Locale.ROOT)) {
        "FLICKER" -> MacroTuning("FLICKER", flickerMs = 55, speed = 1.5f, gapMs = 0, swipeCurvePercent = 0)
        "ULTRAMEN" -> MacroTuning("ULTRAMEN", flickerMs = 35, speed = 3.2f, gapMs = 0, swipeCurvePercent = 0)
        "LOYO" -> MacroTuning("LOYO", flickerMs = 220, speed = 0.70f, gapMs = 160, swipeCurvePercent = 0)
        "FLASHER", "FLASHER FLICKED" -> MacroTuning("FLASHER FLICKED", flickerMs = 75, speed = 1.8f, gapMs = 25, swipeCurvePercent = 14)
        "LAMBAT", "LAMBAT KALI" -> MacroTuning("LAMBAT KALI", flickerMs = 420, speed = 0.45f, gapMs = 280, swipeCurvePercent = 0)
        else -> MacroTuning()
    }.safe()

    fun load(context: Context, slot: Int): MacroTuning {
        val p = Engine.prefs(context)
        val key = PREFIX + slot.coerceIn(1, Macro.MAX_SLOT) + "_"
        return MacroTuning(
            profile = p.getString(key + "profile", "CUSTOM") ?: "CUSTOM",
            flickerMs = p.getInt(key + "flicker", 80),
            speed = p.getFloat(key + "speed", 1f),
            gapMs = p.getInt(key + "gap", 80),
            swipeCurvePercent = p.getInt(key + "curve", 0)
        ).safe()
    }

    fun save(context: Context, slot: Int, value: MacroTuning) {
        val safe = value.safe()
        val key = PREFIX + slot.coerceIn(1, Macro.MAX_SLOT) + "_"
        Engine.prefs(context).edit()
            .putBoolean(key + "configured", true)
            .putString(key + "profile", safe.profile)
            .putInt(key + "flicker", safe.flickerMs)
            .putFloat(key + "speed", safe.speed)
            .putInt(key + "gap", safe.gapMs)
            .putInt(key + "curve", safe.swipeCurvePercent)
            .apply()
    }

    /** Returns null until the user explicitly saves tuning for this slot. */
    fun loadConfigured(context: Context, slot: Int): MacroTuning? {
        val key = PREFIX + slot.coerceIn(1, Macro.MAX_SLOT) + "_configured"
        if (!Engine.prefs(context).getBoolean(key, false)) return null
        return load(context, slot)
    }
}
