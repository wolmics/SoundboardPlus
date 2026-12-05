package org.wolmics.soundboardplus.gui

import net.minecraft.util.Formatting
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.ButtonWidget
import net.minecraft.client.gui.widget.TextWidget
import net.minecraft.client.gui.tooltip.Tooltip
import net.minecraft.client.gui.screen.Screen
import net.minecraft.text.Text
import net.minecraft.util.Util
import org.lwjgl.util.tinyfd.TinyFileDialogs
import org.wolmics.soundboardplus.YtDlpManager
import java.util.concurrent.CompletableFuture
import org.wolmics.soundboardplus.AudioDecoder
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.util.ToastRenderer

class DebugScreen(private val parent: Screen?) : Screen(Text.literal("Debug Screen")) {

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
        val action: (ButtonWidget) -> Unit
    )

    private val panels = mutableListOf<Panel>()

    private val versions = mutableMapOf<Tool, Text>()

    override fun init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("Back")) { close() }
            .position(width / 2 - 100, height - 30)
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

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        for (panel in panels) drawPanelBackground(context, panel)
        super.render(context, mouseX, mouseY, delta)
    }

    private fun drawPanelBackground(context: DrawContext, panel: Panel) {
        context.fill(panel.x, panel.y, panel.x + panelWidth, panel.y + panel.height, colorBackground)
        context.drawStrokedRectangle(panel.x, panel.y, panelWidth, panel.height, colorOutline)

        // Divider under the header
        context.fill(
            panel.x + 4, panel.y + panel.header - 4,
            panel.x + panelWidth - 4, panel.y + panel.header - 3,
            colorDivider
        )

        panel.tool?.let { drawVersionLine(context, panel, it) }

        // Divider that separates the destructive action from the rest
        panel.dangerDividerY?.let { y ->
            context.fill(panel.x + 4, y, panel.x + panelWidth - 4, y + 1, colorDivider)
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
        val titleWidget = TextWidget(Text.literal(title).formatted(Formatting.BOLD), textRenderer)
        titleWidget.setPosition(x + panelWidth / 2 - titleWidget.width / 2, y + 6)
        addDrawableChild(titleWidget)

        val subtitleWidget = TextWidget(
            Text.literal(subtitle).formatted(Formatting.GRAY, Formatting.ITALIC),
            textRenderer
        )
        subtitleWidget.setPosition(x + panelWidth / 2 - subtitleWidget.width / 2, y + 18)
        addDrawableChild(subtitleWidget)

        var dangerDividerY: Int? = null
        var buttonY = y + header
        var lastButton: ButtonWidget? = null

        for (spec in buttons) {
            if (spec.danger && dangerDividerY == null) {
                buttonY += dangerGap
                dangerDividerY = buttonY - dangerGap / 2 - 1
            }

            val label = if (spec.danger) {
                Text.literal(spec.label).formatted(Formatting.RED)
            } else {
                Text.literal(spec.label)
            }

            val button = ButtonWidget.builder(label) { btn -> spec.action(btn) }
                .position(x + (panelWidth - buttonWidth) / 2, buttonY)
                .size(buttonWidth, buttonHeight)
                .tooltip(spec.tooltip)
                .build()

            addDrawableChild(button)
            lastButton = button

            buttonY += buttonHeight + buttonGap
        }

        val panelHeight = (lastButton?.let { it.y + it.height } ?: (y + header)) - y + 5
        panels += Panel(x, y, panelHeight, header, tool, dangerDividerY)
    }

    override fun close() {
        client.setScreen(parent)
    }

    // --- installed versions ---
    private fun refreshVersions() {
        versions.clear()

        CompletableFuture.supplyAsync {
            Triple(ytDlpManager.ytDlpVersion(), ytDlpManager.ffmpegVersion(), ytDlpManager.denoVersion())
        }.thenAccept { (ytDlp, ffmpeg, deno) ->
            client.execute {
                setVersion(Tool.YT_DLP, ytDlp)
                setVersion(Tool.FFMPEG, ffmpeg)
                setVersion(Tool.DENO, deno)
            }
        }.exceptionally {
            client.execute {
                setVersion(Tool.YT_DLP, "Unable to resolve")
                setVersion(Tool.FFMPEG, "Unable to resolve")
                setVersion(Tool.DENO, "Unable to resolve")
            }
            null
        }
    }

    private fun setVersion(tool: Tool, version: String?) {
        versions[tool] = if (version == null) {
            Text.literal("Not installed").formatted(Formatting.DARK_GRAY, Formatting.ITALIC)
        } else {
            Text.literal(fitWidth("Version $version")).formatted(Formatting.GRAY)
        }
    }

    private fun drawVersionLine(context: DrawContext, panel: Panel, tool: Tool) {
        val label = versions[tool]
            ?: Text.literal("Checking...").formatted(Formatting.DARK_GRAY, Formatting.ITALIC)

        context.drawText(
            textRenderer, label,
            panel.x + panelWidth / 2 - textRenderer.getWidth(label) / 2,
            panel.y + 30,
            0xFFFFFFFF.toInt(), false
        )
    }

    // FFmpeg build tags are wide, so trim to the panel width.
    private fun fitWidth(text: String, maxWidth: Int = panelWidth - 8): String {
        if (textRenderer.getWidth(text) <= maxWidth) return text
        var cut = text
        while (cut.isNotEmpty() && textRenderer.getWidth("$cut\u2026") > maxWidth) cut = cut.dropLast(1)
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
            client.execute { refreshVersions() }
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
            client.execute { refreshVersions() }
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
            client.execute { refreshVersions() }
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
            client.execute { refreshVersions() }
        }
    }

    private fun onDenoSetCustomPath() {
        browseAndSetPath("Select deno executable") { path ->
            val valid = ytDlpManager.setDenoPath(path)
            val message = if (valid) {
                Text.literal("Deno path set successfully!").formatted(Formatting.GREEN)
            } else {
                Text.literal("Invalid Deno path.").formatted(Formatting.RED)
            }
            ToastRenderer.showText(message, 3000)
            client.execute { refreshVersions() }
            return@browseAndSetPath true
        }
    }

    private fun onFfmpegSetCustomPath() {
        browseAndSetPath("Select ffmpeg executable") { path ->
            val valid = ytDlpManager.setFfmpegPath(path)
            val message = if (valid) {
                Text.literal("FFmpeg path set successfully!").formatted(Formatting.GREEN)
            } else {
                Text.literal("Invalid FFmpeg path.").formatted(Formatting.RED)
            }

            ToastRenderer.showText(message, 3000)
            client.execute { refreshVersions() }
            return@browseAndSetPath true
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
            client.execute { refreshVersions() }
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
            client.execute { refreshVersions() }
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
            client.execute { refreshVersions() }
        }
    }

    private fun onYtDlpOpenLogs() {
        CompletableFuture.runAsync {
            Util.getOperatingSystem().open(ytDlpManager.logFile.toPath())
            ToastRenderer.showText("Opened yt-dlp log file.", 3000)
        }
    }

    private fun onYtDlpSetCustomPath() {
        browseAndSetPath("Select yt-dlp executable") { path ->
            val valid = ytDlpManager.setYtDlpPath(path)
            val message = if (valid) {
                Text.literal("yt-dlp path set successfully!").formatted(Formatting.GREEN)
            } else {
                Text.literal("Invalid yt-dlp path.").formatted(Formatting.RED)
            }
            ToastRenderer.showText(message, 3000)
            client.execute { refreshVersions() }
            return@browseAndSetPath true
        }
    }

    private fun browseAndSetPath(dialogTitle: String, setPath: (String) -> Boolean) {
        CompletableFuture.supplyAsync {
            // tinyfd starts the file selecting process
            TinyFileDialogs.tinyfd_openFileDialog(dialogTitle, null, null, null, false)
        }.thenAccept { selected ->
            if (selected == null) return@thenAccept // user cancelled the dialog

            val valid = setPath(selected)
            val message = if (valid) {
                Text.literal("Path set successfully!").formatted(Formatting.GREEN)
            } else {
                Text.literal("That path is invalid.").formatted(Formatting.RED)
            }
            ToastRenderer.showText(message, 3000)
        }
    }

    // --- Audio Decoder actions ---
        private val decoderTooltip: Tooltip = Tooltip.of(
        Text.literal("Automatic")
            .formatted(Formatting.GREEN)
            .append(Text.literal(": Automatically chooses between Simple Voice Chat Decoder and JLayer.")
                .formatted(Formatting.GRAY))
            .append(Text.literal("\n\n"))
            .append(Text.literal("Simple Voice Chat Decoder")
                .formatted(Formatting.GREEN))
            .append(Text.literal(": Decodes the whole file at once. Can lead to longer loading times on large files and higher RAM usage.")
                .formatted(Formatting.GRAY))
            .append(Text.literal("\n\n"))
            .append(Text.literal("JLayer")
                .formatted(Formatting.GREEN))
            .append(Text.literal(": Streams the audio from file. Best for large files or if you have issues with Simple Voice Chat Decoder.")
                .formatted(Formatting.GRAY))
    )

    private fun cycleAudioDecoder(button: ButtonWidget) {
        val values = AudioDecoder.entries.toTypedArray()
        currentAudioDecoder = values[(currentAudioDecoder.ordinal + 1) % values.size]
        button.message = Text.literal(currentAudioDecoder.displayName)

        SoundboardAudioSystem.setAudioDecoder(currentAudioDecoder)
        SoundboardConfig.data.selectedAudioDecoder = currentAudioDecoder
        SoundboardConfig.save()
    }
}