package org.wolmics.soundboardplus.gui.theme

// Build in Themes choices
enum class ThemePreset(val displayName: String, val accentDeep: Int, val accent: Int) {
    GREEN("Green", 0xFF255B2E.toInt(), 0xFF50B862.toInt()),
    PURPLE("Purple", 0xFF4B2E6E.toInt(), 0xFFBB8CFF.toInt()),
    RED("Red", 0xFF6B2323.toInt(), 0xFFFF6B6B.toInt()),
    BLUE("Blue", 0xFF1E4D74.toInt(), 0xFF6BC5FF.toInt()),
    ORANGE("Orange", 0xFF7A4A1E.toInt(), 0xFFFFA85C.toInt());

    val theme: SoundboardTheme by lazy { ThemeFactory.create(displayName, accentDeep, accent) }
}
