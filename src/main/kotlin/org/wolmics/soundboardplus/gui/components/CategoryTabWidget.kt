package org.wolmics.soundboardplus.gui.components

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.util.Util
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.gui.util.Hitbox
import org.wolmics.soundboardplus.gui.theme.ColorUtil.withAlpha
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

// Colors when a Category is selected as drop target
private const val DRAG_VALID = 0xFF63E69A.toInt()
private const val DRAG_VALID_TEXT = 0xFFE8FFF0.toInt()

private const val TAB_PAD = 7   // horizontal padding inside each tab
private const val TAB_GAP = 2

// Left/right strip arrows, shown only when the tabs do not fit on one row
private const val ARROW_W = 14
private const val ARROW_GAP = 2

// Wheel scrolling: distance per wheel notch
private const val SCROLL_PIXELS_PER_NOTCH = 34f

// How fast scrolling and sliding tabs catch up (exponential easing, ~50 ms time constant)
private const val EASE_PER_MS = 0.02

// Edge auto-scroll while a tab is being dragged: within this many pixels of either end of the
// strip it starts scrolling by itself, faster the closer the cursor gets to the edge.
private const val DRAG_EDGE_ZONE = 32f
private const val DRAG_EDGE_MAX_SPEED = 0.6f // pixels per millisecond right at the edge

private const val DRAG_THRESHOLD = 3

class CategoryTabWidget(
    private val font: Font,
    private val barY: Int,
    private val barHeight: Int,
    private val getCategories: () -> List<String>,
    private val getSelectedCategory: () -> String?,
    private val getDraggingSound: () -> SoundData?,
    private val getDragPosition: () -> Pair<Int, Int>,
    private val onMoveCategory: (Int, Int) -> Unit,
) {

    sealed interface Action {
        data class SelectCategory(val category: String?) : Action
        object AddCategory : Action
        // The strip handled the click itself (e.g. a scroll arrow).
        object Handled : Action
    }

    var scrollOffset: Float
        get() = targetScroll
        set(value) {
            // Not clamped to maxScroll here: it is only known after the first render (e.g. right
            // after the widget is rebuilt), and the strip is re-clamped once it has been measured.
            scroll = value.coerceAtLeast(0f)
            targetScroll = value.coerceAtLeast(0f)
        }

    private data class TabDef(val label: String, val action: Action)
    private data class TabRect(val x: Int, val w: Int, val action: Action)
    private val tabRects = mutableListOf<TabRect>()

    // Where each tab is currently drawn, so a reorder can slide them instead of snapping.
    private val animatedX = mutableMapOf<Action, Float>()

    // Right-drag reorder state
    private var reorderingCategory: String? = null
    private var reorderTabX = 0f
    private var reorderTabW = 0
    private var reorderGrabOffset = 0f
    private var reorderMoved = false

    private var reorderEngaged = false

    private var pressX = 0

    val isReordering: Boolean get() = reorderingCategory != null

    private var scroll = 0f
    private var targetScroll = 0f
    private var maxScroll = 0f
    private var lastFrameTime = 0L

    // Visible part of the strip, recorded on every render so wheel input can be scoped to it.
    private var viewLeft = 0
    private var viewRight = 0

    // Arrow hitboxes and availability, recorded on every render.
    private var leftArrowBox = Hitbox(0, 0, 0, 0)
    private var rightArrowBox = Hitbox(0, 0, 0, 0)
    private var leftArrowEnabled = false
    private var rightArrowEnabled = false

    private val textY get() = barY + (barHeight - 8) / 2

    private fun labelOf(category: String) = category.replaceFirstChar { it.uppercase() }
    private fun tabWidth(label: String) = font.width(label) + TAB_PAD * 2

    fun render(graphics: GuiGraphicsExtractor, areaLeft: Int, areaRight: Int) {
        // Read the cursor from the extractor, like every other 26.4 render path: it is the real
        // position normally and -1 inside extractWithoutMouse, so hover and edge auto-scroll turn
        // themselves off under an overlay without any caller having to say so.
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()

        tabRects.clear()

        val defs = buildList {
            add(TabDef("All", Action.SelectCategory(null)))
            for (category in getCategories()) {
                add(TabDef(labelOf(category), Action.SelectCategory(category)))
            }
            add(TabDef("+", Action.AddCategory))
        }

        val selected = Action.SelectCategory(getSelectedCategory())
        val dragged = reorderingCategory?.let { Action.SelectCategory(it) }

        val tabWidths = defs.map { tabWidth(it.label) }
        val totalContentWidth = tabWidths.sum() + (defs.size - 1) * TAB_GAP

        // Reserve room for both arrows only when the tabs overflow the full strip width.
        val fullWidth = areaRight - areaLeft
        val needsArrows = totalContentWidth > fullWidth
        val arrowInset = if (needsArrows) ARROW_W + ARROW_GAP else 0
        viewLeft = areaLeft + arrowInset
        viewRight = areaRight - arrowInset
        val viewportWidth = (viewRight - viewLeft).coerceAtLeast(1)

        // How far the strip can travel before its last tab sits flush against the right edge
        maxScroll = (totalContentWidth - viewportWidth).coerceAtLeast(0).toFloat()
        targetScroll = targetScroll.coerceIn(0f, maxScroll)
        scroll = scroll.coerceIn(0f, maxScroll)
        val elapsed = animateScroll(mouseX)

        val scrollable = maxScroll > 0f
        if (scrollable) graphics.enableScissor(viewLeft, barY, viewRight, barY + barHeight)

        // Tabs that disappeared (deleted category) don't need a stored position any more.
        animatedX.keys.retainAll(defs.mapTo(mutableSetOf()) { it.action })
        val ease = easeFactor(elapsed)

        // The dragged tab is drawn after the loop, so it floats above the ones sliding under it.
        var draggedDef: TabDef? = null

        val originX = viewLeft - scroll
        var targetX = 0f

        for ((index, def) in defs.withIndex()) {
            val w = tabWidths[index]

            if (def.action == dragged) {
                // Follows the cursor exactly; the tabs it passes slide out of the way.
                animatedX[def.action] = reorderTabX - originX
                draggedDef = def
            } else {
                val x = approach(animatedX[def.action] ?: targetX, targetX, ease)
                animatedX[def.action] = x
                drawTab(graphics, def, (originX + x).roundToInt(), w, def.action == selected, mouseX, mouseY)
            }

            targetX += w + TAB_GAP
        }

        draggedDef?.let {
            // The strip can slide under a held drag without the cursor moving, so the landing slot
            // has to be re-checked here as well as on every mouse movement.
            updateReorderTarget()
            drawTab(graphics, it, reorderTabX.roundToInt(), reorderTabW, true, mouseX, mouseY, raised = true)
        }

        if (scrollable) graphics.disableScissor()

        leftArrowBox = if (needsArrows) Hitbox(areaLeft, barY, ARROW_W, barHeight) else Hitbox(0, 0, 0, 0)
        rightArrowBox = if (needsArrows) Hitbox(areaRight - ARROW_W, barY, ARROW_W, barHeight) else Hitbox(0, 0, 0, 0)
        leftArrowEnabled = needsArrows && scroll > 0.5f
        rightArrowEnabled = needsArrows && scroll < maxScroll - 0.5f

        if (needsArrows) {
            drawArrow(graphics, areaLeft, "◀", leftArrowEnabled, mouseX, mouseY)
            drawArrow(graphics, areaRight - ARROW_W, "▶", rightArrowEnabled, mouseX, mouseY)
        }
    }

    private fun drawArrow(
        graphics: GuiGraphicsExtractor,
        x: Int,
        label: String,
        enabled: Boolean,
        mouseX: Int,
        mouseY: Int
    ) {
        val theme = ThemeManager.current
        val hovered = enabled && Hitbox(x, barY, ARROW_W, barHeight).contains(mouseX, mouseY)
        if (hovered) {
            PanelRenderer.fillRounded(graphics, x, barY + 1, x + ARROW_W, barY + barHeight - 1, theme.hoverWash)
        }
        val color = when {
            !enabled -> theme.textDisabled
            hovered -> theme.textPrimary
            else -> theme.textSecondary
        }
        val tx = x + (ARROW_W - font.width(label)) / 2
        graphics.text(font, label, tx, textY, color, false)
    }

    private fun scrollPage(direction: Int) {
        val page = (viewRight - viewLeft).toFloat().coerceAtLeast(1f)
        targetScroll = (targetScroll + direction * page).coerceIn(0f, maxScroll)
    }

    fun mouseScrolled(mouseX: Int, mouseY: Int, verticalAmount: Double): Boolean {
        if (maxScroll <= 0f) return false
        if (mouseY < barY || mouseY >= barY + barHeight) return false
        if (mouseX < viewLeft || mouseX >= viewRight) return false

        // Wheel up (positive) reveals earlier tabs, wheel down reveals later ones.
        targetScroll = (targetScroll - (verticalAmount * SCROLL_PIXELS_PER_NOTCH).toFloat())
            .coerceIn(0f, maxScroll)
        return true
    }

    private fun easeFactor(elapsed: Long) = (1.0 - exp(-EASE_PER_MS * elapsed)).toFloat()

    private fun approach(current: Float, target: Float, ease: Float) =
        if (abs(target - current) < 0.05f) target else current + (target - current) * ease

    // Moves the drawn offset toward the target, one frame's worth at a time.
    // Returns the frame time in milliseconds, which the tab slide easing reuses.
    private fun animateScroll(mouseX: Int): Long {
        val now = Util.getMillis()
        val elapsed = if (lastFrameTime == 0L) 16L else (now - lastFrameTime).coerceIn(0L, 50L)
        lastFrameTime = now

        autoScrollAtEdge(mouseX, elapsed)

        scroll = approach(scroll, targetScroll, easeFactor(elapsed))
        return elapsed
    }

    // While a tab is dragged near either end of the strip, nudges the target offset along so the
    // rest of the categories come into reach without the wheel. The further out the cursor is, the
    // faster it goes, up to DRAG_EDGE_MAX_SPEED.
    private fun autoScrollAtEdge(mouseX: Int, elapsed: Long) {
        if (!reorderEngaged || maxScroll <= 0f) return

        val direction = when {
            mouseX < viewLeft + DRAG_EDGE_ZONE ->
                -(((viewLeft + DRAG_EDGE_ZONE) - mouseX) / DRAG_EDGE_ZONE).coerceIn(0f, 1f)
            mouseX > viewRight - DRAG_EDGE_ZONE ->
                ((mouseX - (viewRight - DRAG_EDGE_ZONE)) / DRAG_EDGE_ZONE).coerceIn(0f, 1f)
            else -> 0f
        }
        if (direction == 0f) return

        targetScroll = (targetScroll + direction * DRAG_EDGE_MAX_SPEED * elapsed).coerceIn(0f, maxScroll)
    }

    private fun tabAt(x: Int, y: Int): TabRect? =
        if (y !in barY until barY + barHeight) null
        else tabRects.firstOrNull { x in it.x until it.x + it.w }

    fun mouseClicked(x: Int, y: Int): Action? {
        if (leftArrowBox.contains(x, y)) {
            if (leftArrowEnabled) scrollPage(-1)
            return Action.Handled
        }
        if (rightArrowBox.contains(x, y)) {
            if (rightArrowEnabled) scrollPage(1)
            return Action.Handled
        }
        return tabAt(x, y)?.action
    }

    // The "All" tab or a category tab under the cursor (never the "+" adder).
    fun categoryTabAt(x: Int, y: Int): Action.SelectCategory? = tabAt(x, y)?.action as? Action.SelectCategory

    // ── Reordering (right-drag) ─────────────────────────────────────────────────

    // Grabs the category tab under the cursor. Returns false when there is nothing to reorder.
    fun mouseRightPressed(x: Int, y: Int): Boolean {
        val category = categoryTabAt(x, y)?.category ?: return false
        val relativeX = animatedX[Action.SelectCategory(category)] ?: return false

        reorderingCategory = category
        reorderTabW = tabWidth(labelOf(category))
        reorderTabX = viewLeft - scroll + relativeX
        reorderGrabOffset = x - reorderTabX
        pressX = x
        reorderMoved = false
        reorderEngaged = false
        return true
    }

    fun mouseDragged(x: Int, y: Int): Boolean {
        if (reorderingCategory == null) return false
        if (abs(x - pressX) > DRAG_THRESHOLD) reorderEngaged = true
        if (!reorderEngaged) return true

        reorderTabX = x - reorderGrabOffset
        updateReorderTarget()
        return true
    }

    // Moves the dragged category once its middle passes the middle of another tab.
    private fun updateReorderTarget() {
        val category = reorderingCategory ?: return
        val categories = getCategories()
        val from = categories.indexOf(category)
        if (from < 0) return

        val center = reorderTabX - (viewLeft - scroll) + reorderTabW / 2f
        var x = (tabWidth("All") + TAB_GAP).toFloat()
        // How many of the other categories the dragged tab has passed: that is its new index.
        var to = 0
        for (other in categories) {
            val w = tabWidth(labelOf(other))
            if (other != category && center > x + w / 2f) to++
            x += w + TAB_GAP
        }

        if (to != from) {
            onMoveCategory(from, to)
            reorderMoved = true
        }
    }

    // Ends the reorder. True when the order actually changed, so the caller can persist it.
    fun mouseReleased(): Boolean {
        val moved = reorderingCategory != null && reorderMoved
        reorderingCategory = null
        reorderMoved = false
        reorderEngaged = false
        return moved
    }

    // Clipped to only the visible part of the strip. Takes explicit coordinates because it is also
    // asked about the drag ghost's position, not only the cursor.
    private fun isHovered(x: Int, w: Int, mouseX: Int, mouseY: Int): Boolean {
        val strip = Hitbox(viewLeft, barY, viewRight - viewLeft, barHeight)
        return Hitbox(x, barY, w, barHeight).intersect(strip).contains(mouseX, mouseY)
    }

    // Registers a tab's visible part, so tabs scrolled out of view never react to clicks.
    private fun registerTab(x: Int, w: Int, action: Action) {
        val left = maxOf(x, viewLeft)
        val right = minOf(x + w, viewRight)
        if (right > left) tabRects.add(TabRect(left, right - left, action))
    }

    private fun drawTab(
        graphics: GuiGraphicsExtractor,
        def: TabDef,
        x: Int,
        w: Int,
        active: Boolean,
        mouseX: Int,
        mouseY: Int,
        raised: Boolean = false
    ) {
        val theme = ThemeManager.current
        val hovered = isHovered(x, w, mouseX, mouseY)

        // During a drag, highlight the tab the ghost is hovering over
        val isDragTarget = getDraggingSound() != null && def.action != Action.AddCategory &&
            getDragPosition().let { (dragX, dragY) -> isHovered(x, w, dragX, dragY) }

        val textCol = when {
            raised -> theme.accent
            isDragTarget -> DRAG_VALID_TEXT
            active || hovered -> theme.textPrimary
            else -> theme.textSecondary
        }

        val wash = when {
            raised -> withAlpha(theme.accent, 0x2E)
            isDragTarget -> withAlpha(DRAG_VALID, 0x30)
            hovered && !active -> theme.hoverWash
            else -> null
        }
        if (wash != null) {
            PanelRenderer.fillRounded(graphics, x, barY + 1, x + w, barY + barHeight - 1, wash)
        }

        graphics.text(font, def.label, x + TAB_PAD, textY, textCol, false)

        // The selected tab gets a slim underline spanning just its text.
        if (active || isDragTarget || raised) {
            val lineColor = if (isDragTarget) DRAG_VALID else theme.accent
            graphics.fill(x + TAB_PAD - 2, barY + barHeight - 2, x + w - TAB_PAD + 2, barY + barHeight, lineColor)
        }

        registerTab(x, w, def.action)
    }
}