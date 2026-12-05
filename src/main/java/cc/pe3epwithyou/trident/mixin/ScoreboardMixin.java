package cc.pe3epwithyou.trident.mixin;

import cc.pe3epwithyou.trident.state.MCCIState;
import cc.pe3epwithyou.trident.utils.ScoreboardUtils;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.List;

@Mixin(Scoreboard.class)
public class ScoreboardMixin {
    @Inject(method = "listPlayerScores(Lnet/minecraft/world/scores/Objective;)Ljava/util/Collection;", at = @At(value = "RETURN"), cancellable = true)
    private void trident$listPlayerScores(Objective objective, CallbackInfoReturnable<Collection<PlayerScoreEntry>> cir, @Local(name = "result") List<PlayerScoreEntry> result) {
        if (!MCCIState.INSTANCE.isOnIsland()) return;
        List<PlayerScoreEntry> modifiedResult = ScoreboardUtils.modifyScoreboard(result);
        cir.setReturnValue(modifiedResult);
    }
}
