package org.wolmics.soundboardplus.gui.theme

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component

object FlatField {

    const val PAD_X = 5

    fun widgetY(visualY: Int, visualH: Int): Int = visualY + (visualH - 8) / 2

    fun widgetH(visualH: Int): Int = visualH - (visualH - 8) / 2

    // Creates a borderless EditBox whose text is vertically centered inside the visual field rectangle.
    fun create(font: Font, visualX: Int, visualY: Int, visualW: Int, visualH: Int, narration: Component): EditBox {
        val box = EditBox(
            font,
            visualX + PAD_X,
            widgetY(visualY, visualH),
            visualW - PAD_X * 2,
            widgetH(visualH),
            narration
        )
        box.setBordered(false)
        return box
    }

    // Paints the flat, translucent background of a field created with [create].
    fun drawBackground(
        graphics: GuiGraphicsExtractor,
        visualX: Int, visualY: Int, visualW: Int, visualH: Int,
        focused: Boolean,
        theme: SoundboardTheme = ThemeManager.current
    ) {
        PanelRenderer.fillRounded(graphics, visualX, visualY, visualX + visualW, visualY + visualH, theme.inputBg)
        val border = if (focused) theme.inputBorderFocused else theme.inputBorder
        PanelRenderer.strokeRounded(graphics, visualX, visualY, visualX + visualW, visualY + visualH, border)
    }
}
