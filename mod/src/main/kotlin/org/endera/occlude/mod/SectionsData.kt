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
 * `ClientboundLevelChunkPacketDataMixin`). A packet and its snapshot can be shared by multiple
 * viewers. Only this viewer's edits go into [encode], leaving the original palette untouched.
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

    override fun section(index: Int): SectionData = views[index] ?: Section(sections[index]).also { views[index] = it }

    override val tileCount get() = infos.size
    override fun tileX(index: Int) = (infos[index].occludePackedXZ() shr 4) and 15
    override fun tileY(index: Int) = infos[index].occludeY()
    override fun tileZ(index: Int) = infos[index].occludePackedXZ() and 15
    override fun tile(index: Int) = ModTile(infos[index].occludeType(), infos[index].occludeTag())

    override fun removeTiles(remove: BooleanArray) {
        blockEntities = blockEntities.filterIndexed { i, _ -> !remove[i] }
    }

    fun encode(): ByteArray {
        val buffer = FriendlyByteBuf(Unpooled.buffer())
        try {
            for (i in sections.indices) (views[i]?.edited() ?: sections[i]).write(buffer)
            return ByteArray(buffer.readableBytes()).also(buffer::readBytes)
        } finally {
            buffer.release()
        }
    }

    private class Section(private val section: LevelChunkSection) : SectionData {
        private var edits: Array<BlockState?>? = null

        // Neighbouring blocks mostly share a state, so remember the last lookup instead of hashing each one.
        private var lastState: BlockState? = null
        private var lastId = 0

        override fun palette(): IntArray {
            val ids = ArrayList<Int>()
            section.states.count { state, _ -> ids += Block.getId(state) }
            return ids.toIntArray()
        }

        override fun get(index: Int): Int {
            val state = edits?.get(index) ?: section.getBlockState(index and 15, (index shr 8) and 15, (index shr 4) and 15)
            if (state !== lastState) {
                lastState = state
                lastId = Block.getId(state)
            }
            return lastId
        }

        override fun set(index: Int, state: Int) {
            val overlay = edits ?: arrayOfNulls<BlockState>(4096).also { edits = it }
            overlay[index] = Block.stateById(state)
        }

        /** Rebuild directly from the final states. Never resize a copied palette (it may still
         * point at the live server container on 1.21.1) or retain replaced states as stale entries. */
        fun edited(): LevelChunkSection? {
            val overlay = edits ?: return null
            val source = section.states
            // recreate() would copy the old palette's first entry, even if it is now hidden.
            val states = blockPalette(overlay[0] ?: source.get(0, 0, 0))
            var index = 0
            for (y in 0..15) for (z in 0..15) for (x in 0..15) {
                states.getAndSetUnchecked(x, y, z, overlay[index++] ?: source.get(x, y, z))
            }
            return LevelChunkSection(states, section.biomes)
        }
    }
}
