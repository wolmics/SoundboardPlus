package org.wolmics.soundboardplus.integration

import de.maxhenkel.voicechat.api.VoicechatApi
import de.maxhenkel.voicechat.api.VoicechatPlugin
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent
import de.maxhenkel.voicechat.api.events.EventRegistration
import de.maxhenkel.voicechat.api.events.MergeClientSoundEvent
import org.wolmics.soundboardplus.SoundboardPlusClient
import org.wolmics.soundboardplus.voice.SimpleVoiceChatBackend
import org.wolmics.soundboardplus.voice.VoiceBackendRegistry

class SoundboardPlugin : VoicechatPlugin {

    private val backend = SimpleVoiceChatBackend()

    override fun getPluginId(): String = "${SoundboardPlusClient.MOD_ID}_plugin"

    override fun initialize(api: VoicechatApi) {
        backend.initialize(api)
        VoiceBackendRegistry.register(backend)
    }

    override fun registerEvents(registration: EventRegistration) {
        registration.registerEvent(ClientVoicechatConnectionEvent::class.java) { event ->
            backend.onClientConnection(event)
        }

        registration.registerEvent(MergeClientSoundEvent::class.java) { event ->
            backend.onMergeSound(event)
        }
    }

}