package org.endera.rayedantixray.packet

import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.util.Vector3i
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange.EncodedBlock

/**
 * Block changes for one player, sent grouped by section. Sends are silent so our own
 * listener doesn't treat them as world updates.
 */
class BlockBatch {
    private val sections = HashMap<Long, MutableList<EncodedBlock>>()
    private val tiles = ArrayList<WrapperPlayServerBlockEntityData>()

    val isEmpty get() = sections.isEmpty() && tiles.isEmpty()

    fun block(x: Int, y: Int, z: Int, state: Int) {
        val key = ((x shr 4).toLong() shl 42) or (((z shr 4).toLong() and 0x3FFFFFL) shl 20) or ((y shr 4).toLong() and 0xFFFFFL)
        sections.getOrPut(key) { ArrayList() } += EncodedBlock(state, x, y, z)
    }

    /** Block entity data to restore after the block itself is revealed. */
    fun tile(x: Int, y: Int, z: Int, tile: TileEntity) {
        // Chunk entries may omit NBT; standalone updates require a compound tag.
        val nbt = tile.nbt ?: return
        tiles += WrapperPlayServerBlockEntityData(Vector3i(x, y, z), tile.type, nbt)
    }

    fun send(user: User) {
        for (blocks in sections.values) {
            val first = blocks.first()
            if (blocks.size == 1) {
                user.sendPacketSilently(WrapperPlayServerBlockChange(Vector3i(first.x, first.y, first.z), first.blockId))
            } else {
                val section = Vector3i(first.x shr 4, first.y shr 4, first.z shr 4)
                user.sendPacketSilently(WrapperPlayServerMultiBlockChange(section, true, blocks.toTypedArray()))
            }
        }
        tiles.forEach(user::sendPacketSilently)
        sections.clear()
        tiles.clear()
    }
}
