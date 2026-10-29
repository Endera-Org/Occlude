package org.endera.occlude.mod

import com.mojang.brigadier.Command
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands

/**
 * /occlude shows the current world's features, /occlude toggle flips the personal bypass,
 * /occlude reload reloads every config. /antixray is an alias. Operators only.
 */
fun registerCommands(dispatcher: CommandDispatcher<CommandSourceStack>, mod: () -> OccludeMod?) {
    fun CommandSourceStack.reply(mod: OccludeMod, message: String) =
        sendSystemMessage(miniMessage(mod.settings.messages.prefix + message))

    fun build(name: String): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal(name)
        .requires { it.isGamemaster() }
        .executes { context ->
            val occlude = mod() ?: return@executes 0
            val source = context.source
            val profile = occlude.profile(source.level.dimension())
            if (profile == null) {
                source.reply(occlude, occlude.settings.messages.unknownWorld)
            } else {
                fun Boolean.label() = if (this) "<green>on</green>" else "<red>off</red>"
                val config = profile.config
                source.reply(
                    occlude,
                    "<white>${profile.worldName}: ores ${config.ores.enabled.label()}, fake ores ${config.fakeOres.enabled.label()}, " +
                        "entities ${config.entities.enabled.label()}, tiles ${config.tiles.enabled.label()}",
                )
            }
            Command.SINGLE_SUCCESS
        }
        .then(Commands.literal("toggle").executes { context ->
            val occlude = mod() ?: return@executes 0
            val player = context.source.player
            if (player == null) {
                context.source.reply(occlude, occlude.settings.messages.playersOnly)
            } else {
                val bypass = occlude.toggleBypass(player)
                if (bypass != null) context.source.reply(occlude, if (bypass) occlude.settings.messages.bypassOn else occlude.settings.messages.bypassOff)
            }
            Command.SINGLE_SUCCESS
        })
        .then(Commands.literal("reload").executes { context ->
            val occlude = mod() ?: return@executes 0
            occlude.reload()
            context.source.reply(occlude, occlude.settings.messages.reloaded)
            Command.SINGLE_SUCCESS
        })

    dispatcher.register(build("occlude"))
    dispatcher.register(build("antixray"))
}
