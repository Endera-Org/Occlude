package org.endera.occlude.mod

import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.PalettedContainer

fun blockPalette(first: BlockState): PalettedContainer<BlockState> =
    PalettedContainer(Block.BLOCK_STATE_REGISTRY, first, PalettedContainer.Strategy.SECTION_STATES)
