package org.wolmics.soundboardplus.gui

import com.mojang.blaze3d.Blaze3D
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import org.wolmics.soundboardplus.YtDlpManager
import java.util.concurrent.CompletableFuture
import org.lwjgl.sdl.SDLDialog
import org.lwjgl.sdl.SDLError
import org.lwjgl.sdl.SDL_DialogFileCallbackI
import org.lwjgl.system.MemoryUtil
import org.wolmics.soundboardplus.AudioDecoder
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.util.ToastRenderer

class DebugScreen(private val parent: Screen?) : Screen(Component.literal("Debug Screen")) {

    private val panelWidth = 130
    private val panelGap = 15
    private val buttonWidth = 110
    private val buttonHeight = 20
    private val buttonGap = 4
    private val headerHeight = 40            // title + subtitle + divider
    private val headerHeightWithVersion = 48 // plus a line for the installed version
    private val dangerGap = 6                // extra breathing room before a destructive action

    private val colorBackground = 0x80404040.toInt()
    private val colorOutline = 0xFFAAAAAA.toInt()
    private val colorDivider = 0xFFAAAAAA.toInt()

    private val ytDlpManager = YtDlpManager()

    private var currentAudioDecoder: AudioDecoder = SoundboardAudioSystem.getAudioDecoder()

    companion object {
        // Static so the native callback can't be GC'd while a dialog is open
        @Volatile
        private var pendingDialogCallback: SDL_DialogFileCallbackI? = null
    }

    private enum class Tool { YT_DLP, FFMPEG, DENO }

    private data class Panel(
        val x: Int,
        val y: Int,
        val height: Int,
        val header: Int,
        val tool: Tool?,
        val dangerDividerY: Int?
    )

    private data class ButtonSpec(
        val label: String,
        val danger: Boolean = false,
        val tooltip: Tooltip? = null,
        val action: (Button) -> Unit
    )

    private val panels = mutableListOf<Panel>()

    private val versions = mutableMapOf<Tool, Component>()

    override fun init() {
        addRenderableWidget(Button.builder(Component.literal("Back")) { onClose() }
            .pos(width / 2 - 100, height - 30)
            .size(200, 20)
            .build()
        )

        panels.clear()
        versions.clear()
        val totalWidth = 4 * panelWidth + 3 * panelGap
        val startX = width / 2 - totalWidth / 2
        val columnX = IntArray(4) { startX + it * (panelWidth + panelGap) }
        val panelY = 50

        buildPanel(
            title = "yt-dlp",
            subtitle = "Video downloader",
            x = columnX[0], y = panelY,
            tool = Tool.YT_DLP,
            buttons = listOf(
                ButtonSpec("Update") { onYtDlpUpdate() },
                ButtonSpec("Update to Nightly") { onYtDlpUpdateNightly() },
                ButtonSpec("Open logs") { onYtDlpOpenLogs() },
                ButtonSpec("Set custom path") { onYtDlpSetCustomPath() },
                ButtonSpec("Uninstall", danger = true) { onYtDlpUninstall() }
            )
        )

        buildPanel(
            title = "ffmpeg",
            subtitle = "Audio converter",
            x = columnX[1], y = panelY,
            tool = Tool.FFMPEG,
            buttons = listOf(
                ButtonSpec("Update") { onFfmpegUpdate() },
                ButtonSpec("Set custom path") { onFfmpegSetCustomPath() },
                ButtonSpec("Uninstall", danger = true) { onFfmpegUninstall() }
            )
        )

        buildPanel(
            title = "Deno",
            subtitle = "yt-dlp JS runtime",
            x = columnX[2], y = panelY,
            tool = Tool.DENO,
            buttons = listOf(
                ButtonSpec("Update") { onDenoUpdate() },
                ButtonSpec("Set custom path") { onDenoSetCustomPath() },
                ButtonSpec("Uninstall", danger = true) { onDenoUninstall() }
            )
        )

        buildPanel(
            title = "Audio Decoder",
            subtitle = "Decoding backend",
            x = columnX[3], y = panelY,
            buttons = listOf(
                ButtonSpec(
                    label = currentAudioDecoder.displayName,
                    tooltip = decoderTooltip
                ) { btn -> cycleAudioDecoder(btn) }
            )
        )

        refreshVersions()
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        for (panel in panels) drawPanelBackground(graphics, panel)
        super.extractRenderState(graphics, mouseX, mouseY, delta)
    }

    private fun drawPanelBackground(graphics: GuiGraphicsExtractor, panel: Panel) {
        graphics.fill(panel.x, panel.y, panel.x + panelWidth, panel.y + panel.height, colorBackground)
        graphics.outline(panel.x, panel.y, panelWidth, panel.height, colorOutline)

        // Divider under the header
        graphics.fill(
            panel.x + 4, panel.y + panel.header - 4,
            panel.x + panelWidth - 4, panel.y + panel.header - 3,
            colorDivider
        )

        panel.tool?.let { drawVersionLine(graphics, panel, it) }

        // Divider that separates the destructive action from the rest
        panel.dangerDividerY?.let { y ->
            graphics.fill(panel.x + 4, y, panel.x + panelWidth - 4, y + 1, colorDivider)
        }
    }

    private fun buildPanel(
        title: String,
        subtitle: String,
        x: Int,
        y: Int,
        tool: Tool? = null,
        buttons: List<ButtonSpec>
    ) {
        val header = if (tool == null) headerHeight else headerHeightWithVersion
        val titleWidget = StringWidget(Component.literal(title).withStyle(ChatFormatting.BOLD), font)
        titleWidget.setPosition(x + panelWidth / 2 - titleWidget.width / 2, y + 6)
        addRenderableWidget(titleWidget)

        val subtitleWidget = StringWidget(
            Component.literal(subtitle).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC),
            font
        )
        subtitleWidget.setPosition(x + panelWidth / 2 - subtitleWidget.width / 2, y + 18)
        addRenderableWidget(subtitleWidget)

        var dangerDividerY: Int? = null
        var buttonY = y + header
        var lastButton: Button? = null

        for (spec in buttons) {
            if (spec.danger && dangerDividerY == null) {
                buttonY += dangerGap
                dangerDividerY = buttonY - dangerGap / 2 - 1
            }

            val label = if (spec.danger) {
                Component.literal(spec.label).withStyle(ChatFormatting.RED)
            } else {
                Component.literal(spec.label)
            }

            val button = Button.builder(label) { btn -> spec.action(btn) }
                .pos(x + (panelWidth - buttonWidth) / 2, buttonY)
                .size(buttonWidth, buttonHeight)
                .tooltip(spec.tooltip)
                .build()

            addRenderableWidget(button)
            lastButton = button

            buttonY += buttonHeight + buttonGap
        }

        val panelHeight = (lastButton?.let { it.y + it.height } ?: (y + header)) - y + 5
        panels += Panel(x, y, panelHeight, header, tool, dangerDividerY)
    }

    override fun onClose() {
        minecraft.gui.setScreen(parent)
    }

    // --- installed versions ---
    private fun refreshVersions() {
        versions.clear()

        CompletableFuture.supplyAsync {
            Triple(ytDlpManager.ytDlpVersion(), ytDlpManager.ffmpegVersion(), ytDlpManager.denoVersion())
        }.thenAccept { (ytDlp, ffmpeg, deno) ->
            minecraft.execute {
                setVersion(Tool.YT_DLP, ytDlp)
                setVersion(Tool.FFMPEG, ffmpeg)
                setVersion(Tool.DENO, deno)
            }
        }.exceptionally {
            minecraft.execute {
                setVersion(Tool.YT_DLP, "Unable to resolve")
                setVersion(Tool.FFMPEG, "Unable to resolve")
                setVersion(Tool.DENO, "Unable to resolve")
            }
            null
        }
    }

    private fun setVersion(tool: Tool, version: String?) {
        versions[tool] = if (version == null) {
            Component.literal("Not installed").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)
        } else {
            Component.literal(fitWidth("Version $version")).withStyle(ChatFormatting.GRAY)
        }
    }

    private fun drawVersionLine(graphics: GuiGraphicsExtractor, panel: Panel, tool: Tool) {
        val label = versions[tool]
            ?: Component.literal("Checking...").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)

        graphics.text(
            font, label,
            panel.x + panelWidth / 2 - font.width(label) / 2,
            panel.y + 30,
            0xFFFFFFFF.toInt(), false
        )
    }

    // FFmpeg build tags are wide, so trim to the panel width.
    private fun fitWidth(text: String, maxWidth: Int = panelWidth - 8): String {
        if (font.width(text) <= maxWidth) return text
        var cut = text
        while (cut.isNotEmpty() && font.width("$cut\u2026") > maxWidth) cut = cut.dropLast(1)
        return "$cut\u2026"
    }

    // --- ffmpeg actions ---
    private fun onFfmpegUpdate() {
        ToastRenderer.showText("Updating FFmpeg...", 3000)
        CompletableFuture.runAsync {
            val success = ytDlpManager.updateFfmpeg()
            if (success) {
                ToastRenderer.showText("FFmpeg updated successfully!", 3000)
            } else {
                ToastRenderer.showText("Failed to update FFmpeg...", 3000)
            }
            minecraft.execute { refreshVersions() }
        }

    }

    private fun onFfmpegUninstall() {
        ToastRenderer.showText("Uninstalling FFmpeg...", 3000)
        CompletableFuture.runAsync {
            val success = ytDlpManager.uninstallFfmpeg()
            if (success) {
                ToastRenderer.showText("FFmpeg uninstalled successfully!", 3000)
            } else {
                ToastRenderer.showText("Failed to uninstall FFmpeg...", 3000)
            }
            minecraft.execute { refreshVersions() }
        }
    }

    // --- Deno actions ---
    private fun onDenoUpdate() {
        ToastRenderer.showText("Updating Deno...", 3000)
        CompletableFuture.runAsync {
            val success = ytDlpManager.updateDeno()
            if (success) {
                ToastRenderer.showText("Deno updated successfully!", 3000)
            } else {
                ToastRenderer.showText("Failed to update Deno...", 3000)
            }
            minecraft.execute { refreshVersions() }
        }
    }

    private fun onDenoUninstall() {
        ToastRenderer.showText("Uninstalling Deno...", 3000)
        CompletableFuture.runAsync {
            val success = ytDlpManager.uninstallDeno()
            if (success) {
                ToastRenderer.showText("Deno uninstalled successfully!", 3000)
            } else {
                ToastRenderer.showText("Failed to uninstall Deno...", 3000)
            }
            minecraft.execute { refreshVersions() }
        }
    }

    private fun onDenoSetCustomPath() {
        browseAndSetPath { path ->
            val valid = ytDlpManager.setDenoPath(path)
            val message = if (valid) {
                Component.literal("Deno path set successfully!").withColor(TextColor.GREEN)
            } else {
                Component.literal("Invalid Deno path.").withColor(TextColor.RED)
            }
            ToastRenderer.showText(message, 3000)
            minecraft.execute { refreshVersions() }
        }
    }

    private fun onFfmpegSetCustomPath() {
        browseAndSetPath { path ->
            val valid = ytDlpManager.setFfmpegPath(path)
            val message = if (valid) {
                Component.literal("FFmpeg path set successfully!").withColor(TextColor.GREEN)
            } else {
                Component.literal("Invalid FFmpeg path.").withColor(TextColor.RED)
            }

            ToastRenderer.showText(message, 3000)
            minecraft.execute { refreshVersions() }
        }
    }

    // --- yt-dlp actions ---
    private fun onYtDlpUpdate() {
        ToastRenderer.showText("Updating yt-dlp...", 3000)
        CompletableFuture.runAsync {
            val success = ytDlpManager.updateYtDlp()
            if (success) {
                ToastRenderer.showText("yt-dlp updated successfully!", 3000)
            } else {
                ToastRenderer.showText("Failed to update yt-dlp...", 3000)
            }
            minecraft.execute { refreshVersions() }
        }
    }

    private fun onYtDlpUpdateNightly() {
        ToastRenderer.showText("Updating yt-dlp to nightly...", 3000)
        CompletableFuture.runAsync {
            val success = ytDlpManager.updateYtDlpNightly()
            if (success) {
                ToastRenderer.showText("yt-dlp nightly updated successfully!", 3000)
            } else {
                ToastRenderer.showText("Failed to update yt-dlp nightly...", 3000)
            }
            minecraft.execute { refreshVersions() }
        }
    }

    private fun onYtDlpUninstall() {
        ToastRenderer.showText("Uninstalling yt-dlp...", 3000)
        CompletableFuture.runAsync {
            val success = ytDlpManager.uninstallYtDlp()
            if (success) {
                ToastRenderer.showText("yt-dlp uninstalled successfully!", 3000)
            } else {
                ToastRenderer.showText("Failed to uninstall yt-dlp...", 3000)
            }
            minecraft.execute { refreshVersions() }
        }
    }

    private fun onYtDlpOpenLogs() {
        CompletableFuture.runAsync {
            Blaze3D.openPath(ytDlpManager.logFile.toPath())
            ToastRenderer.showText("Opened yt-dlp log file.", 3000)
        }
    }

    private fun onYtDlpSetCustomPath() {
        browseAndSetPath { path ->
            val valid = ytDlpManager.setYtDlpPath(path)
            val message = if (valid) {
                Component.literal("yt-dlp path set successfully!").withColor(TextColor.GREEN)
            } else {
                Component.literal("Invalid yt-dlp path.").withColor(TextColor.RED)
            }
            ToastRenderer.showText(message, 3000)
            minecraft.execute { refreshVersions() }
        }
    }

    private fun browseAndSetPath(onSelected: (String) -> Unit) {
        if (pendingDialogCallback != null) return // a dialog is already open

        val callback = SDL_DialogFileCallbackI { _, fileList, _ ->
            try {
                if (fileList == MemoryUtil.NULL) {
                    ToastRenderer.showText(
                        Component.literal("Dialog error: ${SDLError.SDL_GetError()}").withColor(TextColor.RED),
                        3000
                    )
                    return@SDL_DialogFileCallbackI
                }

                val firstPathPtr = MemoryUtil.memGetAddress(fileList)
                if (firstPathPtr == MemoryUtil.NULL) return@SDL_DialogFileCallbackI // cancelled

                // Copy now: fileList is only valid during this callback
                val selected = MemoryUtil.memUTF8(firstPathPtr)
                CompletableFuture.runAsync { onSelected(selected) }
            } catch (t: Throwable) {
                ToastRenderer.showText(
                    Component.literal("Dialog failed: ${t.message}").withColor(TextColor.RED),
                    3000
                )
            } finally {
                minecraft.execute { pendingDialogCallback = null }
            }
        }

        pendingDialogCallback = callback
        try {
            SDLDialog.SDL_ShowOpenFileDialog(callback, MemoryUtil.NULL, MemoryUtil.NULL, null, null as CharSequence?, false)
        } catch (t: Throwable) {
            pendingDialogCallback = null
            ToastRenderer.showText(
                Component.literal("Couldn't open file dialog").withColor(TextColor.RED),
                3000
            )
        }
    }

    // --- Audio Decoder actions ---
        private val decoderTooltip: Tooltip = Tooltip.create(
        Component.literal("Automatic")
            .withStyle(ChatFormatting.GREEN)
            .append(Component.literal(": Automatically chooses between Simple Voice Chat Decoder and JLayer.")
                .withStyle(ChatFormatting.GRAY))
            .append(Component.literal("\n\n"))
            .append(Component.literal("Simple Voice Chat Decoder")
                .withStyle(ChatFormatting.GREEN))
            .append(Component.literal(": Decodes the whole file at once. Can lead to longer loading times on large files and higher RAM usage.")
                .withStyle(ChatFormatting.GRAY))
            .append(Component.literal("\n\n"))
            .append(Component.literal("JLayer")
                .withStyle(ChatFormatting.GREEN))
            .append(Component.literal(": Streams the audio from file. Best for large files or if you have issues with Simple Voice Chat Decoder.")
                .withStyle(ChatFormatting.GRAY))
    )

    private fun cycleAudioDecoder(button: Button) {
        val values = AudioDecoder.entries.toTypedArray()
        currentAudioDecoder = values[(currentAudioDecoder.ordinal + 1) % values.size]
        button.message = Component.literal(currentAudioDecoder.displayName)

        SoundboardAudioSystem.setAudioDecoder(currentAudioDecoder)
        SoundboardConfig.data.selectedAudioDecoder = currentAudioDecoder
        SoundboardConfig.save()
    }
}