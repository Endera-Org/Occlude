package org.endera.occlude.packet

import com.github.retrooper.packetevents.protocol.world.chunk.Column
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18
import com.github.retrooper.packetevents.protocol.world.chunk.palette.GlobalPalette

/** A PacketEvents chunk column seen through [ChunkData]. [column] is replaced when tiles are stripped. */
class ColumnData(var column: Column) : ChunkData<TileEntity> {
    private val sections = column.chunks.map { chunk -> (chunk as? Chunk_v1_18)?.let(::Section) }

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
        val heightmaps = column.heightmaps
        column = if (heightmaps != null) {
            Column(column.x, column.z, column.isFullChunk, column.chunks, kept, heightmaps)
        } else {
            // Servers before 1.21.5 send heightmaps as NBT.
            @Suppress("DEPRECATION")
            Column(column.x, column.z, column.isFullChunk, column.chunks, kept, column.heightMaps)
        }
    }

    /**
     * Rebuilds the palettes of edited sections. Writes only add palette entries, so the
     * replaced states would still be listed and tell which hidden blocks a section holds.
     */
    fun compactPalettes() = sections.forEach { it?.compact() }

    private class Section(private val chunk: Chunk_v1_18) : SectionData {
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
            return if (palette is GlobalPalette) null else IntArray(palette.size()) { palette.idToState(it) }
        }

        override fun get(index: Int): Int = data.get(index and 15, (index shr 8) and 15, (index shr 4) and 15)

        override fun set(index: Int, state: Int) {
            edited = true
            chunk.set(index and 15, (index shr 8) and 15, (index shr 4) and 15, state)
        }
    }
}
