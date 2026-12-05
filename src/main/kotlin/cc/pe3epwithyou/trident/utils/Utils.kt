package cc.pe3epwithyou.trident.utils

import cc.pe3epwithyou.trident.Trident
import cc.pe3epwithyou.trident.events.container.ContainerContext
import cc.pe3epwithyou.trident.state.PlayerState
import cc.pe3epwithyou.trident.utils.extensions.ComponentExtensions.popped
import cc.pe3epwithyou.trident.utils.extensions.ComponentExtensions.withFont
import com.noxcrew.sheeplib.layout.GridLayoutBuilder
import kotlinx.coroutines.*
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.layouts.GridLayout
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.contents.objects.PlayerSprite
import net.minecraft.util.Util
import net.minecraft.world.item.component.ResolvableProfile
import kotlin.time.Duration.Companion.milliseconds

inline fun gridLayout(spacing: Int, x: Int = 0, y: Int = 0, builder: GridLayoutBuilder.() -> Unit): GridLayout {
    return GridLayoutBuilder(x, y, spacing).also(builder).build()
}

fun String.parseFormattedInt(): Int? {
    return this.replace(",", "").toIntOrNull()
}

fun minecraft(): Minecraft = Minecraft.getInstance()
fun playerState(): PlayerState = Trident.playerState

fun nonCriticalIO() = CoroutineScope(Util.nonCriticalIoPool().asCoroutineDispatcher())
fun background() = CoroutineScope(Util.backgroundExecutor().asCoroutineDispatcher())

fun main(
    block: () -> Unit
) {
    minecraft().execute(block)
}

fun ContainerScreen.context() = ContainerContext(this)

fun screenWidth(): Int = minecraft().window.guiScaledWidth
fun screenHeight(): Int = minecraft().window.guiScaledHeight

object ScreenManager {
    var isWaitingForItems = false
    var waitingOnScreen: ContainerScreen? = null

    @JvmStatic
    fun setWaiting(waiting: Boolean) {
        isWaitingForItems = waiting
    }
}

fun waitForItems(screen: ContainerScreen, block: () -> Unit) {
    if (ScreenManager.isWaitingForItems) return

    ScreenManager.isWaitingForItems = true
    ScreenManager.waitingOnScreen = screen
    background().launch {
        val completed = withTimeoutOrNull(3_000.milliseconds) {
            while (ScreenManager.isWaitingForItems) {
                delay(50.milliseconds)
            }
            true
        } ?: false

        if (completed) {
            main {
                if (!(ScreenManager.waitingOnScreen?.equals(screen) ?: false)) return@main
                ScreenManager.waitingOnScreen = null
                block()
            }
            return@launch
        }

        ScreenManager.isWaitingForItems = false
        ScreenManager.waitingOnScreen = null
        Logger.error("Timed out waiting for items")
    }
}

fun getTabName(playerName: String, withPlayerHead: Boolean = true): Component? {
    val player = minecraft().level?.players()?.firstOrNull { it.gameProfile.name.equals(playerName, true) } ?: return null
    return getTabName(player, withPlayerHead)
}

fun getTabName(clientPlayer: AbstractClientPlayer, withPlayerHead: Boolean = true): Component? {
    val player = minecraft().connection?.listedOnlinePlayers?.firstOrNull {
        it.tabListDisplayName?.string?.contains(clientPlayer.gameProfile.name) == true
    } ?: return null
    val name = player.tabListDisplayName ?: return null

   return getTabName(name, withPlayerHead)
}

fun getTabName(tabName: Component, withPlayerHead: Boolean = true): Component {
    val cleanedName = Component.empty()
    val siblingList = if (tabName.siblings.size <= 2) tabName.siblings.first().siblings else tabName.siblings

    siblingList.mapNotNull {
        if ((it.style.font as FontDescription.Resource).id == Resources.mcc("hud")) return@mapNotNull null

        it
    }.forEach { cleanedName.append(it) }

    if (!withPlayerHead) return cleanedName

    val pixel = Component.literal("\uE001").withFont(Resources.minecraft("padding")).popped()

    val profile = minecraft().connection?.listedOnlinePlayers?.firstOrNull { it.tabListDisplayName?.equals(tabName) ?: false }?.profile ?: return cleanedName

    val skull = Component.`object`(PlayerSprite(ResolvableProfile.createResolved(profile), true))
    return skull.append(pixel).append(cleanedName)
}

private val PLAYER_REGEX = Regex("""[a-zA-Z0-9_]{2,16}""")

fun cleanPlayerName(dirty: String) = PLAYER_REGEX.find(dirty)?.value