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
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import java.net.URI


class ConfigOverlay(
    ctx: OverlayContext,
    private val parentScreen: Screen,
    private val onSettingsChanged: () -> Unit
) : ScreenOverlay(ctx, overlayWidth = 300, overlayHeight = OVERLAY_HEIGHT) {

    private companion object {
        const val PAD = 10
        const val ROW_H = 16
        const val ROW_STEP = 20
        const val ROWS_TOP = 30
        const val OVERLAY_HEIGHT = 206
        // Eight pixels below the last row, then the credit nine pixels below the divider.
        const val DIVIDER_Y = ROWS_TOP + 5 * ROW_STEP + ROW_H + 8
        const val CREDIT_Y = DIVIDER_Y + 9
        const val TOGGLE_W = 44
        const val BUTTON_W = 56
        const val BUTTON_H = 16

        const val CREDIT = "Created by Wolmics"
        const val CREDIT_URL = "https://github.com/wolmics/SoundboardPlus"
    }

    private class Row(
        val label: String,
        val button: ThemedButton,
        var labelY: Int,
        val get: () -> Boolean,
        val set: (Boolean) -> Unit
    )

    private val rows: List<Row> = listOf(
        row(0, "Play While Muted", { SoundboardConfig.data.playWhileMuted }, { SoundboardConfig.data.playWhileMuted = it }),
        row(1, "No overlapping sounds", { SoundboardConfig.data.playOnlyOne }, { SoundboardConfig.data.playOnlyOne = it }),
        row(2, "Show Progress Bar", { SoundboardConfig.data.showProgressBar }, { SoundboardConfig.data.showProgressBar = it }),
        row(3, "Save Last Category", { SoundboardConfig.data.saveLastCategory }, { SoundboardConfig.data.saveLastCategory = it }),
        row(4, "Stereo Playback", { SoundboardConfig.data.stereoPlayback }, { SoundboardAudioSystem.setStereoPlayback(it) }),
        row(5, "HUD Widget", { SoundboardConfig.data.showRadioWidget }, { SoundboardConfig.data.showRadioWidget = it }),
    )

    private val closeButton = ThemedButton(
        x + overlayWidth - PAD - 18, y + 6, 18, 14, Component.literal("✕"), ButtonVariant.CLOSE
    ) {
        hide()
    }

    private val debugButton = ThemedButton(
        x + PAD, y + overlayHeight - 24, BUTTON_W, BUTTON_H, Component.literal("Debug"), ButtonVariant.NORMAL
    ) {
        hide()
        Minecraft.getInstance().gui.setScreen(DebugScreen(parentScreen))
    }

    private val doneButton = ThemedButton(
        x + overlayWidth - PAD - BUTTON_W, y + overlayHeight - 24, BUTTON_W, BUTTON_H,
        Component.literal("Done"), ButtonVariant.ACCENT
    ) {
        hide()
    }

    private fun row(index: Int, label: String, get: () -> Boolean, set: (Boolean) -> Unit): Row {
        val rowY = y + ROWS_TOP + index * ROW_STEP
        val button = ThemedButton(
            x + overlayWidth - PAD - TOGGLE_W, rowY, TOGGLE_W, ROW_H,
            Component.literal(if (get()) "ON" else "OFF"), ButtonVariant.GHOST
        ) {
            set(!get())
            SoundboardConfig.save()
            syncRows()
            onSettingsChanged()
        }
        return Row(label, button, rowY + (ROW_H - 8) / 2 + 1, get, set)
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
        rows.forEachIndexed { index, row ->
            val rowY = y + ROWS_TOP + index * ROW_STEP
            row.button.setPosition(x + overlayWidth - PAD - TOGGLE_W, rowY)
            row.labelY = rowY + (ROW_H - 8) / 2 + 1
        }

        closeButton.setPosition(x + overlayWidth - PAD - 18, y + 6)
        debugButton.setPosition(x + PAD, y + overlayHeight - 24)
        doneButton.setPosition(x + overlayWidth - PAD - BUTTON_W, y + overlayHeight - 24)
    }

    // ── Rendering ────────────────────────────────────────────────────────────────

    override fun renderContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val theme = ThemeManager.current

        graphics.text(
            font, Component.literal("Settings").withStyle(ChatFormatting.BOLD),
            x + PAD, y + 9, theme.textPrimary, false
        )
        graphics.fill(x + PAD, y + 26, x + overlayWidth - PAD, y + 27, theme.panelBorder)

        for (row in rows) {
            graphics.text(font, row.label, x + PAD, row.labelY, theme.textPrimary, false)
            row.button.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        }

        graphics.fill(x + PAD, y + DIVIDER_Y, x + overlayWidth - PAD, y + DIVIDER_Y + 1, theme.panelBorder)
        renderCredits(graphics, mouseX, mouseY)

        debugButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        doneButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        closeButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
    }

    private fun creditY() = y + CREDIT_Y

    private fun renderCredits(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val theme = ThemeManager.current
        val color = if (isOverCredit(mouseX, mouseY, CREDIT, creditY())) theme.accent else theme.textSecondary
        graphics.text(font, CREDIT, x + PAD, creditY(), color, false)
    }

    private fun isOverCredit(mouseX: Int, mouseY: Int, text: String, textY: Int): Boolean =
        mouseX >= x + PAD && mouseX < x + PAD + font.width(text) &&
                mouseY >= textY && mouseY < textY + 8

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
        if (isOverCredit(mx, my, CREDIT, creditY())) {
            Blaze3D.openUri(URI(CREDIT_URL))
        }
    }
}
