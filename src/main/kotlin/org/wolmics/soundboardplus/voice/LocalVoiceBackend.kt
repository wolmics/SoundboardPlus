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

    // Pulls frames while this backend owns playback. In stereo mode a voice chat owns the mix
    // clock and sends the stereo local frames here, so this loop writes them to the stereo line.
    private fun loop() {
        var line: SourceDataLine? = null
        var lineChannels = 0
        var idleMs = 0L
        try {
            while (running) {
                if (!isInWorld()) {
                    line?.let { closeLine(it) }
                    line = null
                    lineChannels = 0
                    idleMs = 0L
                    Thread.sleep(POLL_MS)
                    continue
                }

                val channels = SoundboardAudioSystem.localChannels()
                val direct = SoundboardAudioSystem.ownsAudio(this)
                val routed = SoundboardAudioSystem.localReceivesVoiceFrames()

                if (!direct && !routed) {
                    idleMs = idleOrClose(line, idleMs)
                    if (idleMs == 0L) {
                        line = null
                        lineChannels = 0
                    }
                    Thread.sleep(POLL_MS)
                    continue
                }

                val samples = if (!direct && routed) {
                    SoundboardAudioSystem.pollLocalFrame()
                } else {
                    SoundboardAudioSystem.mixFrame(this, SoundboardAudioSystem.FRAME_SIZE)?.local
                }

                if (samples == null) {
                    idleMs = idleOrClose(line, idleMs)
                    if (idleMs == 0L) {
                        line = null
                        lineChannels = 0
                    }
                    Thread.sleep(POLL_MS)
                    continue
                }

                idleMs = 0L
                if (line == null || lineChannels != channels) {
                    line?.let { closeLine(it) }
                    line = openLine(channels)
                    lineChannels = if (line != null) channels else 0
                    if (line == null) {
                        Thread.sleep(500)
                        continue
                    }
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

    // Counts idle time and releases the line after a while. Returns 0 after closing it.
    private fun idleOrClose(line: SourceDataLine?, idleMs: Long): Long {
        if (line == null) return 0L
        val next = idleMs + POLL_MS
        if (next >= IDLE_RELEASE_MS) {
            closeLine(line)
            return 0L
        }
        return next
    }

    // javax.sound.sampled takes bytes, not shorts: little-endian 16-bit samples, interleaved when
    // the line has two channels, matching the format requested in openLine().
    private fun toBytes(samples: ShortArray): ByteArray {
        val buffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        buffer.asShortBuffer().put(samples)
        return buffer.array()
    }

    private fun openLine(channels: Int): SourceDataLine? = try {
        val format = AudioFormat(SoundboardAudioSystem.SAMPLE_RATE.toFloat(), 16, channels, true, false)
        val bufferBytes = SoundboardAudioSystem.SAMPLE_RATE / 5 * 2 * channels // 200 ms
        val line = AudioSystem.getSourceDataLine(format)
        line.open(format, bufferBytes)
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