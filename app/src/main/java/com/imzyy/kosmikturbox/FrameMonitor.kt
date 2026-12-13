package com.imzyy.kosmikturbox

import android.content.Context
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * Samples the currently resumed application's SurfaceFlinger layer.
 * The shell command is executed through Shizuku; an unavailable layer is reported as NA,
 * never converted to a made-up FPS value.
 */
object FrameMonitor {
    @Volatile private var timestatsStarted = false
    private val captureLock = Any()

    fun command(fallbackPackage: String = ""): String {
        val safeFallback = fallbackPackage.filter { it.isLetterOrDigit() || it == '.' || it == '_' }
        val statsInit = synchronized(captureLock) {
            if (!timestatsStarted) {
                timestatsStarted = true
                "dumpsys SurfaceFlinger --timestats -clear -enable >/dev/null 2>&1"
            } else {
                "dumpsys SurfaceFlinger --timestats -enable >/dev/null 2>&1"
            }
        }
        return """
${statsInit}
FALLBACK='${safeFallback}'
FOCUS=§(dumpsys activity activities 2>/dev/null | grep 'topResumedActivity' | grep -v 'null' | head -n 1)
if [ -z "§FOCUS" ]; then FOCUS=§(dumpsys activity activities 2>/dev/null | grep 'mResumedActivity' | grep -v 'null' | head -n 1); fi
APP=§(printf '%s\n' "§FOCUS" | grep -Eo '[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+/' | head -n 1 | cut -d/ -f1)
if [ -z "§APP" ]; then
  FOCUS=§(dumpsys window windows 2>/dev/null | grep 'mCurrentFocus' | head -n 1)
  if [ -z "§FOCUS" ]; then FOCUS=§(dumpsys window windows 2>/dev/null | grep 'mFocusedApp' | head -n 1); fi
  APP=§(printf '%s\n' "§FOCUS" | grep -Eo '[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+/' | head -n 1 | cut -d/ -f1)
fi
if [ -z "§APP" ]; then APP="§FALLBACK"; fi

fps_for() {
  P="§1"
  [ -n "§P" ] || return
  LAYERS=§(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F "§P")
  PREFERRED=§(printf '%s\n' "§LAYERS" | grep -E 'SurfaceView|BLAST|BufferQueue' | head -n 1)
  if [ -z "§PREFERRED" ] && [ -n "§LAYERS" ]; then PREFERRED=§(printf '%s\n' "§LAYERS" | head -n 1); fi
  NOW=§(awk '{printf "%.0f", §1*1000000000}' /proc/uptime)
  RATE=''
  if [ -n "§PREFERRED" ]; then
    RATE=§(dumpsys SurfaceFlinger --latency "§PREFERRED" 2>/dev/null | awk -v now="§NOW" '
      NR > 1 && NF == 3 {
        t = §2 + 0
        if (t > 0 && t < 9223372036854775807 && t <= now && t > now - 2000000000) {
          n++
          if (n == 1) first = t
          last = t
        }
      }
      END {
        if (n >= 2 && last > first) printf "%d", int((n - 1) * 1000000000 / (last - first) + 0.5)
      }')
  fi
  if [ -z "§RATE" ]; then
    # Modern Android: SurfaceFlinger timestats tracks presented frames per layer.
    # The capture is initialized once, then sampled without clearing on every poll.
    RATE=§(dumpsys SurfaceFlinger --timestats -dump 2>/dev/null | awk -v p="§P" '
      function flush() {
        if ((package == p || index(layer, p) > 0) && fps > best) best=fps
      }
      /^[[:space:]]*layerName[[:space:]]*=/ {
        flush(); layer=§0; sub(/^[[:space:]]*layerName[[:space:]]*=[[:space:]]*/, "", layer)
        package=""; fps=0; active=1; next
      }
      /^[[:space:]]*packageName[[:space:]]*=/ { package=§0; sub(/^[[:space:]]*packageName[[:space:]]*=[[:space:]]*/, "", package); next }
      /^[[:space:]]*averageFPS[[:space:]]*=/ { fps=§0; sub(/^[[:space:]]*averageFPS[[:space:]]*=[[:space:]]*/, "", fps); fps+=0; next }
      END { if (active) flush(); if (best >= 1) printf "%d", int(best+0.5) }')
  fi
  if [ -z "§RATE" ]; then
    RATE=§(dumpsys gfxinfo "§P" framestats 2>/dev/null | awk -F, -v now="§NOW" '
      /PROFILEDATA/ { mode++; next }
      mode == 1 && /FrameCompleted/ { for (i=1; i<=NF; i++) if (§i ~ /FrameCompleted/) col=i; next }
      mode == 1 && col > 0 && NF >= col {
        t=§col+0
        if (t>0 && t<now && t>now-2000000000) { n++; if (n==1) first=t; last=t }
      }
      END { if (n>=2 && last>first) printf "%d", int((n-1)*1000000000/(last-first)+0.5) }')
  fi
  case "§RATE" in ''|*[!0-9]*) return ;; esac
  [ "§RATE" -gt 0 ] && printf '%s\n' "§RATE"
}

APP_FPS=§(fps_for "§APP")

# CPU busy percentage over a short /proc/stat sampling interval.
read_cpu() { awk '/^cpu / { idle=§5+§6; total=0; for (i=2; i<=NF; i++) total+=§i; print total, idle; exit }' /proc/stat; }
CPU_BEFORE=§(read_cpu)
sleep 0.12
CPU_AFTER=§(read_cpu)
CPU=§(awk -v b="§CPU_BEFORE" -v a="§CPU_AFTER" 'BEGIN { split(b, B); split(a, A); dt=A[1]-B[1]; di=A[2]-B[2]; if (dt>0) printf "%d", ((dt-di)*100/dt+0.5) }')

# Only report GPU busy percentage when a percentage-style sensor exists.
GPU=''
for F in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/kernel/gpu/gpu_busy /sys/devices/platform/*gpu*/gpu_busy_percentage; do
  [ -r "§F" ] || continue
  V=§(cat "§F" 2>/dev/null | tr -d '\r\n ')
  case "§V" in ''|*[!0-9]*) continue ;; esac
  if [ "§V" -le 100 ] 2>/dev/null; then GPU="§V"; break; fi
done

# Prefer CPU/SOC/GPU thermal zones; battery temperature is shown separately by Android.
THERM=''
for Z in /sys/class/thermal/thermal_zone*; do
  [ -r "§Z/temp" ] || continue
  TYPE=§(cat "§Z/type" 2>/dev/null | tr '[:upper:]' '[:lower:]')
  case "§TYPE" in *cpu*|*soc*|*gpu*|*ap*)
    RAW=§(cat "§Z/temp" 2>/dev/null | tr -d '\r\n ')
    case "§RAW" in ''|*[!0-9]*) continue ;; esac
    THERM=§(awk -v x="§RAW" 'BEGIN { if (x>1000) x=x/1000; else if (x>100) x=x/10; if (x>0 && x<150) printf "%.1f", x }')
    [ -n "§THERM" ] && break
    ;;
  esac
done
if [ -z "§THERM" ]; then
  THERM=§(dumpsys thermalservice 2>/dev/null | awk 'tolower(§0) ~ /(cpu|gpu|soc|ap)/ && match(§0, /mValue=[0-9.]+/) { v=substr(§0, RSTART+7, RLENGTH-7)+0; if (v>0 && v<150) { printf "%.1f", v; exit } }')
fi

printf 'APP_PKG:%s\n' "§APP"
printf 'APP_FPS:%s\n' "§{APP_FPS:-NA}"
printf 'CPU:%s\n' "§{CPU:-NA}"
printf 'GPU:%s\n' "§{GPU:-NA}"
printf 'THERM:%s\n' "§{THERM:-NA}"
""".trimIndent().replace('§', '$')
    }

    /** Lightweight foreground-package probe used while external shortcut buttons are armed. */
    fun foregroundPackageCommand(): String = """
FOCUS=§(dumpsys activity activities 2>/dev/null | grep 'topResumedActivity' | grep -v 'null' | head -n 1)
if [ -z "§FOCUS" ]; then FOCUS=§(dumpsys activity activities 2>/dev/null | grep 'mResumedActivity' | grep -v 'null' | head -n 1); fi
if [ -z "§FOCUS" ]; then FOCUS=§(dumpsys window windows 2>/dev/null | grep 'mCurrentFocus' | head -n 1); fi
APP=§(printf '%s\n' "§FOCUS" | grep -Eo '[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+/' | head -n 1 | cut -d/ -f1)
printf 'FOREGROUND_PKG:%s\n' "§APP"
""".trimIndent().replace('§', '$')

    fun stopCapture() {
        val shouldStop = synchronized(captureLock) {
            if (!timestatsStarted) false else { timestatsStarted = false; true }
        }
        if (shouldStop) kotlin.concurrent.thread { Engine.sh("dumpsys SurfaceFlinger --timestats -disable") }
    }
}

/** Keeps the highest configured frame cap that has remained stable for the active game. */
object FramePacer {
    private var lowSamples = 0

    private fun maximumCap(context: Context): Int {
        val modeIndex = Engine.prefs(context).getInt("mode", 1).coerceIn(0, Engine.modes.lastIndex)
        val modeCap = Engine.modes[modeIndex].fps
        val hz = try {
            val wm = context.getSystemService(WindowManager::class.java)
            wm.defaultDisplay?.refreshRate?.roundToInt() ?: 60
        } catch (_: Throwable) { 60 }
        return minOf(modeCap, hz.coerceAtLeast(30)).coerceIn(30, 120)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        lowSamples = 0
        Engine.prefs(context).edit()
            .putBoolean("auto_frame", enabled)
            .apply()
        if (enabled) {
            // Auto Frame and a fixed manual cap are mutually exclusive.
            Engine.prefs(context).edit().putBoolean("manual_frame_cap_enabled", false).apply()
            val cap = maximumCap(context)
            Engine.prefs(context).edit().putInt("auto_frame_cap", cap).apply()
            val selected = Engine.pkg(context)
            if (selected.isNotBlank()) applyCap(context, selected, cap, "Stabilizer aktif")
            else Engine.say("Auto Frame aktif • menunggu game terdeteksi")
        } else {
            val mode = Engine.modes[Engine.prefs(context).getInt("mode", 1).coerceIn(0, Engine.modes.lastIndex)]
            val selected = Engine.pkg(context)
            if (selected.isNotBlank()) Engine.applyMode(context, mode)
            Engine.say("Auto Frame dimatikan • mode awal dipulihkan")
        }
    }

    fun isEnabled(context: Context) = Engine.prefs(context).getBoolean("auto_frame", false)

    /** Applies a fixed maximum cap; it does not dynamically lower the requested cap. */
    fun setManualCap(context: Context, requestedCap: Int): String {
        if (!Engine.ready()) return "Shizuku belum aktif atau izinnya belum diberikan."
        val gamePackage = Engine.pkg(context)
        if (!gamePackage.matches(Regex("[A-Za-z0-9_.]+"))) return "Pilih game yang valid pada tab Game terlebih dahulu."
        val refreshHz = try {
            context.getSystemService(WindowManager::class.java)?.defaultDisplay?.refreshRate?.roundToInt() ?: 60
        } catch (_: Throwable) { 60 }
        val cap = minOf(requestedCap.coerceIn(30, 120), refreshHz.coerceIn(30, 120))
        lowSamples = 0
        Engine.prefs(context).edit()
            .putBoolean("auto_frame", false)
            .putBoolean("manual_frame_cap_enabled", true)
            .putInt("manual_frame_cap", cap)
            .putString("auto_frame_pkg", gamePackage)
            .apply()
        Engine.run("Frame limit maksimum $cap FPS", "cmd game set --mode performance --downscale 1.0 --fps $cap $gamePackage")
        return "Permintaan limit maksimum $cap FPS dikirim untuk $gamePackage. FPS aktual tetap mengikuti kemampuan HP dan game."
    }

    fun clearManualCap(context: Context): String {
        Engine.prefs(context).edit().putBoolean("manual_frame_cap_enabled", false).apply()
        val gamePackage = Engine.pkg(context)
        if (gamePackage.isNotBlank()) {
            val mode = Engine.modes[Engine.prefs(context).getInt("mode", 1).coerceIn(0, Engine.modes.lastIndex)]
            Engine.applyMode(context, mode)
        }
        return "Limit manual dihapus; profil mode yang dipilih dipulihkan."
    }

    fun onSample(context: Context, gamePackage: String, fps: Int): String? {
        if (!isEnabled(context) || fps <= 0 || gamePackage.isBlank()) return null
        val p = Engine.prefs(context)
        val maxCap = maximumCap(context)
        val steps = listOf(30, 45, 60, 90, 120).filter { it <= maxCap }.ifEmpty { listOf(30) }
        if (p.getString("auto_frame_pkg", "") != gamePackage) {
            p.edit().putString("auto_frame_pkg", gamePackage).putInt("auto_frame_cap", maxCap).apply()
            applyCap(context, gamePackage, maxCap, "Auto Frame • game terdeteksi, cap $maxCap FPS")
            lowSamples = 0
            return "target $maxCap FPS"
        }
        val current = p.getInt("auto_frame_cap", maxCap).coerceIn(steps.first(), maxCap)
        var next = current
        if (fps < current * 0.84f) lowSamples++ else lowSamples = 0
        if (lowSamples >= 3) {
            next = steps.lastOrNull { it < current } ?: current
            lowSamples = 0
        }
        if (next == current) return null
        p.edit().putInt("auto_frame_cap", next).apply()
        applyCap(context, gamePackage, next, "Frame stabilizer • target $next FPS")
        return "target $next FPS"
    }

    private fun applyCap(context: Context, packageName: String, fps: Int, label: String) {
        if (packageName.isBlank()) return
        Engine.run(label, "cmd game set --mode performance --downscale 1.0 --fps $fps $packageName")
    }
}
