package org.endera.occlude.mod

import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Block

fun blockLookup(): HolderLookup<Block> = BuiltInRegistries.BLOCK.asLookup()
