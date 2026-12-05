package org.wolmics.soundboardplus.gui.theme

object ThemeFactory {

    // Smallest HSV value a custom accent may have, so a near-black pick stays visible on the dark panel.
    private const val MIN_ACCENT_VALUE = 0.45f

    // Full palette for the given accent pair. Colors are packed ARGB ints.
    fun create(name: String, accentDeep: Int, accent: Int): SoundboardTheme {
        val danger = 0xFFE85C5C.toInt()
        val dangerHover = 0xFFFF6F6F.toInt()

        return SoundboardTheme(
            name = name,
            overlayDim = 0x99000000.toInt(),
            panelBg = 0xD0202020.toInt(),
            panelBorder = 0xFF3A3A3A.toInt(),
            listBg = 0x00000000,
            tooltipBg = 0xF2141414.toInt(),
            hoverWash = 0x14FFFFFF,
            buttonBg = 0xA82B2B2B.toInt(),
            buttonHoverBg = 0xCC404040.toInt(),
            buttonBorder = 0xFF555555.toInt(),
            buttonDisabledBg = 0x552B2B2B.toInt(),
            buttonDisabledBorder = 0xFF3A3A3A.toInt(),
            tabBg = 0xA0282828.toInt(),
            tabHoverBg = 0xCC404040.toInt(),
            tabBorder = 0xFF555555.toInt(),
            tabActiveBg = ColorUtil.withAlpha(accent, 0x33),
            tabActiveBorder = accent,
            inputBg = 0x662A2A2A.toInt(),
            inputBorder = 0xFF555555.toInt(),
            inputBorderFocused = accent,
            accent = accent,
            accentFill = ColorUtil.withAlpha(accent, 0x33),
            accentFillHover = ColorUtil.withAlpha(accent, 0x59),
            accentDeep = accentDeep,
            textPrimary = 0xFFEDEDED.toInt(),
            textSecondary = 0xFFAAAAAA.toInt(),
            textDisabled = 0xFF6B6B6B.toInt(),
            danger = danger,
            dangerHover = dangerHover,
            dangerFill = ColorUtil.withAlpha(danger, 0x33),
            dangerFillHover = ColorUtil.withAlpha(danger, 0x59),
        )
    }

    // Palette for an arbitrary accent color picked in the color picker.
    fun custom(rgb: Int): SoundboardTheme {
        val accent = readableAccent(rgb)
        val deep = ColorUtil.mix(accent, 0xFF000000.toInt(), 0.6f)
        return create("Custom", deep, accent)
    }

    // Returns the accent to draw for a picked color
    private fun readableAccent(rgb: Int): Int {
        val opaque = 0xFF000000.toInt() or (rgb and 0xFFFFFF)
        val hsv = ColorUtil.rgbToHsv(opaque)
        if (hsv[2] >= MIN_ACCENT_VALUE) return opaque
        return ColorUtil.hsvToRgb(hsv[0], hsv[1], MIN_ACCENT_VALUE)
    }
}
