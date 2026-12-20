package org.wolmics.soundboardplus.util

import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.ChatScreen
import org.wolmics.soundboardplus.SoundboardAudioSystem
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.gui.SoundboardScreen.SortMethod
import org.wolmics.soundboardplus.gui.components.RadioWidget

// Owns the small HUD widget and the radio playback logic. Is only drawn while a sound is playing.
object RadioHud {

    private const val MARGIN = 6

    // Category selected in the Soundboard screen. null = all categories.
    var category: String? = null

    // The sound the radio started. It moves on when this sound reaches its end.
    private var radioSoundId: Int? = null

    // Widget drag state, active while the chat window is open.
    private var dragging = false
    private var dragOffsetX = 0
    private var dragOffsetY = 0

    // Starts the radio from the current category
    fun startRadio() {
        val sounds = categorySounds()
        if (sounds.isEmpty()) return
        play(sounds.first())
    }

    // Runs every client tick while a world is loaded
    fun tick() {
        val id = radioSoundId ?: return
        val sound = SoundboardConfig[id]
        if (sound == null) {
            radioSoundId = null
            return
        }
        if (!SoundboardAudioSystem.isPlaying(sound)) {
            // Only a sound that reached its own end moves the radio on. A manual stop ends it.
            if (SoundboardAudioSystem.consumeFinished(sound.id)) advance(sound) else radioSoundId = null
        }
    }

    private fun advance(current: SoundData) {
        val sounds = categorySounds()
        if (sounds.isEmpty()) {
            radioSoundId = null
            return
        }
        val index = sounds.indexOfFirst { it.id == current.id }
        val next = if (index < 0) sounds.first() else sounds[(index + 1) % sounds.size]
        play(next)
    }

    private fun skip(direction: Int) {
        val sounds = categorySounds()
        if (sounds.isEmpty()) return
        val currentId = radioSoundId ?: SoundboardAudioSystem.playingSounds().lastOrNull()?.id
        val index = sounds.indexOfFirst { it.id == currentId }
        val next = when {
            index < 0 -> if (direction > 0) sounds.first() else sounds.last()
            else -> sounds[((index + direction) % sounds.size + sounds.size) % sounds.size]
        }
        SoundboardAudioSystem.stopAll()
        play(next)
    }

    private fun play(sound: SoundData) {
        radioSoundId = sound.id
        SoundboardAudioSystem.playbackPaused = false
        SoundboardAudioSystem.playFile(sound)
    }

    // Same filter and order as the soundboard list: favorites first, then the active sort method.
    private fun categorySounds(): List<SoundData> {
        val method = SoundboardSession.getSortingMethod() ?: SortMethod.ALPHABETICAL
        val comparator = when (method) {
            SortMethod.ALPHABETICAL -> compareBy<SoundData> { it.name.lowercase() }
            SortMethod.MOST_PLAYED -> compareByDescending<SoundData> { it.playCount }
            SortMethod.RECENTLY_ADDED -> compareByDescending<SoundData> { it.id }
        }
        return SoundboardConfig.data.sounds
            .filter { category == null || it.category == category }
            .sortedWith(compareByDescending<SoundData> { it.favorite }.then(comparator))
    }

    private fun widgetPosition(screenWidth: Int, screenHeight: Int): Pair<Int, Int> {
        val data = SoundboardConfig.data
        val defaultX = screenWidth - RadioWidget.WIDTH - MARGIN
        val defaultY = screenHeight - RadioWidget.HEIGHT - MARGIN
        val x = (data.radioWidgetX ?: defaultX).coerceIn(0, (screenWidth - RadioWidget.WIDTH).coerceAtLeast(0))
        val y = (data.radioWidgetY ?: defaultY).coerceIn(0, (screenHeight - RadioWidget.HEIGHT).coerceAtLeast(0))
        return x to y
    }

    private fun widgetVisible(): Boolean =
        SoundboardConfig.data.showRadioWidget && SoundboardAudioSystem.playingSounds().isNotEmpty()

    private fun cursorPosition(): Pair<Int, Int> {
        val mc = MinecraftClient.getInstance()
        val window = mc.window
        return mc.mouse.getScaledX(window).toInt() to mc.mouse.getScaledY(window).toInt()
    }

    // HUD element callback: draws only while something is playing and the setting is on.
    fun render(context: DrawContext) {
        if (!SoundboardConfig.data.showRadioWidget) return
        val playing = SoundboardAudioSystem.playingSounds()
        if (playing.isEmpty()) return
        val (x, y) = widgetPosition(context.scaledWindowWidth, context.scaledWindowHeight)
        // The widget takes the mouse only in the chat window, so hover shows only there.
        val interactive = dragging || MinecraftClient.getInstance().currentScreen is ChatScreen
        val (mouseX, mouseY) = cursorPosition()
        RadioWidget.render(context, MinecraftClient.getInstance().textRenderer, playing, x, y, dragging, interactive, mouseX, mouseY)
    }

    // Mouse handlers for the chat window. Clicking the widget starts a move; the screen gets the
    // click only when it misses the widget.

    fun onMouseClick(mouseX: Int, mouseY: Int, screenWidth: Int, screenHeight: Int): Boolean {
        if (!widgetVisible()) return false
        val (x, y) = widgetPosition(screenWidth, screenHeight)
        when (RadioWidget.actionAt(mouseX, mouseY, x, y)) {
            RadioWidget.Action.PAUSE -> {
                SoundboardAudioSystem.playbackPaused = !SoundboardAudioSystem.playbackPaused
                return true
            }
            RadioWidget.Action.PREVIOUS -> {
                skip(-1)
                return true
            }
            RadioWidget.Action.SKIP -> {
                skip(1)
                return true
            }
            null -> {}
        }
        if (mouseX !in x until x + RadioWidget.WIDTH) return false
        if (mouseY !in y until y + RadioWidget.HEIGHT) return false
        dragging = true
        dragOffsetX = mouseX - x
        dragOffsetY = mouseY - y
        return true
    }

    fun onMouseDrag(mouseX: Int, mouseY: Int, screenWidth: Int, screenHeight: Int): Boolean {
        if (!dragging) return false
        val maxX = (screenWidth - RadioWidget.WIDTH).coerceAtLeast(0)
        val maxY = (screenHeight - RadioWidget.HEIGHT).coerceAtLeast(0)
        SoundboardConfig.data.radioWidgetX = (mouseX - dragOffsetX).coerceIn(0, maxX)
        SoundboardConfig.data.radioWidgetY = (mouseY - dragOffsetY).coerceIn(0, maxY)
        return true
    }

    fun onMouseRelease(): Boolean {
        if (!dragging) return false
        dragging = false
        SoundboardConfig.save()
        return true
    }
}
