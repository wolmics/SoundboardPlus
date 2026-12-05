package org.wolmics.soundboardplus.gui.components

import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.SliderWidget
import net.minecraft.client.gui.Click
import net.minecraft.text.Text
import org.wolmics.soundboardplus.gui.theme.ColorUtil.withAlpha
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import kotlin.math.roundToInt

class VolumeSlider(
    groupX: Int, y: Int, groupWidth: Int, height: Int,
    private val prefix: Text,
    initialValue: Float,
    labelWidth: Int,
    private val onChange: (Float) -> Unit
) : SliderWidget(
    groupX + labelWidth + 6, y, groupWidth - labelWidth - 6, height,
    Text.empty(), initialValue.toDouble()
) {

    private val labelW = labelWidth + 6
    private var dragging = false

    init {
        updateMessage()
    }

    fun setValue(newValue: Float) {
        this.value = newValue.toDouble()
        updateMessage()
        applyValue()
    }

    fun isOverTrack(mouseX: Int, mouseY: Int): Boolean =
        mouseX >= this.x && mouseX < this.x + this.width &&
                mouseY >= this.y && mouseY < this.y + this.height

    override fun onClick(click: Click, double: Boolean) {
        dragging = true
        super.onClick(click, double)
    }

    override fun onRelease(click: Click) {
        dragging = false
    }

    override fun renderWidget(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        if (!this.visible) return

        val theme = ThemeManager.current
        val textRenderer = MinecraftClient.getInstance().textRenderer

        val hovered = this.active &&
                mouseX >= this.x - labelW && mouseX < this.x + this.width &&
                mouseY >= this.y && mouseY < this.y + this.height
        val hot = hovered || dragging

        // Label (becomes the percentage while hovered / dragged)
        val percent = (value * 100).roundToInt()
        val label = if (hot) Text.literal("$percent%") else prefix
        val labelColor = when {
            !this.active -> theme.textDisabled
            hot -> theme.textPrimary
            else -> theme.textSecondary
        }
        context.drawText(textRenderer, label, this.x - labelW, this.y + (this.height - 8) / 2 + 1, labelColor, false)

        // Inset by 4px to match vanilla's mouse mapping.
        val cy = this.y + this.height / 2
        val x1 = this.x + 4
        val x2 = this.x + this.width - 4
        // Same primary-color treatment as the seekbar: tinted track, accent fill up to the level
        val trackColor = if (this.active) withAlpha(theme.accent, 0x33) else withAlpha(theme.textDisabled, 0x33)
        PanelRenderer.fillRounded(context, x1, cy - 1, x2, cy + 1, trackColor, 1)

        if (this.active) {
            val dotX = x1 + ((x2 - x1) * value).roundToInt()
            if (dotX > x1) {
                PanelRenderer.fillRounded(context, x1, cy - 1, dotX, cy + 1, withAlpha(theme.accent, 0x99), 1)
            }
            PanelRenderer.fillRounded(context, dotX - 3, cy - 3, dotX + 3, cy + 3, theme.accent, 3)
        }
    }

    override fun updateMessage() {
        val percent = (value * 100).roundToInt()
        message = Text.literal("").append(prefix).append(": ${percent}%")
    }

    override fun applyValue() {
        onChange(value.toFloat())
    }
}