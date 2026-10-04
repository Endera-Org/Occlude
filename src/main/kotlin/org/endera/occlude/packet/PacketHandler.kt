package org.endera.occlude.packet

import com.github.retrooper.packetevents.event.PacketListener
import com.github.retrooper.packetevents.event.PacketSendEvent
import com.github.retrooper.packetevents.event.UserDisconnectEvent
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockAction
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerJoinGame
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRespawn
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUnloadChunk
import org.endera.occlude.view.ChunkView
import org.endera.occlude.view.PlayerView
import org.endera.occlude.view.ViewRegistry
import org.endera.occlude.world.ProfileRegistry
import org.endera.occlude.world.WorldProfile

/** Routes outgoing play packets through the [Obfuscator]. Runs on each player's netty thread. */
class PacketHandler(
    private val views: ViewRegistry,
    private val profiles: ProfileRegistry,
    private val obfuscator: Obfuscator,
) : PacketListener {

    override fun onUserDisconnect(event: UserDisconnectEvent) {
        event.user.uuid?.let(views::remove)
    }

    override fun onPacketSend(event: PacketSendEvent) {
        when (event.packetType) {
            PacketType.Play.Server.JOIN_GAME ->
                views.getOrCreate(event.user).reset(profiles.byKey(WrapperPlayServerJoinGame(event).worldName))

            PacketType.Play.Server.RESPAWN ->
                views.getOrCreate(event.user).reset(profiles.byKey(WrapperPlayServerRespawn(event).worldName.orElse(null)))

            PacketType.Play.Server.PLAYER_INFO_REMOVE -> swallowInfoRemove(event)

            else -> {
                val view = event.user.uuid?.let(views::get) ?: return
                val profile = view.profile ?: return
                handleWorldPacket(event, view, profile)
            }
        }
    }

    private fun handleWorldPacket(event: PacketSendEvent, view: PlayerView, profile: WorldProfile) {
        when (event.packetType) {
            PacketType.Play.Server.CHUNK_DATA -> {
                val packet = WrapperPlayServerChunkData(event)
                val batch = BlockBatch()
                obfuscator.onChunk(view, profile, packet.column, batch)?.let {
                    packet.column = it
                    event.markForReEncode(true)
                }
                sendAfter(event, view, batch)
            }

            PacketType.Play.Server.UNLOAD_CHUNK -> {
                val packet = WrapperPlayServerUnloadChunk(event)
                view.chunks.remove(ChunkView.key(packet.chunkX, packet.chunkZ))
            }

            PacketType.Play.Server.BLOCK_CHANGE -> {
                val packet = WrapperPlayServerBlockChange(event)
                val pos = packet.blockPosition
                val changes = BlockChanges(1).apply { add(pos.x, pos.y, pos.z, packet.blockId) }
                val batch = BlockBatch()
                obfuscator.onBlockChanges(view, profile, changes, batch)
                if (changes.state[0] != packet.blockId) {
                    packet.setBlockID(changes.state[0])
                    event.markForReEncode(true)
                }
                sendAfter(event, view, batch)
            }

            PacketType.Play.Server.MULTI_BLOCK_CHANGE -> {
                val packet = WrapperPlayServerMultiBlockChange(event)
                val blocks = packet.blocks
                val changes = BlockChanges(blocks.size)
                for (block in blocks) changes.add(block.x, block.y, block.z, block.blockId)
                val batch = BlockBatch()
                obfuscator.onBlockChanges(view, profile, changes, batch)
                var changed = false
                blocks.forEachIndexed { i, block ->
                    if (changes.state[i] != block.blockId) {
                        block.blockId = changes.state[i]
                        changed = true
                    }
                }
                if (changed) event.markForReEncode(true)
                sendAfter(event, view, batch)
            }

            PacketType.Play.Server.BLOCK_ENTITY_DATA -> {
                val packet = WrapperPlayServerBlockEntityData(event)
                val pos = packet.position
                if (obfuscator.onTileData(view, pos.x, pos.y, pos.z, packet.type, packet.nbt)) event.isCancelled = true
            }

            PacketType.Play.Server.BLOCK_ACTION -> {
                val pos = WrapperPlayServerBlockAction(event).blockPosition
                if (obfuscator.isHiddenTile(view, pos.x, pos.y, pos.z)) event.isCancelled = true
            }

            else -> Unit
        }
    }

    /** Follow-up changes go out after the packet that caused them. */
    private fun sendAfter(event: PacketSendEvent, view: PlayerView, batch: BlockBatch) {
        if (!batch.isEmpty) event.postTasks += Runnable { batch.send(view.user) }
    }

    /** Hiding a player with hideEntity also drops them from the tab list, which we undo here. */
    private fun swallowInfoRemove(event: PacketSendEvent) {
        val view = event.user.uuid?.let(views::get) ?: return
        if (view.swallowInfoRemove.isEmpty()) return
        val packet = WrapperPlayServerPlayerInfoRemove(event)
        val kept = packet.profileIds.filterNot(view.swallowInfoRemove::remove)
        if (kept.size == packet.profileIds.size) return
        if (kept.isEmpty()) {
            event.isCancelled = true
        } else {
            packet.profileIds = kept
            event.markForReEncode(true)
        }
    }
}
