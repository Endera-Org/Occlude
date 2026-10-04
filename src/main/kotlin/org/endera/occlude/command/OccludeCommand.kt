package org.endera.occlude.command

import com.mojang.brigadier.Command
import org.endera.occlude.Occlude
import org.endera.occlude.menu.ConfigMenu
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.endera.enderalib.adventure.stringToComponent

object Perms {
    const val MENU = "occlude.command"
    const val TOGGLE = "occlude.command.toggle"
    const val RELOAD = "occlude.command.reload"
}

/** /occlude opens the menu, /occlude toggle flips the personal bypass, /occlude reload reloads configs. */
fun registerCommands(plugin: Occlude) {
    fun CommandSender.reply(message: String) = sendMessage("${plugin.settings.messages.prefix}$message".stringToComponent())

    fun asPlayer(source: CommandSourceStack, action: (Player) -> Unit): Int {
        val player = source.executor as? Player ?: source.sender as? Player
        if (player == null) source.sender.reply(plugin.settings.messages.playersOnly) else action(player)
        return Command.SINGLE_SUCCESS
    }

    plugin.lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
        val root = Commands.literal("occlude")
            .requires { it.sender.hasPermission(Perms.MENU) }
            .executes { context ->
                asPlayer(context.source) { player ->
                    if (plugin.profiles[player.world.name] == null) player.reply(plugin.settings.messages.unknownWorld)
                    else ConfigMenu(plugin, player.world).open(player)
                }
            }
            .then(
                Commands.literal("toggle")
                    .requires { it.sender.hasPermission(Perms.TOGGLE) }
                    .executes { context ->
                        asPlayer(context.source) { player ->
                            val bypass = plugin.toggleBypass(player) ?: return@asPlayer
                            player.reply(if (bypass) plugin.settings.messages.bypassOn else plugin.settings.messages.bypassOff)
                        }
                    },
            )
            .then(
                Commands.literal("reload")
                    .requires { it.sender.hasPermission(Perms.RELOAD) }
                    .executes { context ->
                        plugin.reload()
                        context.source.sender.reply(plugin.settings.messages.reloaded)
                        Command.SINGLE_SUCCESS
                    },
            )
            .build()
        event.registrar().register(root, "Ray traced anti-xray", listOf("antixray"))
    }
}
