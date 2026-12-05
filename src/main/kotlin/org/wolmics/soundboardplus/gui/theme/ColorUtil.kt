package org.wolmics.soundboardplus.gui.theme

object ColorUtil {

    // Replaces a color's alpha channel while keeping its RGB.
    fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    // Linear per-channel blend between two colors. Result is fully opaque.
    fun mix(a: Int, b: Int, t: Float): Int {
        fun channel(shift: Int): Int {
            val ca = (a shr shift) and 0xFF
            val cb = (b shr shift) and 0xFF
            return (ca + (cb - ca) * t + 0.5f).toInt().coerceIn(0, 255)
        }
        return 0xFF000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    // @param h hue in degrees (0..360), [s] and [v] in 0..1. Returns opaque 0xFFRRGGBB.
    fun hsvToRgb(h: Float, s: Float, v: Float): Int {
        val hh = (((h % 360f) + 360f) % 360f) / 60f
        val i = hh.toInt().coerceIn(0, 5)
        val f = hh - i
        val p = v * (1f - s)
        val q = v * (1f - s * f)
        val t = v * (1f - s * (1f - f))
        val r: Float
        val g: Float
        val b: Float
        when (i) {
            0 -> { r = v; g = t; b = p }
            1 -> { r = q; g = v; b = p }
            2 -> { r = p; g = v; b = t }
            3 -> { r = p; g = q; b = v }
            4 -> { r = t; g = p; b = v }
            else -> { r = v; g = p; b = q }
        }
        return 0xFF000000.toInt() or
                ((r * 255f + 0.5f).toInt().coerceIn(0, 255) shl 16) or
                ((g * 255f + 0.5f).toInt().coerceIn(0, 255) shl 8) or
                (b * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    // Returns [hue 0..360, saturation 0..1, value 0..1].
    fun rgbToHsv(rgb: Int): FloatArray {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min

        var h = when {
            d == 0f -> 0f
            max == r -> 60f * (((g - b) / d) % 6f)
            max == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        if (h < 0f) h += 360f

        val s = if (max == 0f) 0f else d / max
        return floatArrayOf(h, s, max)
    }

    fun isHexChar(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    // Accepts "#RRGGBB", "RRGGBB", "#RGB" or "RGB". Returns opaque 0xFFRRGGBB, or null if invalid.
    fun parseHex(text: String): Int? {
        var t = text.trim().removePrefix("#")
        if (t.length == 3) t = t.map { "$it$it" }.joinToString("")
        if (t.length != 6 || !t.all { isHexChar(it) }) return null
        val value = t.toIntOrNull(16) ?: return null
        return 0xFF000000.toInt() or value
    }

    fun toHex(rgb: Int): String = "#%06X".format(rgb and 0xFFFFFF)
}