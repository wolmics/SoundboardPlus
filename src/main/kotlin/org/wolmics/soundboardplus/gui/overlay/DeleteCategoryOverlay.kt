package org.wolmics.soundboardplus.gui.overlay

import net.minecraft.util.Formatting
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.TextWidget
import net.minecraft.client.gui.Click
import net.minecraft.text.Text
import org.wolmics.soundboardplus.gui.components.ButtonVariant
import org.wolmics.soundboardplus.gui.components.ThemedButton
import org.wolmics.soundboardplus.util.ToastRenderer

class DeleteCategoryOverlay(
    ctx: OverlayContext,
    private val title: Text,
    private val onConfirm: (String) -> Unit,
    onDismiss: (() -> Unit)? = null
) : ScreenOverlay(ctx, overlayWidth = 170, overlayHeight = 92) {

    private var category = ""

    private val titleWidget = TextWidget(title, font)
    private val categoryName = TextWidget(Text.literal(category), font)
    private val warningWidget = TextWidget(
        Text.literal("This cannot be undone").formatted(Formatting.GRAY, Formatting.ITALIC),
        font
    )

    private val cancelButton = ThemedButton(
        x, y + overlayHeight - 26, BUTTON_WIDTH, BUTTON_HEIGHT,
        Text.literal("Cancel")
    ) {
        onDismiss?.invoke()
        hide()
    }

    private val deleteButton = ThemedButton(
        x + BUTTON_WIDTH + BUTTON_GAP, y + overlayHeight - 26, BUTTON_WIDTH, BUTTON_HEIGHT,
        Text.literal("Delete"),
        variant = ButtonVariant.DANGER
    ) {
        if (category == "default") {
            ToastRenderer.showText(Text.literal("This category is a default category."))
        } else {
            onConfirm(category)
            hide()
        }
    }.apply {
        tooltip = Text.literal("This will delete all sounds in the category!")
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
            Text.literal(category).formatted(Formatting.ITALIC, Formatting.YELLOW)
        )
        categoryName.setPosition(getMid(categoryName.message), y + 32)
    }

    override fun renderContent(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        titleWidget.render(context, mouseX, mouseY, delta)
        categoryName.render(context, mouseX, mouseY, delta)
        warningWidget.render(context, mouseX, mouseY, delta)

        cancelButton.render(context, mouseX, mouseY, font, screenWidth, screenHeight)
        deleteButton.render(context, mouseX, mouseY, font, screenWidth, screenHeight)
    }

    override fun onMouseClicked(click: Click, double: Boolean) {
        cancelButton.mouseClicked(click, double)
        deleteButton.mouseClicked(click, double)
    }

    companion object {
        private const val BUTTON_WIDTH = 64
        private const val BUTTON_HEIGHT = 20
        private const val BUTTON_GAP = 8
    }
}