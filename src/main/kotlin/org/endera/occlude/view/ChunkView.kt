package org.endera.occlude.view

import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity

/**
 * One chunk as a player's client knows it: which blocks occlude and which ones are hidden.
 * Sections are null when nothing in them occludes, [FULL] when everything does,
 * and a 4096 bit set otherwise.
 */
class ChunkView(val x: Int, val z: Int, val minY: Int, sectionCount: Int) {
    private val sections = arrayOfNulls<LongArray>(sectionCount)
    val maxY = minY + sectionCount * 16

    @Volatile
    var hidden: HiddenBlocks = HiddenBlocks.EMPTY

    /** Block entity data of hidden tiles, sent along when they are revealed. Keyed by local index. */
    val tiles = HashMap<Int, TileEntity>()

    /** Fake ores on border columns, held back until the neighbours deciding their exposure are known. Local index to fake state. */
    val borderFakes = HashMap<Int, Int>()

    fun local(lx: Int, y: Int, lz: Int) = ((y - minY) shl 8) or (lz shl 4) or lx

    fun isOccluding(lx: Int, y: Int, lz: Int): Boolean {
        if (y < minY || y >= maxY) return false
        val bits = sections[(y - minY) shr 4] ?: return false
        if (bits === FULL) return true
        val index = ((y and 15) shl 8) or (lz shl 4) or lx
        return bits[index ushr 6] and (1L shl index) != 0L
    }

    fun setOccluding(lx: Int, y: Int, lz: Int, value: Boolean) {
        if (y < minY || y >= maxY) return
        val section = (y - minY) shr 4
        val current = sections[section]
        if (current === FULL && value || current == null && !value) return
        val bits = if (current === FULL || current == null) {
            val fill = if (current === FULL) -1L else 0L
            LongArray(64) { fill }.also { sections[section] = it }
        } else current
        val index = ((y and 15) shl 8) or (lz shl 4) or lx
        bits[index ushr 6] = if (value) bits[index ushr 6] or (1L shl index) else bits[index ushr 6] and (1L shl index).inv()
    }

    fun setSection(section: Int, bits: LongArray?) {
        sections[section] = bits
    }

    companion object {
        val FULL = LongArray(0)

        fun key(x: Int, z: Int): Long = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)
    }
}
