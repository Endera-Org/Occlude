package org.endera.occlude.mod

import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.PalettedContainer
import net.minecraft.world.level.chunk.Strategy

private val blockStrategy = Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)

fun blockPalette(first: BlockState): PalettedContainer<BlockState> = PalettedContainer(first, blockStrategy)
