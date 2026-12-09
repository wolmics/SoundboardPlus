package org.wolmics.soundboardplus.gui.util

import net.minecraft.client.gui.GuiGraphicsExtractor


data class Hitbox(val x: Int, val y: Int, val width: Int, val height: Int) {

    val right: Int get() = x + width
    val bottom: Int get() = y + height

    fun contains(mouseX: Int, mouseY: Int): Boolean =
        mouseX >= x && mouseX < right && mouseY >= y && mouseY < bottom

    // Hit test against the extractor's cursor. The cursor reads -1 inside extractWithoutMouse, so
    // a suppressed part of the frame comes out inert without knowing it was suppressed.
    fun containsCursor(graphics: GuiGraphicsExtractor): Boolean =
        contains(graphics.mouseX(), graphics.mouseY())

    // The area shared by both boxes, or an empty box when they do not overlap.
    fun intersect(other: Hitbox): Hitbox {
        val left = maxOf(x, other.x)
        val top = maxOf(y, other.y)
        val clippedRight = minOf(right, other.right)
        val clippedBottom = minOf(bottom, other.bottom)
        return if (clippedRight > left && clippedBottom > top)
            Hitbox(left, top, clippedRight - left, clippedBottom - top)
        else Hitbox(0, 0, 0, 0)
    }
}
