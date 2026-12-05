package cc.pe3epwithyou.trident.utils

import net.minecraft.network.chat.Component
import net.minecraft.world.scores.DisplaySlot
import net.minecraft.world.scores.Objective
import net.minecraft.world.scores.PlayerScoreEntry
import net.minecraft.world.scores.Scoreboard

object ScoreboardUtils {
    private var currentScoreboardModifier: ScoreboardModifier? = null

    fun findInScoreboard(predicate: Regex): MatchResult? {
        val c = getLines().find { component ->
            predicate.containsMatchIn(component.string)
        } ?: return null
        return predicate.find(c.string)
    }

    fun getLines(): List<Component> {
        getScoreboard()?.let { scoreboard ->
            val obj = getObjective() ?: return emptyList()
            return scoreboard.listPlayerScores(obj).sortedByDescending { it.value }.mapNotNull { it.display }
        }
        return emptyList()
    }

    private fun getObjective(): Objective? {
        return getScoreboard()?.getDisplayObjective(DisplaySlot.SIDEBAR)
    }

    private fun getScoreboard(): Scoreboard? {
        val level = minecraft().level ?: return null
        return level.scoreboard
    }

    fun setModifier(modifier: ScoreboardModifier) {
        currentScoreboardModifier = modifier
    }

    fun clearModifier() {
        currentScoreboardModifier = null
    }

    @JvmStatic
    fun modifyScoreboard(originalEntries: List<PlayerScoreEntry>): List<PlayerScoreEntry> {
        val modifiedComponents =
            currentScoreboardModifier?.modify(originalEntries.sortedByDescending { it.value }
                .mapNotNull { it.display }) ?: return originalEntries
        require(modifiedComponents.size <= 15) { "Too many scoreboard lines!" }

        val first = originalEntries.firstOrNull() ?: return originalEntries
        val owner = first.owner
        val numberFormatOverride = first.numberFormatOverride

        val playerScoreEntries = mutableListOf<PlayerScoreEntry>()
        var entryValue = 16
        modifiedComponents.mapNotNull { it }.forEach {
            val entry = PlayerScoreEntry(owner, entryValue, it, numberFormatOverride)
            playerScoreEntries += entry
            entryValue--
        }

        return playerScoreEntries
    }
}

fun interface ScoreboardModifier {
    fun modify(original: List<Component>): List<Component?>
}