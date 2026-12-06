package cc.pe3epwithyou.trident.feature.survivor

import cc.pe3epwithyou.trident.mixin.accessors.LivingEntityAccessor
import cc.pe3epwithyou.trident.utils.minecraft
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.Vec3
import java.util.*
import kotlin.math.abs
import kotlin.math.roundToLong

internal data class GameState(
    var participants: MutableList<Participant>,
    var currentLeap: Leap,
    val totalLeaps: Int,
    var isLocalPlayerEliminated: Boolean = false,
)

internal data class LeapFinishLine(
    var x: Double,
    var hasBeenAdjusted: Boolean = false,
) {
    companion object {
        fun findInLevel(): Double? {
            val level = minecraft().level ?: return null
            val armorStands = level.entitiesForRendering()
                .filterIsInstance<ArmorStand>()
                .mapNotNull {
                    val headItem = (it as? LivingEntityAccessor)?.equipment?.get(EquipmentSlot.HEAD) ?: return@mapNotNull null
                    val model = headItem.components.get(DataComponents.ITEM_MODEL) ?: return@mapNotNull null
                    if (model.path.startsWith("parkour_warrior/general/players_") || model.path == "parkour_warrior/general/overtime") {
                        return@mapNotNull it
                    }

                    null
                }
                .takeIf { it.isNotEmpty() } ?: return null

            val x = armorStands.maxByOrNull { it.x }?.x ?: return null
            return x + 1.5
        }
    }
}

internal data class Leap(
    val number: Int, var elapsedTicks: Long = 0, var finishLine: LeapFinishLine? = null
)

internal data class ParticipantLeapFinishedState(
    val leap: Int,
    val placement: Int,

    val finishedTick: Long,
    var predictedLocalFinishTick: Long,
) {
    fun calculateFinishedDiff(localParticipant: Participant): String {
        require(localParticipant.clientPlayer.isLocalPlayer) { "Provided local participant must be the local player" }
        val localFinishedState = localParticipant.finishedState

        val time = if (localFinishedState != null)
        // Both players have finished, take actual time diff
            (localFinishedState.finishedTick - finishedTick).toDouble() * -1
        else (predictedLocalFinishTick - finishedTick).toDouble() * -1

        return String.format(Locale.ROOT, "%+.2fs", time / 20.0)
    }
}

internal data class Participant(
    val clientPlayer: AbstractClientPlayer,
    val formattedName: Component,
    var placement: Int = 0,
    var finishedState: ParticipantLeapFinishedState? = null,
) {
    var position: Vec3 = clientPlayer.position()
    var predictedFinishTickAfterLocal: Long? = null // quite a mouthful

    var previousPosition: Vec3? = null
        private set
    val speed: Double
        get() {
            val sorted = speedData.sorted()
            if (sorted.isEmpty()) return 0.0
            val middle = sorted.size / 2
            return if (sorted.size % 2 == 0) {
                (sorted[middle - 1] + sorted[middle]) / 2.0
            } else {
                sorted[middle]
            }
        }

    var speedData: MutableList<Double> = mutableListOf()
        private set

    fun hasFinished() = finishedState != null

    fun getDiff(otherParticipant: Participant): String {
        require(this.clientPlayer.isLocalPlayer) { "This method should only be called from the local player" }

        val otherFinishedState = otherParticipant.finishedState

        return when {
            otherFinishedState != null -> otherFinishedState.calculateFinishedDiff(this)
            this.hasFinished() && !otherParticipant.hasFinished() && otherParticipant.predictedFinishTickAfterLocal != null -> calculateDiffTicksAfterLocalFinish(
                otherParticipant
            )

            else -> this.formatRunDiff(otherParticipant)
        }
    }

    // this is such a stupid hack but im in too deep with this
    fun calculateDiffTicksAfterLocalFinish(otherParticipant: Participant): String {
        require(this.clientPlayer.isLocalPlayer) { "This method should only be called from the local player" }

        val predictedLocalFinishTick = otherParticipant.predictedFinishTickAfterLocal
        requireNotNull(predictedLocalFinishTick)

        val thisFinishedState = this.finishedState
        requireNotNull(thisFinishedState)

        val otherFinishedState = otherParticipant.finishedState
        val diff = if (otherFinishedState != null) {
            otherFinishedState.finishedTick - thisFinishedState.finishedTick
        } else {
            predictedLocalFinishTick - thisFinishedState.finishedTick
        }

        return String.format(Locale.ROOT, "+%.2fs", diff / 20.0)
    }

    fun getVisualPlacement(): Int = finishedState?.placement ?: placement

    fun formatRunDiff(otherParticipant: Participant): String {
        require(this.clientPlayer.isLocalPlayer) { "This method should only be called from the local player" }

        val diff = calculateDiffTicks(otherParticipant)
        val sign = if (otherParticipant.position.x < this.position.x) "-" else "+"

        return String.format(Locale.ROOT, "$sign%.2fs", diff / 20.0)
    }

    fun calculateDiffTicks(otherParticipant: Participant): Long {
        val speed0 = this.speed
        val speed1 = otherParticipant.speed

        val avgSpeed = (speed0 + speed1) / 2.0
        if (avgSpeed <= 0.0) return 0
        val dist = abs(position.x - otherParticipant.position.x)
        return (dist / avgSpeed).roundToLong()
    }

    fun calculateSpeed(frequency: Int): Double {
        val prev = previousPosition
        val current = position

        previousPosition = current

        if (prev == null) {
            return .0
        }

        // Player is out of render distance, we keep their current speed
        if (minecraft().level?.players()?.contains(this.clientPlayer) != true) {
            return this.speed
        }

        val dist = abs(position.x - prev.x) / frequency
        return dist
    }

    fun tick(localParticipant: Participant, currentLeapTick: Long) {
        this.position = if (minecraft().level?.players()?.contains(this.clientPlayer) != true) {
            // Player is out of render distance, so we take their last known position
            // and assume they're moving with the same speed they were moving before.
            Vec3(
                position.x - speed, position.y, position.z
            )
        } else {
            this.clientPlayer.position()
        }

        if (currentLeapTick % 2 == 0L) {
            speedData.add(calculateSpeed(2))

            if (speedData.size > 10) {
                speedData.removeAt(0)
            }
        }

        if (this == localParticipant) return // We can't diff ourselves...
        this.finishedState?.let {
            if (currentLeapTick == it.predictedLocalFinishTick && !localParticipant.hasFinished()) {
                it.predictedLocalFinishTick++
            }
        }

        this.predictedFinishTickAfterLocal ?: return
        if (currentLeapTick == this.predictedFinishTickAfterLocal && !this.hasFinished()) {
            this.predictedFinishTickAfterLocal = this.predictedFinishTickAfterLocal?.plus(1)
        }
    }
}