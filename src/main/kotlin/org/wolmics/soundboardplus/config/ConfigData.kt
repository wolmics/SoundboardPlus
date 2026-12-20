package org.wolmics.soundboardplus.config

import kotlinx.serialization.Serializable
import org.wolmics.soundboardplus.AudioDecoder
import org.wolmics.soundboardplus.gui.theme.WindowGeometry

@Serializable
data class ConfigData(
    val formatVersion: String = "1.0",
    var playWhileMuted: Boolean = true,
    var playOnlyOne: Boolean = false,
    var showProgressBar: Boolean = true,
    var showRadioWidget: Boolean = false,
    var saveLastCategory: Boolean = true,
    var stereoPlayback: Boolean = true,

    var selectedAudioDecoder: AudioDecoder = AudioDecoder.AUTOMATIC,

    var localVolume: Float = 1.0f,
    var playerVolume: Float = 1.0f,

    var nextId: Int = 1,
    val sounds: MutableList<SoundData> = mutableListOf(),
    val categories: MutableList<String> = mutableListOf(),

    var ytDlpPath: String = "",
    var ffmpegPath: String = "",
    var denoPath: String = "",
    var autoUpdateDependencies: Boolean = true,

    // Last window geometry of the soundboard card. null = never saved (opens centered, default size).
    var window: WindowGeometry? = null,

    // Top-left corner of the HUD widget. null = default bottom-right spot.
    var radioWidgetX: Int? = null,
    var radioWidgetY: Int? = null
)