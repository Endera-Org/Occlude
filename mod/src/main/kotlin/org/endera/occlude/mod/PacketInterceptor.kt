package org.endera.occlude.mod

import io.netty.channel.ChannelDuplexHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelPromise
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.network.protocol.game.ClientboundLoginPacket
import net.minecraft.network.protocol.game.ClientboundRespawnPacket
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket
import net.minecraft.world.level.block.Block
import org.endera.occlude.mod.access.OccludeChunkPacket
import org.endera.occlude.packet.BlockChanges
import org.endera.occlude.view.ChunkView
import org.endera.occlude.world.WorldProfile

/**
 * Sits in front of the packet encoder and runs every outgoing play packet through the
 * obfuscator, on the player's netty thread like the Paper listener. Packets it rewrites are
 * replaced rather than mutated, since vanilla broadcasts one block update object to every viewer.
 */
class PacketInterceptor(private val mod: OccludeMod, private val view: ModView) : ChannelDuplexHandler() {
    private var failed = false

    override fun handlerAdded(ctx: ChannelHandlerContext) {
        view.context = ctx
    }

    override fun channelInactive(ctx: ChannelHandlerContext) {
        mod.views.remove(view.uuid, view)
        super.channelInactive(ctx)
    }

    override fun write(ctx: ChannelHandlerContext, msg: Any, promise: ChannelPromise) {
        val batch = view.batch()
        val out = if (msg is Packet<*>) {
            try {
                handle(msg, batch)
            } catch (e: Exception) {
                // One broken packet must not cost the player their connection or flood the log.
                if (!failed) mod.logger.log(java.util.logging.Level.SEVERE, "Failed to process ${msg.javaClass.simpleName}", e)
                failed = true
                msg
            }
        } else msg
        if (out == null) promise.setSuccess() else ctx.write(out, promise)
        // Follow-up changes go out after the packet that caused them.
        batch.write()
    }

    /** Returns the packet to send in place of [packet], null to drop it. */
    private fun handle(packet: Packet<*>, batch: ModBatch): Packet<*>? {
        when (packet) {
            is ClientboundLoginPacket -> view.reset(mod.profile(packet.commonPlayerSpawnInfo().dimension()))
            is ClientboundRespawnPacket -> {
                val profile = mod.profile(packet.commonPlayerSpawnInfo().dimension())
                // The client keeps its chunks on a respawn into the same dimension, e.g. a skin refresh,
                // so forgetting ours would leave every hidden ore there hidden for good.
                if (profile == null || profile.worldName != view.profile?.worldName) view.reset(profile)
            }
            else -> {
                val profile = view.profile ?: return packet
                return handleWorld(packet, profile, batch)
            }
        }
        return packet
    }

    private fun handleWorld(packet: Packet<*>, profile: WorldProfile, batch: ModBatch): Packet<*>? = when (packet) {
        // NeoForge sends each chunk in a bundle with its attachment data.
        is ClientboundBundlePacket -> {
            val parts = packet.subPackets().toList()
            val handled = parts.map { handleWorld(it, profile, batch) }
            @Suppress("UNCHECKED_CAST") // Parts of a game bundle only ever become other game packets.
            if (handled.indices.all { handled[it] === parts[it] }) packet
            else ClientboundBundlePacket(handled.filterNotNull() as List<Packet<in ClientGamePacketListener>>)
        }

        is ClientboundLevelChunkWithLightPacket -> {
            val chunkData = packet.chunkData
            val source = chunkData as OccludeChunkPacket
            val sections = source.occludeSections()
            if (sections != null) {
                val data = SectionsData(packet.x, packet.z, sections, source.occludeBlockEntities())
                if (mod.obfuscator.onChunk(view, profile, data, batch)) {
                    source.occludeSetBuffer(data.encode())
                    source.occludeSetBlockEntities(data.blockEntities)
                }
            }
            packet
        }

        is ClientboundForgetLevelChunkPacket -> {
            view.chunks.remove(ChunkView.key(packet.pos().x, packet.pos().z))
            packet
        }

        is ClientboundBlockUpdatePacket -> {
            val pos = packet.pos
            val state = Block.getId(packet.blockState)
            val changes = BlockChanges(1).apply { add(pos.x, pos.y, pos.z, state) }
            mod.obfuscator.onBlockChanges(view, profile, changes, batch)
            if (changes.state[0] == state) packet else ClientboundBlockUpdatePacket(pos, Block.stateById(changes.state[0]))
        }

        is ClientboundSectionBlocksUpdatePacket -> {
            val positions = ArrayList<BlockPos>()
            val states = ArrayList<Int>()
            packet.runUpdates { pos, state ->
                positions += pos.immutable()
                states += Block.getId(state)
            }
            val changes = BlockChanges(states.size)
            for (i in states.indices) changes.add(positions[i].x, positions[i].y, positions[i].z, states[i])
            mod.obfuscator.onBlockChanges(view, profile, changes, batch)
            if (states.indices.all { changes.state[it] == states[it] }) packet
            // The section packet can only be built from a chunk section, so rewritten ones become a bundle.
            else ClientboundBundlePacket(states.indices.map { ClientboundBlockUpdatePacket(positions[it], Block.stateById(changes.state[it])) })
        }

        is ClientboundBlockEntityDataPacket -> {
            val pos = packet.pos
            if (mod.obfuscator.onTileData(view, pos.x, pos.y, pos.z, ModTile(packet.type, packet.tag))) null else packet
        }

        is ClientboundBlockEventPacket -> {
            val pos = packet.pos
            if (mod.obfuscator.isHiddenTile(view, pos.x, pos.y, pos.z)) null else packet
        }

        else -> packet
    }
}
