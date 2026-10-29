package org.endera.occlude.packet

/** One 16x16x16 section of a chunk packet. Indices are `y shl 8 or z shl 4 or x`. */
interface SectionData {
    /** The distinct states this section uses, or null when it stores global ids directly. */
    fun palette(): IntArray?

    operator fun get(index: Int): Int

    operator fun set(index: Int, state: Int)
}

/** A chunk packet on its way to one player, decoded by the platform. Writes go straight into the packet. */
interface ChunkData<T> {
    val x: Int
    val z: Int
    val sectionCount: Int

    /** Null for sections the platform can't edit. */
    fun section(index: Int): SectionData?

    val tileCount: Int

    /** Chunk-local x and z and the absolute y of block entity [index]. */
    fun tileX(index: Int): Int
    fun tileY(index: Int): Int
    fun tileZ(index: Int): Int
    fun tile(index: Int): T

    /** Drops the block entities flagged in [remove] from the packet. */
    fun removeTiles(remove: BooleanArray)
}
