package org.endera.occlude.packet

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.protocol.player.ClientVersion
import com.github.retrooper.packetevents.protocol.world.chunk.Column
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18
import com.github.retrooper.packetevents.protocol.world.chunk.palette.GlobalPalette
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState

/** A PacketEvents chunk column seen through [ChunkData]. [column] is replaced when tiles are stripped. */
class ColumnData(var column: Column) : ChunkData<TileEntity> {
    private val version = PacketEvents.getAPI().serverManager.version.toClientVersion()
    private val sections = column.chunks.map { chunk -> (chunk as? Chunk_v1_18)?.let { Section(it, version) } }

    override val x get() = column.x
    override val z get() = column.z
    override val sectionCount get() = sections.size

    override fun section(index: Int): SectionData? = sections[index]

    override val tileCount get() = column.tileEntities.size
    override fun tileX(index: Int) = column.tileEntities[index].x
    override fun tileY(index: Int) = column.tileEntities[index].y
    override fun tileZ(index: Int) = column.tileEntities[index].z
    override fun tile(index: Int): TileEntity = column.tileEntities[index]

    override fun removeTiles(remove: BooleanArray) {
        val kept = column.tileEntities.filterIndexed { i, _ -> !remove[i] }.toTypedArray()
        column = if (version.isNewerThanOrEquals(ClientVersion.V_1_21_5)) {
            Column(column.x, column.z, column.isFullChunk, column.chunks, kept, column.heightmaps)
        } else {
            // Converting an older packet to the map API drops unrecognized heightmap tags.
            @Suppress("DEPRECATION")
            Column(column.x, column.z, column.isFullChunk, column.chunks, kept, column.heightMaps)
        }
    }

    /**
     * Rebuilds the palettes of edited sections. Writes only add palette entries, so the
     * replaced states would still be listed and tell which hidden blocks a section holds.
     */
    fun compactPalettes() = sections.forEach { it?.compact() }

    private class Section(private val chunk: Chunk_v1_18, private val version: ClientVersion) : SectionData {
        private val data = chunk.chunkData
        private var edited = false

        fun compact() {
            if (!edited || data.palette is GlobalPalette) return
            val fresh = data.paletteType.create()
            for (y in 0..15) for (z in 0..15) for (x in 0..15) fresh.set(x, y, z, data.get(x, y, z))
            data.palette = fresh.palette
            data.storage = fresh.storage
        }

        override fun palette(): IntArray? {
            val palette = data.palette
            return if (palette is GlobalPalette || palette.size() == 0) null else IntArray(palette.size()) { palette.idToState(it) }
        }

        override fun get(index: Int): Int = data.get(index and 15, (index shr 8) and 15, (index shr 4) and 15)

        override fun set(index: Int, state: Int) {
            // PacketEvents 2.14's getAndSet maps the old id through the pre-resize palette.
            // A resize can renumber every entry, corrupting the non-air and fluid counts.
            val old = get(index)
            if (state == old) return
            val before = WrappedBlockState.getByGlobalId(version, old, false)
            val after = WrappedBlockState.getByGlobalId(version, state, false)
            data.set(index and 15, (index shr 8) and 15, (index shr 4) and 15, state)
            if (before.type.isAir != after.type.isAir) chunk.blockCount += if (before.type.isAir) 1 else -1
            if (version.isNewerThanOrEquals(ClientVersion.V_26_1) && before.isFluid != after.isFluid) {
                chunk.fluidCount += if (after.isFluid) 1 else -1
            }
            edited = true
        }
    }
}
