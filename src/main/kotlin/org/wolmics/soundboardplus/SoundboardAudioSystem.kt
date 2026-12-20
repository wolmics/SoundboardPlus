package org.wolmics.soundboardplus

import javazoom.jl.decoder.*
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import org.wolmics.soundboardplus.config.SoundData
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.util.SoundboardSession
import org.wolmics.soundboardplus.util.ToastRenderer
import org.wolmics.soundboardplus.voice.ChannelResampler
import org.wolmics.soundboardplus.voice.VoiceBackend
import org.wolmics.soundboardplus.voice.VoiceBackendRegistry
import org.wolmics.soundboardplus.voice.convertChannels
import java.io.BufferedInputStream
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

object SoundboardAudioSystem {

    private var audioDecoder = SoundboardConfig.data.selectedAudioDecoder

    private val activeSounds = ConcurrentLinkedQueue<PlayingSound>()
    private val finishedSounds: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    // When the active voice chat last asked for a frame. A voice chat that stops asking (no working
    // microphone, microphone locked) would otherwise leave the soundboard silent; local playback
    // then stands in (see ownsAudio).
    private const val VOICE_STALL_NANOS = 150L * 1_000_000L
    @Volatile
    private var lastVoiceFrameNanos = System.nanoTime() - 2 * VOICE_STALL_NANOS

    // Converts the 48 kHz mix to the voice chat's rate. Only a Plasmo Voice server configured for a
    // lower sample rate needs this; it stays null at 48 kHz.
    private var outputResampler: ChannelResampler? = null
    private var outputRate = SAMPLE_RATE
    private var outputChannels = 1

    // Stereo local frames from the active voice chat's mix clock, waiting for LocalVoiceBackend.
    private val localFrames = ArrayDeque<ShortArray>()
    private val localFrameLock = Any()
    private const val MAX_QUEUED_LOCAL_FRAMES = 4

    // Backends mix at these values; local playback and Simple Voice Chat both use 20 ms frames.
    const val FRAME_SIZE = 960
    const val SAMPLE_RATE = 48000
    private const val STREAMING_THRESHOLD_SECONDS = 5 * 60
    private const val STREAM_BUFFER_SAMPLES = SAMPLE_RATE * 10

    var playerVolume: Float = SoundboardConfig.data.playerVolume
    var localVolume: Float = SoundboardConfig.data.localVolume
    var playbackPaused: Boolean = false

    // Smoothed loudness of each equalizer band (0..1), used by the HUD widget.
    // Bands from low to high: bass, low-mid, high-mid, treble.
    const val EQUALIZER_BANDS = 4
    @Volatile private var bandLevels = FloatArray(EQUALIZER_BANDS)
    @Volatile private var outputLevelAtNanos = 0L

    // Past band levels with their time, so the HUD can show the level from a moment ago.
    private class LevelSample(val atNanos: Long, val levels: FloatArray)
    private val levelHistory = ArrayDeque<LevelSample>()
    @Volatile private var newestLevelNanos = 0L
    private const val LEVEL_HISTORY_NANOS = 2_000_000_000L
    private const val LEVEL_GAP_NANOS = 200_000_000L
    private const val LEVEL_STOP_NANOS = 400_000_000L

    // One-pole filter strengths at 48 kHz for 250 Hz, 1 kHz and 4 kHz.
    private val FILTER_LOW = 1f - exp(-2.0 * Math.PI * 250.0 / SAMPLE_RATE).toFloat()
    private val FILTER_MID = 1f - exp(-2.0 * Math.PI * 1000.0 / SAMPLE_RATE).toFloat()
    private val FILTER_HIGH = 1f - exp(-2.0 * Math.PI * 4000.0 / SAMPLE_RATE).toFloat()
    // Higher bands hold less energy, so they get more gain to show up in the widget.
    private val BAND_GAIN = floatArrayOf(1.2f, 1.8f, 2.6f, 3.6f)

    // Filter state for the band split. Audio thread only.
    private var filterLow = 0f
    private var filterMid = 0f
    private var filterHigh = 0f

    // One mixed frame handed to a voice backend. [player] is the mono mix other players receive
    // (null when the backend cannot reach anyone, e.g. the local-only fallback); [playerStereo] is
    // the interleaved stereo mix, only present in stereo mode; [local] is played on this machine,
    // either through the voice mod's own local channel (mono) or the local output line.
    class Frame(
        val player: ShortArray?,
        val playerStereo: ShortArray?,
        val local: ShortArray,
        val localChannels: Int
    )

    fun setAudioDecoder(audioDecoder: AudioDecoder) {
        stopAll()
        this.audioDecoder = audioDecoder
    }

    // Number of channels for new playback: 2 when the stereo setting is on, otherwise 1 (mono).
    fun localChannels(): Int = if (SoundboardConfig.data.stereoPlayback) 2 else 1

    // Switching layout stops all sounds, because the channel count changes mid-stream otherwise.
    fun setStereoPlayback(enabled: Boolean) {
        if (SoundboardConfig.data.stereoPlayback == enabled) return
        stopAll()
        SoundboardConfig.data.stereoPlayback = enabled
    }

    fun getAudioDecoder(): AudioDecoder {
        return this.audioDecoder
    }

    // Returns playback progress (0.0–1.0) for the named sound, or null if not playing.
    fun getProgress(id: Int): Double? = activeSounds.find {it.id == id}?.progress

    // Returns the total sample count for the named sound, or null if not playing.
    fun getTotalSamples(id: Int): Int? = playing(id)?.totalSamples

    // Seeks the named sound to the given fraction (0.0 = start, 1.0 = end).
    fun seekTo(id: Int, fraction: Double) {
        playing(id)?.seekTo(fraction)
    }

    private fun playing(id: Int): PlayingSound? =
        activeSounds.find { it.id == id && it.playbackState != PlaybackState.STOPPED }

    // Returns the name of the currently playing sound if exactly one is playing, else null.
    fun getSinglePlayingId(): Int? =
        activeSounds.filter { it.playbackState != PlaybackState.STOPPED }
            .takeIf { it.size == 1 }?.first()?.sound?.id

    // Distinct sounds that are loaded or playing, in the order they were started.
    fun playingSounds(): List<SoundData> =
        activeSounds.filter { it.playbackState != PlaybackState.STOPPED }
            .map { it.sound }
            .distinctBy { it.id }

    // Loop is session state, not part of the sound, so it can be set while nothing is playing and
    // still applies the next time the sound starts. It is forgotten when the game closes.
    fun getSoundRepeat(id: Int): Boolean = SoundboardSession.isLooping(id)

    // Sets the repeat flag, both for the next playback and on any copy playing right now.
    fun setSoundRepeat(id: Int, repeat: Boolean) {
        SoundboardSession.setLooping(id, repeat)
        activeSounds.filter { it.id == id }.forEach { it.repeat = repeat }
    }

    @Synchronized
    fun mixFrame(backend: VoiceBackend, frameSamples: Int, sampleRate: Int = SAMPLE_RATE): Frame? {
        // Voice chats call this every 20 ms even with nothing playing, which is what ownsAudio
        // uses to notice that one has stopped.
        if (backend.routesToPlayers && VoiceBackendRegistry.active() === backend) {
            lastVoiceFrameNanos = System.nanoTime()
        }
        if (!ownsAudio(backend)) return null
        if (!playbackActive()) return null

        val count = frameSamples.coerceIn(1, SAMPLE_RATE) // hard cap of one second per frame
        val channels = localChannels()
        val resampler = resamplerFor(sampleRate, channels)

        // Exactly as many 48 kHz frames as `count` output frames consume, so the soundboard
        // advances at real time and nothing piles up between frames.
        val sourceFrames = resampler?.inputFor(count) ?: count

        val mixed = IntArray(sourceFrames * channels)
        if (!mixSource(mixed)) return null

        val master = ShortArray(mixed.size) {
            mixed[it].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        updateLevel(master, channels)

        if (channels == 1) {
            val atRate = resampler?.process(master) ?: master
            val player = if (backend.routesToPlayers) scale(atRate, playerVolume) else null
            return Frame(player, null, scale(atRate, localVolume), 1)
        }

        // Stereo: the local output line always gets the 48 kHz stereo mix. A voice chat that plays
        // to other players owns the mix clock, and LocalVoiceBackend writes the frames offered here.
        val local = scale(master, localVolume)
        if (!backend.routesToPlayers) return Frame(null, null, local, 2)

        val atRate = resampler?.process(master) ?: master
        val stereoPlayer = scale(atRate, playerVolume)
        val monoPlayer = scale(downmix(atRate), playerVolume)
        offerLocalFrame(local)
        return Frame(monoPlayer, stereoPlayer, local, 2)
    }

    // True while a voice chat drives the mix clock and stereo local frames must go through
    // LocalVoiceBackend. With stereo off, the voice chat's own local channel plays the local audio.
    fun localReceivesVoiceFrames(): Boolean {
        if (localChannels() != 2) return false
        val active = VoiceBackendRegistry.active() ?: return false
        return active.routesToPlayers && System.nanoTime() - lastVoiceFrameNanos <= VOICE_STALL_NANOS
    }

    fun pollLocalFrame(): ShortArray? = synchronized(localFrameLock) {
        if (localFrames.isEmpty()) null else localFrames.removeFirst()
    }

    private fun offerLocalFrame(samples: ShortArray) {
        synchronized(localFrameLock) {
            while (localFrames.size >= MAX_QUEUED_LOCAL_FRAMES) localFrames.removeFirst()
            localFrames.addLast(samples)
        }
    }

    private fun clearLocalFrames() {
        synchronized(localFrameLock) { localFrames.clear() }
    }

    private fun downmix(samples: ShortArray): ShortArray {
        val frames = samples.size / 2
        return ShortArray(frames) { i ->
            ((samples[i * 2].toInt() + samples[i * 2 + 1].toInt()) / 2).toShort()
        }
    }

    fun ownsAudio(backend: VoiceBackend): Boolean {
        val active = VoiceBackendRegistry.active() ?: return false
        if (backend === active) return true
        return !backend.routesToPlayers && active.routesToPlayers &&
            System.nanoTime() - lastVoiceFrameNanos > VOICE_STALL_NANOS
    }

    private fun resamplerFor(rate: Int, channels: Int): ChannelResampler? {
        if (rate <= 0 || rate == SAMPLE_RATE) return null
        var resampler = outputResampler
        if (resampler == null || outputRate != rate || outputChannels != channels) {
            resampler = ChannelResampler(SAMPLE_RATE, rate, channels)
            outputResampler = resampler
            outputRate = rate
            outputChannels = channels
        }
        return resampler
    }

    private fun mixSource(acc: IntArray): Boolean {
        var hasAudio = false

        val iterator = activeSounds.iterator()
        while (iterator.hasNext()) {
            val sound = iterator.next()
            if (sound.playbackState == PlaybackState.LOADING) continue
            if (sound.isFinished) {
                if (!sound.repeat || sound.playbackState == PlaybackState.STOPPED) {
                    if (!sound.repeat) finishedSounds.add(sound.id)
                    sound.stop()
                    iterator.remove()
                    continue
                }
                sound.repeatSound()
            }
            hasAudio = true
            sound.mixInto(acc)
        }

        return hasAudio
    }

    // Starts the next sound with a clean resampler phase.
    @Synchronized
    private fun resetResamplers() {
        outputResampler?.reset()
    }

    // Loudness of one equalizer band (0..1) from the latest audio. It fades to zero when no new
    // audio arrives, for example while paused or after playback stops.
    fun audioLevel(band: Int): Float {
        val age = System.nanoTime() - outputLevelAtNanos
        if (age > LEVEL_STOP_NANOS) return 0f
        val levels = bandLevels
        return levels[band.coerceIn(0, levels.size - 1)] * (1f - age.toFloat() / LEVEL_STOP_NANOS)
    }

    // Delay (ms) added by the mod's playback path, used by the HUD so the bars match the sound.
    // Local-only playback fills the 200 ms output line. Stereo with a voice chat driving the
    // mix waits about one 20 ms frame (poll plus line). Mono Simple Voice Chat uses its default
    // 5-frame (100 ms) output buffer. Mono Plasmo Voice uses the ~40 ms start buffer of its
    // loopback source (device refresh + 20 ms jitter margin). Other backends have no known buffer.
    fun hudDelayMs(): Int {
        val active = VoiceBackendRegistry.active() ?: return 200
        val voiceDrives = active.routesToPlayers &&
            System.nanoTime() - lastVoiceFrameNanos <= VOICE_STALL_NANOS
        if (!voiceDrives) return 200
        if (localChannels() == 2) return 20
        return when (active.id) {
            "voicechat" -> 100
            "plasmo" -> 40
            else -> 0
        }
    }

    // Loudness of all bands from [delayMs] ago, so the HUD follows the audio that is heard now
    // and not the audio that was just mixed. Returns zeros when no audio arrived at that time.
    fun delayedBandLevels(delayMs: Int): FloatArray {
        if (delayMs <= 0) return FloatArray(EQUALIZER_BANDS) { audioLevel(it) }
        val now = System.nanoTime()
        if (now - newestLevelNanos > LEVEL_STOP_NANOS) return FloatArray(EQUALIZER_BANDS)
        val target = now - delayMs * 1_000_000L
        val sample = synchronized(levelHistory) {
            levelHistory.lastOrNull { it.atNanos <= target }
        } ?: return FloatArray(EQUALIZER_BANDS)
        if (target - sample.atNanos > LEVEL_GAP_NANOS) return FloatArray(EQUALIZER_BANDS)
        return sample.levels
    }

    // True once for each sound that reached its natural end. Cleared when a sound is stopped.
    fun consumeFinished(id: Int): Boolean = finishedSounds.remove(id)

    // Splits the mixed audio into 4 frequency bands with simple one-pole filters and stores the
    // loudness of each band, so the bars follow the sound and not only its total volume.
    private fun updateLevel(master: ShortArray, channels: Int) {
        val frames = master.size / channels
        if (frames == 0) return
        val sums = DoubleArray(EQUALIZER_BANDS)
        for (f in 0 until frames) {
            var x = 0f
            for (c in 0 until channels) x += master[f * channels + c] / 32768f
            x /= channels
            filterLow += (x - filterLow) * FILTER_LOW
            filterMid += (x - filterMid) * FILTER_MID
            filterHigh += (x - filterHigh) * FILTER_HIGH
            val bass = filterLow
            val lowMid = filterMid - filterLow
            val highMid = filterHigh - filterMid
            val treble = x - filterHigh
            sums[0] += bass * bass
            sums[1] += lowMid * lowMid
            sums[2] += highMid * highMid
            sums[3] += treble * treble
        }
        val next = FloatArray(EQUALIZER_BANDS)
        for (i in 0 until EQUALIZER_BANDS) {
            val rms = sqrt(sums[i] / frames)
            val target = sqrt(rms * BAND_GAIN[i] * localVolume * 7.0).coerceIn(0.0, 1.0).toFloat()
            val previous = audioLevel(i)
            val rate = if (target > previous) 0.7f else 0.3f
            next[i] = previous + (target - previous) * rate
        }
        bandLevels = next
        val now = System.nanoTime()
        outputLevelAtNanos = now
        newestLevelNanos = now
        synchronized(levelHistory) {
            levelHistory.addLast(LevelSample(now, next))
            while (levelHistory.isNotEmpty() && now - levelHistory.first().atNanos > LEVEL_HISTORY_NANOS) {
                levelHistory.removeFirst()
            }
        }
    }

    private fun scale(samples: ShortArray, volume: Float): ShortArray {
        if (volume == 1f) return samples
        val out = ShortArray(samples.size)
        for (i in samples.indices) {
            out[i] = (samples[i] * volume).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun playbackActive(): Boolean {
        val backend = VoiceBackendRegistry.active() ?: return false
        if (backend.isDisabled() || (backend.isMicMuted() && !SoundboardConfig.data.playWhileMuted)) {
            if (activeSounds.isNotEmpty()) stopAndClear()
            return false
        }

        // Checks if playback no songs are playing OR its paused
        // If its both, disable pause (no songs to play)

        if (activeSounds.isEmpty() || playbackPaused) {
            if (activeSounds.isEmpty() && playbackPaused) playbackPaused = false
            return false
        }
        return true
    }

    // Returns True if there are no sounds active (Does not count paused sounds)
    fun activeSoundsEmpty(): Boolean {
        return activeSounds.isEmpty()
    }

    fun cyclePlaySound(sound: SoundData) {
        if (isPlaying(sound)) stop(sound)
        else playFile(sound)
    }

    fun playFile(soundData: SoundData) {
        // A connected voice chat, or the local-only fallback when none is installed or connected.
        val backend = VoiceBackendRegistry.active()
        if (backend == null) {
            ToastRenderer.showText(Component.literal("No audio output available!").withStyle(ChatFormatting.RED), 1500)
            return
        }
        if (backend.isMicMuted() && !SoundboardConfig.data.playWhileMuted) {
            ToastRenderer.showText(Component.literal("Cannot play soundboard while muted!").withStyle(ChatFormatting.RED), 1500)
            return
        }
        if (SoundboardConfig.data.playOnlyOne && activeSounds.isNotEmpty()) {
            stopAndClear()
            playbackPaused = false
        }

        if (activeSounds.isEmpty()) resetResamplers()
        finishedSounds.remove(soundData.id)

        val channels = localChannels()
        val sound = PlayingSound(soundData, channels)
        activeSounds.add(sound)

        soundData.playCount++

        val file = File(soundData.filePath)

        CompletableFuture.runAsync {
            try {
                if (audioDecoder == AudioDecoder.JLAYER || (audioDecoder == AudioDecoder.AUTOMATIC && shouldStream(file))) {
                    sound.streamLoop(file)
                } else {
                    val pcm = decodeViaBackend(file, channels)
                    if (pcm != null && pcm.isNotEmpty()) sound.setSamples(pcm)
                    else sound.streamLoop(file)
                }
            } catch (e: Exception) {
                activeSounds.remove(sound)
                e.printStackTrace()
            }
        }
    }

    // Reads the first frame header to estimate duration and decide whether to stream.
    private fun shouldStream(file: File): Boolean {
        return try {
            BufferedInputStream(Files.newInputStream(file.toPath())).use { bis ->
                val bs = Bitstream(bis)
                val header = bs.readFrame() ?: return true
                val bitrate = header.bitrate()
                bs.closeFrame()
                if (bitrate <= 0) return true
                (file.length() * 8.0 / bitrate).toInt() > STREAMING_THRESHOLD_SECONDS
            }
        } catch (_: Exception) { true }
    }

    // Exact length of a stream in 48 kHz samples: walks the frames without decoding any audio.
    private fun measureSamples(file: File): Int =
        BufferedInputStream(Files.newInputStream(file.toPath()), 65536).use { input ->
            val bitstream = Bitstream(input)
            var ms = 0.0
            while (true) {
                val header = bitstream.readFrame() ?: break
                ms += header.ms_per_frame()
                bitstream.closeFrame()
            }
            (ms / 1000.0 * SAMPLE_RATE).toInt()
        }

    // Asks any registered backend for a fast decode; null means "use JLayer instead".
    private fun decodeViaBackend(file: File, channels: Int): ShortArray? =
        VoiceBackendRegistry.all().firstNotNullOfOrNull { backend ->
            runCatching { backend.decodeMp3(file, channels) }.getOrNull()
        }

    fun isPlaying(sound: SoundData): Boolean =
        activeSounds.any { it.sound == sound && it.playbackState != PlaybackState.STOPPED }

    fun isPlaying(id: Int): Boolean =
        activeSounds.any { it.sound.id == id && it.playbackState != PlaybackState.STOPPED }

    fun stop(sound: SoundData) {
        activeSounds.filter { it.sound == sound }.forEach { it.stop() }
        activeSounds.removeIf { it.sound == sound }
        finishedSounds.remove(sound.id)
    }

    fun stopAll() {
        activeSounds.forEach { it.stop() }
        activeSounds.clear()
        finishedSounds.clear()
        clearLocalFrames()
        resetResamplers()
    }

    private fun stopAndClear() {
        activeSounds.forEach { it.stop() }
        activeSounds.clear()
        finishedSounds.clear()
        clearLocalFrames()
    }

    // PlayingSound: represents one active sound.
    //
    // Short files: the full PCM array is stored in `samples`, read by a cursor.
    // Long files:  a background decode thread fills a ring buffer; the mixer
    //              reads it in bulk via mixInto().
    private class PlayingSound(val sound: SoundData, private val channels: Int) {
        val id = sound.id

        // Short-file state
        private var samples: ShortArray = ShortArray(0)
        private var cursor = 0

        // Ring buffer with power-of-two capacity for fast index masking. Holds interleaved
        // samples, so stereo needs twice as much room.
        private val ringCapacity = nextPow2((STREAM_BUFFER_SAMPLES + FRAME_SIZE * 2) * channels)
        private val ring = ShortArray(ringCapacity)
        private val ringMask = ringCapacity - 1
        private val frameBytes = FRAME_SIZE * channels
        private val secondBytes = SAMPLE_RATE * channels

        // Logical heads in range 0..2*ringCapacity to distinguish full vs empty.
        // writeHead: decode thread only. readHead: audio thread only.
        @Volatile private var writeHead = 0
        @Volatile private var readHead  = 0

        @Volatile private var decodeFinished = false
        @Volatile private var estimatedTotalSamples = 0
        @Volatile private var exactTotalSamples = 0
        private var samplesConsumed = 0  // audio thread only — no lock needed

        private val streamLock = ReentrantLock()
        private val bufferHasSpace = streamLock.newCondition()

        // Written by the audio thread to request a seek.
        @Volatile private var pendingSeekSample = -1L

        private var sourceSampleRate = 44100
        private var sourceChannels   = 2

        private var resampler: ChannelResampler? = null

        private var isStreaming = false

        // Picks up the loop flag set earlier this session, if any.
        var repeat = SoundboardSession.isLooping(sound.id)

        @Volatile var playbackState: PlaybackState = PlaybackState.LOADING
            private set

        // Stores fully decoded PCM for short files and transitions to PLAYING.
        fun setSamples(data: ShortArray) {
            samples = data
            playbackState = PlaybackState.PLAYING
        }

        // Outer decode loop — runs streamDecode repeatedly to handle seeks and repeats.
        // Called directly on the CompletableFuture thread from playFile().
        fun streamLoop(file: File) {
            isStreaming = true
            // Runs beside the decoding, so playback starts without waiting for it.
            CompletableFuture.runAsync { runCatching { exactTotalSamples = measureSamples(file) } }
            var startAt = 0L
            while (!Thread.currentThread().isInterrupted) {
                streamDecode(file, startAt)

                if (playbackState == PlaybackState.STOPPED) break

                // Wait for a seek/repeat request or a stop signal.
                streamLock.withLock {
                    while (pendingSeekSample < 0L && playbackState != PlaybackState.STOPPED) {
                        bufferHasSpace.await()
                    }
                }

                if (playbackState == PlaybackState.STOPPED) break

                startAt = pendingSeekSample.coerceAtLeast(0L)
                pendingSeekSample = -1L
            }
        }

        // Decodes the file from startAtSample (in 48 kHz output samples) to EOF,
        // or returns early if a seek is posted or playback is stopped.
        private fun streamDecode(file: File, startAtSample: Long) {
            try {
                BufferedInputStream(Files.newInputStream(file.toPath()), 65536).use { bis ->
                    val bitstream = Bitstream(bis)
                    val decoder = Decoder()

                    val firstHeader = bitstream.readFrame() ?: run {
                        decodeFinished = true // Stops sound if corrupted file
                        playbackState = PlaybackState.STOPPED
                        return
                    }

                    sourceSampleRate = firstHeader.frequency()
                    sourceChannels = if (firstHeader.mode() == Header.SINGLE_CHANNEL) 1 else 2
                    val resampleRatio = sourceSampleRate.toDouble() / SAMPLE_RATE
                    resampler = if (sourceSampleRate == SAMPLE_RATE) null
                        else ChannelResampler(sourceSampleRate, SAMPLE_RATE, channels)

                    // total_ms() accounts for ID3 tag overhead and gives an accurate duration.
                    val durationMs = firstHeader.total_ms(file.length().toInt())
                    if (durationMs > 0) estimatedTotalSamples = (durationMs / 1000.0 * SAMPLE_RATE).toInt()

                    val samplesPerFrame = when {
                        firstHeader.layer() == 1 -> 384L
                        firstHeader.layer() == 3 && firstHeader.version() != Header.MPEG1 -> 576L
                        else -> 1152L
                    }
                    val skipSourceSamples = (startAtSample * resampleRatio).toLong()

                    // Fast-skip whole frames without decoding them.
                    var skipped = 0L
                    var currentHeader: Header? = firstHeader
                    while (currentHeader != null && skipped + samplesPerFrame <= skipSourceSamples) {
                        bitstream.closeFrame()
                        skipped += samplesPerFrame
                        currentHeader = bitstream.readFrame()
                    }

                    // Decode the landing frame and trim the samples before the seek point.
                    if (currentHeader != null) {
                        val output = decoder.decodeFrame(currentHeader, bitstream) as SampleBuffer
                        val trim = (skipSourceSamples - skipped).toInt().coerceAtLeast(0)
                        pushPcmOutput(output, sourceChannels, trimStart = trim)
                        bitstream.closeFrame()
                    }

                    if (playbackState == PlaybackState.LOADING && ringReadable() >= frameBytes) {
                        playbackState = PlaybackState.PLAYING
                    }

                    // Main decode loop — exits on EOF, seek request, or stop.
                    while (!Thread.currentThread().isInterrupted) {
                        if (playbackState == PlaybackState.STOPPED) return
                        if (pendingSeekSample >= 0L) return

                        if (ringWritable() < secondBytes) {
                            streamLock.withLock {
                                while (ringWritable() < secondBytes &&
                                    playbackState != PlaybackState.STOPPED &&
                                    pendingSeekSample < 0L
                                ) {
                                    bufferHasSpace.await()
                                }
                            }
                            continue
                        }

                        val header = bitstream.readFrame() ?: break
                        val output = decoder.decodeFrame(header, bitstream) as SampleBuffer
                        pushPcmOutput(output, sourceChannels)
                        bitstream.closeFrame()

                        if (playbackState == PlaybackState.LOADING && ringReadable() >= frameBytes) {
                            playbackState = PlaybackState.PLAYING
                        }
                    }

                    decodeFinished = true
                    if (playbackState == PlaybackState.LOADING) playbackState = PlaybackState.PLAYING
                }
            } catch (e: BitstreamException) {
                decodeFinished = true
                if (playbackState == PlaybackState.LOADING) playbackState = PlaybackState.PLAYING
            } catch (e: Exception) {
                e.printStackTrace()
                decodeFinished = true
                playbackState = PlaybackState.STOPPED
            }
        }

        // Converts a decoded JLayer SampleBuffer to the playback layout (mono or stereo) at 48 kHz
        // and writes it to the ring. trimStart skips that many source frames from the front
        // (used for seek landing frames).
        private fun pushPcmOutput(output: SampleBuffer, sourceChannels: Int, trimStart: Int = 0) {
            val frames = output.bufferLength / sourceChannels
            val converted = convertChannels(output.buffer, sourceChannels, channels, frames, trimStart)
            if (converted.isEmpty()) return

            val resampled = resampler?.process(converted) ?: converted
            if (resampled.isEmpty()) return

            var written = 0
            while (written < resampled.size) {
                if (pendingSeekSample >= 0L || playbackState == PlaybackState.STOPPED) return
                val space = ringWritable()
                if (space == 0) { Thread.sleep(1); continue }
                val n = min(space, resampled.size - written)
                for (i in 0 until n)
                    ring[(writeHead + i) and ringMask] = resampled[written + i]
                writeHead = (writeHead + n) and (ringCapacity * 2 - 1)
                written += n
            }
        }

        // Returns how many samples are available to read from the ring.
        private fun ringReadable(): Int {
            val w = writeHead; val r = readHead
            return if (w >= r) w - r else (ringCapacity * 2 - r) + w
        }

        // Returns how many samples can still be written before the ring is full.
        private fun ringWritable(): Int = ringCapacity - ringReadable()

        // Wakes the decode thread once the ring has room for another second, which is exactly what
        // it waits for. Called once per mixed frame, not once per sample.
        private fun signalSpace() {
            if (ringWritable() >= secondBytes && streamLock.tryLock()) {
                try { bufferHasSpace.signal() } finally { streamLock.unlock() }
            }
        }

        // Total frame count (48 kHz frames; one frame is 1 mono or 2 stereo samples).
        // Streams use the total_ms() estimate until the exact length is measured.
        val totalSamples: Int get() = when {
            !isStreaming -> samples.size / channels
            exactTotalSamples > 0 -> exactTotalSamples
            else -> estimatedTotalSamples
        }

        // Playback progress as a 0.0–1.0 fraction.
        val progress: Double get() = if (isStreaming) {
            if (totalSamples <= 0) 0.0 else (samplesConsumed.toDouble() / totalSamples).coerceAtMost(1.0)
        } else {
            if (samples.isEmpty()) 0.0 else cursor.toDouble() / samples.size
        }

        // True when there is no more audio to read. For streams, waits for the ring to drain too.
        val isFinished: Boolean get() =
            if (isStreaming) decodeFinished && ringReadable() == 0
            else playbackState == PlaybackState.PLAYING && cursor >= samples.size

        // Adds up to acc.size samples of this sound into [acc]. Adds nothing while the ring is empty
        // (a seek in progress), so the mixer stays silent.
        fun mixInto(acc: IntArray) {
            if (isStreaming) {
                val n = min(acc.size, ringReadable())
                var r = readHead
                for (i in 0 until n) {
                    acc[i] += ring[r and ringMask]
                    r++
                }
                readHead = r and (ringCapacity * 2 - 1)
                samplesConsumed += n / channels
                signalSpace()
            } else {
                val n = min(acc.size, samples.size - cursor)
                for (i in 0 until n) acc[i] += samples[cursor + i]
                cursor += n
            }
        }

        // Jumps playback to the given fraction. For streams: resets the ring, posts a seek
        // request, and sets state to LOADING so the mixer stays silent until the buffer refills.
        fun seekTo(fraction: Double) {
            if (!isStreaming) {
                val frames = samples.size / channels
                cursor = (fraction * frames).toInt().coerceIn(0, frames) * channels
                return
            }
            val total = totalSamples
            if (total <= 0) return

            val target = (fraction * total).toLong().coerceIn(0, total.toLong())

            streamLock.withLock {
                playbackState = PlaybackState.LOADING
                decodeFinished = false
                writeHead = 0
                readHead  = 0
                samplesConsumed = target.toInt()
                pendingSeekSample = target
                bufferHasSpace.signalAll()
            }
        }

        // Restarts playback from the beginning. Called from the audio thread so must not block.
        fun repeatSound() {
            if (isStreaming) {
                streamLock.withLock {
                    playbackState = PlaybackState.LOADING
                    decodeFinished = false
                    writeHead = 0
                    readHead  = 0
                    samplesConsumed = 0
                    pendingSeekSample = 0L
                    bufferHasSpace.signalAll()
                }
            } else {
                cursor = 0
            }
        }

        // Signals the decode thread to exit cleanly.
        fun stop() {
            streamLock.withLock {
                playbackState = PlaybackState.STOPPED
                bufferHasSpace.signalAll()
            }
        }
    }

    // Returns the smallest power of two >= n.
    private fun nextPow2(n: Int): Int {
        var v = n - 1
        v = v or (v ushr 1); v = v or (v ushr 2); v = v or (v ushr 4)
        v = v or (v ushr 8); v = v or (v ushr 16)
        return v + 1
    }
}

enum class AudioDecoder(val displayName: String) {
    AUTOMATIC("Automatic"),
    SIMPLE_VOICECHAT("Simple Voicechat Decoder"),
    JLAYER("JLayer")
}

enum class PlaybackState { LOADING, PLAYING, STOPPED }