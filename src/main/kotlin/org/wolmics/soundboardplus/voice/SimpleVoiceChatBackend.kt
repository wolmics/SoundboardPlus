package org.wolmics.soundboardplus.voice

import de.maxhenkel.voicechat.api.VoicechatApi
import de.maxhenkel.voicechat.api.VoicechatClientApi
import de.maxhenkel.voicechat.api.audiochannel.ClientStaticAudioChannel
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent
import de.maxhenkel.voicechat.api.events.MergeClientSoundEvent
import org.wolmics.soundboardplus.SoundboardAudioSystem
import java.io.BufferedInputStream
import java.io.File
import java.nio.file.Files
import java.util.UUID


class SimpleVoiceChatBackend : VoiceBackend {

    override val id = "voicechat"
    override val name = "Simple Voice Chat"
    override val priority = 20
    override val routesToPlayers = true

    private var api: VoicechatApi? = null

    @Volatile
    private var clientApi: VoicechatClientApi? = null

    @Volatile
    private var localChannel: ClientStaticAudioChannel? = null

    // Called once by the voicechat plugin, on mod init (SoundboardPlugin).
    fun initialize(api: VoicechatApi) {
        this.api = api
    }

    // On connect: registers a volume category and creates the local playback channel.
    // On disconnect: stops all sounds and clears references.
    fun onClientConnection(event: ClientVoicechatConnectionEvent) {
        if (!event.isConnected) {
            SoundboardAudioSystem.stopAll()
            clientApi = null
            localChannel = null
            return
        }

        val client = event.voicechat
        val category = client.volumeCategoryBuilder()
            .setId("soundboard")
            .setName("Soundboard")
            .build()
        client.registerClientVolumeCategory(category)
        localChannel = client.createStaticAudioChannel(UUID.randomUUID())?.also { it.category = category.id }
        clientApi = client
    }

    override fun isConnected(): Boolean = clientApi != null

    override fun isMicMuted(): Boolean = clientApi?.isMuted ?: false

    override fun isDisabled(): Boolean = clientApi?.isDisabled ?: false

    // Called every outgoing voice frame by the voice chat engine.
    fun onMergeSound(event: MergeClientSoundEvent) {
        val frame = SoundboardAudioSystem.mixFrame(this, SoundboardAudioSystem.FRAME_SIZE) ?: return

        frame.player?.let { event.mergeAudio(it) }
        // Only mono local audio goes through Simple Voice Chat. In stereo mode the local
        // stereo mix is played by LocalVoiceBackend instead.
        if (frame.localChannels == 1) frame.local.let { localChannel?.play(it) }
    }

    // Fast path for short files: decode the whole MP3 with the voice chat's decoder.
    override fun decodeMp3(file: File, outputChannels: Int): ShortArray? {
        val currentApi = api ?: return null
        return try {
            BufferedInputStream(Files.newInputStream(file.toPath())).use { stream ->
                val decoder = currentApi.createMp3Decoder(stream) ?: return null
                val raw = decoder.decode()
                val format = decoder.audioFormat
                val sourceChannels = format.channels.coerceAtLeast(1)
                val frames = raw.size / sourceChannels
                val converted = convertChannels(raw, sourceChannels, outputChannels, frames)
                val rate = format.sampleRate.toInt()
                if (rate == SoundboardAudioSystem.SAMPLE_RATE) converted
                else ChannelResampler(rate, SoundboardAudioSystem.SAMPLE_RATE, outputChannels).process(converted)
            }
        } catch (e: Exception) {
            System.err.println("Error decoding ${file.name}: ${e.message}")
            null
        }
    }
}