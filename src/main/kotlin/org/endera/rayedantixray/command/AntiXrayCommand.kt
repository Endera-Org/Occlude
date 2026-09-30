package org.endera.rayedantixray.command

import com.mojang.brigadier.Command
import org.endera.rayedantixray.RayedAntiXray
import org.endera.rayedantixray.menu.ConfigMenu
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.endera.enderalib.adventure.stringToComponent

object Perms {
    const val MENU = "rayedantixray.command"
    const val TOGGLE = "rayedantixray.command.toggle"
    const val RELOAD = "rayedantixray.command.reload"
}

/** /antixray opens the menu, /antixray toggle flips the personal bypass, /antixray reload reloads configs. */
fun registerCommands(plugin: RayedAntiXray) {
    fun CommandSender.reply(message: String) = sendMessage("${plugin.settings.messages.prefix}$message".stringToComponent())

    fun asPlayer(source: CommandSourceStack, action: (Player) -> Unit): Int {
        val player = source.executor as? Player ?: source.sender as? Player
        if (player == null) source.sender.reply(plugin.settings.messages.playersOnly) else action(player)
        return Command.SINGLE_SUCCESS
    }

    plugin.lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
        val root = Commands.literal("antixray")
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
        event.registrar().register(root, "Ray traced anti-xray", listOf("rax"))
    }
}
