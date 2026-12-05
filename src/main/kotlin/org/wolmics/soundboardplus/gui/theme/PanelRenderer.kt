package org.wolmics.soundboardplus.gui.theme

import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.sqrt

object PanelRenderer {
    fun drawPanel(
        graphics: GuiGraphicsExtractor,
        x: Int, y: Int, x2: Int, y2: Int,
        theme: SoundboardTheme = ThemeManager.current,
        accentStripe: Boolean = true
    ) {
        val radius = ThemeManager.cornerRadius

        // Soft flat drop shadow
        fillRounded(graphics, x + 3, y + 3, x2 + 3, y2 + 3, 0x50000000, radius)

        // Semi-transparent panel body
        fillRounded(graphics, x, y, x2, y2, theme.panelBg, radius)

        // Thin flat border
        strokeRounded(graphics, x, y, x2, y2, theme.panelBorder, radius)

        if (accentStripe) {
            fillRoundedTop(graphics, x, y, x2, 2, theme.accent, radius.coerceAtMost((y2 - y) / 2))
        }
    }

    fun drawOutline(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, color: Int) {
        graphics.fill(x, y, x + w, y + 1, color)
        graphics.fill(x, y + h - 1, x + w, y + h, color)
        graphics.fill(x, y, x + 1, y + h, color)
        graphics.fill(x + w - 1, y, x + w, y + h, color)
    }

    // Fills a rectangle with rounded corners of [radius] pixels.
    fun fillRounded(
        graphics: GuiGraphicsExtractor,
        x1: Int, y1: Int, x2: Int, y2: Int,
        color: Int,
        radius: Int = ThemeManager.cornerRadius
    ) {
        fillRoundedCorners(graphics, x1, y1, x2, y2, color, radius)
    }

    fun fillRoundedCorners(
        graphics: GuiGraphicsExtractor,
        x1: Int, y1: Int, x2: Int, y2: Int,
        color: Int,
        radius: Int = ThemeManager.cornerRadius,
        topLeft: Boolean = true,
        topRight: Boolean = true,
        bottomLeft: Boolean = true,
        bottomRight: Boolean = true
    ) {
        val w = x2 - x1
        val h = y2 - y1
        if (w <= 0 || h <= 0) return

        val r = effectiveRadius(w, h, radius)
        if (r <= 0) {
            graphics.fill(x1, y1, x2, y2, color)
            return
        }

        val rTop = if (topLeft || topRight) r else 0
        val rBottom = if (bottomLeft || bottomRight) r else 0

        // Straight body between the two corner bands (empty when the rounded bands meet)
        graphics.fill(x1, y1 + rTop, x2, y2 - rBottom, color)

        for (row in 0 until rTop) {
            val left = if (topLeft) cornerInset(r, row) else 0
            val right = if (topRight) cornerInset(r, row) else 0
            graphics.fill(x1 + left, y1 + row, x2 - right, y1 + row + 1, color)
        }
        for (row in 0 until rBottom) {
            val left = if (bottomLeft) cornerInset(r, row) else 0
            val right = if (bottomRight) cornerInset(r, row) else 0
            graphics.fill(x1 + left, y2 - 1 - row, x2 - right, y2 - row, color)
        }
    }

    // Fills just the top [rows] pixels of a rounded rect, following the corner curve row by row.
    fun fillRoundedTop(
        graphics: GuiGraphicsExtractor,
        x1: Int, y1: Int, x2: Int,
        rows: Int,
        color: Int,
        radius: Int = ThemeManager.cornerRadius
    ) {
        if (x2 <= x1 || rows <= 0) return
        if (radius <= 0) {
            graphics.fill(x1, y1, x2, y1 + rows, color)
            return
        }
        for (row in 0 until rows) {
            val inset = cornerInset(radius, row)
            graphics.fill(x1 + inset, y1 + row, x2 - inset, y1 + row + 1, color)
        }
    }

    // Draws a [thickness]-pixel outline that follows the rounded corners of the given rectangle.
    fun strokeRounded(
        graphics: GuiGraphicsExtractor,
        x1: Int, y1: Int, x2: Int, y2: Int,
        color: Int,
        radius: Int = ThemeManager.cornerRadius,
        thickness: Int = 1
    ) {
        val w = x2 - x1
        val h = y2 - y1
        if (w <= 0 || h <= 0) return

        val r = effectiveRadius(w, h, radius)
        if (r <= 0) {
            drawOutline(graphics, x1, y1, w, h, color)
            return
        }

        for (row in 0 until r) {
            val inset = cornerInset(r, row)
            if (row < thickness) {
                // Inside the border's own thickness the whole row span is border.
                graphics.fill(x1 + inset, y1 + row, x2 - inset, y1 + row + 1, color)
                graphics.fill(x1 + inset, y2 - 1 - row, x2 - inset, y2 - row, color)
            } else {
                // Further down only the two sides of the corner are still border.
                graphics.fill(x1 + inset, y1 + row, x1 + inset + thickness, y1 + row + 1, color)
                graphics.fill(x2 - inset - thickness, y1 + row, x2 - inset, y1 + row + 1, color)
                graphics.fill(x1 + inset, y2 - 1 - row, x1 + inset + thickness, y2 - row, color)
                graphics.fill(x2 - inset - thickness, y2 - 1 - row, x2 - inset, y2 - row, color)
            }
        }

        // Straight edges between the corners
        graphics.fill(x1, y1 + r, x1 + thickness, y2 - r, color)
        graphics.fill(x2 - thickness, y1 + r, x2, y2 - r, color)
        graphics.fill(x1 + r, y1, x2 - r, y1 + thickness, color)
        graphics.fill(x1 + r, y2 - thickness, x2 - r, y2, color)
    }

    // Horizontal inset of a rounded corner at [row] pixels below the top edge.
    private fun cornerInset(radius: Int, row: Int): Int {
        val dy = radius - row - 0.5
        val inner = radius.toDouble() * radius - dy * dy
        if (inner <= 0.0) return radius
        return (radius - sqrt(inner) + 0.5).toInt().coerceIn(0, radius)
    }

    // The radius actually used for a rect of this size, so a small box never over-rounds.
    private fun effectiveRadius(w: Int, h: Int, radius: Int): Int =
        if (radius <= 0) 0 else radius.coerceAtMost(minOf(w, h) / 2)
}
