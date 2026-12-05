package org.wolmics.soundboardplus.gui.theme

import net.minecraft.client.font.TextRenderer
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.TextFieldWidget
import net.minecraft.text.Text

object FlatField {

    const val PAD_X = 5

    fun widgetY(visualY: Int, visualH: Int): Int = visualY + (visualH - 8) / 2

    fun widgetH(visualH: Int): Int = visualH - (visualH - 8) / 2

    // Creates a borderless TextFieldWidget whose text is vertically centered inside the visual field rectangle.
    fun create(font: TextRenderer, visualX: Int, visualY: Int, visualW: Int, visualH: Int, narration: Text): TextFieldWidget {
        val box = TextFieldWidget(
            font,
            visualX + PAD_X,
            widgetY(visualY, visualH),
            visualW - PAD_X * 2,
            widgetH(visualH),
            narration
        )
        box.setDrawsBackground(false)
        return box
    }

    // Paints the flat, translucent background of a field created with [create].
    fun drawBackground(
        context: DrawContext,
        visualX: Int, visualY: Int, visualW: Int, visualH: Int,
        focused: Boolean,
        theme: SoundboardTheme = ThemeManager.current
    ) {
        PanelRenderer.fillRounded(context, visualX, visualY, visualX + visualW, visualY + visualH, theme.inputBg)
        val border = if (focused) theme.inputBorderFocused else theme.inputBorder
        PanelRenderer.strokeRounded(context, visualX, visualY, visualX + visualW, visualY + visualH, border)
    }
}
