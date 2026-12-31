package org.endera.occlude.mod

import io.netty.channel.Channel
import io.netty.channel.ChannelHandlerContext
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntityType
import org.endera.occlude.mixin.ClientboundBlockEntityDataPacketAccessor
import org.endera.occlude.packet.BlockBatch
import org.endera.occlude.view.PlayerView
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Block entity data as the client gets it; chunk entries may carry no tag. */
class ModTile(val type: BlockEntityType<*>, val tag: CompoundTag?)

/** A player's view plus their netty channel and the entities we cull for them. */
class ModView(uuid: UUID, private val channel: Channel) : PlayerView<ModTile>(uuid) {
    /** Our handler's context: writes through it skip the handler itself. Set once the handler is added. */
    @Volatile var context: ChannelHandlerContext? = null

    /** Entities of culled types the player could track, written on the server thread. */
    val tracked = ConcurrentHashMap<Int, Entity>()
    /** Server-thread generation for rejecting in-flight results after tracker or policy changes. */
    var entityRevision = 0L

    override fun runInLoop(task: Runnable) {
        val loop = channel.eventLoop()
        if (loop.inEventLoop()) task.run() else loop.execute(task)
    }

    override fun batch() = ModBatch(this)

    /** Queues [packet] behind our handler. Netty thread only, flushed by the caller. */
    fun write(packet: Packet<*>) {
        context?.write(packet)
    }

    fun flush() {
        context?.flush()
    }
}

class ModBatch(private val view: ModView) : BlockBatch<ModTile> {
    private val packets = ArrayList<Packet<*>>()

    override val isEmpty get() = packets.isEmpty()

    override fun block(x: Int, y: Int, z: Int, state: Int) {
        packets += ClientboundBlockUpdatePacket(BlockPos(x, y, z), Block.stateById(state))
    }

    override fun tile(x: Int, y: Int, z: Int, tile: ModTile) {
        // Chunk entries may omit NBT; standalone updates require a compound tag.
        val tag = tile.tag ?: return
        packets += ClientboundBlockEntityDataPacketAccessor.occludeCreate(BlockPos(x, y, z), tile.type, tag)
    }

    /** Writes without flushing, for follow-ups that leave with the packet that caused them. */
    fun write() {
        packets.forEach(view::write)
        packets.clear()
    }

    override fun send() {
        if (packets.isEmpty()) return
        write()
        view.flush()
    }
}
