package org.wolmics.soundboardplus.gui.overlay

import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.wolmics.soundboardplus.gui.components.ButtonVariant
import org.wolmics.soundboardplus.gui.components.ThemedButton
import org.wolmics.soundboardplus.util.ToastRenderer

class DeleteCategoryOverlay(
    ctx: OverlayContext,
    private val title: Component,
    private val onConfirm: (String) -> Unit,
    onDismiss: (() -> Unit)? = null
) : ScreenOverlay(ctx, overlayWidth = 170, overlayHeight = 92) {

    private var category = ""

    private val titleWidget = StringWidget(title, font)
    private val categoryName = StringWidget(Component.literal(category), font)
    private val warningWidget = StringWidget(
        Component.literal("This cannot be undone").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC),
        font
    )

    private val cancelButton = ThemedButton(
        x, y + overlayHeight - 26, BUTTON_WIDTH, BUTTON_HEIGHT,
        Component.literal("Cancel")
    ) {
        onDismiss?.invoke()
        hide()
    }

    private val deleteButton = ThemedButton(
        x + BUTTON_WIDTH + BUTTON_GAP, y + overlayHeight - 26, BUTTON_WIDTH, BUTTON_HEIGHT,
        Component.literal("Delete"),
        variant = ButtonVariant.DANGER
    ) {
        if (category == "default") {
            ToastRenderer.showText(Component.literal("This category is a default category."))
        } else {
            onConfirm(category)
            hide()
        }
    }.apply {
        tooltip = Component.literal("This will delete all sounds in the category!")
    }

    override fun layout() {
        titleWidget.setPosition(getMid(titleWidget.message), y + 12)
        categoryName.setPosition(getMid(categoryName.message), y + 32)
        warningWidget.setPosition(getMid(warningWidget.message), y + 52)

        val buttonY = y + overlayHeight - 26
        val buttonX = x + overlayWidth / 2 - (BUTTON_WIDTH * 2 + BUTTON_GAP) / 2
        cancelButton.setPosition(buttonX, buttonY)
        deleteButton.setPosition(buttonX + BUTTON_WIDTH + BUTTON_GAP, buttonY)
    }

    fun setCategory(category: String) {
        this.category = category
        categoryName.setMessage(
            Component.literal(category).withStyle(ChatFormatting.ITALIC, ChatFormatting.YELLOW)
        )
        categoryName.setPosition(getMid(categoryName.message), y + 32)
    }

    override fun renderContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        titleWidget.extractRenderState(graphics, mouseX, mouseY, delta)
        categoryName.extractRenderState(graphics, mouseX, mouseY, delta)
        warningWidget.extractRenderState(graphics, mouseX, mouseY, delta)

        cancelButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
        deleteButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight)
    }

    override fun onMouseClicked(click: MouseButtonEvent, double: Boolean) {
        cancelButton.mouseClicked(click, double)
        deleteButton.mouseClicked(click, double)
    }

    companion object {
        private const val BUTTON_WIDTH = 64
        private const val BUTTON_HEIGHT = 20
        private const val BUTTON_GAP = 8
    }
}