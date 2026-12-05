package org.wolmics.soundboardplus.voice

import org.wolmics.soundboardplus.SoundboardAudioSystem
import su.plo.voice.api.addon.AddonInitializer
import su.plo.voice.api.addon.InjectPlasmoVoice
import su.plo.voice.api.addon.annotation.Addon
import su.plo.voice.api.client.PlasmoVoiceClient
import su.plo.voice.api.client.audio.source.LoopbackSource
import su.plo.voice.api.client.event.audio.capture.AudioCaptureEvent
import su.plo.voice.api.event.EventSubscribe
import kotlin.math.max


@Addon(
    id = "soundboardplus",
    name = "Soundboard+",
    version = "1.0.0",
    authors = ["Wolmics"]
)
class PlasmoVoiceBackend : VoiceBackend, AddonInitializer {

    companion object {

        private const val LOG_PREFIX = "[Soundboard+] "

        // Loads this backend as a Plasmo Voice addon and registers it. Call only when the Plasmo Voice mod is installed.
        fun install() {
            val backend = PlasmoVoiceBackend()
            PlasmoVoiceClient.getAddonsLoader().load(backend)
            VoiceBackendRegistry.register(backend)
            println(LOG_PREFIX + "Plasmo Voice support enabled")
        }
    }

    override val id = "plasmo"
    override val name = "Plasmo Voice"
    override val priority = 10
    override val routesToPlayers = true

    // Injected by Plasmo Voice right before onAddonInitialize.
    @field:InjectPlasmoVoice
    private var voiceClient: PlasmoVoiceClient? = null

    private var loopback: LoopbackSource? = null

    // Only touched on Plasmo's capture thread.
    private var lastCaptureEvent: AudioCaptureEvent? = null

    override fun onAddonInitialize() {
    }

    override fun onAddonShutdown() {
        closeLoopback()
    }

    override fun isConnected(): Boolean {
        val client = voiceClient ?: return false
        return client.serverInfo.isPresent() && client.udpClientManager.isConnected()
    }

    override fun isMicMuted(): Boolean {
        val client = voiceClient ?: return false
        return client.config.voice.microphoneDisabled.value() || client.audioCapture.isServerMuted()
    }

    override fun isDisabled(): Boolean {
        val client = voiceClient ?: return false
        return client.config.voice.disabled.value()
    }

    // Fired by Plasmo for every captured frame, before it is encoded and sent.
    @EventSubscribe
    fun onAudioCapture(event: AudioCaptureEvent) {
        if (event === lastCaptureEvent) return
        lastCaptureEvent = event

        val samples = event.samples
        if (samples.isEmpty()) return

        val format = event.device.format
        val channels = max(1, format.channels)
        val frameSamples = samples.size / channels
        if (frameSamples <= 0) return

        // Plasmo opens the capture device and the output device with the same format, the server's
        // sample rate (48 kHz by default), so one frame serves both the players and the loopback.
        // The mixer only converts when a server is configured for a lower rate.
        val frame = SoundboardAudioSystem.mixFrame(this, frameSamples, format.sampleRate.toInt()) ?: return

        frame.local?.let { writeLocal(it) }

        val player = frame.player ?: return

        // Mono soundboard audio goes into every channel of the captured frame.
        for (i in 0 until minOf(frameSamples, player.size)) {
            for (channel in 0 until channels) {
                val index = i * channels + channel
                val mixed = samples[index] + player[i]
                samples[index] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
    }

    @Synchronized
    private fun writeLocal(samples: ShortArray) {
        val client = voiceClient ?: return
        try {
            var source = loopback
            if (source == null || source.isClosed()) {
                source = client.sourceManager.createLoopbackSource(true)
                source.initialize(false)
                loopback = source
            }
            source.write(samples)
        } catch (t: Throwable) {
            System.err.println(LOG_PREFIX + "Plasmo Voice loopback failed: ${t.message}")
            closeLoopback()
        }
    }

    @Synchronized
    private fun closeLoopback() {
        try {
            loopback?.close()
        } catch (_: Throwable) {
            // Nothing to release.
        }
        loopback = null
    }
}