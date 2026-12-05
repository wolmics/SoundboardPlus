package org.wolmics.soundboardplus.gui.overlay

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.wolmics.soundboardplus.gui.theme.PanelRenderer.drawPanel
import org.wolmics.soundboardplus.gui.theme.ThemeManager

abstract class ScreenOverlay(
    protected val ctx: OverlayContext,
    protected open val overlayWidth: Int = 200,
    protected open val overlayHeight: Int = 100,
    private val dismissOnOutsideClick: Boolean = true,
    private val onDismiss: (() -> Unit)? = null
) {
    var isVisible = false
        private set

    protected val font get() = ctx.font
    protected val screenWidth get() = ctx.screenWidth
    protected val screenHeight get() = ctx.screenHeight

    // Center of the soundboard panel, falling back to the screen when no panel rect was supplied.
    private val anchorCenterX get() = if (ctx.panelWidth > 0) ctx.panelX + ctx.panelWidth / 2 else screenWidth / 2
    private val anchorCenterY get() = if (ctx.panelHeight > 0) ctx.panelY + ctx.panelHeight / 2 else screenHeight / 2

    protected val x get() = (anchorCenterX - overlayWidth / 2)
        .coerceIn(0, (screenWidth - overlayWidth).coerceAtLeast(0))
    protected val y get() = (anchorCenterY - overlayHeight / 2)
        .coerceIn(0, (screenHeight - overlayHeight).coerceAtLeast(0))

    fun show() { isVisible = true; onShow(); layout() }
    fun hide() { isVisible = false; onDismiss?.invoke(); onHide() }

    protected open fun onShow() {}
    protected open fun onHide() {}

    protected open fun layout() {}

    fun getMid(name: Component): Int {
        return x + overlayWidth / 2 - font.width(name) / 2
    }

    fun render(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (!isVisible) return
        layout()
        renderDimOverlay(graphics)
        renderBackground(graphics)
        renderContent(graphics, mouseX, mouseY, delta)
    }

    fun mouseClicked(click: MouseButtonEvent, double: Boolean): Boolean {
        if (!isVisible) return false
        layout()
        val inside = click.x >= x && click.x <= x + overlayWidth &&
                click.y >= y && click.y <= y + overlayHeight
        return if (inside) {
            onMouseClicked(click, double)
            true
        } else {
            if (dismissOnOutsideClick) hide()
            true
        }
    }

    // Lets an overlay follow a mouse drag (e.g. a color picker).
    fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        if (!isVisible) return false
        onMouseDragged(click, offsetX, offsetY)
        return true
    }

    // Always consumes the release while visible.
    fun mouseReleased(click: MouseButtonEvent): Boolean {
        if (!isVisible) return false
        onMouseReleased(click)
        return true
    }

    fun keyPressed(input: KeyEvent): Boolean {
        if (!isVisible) return false
        if (input.key == InputConstants.KEY_ESCAPE) { hide(); return true }
        return onKeyPressed(input)
    }

    fun charTyped(input: CharacterEvent): Boolean {
        if (!isVisible) return false
        return onCharTyped(input)
    }

    protected open fun onMouseClicked(click: MouseButtonEvent, double: Boolean) {}
    protected open fun onMouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double) {}
    protected open fun onMouseReleased(click: MouseButtonEvent) {}
    protected open fun onKeyPressed(input: KeyEvent): Boolean = true
    protected abstract fun renderContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float)
    protected open fun onCharTyped(input: CharacterEvent): Boolean = true

    private fun renderDimOverlay(graphics: GuiGraphicsExtractor) {
        graphics.fill(0, 0, screenWidth, screenHeight, ThemeManager.current.overlayDim)
    }

    private fun renderBackground(graphics: GuiGraphicsExtractor) {
        drawPanel(graphics, x, y, x + overlayWidth, y + overlayHeight)
    }
}