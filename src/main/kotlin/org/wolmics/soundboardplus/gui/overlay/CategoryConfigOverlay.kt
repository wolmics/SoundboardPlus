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
import org.wolmics.soundboardplus.gui.theme.FlatField
import org.wolmics.soundboardplus.gui.theme.ThemeManager

class CategoryConfigOverlay(
    ctx: OverlayContext,
    private val onConfirm: (String) -> Boolean,
    onDismiss: (() -> Unit)? = null
) : ScreenOverlay(ctx, overlayWidth = 200, overlayHeight = 92, onDismiss = onDismiss) {

    private companion object {
        const val PAD = 14
        const val FIELD_Y = 30
        const val FIELD_H = 18
    }

    private val fieldX get() = x + PAD
    private val fieldY get() = y + FIELD_Y
    private val fieldW get() = overlayWidth - PAD * 2

    private val categoryNameField: EditBox = FlatField.create(
        font, x + PAD, y + FIELD_Y, overlayWidth - PAD * 2, FIELD_H,
        Component.literal("Category name")
    )

    private var error: String? = null

    private val confirmButton = ThemedButton(
        x + PAD, y + overlayHeight - 30 + 8, overlayWidth - PAD * 2, 18,
        Component.literal("Create"),
        variant = ButtonVariant.ACCENT
    ) {
        confirm()
    }

    init {
        categoryNameField.setMaxLength(16)
    }

    private fun confirm() {
        val name = categoryNameField.value.trim()
        if (name.isEmpty()) return
        if (onConfirm(name)) {
            hide()
        } else {
            error = "Already used or invalid name"
        }
    }

    override fun onShow() {
        categoryNameField.value = ""
        categoryNameField.isFocused = true
        error = null
    }

    override fun layout() {
        categoryNameField.setX(fieldX + FlatField.PAD_X)
        categoryNameField.setY(FlatField.widgetY(fieldY, FIELD_H))
        categoryNameField.setWidth(fieldW - FlatField.PAD_X * 2)
        confirmButton.setPosition(x + PAD, y + overlayHeight - 22)
    }

    override fun onHide() {
        categoryNameField.isFocused = false
        super.onHide()
    }

    override fun renderContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val theme = ThemeManager.current

        graphics.text(
            font, Component.literal("New Category").withStyle(ChatFormatting.BOLD),
            x + PAD, y + 12, theme.textPrimary, false
        )

        FlatField.drawBackground(graphics, fieldX, fieldY, fieldW, FIELD_H, categoryNameField.isFocused)

        // Placeholder, drawn by us so it's vertically centered exactly like the typed text.
        if (categoryNameField.value.isEmpty()) {
            graphics.text(
                font, "Category name",
                fieldX + 5, fieldY + (FIELD_H - 8) / 2,
                theme.textDisabled, false
            )
        }
        categoryNameField.extractRenderState(graphics, mouseX, mouseY, delta)

        error?.let {
            graphics.text(font, it, fieldX, fieldY + FIELD_H + 6, theme.danger, false)
        }

        confirmButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
    }

    override fun onMouseClicked(click: MouseButtonEvent, double: Boolean) {
        if (confirmButton.mouseClicked(click, double)) return

        val mx = click.x.toInt()
        val my = click.y.toInt()
        val overField = mx in fieldX until fieldX + fieldW && my in fieldY until fieldY + FIELD_H
        categoryNameField.isFocused = overField
        if (overField) categoryNameField.mouseClicked(click, double)
    }

    override fun onKeyPressed(input: KeyEvent): Boolean {
        if (input.key == InputConstants.KEY_RETURN) {
            confirm()
            return true
        }
        categoryNameField.keyPressed(input)
        // Consumed either way: keys the field rejects must not reach the screen's shortcuts.
        return true
    }

    override fun onCharTyped(input: CharacterEvent): Boolean {
        error = null
        categoryNameField.charTyped(input)
        return true
    }
}