package org.wolmics.soundboardplus.gui.overlay

import com.mojang.blaze3d.Blaze3D
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.gui.DebugScreen
import org.wolmics.soundboardplus.gui.components.ButtonVariant
import org.wolmics.soundboardplus.gui.components.ThemedButton
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import java.net.URI
import kotlin.math.roundToInt


class ConfigOverlay(
    ctx: OverlayContext,
    private val parentScreen: Screen,
    private val onSettingsChanged: () -> Unit
) : ScreenOverlay(ctx, overlayWidth = 236, overlayHeight = OVERLAY_HEIGHT) {

    private companion object {
        const val PAD = 12
        const val ROW_H = 16
        const val ROW_STEP = 19
        const val ROWS_TOP = 33
        const val HEADER_DIVIDER_Y = 26

        // One column of six rows, then the Debug / Done row.
        const val DIVIDER_Y = ROWS_TOP + 5 * ROW_STEP + ROW_H + 8
        const val BUTTON_Y = DIVIDER_Y + 1 + 8
        const val BUTTON_H = 16
        const val OVERLAY_HEIGHT = BUTTON_Y + BUTTON_H + PAD

        // The credit is drawn smaller in the title bar, next to the close button.
        const val CREDIT_SCALE = 0.75f
        const val CREDIT_GAP = 6
        const val CREDIT_Y = (HEADER_DIVIDER_Y - 8) / 2 + 2

        const val TOGGLE_W = 40
        const val BUTTON_W = 56

        const val CREDIT = "Created by Wolmics"
        const val CREDIT_URL = "https://github.com/wolmics/SoundboardPlus"
    }

    private class Row(
        val label: String,
        val tooltip: String,
        val button: ThemedButton,
        var labelY: Int,
        val get: () -> Boolean,
        val set: (Boolean) -> Unit,
        val rowIndex: Int
    )

    private val labelX get() = x + PAD
    private val toggleX get() = x + overlayWidth - PAD - TOGGLE_W
    private val rowLeft get() = x + PAD
    private val rowRight get() = x + overlayWidth - PAD

    private val rows: List<Row> = listOf(
        row(0, "Play While Muted",
            "Keep sounds playing while\nyour microphone is muted.",
            { SoundboardConfig.data.playWhileMuted }, { SoundboardConfig.data.playWhileMuted = it }),
        row(1, "No Overlapping Sounds",
            "Stop the current sound when\na new sound starts playing.",
            { SoundboardConfig.data.playOnlyOne }, { SoundboardConfig.data.playOnlyOne = it }),
        row(2, "Stereo Playback",
            "Play sounds in stereo.\nTurn off for mono audio.",
            { SoundboardConfig.data.stereoPlayback }, { SoundboardAudioSystem.setStereoPlayback(it) }),
        row(3, "Show Progress Bar",
            "Show the playback progress\nbar in the player.",
            { SoundboardConfig.data.showProgressBar }, { SoundboardConfig.data.showProgressBar = it }),
        row(4, "Save Last Category",
            "Remember the selected category\nwhen the panel opens again.",
            { SoundboardConfig.data.saveLastCategory }, { SoundboardConfig.data.saveLastCategory = it }),
        row(5, "HUD Widget",
            "Show the player widget on the HUD\nwhile a sound plays.",
            { SoundboardConfig.data.showRadioWidget }, { SoundboardConfig.data.showRadioWidget = it }),
    )

    private val closeButton = ThemedButton(
        x + overlayWidth - PAD - 18, y + 6, 18, 14, Component.literal("✕"), ButtonVariant.CLOSE
    ) {
        hide()
    }

    private val debugButton = ThemedButton(
        x + PAD, y + BUTTON_Y, BUTTON_W, BUTTON_H, Component.literal("Debug"), ButtonVariant.NORMAL
    ) {
        hide()
        Minecraft.getInstance().gui.setScreen(DebugScreen(parentScreen))
    }

    private val doneButton = ThemedButton(
        x + overlayWidth - PAD - BUTTON_W, y + BUTTON_Y, BUTTON_W, BUTTON_H,
        Component.literal("Done"), ButtonVariant.ACCENT
    ) {
        hide()
    }

    private fun row(
        rowIndex: Int, label: String, tooltip: String,
        get: () -> Boolean, set: (Boolean) -> Unit
    ): Row {
        val rowY = y + ROWS_TOP + rowIndex * ROW_STEP
        val button = ThemedButton(
            toggleX, rowY, TOGGLE_W, ROW_H,
            Component.literal(if (get()) "ON" else "OFF"), ButtonVariant.GHOST
        ) {
            set(!get())
            SoundboardConfig.save()
            syncRows()
            onSettingsChanged()
        }
        return Row(label, tooltip, button, rowY + (ROW_H - 8) / 2 + 1, get, set, rowIndex)
    }

    // Sets the current config values onto the buttons (called on open and after every click).
    private fun syncRows() {
        for (row in rows) {
            val on = row.get()
            row.button.message = Component.literal(if (on) "ON" else "OFF")
            row.button.toggled = on
        }
    }

    override fun onShow() {
        syncRows()
    }

    override fun layout() {
        rows.forEach { row ->
            val rowY = y + ROWS_TOP + row.rowIndex * ROW_STEP
            row.button.setPosition(toggleX, rowY)
            row.labelY = rowY + (ROW_H - 8) / 2 + 1
        }

        closeButton.setPosition(x + overlayWidth - PAD - 18, y + 6)
        debugButton.setPosition(x + PAD, y + BUTTON_Y)
        doneButton.setPosition(x + overlayWidth - PAD - BUTTON_W, y + BUTTON_Y)
    }

    // ── Rendering ────────────────────────────────────────────────────────────────

    override fun renderContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val theme = ThemeManager.current
        val hoveredRow = rowAt(mouseX, mouseY)

        graphics.text(
            font, Component.literal("Settings").withStyle(ChatFormatting.BOLD),
            x + PAD, y + (HEADER_DIVIDER_Y - 8) / 2 + 1, theme.textPrimary, false
        )
        graphics.fill(x + PAD, y + HEADER_DIVIDER_Y, x + overlayWidth - PAD, y + HEADER_DIVIDER_Y + 1, theme.panelBorder)

        for (row in rows) {
            val color = if (row == hoveredRow) theme.accent else theme.textPrimary
            graphics.text(font, row.label, labelX, row.labelY, color, false)
            row.button.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        }

        graphics.fill(x + PAD, y + DIVIDER_Y, x + overlayWidth - PAD, y + DIVIDER_Y + 1, theme.panelBorder)
        renderCredits(graphics, mouseX, mouseY)

        debugButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        doneButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        closeButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)

        if (hoveredRow != null) drawTooltip(graphics, hoveredRow)
    }

    private fun rowAt(mouseX: Int, mouseY: Int): Row? {
        if (mouseX < rowLeft || mouseX >= rowRight) return null
        return rows.firstOrNull { row ->
            val rowY = y + ROWS_TOP + row.rowIndex * ROW_STEP
            mouseY >= rowY && mouseY < rowY + ROW_H
        }
    }

    private fun drawTooltip(graphics: GuiGraphicsExtractor, row: Row) {
        val theme = ThemeManager.current
        val lines = row.tooltip.split("\n")
        val w = (lines.maxOfOrNull { font.width(it) } ?: 0) + 8
        val h = lines.size * font.lineHeight + 6

        val rowBottom = y + ROWS_TOP + row.rowIndex * ROW_STEP + ROW_H
        var tx = x + overlayWidth / 2 - w / 2
        var ty = rowBottom + 4
        if (ty + h > screenHeight - 2) {
            ty = rowBottom - ROW_H - h - 4
        }
        if (ty < 2) {
            ty = 2
        }
        tx = tx.coerceIn(2, (screenWidth - w - 2).coerceAtLeast(2))

        PanelRenderer.fillRounded(graphics, tx, ty, tx + w, ty + h, theme.tooltipBg)
        PanelRenderer.fillRoundedTop(graphics, tx, ty, tx + w, 1, theme.accent)
        PanelRenderer.strokeRounded(graphics, tx, ty, tx + w, ty + h, theme.panelBorder)
        lines.forEachIndexed { i, line ->
            graphics.text(font, line, tx + 4, ty + 3 + i * font.lineHeight, theme.textPrimary, false)
        }
    }

    private fun creditWidth() = (font.width(CREDIT) * CREDIT_SCALE).toInt()
    private fun creditX() = x + overlayWidth - PAD - 18 - CREDIT_GAP - creditWidth()
    private fun creditY() = y + CREDIT_Y

    private fun renderCredits(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val theme = ThemeManager.current
        val color = if (isOverCredit(mouseX, mouseY)) theme.accent else theme.textSecondary
        graphics.pose().pushMatrix()
        graphics.pose().scale(CREDIT_SCALE, CREDIT_SCALE)
        graphics.text(
            font, CREDIT, (creditX() / CREDIT_SCALE).roundToInt(), (creditY() / CREDIT_SCALE).roundToInt(),
            color, false
        )
        graphics.pose().popMatrix()
    }

    private fun isOverCredit(mouseX: Int, mouseY: Int): Boolean =
        mouseX >= creditX() && mouseX < creditX() + creditWidth() &&
                mouseY >= creditY() && mouseY < creditY() + (8 * CREDIT_SCALE).toInt()

    // ── Input ────────────────────────────────────────────────────────────────────

    override fun onMouseClicked(click: MouseButtonEvent, double: Boolean) {
        if (closeButton.mouseClicked(click, double)) return
        if (doneButton.mouseClicked(click, double)) return
        if (debugButton.mouseClicked(click, double)) return

        for (row in rows) {
            if (row.button.mouseClicked(click, double)) return
        }

        val mx = click.x.toInt()
        val my = click.y.toInt()
        if (isOverCredit(mx, my)) {
            Blaze3D.openUri(URI(CREDIT_URL))
        }
    }
}
