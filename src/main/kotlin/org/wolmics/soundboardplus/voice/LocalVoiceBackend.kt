package org.wolmics.soundboardplus.voice

import net.minecraft.client.MinecraftClient
import org.wolmics.soundboardplus.SoundboardAudioSystem
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine


object LocalVoiceBackend : VoiceBackend {

    override val id = "local"
    override val name = "Local playback"
    override val priority = 0

    // Nobody else hears this, so there is no player mix and muting a microphone is irrelevant.
    override val routesToPlayers = false

    override fun isConnected() = true
    override fun isMicMuted() = false
    override fun isDisabled() = false

    private const val POLL_MS = 20L
    private const val IDLE_RELEASE_MS = 2000L
    private const val LINE_BUFFER_BYTES = SoundboardAudioSystem.SAMPLE_RATE / 5 * 2 // 200 ms of 16-bit mono

    @Volatile
    private var running = false

    private var thread: Thread? = null

    fun start() {
        synchronized(this) {
            if (running) return
            running = true
            thread = Thread(::loop, "soundboardplus-local-audio").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        synchronized(this) {
            running = false
            thread?.interrupt()
            thread = null
        }
    }

    // Pulls frames only while this backend owns playback.
    private fun loop() {
        var line: SourceDataLine? = null
        var idleMs = 0L
        try {
            while (running) {
                if (!isInWorld()) {
                    line?.let { closeLine(it) }
                    line = null
                    idleMs = 0L
                    Thread.sleep(POLL_MS)
                    continue
                }

                if (!SoundboardAudioSystem.ownsAudio(this) || SoundboardAudioSystem.activeSoundsEmpty()) {
                    if (line != null) {
                        idleMs += POLL_MS
                        if (idleMs >= IDLE_RELEASE_MS) {
                            closeLine(line)
                            line = null
                            idleMs = 0L
                        }
                    }
                    Thread.sleep(POLL_MS)
                    continue
                }

                idleMs = 0L
                if (line == null) {
                    line = openLine()
                    if (line == null) {
                        Thread.sleep(500)
                        continue
                    }
                }

                val samples = SoundboardAudioSystem.mixFrame(this, SoundboardAudioSystem.FRAME_SIZE)?.local
                if (samples == null) {
                    Thread.sleep(POLL_MS)
                    continue
                }
                // Blocks until the device takes the frame, which paces the loop for us.
                val bytes = toBytes(samples)
                line.write(bytes, 0, bytes.size)
            }
        } catch (_: InterruptedException) {
            // Shutting down.
        } finally {
            line?.let { closeLine(it) }
        }
    }

    // javax.sound.sampled takes bytes, not shorts: little-endian 16-bit mono, matching the format
    // requested in openLine().
    private fun toBytes(samples: ShortArray): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        buffer.asShortBuffer().put(samples)
        return buffer.array()
    }

    private fun openLine(): SourceDataLine? = try {
        val format = AudioFormat(SoundboardAudioSystem.SAMPLE_RATE.toFloat(), 16, 1, true, false)
        val line = AudioSystem.getSourceDataLine(format)
        line.open(format, LINE_BUFFER_BYTES)
        line.start()
        line
    } catch (t: Throwable) {
        System.err.println("[Soundboard+] No local audio output available: ${t.message}")
        null
    }

    private fun closeLine(line: SourceDataLine) {
        try {
            line.stop()
            line.flush()
            line.close()
        } catch (_: Throwable) {
            // Already gone; nothing to release.
        }
    }

    private fun isInWorld() = MinecraftClient.getInstance().world != null
}