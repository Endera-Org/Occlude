package org.endera.occlude.mod

import net.minecraft.commands.CommandSourceStack

fun CommandSourceStack.isGamemaster(): Boolean = hasPermission(2)
