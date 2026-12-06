package cc.pe3epwithyou.trident.feature.survivor

import cc.pe3epwithyou.trident.state.FontCollection
import cc.pe3epwithyou.trident.state.Game
import cc.pe3epwithyou.trident.state.MCCIState
import cc.pe3epwithyou.trident.utils.*
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor

object SurvivorManager {
    private var currentGameState: GameState? = null

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { onEndTick() }
    }

    fun onEndTick() {
        if (!MCCIState.isOnIsland()) return
        if (MCCIState.game != Game.PARKOUR_WARRIOR_SURVIVOR) return

        currentGameState?.let { gameState ->
            gameState.currentLeap.elapsedTicks++
            updateParticipantPlacements()

            if (gameState.currentLeap.elapsedTicks % 20 == 0L) debugDrawFinishLine()

            val localParticipant =
                gameState.participants.firstOrNull { it.clientPlayer.isLocalPlayer }
            requireNotNull(localParticipant) { "There's no local player in the participant list (how the fuck?)" }

            val leapFinishLine = gameState.currentLeap.finishLine
            if (leapFinishLine != null && !leapFinishLine.hasBeenAdjusted) {
                val adjustedX = LeapFinishLine.findInLevel()
                if (adjustedX != null) {
                    leapFinishLine.x = adjustedX
                    leapFinishLine.hasBeenAdjusted = true
                }
            }

            gameState.participants.forEach {
                val currentLeap = gameState.currentLeap
                it.tick(localParticipant, currentLeap.elapsedTicks)

                if (it.clientPlayer.isLocalPlayer) return@forEach

                // Mark other players as finished if they crossed the finish line (and it exists)
                val finishLine = currentLeap.finishLine?.x ?: return@forEach
                if (it.clientPlayer.x <= finishLine && !it.hasFinished()) {
                    onParticipantFinished(it, currentLeap.number)
                }
            }
        }
    }

    private fun updateParticipantPlacements() {
        currentGameState?.let { gameState ->
            var placement = 0
            gameState.participants.filter { it.hasFinished() }.forEach { _ -> placement++ }
            gameState.participants.filter { !it.hasFinished() }.sortedBy { it.clientPlayer.x }
                .forEach { participant ->
                    placement++
                    participant.placement = placement
                }
        }
    }

    fun cleanupDeadPlayers() {
        val tabPlayerComponents = minecraft().connection?.listedOnlinePlayers?.mapNotNull { pc ->
            val dirtyName = pc.tabListDisplayName ?: return@mapNotNull null
            val cleanName = cleanPlayerName(dirtyName.string) ?: return@mapNotNull null

            val sibling = dirtyName.toFlatList().firstOrNull { c -> c.string == cleanName } ?: return@mapNotNull null
            cleanName to sibling
        }

        tabPlayerComponents?.forEach { (name, component) ->
            if (component.style.color == TextColor.DARK_GRAY) {
                onPlayerEliminated(name)
            }
        }
    }

    fun onGameStarted() {
        val players = minecraft().level?.players()?.toMutableList()
        requireNotNull(players)

        val participants = players.map {
            Participant(
                clientPlayer = it,
                formattedName = getTabName(it, false) ?: Component.literal(it.gameProfile.name),
                placement = 1
            )
        }.toMutableList()

        val totalLeaps = ScoreboardUtils.findInScoreboard(Regex("""LEAP \[\d+/(\d+)]:"""))?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 8

        val gameState = GameState(
            participants = participants,
            totalLeaps = totalLeaps,
            currentLeap = Leap(1),
        )

        currentGameState = gameState
    }

    fun onFirstPlayerFinished(playerName: String, leap: Int, elapsedTicks: Long) {
        val gameState = currentGameState
        requireNotNull(gameState)

        val participant = gameState.participants.firstOrNull {
            it.clientPlayer.gameProfile.name.equals(
                playerName, true
            )
        } ?: return
        val players = minecraft().level?.players()?.toMutableList() ?: return
        onParticipantFinished(participant, leap, 1, elapsedTicks)

        if (leap < gameState.currentLeap.number) return

        // Local player is really far behind and the first player isn't in their render distance
        // anymore. We can't mark the finish line in this case.
        if (participant.clientPlayer !in players) {
            return
        }


        gameState.currentLeap.finishLine = LeapFinishLine(participant.clientPlayer.x)
    }

    fun onPlayerFinished(
        playerName: String,
        finishedLeap: Int,
        realPlacement: Int? = null,
        realElapsedTicks: Long? = null
    ) {
        val gameState = currentGameState ?: return
        val participant = gameState.participants.firstOrNull {
            it.clientPlayer.gameProfile.name.equals(
                playerName, true
            )
        } ?: return

        onParticipantFinished(participant, finishedLeap, realPlacement, realElapsedTicks)
    }

    private fun onParticipantFinished(
        participant: Participant,
        leap: Int,
        realPlacement: Int? = null,
        realElapsedTicks: Long? = null
    ) {
        val gameState = currentGameState ?: return
        if (participant.hasFinished()) return

        val localParticipant =
            gameState.participants.firstOrNull { it.clientPlayer.isLocalPlayer } ?: return

        val tickDiff =
            if (participant == localParticipant) 0L else localParticipant.calculateDiffTicks(
                participant
            ) // dont diff ourselves

        val currentLeap = gameState.currentLeap
        if (leap < currentLeap.number) {
            participant.finishedState = null
            return
        }

        val finishedTick = realElapsedTicks ?: currentLeap.elapsedTicks
        participant.finishedState = ParticipantLeapFinishedState(
            leap = currentLeap.number,
            placement = realPlacement ?: participant.placement,
            finishedTick = finishedTick,
            predictedLocalFinishTick = finishedTick + tickDiff
        )

        // Local participant finished
        if (participant == localParticipant) {
            gameState.participants.forEach {
                it.predictedFinishTickAfterLocal = finishedTick + it.calculateDiffTicks(participant)
            }
        }

        sendLeapCompleteMessage(participant)
    }

    private fun sendLeapCompleteMessage(participant: Participant) {
        val brandColor = 0x00EBFA
        val accentColor = 0xBDFBFF
        val finishedState = participant.finishedState ?: return

        Logger.sendMessage(
            Component.literal("[").withColor(brandColor).append(
                FontCollection.get(Game.PARKOUR_WARRIOR_SURVIVOR.icon).withColor(TextColor.WHITE)
            ).append(Component.literal("] ").withColor(brandColor)).append(
                    participant.formattedName.copy().withColor(TextColor.WHITE)
                ).append(Component.literal(" has finished in ").withColor(brandColor))
                .append(
                    Component.literal(SurvivorInterface.formatElapsedTime(finishedState.finishedTick))
                        .withColor(accentColor)
                ).append(Component.literal(" and made ").withColor(brandColor)).append(
                    Component.literal("${formatPlacement(finishedState.placement)} Place!")
                        .withColor(accentColor)
                ), false
        )
    }

    private fun formatPlacement(placement: Int): String {
        if (placement in 11..13) return "${placement}th"
        return when (placement % 10) {
            1 -> "${placement}st"
            2 -> "${placement}nd"
            3 -> "${placement}rd"
            else -> "${placement}th"
        }
    }

    fun onLeapStarted(leap: Int? = null) {
        val gameState = currentGameState ?: return
        val newLeap = leap ?: (gameState.currentLeap.number + 1)
        if (newLeap <= gameState.currentLeap.number) return // Dont start the same leap twice

        cleanupDeadPlayers()

        gameState.participants.forEach {
            it.finishedState = null
            it.predictedFinishTickAfterLocal = null
        }
        gameState.currentLeap = Leap(newLeap)
    }

    fun onPlayerEliminated(playerName: String) {
        val gameState = currentGameState ?: return
        val participant = gameState.participants.firstOrNull {
            it.clientPlayer.gameProfile.name.equals(
                playerName,
                true
            )
        } ?: return

        if (!participant.clientPlayer.isLocalPlayer) {
            gameState.participants.remove(participant)
            return
        }
        // Mark local player as eliminated
        gameState.isLocalPlayerEliminated = true
    }

    fun findLeapPlacementFromScoreboard(leap: Int): Int? {
        if (leap !in 1..8) return null

        val lines = ScoreboardUtils.getLines().take(3).map { it.string }

        return Regex("""\[(\d+)(?:st|nd|rd|th)]""").findAll(lines.joinToString(" "))
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }.toList().getOrNull(leap - 1)
    }

    fun getLeapElapsedTicks(): Long? = currentGameState?.currentLeap?.elapsedTicks

    fun getTotalLeaps(): Int = currentGameState?.totalLeaps ?: 8

    internal fun getLocalParticipant(): Participant? =
        currentGameState?.participants?.firstOrNull { it.clientPlayer.isLocalPlayer }

    internal fun getParticipants(): List<Participant> =
        currentGameState?.participants?.sortedBy { it.getVisualPlacement() } ?: emptyList()

    fun isLocalPlayerEliminated() = currentGameState?.isLocalPlayerEliminated ?: false

    fun clear() {
        currentGameState = null
    }

    private fun debugDrawFinishLine() {
        val level = minecraft().level ?: return

        val y0 = minecraft().player?.y ?: return
        val z0 = minecraft().player?.z ?: return
        val x = currentGameState?.currentLeap?.finishLine?.x ?: return

        ((y0 - 5).toInt()..(y0 + 5).toInt()).forEach { y ->
            ((z0 - 3).toInt()..(z0 + 3).toInt()).forEach { z ->
                level.addParticle(
                    ParticleTypes.HAPPY_VILLAGER,
                    x,
                    y.toDouble(),
                    z.toDouble(),
                    0.0,
                    0.0,
                    0.0
                )
            }
        }
    }
}