package com.imzyy.kosmikturbox

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Process
import kotlin.math.roundToInt

/**
 * Small Shizuku app_process worker. It runs with the authorized shell identity and keeps
 * global-output AudioEffect instances alive while the parent app controls it over stdin.
 * This does not capture microphone/audio or execute user-provided shell commands.
 */
object AudioEffectShell {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null

    @JvmStatic
    fun main(args: Array<String>) {
        println("READY|uid=${Process.myUid()}|api=${android.os.Build.VERSION.SDK_INT}")
        System.out.flush()
        try {
            while (true) {
                val line = readLine() ?: break
                val parts = line.trim().split(',')
                val response = try {
                    when (parts.firstOrNull()?.uppercase()) {
                        "CHECK" -> checkEffects()
                        "APPLY" -> {
                            require(parts.size == 7) { "Parameter AudioTune tidak lengkap" }
                            applyTune(
                                bass = parts[1].toInt().coerceIn(0, 100),
                                vocal = parts[2].toInt().coerceIn(0, 100),
                                treble = parts[3].toInt().coerceIn(0, 100),
                                clarity = parts[4].toInt().coerceIn(0, 100),
                                spatial = parts[5].toInt().coerceIn(0, 100),
                                gain = parts[6].toInt().coerceIn(0, 30)
                            )
                        }
                        "OFF" -> {
                            releaseEffects()
                            "OFF|Semua global audio effect dilepas."
                        }
                        "QUIT" -> {
                            releaseEffects()
                            println("BYE|Audio engine dihentikan")
                            System.out.flush()
                            return
                        }
                        else -> "ERROR|Perintah AudioFX tidak dikenal"
                    }
                } catch (t: Throwable) {
                    "ERROR|${t.javaClass.simpleName}: ${t.message ?: "AudioFX gagal"}".replace('|', '/')
                }
                println(response)
                System.out.flush()
            }
        } catch (t: Throwable) {
            System.err.println("AudioEffectShell stopped: ${t.message}")
        } finally {
            releaseEffects()
        }
    }

    private fun checkEffects(): String {
        val checks = mutableListOf<String>()

        // A zero-strength enable probe verifies both ownership and an actual usable effect path.
        // The effect is disabled and released immediately, before any paid option is offered.
        fun check(name: String, create: () -> AudioEffect, neutralProbe: (AudioEffect) -> Unit) {
            var effect: AudioEffect? = null
            try {
                effect = create()
                if (!effect.hasControl()) {
                    checks += "$name=NO_CONTROL"
                } else {
                    neutralProbe(effect)
                    effect.enabled = true
                    val enabled = effect.enabled && effect.hasControl()
                    effect.enabled = false
                    checks += "$name=${if (enabled) "CONTROL" else "NO_CONTROL"}"
                }
            } catch (t: Throwable) {
                checks += "$name=UNAVAILABLE(${t.javaClass.simpleName})"
            } finally {
                try { effect?.enabled = false } catch (_: Throwable) {}
                try { effect?.release() } catch (_: Throwable) {}
            }
        }

        check("EQ", { Equalizer(100, 0) }) { raw ->
            val effect = raw as Equalizer
            if (effect.numberOfBands.toInt() > 0) effect.setBandLevel(0, 0)
        }
        check("BASS", { BassBoost(100, 0) }) { raw -> (raw as BassBoost).setStrength(0) }
        check("SPATIAL", { Virtualizer(100, 0) }) { raw -> (raw as Virtualizer).setStrength(0) }
        check("GAIN", { LoudnessEnhancer(0) }) { raw -> (raw as LoudnessEnhancer).setTargetGain(0) }

        val usable = checks.any { it.endsWith("=CONTROL") }
        val effects = try { AudioEffect.queryEffects()?.size ?: 0 } catch (_: Throwable) { -1 }
        return "CHECK|uid=${Process.myUid()}|effects=$effects|${checks.joinToString("; ")}|usable=$usable"
    }

    private fun applyTune(bass: Int, vocal: Int, treble: Int, clarity: Int, spatial: Int, gain: Int): String {
        val active = mutableListOf<String>()
        val failed = mutableListOf<String>()

        try {
            val eq = equalizer ?: Equalizer(100, 0).also { equalizer = it }
            if (!eq.hasControl()) {
                failed += "EQ (kontrol audio ditolak)"
            } else {
                val range = eq.bandLevelRange
                val magnitude = minOf(range[1].toInt().coerceAtLeast(0), (-range[0].toInt()).coerceAtLeast(0)).coerceAtLeast(1)
                for (index in 0 until eq.numberOfBands.toInt()) {
                    val hz = eq.getCenterFreq(index.toShort()) / 1000f
                    val value = when {
                        hz < 180f -> bass
                        hz < 1_000f -> vocal
                        hz < 5_000f -> clarity
                        else -> treble
                    }
                    val level = (((value - 50) / 50f) * magnitude).roundToInt()
                        .coerceIn(range[0].toInt(), range[1].toInt())
                    eq.setBandLevel(index.toShort(), level.toShort())
                }
                eq.enabled = true
                if (eq.enabled && eq.hasControl()) active += "Equalizer" else failed += "EQ (tidak aktif)"
            }
        } catch (t: Throwable) { failed += "EQ (${t.javaClass.simpleName})" }

        try {
            val effect = bassBoost ?: BassBoost(100, 0).also { bassBoost = it }
            if (!effect.hasControl()) failed += "Bass (kontrol ditolak)" else {
                effect.setStrength((bass.coerceIn(0, 100) * 10).toShort())
                effect.enabled = true
                if (effect.enabled && effect.hasControl()) active += "Bass" else failed += "Bass (tidak aktif)"
            }
        } catch (t: Throwable) { failed += "Bass (${t.javaClass.simpleName})" }

        try {
            val effect = virtualizer ?: Virtualizer(100, 0).also { virtualizer = it }
            if (!effect.hasControl()) failed += "Spatial (kontrol ditolak)" else {
                effect.setStrength((spatial.coerceIn(0, 100) * 10).toShort())
                effect.enabled = true
                if (effect.enabled && effect.hasControl()) active += "Spatial" else failed += "Spatial (tidak aktif)"
            }
        } catch (t: Throwable) { failed += "Spatial (${t.javaClass.simpleName})" }

        try {
            val effect = loudness ?: LoudnessEnhancer(0).also { loudness = it }
            if (!effect.hasControl()) failed += "Gain (kontrol ditolak)" else {
                // Keep output boost conservative: 0..30 slider units => at most +3 dB.
                effect.setTargetGain(gain.coerceIn(0, 30) * 10)
                effect.enabled = true
                if (effect.enabled && effect.hasControl()) active += "Output gain" else failed += "Gain (tidak aktif)"
            }
        } catch (t: Throwable) { failed += "Gain (${t.javaClass.simpleName})" }

        return if (active.isEmpty()) {
            "ERROR|AudioFlinger tidak memberi kontrol global. Gagal: ${failed.joinToString(", ")}. Coba cek Shizuku/ROM."
        } else {
            "APPLIED|Aktif: ${active.joinToString(" • ")}" +
                if (failed.isNotEmpty()) " | Tidak didukung: ${failed.joinToString(", ")}" else " | Semua efek yang tersedia aktif"
        }
    }

    private fun releaseEffects() {
        listOfNotNull(equalizer, bassBoost, virtualizer, loudness).forEach { effect ->
            try { effect.enabled = false } catch (_: Throwable) {}
            try { effect.release() } catch (_: Throwable) {}
        }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudness = null
    }
}
