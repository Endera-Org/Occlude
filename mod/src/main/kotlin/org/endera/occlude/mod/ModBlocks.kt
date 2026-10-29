package org.endera.occlude.mod

import net.minecraft.commands.arguments.blocks.BlockStateParser
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SupportType
import net.minecraft.world.level.block.state.BlockState
import org.endera.occlude.block.BlockStates

/** Every block state of the running game, modded ones included, by global state id. */
class ModBlocks : BlockStates {
    private val states: List<BlockState> = List(Block.BLOCK_STATE_REGISTRY.size(), Block::stateById)
    private val ids = states.map { BuiltInRegistries.BLOCK.getKey(it.block).toString() }
    private val byId = BuiltInRegistries.BLOCK.associateBy { BuiltInRegistries.BLOCK.getKey(it).toString() }

    override val size get() = states.size

    // Same rule as PaperBlocks: canOcclude alone also covers slabs, stairs, fences and carpets.
    // A modded shape that can't be computed without a world counts as see-through.
    override val occluding = BooleanArray(states.size) { i ->
        val state = states[i]
        state.canOcclude() && runCatching {
            Direction.entries.all { state.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, it, SupportType.FULL) }
        }.getOrDefault(false)
    }

    override fun blockId(state: Int): String? = ids.getOrNull(state)

    override fun defaultState(blockId: String): Int? = byId[blockId]?.let { Block.getId(it.defaultBlockState()) }

    override fun parseState(entry: String): Int? =
        runCatching { BlockStateParser.parseForBlock(blockLookup(), entry, false).blockState() }
            .getOrNull()?.let(Block::getId)
}
