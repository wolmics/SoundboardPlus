package org.wolmics.soundboardplus.gui

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.gui.components.ButtonIcon
import org.wolmics.soundboardplus.gui.components.ButtonVariant
import org.wolmics.soundboardplus.gui.components.ThemedButton
import org.wolmics.soundboardplus.gui.overlay.CategoryConfigOverlay
import org.wolmics.soundboardplus.gui.overlay.ConfigOverlay
import org.wolmics.soundboardplus.gui.overlay.OverlayContext
import org.wolmics.soundboardplus.gui.overlay.ThemeSelectOverlay
import org.wolmics.soundboardplus.gui.overlay.YtDlpOverlay
import org.wolmics.soundboardplus.gui.theme.ColorUtil.withAlpha
import org.wolmics.soundboardplus.gui.theme.FlatField
import org.wolmics.soundboardplus.gui.theme.PanelRenderer.drawPanel
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import org.wolmics.soundboardplus.gui.theme.WindowGeometry
import org.wolmics.soundboardplus.util.RadioHud
import org.wolmics.soundboardplus.util.SoundboardSession
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.gui.components.CategoryTabWidget
import org.wolmics.soundboardplus.gui.components.ProgressBar
import org.wolmics.soundboardplus.gui.components.ResultListWidget
import org.wolmics.soundboardplus.gui.components.VolumeSlider
import org.wolmics.soundboardplus.gui.overlay.DeleteCategoryOverlay
import org.wolmics.soundboardplus.gui.theme.PanelRenderer


class SoundboardScreen(
    private val parent: Screen? = null,
    private val openConfig: Boolean = false
) : Screen(Component.literal("Soundboard")) {

    private val mc = Minecraft.getInstance()

    companion object {
        private const val DEFAULT_PANEL_WIDTH = 360
        private const val DEFAULT_LIST_H = 150
        private const val MIN_PANEL_WIDTH = 280
        private const val MAX_PANEL_WIDTH = 560
        private const val MIN_LIST_H = 60
        private const val MAX_LIST_H = 500

        private const val PAD = 10
        private const val RESIZE_HANDLE = 10

        private const val TITLE_H = 18
        private const val TAB_H = 16
        private const val FIELD_H = 16
        private const val LIST_ITEM_H = 17

        private const val PLAYER_ROW_H = 18
        private const val PROGRESS_H = 12
        private const val VOLUME_H = 12
        private const val ROW_GAP = 2
    }

    // These can be toggled in the settings overlay at runtime, so they are not constants.
    private var showProgress = SoundboardConfig.data.showProgressBar

    // Two rows only (the volume sliders are a popover)
    private val playerHeight get() = 4 + PLAYER_ROW_H +
            (if (showProgress) ROW_GAP + PROGRESS_H else 0) + 6

    // The two dimensions the user can drag-resize: overall width, and how tall the sound list is.
    private var panelWidth = DEFAULT_PANEL_WIDTH
    private var listH = DEFAULT_LIST_H

    private val chromeHeight get() = TITLE_H + TAB_H + 5 + FIELD_H + 4 + 4 + playerHeight
    private val panelHeight get() = chromeHeight + listH

    // Window position. Changed only by dragging the title bar (or when the game window shrinks).
    private var panelX = 0
    private var panelY = 0

    private var tabY = 0
    private var searchY = 0
    private var listY = 0
    private var playerY = 0

    private var tabAreaLeft = 0
    private var tabAreaRight = 0
    private var searchW = 0
    private var nowPlayingW = 0
    private var nowPlayingY = 0

    private lateinit var queryField: EditBox
    private lateinit var resultsList: ResultListWidget
    private lateinit var categoryTabWidget: CategoryTabWidget

    private lateinit var detailLocalSlider: VolumeSlider
    private lateinit var detailPlayerSlider: VolumeSlider
    private lateinit var progressBar: ProgressBar
    private lateinit var volumeBackdrop: PopoverBackground

    // Volume popover geometry (recomputed on every layout pass), and the slider being dragged.
    private var volumePanelOpen = false
    private var volumePanelX = 0
    private var volumePanelY = 0
    private var volumePanelW = 0
    private var volumePanelH = 0
    private var volumeDragSlider: VolumeSlider? = null

    private lateinit var pauseButton: ThemedButton
    private lateinit var stopAllButton: ThemedButton
    private lateinit var soundLoopButton: ThemedButton
    private lateinit var volumeButton: ThemedButton
    private lateinit var detailBindBtn: ThemedButton
    private lateinit var soundDeleteButton: ThemedButton

    private lateinit var sortButton: ThemedButton
    private lateinit var downloadButton: ThemedButton
    private lateinit var themeButton: ThemedButton
    private lateinit var configButton: ThemedButton
    private lateinit var closeButton: ThemedButton

    // Every ThemedButton on this screen - rendered and click-tested manually each frame.
    private val themedButtons = mutableListOf<ThemedButton>()

    // Shared by every overlay: screen size plus the panel rect they center their cards on.
    private lateinit var overlayCtx: OverlayContext
    private lateinit var categoryOverlay: CategoryConfigOverlay
    private lateinit var downloadOverlay: YtDlpOverlay
    private lateinit var deleteConfirmOverlay: DeleteCategoryOverlay
    private lateinit var themeSelectOverlay: ThemeSelectOverlay
    private lateinit var configOverlay: ConfigOverlay

    private var selectedSound: SoundData? = null
    private var selectedCategory: String? = null
    private var isBinding = false

    private var swallowNextChar = false
    private var results: List<SoundData> = emptyList()
    private var categoryList: List<String> = emptyList()

    // Sound Sorting stuff
    enum class SortMethod(val label: String) {
        ALPHABETICAL("A–Z"),
        RECENTLY_ADDED("Recent"),
        MOST_PLAYED("Played");

        fun next(): SortMethod = entries[(ordinal + 1) % entries.size]
    }
    private var sortingMethod: SortMethod = SoundboardSession.getSortingMethod() ?: SortMethod.ALPHABETICAL

    // Sound that the user pressed down on
    private var dragCandidate: SoundData? = null
    private var dragStartX = 0
    private var dragStartY = 0
    private var draggingSound: SoundData? = null
    // Current cursor position while dragging
    private var dragX = 0
    private var dragY = 0

    private val dragThreshold = 6

    // Corner-resize state
    private var resizing = false
    private var resizeStartMouseX = 0
    private var resizeStartMouseY = 0
    private var resizeStartWidth = 0
    private var resizeStartListH = 0

    // Window-move state (dragging the title bar)
    private var movingWindow = false
    private var moveOffsetX = 0
    private var moveOffsetY = 0

    // Carried across layout rebuilds (resizing / moving the window)
    private var pendingQuery = ""
    private var sessionRestored = false

    override fun init() {
        // Size and position come from the config file, so they survive a game restart.
        val geometry = SoundboardConfig.data.window
        panelWidth = (geometry?.width ?: DEFAULT_PANEL_WIDTH).coerceIn(MIN_PANEL_WIDTH, MAX_PANEL_WIDTH)
        listH = (geometry?.listHeight ?: DEFAULT_LIST_H).coerceIn(MIN_LIST_H, MAX_LIST_H)

        // The saved position is clamped, in case the window was resized or the GUI scale changed.
        panelX = clampPanelX(geometry?.x ?: ((width - panelWidth) / 2))
        panelY = clampPanelY(geometry?.y ?: ((height - panelHeight) / 2))

        overlayCtx = OverlayContext(font, width, height, panelX, panelY, panelWidth, panelHeight)

        themeSelectOverlay = ThemeSelectOverlay(overlayCtx)
        configOverlay = ConfigOverlay(overlayCtx, this) { onSettingsChanged() }

        categoryOverlay = CategoryConfigOverlay(
            overlayCtx,
            onConfirm = { categoryName ->
                val created = SoundboardConfig.createNewCategory(categoryName)
                if (created) scanSounds()
                created
            }
        )

        downloadOverlay = YtDlpOverlay(
            overlayCtx, title = Component.literal("Download Sounds"),
        )

        deleteConfirmOverlay = DeleteCategoryOverlay(
            overlayCtx,
            title = Component.literal("Delete this category?").withStyle(ChatFormatting.BOLD),
            onConfirm = { categoryName ->
                SoundboardConfig.deleteCategory(categoryName)
                scanSounds()
            }
        )

        buildLayout(rescan = true)

        if (openConfig) configOverlay.show()
    }

    // Keeps the overlays anchored to the panel, which can be dragged or resized at any time.
    private fun syncOverlayContext() {
        overlayCtx.screenWidth = width
        overlayCtx.screenHeight = height
        overlayCtx.panelX = panelX
        overlayCtx.panelY = panelY
        overlayCtx.panelWidth = panelWidth
        overlayCtx.panelHeight = panelHeight
    }

    private fun clampPanelX(x: Int): Int = x.coerceIn(0, (width - panelWidth).coerceAtLeast(0))
    private fun clampPanelY(y: Int): Int = y.coerceIn(0, (height - panelHeight).coerceAtLeast(0))

    // Re-builds the layout.
    private fun onSettingsChanged() {
        val newShowProgress = SoundboardConfig.data.showProgressBar
        if (newShowProgress == showProgress) return

        showProgress = newShowProgress
        listH = listH.coerceIn(MIN_LIST_H, maxAllowedListH())
        panelY = clampPanelY(panelY)
        clearWidgets()
        buildLayout(rescan = false)
    }

    private fun buildLayout(rescan: Boolean) {
        themedButtons.clear()

        val hadList = ::resultsList.isInitialized
        val savedScroll = if (hadList) resultsList.scrollAmount() else 0.0
        pendingQuery = if (::queryField.isInitialized) queryField.value else ""
        val queryFocused = ::queryField.isInitialized && queryField.isFocused
        val savedTabScroll = if (::categoryTabWidget.isInitialized) categoryTabWidget.scrollOffset else 0f

        tabY = panelY + TITLE_H
        searchY = tabY + TAB_H + 5
        listY = searchY + FIELD_H + 4
        playerY = listY + listH + 4

        setupTitleBar()
        setupSearchRow()

        resultsList = ResultListWidget(
            mc, panelWidth - PAD * 2, listH, listY, LIST_ITEM_H,
            font = font,
            getSelectedSound = { selectedSound },
            getDraggingSound = { draggingSound },
            onSelectSound = { selectSound(it) },
            onEntryMouseDown = { sound, x, y -> onEntryMouseDown(sound, x, y) },
            onSoundListChanged = { rescanDisk -> scanSounds(refreshFromDisk = rescanDisk) },
        )
        resultsList.x = panelX + PAD
        addRenderableWidget(resultsList)

        setupPlayer()

        categoryTabWidget = CategoryTabWidget(
            font = font,
            barY = tabY,
            barHeight = TAB_H,
            getCategories = { categoryList },
            getSelectedCategory = { selectedCategory },
            getDraggingSound = { draggingSound },
            getDragPosition = { dragX to dragY },
            // Reordering only shuffles the list here; it is written to disk on mouse release.
            onMoveCategory = { from, to ->
                val categories = SoundboardConfig.data.categories
                if (from in categories.indices && to in categories.indices) {
                    categories.add(to, categories.removeAt(from))
                }
            },
        )
        categoryTabWidget.scrollOffset = savedTabScroll

        tabAreaLeft = panelX + PAD - 6
        tabAreaRight = panelX + panelWidth - PAD + 6

        isBinding = false

        if (rescan) {
            if (!sessionRestored) {
                sessionRestored = true
                if (SoundboardConfig.data.saveLastCategory) {
                    selectedCategory = SoundboardSession.getSelectedCategory()
                    categoryTabWidget.scrollOffset = SoundboardSession.getTabScroll() ?: 0f
                } else {
                    selectedCategory = null
                }
            }
            scanSounds()
            setInitialFocus(queryField)
        } else {
            // Just a move/resize - reuse what we already know instead of hitting disk again.
            resultsList.setResults(results)
            applySelectionState(selectedSound)
            resultsList.setScrollAmount(savedScroll)
            if (queryFocused) queryField.isFocused = true
        }
    }

    // ── Layout: title bar ────────────────────────────────────────────────────────

    private fun setupTitleBar() {
        val btnY = panelY + 2
        val btnH = TITLE_H - 2
        val closeW = 22
        val iconW = 20

        val closeX = panelX + panelWidth - closeW
        val configX = closeX - iconW
        val themeX = configX - iconW

        closeButton = ThemedButton(closeX, btnY, closeW, btnH, Component.literal("✕"), ButtonVariant.CLOSE) {
            onClose()
        }
        themedButtons += closeButton

        configButton = ThemedButton(configX, btnY, iconW, btnH, Component.literal("☰"), ButtonVariant.GHOST) {
            setVolumePanelOpen(false)
            configOverlay.show()
        }
        configButton.tooltip = Component.literal("Settings")
        themedButtons += configButton

        themeButton = ThemedButton(themeX, btnY, iconW, btnH, Component.literal("🎨"), ButtonVariant.GHOST) {
            themeSelectOverlay.show()
        }
        themeButton.tooltip = Component.literal("Appearance")
        themedButtons += themeButton
    }

    // ── Layout: search row ───────────────────────────────────────────────────────

    private fun setupSearchRow() {
        val contentLeft = panelX + PAD
        val contentRight = panelX + panelWidth - PAD

        val gap = 4
        val downloadW = 18
        val sortW = 52
        val downloadX = contentRight - downloadW
        val sortX = downloadX - gap - sortW

        searchW = (sortX - gap - contentLeft).coerceIn(80, 200)

        queryField = FlatField.create(font, contentLeft, searchY, searchW, FIELD_H, Component.literal("Search"))
        // Restore the text first, THEN attach the responder, so this doesn't fire a rescan.
        queryField.value = pendingQuery
        queryField.setResponder { scanSounds(refreshFromDisk = false) }
        addRenderableWidget(queryField)
        Minecraft.getInstance().onTextInputFocusChange(queryField, true)

        sortButton = ThemedButton(sortX, searchY, sortW, FIELD_H, Component.literal(sortingMethod.label + " ▾")) { btn ->
            sortingMethod = sortingMethod.next()
            SoundboardSession.setSortingMethod(sortingMethod)
            btn.message = Component.literal(sortingMethod.label + " ▾")
            btn.tooltip = buildSortTooltip()
            scanSounds(refreshFromDisk = false)
        }
        sortButton.tooltip = buildSortTooltip()
        themedButtons += sortButton

        downloadButton = ThemedButton(downloadX, searchY, downloadW, FIELD_H, Component.empty(), ButtonVariant.ACCENT) {
            downloadOverlay.setCategory(selectedCategory)
            downloadOverlay.show()
        }
        downloadButton.icon = ButtonIcon.DOWNLOAD
        downloadButton.tooltip = Component.literal("Download sounds")
        themedButtons += downloadButton
    }

    private fun buildSortTooltip(): Component {
        fun line(key: String, label: String, method: SortMethod): Component {
            val active = sortingMethod == method
            val color = if (active) ChatFormatting.GREEN else ChatFormatting.GRAY
            val prefix = if (active) "▸ " else "   "
            return Component.literal("$prefix$key  $label").withStyle(color)
        }

        return Component.literal("Sort by:\n")
            .append(line("1", "Alphabetically", SortMethod.ALPHABETICAL))
            .append(Component.literal("\n"))
            .append(line("2", "Recently Added", SortMethod.RECENTLY_ADDED))
            .append(Component.literal("\n"))
            .append(line("3", "Most Played", SortMethod.MOST_PLAYED))
    }

    // ── Layout: player strip ─────────────────────────────────────────────────────
    private fun setupPlayer() {
        val contentLeft = panelX + PAD
        val contentRight = panelX + panelWidth - PAD
        val contentW = panelWidth - PAD * 2
        val centerX = panelX + panelWidth / 2

        val row1Y = playerY + 4
        val btnY = row1Y + 1
        val btnH = PLAYER_ROW_H - 2

        val sideBtnW = 18
        val playBtnW = 26
        val transportGap = 4
        val transportW = sideBtnW * 2 + playBtnW + transportGap * 2
        val transportX = centerX - transportW / 2

        nowPlayingY = row1Y + (PLAYER_ROW_H - 8) / 2
        nowPlayingW = (transportX - 10 - contentLeft).coerceAtLeast(20)

        // Left: stop everything
        stopAllButton = ThemedButton(transportX, btnY, sideBtnW, btnH, Component.literal("■"), ButtonVariant.GHOST_DANGER) {
            SoundboardAudioSystem.stopAll()
            updateSoundLoopButtonText()
        }
        stopAllButton.active = false
        stopAllButton.tooltip = Component.literal("Stop all")
        themedButtons += stopAllButton

        pauseButton = ThemedButton(transportX + sideBtnW + transportGap, btnY, playBtnW, btnH, Component.literal("⏵"), ButtonVariant.ACCENT) {
            if (SoundboardAudioSystem.activeSoundsEmpty()) {
                RadioHud.startRadio()
            } else {
                SoundboardAudioSystem.playbackPaused = !SoundboardAudioSystem.playbackPaused
            }
        }
        themedButtons += pauseButton

        // Right: loop the selected sound
        soundLoopButton = ThemedButton(transportX + sideBtnW + transportGap + playBtnW + transportGap, btnY, sideBtnW, btnH, Component.empty(), ButtonVariant.GHOST) {
            toggleSoundLoop()
        }
        soundLoopButton.icon = ButtonIcon.LOOP
        soundLoopButton.active = false
        soundLoopButton.tooltip = Component.literal("Loop")
        themedButtons += soundLoopButton

        // Right: volume popover chip, then keybind chip + delete
        volumeButton = ThemedButton(contentRight - 86, btnY, 18, btnH, Component.literal("♪"), ButtonVariant.GHOST) {
            setVolumePanelOpen(!volumePanelOpen)
        }
        volumeButton.tooltip = Component.literal("Volume")
        volumeButton.toggled = volumePanelOpen
        themedButtons += volumeButton

        soundDeleteButton = ThemedButton(contentRight - 16, btnY, 16, btnH, Component.literal("🗑"), ButtonVariant.GHOST_DANGER) {
            if (selectedSound != null) {
                SoundboardAudioSystem.stop(selectedSound!!)
                SoundboardConfig.deleteSound(selectedSound!!.id)
                scanSounds()
            }
        }
        soundDeleteButton.active = false
        soundDeleteButton.tooltip = Component.literal("Delete sound")
        themedButtons += soundDeleteButton

        detailBindBtn = ThemedButton(contentRight - 16 - 4 - 44, btnY, 44, btnH, Component.literal("-")) {
            if (selectedSound != null) {
                isBinding = true
                detailBindBtn.message = Component.literal("...")
                detailBindBtn.textColorOverride = 0xFFFFD75C.toInt()
            }
        }
        detailBindBtn.active = false
        detailBindBtn.tooltip = Component.literal("Click, then press a key to bind")
        themedButtons += detailBindBtn

        // Row 2: scrubber, with time labels outside its track
        progressBar = ProgressBar(
            x = contentLeft + ProgressBar.TIME_LABEL_WIDTH,
            y = row1Y + PLAYER_ROW_H + ROW_GAP,
            width = contentW - ProgressBar.TIME_LABEL_WIDTH * 2,
            height = PROGRESS_H,
            getSelectedSound = { selectedSound },
            isEnabled = showProgress
        )
        addRenderableWidget(progressBar)


        // Volume Widget card.
        volumeDragSlider = null
        volumePanelW = 150
        volumePanelH = 38
        volumePanelX = contentRight - volumePanelW
        volumePanelY = row1Y - volumePanelH - 2

        volumeBackdrop = PopoverBackground(volumePanelX, volumePanelY, volumePanelW, volumePanelH)
        volumeBackdrop.visible = volumePanelOpen
        addRenderableWidget(volumeBackdrop)

        val volumeGroupW = volumePanelW - 16
        val volumeLabelW = maxOf(font.width("Local"), font.width("Player"))

        detailLocalSlider = VolumeSlider(
            volumePanelX + 8, volumePanelY + 6, volumeGroupW, VOLUME_H,
            Component.literal("Local"), SoundboardAudioSystem.localVolume,
            labelWidth = volumeLabelW
        ) { updateSelectedVolume(local = it) }
        detailLocalSlider.visible = volumePanelOpen
        detailLocalSlider.active = volumePanelOpen
        addRenderableWidget(detailLocalSlider)

        detailPlayerSlider = VolumeSlider(
            volumePanelX + 8, volumePanelY + 20, volumeGroupW, VOLUME_H,
            Component.literal("Player"), SoundboardAudioSystem.playerVolume,
            labelWidth = volumeLabelW
        ) { updateSelectedVolume(player = it) }
        detailPlayerSlider.visible = volumePanelOpen
        detailPlayerSlider.active = volumePanelOpen
        addRenderableWidget(detailPlayerSlider)
    }

    // ── Volume popover ──────────────────────────────────────────────────────────

    private fun setVolumePanelOpen(open: Boolean) {
        volumePanelOpen = open
        volumeButton.toggled = open
        volumeBackdrop.visible = open
        detailLocalSlider.visible = open
        detailLocalSlider.active = open
        detailPlayerSlider.visible = open
        detailPlayerSlider.active = open
        if (!open) volumeDragSlider = null
    }

    private fun isOverVolumePanel(mx: Int, my: Int): Boolean =
        mx in volumePanelX until volumePanelX + volumePanelW &&
                my in volumePanelY until volumePanelY + volumePanelH

    private fun volumeSliderAt(mx: Int, my: Int): VolumeSlider? = when {
        detailLocalSlider.isOverTrack(mx, my) -> detailLocalSlider
        detailPlayerSlider.isOverTrack(mx, my) -> detailPlayerSlider
        else -> null
    }

    // ── Data ────────────────────────────────────────────────────────────────────

    fun scanSounds(refreshFromDisk: Boolean = true) {
        if (refreshFromDisk) SoundboardConfig.refresh()

        categoryList = SoundboardConfig.data.categories

        if (selectedCategory != null && selectedCategory !in SoundboardConfig.data.categories) {
            selectedCategory = null
        }
        // The radio widget plays the category that is selected here.
        RadioHud.category = selectedCategory

        val query = queryField.value.trim().lowercase()
        results = buildSoundList(query)
        resultsList.setResults(results)

        if (selectedSound != null && results.none { it == selectedSound }) {
            selectSound(null)
        }
    }

    private fun buildSoundList(query: String): List<SoundData> {
        val base = SoundboardConfig.data.sounds
            .filter { selectedCategory == null || it.category == selectedCategory }
            .filter { it.name.lowercase().contains(query) }

        val comparator = when (sortingMethod) {
            SortMethod.ALPHABETICAL   -> compareBy<SoundData> { it.name.lowercase() }
            SortMethod.MOST_PLAYED    -> compareByDescending<SoundData> { it.playCount }
            SortMethod.RECENTLY_ADDED -> compareByDescending<SoundData> { it.id }
        }

        // Favorites always at the top regardless of active sort
        return base.sortedWith(compareByDescending<SoundData> { it.favorite }.then(comparator))
    }

    fun selectSound(sound: SoundData?) {
        selectedSound = sound
        isBinding = false

        applySelectionState(sound)
        if (sound != null) resultsList.scrollToSound(sound)
    }

    // Enables/disables the per-sound buttons for the given selection (no scrolling).
    private fun applySelectionState(sound: SoundData?) {
        if (sound == null) {
            soundDeleteButton.active = false
            soundLoopButton.active = false
            soundLoopButton.toggled = false
            soundLoopButton.tooltip = Component.literal("Loop sound")

            detailBindBtn.active = false
            detailBindBtn.message = Component.literal("-")
            detailBindBtn.textColorOverride = null
        } else {
            detailBindBtn.active = true
            soundDeleteButton.active = true

            updateSoundLoopButtonText()
            updateBindButtonText(sound.keybind)
        }
    }

    private fun toggleSoundLoop() {
        val sound = selectedSound ?: return

        SoundboardAudioSystem.setSoundRepeat(sound.id, !SoundboardAudioSystem.getSoundRepeat(sound.id))
        updateSoundLoopButtonText()
    }

    private fun updateSoundLoopButtonText() {
        val sound = selectedSound ?: return

        val looping = SoundboardAudioSystem.getSoundRepeat(sound.id)
        soundLoopButton.toggled = looping
        soundLoopButton.active = true
        soundLoopButton.tooltip = Component.literal(if (looping) "Looping on\nclick to turn off" else "Loop sound")
    }

    // Applied live so the audio follows the drag. The config is written once when the drag ends,
    // not on every value change.
    private fun updateSelectedVolume(local: Float? = null, player: Float? = null) {
        local?.let { SoundboardAudioSystem.localVolume = it; SoundboardConfig.data.localVolume = it }
        player?.let { SoundboardAudioSystem.playerVolume = it; SoundboardConfig.data.playerVolume = it }
    }

    private fun updateBindButtonText(keyCode: Int) {
        var keyName = if (keyCode > 0)
            (GLFW.glfwGetKeyName(keyCode, 0) ?: "?").uppercase()
        else
            "-"
        // The chip is small, so long key names (e.g. "LEFT SHIFT") get shortened.
        if (font.width(keyName) > 36) keyName = font.plainSubstrByWidth(keyName, 30) + "…"
        detailBindBtn.message = Component.literal(keyName)
        detailBindBtn.textColorOverride = null
    }

    private fun nowPlayingName(): String? =
        selectedSound
            ?.takeIf { SoundboardAudioSystem.getProgress(it.id) != null }
            ?.name
            ?: SoundboardAudioSystem.getSinglePlayingId()?.let { SoundboardConfig[it] }?.name

    override fun charTyped(input: CharacterEvent): Boolean {
        // The key that was just bound must not also land in the search field.
        if (swallowNextChar) {
            swallowNextChar = false
            return true
        }

        if (configOverlay.charTyped(input)) return true
        if (categoryOverlay.charTyped(input)) return true
        if (downloadOverlay.charTyped(input)) return true
        if (deleteConfirmOverlay.charTyped(input)) return true
        if (themeSelectOverlay.charTyped(input)) return true

        if (isBinding && selectedSound != null) return true

        if (super.charTyped(input)) return true

        if (resultsList.renamingEntry() == null) {
            if (!queryField.isFocused) setFocused(queryField)
            return queryField.charTyped(input)
        }

        return false
    }

    // ── Rendering ───────────────────────────────────────────────────────────────

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        syncOverlayContext()

        val overlayOpen = anyOverlayVisible()
        val mx = if (overlayOpen) -1 else mouseX
        val my = if (overlayOpen) -1 else mouseY

        val theme = ThemeManager.current

        pauseButton.message = if (SoundboardAudioSystem.playbackActive()) Component.literal("⏸") else Component.literal("⏵")
        stopAllButton.active = !SoundboardAudioSystem.activeSoundsEmpty()

        // Window card (thin accent line along the top edge)
        drawPanel(graphics, panelX, panelY, panelX + panelWidth, panelY + panelHeight)

        // Test: the same faint accent wash, but across the entire window instead of only the player
        // strip. Painted right after the card and before any content, so everything sits on it.
        PanelRenderer.fillRounded(
            graphics,
            panelX + 1, panelY + 1, panelX + panelWidth - 1, panelY + panelHeight - 1,
            withAlpha(theme.accent, 0x14)
        )

        // Title bar
        val titleTextY = panelY + 2 + (TITLE_H - 2 - 8) / 2 + 1
        graphics.text(font, "♫", panelX + PAD, titleTextY, theme.accent, false)
        graphics.text(
            font, Component.literal("Soundboard+").withStyle(ChatFormatting.BOLD),
            panelX + PAD + 12, titleTextY, theme.textPrimary, false
        )

        // Hairline dividers: under the tab strip, and above the player
        graphics.fill(panelX + 1, tabY + TAB_H - 1, panelX + panelWidth - 1, tabY + TAB_H, theme.panelBorder)
        graphics.fill(panelX + PAD, listY + listH + 1, panelX + panelWidth - PAD, listY + listH + 2, theme.panelBorder)

        // The list gets its own surface - a clean white card in light mode, invisible in dark mode -
        // so its rows never read as one flat gray stretch of panel.
        if (theme.listBg != 0) {
            val cardX = panelX + PAD - 3
            val cardRight = panelX + panelWidth - PAD + 3
            PanelRenderer.fillRounded(graphics, cardX, listY - 3, cardRight, listY + listH + 1, theme.listBg)
            PanelRenderer.strokeRounded(graphics, cardX, listY - 3, cardRight, listY + listH + 1, withAlpha(theme.panelBorder, 0xB0))
        }

        // The player strip carries a slightly deeper wash than the window behind it. Instead of a
        // hard step at the divider, the extra tint ramps in over the first rows of the strip so the
        // two washes blend into each other.
        val playerBottom = panelY + panelHeight - 1
        val playerTop = (listY + listH + 3).coerceAtMost(playerBottom)
        val fadeHeight = 14
        val playerTint = 0x14
        for (i in 0 until fadeHeight) {
            val rowY = playerTop + i
            if (rowY >= playerBottom) break
            val alpha = playerTint * (i + 1) / fadeHeight
            graphics.fill(panelX + 1, rowY, panelX + panelWidth - 1, rowY + 1, withAlpha(theme.accent, alpha))
        }
        val solidTop = playerTop + fadeHeight
        if (solidTop < playerBottom) {
            // Only the bottom corners are rounded: the strip continues the window above it, so
            // rounding its top corners would cut a notch out of the join.
            PanelRenderer.fillRoundedCorners(
                graphics,
                panelX + 1, solidTop, panelX + panelWidth - 1, playerBottom,
                withAlpha(theme.accent, playerTint),
                topLeft = false, topRight = false
            )
        }

        // Search field background + placeholder (the EditBox itself draws only the typed text)
        val contentLeft = panelX + PAD
        FlatField.drawBackground(graphics, contentLeft, searchY, searchW, FIELD_H, queryField.isFocused)
        if (queryField.value.isEmpty()) {
            graphics.text(
                font, "Search sounds...",
                contentLeft + FlatField.PAD_X, searchY + (FIELD_H - 8) / 2,
                theme.textDisabled, false
            )
        }

        super.extractRenderState(graphics, mx, my, delta)

        themedButtons.forEach { it.render(graphics, mx, my, font, width, height, drawTooltip = false) }

        categoryTabWidget.render(graphics, mx, my, tabAreaLeft, tabAreaRight)
        progressBar.tick()

        renderNowPlaying(graphics)
        renderResizeHandle(graphics, mx, my)

        // Tooltips last, so nothing in the window can paint over them
        themedButtons.forEach { it.renderTooltip(graphics, font, width, height) }

        configOverlay.render(graphics, mouseX, mouseY, delta)
        categoryOverlay.render(graphics, mouseX, mouseY, delta)
        downloadOverlay.render(graphics, mouseX, mouseY, delta)
        deleteConfirmOverlay.render(graphics, mouseX, mouseY, delta)
        themeSelectOverlay.render(graphics, mouseX, mouseY, delta)

        // Drag ghost
        if (draggingSound != null) {
            renderDragGhost(graphics, dragX, dragY)
        }
    }

    private fun renderNowPlaying(graphics: GuiGraphicsExtractor) {
        val theme = ThemeManager.current
        val name = nowPlayingName()
        val x = panelX + PAD

        if (name == null) {
            graphics.text(font, "Nothing playing", x, nowPlayingY, theme.textDisabled, false)
        } else {
            var label = name
            if (font.width(label) > nowPlayingW) {
                label = font.plainSubstrByWidth(label, nowPlayingW - 8) + "…"
            }
            graphics.text(font, label, x, nowPlayingY, theme.textPrimary, false)
        }
    }

    private fun renderResizeHandle(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val theme = ThemeManager.current
        val hovering = resizing || isOverResizeHandle(mouseX, mouseY)
        val grip = if (hovering) theme.accent else theme.buttonBorder

        val cx = panelX + panelWidth - 3
        val cy = panelY + panelHeight - 3
        for (row in 0..2) {
            for (col in 0..row) {
                val dotX = cx - col * 4
                val dotY = cy - (row - col) * 4
                graphics.fill(dotX - 1, dotY - 1, dotX + 1, dotY + 1, grip)
            }
        }
    }

    //Renders a small floating label at the cursor showing the dragged filename.
    private fun renderDragGhost(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        val sound = draggingSound ?: return
        val theme = ThemeManager.current
        var label = sound.name + ".mp3"
        val maxLabelWidth = 140
        if (font.width(label) > maxLabelWidth)
            label = font.plainSubstrByWidth(label, maxLabelWidth - 10) + "…"

        val padH = 4
        val padV = 3
        val w = font.width(label) + padH * 2
        val h = font.lineHeight + padV * 2

        // Offset so the ghost sits just above-right of the cursor tip
        val gx = x + 10
        val gy = y - h - 2

        // Semi-transparent themed background
        graphics.fill(gx, gy, gx + w, gy + h, theme.panelBg)
        // Accent border to make it pop
        graphics.fill(gx,         gy,         gx + w,     gy + 1,     theme.accent)
        graphics.fill(gx,         gy + h - 1, gx + w,     gy + h,     theme.accent)
        graphics.fill(gx,         gy + 1,     gx + 1,     gy + h - 1, theme.accent)
        graphics.fill(gx + w - 1, gy + 1,     gx + w,     gy + h - 1, theme.accent)

        graphics.text(font, label, gx + padH, gy + padV, theme.textPrimary, false)

        // Arrow hint toward the tab bar if the cursor is below it
        if (dragY > tabY + TAB_H + 40) {
            val hint = "↑ drop on a category"
            val hw = font.width(hint)
            graphics.text(font, hint, gx + w / 2 - hw / 2, gy - font.lineHeight - 2, withAlpha(theme.textPrimary, 0xAA), false)
        }
    }

    // ── Moving & resizing ───────────────────────────────────────────────────────

    private fun isOverTitleBar(mx: Int, my: Int): Boolean =
        mx in panelX until (panelX + panelWidth) && my in panelY until (panelY + TITLE_H)

    private fun isOverSearchField(mx: Int, my: Int): Boolean =
        mx in (panelX + PAD) until (panelX + PAD + searchW) && my in searchY until (searchY + FIELD_H)

    private fun isOverResizeHandle(mx: Int, my: Int): Boolean =
        mx in (panelX + panelWidth - RESIZE_HANDLE)..(panelX + panelWidth) &&
                my in (panelY + panelHeight - RESIZE_HANDLE)..(panelY + panelHeight)

    private fun maxAllowedWidth(): Int = (width - panelX - 10).coerceIn(MIN_PANEL_WIDTH, MAX_PANEL_WIDTH)
    private fun maxAllowedListH(): Int = (height - panelY - chromeHeight - 10).coerceIn(MIN_LIST_H, MAX_LIST_H)

    private fun saveWindowGeometry() {
        SoundboardConfig.data.window = WindowGeometry(panelWidth, listH, panelX, panelY)
        SoundboardConfig.save()
    }

    // ── Input ───────────────────────────────────────────────────────────────────

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        syncOverlayContext()

        if (configOverlay.mouseClicked(click, doubled)) return true
        if (categoryOverlay.mouseClicked(click, doubled)) return true
        if (downloadOverlay.mouseClicked(click, doubled)) return true
        if (deleteConfirmOverlay.mouseClicked(click, doubled)) return true
        if (themeSelectOverlay.mouseClicked(click, doubled)) return true

        val cx = click.x.toInt()
        val cy = click.y.toInt()

        // Right-pressing a category tab starts reordering it (drag left/right to swap places).
        if (click.button() == InputConstants.MOUSE_BUTTON_RIGHT && categoryTabWidget.mouseRightPressed(cx, cy)) return true

        if (isOverResizeHandle(cx, cy)) {
            resizing = true
            resizeStartMouseX = cx
            resizeStartMouseY = cy
            resizeStartWidth = panelWidth
            resizeStartListH = listH
            return true
        }

        // Cancel any pending drag on right-click
        if (click.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            cancelDrag()
        }

        for (button in themedButtons) {
            if (button.mouseClicked(click, doubled)) return true
        }

        // Volume popover owns its own area
        if (volumePanelOpen) {
            if (isOverVolumePanel(cx, cy)) {
                val slider = volumeSliderAt(cx, cy)
                if (slider != null) {
                    volumeDragSlider = slider
                    slider.mouseClicked(click, doubled)
                }
                return true
            }
            // Click anywhere else: close it
            setVolumePanelOpen(false)
        }

        // Anywhere else on the title bar grabs the window
        if (click.button() == InputConstants.MOUSE_BUTTON_RIGHT && isOverTitleBar(cx, cy)) {
            movingWindow = true
            moveOffsetX = cx - panelX
            moveOffsetY = cy - panelY
            return true
        }

        // The visible search field is a bit taller than the text box inside it
        if (isOverSearchField(cx, cy)) {
            setFocused(queryField)
            queryField.mouseClicked(click, doubled)
            return true
        }

        when (val tabAction = categoryTabWidget.mouseClicked(cx, cy)) {
            CategoryTabWidget.Action.AddCategory -> {
                categoryOverlay.show()
                return true
            }
            is CategoryTabWidget.Action.SelectCategory -> {
                setFocused(false) // Removes visual focus from queryField
                if (selectedCategory != tabAction.category) {
                    selectedCategory = tabAction.category
                    // Filtering the cached list only: this runs inside the mouse handler, on the
                    // render thread. A full refresh() re-lists the sound folder and rewrites the
                    // config for every click, which stalls the frame - F5 is the explicit rescan.
                    scanSounds(refreshFromDisk = false)
                }
                return true
            }
            CategoryTabWidget.Action.Handled -> return true
            null -> {}
        }

        return super.mouseClicked(click, doubled)
    }

    fun onEntryMouseDown(sound: SoundData, mouseX: Int, mouseY: Int) {
        dragCandidate = sound
        dragStartX = mouseX
        dragStartY = mouseY
    }

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        if (configOverlay.mouseDragged(click, offsetX, offsetY)) return true
        if (categoryOverlay.mouseDragged(click, offsetX, offsetY)) return true
        if (downloadOverlay.mouseDragged(click, offsetX, offsetY)) return true
        if (deleteConfirmOverlay.mouseDragged(click, offsetX, offsetY)) return true
        if (themeSelectOverlay.mouseDragged(click, offsetX, offsetY)) return true

        // Dragging a category tab around swaps it with its neighbours as it passes them.
        if (categoryTabWidget.isReordering) {
            categoryTabWidget.mouseDragged(click.x.toInt(), click.y.toInt())
            return true
        }

        // A volume slider drag is handled here: the sliders are popover widgets, not drag targets
        volumeDragSlider?.let {
            it.mouseDragged(click, offsetX, offsetY)
            return true
        }

        if (movingWindow) {
            val newX = clampPanelX(click.x.toInt() - moveOffsetX)
            val newY = clampPanelY(click.y.toInt() - moveOffsetY)

            if (newX != panelX || newY != panelY) {
                panelX = newX
                panelY = newY
                clearWidgets()
                buildLayout(rescan = false)
            }
            return true
        }

        if (resizing) {
            val dx = click.x.toInt() - resizeStartMouseX
            val dy = click.y.toInt() - resizeStartMouseY
            val newWidth = (resizeStartWidth + dx).coerceIn(MIN_PANEL_WIDTH, maxAllowedWidth())
            val newListH = (resizeStartListH + dy).coerceIn(MIN_LIST_H, maxAllowedListH())

            if (newWidth != panelWidth || newListH != listH) {
                panelWidth = newWidth
                listH = newListH
                clearWidgets()
                buildLayout(rescan = false)
            }
            return true
        }

        // Activate a sound drag once the cursor has moved past the threshold

        if (dragCandidate != null && draggingSound == null) {
            val dx = click.x - dragStartX
            val dy = click.y - dragStartY
            if (dx * dx + dy * dy >= dragThreshold * dragThreshold) {
                draggingSound = dragCandidate
            }
        }

        if (draggingSound != null) {
            dragX = click.x.toInt()
            dragY = click.y.toInt()
            return true
        }

        return super.mouseDragged(click, offsetX, offsetY)
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        if (configOverlay.mouseReleased(click)) return true
        if (categoryOverlay.mouseReleased(click)) return true
        if (downloadOverlay.mouseReleased(click)) return true
        if (deleteConfirmOverlay.mouseReleased(click)) return true
        if (themeSelectOverlay.mouseReleased(click)) return true

        if (categoryTabWidget.isReordering) {
            if (categoryTabWidget.mouseReleased()) SoundboardConfig.save()
            return true
        }

        volumeDragSlider?.let {
            it.mouseReleased(click)
            volumeDragSlider = null
            SoundboardConfig.save()
            return true
        }

        if (movingWindow || resizing) {
            movingWindow = false
            resizing = false
            saveWindowGeometry()
            return true
        }

        val droppedSound = draggingSound

        if (droppedSound != null) {
            // Find the tab the cursor is over (ignore scroll arrows / the "+" adder)
            val targetTab = categoryTabWidget.categoryTabAt(click.x.toInt(), click.y.toInt())

            if (targetTab != null) {
                SoundboardConfig.changeSoundCategory(droppedSound, targetTab.category)
                scanSounds()
            }

            cancelDrag()
            return true
        }

        cancelDrag()
        return super.mouseReleased(click)
    }

    private fun cancelDrag() {
        draggingSound = null
        dragCandidate = null
    }

    private fun anyOverlayVisible(): Boolean =
        configOverlay.isVisible || categoryOverlay.isVisible || downloadOverlay.isVisible ||
                deleteConfirmOverlay.isVisible || themeSelectOverlay.isVisible

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        // The category strip takes the wheel when the cursor is over it; overlays keep it for
        // themselves, and anything else falls through to the widget under the cursor.
        if (!anyOverlayVisible() && categoryTabWidget.mouseScrolled(mouseX.toInt(), mouseY.toInt(), scrollY)) {
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        // Stale swallow marker from a bind that produced no character event (F5, arrows, ...).
        swallowNextChar = false

        if (configOverlay.keyPressed(input)) return true
        if (categoryOverlay.keyPressed(input)) return true
        if (downloadOverlay.keyPressed(input)) return true
        if (deleteConfirmOverlay.keyPressed(input)) return true
        if (themeSelectOverlay.keyPressed(input)) return true

        if (volumePanelOpen && input.isEscape) {
            setVolumePanelOpen(false)
            return true
        }

        // ESC cancels an active drag instead of closing the screen
        if (input.key == InputConstants.KEY_ESCAPE && draggingSound != null) {
            cancelDrag()
            return true
        }

        // Hotkey Binding comes before every other shortcut: while the chip is listening, the next
        // key belongs to the bind, so it can't trigger F5, list navigation or the search field.
        if (isBinding && selectedSound != null) {
            selectedSound!!.keybind = if (input.isEscape) -1 else input.key
            SoundboardConfig.save()
            swallowNextChar = true
            updateBindButtonText(selectedSound!!.keybind)
            isBinding = false
            return true
        }

        if (input.key == InputConstants.KEY_F5) {
            scanSounds()
            return true
        }

        // If an entry is currently being renamed, it owns the keystroke.
        val renamingEntry = resultsList.renamingEntry()
        if (renamingEntry != null) {
            return renamingEntry.keyPressed(input)
        }

        if (input.key == InputConstants.KEY_BACKSPACE && selectedSound == null && selectedCategory != null && !queryField.isFocused) {
            deleteConfirmOverlay.setCategory(selectedCategory!!)
            deleteConfirmOverlay.show()
            return true
        }

        if (input.key == InputConstants.KEY_SPACE && selectedSound != null && !queryField.isFocused) {
            SoundboardAudioSystem.cyclePlaySound(selectedSound!!)
            return true
        }

        // Select Sound with arrow keys
        if (input.key == InputConstants.KEY_DOWN || input.key == InputConstants.KEY_UP) {
            if (results.isEmpty()) return true
            val direction = if (input.key == InputConstants.KEY_DOWN) 1 else -1
            val currentIndex = selectedSound?.let { results.indexOf(it) } ?: -direction
            val nextIndex = (currentIndex + direction).coerceIn(0, results.size - 1)
            selectSound(results[nextIndex])
            return true
        }

        if (input.isEscape) { onClose(); return true }

        // Otherwise the search field should have focus and take the key.
        if (!queryField.isFocused) {
            setFocused(queryField)
        }
        return queryField.keyPressed(input)
    }

    override fun setFocused(listener: GuiEventListener?) {
        super.setFocused(listener)

        // Whenever focus moves away from the search field,
        // keep queryField target for keyboard input
        if (listener !== queryField
            && resultsList.renamingEntry() == null
            && !isBinding
            && !configOverlay.isVisible
            && !categoryOverlay.isVisible
            && !downloadOverlay.isVisible
            && !deleteConfirmOverlay.isVisible
            && !themeSelectOverlay.isVisible
        ) {
            Minecraft.getInstance().onTextInputFocusChange(queryField, true)
        }
    }

    override fun onClose() {
        if (SoundboardConfig.data.saveLastCategory) {
            SoundboardSession.setSelectedCategory(selectedCategory)
            SoundboardSession.setTabScroll(categoryTabWidget.scrollOffset)
        }
        SoundboardSession.setSortingMethod(sortingMethod)
        saveWindowGeometry()
        SoundboardConfig.save()
        mc.gui.setScreen(parent)
    }
}

// The card behind the volume popup
private class PopoverBackground(
    x: Int, y: Int, width: Int, height: Int
) : AbstractWidget(x, y, width, height, Component.empty()) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (!this.visible) return
        drawPanel(graphics, this.x, this.y, this.x + this.width, this.y + this.height)
    }

    // Purely decorative - nothing for screen readers here.
    override fun updateWidgetNarration(output: NarrationElementOutput) {}
}
