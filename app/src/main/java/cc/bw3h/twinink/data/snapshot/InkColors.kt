package cc.bw3h.twinink.data.snapshot

/**
 * Parses `#RRGGBB` or `#AARRGGBB` ink colors to packed ARGB without
 * depending on [android.graphics.Color], so unit tests can run on the JVM.
 */
fun parseColorArgb(hex: String): Int {
    val raw = hex.trim().removePrefix("#")
    val value = raw.toLong(16)
    return when (raw.length) {
        6 -> (0xFF000000 or value).toInt()
        8 -> value.toInt()
        else -> 0xFFE8E4D9.toInt()
    }
}
