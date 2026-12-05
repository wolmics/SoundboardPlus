package org.wolmics.soundboardplus.gui.overlay

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.wolmics.soundboardplus.gui.components.ButtonVariant
import org.wolmics.soundboardplus.gui.components.ThemedButton
import org.wolmics.soundboardplus.gui.theme.ColorUtil
import org.wolmics.soundboardplus.gui.theme.FlatField
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import kotlin.math.roundToInt


class ThemeSelectOverlay(ctx: OverlayContext) : ScreenOverlay(ctx, overlayWidth = 236, overlayHeight = 205) {

    private enum class DragTarget { NONE, SV, HUE }

    companion object {
        private const val PAD = 12

        // Saved colors: their own row at the top, divided from the picker below
        private const val SWATCH_TOP = 28
        private const val SWATCH_SIZE = 16
        private const val SWATCH_GAP = 6
        private const val DIVIDER_TOP = 52
        private const val RADIUS_MAX = 6

        private const val SV_TOP = 61
        private const val SV_W = 120
        private const val SV_H = 72
        private const val CELL = 3
        private const val COLS = SV_W / CELL
        private const val ROWS = SV_H / CELL
        private const val HUE_W = 12
        private const val HUE_GAP = 8       // between the SV square and the hue bar
        private const val COLUMN_GAP = 10   // between the picker and the side column

        private const val PREVIEW_H = 41
        private const val HEX_H = 16
        // The hex field ends on the same line as the picker frame
        private const val HEX_TOP = SV_TOP + SV_H + 1 - HEX_H

        private const val BUTTON_W = 56
        private const val BUTTON_H = 16

        // Corner-rounding slider, below the picker (which ends at SV_TOP + SV_H = 133)
        private const val CORNER_LABEL_TOP = 141
        private const val CORNER_TRACK_TOP = 155
        private const val CORNER_TRACK_H = 8
    }

    // Picker state (HSV)
    private var hue = 0f
    private var sat = 1f
    private var brightness = 1f

    private var dragTarget = DragTarget.NONE
    private var updatingHex = false
    private var hexError = false
    private var draggingCorners = false

    // The saturation/brightness square only depends on the hue, so its colors are cached.
    private val svColors = IntArray(COLS * ROWS)
    private var cachedHue = -1f

    // Layout helpers (all relative to the centered overlay)
    private val svX get() = x + PAD + 1 // its 1px frame then starts on the margin
    private val svY get() = y + SV_TOP
    private val hueX get() = svX + SV_W + HUE_GAP
    private val sideX get() = hueX + HUE_W + COLUMN_GAP
    private val sideW get() = x + overlayWidth - PAD - sideX
    private val hexY get() = y + HEX_TOP

    // Shared corner rounding for the swatches and the preview
    private val controlRadius get() = ThemeManager.cornerRadius.coerceAtMost(RADIUS_MAX)

    private val hexField: EditBox = FlatField.create(
        font, x + PAD + SV_W + 8 + HUE_W + 10, y + HEX_TOP,
        x + overlayWidth - PAD - (x + PAD + SV_W + 8 + HUE_W + 10), HEX_H,
        Component.literal("Hex color")
    )

    private val resetButton = ThemedButton(
        x + PAD, y + overlayHeight - 28, BUTTON_W, BUTTON_H,
        Component.literal("Reset"), ButtonVariant.NORMAL
    ) {
        ThemeManager.resetToDefault()
        syncFromTheme()
    }

    private val doneButton = ThemedButton(
        x + overlayWidth - PAD - BUTTON_W, y + overlayHeight - 28, BUTTON_W, BUTTON_H,
        Component.literal("Done"), ButtonVariant.ACCENT
    ) {
        hide()
    }

    init {
        hexField.setMaxLength(7)
        hexField.setResponder { onHexChanged(it) }
    }

    // ── Lifecycle ────────────────────────────────────────────────────────────────

    override fun onShow() {
        dragTarget = DragTarget.NONE
        hexField.isFocused = false
        syncFromTheme()
    }

    override fun onHide() {
        dragTarget = DragTarget.NONE
        draggingCorners = false
        hexField.isFocused = false
        ThemeManager.persist()
    }

    override fun layout() {
        hexField.setX(sideX + FlatField.PAD_X)
        hexField.setY(FlatField.widgetY(hexY, HEX_H))
        hexField.setWidth(sideW - FlatField.PAD_X * 2)

        resetButton.setPosition(x + PAD, y + overlayHeight - 28)
        doneButton.setPosition(x + overlayWidth - PAD - BUTTON_W, y + overlayHeight - 28)
    }

    // ── Rendering ────────────────────────────────────────────────────────────────

    override fun renderContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val theme = ThemeManager.current

        graphics.text(
            font, Component.literal("Appearance").withStyle(ChatFormatting.BOLD),
            x + PAD, y + 10, theme.textPrimary, false
        )

        renderSlots(graphics, mouseX, mouseY)
        graphics.fill(x + PAD, y + DIVIDER_TOP, x + overlayWidth - PAD, y + DIVIDER_TOP + 1, theme.buttonBorder)

        val nameLabel = slotHint(mouseX, mouseY)
            ?: ThemeManager.activeSlot?.let { "Color ${it + 1}" }
            ?: "Custom"
        graphics.text(
            font, nameLabel,
            x + overlayWidth - PAD - font.width(nameLabel), y + 10,
            theme.textSecondary, false
        )

        renderPicker(graphics)
        renderSidePanel(graphics, mouseX, mouseY, delta)
        renderCornerSlider(graphics)

        resetButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        doneButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
    }

    // ── Swatches ─────────────────────────────────────────────────────────────────

    private val swatchTop get() = y + SWATCH_TOP

    private fun tileX(index: Int) = x + PAD + index * (SWATCH_SIZE + SWATCH_GAP)

    // One rounded layer of a swatch, shrunk by `inset` on every side
    private fun fillSwatchLayer(graphics: GuiGraphicsExtractor, sx: Int, inset: Int, color: Int) {
        val sy = swatchTop
        PanelRenderer.fillRounded(
            graphics, sx + inset, sy + inset, sx + SWATCH_SIZE - inset, sy + SWATCH_SIZE - inset,
            color, (controlRadius - inset).coerceAtLeast(0)
        )
    }

    // The selection and hover markers are drawn inside the swatch and follow its shape.
    // Resting swatches use the same border as the other controls.
    private fun drawColorSwatch(
        graphics: GuiGraphicsExtractor, sx: Int, color: Int, selected: Boolean, hovered: Boolean
    ) {
        val theme = ThemeManager.current
        if (selected) {
            fillSwatchLayer(graphics, sx, 0, theme.textPrimary)
            // Forced opaque, so the outline does not shine through the gap
            fillSwatchLayer(graphics, sx, 1, theme.panelBg or 0xFF000000.toInt())
            fillSwatchLayer(graphics, sx, 2, color)
        } else {
            fillSwatchLayer(graphics, sx, 0, if (hovered) theme.textSecondary else theme.buttonBorder)
            fillSwatchLayer(graphics, sx, 1, color)
        }
    }

    // ── Color tiles ──────────────────────────────────────────────────────────────

    private fun slotIndexAt(mx: Int, my: Int): Int? {
        if (my < swatchTop || my >= swatchTop + SWATCH_SIZE) return null
        return ThemeManager.savedSlots.indices.firstOrNull { mx in tileX(it) until tileX(it) + SWATCH_SIZE }
    }

    private fun slotHint(mouseX: Int, mouseY: Int): String? {
        val index = slotIndexAt(mouseX, mouseY) ?: return null
        return if (ThemeManager.savedSlots[index] == null) "Click to save" else "Right-click clears"
    }

    private fun renderSlots(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val theme = ThemeManager.current
        val slots = ThemeManager.savedSlots
        val hoveredSlot = slotIndexAt(mouseX, mouseY)
        val sy = swatchTop

        // Plus sign of the empty slots
        val thick = 2
        val arm = 6

        for (index in slots.indices) {
            val sx = tileX(index)
            val rgb = slots[index]
            val hovered = hoveredSlot == index

            if (rgb != null) {
                val selected = ThemeManager.activeSlot == index
                drawColorSwatch(graphics, sx, 0xFF000000.toInt() or rgb, selected, hovered)
            } else {
                // Empty slot: a recessed outline with the same shape as a swatch
                fillSwatchLayer(graphics, sx, 0, if (hovered) theme.accent else theme.buttonBorder)
                fillSwatchLayer(graphics, sx, 1, theme.panelBg)

                val color = if (hovered) theme.textPrimary else theme.textSecondary
                val nearX = sx + (SWATCH_SIZE - arm) / 2
                val nearY = sy + (SWATCH_SIZE - arm) / 2
                val midX = sx + (SWATCH_SIZE - thick) / 2
                val midY = sy + (SWATCH_SIZE - thick) / 2
                graphics.fill(nearX, midY, nearX + arm, midY + thick, color)
                graphics.fill(midX, nearY, midX + thick, nearY + arm, color)
            }
        }
    }

    // ── Picker rendering ─────────────────────────────────────────────────────────

    private fun refreshSvCache() {
        if (hue == cachedHue) return
        cachedHue = hue
        for (cy in 0 until ROWS) {
            val v = 1f - (cy + 0.5f) / ROWS
            for (cx in 0 until COLS) {
                val s = (cx + 0.5f) / COLS
                svColors[cy * COLS + cx] = ColorUtil.hsvToRgb(hue, s, v)
            }
        }
    }

    private fun renderPicker(graphics: GuiGraphicsExtractor) {
        val theme = ThemeManager.current
        refreshSvCache()

        // Saturation (left -> right) / brightness (bottom -> top) square
        for (cy in 0 until ROWS) {
            for (cx in 0 until COLS) {
                val px = svX + cx * CELL
                val py = svY + cy * CELL
                graphics.fill(px, py, px + CELL, py + CELL, svColors[cy * COLS + cx])
            }
        }

        // Hue bar
        for (r in 0 until ROWS) {
            val h = (r + 0.5f) / ROWS * 360f
            val py = svY + r * CELL
            graphics.fill(hueX, py, hueX + HUE_W, py + CELL, ColorUtil.hsvToRgb(h, 1f, 1f))
        }

        // Frames
        PanelRenderer.drawOutline(graphics, svX - 1, svY - 1, SV_W + 2, SV_H + 2, theme.buttonBorder)
        PanelRenderer.drawOutline(graphics, hueX - 1, svY - 1, HUE_W + 2, SV_H + 2, theme.buttonBorder)

        // Saturation/brightness marker: a small ring in the picked color
        val rgb = ColorUtil.hsvToRgb(hue, sat, brightness)
        val mx = svX + (sat * SV_W).toInt().coerceIn(1, SV_W - 1)
        val my = svY + ((1f - brightness) * SV_H).toInt().coerceIn(1, SV_H - 1)
        graphics.fill(mx - 4, my - 4, mx + 4, my + 4, 0xFF000000.toInt())
        graphics.fill(mx - 3, my - 3, mx + 3, my + 3, 0xFFFFFFFF.toInt())
        graphics.fill(mx - 2, my - 2, mx + 2, my + 2, rgb)

        // Hue marker: a thin bar across the hue strip
        val hy = svY + (hue / 360f * SV_H).toInt().coerceIn(1, SV_H - 2)
        graphics.fill(hueX - 3, hy - 1, hueX + HUE_W + 3, hy + 2, 0xFF000000.toInt())
        graphics.fill(hueX - 2, hy, hueX + HUE_W + 2, hy + 1, 0xFFFFFFFF.toInt())
    }

    private fun renderSidePanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val theme = ThemeManager.current
        val rgb = ColorUtil.hsvToRgb(hue, sat, brightness)

        // Live preview of the picked color, framed to the same edges as the hex field
        PanelRenderer.fillRounded(
            graphics, sideX, svY - 1, sideX + sideW, svY + PREVIEW_H + 1, theme.buttonBorder, controlRadius
        )
        PanelRenderer.fillRounded(
            graphics, sideX + 1, svY, sideX + sideW - 1, svY + PREVIEW_H, rgb, (controlRadius - 1).coerceAtLeast(0)
        )

        graphics.text(font, "HEX", sideX, y + HEX_TOP - 10, theme.textSecondary, false)

        FlatField.drawBackground(graphics, sideX, hexY, sideW, HEX_H, hexField.isFocused)
        if (hexError) PanelRenderer.drawOutline(graphics, sideX, hexY, sideW, HEX_H, theme.danger)
        hexField.extractRenderState(graphics, mouseX, mouseY, delta)
    }

    // ── Corner rounding ─────────────────────────────────────────────────────────


    // Special to ThemeSelectionOverlay
    private val cornerTrackX get() = x + PAD
    private val cornerTrackY get() = y + CORNER_TRACK_TOP
    private val cornerTrackW get() = overlayWidth - PAD * 2

    private fun isOverCornerTrack(mouseX: Int, mouseY: Int): Boolean =
        mouseX in cornerTrackX - 2..cornerTrackX + cornerTrackW + 2 &&
                mouseY in cornerTrackY - 6..cornerTrackY + CORNER_TRACK_H + 6

    private fun updateCorner(mouseX: Int) {
        val t = ((mouseX - cornerTrackX) / cornerTrackW.toFloat()).coerceIn(0f, 1f)
        ThemeManager.setCornerRadius((t * ThemeManager.MAX_CORNER_RADIUS).roundToInt(), persist = false)
    }

    private fun renderCornerSlider(graphics: GuiGraphicsExtractor) {
        val theme = ThemeManager.current
        val radius = ThemeManager.cornerRadius
        val cy = cornerTrackY + CORNER_TRACK_H / 2

        graphics.text(font, "Corners", cornerTrackX, y + CORNER_LABEL_TOP, theme.textSecondary, false)
        val value = if (radius == 0) "Square" else "$radius px"
        graphics.text(
            font, value,
            cornerTrackX + cornerTrackW - font.width(value), y + CORNER_LABEL_TOP,
            theme.textPrimary, false
        )

        PanelRenderer.fillRounded(graphics, cornerTrackX, cy - 2, cornerTrackX + cornerTrackW, cy + 2, theme.buttonBorder)

        val knobX = cornerTrackX + (cornerTrackW * radius / ThemeManager.MAX_CORNER_RADIUS.toFloat()).toInt()
        if (knobX > cornerTrackX + 2) {
            PanelRenderer.fillRounded(graphics, cornerTrackX, cy - 2, knobX, cy + 2, theme.accent)
        }

        // The knob is itself rounded by the current setting, so it previews the radius while you drag.
        val knobR = radius.coerceAtMost(6)
        PanelRenderer.fillRounded(graphics, knobX - 6, cy - 6, knobX + 6, cy + 6, theme.panelBg, knobR)
        PanelRenderer.strokeRounded(graphics, knobX - 6, cy - 6, knobX + 6, cy + 6, theme.accent, knobR)
    }

    // ── Input ────────────────────────────────────────────────────────────────────

    override fun onMouseClicked(click: MouseButtonEvent, double: Boolean) {
        val mx = click.x.toInt()
        val my = click.y.toInt()

        val overHex = mx in sideX until sideX + sideW && my in hexY until hexY + HEX_H
        if (hexField.isFocused && !overHex) commitHex()
        hexField.isFocused = overHex
        if (overHex) {
            hexField.mouseClicked(click, double)
            return
        }

        val slotIndex = slotIndexAt(mx, my)
        if (slotIndex != null) {
            when {
                click.button() == InputConstants.MOUSE_BUTTON_RIGHT -> ThemeManager.clearSlot(slotIndex)
                ThemeManager.savedSlots[slotIndex] == null -> ThemeManager.saveToSlot(slotIndex)
                else -> ThemeManager.applySlot(slotIndex)
            }
            syncFromTheme()
            return
        }

        if (isOverCornerTrack(mx, my)) {
            draggingCorners = true
            updateCorner(mx)
            return
        }

        if (resetButton.mouseClicked(click, double)) return
        if (doneButton.mouseClicked(click, double)) return

        if (mx in svX..svX + SV_W && my in svY..svY + SV_H) {
            dragTarget = DragTarget.SV
            updateFromSv(mx, my)
            return
        }

        if (mx in hueX - 3..hueX + HUE_W + 3 && my in svY..svY + SV_H) {
            dragTarget = DragTarget.HUE
            updateFromHue(my)
        }
    }

    override fun onMouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double) {
        if (draggingCorners) {
            updateCorner(click.x.toInt())
            return
        }
        when (dragTarget) {
            DragTarget.SV -> updateFromSv(click.x.toInt(), click.y.toInt())
            DragTarget.HUE -> updateFromHue(click.y.toInt())
            DragTarget.NONE -> {}
        }
    }

    override fun onMouseReleased(click: MouseButtonEvent) {
        if (draggingCorners) {
            draggingCorners = false
            ThemeManager.persist()
        }
        if (dragTarget != DragTarget.NONE) {
            dragTarget = DragTarget.NONE
            ThemeManager.persist()
        }
    }

    override fun onKeyPressed(input: KeyEvent): Boolean {
        if (hexField.isFocused) {
            if (input.key == InputConstants.KEY_RETURN) {
                commitHex()
                hexField.isFocused = false
                return true
            }
            hexField.keyPressed(input)
        } else if (input.key == InputConstants.KEY_F8) {
            println(ThemeManager.current) // Debug: Print Current Theme Colors
        }
        return true
    }

    override fun onCharTyped(input: CharacterEvent): Boolean {
        if (!hexField.isFocused) return true
        val c = Char(input.codepoint())
        if (c == '#' || ColorUtil.isHexChar(c)) {
            hexField.charTyped(input)
        }
        return true
    }

    // ── Picker ─────────────────────────────────────────────────────────

    private fun updateFromSv(mx: Int, my: Int) {
        sat = ((mx - svX) / SV_W.toFloat()).coerceIn(0f, 1f)
        brightness = (1f - (my - svY) / SV_H.toFloat()).coerceIn(0f, 1f)
        applyPicker()
    }

    private fun updateFromHue(my: Int) {
        hue = ((my - svY) / SV_H.toFloat()).coerceIn(0f, 0.999f) * 360f
        applyPicker()
    }

    // Pushes the picker's current color into the theme (live, not yet saved) and the hex field.
    private fun applyPicker() {
        val rgb = ColorUtil.hsvToRgb(hue, sat, brightness)
        ThemeManager.setCustom(rgb, persist = false)
        setHexText(rgb)
    }

    private fun syncFromTheme() {
        val rgb = ThemeManager.selectedRgb
        setHsvFromRgb(rgb)
        setHexText(rgb)
    }

    private fun setHsvFromRgb(rgb: Int) {
        val hsv = ColorUtil.rgbToHsv(rgb)
        // Grays and blacks have no meaningful hue, so keep the previous one instead of snapping to red.
        if (hsv[1] > 0.01f && hsv[2] > 0.01f) hue = hsv[0]
        sat = hsv[1]
        brightness = hsv[2]
    }

    private fun setHexText(rgb: Int) {
        updatingHex = true
        hexField.value = ColorUtil.toHex(rgb)
        updatingHex = false
        hexError = false
    }

    private fun onHexChanged(text: String) {
        if (updatingHex) return

        val stripped = text.removePrefix("#")
        hexError = stripped.isNotEmpty() && (stripped.length > 6 || !stripped.all { ColorUtil.isHexChar(it) })

        // Apply live once a full 6-digit color is typed/pasted; 3-digit shorthand is applied on Enter.
        if (stripped.length == 6) {
            val rgb = ColorUtil.parseHex(text)
            if (rgb != null) {
                setHsvFromRgb(rgb)
                ThemeManager.setCustom(rgb)
            }
        }
    }

    private fun commitHex() {
        val rgb = ColorUtil.parseHex(hexField.value)
        if (rgb != null) {
            setHsvFromRgb(rgb)
            ThemeManager.setCustom(rgb)
            setHexText(rgb)
        } else {
            setHexText(ThemeManager.selectedRgb)
        }
    }
}