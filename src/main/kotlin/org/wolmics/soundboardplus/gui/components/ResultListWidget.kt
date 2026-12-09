package org.wolmics.soundboardplus.gui.components

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.ObjectSelectionList
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.util.Util
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.gui.theme.ColorUtil.withAlpha
import org.wolmics.soundboardplus.gui.theme.ThemeManager
import org.wolmics.soundboardplus.gui.util.Hitbox
import org.wolmics.soundboardplus.util.ToastRenderer

class ResultListWidget(
    client: Minecraft,
    width: Int,
    height: Int,
    y: Int,
    itemHeight: Int,
    private val font: Font,
    private val getSelectedSound: () -> SoundData?,
    private val getDraggingSound: () -> SoundData?,
    private val onSelectSound: (SoundData) -> Unit,
    private val onEntryMouseDown: (SoundData, Int, Int) -> Unit,
    // Called when an entry changed the list. rescanDisk = true also re-reads the sound folder.
    private val onSoundListChanged: (rescanDisk: Boolean) -> Unit,
) : ObjectSelectionList<ResultListWidget.Entry>(client, width, height, y, itemHeight) {

    fun setResults(sounds: List<SoundData>) {
        clearEntries()
        sounds.forEach { addEntry(Entry(it)) }

        setScrollAmount(scrollAmount()) // Checks if the scroll is valid
    }

    fun renamingEntry(): Entry? = children().firstOrNull { it.needsKeyInput() }

    fun scrollToSound(sound: SoundData) {
        children().find { it.id == sound.id}?.let { entry ->
            super.scrollToEntry(entry)
        }
    }

    override fun getRowWidth() = width - 14

    override fun scrollBarX() = x + width - scrollbarWidth()

    override fun updateWidgetNarration(output: NarrationElementOutput) {}

    override fun extractSelection(graphics: GuiGraphicsExtractor, entry: Entry, outlineColor: Int) {
        // Prevents the default-rendered selection outlines
    }

    inner class Entry(private val sound: SoundData) : ObjectSelectionList.Entry<Entry>() {
        val id = sound.id

        private val favBtn: ThemedButton
        private val playBtn: ThemedButton

        private var renaming: Boolean = false
        private var renamedName: String = sound.name

        private var cursorIndex: Int = 0

        init {
            // Sized in extractContent() each frame, relative to the row height, so compact
            // (or roomier) list layouts stay proportional without any hardcoded pixel sizes here.
            favBtn =
                ThemedButton(0, 0, 14, 14, Component.literal(if (sound.favorite) "★" else "☆"), ButtonVariant.GHOST) {
                    sound.favorite = !sound.favorite
                    SoundboardConfig.save()
                    // Favorites sort to the top, so the screen has to rebuild the list; no disk rescan needed.
                    onSoundListChanged(false)
                }

            playBtn = ThemedButton(0, 0, 20, 14, Component.literal("\u23F5"), ButtonVariant.GHOST) {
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
                Minecraft.getInstance().onTextInputFocusChange(this, false)

                onSoundListChanged(true)

                ToastRenderer.showText(Component.literal("Successfully renamed File!").withColor(TextColor.GREEN), 2000)
            } else {
                ToastRenderer.showText(Component.literal("Illegal Characters").withColor(TextColor.RED), 2000)
            }
        }

        override fun extractContent(graphics: GuiGraphicsExtractor, hovered: Boolean) {
            val theme = ThemeManager.current
            val isPlaying = SoundboardAudioSystem.isPlaying(sound)

            // Play/pause/stop icon
            playBtn.message = when {
                SoundboardAudioSystem.playbackPaused && isPlaying -> Component.literal("\u23F8")
                isPlaying -> Component.literal("\u25A0")
                else -> Component.literal("\u23F5")
            }
            playBtn.textColorOverride = when {
                SoundboardAudioSystem.playbackPaused && isPlaying -> 0xFFFFD75C.toInt()
                isPlaying -> theme.dangerHover
                else -> null
            }

            // Favorite star
            favBtn.message = Component.literal(if (sound.favorite) "★" else "☆")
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
            // AbstractSelectionList tracks its hovered row from MouseHandler in update(), which knows
            // nothing about the scrim. Requiring the extractor's cursor as well makes the row inert
            // whenever the window is drawn inside extractWithoutMouse.
            if (hovered && !selected && Hitbox(x, y, width, height).containsCursor(graphics))
                graphics.fill(x, y + 1, x + width, y + height - 1, theme.hoverWash)

            // Selected File gets marked
            if (selected) {
                graphics.fill(x, y + 1, x + width, y + height - 1, withAlpha(theme.accent, 0x2A))
                graphics.fill(x, y + 1, x + 2, y + height - 1, theme.accent)
            }

            // Song name
            val textY = y + (height - font.lineHeight) / 2 + 1
            var name = sound.name
            if (font.width(name) > maxNameWidth)
                name = font.plainSubstrByWidth(name, maxNameWidth - 8) + "..."

            val textColor = (alpha shl 24) or (0x00FFFFFF and theme.textPrimary)

            if (!isFocused && renaming) {
                renaming = false
                Minecraft.getInstance().onTextInputFocusChange(this, false)
            }

            // Render normal Category Name
            if (!renaming) {
                graphics.text(font, name, nameX, textY, textColor, true)
            } else {
                val blinkVisible = (Util.getMillis() / 400) % 2 == 0L // faster blink (300ms instead of 500ms)

                val text = Component.literal(renamedName).withStyle(ChatFormatting.ITALIC)
                graphics.text(font, text, nameX, textY, textColor, true)

                if (blinkVisible) {
                    val before = renamedName.substring(0, cursorIndex)
                    val cursorX = nameX - 1 + font.width(before)
                    val cursorY1 = textY - 1
                    val cursorY2 = textY + font.lineHeight

                    // thick themed cursor bar, 2px wide
                    graphics.fill(cursorX, cursorY1, cursorX + 1, cursorY2, theme.accent)
                }
            }

            favBtn.render(graphics, font)
            playBtn.render(graphics, font)
        }

        // Input

        fun needsKeyInput(): Boolean {
            return renaming
        }

        override fun getNarration(): Component {
            return Component.literal(sound.name)
        }

        override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
            if (favBtn.mouseClicked(click, doubled)) return true
            if (playBtn.mouseClicked(click, doubled)) return true

            val wasRenaming = renaming
            if (click.button() == 3) {
                renaming = !wasRenaming
                if (renaming) {
                    cursorIndex = renamedName.length
                    Minecraft.getInstance().onTextInputFocusChange(this, true)
                } else {
                    Minecraft.getInstance().onTextInputFocusChange(this, false)
                }
            }

            onEntryMouseDown(sound, click.x.toInt(), click.y.toInt())

            if (doubled && !renaming) {
                SoundboardAudioSystem.cyclePlaySound(sound)
            } else onSelectSound(sound)
            return true
        }

        override fun charTyped(event: CharacterEvent): Boolean {
            if (renaming) {
                val newChar = Char(event.codepoint())
                renamedName = renamedName.substring(0, cursorIndex) + newChar + renamedName.substring(cursorIndex)
                cursorIndex++
            }
            return super.charTyped(event)
        }

        override fun keyPressed(event: KeyEvent): Boolean {
            val key = event.key()

            if (renaming && key == InputConstants.KEY_ESCAPE) {
                renaming = false
                Minecraft.getInstance().onTextInputFocusChange(this, false)
            }

            // Rename a sound
            if (renaming && key == InputConstants.KEY_RETURN) {
                rename()
            }

            // Renaming: Delete char
            if (renaming && key == InputConstants.KEY_BACKSPACE && cursorIndex > 0) {
                renamedName = renamedName.substring(0, cursorIndex - 1) + renamedName.substring(cursorIndex)
                cursorIndex -= 1
            }

            // Renaming: Move cursor around
            if (renaming && (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT)) {
                val direction = if (key == InputConstants.KEY_RIGHT) 1 else -1
                val newIndex = cursorIndex + direction
                if (newIndex in 0..renamedName.length) {
                    cursorIndex = newIndex
                }
            }

            return super.keyPressed(event)
        }
    }
}