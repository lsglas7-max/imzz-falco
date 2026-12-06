package com.imzyy.kosmikturbox

import android.content.Context
import android.view.WindowManager
import kotlin.math.roundToInt

/** Reads real app-layer frame timestamps from SurfaceFlinger. */
object FrameMonitor {
    fun command(packageName: String): String {
        // packageName comes from PackageManager's installed-app list / the selected game.
        val safePackage = packageName.filter { it.isLetterOrDigit() || it == '.' || it == '_' }
        return """
P='$safePackage'
if [ -z "§P" ]; then echo FPS:NA; else
  L=§(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F "§P" | grep -E 'SurfaceView|BLAST|§P' | head -n 1)
  if [ -z "§L" ]; then echo FPS:NA; else
    U=§(awk '{printf "%.0f", §1*1000000000}' /proc/uptime)
    dumpsys SurfaceFlinger --latency "§L" 2>/dev/null | awk -v up="§U" '
      NR>1 && NF>=2 { t=§2+0; if (t>0 && t<9223372036854775807 && t<=up && t>up-2500000000) a[++n]=t }
      END { if (n<2 || a[n]<=a[1]) print "FPS:NA"; else printf "FPS:%d\n", int((n-1)*1000000000/(a[n]-a[1])+0.5) }
    '
  fi
fi
C=§(dumpsys cpuinfo 2>/dev/null | grep -m1 TOTAL | sed -n 's/.*\([0-9.][0-9.]*\)% TOTAL.*/\1/p')
for f in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/kernel/gpu/gpu_busy; do
  if [ -r "§f" ]; then G=§(cat "§f" 2>/dev/null); break; fi
done
T=§(dumpsys thermalservice 2>/dev/null | sed -n 's/.*mValue=\([0-9.]*\).*/\1/p' | head -n 1)
if [ -z "§T" ]; then
  for z in /sys/class/thermal/thermal_zone*; do
    [ -r "§z/temp" ] || continue
    typ=§(cat "§z/type" 2>/dev/null)
    case "§typ" in *cpu*|*soc*|*gpu*|*ap*|*skin*) v=§(cat "§z/temp" 2>/dev/null); if [ -n "§v" ]; then T=§(awk -v x="§v" 'BEGIN { if (x>1000) x=x/1000; printf "%.1f",x }'); break; fi;; esac
  done
fi
echo CPU:§{C:-NA}
echo GPU:§{G:-NA}
echo THERM:§{T:-NA}
""".trimIndent().replace('§', '$')
    }
}

/** Keeps the highest frame cap that has remained stable, instead of forcing an impossible FPS. */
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
        Engine.prefs(context).edit().putBoolean("auto_frame", enabled).apply()
        if (enabled) {
            val cap = maximumCap(context)
            Engine.prefs(context).edit().putInt("auto_frame_cap", cap).apply()
            applyCap(context, cap, "Stabilizer aktif")
        } else {
            val mode = Engine.modes[Engine.prefs(context).getInt("mode", 1).coerceIn(0, Engine.modes.lastIndex)]
            Engine.applyMode(context, mode)
            Engine.say("Auto Frame dimatikan • mode awal dipulihkan")
        }
    }

    fun isEnabled(context: Context) = Engine.prefs(context).getBoolean("auto_frame", false)

    fun onSample(context: Context, fps: Int): String? {
        if (!isEnabled(context) || fps <= 0 || Engine.pkg(context).isBlank()) return null
        val p = Engine.prefs(context)
        val gamePackage = Engine.pkg(context)
        val maxCap = maximumCap(context)
        val steps = listOf(30, 45, 60, 90, 120).filter { it <= maxCap }.ifEmpty { listOf(30) }
        if (p.getString("auto_frame_pkg", "") != gamePackage) {
            p.edit().putString("auto_frame_pkg", gamePackage).putInt("auto_frame_cap", maxCap).apply()
            applyCap(context, maxCap, "Auto Frame • game terdeteksi, cap $maxCap FPS")
            lowSamples = 0
            return "target $maxCap FPS"
        }
        val current = p.getInt("auto_frame_cap", maxCap).coerceIn(steps.first(), maxCap)
        var next = current

        if (fps < current * 0.84f) {
            lowSamples++
        } else {
            lowSamples = 0
        }

        if (lowSamples >= 3) {
            next = steps.lastOrNull { it < current } ?: current
            lowSamples = 0
        }

        if (next == current) return null
        p.edit().putInt("auto_frame_cap", next).apply()
        applyCap(context, next, "Frame stabilizer • target $next FPS")
        return "target $next FPS"
    }

    private fun applyCap(context: Context, fps: Int, label: String) {
        val packageName = Engine.pkg(context)
        if (packageName.isBlank()) {
            Engine.say("Pilih game dulu untuk Auto Frame")
            return
        }
        Engine.run(label, "cmd game set --mode performance --downscale 1.0 --fps $fps $packageName")
    }
}
