package cc.pe3epwithyou.trident.feature.dojo.hud.states

import cc.pe3epwithyou.trident.feature.dojo.Run
import cc.pe3epwithyou.trident.feature.dojo.hud.DojoHudState
import cc.pe3epwithyou.trident.utils.animation.CubicBezier
import cc.pe3epwithyou.trident.utils.animation.KeyframeAnimator
import cc.pe3epwithyou.trident.utils.extensions.GraphicsExtensions.fillRoundedBottom
import cc.pe3epwithyou.trident.utils.extensions.GraphicsExtensions.renderWithInverseScissor
import com.noxcrew.sheeplib.util.opacity
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt

// TODO: Finish this UI
data class CompletedRunState(val run: Run) : DojoHudState {
    companion object {
        private const val HEIGHT = 31

        fun renderFrame(graphics: GuiGraphicsExtractor, x0: Int, y0: Int, frameProgress: Float, alpha: Float = 1f): Pair<Int, Int> {
            val bg = 0x000000.opacity((77 * (frameProgress * alpha).coerceAtMost(1f)).roundToInt())
            val d = CubicBezier.SMOOTH.transform(frameProgress)

            val h = (HEIGHT * d).roundToInt()
            graphics.renderWithInverseScissor(x0 + 1, y0 - 1, x0 + VanillaState.WIDTH - 1, y0) {
                graphics.fillRoundedBottom(x0, y0 - 1, VanillaState.WIDTH, h, bg)
            }


            return VanillaState.WIDTH to VanillaState.HEIGHT + h
        }
    }

    override fun renderIdle(
        graphics: GuiGraphicsExtractor,
        x0: Int,
        y0: Int
    ): Pair<Int, Int> {
        VanillaState.renderStatic(graphics, x0, y0)
        return renderFrame(graphics, x0, y0 + VanillaState.HEIGHT, 1f)
    }

    override fun transitionTo(
        nextState: DojoHudState,
        animator: KeyframeAnimator,
        runAfterTransition: () -> Unit
    ): Boolean {
        when (nextState) {
            HiddenState -> {
                animator.frame(300) {
                    onFrameEnd(runAfterTransition)
                    draw { graphics, x0, y0, frameProgress ->
                        VanillaState.renderStatic(graphics, x0, y0, alpha = 1f - frameProgress)
                        renderFrame(graphics, x0, y0 + VanillaState.HEIGHT, 1f, alpha = 1f - frameProgress)
                    }
                }
            }
        }

        return animator.isAnimating()
    }
}