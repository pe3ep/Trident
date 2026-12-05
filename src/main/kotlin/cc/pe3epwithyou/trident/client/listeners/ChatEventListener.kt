package cc.pe3epwithyou.trident.client.listeners

import cc.pe3epwithyou.trident.config.Config
import cc.pe3epwithyou.trident.feature.chat.dmlock.ReplyLock
import cc.pe3epwithyou.trident.feature.discord.ActivityManager
import cc.pe3epwithyou.trident.feature.disguise.Disguise
import cc.pe3epwithyou.trident.feature.fishing.DepletedDisplay
import cc.pe3epwithyou.trident.feature.survivor.SurvivorManager
import cc.pe3epwithyou.trident.interfaces.DialogCollection
import cc.pe3epwithyou.trident.state.Game
import cc.pe3epwithyou.trident.state.MCCIState
import cc.pe3epwithyou.trident.state.fishing.AugmentTrigger
import cc.pe3epwithyou.trident.state.fishing.updateDurability
import cc.pe3epwithyou.trident.utils.*
import cc.pe3epwithyou.trident.utils.extensions.WindowExtensions.focusWindowIfInactive
import cc.pe3epwithyou.trident.utils.extensions.WindowExtensions.requestAttentionIfInactive
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.network.chat.Component
import kotlin.math.roundToLong

// TODO: Rewrite this listener to be much cleaner
object ChatEventListener {
    private var isSupplyPreserve = false
    private var triggerBait = true
    private var catchFinished = true
    var triggeredAugments: MutableList<AugmentTrigger> = mutableListOf()

    private fun isJunk(component: Component): Boolean = listOf(
        "Rusted Can", "Tangled Kelp", "Lost Shoe", "Royal Residue", "Forgotten Crown"
    ).any { component.string.contains(it) }

    // Regex matchers for fishing messages taken from the amazing Jamboree mod <3
    // https://github.com/JamesMCo/jamboree
    private fun Component.isIconMessage() =
        Regex("^\\s*. (Triggered|Special): .+").matches(this.string)

    private fun Component.isXPMessage() = Regex("^\\s*. You earned: .+").matches(this.string)
    private fun Component.isReceivedItem() = Regex("^\\(.\\) You receive: .+").matches(this.string)
    private fun Component.isDepletedSpot() =
        Regex("^\\[.] This spot is Depleted, so you can no longer fish here\\.").matches(this.string)

    private fun Component.isOutOfGrotto() =
        Regex("^\\[.] Your Grotto has become unstable, teleporting you back to safety\\.\\.\\.").matches(
            this.string
        )

    private fun Component.isStockReplenished() =
        Regex("^\\[.] Fishing Spot Stock replenished!").matches(this.string)

    fun register() {
        ClientReceiveMessageEvents.ALLOW_GAME.register allowMessage@{ message, _ ->
            if (!MCCIState.isOnIsland()) return@allowMessage true
            try {
                ActivityManager.Party.handleChatMessage(message)

                Disguise.handleChatMessage(message.string)

                Regex("""You've been (?:promoted|demoted) to (.+).""").find(message.string)?.let {
                    val rank = it.groups[1]?.value
                    ActivityManager.Arena.updateRank(rank)
                    ActivityManager.updateCurrentActivity()
                }

                Regex("""You are now in the .+ chat.""").find(message.string)?.let {
                    if (ReplyLock.getReplyLockUser() != null) {
                        ReplyLock.disableLock()
                        minecraft().gui.setScreen(minecraft().gui.screen())
                    }
                }

                // PKW messages
                if (MCCIState.game == Game.PARKOUR_WARRIOR_SURVIVOR) {
                    Regex("""^\[.] Game Started!""").matchEntire(message.string)?.let {
                        SurvivorManager.onGameStarted()
                    }

                    Regex("""^\[.] Leap (\d) ended! .+""").matchEntire(message.string)?.let {
                        if (Config.Games.autoFocus) {
                            minecraft().window.focusWindowIfInactive()
                        }
                        val leap = it.groups[1]?.value?.toIntOrNull() ?: return@let
                        val totalLeaps = SurvivorManager.getTotalLeaps()

                        DelayedAction.delayTicks(if (leap < (totalLeaps - 1)) 80L else 220L) {
                            SurvivorManager.onLeapStarted(leap + 1)
                        }
                    }

                    Regex("""^\[.] (.+) is the Leap (\d+) Champion \((\d{2}):(\d{2})\.(\d{2,})\)""").matchEntire(
                        message.string
                    )?.let {
                        val dirtyName = it.groups[1]?.value ?: return@let
                        val leap = it.groups[2]?.value?.toIntOrNull() ?: return@let
                        val playerName = cleanPlayerName(dirtyName) ?: return@let

                        val minutes = it.groupValues[3].toLongOrNull() ?: return@let
                        val seconds = it.groupValues[4].toLongOrNull() ?: return@let
                        val millis = it.groupValues[5].toLongOrNull() ?: return@let
                        val elapsedMillis = minutes * 60_000 + seconds * 1_000 + millis
                        val elapsedTicks = (elapsedMillis / 50.0).roundToLong()

                        SurvivorManager.onFirstPlayerFinished(playerName, leap, elapsedTicks)
                    }

                    Regex("""^\[.] Leap (\d) started!""").matchEntire(message.string)?.let {
                        val leap = it.groups[1]?.value?.toIntOrNull() ?: return@let
                        SurvivorManager.onLeapStarted(leap)
                    }

                    Regex("""^\[.] (.+) was eliminated\.""").find(message.string)?.let {
                        val dirtyName = it.groups[1]?.value ?: return@let
                        val playerName = cleanPlayerName(dirtyName) ?: return@let

                        SurvivorManager.onPlayerEliminated(playerName)
                    }

                    Regex("""^\[.] Leap (\d+) complete in: (\d{2}):(\d{2})\.(\d{2,}) \[\+\d+.]""").matchEntire(message.string)?.let {
                        DelayedAction.delayTicks(2L) {
                            val leap = it.groupValues[1].toIntOrNull() ?: return@delayTicks
                            val placement = SurvivorManager.findLeapPlacementFromScoreboard(leap)

                            val minutes = it.groupValues[2].toLongOrNull() ?: return@delayTicks
                            val seconds = it.groupValues[3].toLongOrNull() ?: return@delayTicks
                            val millis = it.groupValues[4].toLongOrNull() ?: return@delayTicks
                            val elapsedMillis = minutes * 60_000 + seconds * 1_000 + millis
                            val elapsedTicks = (elapsedMillis / 50.0).roundToLong()
                            val playerName = minecraft().player?.gameProfile?.name ?: return@delayTicks

                            SurvivorManager.onPlayerFinished(playerName, leap, placement, elapsedTicks)
                        }
                    }
                }

                // Fishing messages
                if (message.isDepletedSpot() && Config.Fishing.flashIfDepleted) {
                    minecraft().window.requestAttentionIfInactive()
                    minecraft().soundManager.playMaster(Resources.mcc("games.fishing.stock_depleted"))
                    DepletedDisplay.showDepletedTitle()
                }

                if (message.isOutOfGrotto()) {
                    if (Config.Fishing.flashIfDepleted) {
                        minecraft().window.requestAttentionIfInactive()
                    }

                    val wayfinderStatus = MCCIState.fishingState.climate.getCurrentWayfinderStatus()
                    wayfinderStatus.hasGrotto = false
                    wayfinderStatus.data -= 2000
                    wayfinderStatus.data = wayfinderStatus.data.coerceAtLeast(0)

                    DialogCollection.refreshDialog("wayfinder")
                }

                // Check if the player received bait and mark supplies as desynced
                if (message.isReceivedItem() && "Bait" in message.string) {
                    if (!playerState().supplies.baitDesynced) {
                        playerState().supplies.baitDesynced = true
                        DialogCollection.refreshDialog("supplies")
                    }
                }

                if (message.isStockReplenished() && Config.Fishing.flashIfDepleted) {
                    triggeredAugments.add(AugmentTrigger.SPOT)
                    DepletedDisplay.DepletedTimer.stopLoop()
                }


                Regex("^\\(.\\) You caught: \\[(.+)].*").matchEntire(message.string)?.let {
                    if (!catchFinished) return@allowMessage true

                    catchFinished = false
                    isSupplyPreserve = false
                    val isJunk = isJunk(message)
                    triggerBait = !isJunk
                }


                if (message.isIconMessage()) {
                    if (message.string.contains(
                            "Supply Preserve", ignoreCase = true
                        )
                    ) {
                        isSupplyPreserve = true
                    }

                    if (message.string.contains(" Elusive Catch")) {
                        triggeredAugments.add(AugmentTrigger.ELUSIVE)
                    }
                }

                if (message.isXPMessage()) {
                    if (isSupplyPreserve) {
                        isSupplyPreserve = false
                        catchFinished = true
                        triggeredAugments.clear()
                        return@allowMessage true
                    }

                    triggeredAugments.forEach {
                        updateDurability(it)
                    }

                    triggeredAugments.clear()

                    playerState().supplies.line.uses?.let {
                        if (it != 0) playerState().supplies.line.uses = it - 1
                    }

                    if (triggerBait) {
                        playerState().supplies.bait.amount?.let {
                            if (it != 0) playerState().supplies.bait.amount = it - 1
                        }
                    }

                    catchFinished = true
                    DialogCollection.refreshDialog("supplies")
                }
            } catch (e: Exception) {
                Logger.error("Something went wrong when handling message ${message.string}: ${e.message}")
            }
            true
        }
    }
}