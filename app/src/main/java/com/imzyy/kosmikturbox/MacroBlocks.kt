package com.imzyy.kosmikturbox

/** Shared labels, help text, and visual colors for the block-based Macro / Macro Bantu editor. */
object MacroBlocks {
    data class Definition(val type: String, val title: String, val help: String, val color: Int, val defaultValue: Int)

    val definitions = listOf(
        Definition("TAP", "KLIK", "Ketuk satu kali pada satu titik.", 0xFF168C69.toInt(), 0),
        Definition("DOUBLE", "DOUBLE KLIK", "Ketuk dua kali dengan jeda yang bisa diatur.", 0xFF178D91.toInt(), 100),
        Definition("MULTI", "MULTI KLIK", "Ulangi ketukan 2–10 kali di titik yang sama.", 0xFF249B83.toInt(), 3),
        Definition("TAHAN", "TEKAN LAMA", "Tahan satu lokasi selama durasi yang dipilih.", 0xFFD28A32.toInt(), 500),
        Definition("GESER", "SWIPE", "Geser cepat dari titik awal ke titik tujuan.", 0xFF397DD1.toInt(), 350),
        Definition("DRAG", "DRAG TOUCH", "Sentuhan turun, ditahan sambil bergerak, lalu dilepas di titik tujuan.", 0xFF2D8CCB.toInt(), 600),
        Definition("SPAM", "MULTI TEKAN", "Ketuk berulang 1–50 kali memakai interval FLICKER dari menu Pelicin.", 0xFF8855C7.toInt(), 10),
        Definition("FLICKER", "FLICKER", "Ketuk berulang dengan interval FLICKER dari menu PELICIN; jumlahnya bisa diatur.", 0xFFB24D9A.toInt(), 12),
        Definition("TUNGGU", "JEDA", "Tunggu sebelum menjalankan blok berikutnya.", 0xFF687382.toInt(), 500)
    )

    fun definition(type: String) = definitions.firstOrNull { it.type == type } ?: definitions.first()
    fun description(type: String): String = definition(type).help
    fun detail(step: Step): String = when (step.t) {
        "TUNGGU" -> "Tunggu ${step.p} ms"
        "GESER", "DRAG" -> "Dari ${step.x}, ${step.y} ke ${step.x2}, ${step.y2} • ${step.p} ms"
        "DOUBLE" -> "${step.x}, ${step.y} • jeda ${step.p} ms"
        "MULTI", "SPAM", "FLICKER" -> "${step.x}, ${step.y} • ${step.p} kali"
        "TAHAN" -> "${step.x}, ${step.y} • ${step.p} ms"
        else -> "${step.x}, ${step.y}"
    }
}
