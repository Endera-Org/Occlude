package org.endera.occlude.mod

import net.minecraft.resources.ResourceKey

fun ResourceKey<*>.id(): String = location().toString()
