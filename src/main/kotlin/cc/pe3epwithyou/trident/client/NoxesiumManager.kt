package cc.pe3epwithyou.trident.client

import cc.pe3epwithyou.trident.client.listeners.ChatEventListener
import cc.pe3epwithyou.trident.client.listeners.KillChatListener
import cc.pe3epwithyou.trident.config.Config
import cc.pe3epwithyou.trident.feature.discord.ActivityManager
import cc.pe3epwithyou.trident.feature.dojo.DojoInterface
import cc.pe3epwithyou.trident.feature.friends.FriendsInServer
import cc.pe3epwithyou.trident.feature.killfeed.KillfeedLifecycle
import cc.pe3epwithyou.trident.feature.meter.MeterTracker
import cc.pe3epwithyou.trident.feature.questing.GameQuests
import cc.pe3epwithyou.trident.feature.questing.IncrementContext
import cc.pe3epwithyou.trident.feature.questing.QuestStorage
import cc.pe3epwithyou.trident.feature.survivor.SurvivorInterface
import cc.pe3epwithyou.trident.feature.survivor.SurvivorManager
import cc.pe3epwithyou.trident.interfaces.DialogCollection
import cc.pe3epwithyou.trident.interfaces.fishing.SuppliesDialog
import cc.pe3epwithyou.trident.interfaces.fishing.WayfinderDialog
import cc.pe3epwithyou.trident.interfaces.killfeed.KillFeedDialog
import cc.pe3epwithyou.trident.interfaces.questing.QuestingDialog
import cc.pe3epwithyou.trident.state.ClimateType
import cc.pe3epwithyou.trident.state.Game
import cc.pe3epwithyou.trident.state.MCCIState
import cc.pe3epwithyou.trident.state.fishing.AugmentTrigger
import cc.pe3epwithyou.trident.utils.Logger
import cc.pe3epwithyou.trident.utils.ScoreboardUtils
import com.noxcrew.noxesium.core.fabric.feature.sprite.SkullSprite
import com.noxcrew.noxesium.core.mcc.ClientboundMccGameStatePacket
import com.noxcrew.noxesium.core.mcc.ClientboundMccServerPacket
import com.noxcrew.noxesium.core.mcc.ClientboundMccStatisticPacket
import com.noxcrew.noxesium.core.mcc.MccPackets
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import java.util.*


object NoxesiumManager {
    fun skullComponent(
        uuid: UUID, advance: Int = 0, ascent: Int = 0, scale: Float = 1.0F, hat: Boolean = true
    ): MutableComponent {
        return Component.`object`(
            SkullSprite(
                Optional.of(uuid), Optional.empty(), advance, ascent, scale, hat
            )
        )
    }

    fun skullComponent(
        texture: String, advance: Int = 0, ascent: Int = 0, scale: Float = 1.0F, hat: Boolean = true
    ): MutableComponent {
        return Component.`object`(
            SkullSprite(
                Optional.empty(), Optional.of(texture), advance, ascent, scale, hat
            )
        )
    }

    fun updateGameDialogs(currentGame: Game, isPlobby: Boolean, types: List<String>) {
        DialogCollection.clear()
        KillfeedLifecycle.clearKills()

        if (currentGame == Game.FISHING && Config.Fishing.suppliesModule) {
            val k = "supplies"
            DialogCollection.open(k, SuppliesDialog(10, 10, k))
        }
        if (currentGame == Game.FISHING && Config.Fishing.wayfinderModule) {
            val k = "wayfinder"
            DialogCollection.open(k, WayfinderDialog(10, 10, k))
        }
        if (KillChatListener.killfeedGames.contains(currentGame) && Config.KillFeed.enabled) {
            val k = "killfeed"
            DialogCollection.open(k, KillFeedDialog(10, 10, k))
        }
        if (currentGame != Game.FISHING) {
            // Set before any early return, so a dialog opened later (e.g. via /trident open) isn't stale
            val game = if (currentGame == Game.HUB) MCCIState.lobbyGame else currentGame
            QuestingDialog.currentGame = game

            if (!Config.Questing.enabled) return
            val k = "questing"
            if (isPlobby) {
                DialogCollection.close(k)
                return
            }
            if (QuestStorage.getActiveQuests(currentGame)
                    .isEmpty() && Config.Questing.hideIfNoQuests
            ) {
                DialogCollection.close(k)
                return
            }

            if ("lobby" in types && !Config.Questing.showInLobby) return
            if (game == Game.HUB) return
            DialogCollection.open(k, QuestingDialog(10, 10, k))
            DialogCollection.refreshDialog(k)
        }
    }

    private fun removeKillsIfNeeded(packet: ClientboundMccGameStatePacket) {
        if (MCCIState.game !in KillChatListener.killfeedGames) return
        KillChatListener.resetStreaks()
        if (Config.KillFeed.enabled && Config.KillFeed.clearAfterRound) {
            if (packet.phaseType == "intermission" && (packet.stage == "countdownphase" || packet.stage == "preparationphase")) {
                KillfeedLifecycle.clearKills()
            }
        }
    }


    fun registerListeners() {
        MccPackets.CLIENTBOUND_MCC_SERVER.addListener(
            this,
            ClientboundMccServerPacket::class.java
        ) { _, packet, _ ->
            if (!MCCIState.isOnIsland()) return@addListener
            val server = packet.server
            val types = packet.types
            MCCIState.gameTypes = types
            MCCIState.currentServer = server
            MCCIState.gameState = null

            SurvivorManager.clear()
            DojoInterface.onRunEnded()
            val currentGame = getCurrentGame(server, types)
            MCCIState.isPlobbyGame = "session" in types
            if (currentGame == Game.HUB) {
                MCCIState.lobbyGame = parseGameString(types.getOrNull(2) ?: "lobby")
                Logger.debugLog("Current lobbygame: ${MCCIState.lobbyGame.title}")
            }
            updateGameDialogs(currentGame, MCCIState.isPlobbyGame, types)
            FriendsInServer.request()

            if (currentGame in KillChatListener.killfeedGames) {
                KillfeedLifecycle.clearKills()
            }
            if (currentGame != MCCIState.game) {
                MCCIState.game = currentGame
                Logger.debugLog("Current game: ${MCCIState.game.title}")
            }

            ActivityManager.updateCurrentActivity()
            ScoreboardUtils.clearModifier()

            if (currentGame == Game.PARKOUR_WARRIOR_SURVIVOR) {
                ScoreboardUtils.setModifier(SurvivorInterface.modifier())
            }
        }

        MccPackets.CLIENTBOUND_MCC_GAME_STATE.addListener(
            this, ClientboundMccGameStatePacket::class.java
        ) { _, packet, _ ->
            if (!MCCIState.isOnIsland()) return@addListener
            MCCIState.gameState = packet
            removeKillsIfNeeded(packet)
            if (packet.stage == "inround" || packet.stage == "countdownphase" || packet.stage == "preparationphase" || packet.stage == "podiumphase" || packet.stage == "postgame") {
                ActivityManager.updateCurrentActivity()
            }
        }

        MccPackets.CLIENTBOUND_MCC_STATISTIC.addListener(
            this, ClientboundMccStatisticPacket::class.java
        ) { _, packet, _ ->
            if (!MCCIState.isOnIsland()) return@addListener
            handleQuests(packet.statistic, packet.value)
            handleFishCaught(packet.statistic, packet.value)
            if (packet.statistic == "total_xp_earned") MeterTracker.handleXP(packet.value)
        }
    }

    private fun handleQuests(stat: String, value: Int) {
        val currentGame = MCCIState.game
        if (currentGame == Game.HUB || currentGame == Game.FISHING) return
        try {
            val criteria = GameQuests.valueOf(currentGame.toString()).list
            criteria.filter { stat in it.statisticKeys }.forEach {
                val game = when (currentGame) {
                    Game.BATTLE_BOX_ARENA -> Game.BATTLE_BOX
                    Game.SKY_BATTLE_SOLO -> Game.SKY_BATTLE
                    else -> currentGame
                }
                val ctx = IncrementContext(
                    game, it, value, stat
                )
                QuestStorage.applyIncrement(ctx)
            }
            DialogCollection.refreshDialog("questing")
        } catch (e: Exception) {
            Logger.error("Something went wrong when handling quest for stat $stat: ${e.message}")
        }
    }

    private fun updateFishingState(island: String) {
        MCCIState.fishingState.isGrotto = island.contains("grotto", ignoreCase = true)
        MCCIState.fishingState.island = island

        ClimateType.entries.forEach {
            if (island.contains(it.prefix, ignoreCase = true)) {
                MCCIState.fishingState.climate.climateType = it
                return
            }
        }
    }

    private fun handleFishCaught(statistic: String, value: Int) {
        // Wayfinder
        if (statistic.startsWith("fishing_wayfinder_xp_")) {
            val wayfinderStatus = MCCIState.fishingState.climate.getCurrentWayfinderStatus()
            if (!wayfinderStatus.hasGrotto) {
                wayfinderStatus.data += value
                if (wayfinderStatus.data >= 2000) {
                    wayfinderStatus.hasGrotto = true
                    wayfinderStatus.grottoStability = 100
                }
            }

            DialogCollection.refreshDialog("wayfinder")
        }

        // Augments
        if (statistic.startsWith("fishing_catch_")) {
            ChatEventListener.triggeredAugments

            when (statistic) {
                "fishing_catch_caught_any" -> {
                    ChatEventListener.triggeredAugments.add(AugmentTrigger.ANYTHING)
                    if (MCCIState.fishingState.isGrotto) {
                        ChatEventListener.triggeredAugments.add(AugmentTrigger.ANYTHING_GROTTO)
                    }
                }
                "fishing_catch_caught_fish" -> ChatEventListener.triggeredAugments.add(AugmentTrigger.FISH)
                "fishing_catch_caught_spirit" -> ChatEventListener.triggeredAugments.add(AugmentTrigger.SPIRIT)
                "fishing_catch_caught_pearl" -> ChatEventListener.triggeredAugments.add(AugmentTrigger.PEARL)
                "fishing_catch_caught_treasure" -> ChatEventListener.triggeredAugments.add(AugmentTrigger.TREASURE)
            }

            DialogCollection.refreshDialog("supplies")
        }
    }


    private fun getCurrentGame(server: String, types: List<String>): Game {
        // Fishing
        if (server == "fishing") {
            val island = types.getOrNull(2) ?: "temperate_1"
            updateFishingState(island)
            return Game.FISHING
        }

        // Lobby servers
        if (server == "lobby") {
            return Game.HUB
        }

        // Dojo
        if (server == "dojo") {
            return Game.PARKOUR_WARRIOR_DOJO
        }

        // Games
        if (server == "game") {
            Game.entries.forEach { game ->
                game.types?.all { it in types }?.let { bool ->
                    if (!bool) return@forEach

                    // BB Arena edge case
                    if (game == Game.BATTLE_BOX_ARENA || game == Game.BATTLE_BOX) {
                        if ("arena" in types) {
                            return Game.BATTLE_BOX_ARENA
                        }
                        return Game.BATTLE_BOX
                    }

                    return game
                }
            }
        }

        return Game.HUB
    }


    private fun parseGameString(game: String): Game {
        return Game.entries.find { it.gameID == game } ?: Game.HUB
    }
}