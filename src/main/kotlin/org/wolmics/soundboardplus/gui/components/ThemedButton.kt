package org.wolmics.soundboardplus.gui.components

import net.minecraft.client.font.TextRenderer
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.Click
import net.minecraft.text.Text
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager

enum class ButtonVariant {
    // Flat chrome button.
    NORMAL,

    // Invisible until hovered.
    GHOST,

    // Like GHOST, but the icon is danger-red and hover shows a red tint.
    GHOST_DANGER,

    // Bright accent outline with a mostly-transparent accent fill.
    ACCENT,

    // Bright red outline
    DANGER,

    // A Window-style close control: invisible until hovered, then a solid red square with a white X.
    CLOSE
}


enum class ButtonIcon {
    // download / add sounds.
    DOWNLOAD,

    // Loop / repeat.
    LOOP
}

class ThemedButton(
    var x: Int,
    var y: Int,
    var width: Int,
    var height: Int,
    var message: Text,
    private val variant: ButtonVariant = ButtonVariant.NORMAL,
    private val onPress: (ThemedButton) -> Unit
) {
    var active: Boolean = true
    var visible: Boolean = true

    // Overrides just the label color, e.g. a favorited star or an active loop icon.
    var textColorOverride: Int? = null

    // On / Off state for Ghost buttons
    var toggled: Boolean = false

    // Shown as a tooltip when hovered. Supports "\n" for multiple lines.
    var tooltip: Text? = null

    // When set, this icon is painted in place of the text label.
    var icon: ButtonIcon? = null

    var isHovered: Boolean = false
        private set

    fun setPosition(newX: Int, newY: Int) {
        x = newX
        y = newY
    }

    fun isMouseOver(mouseX: Int, mouseY: Int): Boolean =
        mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height

    fun mouseClicked(click: Click, doubled: Boolean): Boolean {
        if (!visible || !active) return false
        if (!isMouseOver(click.x().toInt(), click.y().toInt())) return false
        onPress(this)
        return true
    }

    fun render(
        context: DrawContext,
        mouseX: Int,
        mouseY: Int,
        font: TextRenderer,
        screenWidth: Int = Int.MAX_VALUE / 2,
        screenHeight: Int = Int.MAX_VALUE / 2,
        drawTooltip: Boolean = true
    ) {
        if (!visible) return
        isHovered = active && isMouseOver(mouseX, mouseY)

        val theme = ThemeManager.current
        val bg: Int
        val border: Int
        val text: Int

        when {
            !active -> {
                val flat = variant == ButtonVariant.GHOST || variant == ButtonVariant.GHOST_DANGER ||
                        variant == ButtonVariant.CLOSE
                bg = if (flat) 0x00000000 else theme.buttonDisabledBg
                border = if (flat) 0x00000000 else theme.buttonDisabledBorder
                text = theme.textDisabled
            }
            variant == ButtonVariant.ACCENT -> {
                // Bright outline, mostly-transparent fill.
                bg = if (isHovered) theme.accentFillHover else theme.accentFill
                border = theme.accent
                text = theme.accent
            }
            variant == ButtonVariant.DANGER -> {
                bg = if (isHovered) theme.dangerFillHover else theme.dangerFill
                border = if (isHovered) theme.dangerHover else theme.danger
                text = if (isHovered) theme.dangerHover else theme.danger
            }
            variant == ButtonVariant.GHOST_DANGER -> {
                bg = if (isHovered) theme.dangerFill else 0x00000000
                border = if (isHovered) theme.danger else 0x00000000
                text = if (isHovered) theme.dangerHover else theme.danger
            }
            variant == ButtonVariant.CLOSE -> {
                // Invisible until hovered, then a solid red square with white text.
                bg = if (isHovered) theme.danger else 0x00000000
                border = if (isHovered) theme.danger else 0x00000000
                text = if (isHovered) 0xFFFFFFFF.toInt() else theme.textSecondary
            }
            variant == ButtonVariant.GHOST && toggled -> {
                bg = if (isHovered) theme.accentFillHover else theme.accentFill
                border = theme.accent
                text = theme.accent
            }
            variant == ButtonVariant.GHOST -> {
                bg = if (isHovered) theme.buttonHoverBg else 0x00000000
                border = if (isHovered) theme.buttonBorder else 0x00000000
                text = if (isHovered) theme.textPrimary else theme.textSecondary
            }
            else -> {
                bg = if (isHovered) theme.buttonHoverBg else theme.buttonBg
                border = theme.buttonBorder
                text = theme.textPrimary
            }
        }

        PanelRenderer.fillRounded(context, x, y, x + width, y + height, bg)
        PanelRenderer.strokeRounded(context, x, y, x + width, y + height, border)

        val finalTextColor = textColorOverride ?: text
        val icon = this.icon
        if (icon != null) {
            drawIcon(context, icon, finalTextColor)
        } else {
            val tw = font.getWidth(message)
            val tx = x + (width - tw) / 2
            val ty = y + (height - font.fontHeight) / 2 + 1
            context.drawText(font, message, tx, ty, finalTextColor, false)
        }

        if (drawTooltip) renderTooltip(context, font, screenWidth, screenHeight)
    }

    private fun drawIcon(context: DrawContext, icon: ButtonIcon, color: Int) {
        val cx = x + width / 2
        val cy = y + height / 2

        when (icon) {
            ButtonIcon.DOWNLOAD -> {
                // Shaft
                context.fill(cx - 1, cy - 5, cx + 1, cy + 1, color)
                // Head, narrowing to a point
                context.fill(cx - 3, cy, cx + 3, cy + 1, color)
                context.fill(cx - 2, cy + 1, cx + 2, cy + 2, color)
                context.fill(cx - 1, cy + 2, cx + 1, cy + 3, color)
                // Tray underneath
                context.fill(cx - 4, cy + 2, cx - 3, cy + 5, color)
                context.fill(cx + 3, cy + 2, cx + 4, cy + 5, color)
                context.fill(cx - 3, cy + 4, cx + 3, cy + 5, color)
            }

            ButtonIcon.LOOP -> {
                context.fill(cx, cy - 7, cx + 1, cy - 6, color)
                context.fill(cx, cy - 6, cx + 3, cy - 5, color)
                context.fill(cx, cy - 5, cx + 5, cy - 4, color)
                context.fill(cx, cy - 4, cx + 3, cy - 3, color)
                context.fill(cx, cy - 3, cx + 1, cy - 2, color)

                // Ring, top row to bottom row: left arc, then right arc where the opening ends.
                context.fill(cx - 3, cy - 4, cx - 1, cy - 3, color)
                context.fill(cx - 4, cy - 3, cx - 3, cy - 2, color)
                context.fill(cx - 4, cy - 2, cx - 3, cy - 1, color)

                context.fill(cx - 5, cy - 1, cx - 4, cy, color)
                context.fill(cx + 5, cy - 1, cx + 6, cy, color)
                context.fill(cx - 5, cy, cx - 4, cy + 1, color)
                context.fill(cx + 5, cy, cx + 6, cy + 1, color)
                context.fill(cx - 5, cy + 1, cx - 4, cy + 2, color)
                context.fill(cx + 5, cy + 1, cx + 6, cy + 2, color)

                context.fill(cx - 4, cy + 2, cx - 3, cy + 3, color)
                context.fill(cx + 4, cy + 2, cx + 5, cy + 3, color)
                context.fill(cx - 4, cy + 3, cx - 3, cy + 4, color)
                context.fill(cx + 4, cy + 3, cx + 5, cy + 4, color)

                context.fill(cx - 3, cy + 4, cx - 1, cy + 5, color)
                context.fill(cx + 2, cy + 4, cx + 4, cy + 5, color)
                context.fill(cx - 1, cy + 5, cx + 2, cy + 6, color)
            }
        }
    }

    // Draws a button's tooltip if it is currently hovered.
    fun renderTooltip(
        context: DrawContext,
        font: TextRenderer,
        screenWidth: Int = Int.MAX_VALUE / 2,
        screenHeight: Int = Int.MAX_VALUE / 2
    ) {
        if (!visible || !isHovered) return
        val tip = tooltip ?: return
        drawTooltipBox(context, font, tip, screenWidth, screenHeight)
    }

    private fun drawTooltipBox(context: DrawContext, font: TextRenderer, tip: Text, screenWidth: Int, screenHeight: Int) {
        val theme = ThemeManager.current
        val lines = tip.string.split("\n")
        val w = (lines.maxOfOrNull { font.getWidth(it) } ?: 0) + 8
        val h = lines.size * font.fontHeight + 6

        var tx = x + width / 2 - w / 2
        var ty = y + height + 4

        if (ty + h > screenHeight - 2) {
            ty = y - h - 4
        }
        if (ty < 2) {
            ty = 2
        }
        tx = tx.coerceIn(2, (screenWidth - w - 2).coerceAtLeast(2))

        // Nearly opaque (unlike the translucent panel).
        PanelRenderer.fillRounded(context, tx, ty, tx + w, ty + h, theme.tooltipBg)
        PanelRenderer.fillRoundedTop(context, tx, ty, tx + w, 1, theme.accent)
        PanelRenderer.strokeRounded(context, tx, ty, tx + w, ty + h, theme.panelBorder)

        lines.forEachIndexed { i, line ->
            context.drawText(font, line, tx + 4, ty + 3 + i * font.fontHeight, theme.textPrimary, false)
        }
    }
}