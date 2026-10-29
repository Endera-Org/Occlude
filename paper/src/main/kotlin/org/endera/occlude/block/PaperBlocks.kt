package org.endera.occlude.block

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.block.BlockSupport
import org.bukkit.block.data.BlockData

/** Every block state of the running server, indexed by the global state id used in packets. */
class PaperBlocks private constructor(private val states: Array<BlockData?>) : BlockStates {
    override val size: Int get() = states.size

    // isOccluding alone also covers slabs, stairs, fences and carpets, which rays pass by.
    override val occluding = BooleanArray(states.size) { i ->
        val state = states[i]
        state != null && state.isOccluding && FACES.all { state.isFaceSturdy(it, BlockSupport.FULL) }
    }

    override fun blockId(state: Int): String? = states.getOrNull(state)?.material?.key?.toString()

    override fun defaultState(blockId: String): Int? =
        Material.matchMaterial(blockId)?.takeIf { it.isBlock }?.createBlockData()?.let(::idOf)

    override fun parseState(entry: String): Int? {
        val data = if (CustomBlocks.isCustom(entry)) CustomBlocks.blockData(entry)
        else runCatching { Bukkit.createBlockData(entry) }.getOrNull()
        return data?.let(::idOf)
    }

    override fun isCustom(entry: String) = CustomBlocks.isCustom(entry)

    companion object {
        private val FACES = listOf(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)

        fun idOf(data: BlockData): Int = SpigotConversionUtil.fromBukkitBlockData(data).globalId

        // PacketEvents answers unknown ids with air, so the first id that doesn't map back to itself ends the table.
        fun build(): PaperBlocks {
            val states = ArrayList<BlockData?>()
            while (true) {
                val state = WrappedBlockState.getByGlobalId(states.size, false)
                if (state.globalId != states.size) break
                states += runCatching { SpigotConversionUtil.toBukkitBlockData(state) }.getOrNull()
            }
            return PaperBlocks(states.toTypedArray())
        }
    }
}
