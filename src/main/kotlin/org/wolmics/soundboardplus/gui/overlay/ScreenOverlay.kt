package org.wolmics.soundboardplus.gui.overlay

import org.lwjgl.glfw.GLFW
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.input.CharInput
import net.minecraft.client.input.KeyInput
import net.minecraft.client.gui.Click
import net.minecraft.text.Text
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

    fun getMid(name: Text): Int {
        return x + overlayWidth / 2 - font.getWidth(name) / 2
    }

    fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        if (!isVisible) return
        layout()
        renderDimOverlay(context)
        renderBackground(context)
        renderContent(context, mouseX, mouseY, delta)
    }

    fun mouseClicked(click: Click, double: Boolean): Boolean {
        if (!isVisible) return false
        layout()
        val inside = click.x() >= x && click.x() <= x + overlayWidth &&
                click.y() >= y && click.y() <= y + overlayHeight
        return if (inside) {
            onMouseClicked(click, double)
            true
        } else {
            if (dismissOnOutsideClick) hide()
            true
        }
    }

    // Lets an overlay follow a mouse drag (e.g. a color picker).
    fun mouseDragged(click: Click, offsetX: Double, offsetY: Double): Boolean {
        if (!isVisible) return false
        onMouseDragged(click, offsetX, offsetY)
        return true
    }

    // Always consumes the release while visible.
    fun mouseReleased(click: Click): Boolean {
        if (!isVisible) return false
        onMouseReleased(click)
        return true
    }

    fun keyPressed(input: KeyInput): Boolean {
        if (!isVisible) return false
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) { hide(); return true }
        return onKeyPressed(input)
    }

    fun charTyped(input: CharInput): Boolean {
        if (!isVisible) return false
        return onCharTyped(input)
    }

    protected open fun onMouseClicked(click: Click, double: Boolean) {}
    protected open fun onMouseDragged(click: Click, offsetX: Double, offsetY: Double) {}
    protected open fun onMouseReleased(click: Click) {}
    protected open fun onKeyPressed(input: KeyInput): Boolean = true
    protected abstract fun renderContent(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float)
    protected open fun onCharTyped(input: CharInput): Boolean = true

    private fun renderDimOverlay(context: DrawContext) {
        context.fill(0, 0, screenWidth, screenHeight, ThemeManager.current.overlayDim)
    }

    private fun renderBackground(context: DrawContext) {
        drawPanel(context, x, y, x + overlayWidth, y + overlayHeight)
    }
}