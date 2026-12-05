package cc.pe3epwithyou.trident.client

import cc.pe3epwithyou.trident.Trident.Companion.playerState
import cc.pe3epwithyou.trident.client.TridentCommand.debugDialogs
import cc.pe3epwithyou.trident.client.listeners.FishingSpotListener
import cc.pe3epwithyou.trident.config.Config
import cc.pe3epwithyou.trident.feature.api.ApiProvider
import cc.pe3epwithyou.trident.feature.chat.ChatControllerManager
import cc.pe3epwithyou.trident.feature.chat.chatroom.Chatrooms
import cc.pe3epwithyou.trident.feature.chat.dmlock.ReplyLock
import cc.pe3epwithyou.trident.feature.crafting.CraftingNotifications
import cc.pe3epwithyou.trident.feature.discord.ActivityManager
import cc.pe3epwithyou.trident.feature.discord.IPCManager
import cc.pe3epwithyou.trident.feature.disguise.Disguise
import cc.pe3epwithyou.trident.feature.dojo.CourseDifficulty
import cc.pe3epwithyou.trident.feature.dojo.DojoInterface
import cc.pe3epwithyou.trident.feature.exchange.ExchangeHandler
import cc.pe3epwithyou.trident.feature.fishing.OverclockHandlers
import cc.pe3epwithyou.trident.feature.killfeed.KillMethod
import cc.pe3epwithyou.trident.feature.killfeed.KillfeedLifecycle
import cc.pe3epwithyou.trident.feature.meter.daily.DailyMeterXPAnimation
import cc.pe3epwithyou.trident.interfaces.DialogCollection
import cc.pe3epwithyou.trident.interfaces.debug.StateDialog
import cc.pe3epwithyou.trident.interfaces.experiment.TabbedDialog
import cc.pe3epwithyou.trident.interfaces.fishing.ResearchDialog
import cc.pe3epwithyou.trident.interfaces.fishing.SuppliesDialog
import cc.pe3epwithyou.trident.interfaces.fishing.WayfinderDialog
import cc.pe3epwithyou.trident.interfaces.killfeed.KillFeedDialog
import cc.pe3epwithyou.trident.interfaces.killfeed.widgets.KillWidget
import cc.pe3epwithyou.trident.interfaces.questing.QuestingDialog
import cc.pe3epwithyou.trident.interfaces.updatechecker.DisappointedCatDialog
import cc.pe3epwithyou.trident.mixin.accessors.BossHealthOverlayAccessor
import cc.pe3epwithyou.trident.mixin.accessors.HudAccessor
import cc.pe3epwithyou.trident.state.*
import cc.pe3epwithyou.trident.state.fishing.Augment
import cc.pe3epwithyou.trident.state.fishing.AugmentStatus
import cc.pe3epwithyou.trident.utils.*
import cc.pe3epwithyou.trident.utils.extensions.ComponentExtensions.withSwatch
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.noxcrew.sheeplib.DialogContainer
import com.noxcrew.sheeplib.util.opacity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import kotlin.time.Duration.Companion.milliseconds

object TridentCommand {
    private val debugDialogs = mutableMapOf(
        "supplies" to ::SuppliesDialog,
        "questing" to ::QuestingDialog,
        "grumpycat" to ::DisappointedCatDialog,
        "wayfinder" to ::WayfinderDialog
    )

    private fun notOnIsland(): Boolean {
        if (!Config.Debug.developerMode && !MCCIState.isOnIsland()) {
            Logger.sendMessage(
                Component.translatable("trident.not_island").withSwatch(TridentFont.TRIDENT_COLOR)
            )
            return true
        }
        return false
    }

    fun registerCommands(dispatcher: CommandDispatcher<FabricClientCommandSource>) {
        /**
         * Main /trident command
         */
        Command("trident") {
            /**
             * Manually open a new dialog by key from [debugDialogs]
             */
            literal("open") {
                argument("dialog") {
                    suggests { _, builder ->
                        debugDialogs.keys.forEach(builder::suggest)
                        builder.buildFuture()
                    }
                    executes { context ->
                        if (notOnIsland()) return@executes
                        val key = context.getArgument("dialog", String::class.java)
                        debugDialogs[key]?.let {
                            DialogCollection.open(key, it(10, 10, key))
                        }
                    }
                }
            }

            /**
             * Manually close a dialog by a key found in [debugDialogs]
             */
            literal("close") {
                argument("dialog") {
                    suggests { _, builder ->
                        debugDialogs.keys.forEach(builder::suggest)
                        builder.buildFuture()
                    }
                    executes {
                        if (notOnIsland()) return@executes
                        val key = it.getArgument("dialog", String::class.java)
                        DialogCollection.close(key)
                    }
                }
            }

            /**
             * Resets dialog positions and automatically puts them next to each other
             */
            literal("resetDialogPositions") {
                executes {
                    DialogCollection.resetDialogPositions()
                    val c = Component.literal("Saved dialog positions have been successfully ")
                        .withSwatch(TridentFont.TRIDENT_COLOR).append(
                            Component.literal("reset").withSwatch(TridentFont.ERROR)
                        )
                    Logger.sendMessage(c)
                }
            }

            /**
             * Resets player state with default values. Should only be used when something is completely broken
             */
            literal("resetPlayerState") {
                executes {
                    playerState = PlayerState()
                    PlayerStateIO.load()
                    DialogCollection.refreshOpenedDialogs()

                    val c = Component.literal("Player state has been successfully ")
                        .withSwatch(TridentFont.TRIDENT_COLOR).append(
                            Component.literal("reset").withSwatch(TridentFont.ERROR)
                        )
                    Logger.sendMessage(c)
                }
            }

            /**
             * Joke command :p
             */
            literal("autofish") {
                executes {
                    withCooldown("autofish", 20_000) {
                        background().launch {
                            main {
                                Logger.sendMessage("Requesting autofish.jar...")
                            }

                            delay(4000.milliseconds)
                            main {
                                Logger.sendMessage("Received a response from the server")
                            }

                            delay(2000.milliseconds)
                            main {
                                Logger.sendMessage("It says the following:")
                            }

                            delay(3000.milliseconds)
                            main {
                                Logger.sendMessage(
                                    Component.literal("Did you really just try to enable autofishing?")
                                        .withStyle(ChatFormatting.AQUA)
                                )
                            }

                            delay(3000.milliseconds)
                            main {
                                Logger.sendMessage(
                                    Component.literal("Are we serious right meow bro?")
                                        .withStyle(ChatFormatting.AQUA)
                                )
                            }

                            delay(3000.milliseconds)
                            main {
                                Logger.sendMessage(
                                    Component.literal("This incident will be reported.")
                                        .withSwatch(TridentFont.ERROR)
                                        .withStyle(ChatFormatting.BOLD)
                                )
                            }
                        }
                    }
                }
            }

            literal("reconnectDiscord") {
                executes {
                    IPCManager.restart(true)
                }
            }

            literal("api") {
                literal("setToken") {
                    argument("token") {
                        suggests { _, builder ->
                            builder.suggest("Enter your API key")
                            builder.buildFuture()
                        }
                        executes {
                            val arg = it.getArgument("token", String::class.java)
                            Config.handler.instance().apiKey = arg
                            Config.handler.instance().globalApiProvider = ApiProvider.SELF_TOKEN
                            Config.handler.save()
                            Logger.sendMessage("Successfully set the token. You can now use API features")
                        }
                    }
                }
                literal("resetToken") {
                    executes {
                        Config.handler.instance().apiKey = ""
                        Config.handler.instance().globalApiProvider = ApiProvider.TRIDENT
                        Config.handler.save()
                        Logger.sendMessage(
                            Component.literal("Your API token has been ")
                                .withSwatch(TridentFont.TRIDENT_COLOR)
                                .append(Component.literal("reset").withSwatch(TridentFont.ERROR))
                        )
                    }
                }
            }

        }.register(dispatcher)

        // Register aliases
        Command("replylock") {
            argument("user", StringArgumentType.string()) {
                suggests { _, builder ->
                    val client = minecraft()
                    val self = client.gameProfile.name
                    client.connection?.onlinePlayers?.map { it.profile.name }?.filter { it != self }
                        ?.filter { !it.startsWith("MCCTabPlayer") && !it.startsWith("MCC_NPC") }
                        ?.forEach { builder.suggest(it) }
                    builder.buildFuture()
                }
                executes {
                    val user = it.getArgument("user", String::class.java)
                    if (ReplyLock.getReplyLockUser() != null && ReplyLock.getReplyLockUser()
                            .equals(user, ignoreCase = true)) {
                        ReplyLock.disableLock()
                        return@executes
                    }

                    ReplyLock.enableLock(user)
                }
            }
            // If present, we disable the lock
            executes {
                if (ReplyLock.getReplyLockUser() != null) {
                    ReplyLock.disableLock()
                    return@executes
                }

                Logger.sendMessage("Usage: /replylock <player>")
            }
        }.register(dispatcher)

        Command("chatroomlock") {
            argument("room", StringArgumentType.string()) {
                suggests { _, builder ->
                    playerState().activeChatrooms.forEach { builder.suggest(it.id) }
                    builder.buildFuture()
                }
                executes {
                    val id = it.getArgument("room", String::class.java)

                    val chatroom = playerState().activeChatrooms.find { pinnedRoom ->
                        pinnedRoom.id.equals(
                            id,
                            ignoreCase = true
                        )
                    }

                    if (chatroom == null) {
                        Logger.sendMessage(Component.literal("Room is not pinned!").withSwatch(TridentFont.ERROR))
                        return@executes
                    }

                    if (Chatrooms.getActiveChatroom()?.id == id) {
                        Chatrooms.disableLock(true)
                        return@executes
                    }

                    Chatrooms.enableLock(chatroom, true)
                }
            }

            executes {
                Chatrooms.disableLock(true)
            }
        }.register(dispatcher)

        if (!Config.Debug.developerMode) return

        // Debug dialogs should only be enabled for cool people (devs)
        debugDialogs["research"] = ::ResearchDialog
        debugDialogs["experiment_tabbed"] = ::TabbedDialog
        debugDialogs["killfeed"] = ::KillFeedDialog

        /**
         * Debug commands for trident. Registered only if logging is enabled.
         * Requires game restart.
         */
        Command("trident_debug") {
            literal("fake_overclock") {
                argument("overclock") {
                    suggests { _, builder ->
                        builder.suggest("supreme")
                        builder.suggest("unstable")
                        builder.buildFuture()
                    }
                    executes {
                        val key = it.getArgument("overclock", String::class.java)
                        Logger.sendMessage("Starting fake overclock $key")
                        if (key == "unstable") {
                            playerState.supplies.overclocks.unstable.state.isAvailable = true
                            OverclockHandlers.startTimedOverclock(
                                "Unstable", playerState.supplies.overclocks.unstable.state
                            )
                        }
                        if (key == "supreme") {
                            playerState.supplies.overclocks.supreme.state.isAvailable = true
                            OverclockHandlers.startTimedOverclock(
                                "Supreme", playerState.supplies.overclocks.supreme.state
                            )
                        }
                    }
                }
            }

            literal("dump_playerstate") {
                executes {
                    val json = Json { prettyPrint = true }
                    val serializable = playerState
                    val text = json.encodeToString(serializable)
                    Logger.sendMessage("——————— PLAYERSTATE BEGIN ———————", false)
                    Logger.sendMessage(text, false)
                    Logger.sendMessage("———————— PLAYERSTATE END ————————", false)
                }
            }

            literal("dump_lowest_prices") {
                executes {
                    Logger.sendMessage("—————— LOWEST PRICE BEGIN ——————", false)
                    ExchangeHandler.exchangeDeals.forEach { (key, value) ->
                        Logger.sendMessage("$key costs $value", false)
                    }
                    Logger.sendMessage("——————— LOWEST PRICE END ———————", false)
                }
            }

            literal("dump_islandstate") {
                executes {
                    Logger.sendMessage("—————— ISLAND BEGIN ——————", false)
                    Logger.sendMessage("CURRENT GAME: ${MCCIState.game}")
                    Logger.sendMessage("LOBBY GAME: ${MCCIState.lobbyGame}")
                    Logger.sendMessage("FISHING STATE: ${MCCIState.fishingState}")
                    Logger.sendMessage("——————— ISLAND END ———————", false)
                }
            }

            literal("send_current_spot") {
                executes {
                    Logger.sendMessage("${FishingSpotListener.currentSpot}")
                }
            }

            literal("fake_augment") {
                argument("augment") {
                    suggests { _, builder ->
                        Augment.entries.forEach { builder.suggest(it.name) }
                        builder.buildFuture()
                    }
                    argument("status") {
                        suggests { _, builder ->
                            AugmentStatus.entries.forEach { builder.suggest(it.name) }
                            builder.buildFuture()
                        }
                        executes {
                            val augmentString = it.getArgument("augment", String::class.java)
                            val statusString = it.getArgument("status", String::class.java)
                            val augment = Augment.valueOf(augmentString)
                            val status = AugmentStatus.valueOf(statusString)
                            playerState.supplies.augmentContainers.add(
                                AugmentContainer(
                                    augment, status
                                )
                            )
                            Logger.sendMessage("Fake augment created: ${augment.name}", false)
                            DialogCollection.refreshOpenedDialogs()
                        }
                    }
                }
            }

            literal("open_state_dialog") {
                executes {
                    DialogContainer += StateDialog(10, 10, "state")
                }
            }

            literal("add_fake_kill") {
                argument("method") {
                    suggests { _, builder ->
                        KillMethod.entries.forEach { builder.suggest(it.name) }
                        builder.buildFuture()
                    }
                    argument("streak", IntegerArgumentType.integer()) {
                        suggests { _, builder ->
                            (1..5).forEach { builder.suggest(it.toString()) }
                            builder.buildFuture()
                        }
                        argument("hasAssist", BoolArgumentType.bool()) {
                            executes {
                                val self = minecraft().gameProfile
                                val method =
                                    KillMethod.valueOf(it.getArgument("method", String::class.java))
                                KillfeedLifecycle.addKill(
                                    KillWidget(
                                        victim = self.name.toString(),
                                        killMethod = method,
                                        attacker = self.name.toString(),
                                        killColors = Pair(
                                            0x606060 opacity 128, 0x606060 opacity 100
                                        ),
                                        streak = it.getArgument("streak", Int::class.java),
                                        hasAssist = it.getArgument("hasAssist", Boolean::class.java)
                                    )
                                )
                            }
                        }

                    }
                }
            }

            literal("force_load_config") {
                executes {
                    Config.handler.load()
                    Logger.sendMessage("Successfully reloaded config")
                }
            }

            literal("force_load_playerstate") {
                executes {
                    playerState = PlayerStateIO.load()
                    Logger.sendMessage("Successfully loaded playerstate")
                }
            }

            literal("discord_presence") {
                literal("update_activity") {
                    executes {
                        ActivityManager.updateCurrentActivity()
                        Logger.sendMessage("Updated Discord activity")
                    }
                }

                literal("reset_activity") {
                    executes {
                        ActivityManager.hideActivity()
                        Logger.sendMessage("Reset Discord activity")
                    }
                }

                literal("stop") {
                    executes {
                        IPCManager.stop()
                        Logger.sendMessage("Stopped Discord IPC")
                    }
                }

                literal("start") {
                    executes {
                        IPCManager.init()
                        Logger.sendMessage("Started Discord IPC")
                    }
                }
            }

            literal("cache") {
                literal("dump_cached_icons") {
                    executes {
                        Logger.sendMessage("Disguised: ${Disguise.disguiseIconCache}")
                    }
                }
            }

            literal("get_accessor_value") {
                literal("gui") {
                    executes {
                        val hud = minecraft().gui.hud as HudAccessor
                        Logger.sendMessage("Actionbar: ${hud.overlayMessageString?.string}")
                        Logger.sendMessage(hud.overlayMessageString ?: Component.empty())
                        Logger.sendMessage("Title: ${hud.title}")
                    }
                }
                literal("bosshealthoverlay") {
                    executes {
                        val events =
                            (minecraft().gui.hud.bossOverlay as BossHealthOverlayAccessor).events
                        events.forEach { (uUID, event) ->
                            Logger.sendMessage("Event UUID: $uUID, Event: ${event.name.string}")
                        }
                    }
                }
                literal("scoreboard") {
                    executes {
                        ScoreboardUtils.getLines().forEach { Logger.sendMessage(it, false) }
                        Logger.sendMessage("WIDTHS FOR EACH LINE", false)
                        ScoreboardUtils.getLines().forEach { Logger.sendMessage(minecraft().font.width(it).toString(), false) }
                    }
                }
            }

            literal("fake_crafting_toast") {
                executes {
                    val player = minecraft().player ?: return@executes

                    val item = player.mainHandItem
                    CraftingNotifications.send(
                        CraftingNotifications.Notification(
                            CraftingNotifications.Source.ASSEMBLER,
                            item.hoverName.string,
                            Rarity.getFromItem(item) ?: Rarity.COMMON,
                            0,
                            0,
                            1,
                            count = 5
                        )
                    )
                }
            }

            literal("setReplyLock") {
                val client = minecraft()
                val self = client.gameProfile.name
                argument("user", StringArgumentType.string()) {
                    suggests { _, builder ->
                        client.connection?.onlinePlayers?.filter { it.profile.name != self }
                            ?.forEach { builder.suggest(it.profile.name) }
                        builder.buildFuture()
                    }
                    argument("mode", BoolArgumentType.bool()) {
                        executes {
                            val user = it.getArgument("user", String::class.java)
                            val enable = it.getArgument("mode", Boolean::class.java)
                            if (enable) {
                                ReplyLock.enableLock(user)
                            } else {
                                ReplyLock.disableLock()
                            }
                        }
                    }
                }
            }

            literal("chat_controller") {
                literal("current") {
                    executes {
                        ChatControllerManager.getController()?.let {
                            Logger.sendMessage("Current chat controller: ${it::class.simpleName}")
                            return@executes
                        }
                        Logger.sendMessage("No chat controller is currently active")
                    }
                }
                literal("clear") {
                    executes {
                        ChatControllerManager.clearController()
                        Logger.sendMessage("Cleared current chat controller")
                    }
                }
            }

            literal("trigger_animation") {
                fun delayAnimation(block: () -> Unit) {
                    Logger.sendMessage("Triggering animation in 1 second")
                    background().launch {
                        delay(1000.milliseconds)
                        main {
                            block()
                            Logger.sendMessage("Animation triggered")
                        }
                    }
                }

                literal("daily_meter_expand_only") {
                    argument("amount", IntegerArgumentType.integer(0)) {
                        executes {
                            val xp = it.getArgument("amount", Int::class.java)
                            delayAnimation { DailyMeterXPAnimation.trigger(xp) }
                        }

                    }
                }

                literal("pkw_dojo") {
                    literal("run_started") {
                        executes {
                            delayAnimation {
                                DojoInterface.onRunStarted()
                            }
                        }
                    }
                    literal("course_started") {
                        executes {
                            delayAnimation {
                                DojoInterface.onCourseStarted("B1-1", "Six Seven", CourseDifficulty.EASY)
                            }
                        }
                    }
                    literal("course_completed") {
                        executes {
                            delayAnimation {
                                DojoInterface.onCourseCompleted()
                            }
                        }
                    }
                    literal("course_left") {
                        executes {
                            delayAnimation {
                                DojoInterface.onCourseLeft()
                            }
                        }
                    }
                    literal("run_ended") {
                        executes {
                            delayAnimation {
                                DojoInterface.onRunEnded()
                            }
                        }
                    }
                    literal("run_completed") {
                        executes {
                            delayAnimation {
                                DojoInterface.onRunCompleted()
                            }
                        }
                    }
                }
            }

            literal("dump_tab_name") {
                argument("user") {
                    suggests { _, builder ->
                        val client = minecraft()
                        client.connection?.onlinePlayers?.map { it.profile.name }
                            ?.filter { !it.startsWith("MCCTabPlayer") && !it.startsWith("MCC_NPC") }
                            ?.forEach { builder.suggest(it) }
                        builder.buildFuture()
                    }
                    executes {
                        val user = it.getArgument("user", String::class.java)
                        Logger.sendMessage(
                            getTabName(user) ?: Component.literal("null"),
                            false
                        )
                        Logger.sendMessage("----------------------")
                        minecraft().connection?.listedOnlinePlayers?.mapNotNull { listedPlayer ->
                            val dirtyName = listedPlayer.tabListDisplayName ?: return@mapNotNull null
                            Logger.sendMessage("DirtyName string -> ${dirtyName.string}")
                            val cleanName = cleanPlayerName(dirtyName.string) ?: return@mapNotNull null
                            Logger.sendMessage("CleanName -> $cleanName", false)
                            val sibling = dirtyName.toFlatList().firstOrNull { c -> c.string == cleanName } ?: return@mapNotNull null
                            Logger.sendMessage(sibling.copy().append(" — ${sibling.style.color}"), false)

                            sibling
                        }
                    }
                }
            }
        }.register(dispatcher)
    }

}