package cc.pe3epwithyou.trident.feature.survivor

import cc.pe3epwithyou.trident.state.Game
import cc.pe3epwithyou.trident.state.MCCIState
import cc.pe3epwithyou.trident.utils.Logger
import cc.pe3epwithyou.trident.utils.ScoreboardUtils
import cc.pe3epwithyou.trident.utils.cleanPlayerName
import cc.pe3epwithyou.trident.utils.getTabName
import cc.pe3epwithyou.trident.utils.minecraft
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
            updateParticipantList()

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
                    onParticipantFinished(it, currentLeap)
                }
            }
        }
    }

    private fun updateParticipantList() {
        currentGameState?.let { gameState ->
            val participants = gameState.participants.sortedBy { it.clientPlayer.x }
                .mapIndexed { index, participant ->
                    participant.placement = index + 1

                    participant
                }.toMutableList()

            gameState.participants = participants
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

        val gameState = GameState(
            participants = participants,
            currentLeap = Leap(1),
        )

        currentGameState = gameState
    }

    fun onFirstPlayerFinished(playerName: String, elapsedTicks: Long) {
        val gameState = currentGameState
        requireNotNull(gameState)

        val participant = gameState.participants.firstOrNull {
            it.clientPlayer.gameProfile.name.equals(
                playerName, true
            )
        } ?: return
        val players = minecraft().level?.players()?.toMutableList() ?: return
        onParticipantFinished(participant, gameState.currentLeap, 1, elapsedTicks)

        // Local player is really far behind and the first player isn't in their render distance
        // anymore. We can't mark the finish line in this case.
        if (participant.clientPlayer !in players) {
            return
        }

        gameState.currentLeap.finishLine = LeapFinishLine(participant.clientPlayer.x)
    }

    fun onPlayerFinished(
        playerName: String,
        realPlacement: Int? = null,
        realElapsedTicks: Long? = null
    ) {
        val gameState = currentGameState ?: return
        val participant = gameState.participants.firstOrNull {
            it.clientPlayer.gameProfile.name.equals(
                playerName, true
            )
        } ?: return

        onParticipantFinished(participant, gameState.currentLeap, realPlacement, realElapsedTicks)
    }

    private fun onParticipantFinished(
        participant: Participant,
        leap: Leap,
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

        val finishedTick = realElapsedTicks ?: leap.elapsedTicks
        Logger.sendMessage("Participant ${participant.clientPlayer.gameProfile.name} has finished in ${realPlacement ?: participant.placement} place")
        participant.finishedState = ParticipantLeapFinishedState(
            leap = leap.number,
            placement = realPlacement ?: participant.placement,
            finishedTick = finishedTick,
            predictedLocalFinishTick = finishedTick + tickDiff
        )
    }

    fun onLeapStarted(leap: Int? = null) {
        val gameState = currentGameState ?: return
        val newLeap = leap ?: (gameState.currentLeap.number + 1)
        if (newLeap <= gameState.currentLeap.number) return // Dont start the same leap twice

        cleanupDeadPlayers()

        gameState.participants.forEach {
            it.finishedState = null
        }
        gameState.currentLeap = Leap(newLeap)
    }

    fun onPlayerEliminated(playerName: String) {
        val gameState = currentGameState ?: return
        gameState.participants.removeIf {
            it.clientPlayer.gameProfile.name.equals(
                playerName,
                true
            ) && !it.clientPlayer.isLocalPlayer
        }
    }

    fun findLeapPlacementFromScoreboard(leap: Int): Int? {
        if (leap !in 1..8) return null

        val lines = ScoreboardUtils.getLines().take(3).map { it.string }

        return Regex("""\[(\d+)(?:st|nd|rd|th)]""").findAll(lines.joinToString(" "))
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }.toList().getOrNull(leap - 1)
    }

    fun getLeapElapsedTicks(): Long? = currentGameState?.currentLeap?.elapsedTicks
    internal fun getLocalParticipant(): Participant? =
        currentGameState?.participants?.firstOrNull { it.clientPlayer.isLocalPlayer }

    internal fun getParticipants(): List<Participant> =
        currentGameState?.participants?.sortedBy { it.getVisualPlacement() } ?: emptyList()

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