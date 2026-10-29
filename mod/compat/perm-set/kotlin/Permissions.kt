package org.endera.occlude.mod

import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands

fun CommandSourceStack.isGamemaster(): Boolean = Commands.hasPermission<CommandSourceStack>(Commands.LEVEL_GAMEMASTERS).test(this)
