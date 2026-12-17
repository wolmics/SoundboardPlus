package org.wolmics.soundboardplus.voice

import java.io.File

interface VoiceBackend {

    // Stable id, used to avoid double registration.
    val id: String

    // Human-readable name, for logs.
    val name: String

    // Higher wins when several backends are installed and connected at the same time.
    val priority: Int

    // True when this backend can send audio to other players.
    val routesToPlayers: Boolean

    // True while audio can actually be delivered (voice chat connected, local line available).
    fun isConnected(): Boolean

    // True when the user's microphone is muted/disabled on this voice chat.
    fun isMicMuted(): Boolean

    // True when the user turned voice chat off entirely.
    fun isDisabled(): Boolean

    // Optional: Different MP3 decoder through the voice chats own decoder.
    // Returns 48 kHz audio with [outputChannels] (1 = mono, 2 = stereo) samples per frame.
    // Currently only used for Simple Voice Chat decoder.
    fun decodeMp3(file: File, outputChannels: Int): ShortArray? = null
}