package cc.pe3epwithyou.trident.feature.survivor

import cc.pe3epwithyou.trident.state.Game
import cc.pe3epwithyou.trident.state.MCCIState
import cc.pe3epwithyou.trident.utils.Resources
import cc.pe3epwithyou.trident.utils.ScoreboardModifier
import cc.pe3epwithyou.trident.utils.extensions.ComponentExtensions.defaultFont
import cc.pe3epwithyou.trident.utils.extensions.ComponentExtensions.mccFont
import cc.pe3epwithyou.trident.utils.extensions.ComponentExtensions.popped
import cc.pe3epwithyou.trident.utils.extensions.ComponentExtensions.withFont
import cc.pe3epwithyou.trident.utils.minecraft
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.TextColor
import java.util.*

object SurvivorInterface {
    private const val CONTENT_WIDTH = 178

    private val paddingFont
        get() = Resources.minecraft("padding")

    fun modifier() = ScoreboardModifier {
        if (MCCIState.game != Game.PARKOUR_WARRIOR_SURVIVOR) {
            return@ScoreboardModifier it
        }

        val gameState = MCCIState.gameState ?: return@ScoreboardModifier withoutRace(it)

        if (gameState.phaseType.equals("pre_game", ignoreCase = true)) {
            return@ScoreboardModifier withoutRace(it)
        }

        if (SurvivorManager.isLocalPlayerEliminated()) {
            return@ScoreboardModifier withoutRace(it)
        }

        withRace(it)
    }

    private fun withoutRace(original: List<Component>) =
        original.toMutableList().mapIndexed { index, component ->
            if (index in 3..7) return@mapIndexed null

            if (index == 8) {
                return@mapIndexed Component.literal("\uE013\uE00D\uE005").withFont(paddingFont)
            }

            component
        }

    private fun linePadding() = Component.literal("\uE005").withFont(paddingFont).copy()

    private fun createHeaderLine(): MutableComponent {
        val text = Component.literal("STANDINGS:").mccFont().withColor(0xFFFF00)

        return linePadding().append(text)
    }

    private fun withRace(original: List<Component>): List<Component?> {
        val output = mutableListOf<Component?>()

        output.addAll(original.take(4))
        output += createHeaderLine()

        val participants = SurvivorManager.getParticipants()

        if (participants.isEmpty()) return output

        output += createPlayerLine(participants.first())
        output += Component.empty()

        val localIndex = participants.indexOfFirst {
            it.clientPlayer.isLocalPlayer
        }

        if (localIndex >= 0) {
            val maxStart = (participants.size - 3).coerceAtLeast(0)
            val startIndex = (localIndex - 1).coerceIn(0, maxStart)

            participants.drop(startIndex).take(3).forEach { standing ->
                output += createPlayerLine(standing)
            }
        }

        val adjustToCenter = Component.literal("\uE00A\uE003").withFont(paddingFont).popped()
        output.addAll(
            original.takeLast(3).map {
                adjustToCenter.copy().append(it)
            })

        return output
    }

    private fun createPlayerLine(
        participant: Participant
    ): MutableComponent {
        val color = if (participant.clientPlayer.isLocalPlayer) {
            0xFFFF00
        } else {
            0xFFFFFF
        }

        val left =
            Component.literal("${participant.getVisualPlacement()}. ").withColor(color).defaultFont()
                .append(
                    participant.formattedName.copy().withColor(TextColor.WHITE)
                )

        val finishedState = participant.finishedState

        val value = if (participant.clientPlayer.isLocalPlayer) {
            val elapsedTime =
                finishedState?.finishedTick ?: (SurvivorManager.getLeapElapsedTicks() ?: 0)
            formatElapsedTime(elapsedTime)
        } else {
            val localParticipant = SurvivorManager.getLocalParticipant()
            localParticipant?.getDiff(participant) ?: ""
        }

        val right = Component.literal(value).defaultFont().withColor(color)

        val font = minecraft().font

        val line = linePadding().append(left)
        val oneDot = Component.literal(".").defaultFont().withColor(TextColor.GRAY)
        val leftRightWidth = font.width(line.copy().append(oneDot).append(right)).coerceAtLeast(1)

        fun createDots(count: Int) =
            Component.literal(".".repeat(count.coerceAtLeast(1))).defaultFont()
                .withColor(TextColor.GRAY)

        val dotAmount = CONTENT_WIDTH - leftRightWidth

        val dots = createDots(dotAmount / 2)

        line.append(oneDot)
        line.append(dots)

        if (dotAmount % 2 == 1) {
            line.append(Component.literal("\uE001").withFont(paddingFont).copy())
        }

        line.append(right)

        return line
    }

    internal fun formatElapsedTime(ticks: Long): String {
        val totalMillis = ticks * 50

        val minutes = totalMillis / 60_000
        val seconds = (totalMillis % 60_000) / 1_000
        val millis = (totalMillis % 1_000) / 10

        return String.format(
            Locale.ROOT, "%02d:%02d.%02d", minutes, seconds, millis
        )
    }
}