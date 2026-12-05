package org.wolmics.soundboardplus.gui.overlay

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.Util
import org.wolmics.soundboardplus.SoundboardPlusClient
import org.wolmics.soundboardplus.YtDlpManager
import org.wolmics.soundboardplus.gui.components.ButtonVariant
import org.wolmics.soundboardplus.gui.components.ThemedButton
import org.wolmics.soundboardplus.gui.theme.FlatField
import org.wolmics.soundboardplus.gui.theme.PanelRenderer
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import org.wolmics.soundboardplus.util.ToastRenderer
import java.util.concurrent.CompletableFuture


class YtDlpOverlay(ctx: OverlayContext, private val title: Component) :
    ScreenOverlay(ctx) {

    private companion object {
        const val COMPACT_WIDTH = 200

        // Width once a search has run.
        const val EXPANDED_WIDTH = 300

        const val PAD = 12
        const val FIELD_H = 18
        const val BUTTON_W = 56
        const val FIELD_GAP = 6

        const val HEADER_CONTROL_Y = 5
        const val INPUT_ROW_Y = 28
        const val RESULTS_GAP = 8
        const val RESULT_H = 18
        const val MAX_RESULTS = 8

        // Top of the result list, once there is one.
        const val RESULTS_TOP = INPUT_ROW_Y + FIELD_H + RESULTS_GAP

        val DOWNLOAD_LABEL: Component = Component.literal("Download")
        val SEARCH_LABEL: Component = Component.literal("Search")
    }

    private var category: String? = null

    // Set by the first search, so the card widens to [EXPANDED_WIDTH] and stays there until closed.
    private var expanded = false

    // Set once a lookup has come back, so an empty list can be told apart from "not searched yet".
    @Volatile private var hasSearched = false
    @Volatile private var searching = false
    @Volatile private var searchFailed = false
    @Volatile private var results: List<YtDlpManager.SearchResult> = emptyList()

    // Bumped on every new search and on open, so a late answer cannot overwrite a newer one.
    @Volatile private var searchGeneration = 0

    override val overlayWidth: Int
        get() = if (expanded) EXPANDED_WIDTH else COMPACT_WIDTH

    override val overlayHeight: Int
        get() {
            val rows = visibleRowCount()
            val listHeight = if (rows > 0) RESULTS_GAP + rows * RESULT_H else 0
            return INPUT_ROW_Y + FIELD_H + listHeight + PAD
        }

    private val fieldW get() = overlayWidth - PAD * 2 - BUTTON_W - FIELD_GAP

    private val inputField: EditBox = FlatField.create(
        font, x + PAD, y + INPUT_ROW_Y, fieldW, FIELD_H,
        Component.literal("Link or search term")
    )

    private val closeButton = ThemedButton(
        x + overlayWidth - PAD - 18, y + HEADER_CONTROL_Y, 18, 14,
        Component.literal("✕"), ButtonVariant.CLOSE
    ) {
        hide()
    }

    private val folderButton = ThemedButton(
        x + overlayWidth - PAD - 40, y + HEADER_CONTROL_Y, font.width("Folder") + 12, 14,
        Component.literal("Folder"), ButtonVariant.GHOST
    ) {
        Util.getPlatform().openPath(SoundboardPlusClient.soundDir.toPath())
    }.apply {
        tooltip = Component.literal("Open sounds folder")
    }

    private val actionButton = ThemedButton(
        x + PAD + fieldW + FIELD_GAP, y + INPUT_ROW_Y, BUTTON_W, FIELD_H,
        SEARCH_LABEL, ButtonVariant.ACCENT
    ) {
        onAction()
    }

    init {
        inputField.setMaxLength(256)
    }

    fun setCategory(category: String?) {
        this.category = category
    }

    override fun onShow() {
        inputField.value = ""

        // Invalidates any lookup still running from the last time this was open.
        searchGeneration++

        hasSearched = false
        searching = false
        searchFailed = false
        results = emptyList()
        expanded = false

        inputField.isFocused = true
    }

    override fun onHide() {
        inputField.isFocused = false
    }

    // Re-anchors everything to the current card size.
    override fun layout() {
        val right = x + overlayWidth - PAD

        closeButton.setPosition(right - 18, y + HEADER_CONTROL_Y)
        folderButton.setPosition(right - 22 - folderButton.width, y + HEADER_CONTROL_Y)
        actionButton.setPosition(x + PAD + fieldW + FIELD_GAP, y + INPUT_ROW_Y)

        inputField.setWidth(fieldW - FlatField.PAD_X * 2)
        inputField.setX(x + PAD + FlatField.PAD_X)
        inputField.setY(FlatField.widgetY(y + INPUT_ROW_Y, FIELD_H))
    }

    private fun visibleRowCount(): Int = when {
        results.isNotEmpty() -> results.size.coerceAtMost(MAX_RESULTS)
        searching || searchFailed || hasSearched -> 1
        else -> 0
    }

    // ── Actions ─────────────────────────────────────────────────────────────────

    private fun onAction() {
        val input = inputField.value.trim()

        if (input.isBlank()) {
            ToastRenderer.showText("Enter a link or a search term!", 1500)
            return
        }

        if (looksLikeLink(input)) startDownload(input) else search(input)
    }

    private fun search(query: String) {
        if (searching) return

        val generation = ++searchGeneration
        expanded = true
        searching = true
        searchFailed = false
        hasSearched = false
        results = emptyList()

        CompletableFuture.runAsync {
            val found = YtDlpManager().searchYouTube(query, MAX_RESULTS)
            if (generation != searchGeneration) return@runAsync

            results = found.orEmpty()
            searchFailed = found == null
            hasSearched = true
            searching = false
        }
    }

    private fun startDownload(url: String) {
        CompletableFuture.runAsync { YtDlpManager().downloadUrlIntoSoundDir(url, category) }
        hide()
    }

    private fun looksLikeLink(value: String): Boolean {
        if (value.isEmpty() || value.any { it.isWhitespace() }) return false
        if (value.contains("://")) return true

        val slash = value.indexOf('/')
        return slash > 0 && value.substring(0, slash).contains('.')
    }

    // ── Input ───────────────────────────────────────────────────────────────────

    override fun onMouseClicked(click: MouseButtonEvent, double: Boolean) {
        val mx = click.x.toInt()
        val my = click.y.toInt()

        if (closeButton.mouseClicked(click, double)) return
        if (folderButton.mouseClicked(click, double)) return
        if (actionButton.mouseClicked(click, double)) return

        val resultIndex = resultIndexAt(mx, my)
        if (resultIndex != null) {
            startDownload(results[resultIndex].url)
            return
        }

        val overField = isOver(x + PAD, y + INPUT_ROW_Y, fieldW, FIELD_H, mx, my)
        inputField.isFocused = overField
        if (overField) inputField.mouseClicked(click, double)
    }

    override fun onKeyPressed(input: KeyEvent): Boolean {
        if (input.key == InputConstants.KEY_RETURN) {
            val value = inputField.value.trim()
            if (value.isBlank()) hide() else onAction()
            return true
        }

        inputField.keyPressed(input)
        // Consumed either way: keys the field rejects must not reach the screen's shortcuts.
        return true
    }

    override fun onCharTyped(input: CharacterEvent): Boolean {
        inputField.charTyped(input)
        return true
    }

    private fun isOver(x1: Int, y1: Int, w: Int, h: Int, mx: Int, my: Int): Boolean =
        mx in x1 until x1 + w && my in y1 until y1 + h

    // Index into [results] for a click at the given position.
    private fun resultIndexAt(mx: Int, my: Int): Int? {
        if (results.isEmpty()) return null

        val rowX = x + PAD
        val rowW = overlayWidth - PAD * 2
        if (mx !in rowX until rowX + rowW) return null

        val offset = my - (y + RESULTS_TOP)
        if (offset < 0) return null

        val index = offset / RESULT_H
        if (index >= MAX_RESULTS || index !in results.indices) return null

        return index
    }

    // ── Rendering ───────────────────────────────────────────────────────────────

    override fun renderContent(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val theme = ThemeManager.current
        val fieldX = x + PAD
        val link = looksLikeLink(inputField.value.trim())

        // Label follows the input, so the single button always names what it will do.
        actionButton.message = if (link) DOWNLOAD_LABEL else SEARCH_LABEL
        actionButton.tooltip = if (link) {
            Component.literal("Download this link\n into the selected category")
        } else {
            Component.literal("Search YouTube\n for this title")
        }

        graphics.text(font, title.copy().withStyle(ChatFormatting.BOLD), fieldX, y + 11, theme.textPrimary, false)

        FlatField.drawBackground(graphics, fieldX, y + INPUT_ROW_Y, fieldW, FIELD_H, inputField.isFocused)
        val placeholder = if (expanded) "Paste a link, or search a title..." else "Link or search..."
        drawPlaceholder(graphics, inputField.value, placeholder, fieldX, y + INPUT_ROW_Y)
        inputField.extractRenderState(graphics, mouseX, mouseY, delta)

        renderResults(graphics, mouseX, mouseY)

        closeButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight, drawTooltip = false)
        folderButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight, drawTooltip = false)
        actionButton.render(graphics, mouseX, mouseY, font, screenWidth, screenHeight, drawTooltip = false)

        // Hints last so nothing can paint over them
        closeButton.renderTooltip(graphics, font, screenWidth, screenHeight)
        folderButton.renderTooltip(graphics, font, screenWidth, screenHeight)
        actionButton.renderTooltip(graphics, font, screenWidth, screenHeight)
    }

    private fun renderResults(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val theme = ThemeManager.current
        val rowX = x + PAD
        val rowW = overlayWidth - PAD * 2
        val firstRowY = y + RESULTS_TOP

        when {
            searching -> {
                drawStatusLine(graphics, "Searching YouTube...", rowX, firstRowY, theme.textSecondary)
                return
            }
            searchFailed -> {
                drawStatusLine(graphics, "Search failed - see yt-dlp.log", rowX, firstRowY, theme.danger)
                return
            }
            !hasSearched -> return
            results.isEmpty() -> {
                drawStatusLine(graphics, "No results", rowX, firstRowY, theme.textDisabled)
                return
            }
        }

        val hoveredIndex = resultIndexAt(mouseX, mouseY)

        results.take(MAX_RESULTS).forEachIndexed { index, result ->
            val rowY = firstRowY + index * RESULT_H

            if (index == hoveredIndex) {
                PanelRenderer.fillRounded(graphics, rowX, rowY, rowX + rowW, rowY + RESULT_H, theme.hoverWash)
            }

            val duration = formatDuration(result.durationSeconds)
            val durationW = if (duration.isEmpty()) 0 else font.width(duration)
            val maxTitleW = (rowW - durationW - 16).coerceAtLeast(20)

            var label = result.title
            if (font.width(label) > maxTitleW) {
                label = font.plainSubstrByWidth(label, maxTitleW - 8) + "…"
            }

            val textY = rowY + (RESULT_H - 8) / 2 + 1
            graphics.text(font, label, rowX + 4, textY, theme.textPrimary, false)

            if (duration.isNotEmpty()) {
                graphics.text(font, duration, rowX + rowW - 4 - durationW, textY, theme.textSecondary, false)
            }
        }
    }

    private fun drawStatusLine(
        graphics: GuiGraphicsExtractor,
        text: String,
        rowX: Int,
        rowY: Int,
        color: Int
    ) {
        graphics.text(font, text, rowX + 2, rowY + (RESULT_H - 8) / 2 + 1, color, false)
    }

    private fun drawPlaceholder(
        graphics: GuiGraphicsExtractor,
        value: String,
        text: String,
        fieldX: Int,
        fieldY: Int
    ) {
        if (value.isNotEmpty()) return

        // The idle card is narrow, so trim rather than let a long hint run over the field's edge.
        val maxW = fieldW - FlatField.PAD_X * 2
        val label = if (font.width(text) > maxW) font.plainSubstrByWidth(text, maxW - 8) + "…" else text

        graphics.text(
            font, label,
            fieldX + FlatField.PAD_X, fieldY + (FIELD_H - 8) / 2,
            ThemeManager.current.textDisabled, false
        )
    }

    // "3:59" for songs, "1:02:03" for the long ones; live streams report no length at all.
    private fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""

        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
