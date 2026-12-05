package org.wolmics.soundboardplus.gui.components

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.gui.theme.ColorUtil.withAlpha
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager


class ProgressBar(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val getSelectedSound: () -> SoundData?,
    private val isEnabled: Boolean = true,
) : AbstractSliderButton(x, y, width, height, Component.literal("--:-- / --:--"), 0.0) {

    companion object {
         // Samples per second used by Voice Chat audio pipeline.
         const val SAMPLE_RATE = SoundboardAudioSystem.SAMPLE_RATE

        // Space between bar and time labels.
        const val TIME_LABEL_WIDTH = 32
    }

    private var userDragging = false
    private var elapsedText = "-:--"
    private var totalText = "-:--"

    init {
        if (!isEnabled) {
            this.visible = false
        } else {
            tick()
        }
    }

    private fun resolveTarget(): SoundData? {
        // Priority 1: selected file, but only if it is actually playing
        val selected = getSelectedSound()
        if (selected != null && SoundboardAudioSystem.getProgress(selected.id) != null)
            return selected

        // Priority 2: the one and only playing sound
        val singleId = SoundboardAudioSystem.getSinglePlayingId() ?: return null
        return SoundboardConfig[singleId]
    }

    override fun applyValue() {
        val id = resolveTarget()?.id ?: return
        SoundboardAudioSystem.seekTo(id, value)
    }

    override fun updateMessage() {
        val id = resolveTarget()?.id
        val total = if (id != null) SoundboardAudioSystem.getTotalSamples(id) ?: 0 else 0

        if (total == 0) {
            elapsedText = "-:--"
            totalText = "-:--"
        } else {
            val elapsed = (value * total).toInt()
            elapsedText = formatTime(elapsed / SAMPLE_RATE)
            totalText = formatTime(total / SAMPLE_RATE)
        }
        message = Component.literal("$elapsedText / $totalText")
    }

    fun tick() {
        if (!isEnabled) return

        val id = resolveTarget()?.id
        val progress = if (id != null) SoundboardAudioSystem.getProgress(id) else null

        // Grey out the widget when nothing is playing / tracked
        active = (progress != null)

        if (!userDragging) {
            value = progress ?: 0.0
            updateMessage()
        }
    }

    override fun onClick(click: MouseButtonEvent, double: Boolean) {
        userDragging = true
        super.onClick(click, double)
    }

    override fun onRelease(click: MouseButtonEvent) {
        userDragging = false
        super.onRelease(click)
    }

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val theme = ThemeManager.current
        val font = Minecraft.getInstance().font

        val cy = y + height / 2
        val x1 = x + 4              // vanilla maps the mouse onto x+4; x+width-4
        val x2 = x + width - 4

        val trackColor = if (active) withAlpha(theme.accent, 0x33) else withAlpha(theme.textDisabled, 0x33)
        PanelRenderer.fillRounded(graphics, x1, cy - 1, x2, cy + 1, trackColor, 1)

        if (active) {
            val playX = (x1 + ((x2 - x1) * value).toInt()).coerceIn(x1, x2)

            if (playX > x1) {
                PanelRenderer.fillRounded(graphics, x1, cy - 1, playX, cy + 1, withAlpha(theme.accent, 0x99), 1)
            }
            PanelRenderer.fillRounded(graphics, playX - 2, cy - 4, playX + 2, cy + 4, theme.accent, 2)
        }

        // Times on either side of the track - the elapsed time carries the accent as well
        val textY = y + (height - 8) / 2 + 1
        val elapsedColor = if (active) theme.accent else theme.textDisabled
        val totalColor = if (active) theme.textSecondary else theme.textDisabled
        graphics.text(font, elapsedText, x - 5 - font.width(elapsedText), textY, elapsedColor, false)
        graphics.text(font, totalText, x + width + 5, textY, totalColor, false)
    }

    private fun formatTime(totalSeconds: Int): String =
        "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}