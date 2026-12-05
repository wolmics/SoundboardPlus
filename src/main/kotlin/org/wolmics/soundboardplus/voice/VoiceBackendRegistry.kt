package org.wolmics.soundboardplus.voice

import java.util.concurrent.CopyOnWriteArrayList


object VoiceBackendRegistry {

    // Kept sorted by priority.
    private val backends = CopyOnWriteArrayList<VoiceBackend>()

    @Synchronized
    fun register(backend: VoiceBackend) {
        if (backends.any { it.id == backend.id }) return
        backends.add(backend)
        backends.sortByDescending { it.priority }
    }

    private fun VoiceBackend.usable() = !isDisabled() && isConnected()

    // Connected backend that can reach other players, highest priority first.
    fun network(): VoiceBackend? = backends.firstOrNull { it.routesToPlayers && it.usable() }

    // Playback on this machine only, used when no voice chat is installed or connected.
    fun local(): VoiceBackend? = backends.firstOrNull { !it.routesToPlayers && it.usable() }

    // Backend that owns audio right now: a connected voice chat, otherwise local playback.
    fun active(): VoiceBackend? = backends.firstOrNull { it.usable() }

    // Every registered backend, for optional capabilities such as MP3 decoding.
    fun all(): List<VoiceBackend> = backends.toList()

    fun isRegistered(id: String): Boolean = backends.any { it.id == id }
}