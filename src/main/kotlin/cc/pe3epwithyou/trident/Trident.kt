package cc.pe3epwithyou.trident

import cc.pe3epwithyou.trident.client.TridentCommand
import cc.pe3epwithyou.trident.client.events.FishingSpotEvents
import cc.pe3epwithyou.trident.client.events.QuestingEvents
import cc.pe3epwithyou.trident.client.listeners.ChatEventListener
import cc.pe3epwithyou.trident.client.listeners.FishingSpotListener
import cc.pe3epwithyou.trident.client.listeners.KillChatListener
import cc.pe3epwithyou.trident.client.listeners.registerScreenEvents
import cc.pe3epwithyou.trident.config.Config
import cc.pe3epwithyou.trident.feature.chat.ChatControllerManager
import cc.pe3epwithyou.trident.feature.chat.chatroom.Chatrooms
import cc.pe3epwithyou.trident.feature.crafting.CraftingNotifications
import cc.pe3epwithyou.trident.feature.crafting.NotificationLifecycle
import cc.pe3epwithyou.trident.feature.debug.TridentDebugEntry
import cc.pe3epwithyou.trident.feature.discord.ActivityManager
import cc.pe3epwithyou.trident.feature.discord.IPCManager
import cc.pe3epwithyou.trident.feature.disguise.Disguise
import cc.pe3epwithyou.trident.feature.dojo.DojoListener
import cc.pe3epwithyou.trident.feature.dojo.DojoTickCounter
import cc.pe3epwithyou.trident.feature.doll.Doll
import cc.pe3epwithyou.trident.feature.exchange.ExchangeHandler
import cc.pe3epwithyou.trident.feature.fishing.OverclockClock
import cc.pe3epwithyou.trident.feature.fishing.listeners.ResearchListeners
import cc.pe3epwithyou.trident.feature.fishing.listeners.SuppliesListeners
import cc.pe3epwithyou.trident.feature.fishing.listeners.WayfinderListeners
import cc.pe3epwithyou.trident.feature.killfeed.KillfeedLifecycle
import cc.pe3epwithyou.trident.feature.meter.MeterTracker
import cc.pe3epwithyou.trident.feature.questing.QuestListener
import cc.pe3epwithyou.trident.feature.questing.QuestStorage
import cc.pe3epwithyou.trident.feature.questing.lock.QuestLock
import cc.pe3epwithyou.trident.feature.survivor.SurvivorManager
import cc.pe3epwithyou.trident.interfaces.DialogCollection
import cc.pe3epwithyou.trident.interfaces.hotbar.HotbarDecorationManager
import cc.pe3epwithyou.trident.mixin.accessors.DebugScreenEntriesAccessor
import cc.pe3epwithyou.trident.modrinth.UpdateChecker
import cc.pe3epwithyou.trident.state.Game
import cc.pe3epwithyou.trident.state.MCCIState
import cc.pe3epwithyou.trident.state.PlayerState
import cc.pe3epwithyou.trident.state.PlayerStateIO
import cc.pe3epwithyou.trident.utils.DelayedAction
import cc.pe3epwithyou.trident.utils.Logger
import cc.pe3epwithyou.trident.utils.Resources
import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import org.slf4j.LoggerFactory

class Trident : ModInitializer {
    companion object {
        val LOGGER: org.slf4j.Logger = LoggerFactory.getLogger(this.toString())
        lateinit var settingsKeymapping: KeyMapping
        val keymappingCategory: KeyMapping.Category = KeyMapping.Category.register(
            Resources.trident("keys")
        )
        var refreshDialogsKeymapping: KeyMapping? = null
        var playerState = PlayerState()
        var hasFailedToLoadConfig: Boolean = false

        val tridentDebugEntry = Resources.trident("debug_tab")
    }

    override fun onInitialize() {
        Logger.info("Initializing Trident...")
        Config.init()
        UpdateChecker.init()
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            TridentCommand.registerCommands(dispatcher)
        }

        // Add Debug Screen
        val entries = DebugScreenEntriesAccessor.getEntries()
        entries[tridentDebugEntry] = TridentDebugEntry()

        settingsKeymapping = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.trident.config",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_U,
                keymappingCategory
            )
        )

        if (Config.Debug.developerMode) {
            refreshDialogsKeymapping = KeyMappingHelper.registerKeyMapping(
                KeyMapping(
                    "key.trident.refresh_dialogs",
                    InputConstants.Type.KEYBOARD,
                    InputConstants.KEY_K,
                    keymappingCategory
                )
            )
        }

        /* Convert deprecated config entries to their new counterpart */
        Config.convertDeprecated()

        registerScreenEvents()
        ChatEventListener.register()
        KillChatListener.register()
        KillfeedLifecycle.register()
        DelayedAction.init()
        QuestListener.register()
        OverclockClock.register()
        ChatControllerManager.register()
        NotificationLifecycle.register()
        SuppliesListeners.register()
        WayfinderListeners.register()
        ResearchListeners.register()
        ExchangeHandler.register()
        ActivityManager.Arena.register()
        Doll.register()
        CraftingNotifications.register()
        Disguise.register()
        QuestLock.register()
        Chatrooms.register()
        HotbarDecorationManager.register()
        MeterTracker.register()
        DojoTickCounter.register()
        DojoListener.register()
        SurvivorManager.register()

//        Register keybinding
        ClientTickEvents.END_CLIENT_TICK.register(ClientTickEvents.EndTick { client: Minecraft ->
            if (!MCCIState.isOnIsland()) return@EndTick
            if (client.player == null) return@EndTick
            if (settingsKeymapping.consumeClick()) {
                client.gui.setScreen(Config.getScreen(client.gui.screen()))
            }
            if (refreshDialogsKeymapping?.consumeClick() ?: false) {
                DialogCollection.refreshOpenedDialogs()
                Logger.sendMessage("Refreshed active dialogs")
            }
        })

        ClientTickEvents.END_CLIENT_TICK.register {
            if (!MCCIState.isOnIsland()) return@register
            if (MCCIState.game != Game.FISHING) return@register
            FishingSpotListener.handle()
        }

//        Register Questing events
        QuestingEvents.INCREMENT_ACTIVE.register {
            QuestStorage.applyIncrement(it)
        }

        FishingSpotEvents.CAST.register {
            Logger.debugLog("Cast into $it")
        }

        try {
            DialogCollection.loadAllDialogs()
            playerState = PlayerStateIO.load()
        } catch (e: Exception) {
            hasFailedToLoadConfig = true
            Logger.error("FATAL ERROR OCCURRED WHEN LOADING PLAYERSTATE", e)
        }

        ClientLifecycleEvents.CLIENT_STOPPING.register { onShutdownClient() }
    }


    private fun onShutdownClient() {
        IPCManager.stop()
        try {
            if (!hasFailedToLoadConfig) PlayerStateIO.save()
        } catch (e: Exception) {
            Logger.error("Failed to save data on shutdown: ${e.message}")
        }
    }
}
