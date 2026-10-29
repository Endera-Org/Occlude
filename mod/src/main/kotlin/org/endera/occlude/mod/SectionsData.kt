package org.endera.occlude.mod

import io.netty.buffer.Unpooled
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunkSection
import org.endera.occlude.mod.access.OccludeBlockEntityInfo
import org.endera.occlude.packet.ChunkData
import org.endera.occlude.packet.SectionData

/**
 * A chunk packet seen through the section copies taken when it was built (see
 * `ClientboundLevelChunkPacketDataMixin`). Edits go into the copies; [encode] turns them
 * back into the packet's section buffer with vanilla's own writer.
 */
class SectionsData(
    override val x: Int,
    override val z: Int,
    private val sections: Array<LevelChunkSection>,
    blockEntities: List<*>,
) : ChunkData<ModTile> {
    private val views = arrayOfNulls<Section>(sections.size)
    private val infos = blockEntities.map { it as OccludeBlockEntityInfo }

    /** Block entity entries still in the packet, as the vanilla list expects them. */
    var blockEntities: List<*> = blockEntities
        private set

    override val sectionCount get() = sections.size

    override fun section(index: Int): SectionData = views[index] ?: Section(sections, index).also { views[index] = it }

    override val tileCount get() = infos.size
    override fun tileX(index: Int) = (infos[index].occludePackedXZ() shr 4) and 15
    override fun tileY(index: Int) = infos[index].occludeY()
    override fun tileZ(index: Int) = infos[index].occludePackedXZ() and 15
    override fun tile(index: Int) = ModTile(infos[index].occludeType(), infos[index].occludeTag())

    override fun removeTiles(remove: BooleanArray) {
        blockEntities = blockEntities.filterIndexed { i, _ -> !remove[i] }
    }

    fun encode(): ByteArray {
        // Writes only add palette entries, so the replaced states would still be listed and tell
        // which hidden blocks a section holds. Edited sections get a palette of what they now contain.
        views.forEachIndexed { i, view -> if (view?.owned == true) sections[i] = compacted(sections[i]) }
        val buffer = FriendlyByteBuf(Unpooled.buffer())
        for (section in sections) section.write(buffer)
        return ByteArray(buffer.readableBytes()).also(buffer::readBytes)
    }

    private fun compacted(section: LevelChunkSection): LevelChunkSection {
        val source = section.states
        val states = source.recreate()
        for (y in 0..15) for (z in 0..15) for (x in 0..15) states.getAndSetUnchecked(x, y, z, source.get(x, y, z))
        return LevelChunkSection(states, section.biomes)
    }

    private class Section(private val sections: Array<LevelChunkSection>, private val index: Int) : SectionData {
        private var section = sections[index]
        var owned = false
            private set

        // Neighbouring blocks mostly share a state, so remember the last lookup instead of hashing each one.
        private var lastState: BlockState? = null
        private var lastId = 0

        override fun palette(): IntArray {
            val ids = ArrayList<Int>()
            section.states.count { state, _ -> ids += Block.getId(state) }
            return ids.toIntArray()
        }

        override fun get(index: Int): Int {
            val state = section.getBlockState(index and 15, (index shr 8) and 15, (index shr 4) and 15)
            if (state !== lastState) {
                lastState = state
                lastId = Block.getId(state)
            }
            return lastId
        }

        override fun set(index: Int, state: Int) {
            if (!owned) {
                section = writable(section)
                sections[this.index] = section
                owned = true
            }
            section.setBlockState(index and 15, (index shr 8) and 15, (index shr 4) and 15, Block.stateById(state), false)
        }
    }
}
