package org.wolmics.soundboardplus.gui.components

import org.lwjgl.glfw.GLFW
import net.minecraft.util.Formatting
import net.minecraft.client.MinecraftClient
import net.minecraft.client.font.TextRenderer
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.Element
import net.minecraft.client.gui.Selectable
import net.minecraft.client.gui.widget.ScrollableWidget
import net.minecraft.client.gui.widget.ElementListWidget
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder
import net.minecraft.client.input.CharInput
import net.minecraft.client.input.KeyInput
import net.minecraft.client.gui.Click
import net.minecraft.text.Text
import net.minecraft.util.Util
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.gui.theme.ColorUtil.withAlpha
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import org.wolmics.soundboardplus.util.ToastRenderer

class ResultListWidget(
    client: MinecraftClient,
    width: Int,
    height: Int,
    y: Int,
    itemHeight: Int,
    private val font: TextRenderer,
    private val getSelectedSound: () -> SoundData?,
    private val getDraggingSound: () -> SoundData?,
    private val onSelectSound: (SoundData) -> Unit,
    private val onEntryMouseDown: (SoundData, Int, Int) -> Unit,
    // Called when an entry changed the list. rescanDisk = true also re-reads the sound folder.
    private val onSoundListChanged: (rescanDisk: Boolean) -> Unit,
) : ElementListWidget<ResultListWidget.Entry>(client, width, height, y, itemHeight) {

    fun setResults(sounds: List<SoundData>) {
        clearEntries()
        sounds.forEach { addEntry(Entry(it)) }

        setScrollY(scrollY) // Checks if the scroll is valid
    }

    fun renamingEntry(): Entry? = children().firstOrNull { it.needsKeyInput() }

    fun scrollToSound(sound: SoundData) {
        children().find { it.id == sound.id}?.let { entry ->
            super.scrollTo(entry)
        }
    }

    override fun getRowWidth() = width - 14

    override fun getScrollbarX() = x + width - ScrollableWidget.SCROLLBAR_WIDTH

    override fun appendClickableNarrations(output: NarrationMessageBuilder) {}

    override fun drawSelectionHighlight(context: DrawContext, entry: Entry, outlineColor: Int) {
        // Prevents the default-rendered selection outlines
    }

    inner class Entry(private val sound: SoundData) : ElementListWidget.Entry<Entry>() {
        val id = sound.id

        private val favBtn: ThemedButton
        private val playBtn: ThemedButton

        private var renaming: Boolean = false
        private var renamedName: String = sound.name

        private var cursorIndex: Int = 0

        init {
            // Sized in render() each frame, relative to the row height, so compact
            // (or roomier) list layouts stay proportional without any hardcoded pixel sizes here.
            favBtn =
                ThemedButton(0, 0, 14, 14, Text.literal(if (sound.favorite) "★" else "☆"), ButtonVariant.GHOST) {
                    sound.favorite = !sound.favorite
                    SoundboardConfig.save()
                    // Favorites sort to the top, so the screen has to rebuild the list; no disk rescan needed.
                    onSoundListChanged(false)
                }

            playBtn = ThemedButton(0, 0, 20, 14, Text.literal("\u23F5"), ButtonVariant.GHOST) {
                SoundboardAudioSystem.cyclePlaySound(sound)
                onSelectSound(sound)
            }
        }

        fun rename() {
            if (sound.name == renamedName) {
                renaming = false
                return
            }

            SoundboardAudioSystem.stop(sound)
            val success = SoundboardConfig.renameSound(sound.id, renamedName)

            if (success) {
                renaming = false
                renamedName = sound.name

                // Release focus
                setFocused(false)

                onSoundListChanged(true)

                ToastRenderer.showText(Text.literal("Successfully renamed File!").formatted(Formatting.GREEN), 2000)
            } else {
                ToastRenderer.showText(Text.literal("Illegal Characters").formatted(Formatting.RED), 2000)
            }
        }

        override fun render(context: DrawContext, mouseX: Int, mouseY: Int, hovered: Boolean, a: Float) {
            val theme = ThemeManager.current
            val isPlaying = SoundboardAudioSystem.isPlaying(sound)

            // Play/pause/stop icon
            playBtn.message = when {
                SoundboardAudioSystem.playbackPaused && isPlaying -> Text.literal("\u23F8")
                isPlaying -> Text.literal("\u25A0")
                else -> Text.literal("\u23F5")
            }
            playBtn.textColorOverride = when {
                SoundboardAudioSystem.playbackPaused && isPlaying -> 0xFFFFD75C.toInt()
                isPlaying -> theme.dangerHover
                else -> null
            }

            // Favorite star
            favBtn.message = Text.literal(if (sound.favorite) "★" else "☆")
            favBtn.textColorOverride = if (sound.favorite) theme.accent else theme.textSecondary

            // Size this row's buttons relative to the row height so compact layouts stay proportional
            val btnH = (height - 2).coerceIn(10, 18)
            favBtn.width = btnH
            favBtn.height = btnH
            playBtn.width = (btnH + 6).coerceAtLeast(14)
            playBtn.height = btnH
            favBtn.x = x
            favBtn.y = y + (height - btnH) / 2
            playBtn.x = x + width - playBtn.width
            playBtn.y = y + (height - btnH) / 2

            val nameX = x + favBtn.width + 4
            val maxNameWidth = (width - favBtn.width - playBtn.width - 10).coerceAtLeast(10)

            // Dragging alpha layer
            val draggingSound = getDraggingSound()
            val alpha = if (draggingSound != null && sound != draggingSound) 0x55 else 0xFF

            // Selected Row gets marked
            val selected = sound == getSelectedSound()
            if (hovered && !selected)
                context.fill(x, y + 1, x + width, y + height - 1, theme.hoverWash)

            // Selected File gets marked
            if (selected) {
                context.fill(x, y + 1, x + width, y + height - 1, withAlpha(theme.accent, 0x2A))
                context.fill(x, y + 1, x + 2, y + height - 1, theme.accent)
            }

            // Song name
            val textY = y + (height - font.fontHeight) / 2 + 1
            var name = sound.name
            if (font.getWidth(name) > maxNameWidth)
                name = font.trimToWidth(name, maxNameWidth - 8) + "..."

            val textColor = (alpha shl 24) or (0x00FFFFFF and theme.textPrimary)

            if (!isFocused && renaming) {
                renaming = false
            }

            // Render normal Category Name
            if (!renaming) {
                context.drawText(font, name, nameX, textY, textColor, true)
            } else {
                val blinkVisible = (Util.getMeasuringTimeMs() / 400) % 2 == 0L // faster blink (300ms instead of 500ms)

                val text = Text.literal(renamedName).formatted(Formatting.ITALIC)
                context.drawText(font, text, nameX, textY, textColor, true)

                if (blinkVisible) {
                    val before = renamedName.substring(0, cursorIndex)
                    val cursorX = nameX - 1 + font.getWidth(before)
                    val cursorY1 = textY - 1
                    val cursorY2 = textY + font.fontHeight

                    // thick themed cursor bar, 2px wide
                    context.fill(cursorX, cursorY1, cursorX + 1, cursorY2, theme.accent)
                }
            }

            favBtn.render(context, mouseX, mouseY, font)
            playBtn.render(context, mouseX, mouseY, font)
        }

        // Input

        fun needsKeyInput(): Boolean {
            return renaming
        }

        override fun children(): List<Element> = emptyList()

        override fun selectableChildren(): List<Selectable> = emptyList()

        override fun mouseClicked(click: Click, doubled: Boolean): Boolean {
            if (favBtn.mouseClicked(click, doubled)) return true
            if (playBtn.mouseClicked(click, doubled)) return true

            val wasRenaming = renaming
            if (click.button() == 1) {
                renaming = !wasRenaming
                if (renaming) {
                    cursorIndex = renamedName.length
                }
            }

            onEntryMouseDown(sound, click.x().toInt(), click.y().toInt())

            if (doubled && !renaming) {
                SoundboardAudioSystem.cyclePlaySound(sound)
            } else onSelectSound(sound)
            return true
        }

        override fun charTyped(event: CharInput): Boolean {
            if (renaming) {
                val newChar = Char(event.codepoint())
                renamedName = renamedName.substring(0, cursorIndex) + newChar + renamedName.substring(cursorIndex)
                cursorIndex++
            }
            return super.charTyped(event)
        }

        override fun keyPressed(event: KeyInput): Boolean {
            val key = event.key()

            if (renaming && key == GLFW.GLFW_KEY_ESCAPE) {
                renaming = false
            }

            // Rename a sound
            if (renaming && key == GLFW.GLFW_KEY_ENTER) {
                rename()
            }

            // Renaming: Delete char
            if (renaming && key == GLFW.GLFW_KEY_BACKSPACE && cursorIndex > 0) {
                renamedName = renamedName.substring(0, cursorIndex - 1) + renamedName.substring(cursorIndex)
                cursorIndex -= 1
            }

            // Renaming: Move cursor around
            if (renaming && (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT)) {
                val direction = if (key == GLFW.GLFW_KEY_RIGHT) 1 else -1
                val newIndex = cursorIndex + direction
                if (newIndex in 0..renamedName.length) {
                    cursorIndex = newIndex
                }
            }

            return super.keyPressed(event)
        }
    }
}