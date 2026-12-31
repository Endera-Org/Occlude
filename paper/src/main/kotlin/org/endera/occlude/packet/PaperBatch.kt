package org.endera.occlude.packet

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketSendEvent
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.util.Vector3i
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange.EncodedBlock

/**
 * PacketEvents runs postTasks before writing the triggering packet. Queue the follow-up there
 * and send it on write completion, or before the next packet or trace batch if Netty buffered
 * the write. Otherwise an older reveal could overwrite a later block change on the client.
 * All calls run on the connection's event loop.
 */
internal class PaperFollowUps {
    private var pending: PaperBatch? = null

    fun sendAfter(event: PacketSendEvent, batch: PaperBatch) {
        if (batch.isEmpty) return
        event.postTasks += Runnable {
            if (event.isCancelled) return@Runnable
            flush()
            pending = batch
            event.tasksAfterSend += Runnable { if (pending === batch) flush() }
        }
    }

    fun flush() {
        val batch = pending ?: return
        pending = null
        batch.send()
    }
}

/** Block changes for one player, sent grouped by section. Sends are silent so our own listener skips them. */
class PaperBatch(private val user: User) : BlockBatch<TileEntity> {
    private val sections = HashMap<Long, MutableList<EncodedBlock>>()
    private val tiles = ArrayList<WrapperPlayServerBlockEntityData>()

    override val isEmpty get() = sections.isEmpty() && tiles.isEmpty()

    override fun block(x: Int, y: Int, z: Int, state: Int) {
        val key = ((x shr 4).toLong() shl 42) or (((z shr 4).toLong() and 0x3FFFFFL) shl 20) or ((y shr 4).toLong() and 0xFFFFFL)
        sections.getOrPut(key) { ArrayList() } += EncodedBlock(state, x, y, z)
    }

    override fun tile(x: Int, y: Int, z: Int, tile: TileEntity) {
        // Chunk entries may omit NBT; standalone updates require a compound tag.
        val nbt = tile.nbt ?: return
        val version = PacketEvents.getAPI().serverManager.version.toClientVersion()
        val type = BlockEntityTypes.getById(version, tile.type) ?: return
        tiles += WrapperPlayServerBlockEntityData(Vector3i(x, y, z), type, nbt)
    }

    override fun send() {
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
