package org.wolmics.soundboardplus.gui.theme

import net.fabricmc.loader.api.FabricLoader
import java.io.File
import java.nio.file.Files
import java.nio.file.Path


object ThemeManager {

    // Highest value the corner-rounding slider can reach, in pixels.
    const val MAX_CORNER_RADIUS = 12

    // What a fresh install starts with: the built-in presets as ordinary tiles, plus one empty tile.
    // Nothing here is special afterwards, every tile can be overwritten or cleared.
    private val defaultSlots: List<Int?> =
        ThemePreset.entries.map { it.accent and 0xFFFFFF } + listOf(null)

    private val listeners = mutableListOf<() -> Unit>()

    // The accent a fresh install starts with.
    val defaultRgb: Int get() = defaultSlots.first() ?: 0x63E69A

    private var customRgb: Int = defaultRgb
    private var theme: SoundboardTheme = ThemeFactory.custom(customRgb)

    // Every color tile of the appearance overlay, in order. A null entry is an empty tile.
    private val slots = MutableList<Int?>(defaultSlots.size) { defaultSlots[it] }

    // Tile being edited (color changes are stored in it), or null for a color without a tile.
    var activeSlot: Int? = 0
        private set

    var cornerRadius: Int = 4
        private set

    init {
        load()
    }

    val current: SoundboardTheme get() = theme

    // The RGB (no alpha) the picker should start from.
    val selectedRgb: Int get() = customRgb

    // The color tiles, in order (null entries are still empty).
    val savedSlots: List<Int?> get() = slots

    // Sets the global corner rounding.
    fun setCornerRadius(radius: Int, persist: Boolean = true) {
        val clamped = radius.coerceIn(0, MAX_CORNER_RADIUS)
        if (clamped == cornerRadius) return
        cornerRadius = clamped
        if (persist) save()
        notifyListeners()
    }

    // Applies a freely picked accent color and stores it in the active tile, if there is one.
    // Never selects another tile, so dragging across a saved color cannot overwrite that tile.
    fun setCustom(rgb: Int, persist: Boolean = true) {
        activeSlot?.let { slots[it] = rgb and 0xFFFFFF }
        applyColor(rgb, activeSlot, persist)
    }

    fun resetToDefault(persist: Boolean = true) {
        for (index in slots.indices) {
            slots[index] = defaultSlots.getOrNull(index)
        }
        applyColor(defaultRgb, slotOf(defaultRgb), persist)
        setCornerRadius(4, true)

    }

    fun saveToSlot(index: Int, persist: Boolean = true) {
        if (index !in slots.indices) return
        slots[index] = customRgb
        applyColor(customRgb, index, persist)
    }

    fun applySlot(index: Int, persist: Boolean = true) {
        val rgb = slots.getOrNull(index) ?: return
        applyColor(rgb, index, persist)
    }

    fun clearSlot(index: Int, persist: Boolean = true) {
        if (index !in slots.indices || slots[index] == null) return
        slots[index] = null
        if (activeSlot == index) activeSlot = null
        if (persist) save()
        notifyListeners()
    }

    private fun applyColor(rgb: Int, slot: Int?, persist: Boolean) {
        customRgb = rgb and 0xFFFFFF
        activeSlot = slot
        theme = ThemeFactory.custom(customRgb)
        if (persist) save()
        notifyListeners()
    }

    fun persist() = save()

    // The first tile holding this color, if any.
    private fun slotOf(rgb: Int): Int? = slots.indexOf(rgb).takeIf { it >= 0 }

    // Register a callback for when the theme changes.
    fun onChange(listener: () -> Unit) {
        listeners += listener
    }

    private fun notifyListeners() {
        listeners.forEach { it() }
    }

    private fun configPath(): Path? = try {
        File(FabricLoader.getInstance().configDir.toFile(), "soundboardplus_theme.txt").toPath()
    } catch (e: Exception) {
        null
    }

    private fun load() {
        val path = configPath() ?: return
        try {
            if (!Files.exists(path)) return
            val text = Files.readString(path).trim()
            if (!text.lines().any { it.contains(':') }) {
                // Older files held nothing but the name of the chosen preset.
                val accent = ThemePreset.entries
                    .firstOrNull { it.name.equals(text, ignoreCase = true) }?.accent ?: return
                customRgb = accent and 0xFFFFFF
                activeSlot = slotOf(customRgb)
                theme = ThemeFactory.custom(customRgb)
                return
            }

            var loadedSlot: Int? = null
            for (line in text.lines()) {
                if (line.isBlank()) continue
                val key = line.substringBefore(':').trim().lowercase()
                val value = line.substringAfter(':', "").trim()
                when (key) {
                    "custom" -> ColorUtil.parseHex(value)?.let { customRgb = it and 0xFFFFFF }
                    "radius" -> cornerRadius = (value.toIntOrNull() ?: 0).coerceIn(0, MAX_CORNER_RADIUS)
                    "preset" ->
                        // Older files stored the chosen preset's name instead of its color.
                        ThemePreset.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
                            ?.let { customRgb = it.accent and 0xFFFFFF }
                    "activeslot", "inuse" -> {
                        val index = (value.toIntOrNull() ?: 0) - 1
                        if (index in slots.indices) loadedSlot = index
                    }
                    else -> {
                        // "color1" .. "colorN": the tiles, empty when the value is blank
                        val index = slotIndexOf(key)
                        if (index in slots.indices) slots[index] = ColorUtil.parseHex(value)?.and(0xFFFFFF)
                    }
                }
            }
            activeSlot = loadedSlot?.takeIf { slots[it] == customRgb }
                ?: slotOf(customRgb)
            theme = ThemeFactory.custom(customRgb)
        } catch (e: Exception) {
            // Fall back to the default theme.
        }
    }

    // Maps a "color3" / "slot3" style key to its zero-based tile index, or -1 for any other key.
    private fun slotIndexOf(key: String): Int {
        val digits = when {
            key.startsWith("color") -> key.removePrefix("color")
            key.startsWith("slot") -> key.removePrefix("slot")
            else -> return -1
        }
        return (digits.toIntOrNull() ?: return -1) - 1
    }

    private fun save() {
        val path = configPath() ?: return
        val content = buildString {
            appendLine("radius:$cornerRadius")
            appendLine("custom:%06X".format(customRgb))
            activeSlot?.let { appendLine("inuse:${it + 1}") }
            for ((index, rgb) in slots.withIndex()) {
                appendLine("color${index + 1}:" + if (rgb != null) "%06X".format(rgb) else "")
            }
        }
        try {
            Files.createDirectories(path.parent)
            Files.writeString(path, content)
        } catch (e: Exception) {
            // The theme just won't persist across restarts.
        }
    }
}