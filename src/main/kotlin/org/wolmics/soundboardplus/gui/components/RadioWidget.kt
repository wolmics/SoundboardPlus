package org.wolmics.soundboardplus.gui.components

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.gui.theme.ColorUtil.withAlpha
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import org.wolmics.soundboardplus.gui.util.Hitbox
import kotlin.math.roundToInt

// Small HUD overlay that shows the sound that is playing. It sits in the normal HUD, so menus
// blur it like the hotbar and chat. RadioHud only calls render while a sound is playing.
object RadioWidget {

    const val WIDTH = 176
    const val HEIGHT = 26

    // Buttons in the widget, used by RadioHud to tell clicks apart from drags.
    enum class Action { PREVIOUS, PAUSE, SKIP }

    private const val BADGE = 16
    private const val BTN = 16
    private const val BTN_GAP = 2
    private const val BTN_PAD = 4
    private const val MIN_BAR_H = 3
    private const val MAX_BAR_H = 12
    // The track name is drawn smaller than the normal font size.
    private const val TITLE_SCALE = 0.75f

    // One bar per frequency band: bass, low-mid, high-mid, treble.
    private const val BARS = SoundboardAudioSystem.EQUALIZER_BANDS

    fun render(
        graphics: GuiGraphicsExtractor,
        font: Font,
        playing: List<SoundData>,
        x: Int,
        y: Int,
        dragging: Boolean,
        interactive: Boolean,
        mouseX: Int,
        mouseY: Int
    ) {
        val theme = ThemeManager.current
        val x2 = x + WIDTH
        val y2 = y + HEIGHT

        // Show the newest sound when several play at once.
        val track = playing.last()
        val extra = playing.size - 1
        val paused = SoundboardAudioSystem.playbackPaused
        val progress = (SoundboardAudioSystem.getProgress(track.id) ?: 0.0).coerceIn(0.0, 1.0)

        // Clean rounded panel with a soft accent wash (no stripe along the top or left edge).
        PanelRenderer.drawPanel(graphics, x, y, x2, y2, accentStripe = false)
        PanelRenderer.fillRounded(graphics, x + 1, y + 1, x2 - 1, y2 - 1, withAlpha(theme.accent, 0x12))
        if (dragging) {
            PanelRenderer.strokeRounded(graphics, x, y, x2, y2, withAlpha(theme.accent, 0xCC))
        }

        // Equalizer badge: the bars follow the loudness of the audio.
        val badgeX = x + 5
        val badgeY = y + (HEIGHT - BADGE) / 2
        PanelRenderer.fillRounded(
            graphics, badgeX, badgeY, badgeX + BADGE, badgeY + BADGE,
            withAlpha(theme.accent, if (paused) 0x14 else 0x24), 4
        )
        drawEqualizer(graphics, badgeX, badgeY, theme.accent, paused)

        // Track name, plus a count when more than one sound plays at once.
        val textX = badgeX + BADGE + 6
        val textRight = buttonBounds(Action.PREVIOUS, x, y).x - 5
        val title = if (extra > 0) "${track.name}  +$extra" else track.name
        val titleText = clip(font, title, ((textRight - textX) / TITLE_SCALE).roundToInt())
        graphics.pose().pushMatrix()
        graphics.pose().scale(TITLE_SCALE, TITLE_SCALE)
        graphics.text(
            font, titleText, (textX / TITLE_SCALE).roundToInt(), ((y + 8) / TITLE_SCALE).roundToInt(),
            if (paused) theme.textSecondary else theme.textPrimary, false
        )
        graphics.pose().popMatrix()

        // Progress line along the bottom.
        val barY = y2 - 6
        PanelRenderer.fillRounded(graphics, textX, barY, textRight, barY + 2, withAlpha(theme.accent, 0x2E), 1)
        if (progress > 0.0) {
            val fillX = textX + ((textRight - textX) * progress).roundToInt()
            if (fillX > textX) {
                PanelRenderer.fillRounded(graphics, textX, barY, fillX, barY + 2, theme.accent, 1)
            }
        }

        // Previous, pause/resume and skip buttons. The icons are drawn with pixels so they sit
        // exactly in the center of each button.
        drawButton(graphics, Action.PREVIOUS, x, y, theme.textSecondary, interactive, mouseX, mouseY)
        drawButton(graphics, Action.PAUSE, x, y, if (paused) theme.textPrimary else theme.accent, interactive, mouseX, mouseY)
        drawButton(graphics, Action.SKIP, x, y, theme.textSecondary, interactive, mouseX, mouseY)
    }

    // The button under the given cursor position, or null when the click misses all buttons.
    fun actionAt(mouseX: Int, mouseY: Int, x: Int, y: Int): Action? =
        Action.entries.firstOrNull { buttonBounds(it, x, y).contains(mouseX, mouseY) }

    private fun buttonBounds(action: Action, x: Int, y: Int): Hitbox {
        val skipX = x + WIDTH - BTN_PAD - BTN
        val pauseX = skipX - BTN_GAP - BTN
        val previousX = pauseX - BTN_GAP - BTN
        val bx = when (action) {
            Action.PREVIOUS -> previousX
            Action.PAUSE -> pauseX
            Action.SKIP -> skipX
        }
        return Hitbox(bx, y + (HEIGHT - BTN) / 2, BTN, BTN)
    }

    private fun drawButton(
        graphics: GuiGraphicsExtractor,
        action: Action,
        x: Int,
        y: Int,
        iconColor: Int,
        interactive: Boolean,
        mouseX: Int,
        mouseY: Int
    ) {
        val theme = ThemeManager.current
        val box = buttonBounds(action, x, y)
        // Hover shows only when the widget takes the mouse, which is only in the chat window.
        val hover = interactive && box.contains(mouseX, mouseY)
        val paused = SoundboardAudioSystem.playbackPaused
        PanelRenderer.fillRounded(
            graphics, box.x, box.y, box.right, box.bottom,
            withAlpha(theme.accent, if (hover) 0x3A else 0x1C), 4
        )
        val color = if (hover) theme.textPrimary else iconColor
        // Center of the 16x16 button box.
        val cx = box.x + 8
        val cy = box.y + 8
        when (action) {
            Action.PREVIOUS -> drawSkipIcon(graphics, cx, cy, color, forward = false)
            Action.PAUSE -> if (paused) drawPlayIcon(graphics, cx, cy, color)
                           else drawPauseIcon(graphics, cx, cy, color)
            Action.SKIP -> drawSkipIcon(graphics, cx, cy, color, forward = true)
        }
    }

    // Right-pointing play triangle, 5 wide and 9 tall, centered on (cx, cy).
    private fun drawPlayIcon(graphics: GuiGraphicsExtractor, cx: Int, cy: Int, color: Int) {
        val widths = intArrayOf(1, 2, 3, 4, 5, 4, 3, 2, 1)
        for (row in widths.indices) {
            val left = cx - 2
            graphics.fill(left, cy - 4 + row, left + widths[row], cy - 3 + row, color)
        }
    }

    // Two pause bars, 2 wide and 8 tall each, centered on (cx, cy).
    private fun drawPauseIcon(graphics: GuiGraphicsExtractor, cx: Int, cy: Int, color: Int) {
        graphics.fill(cx - 3, cy - 4, cx - 1, cy + 4, color)
        graphics.fill(cx + 1, cy - 4, cx + 3, cy + 4, color)
    }

    // Skip icon: a 4 wide triangle plus a 2 wide bar, mirrored by [forward].
    private fun drawSkipIcon(graphics: GuiGraphicsExtractor, cx: Int, cy: Int, color: Int, forward: Boolean) {
        val widths = intArrayOf(1, 2, 3, 4, 3, 2, 1)
        for (row in widths.indices) {
            val y1 = cy - 3 + row
            val y2 = y1 + 1
            if (forward) graphics.fill(cx - 3, y1, cx - 3 + widths[row], y2, color)
            else graphics.fill(cx + 3 - widths[row], y1, cx + 3, y2, color)
        }
        if (forward) graphics.fill(cx + 1, cy - 3, cx + 3, cy + 4, color)
        else graphics.fill(cx - 3, cy - 3, cx - 1, cy + 4, color)
    }

    private fun clip(font: Font, text: String, maxWidth: Int): String {
        if (font.width(text) <= maxWidth) return text
        val ellipsis = font.width("…")
        val room = (maxWidth - ellipsis).coerceAtLeast(0)
        return font.plainSubstrByWidth(text, room) + "…"
    }

    private fun drawEqualizer(graphics: GuiGraphicsExtractor, badgeX: Int, badgeY: Int, accent: Int, paused: Boolean) {
        val baseline = badgeY + BADGE / 2 + MAX_BAR_H / 2
        val startX = badgeX + (BADGE - (BARS * 4 - 2)) / 2
        // Follow the level from a moment ago, so the bars match the sound that is heard now.
        val delayMs = SoundboardAudioSystem.hudDelayMs()
        val levels = if (paused) FloatArray(BARS) else SoundboardAudioSystem.delayedBandLevels(delayMs)

        for (i in 0 until BARS) {
            val level = levels[i].coerceIn(0f, 1f)
            val barH = (MIN_BAR_H + (MAX_BAR_H - MIN_BAR_H) * level).roundToInt().coerceIn(MIN_BAR_H, MAX_BAR_H)
            val barX = startX + i * 4
            // Louder bands get a brighter bar.
            val alpha = if (paused) 0x66 else (0x88 + (0x77 * level).roundToInt()).coerceAtMost(0xFF)
            PanelRenderer.fillRounded(graphics, barX, baseline - barH, barX + 2, baseline, withAlpha(accent, alpha), 1)
        }
    }
}
