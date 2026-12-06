package com.imzyy.kosmikturbox

/**
 * Membaca posisi sentuhan layar lewat `getevent` (Shizuku) supaya cursor bisa mengikuti jari
 * di game / aplikasi mana pun tanpa menghalangi sentuhan. Hanya koordinat sentuhan yang dipakai;
 * tidak ada yang disimpan atau dikirim ke mana pun.
 * onMove menerima posisi ternormalisasi 0..1 pada orientasi natural panel layar.
 */
class TouchFollower(private val onMove: (Float, Float) -> Unit) {
    private class Dev(val path: String, val maxX: Int, val maxY: Int, val name: String)

    @Volatile private var running = false
    @Volatile private var proc: Process? = null

    fun start(onError: (String) -> Unit) {
        if (running) return
        running = true
        Thread {
            try {
                val dev = findDevice()
                if (dev == null) { onError("Cursor ikut jari: layar sentuh tidak terbaca lewat getevent"); return@Thread }
                val p = Engine.proc("getevent -l ${dev.path}")
                if (p == null) { onError("Cursor ikut jari: Shizuku menolak membuka getevent"); return@Thread }
                proc = p
                val reader = p.inputStream.bufferedReader()
                var x = -1; var y = -1; var dirty = false
                while (running) {
                    val line = reader.readLine() ?: break
                    when {
                        line.contains("ABS_MT_POSITION_X") -> { x = lastHex(line) ?: x; dirty = true }
                        line.contains("ABS_MT_POSITION_Y") -> { y = lastHex(line) ?: y; dirty = true }
                        line.contains("SYN_REPORT") -> {
                            if (dirty && x >= 0 && y >= 0) {
                                onMove((x.toFloat() / dev.maxX).coerceIn(0f, 1f), (y.toFloat() / dev.maxY).coerceIn(0f, 1f))
                            }
                            dirty = false
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                try { proc?.destroy() } catch (_: Throwable) {}
                proc = null
                running = false
            }
        }.start()
    }

    fun stop() {
        running = false
        try { proc?.destroy() } catch (_: Throwable) {}
        proc = null
    }

    private fun lastHex(line: String): Int? =
        line.trim().split(Regex("\\s+")).lastOrNull()?.toLongOrNull(16)?.toInt()

    private fun findDevice(): Dev? {
        val out = Engine.sh("getevent -lp")
        val maxRx = Regex("max\\s+(\\d+)")
        val found = ArrayList<Dev>()
        var path = ""; var name = ""; var mx = 0; var my = 0
        fun flush() { if (path.isNotEmpty() && mx > 0 && my > 0) found.add(Dev(path, mx, my, name)) }
        out.lineSequence().forEach { raw ->
            val l = raw.trim()
            when {
                l.startsWith("add device") -> { flush(); path = l.substringAfter(":").trim(); name = ""; mx = 0; my = 0 }
                l.startsWith("name:") -> name = l.substringAfter(":").trim().trim('"')
                l.contains("ABS_MT_POSITION_X") -> mx = maxRx.find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                l.contains("ABS_MT_POSITION_Y") -> my = maxRx.find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            }
        }
        flush()
        return found.firstOrNull { it.name.contains("touch", true) } ?: found.firstOrNull()
    }
}
