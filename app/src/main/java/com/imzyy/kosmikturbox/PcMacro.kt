package com.imzyy.kosmikturbox

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.Locale
import kotlin.concurrent.thread

/** PC-key macro steps used by the one-tap Macro Pad editor. */
data class PcMacroStep(
    val action: String,
    val spec: String = "",
    val durationMs: Int = 120
)

object PcMacroStore {
    private const val PREFIX = "mpads_pc_macro_"

    fun load(c: Context, slot: Int): List<PcMacroStep> {
        val raw = Engine.prefs(c).getString(PREFIX + slot.coerceIn(1, Macro.MAX_SLOT), "") ?: ""
        return raw.split(';').mapNotNull { row ->
            val p = row.split(',', limit = 3)
            if (p.size != 3) return@mapNotNull null
            val action = p[0].uppercase(Locale.ROOT)
            val spec = p[1].uppercase(Locale.ROOT).take(32)
            val duration = p[2].toIntOrNull()?.coerceIn(40, 8000) ?: 120
            if (action !in ACTIONS) return@mapNotNull null
            if (action in setOf("TAP", "HOLD") && !validKeySpec(spec)) return@mapNotNull null
            PcMacroStep(action, spec, duration)
        }.take(120)
    }

    fun save(c: Context, slot: Int, steps: List<PcMacroStep>) {
        val safe = steps.take(120).filter { step ->
            step.action in ACTIONS &&
                (step.action !in setOf("TAP", "HOLD") || validKeySpec(step.spec))
        }
        val raw = safe.joinToString(";") {
            "${it.action},${it.spec.uppercase(Locale.ROOT).replace(',', ' ').replace(';', ' ')},${it.durationMs.coerceIn(40, 8000)}"
        }
        Engine.prefs(c).edit().putString(PREFIX + slot.coerceIn(1, Macro.MAX_SLOT), raw).apply()
    }

    fun clear(c: Context, slot: Int) {
        Engine.prefs(c).edit().remove(PREFIX + slot.coerceIn(1, Macro.MAX_SLOT)).apply()
    }

    fun count(c: Context, slot: Int): Int = load(c, slot).size
    fun hasSteps(c: Context, slot: Int): Boolean = count(c, slot) > 0

    fun validKeySpec(raw: String): Boolean {
        val tokens = raw.trim().uppercase(Locale.ROOT).split('+').map { it.trim() }.filter { it.isNotEmpty() }
        return tokens.isNotEmpty() && tokens.size <= 4 && tokens.all { KeyMap.code(it) != null }
    }

    fun codeLine(step: PcMacroStep): String = when (step.action) {
        "TAP" -> "PRESS ${step.spec}  // ${step.durationMs}ms"
        "HOLD" -> "HOLD  ${step.spec}  // ${step.durationMs}ms"
        "WAIT" -> "WAIT  ${step.durationMs}ms"
        else -> "// UNKNOWN"
    }

    val ACTIONS = setOf("TAP", "HOLD", "WAIT")
}

/** Executes PC keyboard key-down/up events through the existing Shizuku InputManager bridge. */
object PcMacroRunner {
    @Volatile var running: Boolean = false
        private set
    @Volatile private var generation = 0
    private val main = Handler(Looper.getMainLooper())

    fun runSlot(c: Context, slot: Int, onComplete: (Boolean) -> Unit = {}) {
        val no = slot.coerceIn(1, Macro.MAX_SLOT)
        if (running || Macro.running) Macro.stop()
        if (!Engine.prefs(c).getBoolean("mpad_mobilador_mode", false)) {
            Engine.say("Aktifkan MODE MOBILADOR pada tab PC CODE terlebih dahulu")
            return
        }
        val accountStore = AccountStore(c)
        val account = accountStore.currentUser()
        if (account == null || (!account.isOwner && !accountStore.hasFeature(account.username, FeatureIds.MACRO_BANTU))) {
            Engine.say("Macro PC memerlukan akses Macro Bantu")
            return
        }
        val steps = PcMacroStore.load(c, no)
        if (steps.isEmpty()) {
            Engine.say("PC CODE M$no masih kosong")
            return
        }
        if (!KeyInjector.available()) {
            Engine.say("PC CODE perlu Shizuku aktif dan diizinkan untuk Kosmik TurboX")
            return
        }

        val loops = Engine.prefs(c).getInt("mpad_loop_$no", 1).coerceIn(0, 1000)
        val my = ++generation
        running = true
        Engine.say("PC CODE M$no berjalan • keyboard mapping")
        thread(name = "KosmikPcMacro-$no-$my") {
            var success = true
            var round = 0
            try {
                while (running && generation == my && (loops == 0 || round < loops)) {
                    for (step in steps) {
                        if (!running || generation != my) break
                        val ok = execute(step, my)
                        if (!ok) {
                            success = false
                            break
                        }
                    }
                    if (!success) break
                    round++
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                success = false
            } catch (_: Throwable) {
                success = false
            } finally {
                KeyInjector.releaseAll()
                if (generation == my) {
                    running = false
                    val completed = success && round > 0
                    main.post {
                        if (!completed) Engine.say(if (success) "PC CODE dihentikan" else "PC CODE gagal • periksa Shizuku dan input game")
                        else Engine.say("PC CODE M$no selesai • $round putaran")
                        onComplete(completed)
                    }
                }
            }
        }
    }

    private fun execute(step: PcMacroStep, my: Int): Boolean {
        val spec = step.spec
        if (step.action == "WAIT") return pause(step.durationMs.toLong(), my)
        if (step.action !in PcMacroStore.ACTIONS || !KeyInjector.press(spec, true, 1, 1)) return false
        val hold = if (step.action == "TAP") 65L else step.durationMs.toLong()
        val waited = pause(hold, my)
        val released = KeyInjector.press(spec, false, 1, 1)
        return waited && released
    }

    private fun pause(ms: Long, my: Int): Boolean {
        var left = ms.coerceAtLeast(0L)
        while (left > 0L && running && generation == my) {
            val slice = minOf(left, 35L)
            Thread.sleep(slice)
            left -= slice
        }
        return running && generation == my
    }

    fun stop() {
        running = false
        generation++
        KeyInjector.releaseAll()
    }
}
