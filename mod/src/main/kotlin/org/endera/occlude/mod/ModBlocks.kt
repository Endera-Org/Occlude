package org.endera.occlude.mod

import net.minecraft.commands.arguments.blocks.BlockStateParser
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import org.endera.occlude.block.BlockStates

/** Every block state of the running game, modded ones included, by global state id. */
class ModBlocks : BlockStates {
    private val states: List<BlockState> = List(Block.BLOCK_STATE_REGISTRY.size(), Block::stateById)
    private val ids = states.map { BuiltInRegistries.BLOCK.getKey(it.block).toString() }
    private val byId = BuiltInRegistries.BLOCK.associateBy { BuiltInRegistries.BLOCK.getKey(it).toString() }

    override val size get() = states.size

    // Same rule as Paper's BlockData.isOccluding.
    override val occluding = BooleanArray(states.size) { states[it].canOcclude() }

    override fun blockId(state: Int): String? = ids.getOrNull(state)

    override fun defaultState(blockId: String): Int? = byId[blockId]?.let { Block.getId(it.defaultBlockState()) }

    override fun parseState(entry: String): Int? =
        runCatching { BlockStateParser.parseForBlock(blockLookup(), entry, false).blockState() }
            .getOrNull()?.let(Block::getId)
}
