package org.wolmics.soundboardplus

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.resources.Identifier
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.wolmics.soundboardplus.config.SoundboardConfig
import org.wolmics.soundboardplus.gui.SoundboardScreen
import org.wolmics.soundboardplus.util.KeyEventBus
import org.wolmics.soundboardplus.util.RadioHud
import org.wolmics.soundboardplus.util.ToastRenderer
import org.wolmics.soundboardplus.voice.LocalVoiceBackend
import org.wolmics.soundboardplus.voice.PlasmoVoiceBackend
import org.wolmics.soundboardplus.voice.VoiceBackendRegistry
import java.io.File
import java.util.concurrent.CompletableFuture

class SoundboardPlusClient : ClientModInitializer {

    companion object {

        const val MOD_ID = "soundboardplus"

        private val logger: Logger = LoggerFactory.getLogger(MOD_ID)

        val KEY_CATEGORY: KeyMapping.Category = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(MOD_ID, "main")
        )

        lateinit var OPEN_GUI_KEY: KeyMapping
        lateinit var PAUSE_PLAYBACK_KEY: KeyMapping

        val soundDir = File(FabricLoader.getInstance().gameDir.toFile(), "soundboard")
        val modDependencyDir = File(FabricLoader.getInstance().gameDir.toFile(), "soundboard-dependencies")
    }

    override fun onInitializeClient() {
        OPEN_GUI_KEY = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.$MOD_ID.open",
                InputConstants.KEY_J,
                KEY_CATEGORY
            )
        )
        PAUSE_PLAYBACK_KEY = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.$MOD_ID.pause",
                InputConstants.KEY_H,
                KEY_CATEGORY
            )
        )

        if (!soundDir.exists())
            soundDir.mkdirs()

        if (!modDependencyDir.exists())
            modDependencyDir.mkdirs()

        SoundboardConfig.load()

        VoiceBackendRegistry.register(LocalVoiceBackend)
        LocalVoiceBackend.start()

        // Plasmo Voice is optional too. Only initialized when the mod is installed.
        if (FabricLoader.getInstance().isModLoaded("plasmovoice")) {
            try {
                PlasmoVoiceBackend.install()
            } catch (t: Throwable) {
                System.err.println("[Soundboard+] Plasmo Voice support failed to load: ${t.message}")
            }
        }

        if (SoundboardConfig.data.autoUpdateDependencies) {
            logger.info("Scheduling the dependency update check")
            CompletableFuture.runAsync {
                try {
                    YtDlpManager().autoUpdateDependencies()
                } catch (t: Throwable) {
                    logger.error("Dependency update check crashed", t)
                }
            }
        } else {
            logger.info("Dependency update check disabled in the config")
        }

        // Path 1: normal gameplay, no GUI open
        HudElementRegistry.attachElementBefore(
            VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath(MOD_ID, "toast_hud")
        ) { graphics, _ -> ToastRenderer.extract(graphics) }

        // Small HUD overlay: drawn with the HUD, so menus blur it like the hotbar and chat.
        HudElementRegistry.attachElementBefore(
            VanillaHudElements.CHAT,
            Identifier.fromNamespaceAndPath(MOD_ID, "radio_hud")
        ) { graphics, _ -> RadioHud.render(graphics) }

        // Path 2: any GUI open, drawn after blur so it's unblurred and on top
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            ScreenEvents.afterExtract(screen).register { _, graphics, mouseX, mouseY, _ ->
                ToastRenderer.extract(graphics)
            }

            ScreenMouseEvents.beforeMouseClick(screen).register {screen, mouseButtonEvent -> ToastRenderer.mouseClicked(mouseButtonEvent.x, mouseButtonEvent.y) }

            // Drag and click the HUD widget in the chat window only. Other screens ignore the mouse for it.
            if (screen is ChatScreen) {
                ScreenMouseEvents.allowMouseClick(screen).register { s, click ->
                    !RadioHud.onMouseClick(click.x.toInt(), click.y.toInt(), s.width, s.height)
                }
                ScreenMouseEvents.allowMouseDrag(screen).register { s, click, _, _ ->
                    !RadioHud.onMouseDrag(click.x.toInt(), click.y.toInt(), s.width, s.height)
                }
                ScreenMouseEvents.allowMouseRelease(screen).register { _, _ ->
                    !RadioHud.onMouseRelease()
                }
                ScreenEvents.remove(screen).register { RadioHud.onMouseRelease() }
            }
        }

        ClientTickEvents.END_CLIENT_TICK.register { client: Minecraft ->
            if (client.player == null) return@register

            RadioHud.tick()

            if (OPEN_GUI_KEY.consumeClick()) {
                client.gui.setScreen(SoundboardScreen())
            }

            if (PAUSE_PLAYBACK_KEY.consumeClick()) {
                SoundboardAudioSystem.playbackPaused = !SoundboardAudioSystem.playbackPaused
            }

            KeyEventBus.handleSoundKeybinds(client)
        }

        ClientLifecycleEvents.CLIENT_STOPPING.register {
            LocalVoiceBackend.stop()
            SoundboardConfig.save()
        }
    }
}