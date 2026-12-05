package org.wolmics.soundboardplus.gui.theme

data class SoundboardTheme(
    val name: String,

    // Full-screen dim layer behind an open overlay
    val overlayDim: Int,

    // Overlay / panel body
    val panelBg: Int,
    val panelBorder: Int,

    // Optional surface behind the sound list
    val listBg: Int,

    // Tooltip / floating-label surface
    val tooltipBg: Int,

    // Faint wash behind a hovered, box-less element (e.g. a category tab)
    val hoverWash: Int,

    // Generic flat buttons
    val buttonBg: Int,
    val buttonHoverBg: Int,
    val buttonBorder: Int,
    val buttonDisabledBg: Int,
    val buttonDisabledBorder: Int,

    // Category tab bar
    val tabBg: Int,
    val tabHoverBg: Int,
    val tabBorder: Int,
    val tabActiveBg: Int,
    val tabActiveBorder: Int,

    // Text fields (search box, category name, url field, hex field)
    val inputBg: Int,
    val inputBorder: Int,
    val inputBorderFocused: Int,

    // The theme's signature accent color.
    val accent: Int,
    // Low-opacity accent fills, used behind an accent-outlined button instead of a solid block.
    val accentFill: Int,
    val accentFillHover: Int,
    // A deep, fully-opaque version of the accent.
    val accentDeep: Int,

    // Text
    val textPrimary: Int,
    val textSecondary: Int,
    val textDisabled: Int,

    // Stays reddish across every preset so "danger" always reads as danger.
    val danger: Int,
    val dangerHover: Int,
    val dangerFill: Int,
    val dangerFillHover: Int,
)