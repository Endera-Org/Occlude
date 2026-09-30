package org.endera.rayedantixray.block

import io.github.retrooper.packetevents.util.SpigotConversionUtil
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import org.bukkit.Material
import org.bukkit.block.data.BlockData

/** Every block state of the running server, indexed by the global state id used in packets. */
class BlockRegistry private constructor(private val states: Array<BlockData?>) {
    val size: Int get() = states.size

    /** Full opaque cubes, the only blocks a ray can't pass. */
    val occluding = BooleanArray(states.size) { states[it]?.isOccluding == true }

    /** Materials that are placeable blocks, without Bukkit's legacy entries. */
    val materials: Set<Material> = states.mapNotNullTo(HashSet()) { it?.material }

    fun material(id: Int): Material? = states.getOrNull(id)?.material

    fun isOccluding(id: Int): Boolean = id in occluding.indices && occluding[id]

    companion object {
        fun idOf(data: BlockData): Int = SpigotConversionUtil.fromBukkitBlockData(data).globalId

        fun build(): BlockRegistry {
            val byId = HashMap<Int, BlockData>()
            for (type in RegistryAccess.registryAccess().getRegistry(RegistryKey.BLOCK)) {
                for (state in type.createBlockDataStates()) byId[idOf(state)] = state
            }
            val states = arrayOfNulls<BlockData>(byId.keys.max() + 1)
            byId.forEach { (id, state) -> states[id] = state }
            return BlockRegistry(states)
        }
    }
}
