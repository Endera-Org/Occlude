package org.endera.occlude.packet

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListener
import com.github.retrooper.packetevents.event.PacketSendEvent
import com.github.retrooper.packetevents.event.UserDisconnectEvent
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockAction
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntitySoundEffect
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerJoinGame
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerMultiBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRespawn
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUnloadChunk
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.endera.occlude.view.ChunkView
import org.endera.occlude.view.PaperView
import org.endera.occlude.view.ViewRegistry
import org.endera.occlude.world.ProfileRegistry
import org.endera.occlude.world.WorldProfile

/** Routes outgoing play packets through the [Obfuscator]. Runs on each player's netty thread. */
class PacketHandler(
    private val views: ViewRegistry,
    private val profiles: ProfileRegistry,
    private val obfuscator: Obfuscator<TileEntity>,
) : PacketListener {

    override fun onUserDisconnect(event: UserDisconnectEvent) {
        event.user.uuid?.let(views::remove)
    }

    override fun onPacketSend(event: PacketSendEvent) {
        when (event.packetType) {
            PacketType.Play.Server.JOIN_GAME ->
                views.getOrCreate(event.user).reset(profiles.byKey(WrapperPlayServerJoinGame(event).worldName))

            PacketType.Play.Server.RESPAWN -> {
                val view = views.getOrCreate(event.user)
                val profile = profiles.byKey(WrapperPlayServerRespawn(event).worldName.orElse(null))
                // The client keeps its chunks on a respawn into the same dimension, e.g. a skin refresh,
                // so forgetting ours would leave every hidden ore there hidden for good.
                if (profile == null || profile.worldName != view.profile?.worldName) view.reset(profile)
            }

            PacketType.Play.Server.PLAYER_INFO_REMOVE -> swallowInfoRemove(event)

            else -> {
                val view = event.user.uuid?.let(views::get) ?: return
                if (view.hiddenEntities.isNotEmpty() && entityOf(event)?.let(view.hiddenEntities::contains) == true) {
                    event.isCancelled = true
                    return
                }
                val profile = view.profile ?: return
                handleWorldPacket(event, view, profile)
            }
        }
    }

    /** Resolves a dimension key such as `minecraft:overworld` from a join or respawn packet. */
    private fun ProfileRegistry.byKey(key: String?): WorldProfile? {
        val world = key?.let(NamespacedKey::fromString)?.let(Bukkit::getWorld) ?: return null
        return this[world.name]
    }

    private fun handleWorldPacket(event: PacketSendEvent, view: PaperView, profile: WorldProfile) {
        when (event.packetType) {
            PacketType.Play.Server.CHUNK_DATA -> {
                val packet = WrapperPlayServerChunkData(event)
                val data = ColumnData(packet.column)
                val batch = view.batch()
                if (obfuscator.onChunk(view, profile, data, batch)) {
                    data.compactPalettes()
                    packet.column = data.column
                    event.markForReEncode(true)
                }
                sendAfter(event, batch)
            }

            PacketType.Play.Server.UNLOAD_CHUNK -> {
                val packet = WrapperPlayServerUnloadChunk(event)
                view.chunks.remove(ChunkView.key(packet.chunkX, packet.chunkZ))
            }

            PacketType.Play.Server.BLOCK_CHANGE -> {
                val packet = WrapperPlayServerBlockChange(event)
                val pos = packet.blockPosition
                val changes = BlockChanges(1).apply { add(pos.x, pos.y, pos.z, packet.blockId) }
                val batch = view.batch()
                obfuscator.onBlockChanges(view, profile, changes, batch)
                if (changes.state[0] != packet.blockId) {
                    packet.setBlockID(changes.state[0])
                    event.markForReEncode(true)
                }
                sendAfter(event, batch)
            }

            PacketType.Play.Server.MULTI_BLOCK_CHANGE -> {
                val packet = WrapperPlayServerMultiBlockChange(event)
                val blocks = packet.blocks
                val changes = BlockChanges(blocks.size)
                for (block in blocks) changes.add(block.x, block.y, block.z, block.blockId)
                val batch = view.batch()
                obfuscator.onBlockChanges(view, profile, changes, batch)
                var changed = false
                blocks.forEachIndexed { i, block ->
                    if (changes.state[i] != block.blockId) {
                        block.blockId = changes.state[i]
                        changed = true
                    }
                }
                if (changed) event.markForReEncode(true)
                sendAfter(event, batch)
            }

            PacketType.Play.Server.BLOCK_ENTITY_DATA -> {
                val packet = WrapperPlayServerBlockEntityData(event)
                val pos = packet.position
                val type = packet.blockEntityType.getId(PacketEvents.getAPI().serverManager.version.toClientVersion())
                val tile = TileEntity((((pos.x and 15) shl 4) or (pos.z and 15)).toByte(), pos.y.toShort(), type, packet.nbt)
                if (obfuscator.onTileData(view, pos.x, pos.y, pos.z, tile)) event.isCancelled = true
            }

            PacketType.Play.Server.BLOCK_ACTION -> {
                val pos = WrapperPlayServerBlockAction(event).blockPosition
                if (obfuscator.isHiddenTile(view, pos.x, pos.y, pos.z)) event.isCancelled = true
            }

            else -> Unit
        }
    }

    /** Follow-up changes go out after the packet that caused them. */
    private fun sendAfter(event: PacketSendEvent, batch: PaperBatch) {
        if (!batch.isEmpty) event.postTasks += Runnable { batch.send() }
    }

    /** The entity a packet is about, for every packet that needs the entity spawned on the client. */
    private fun entityOf(event: PacketSendEvent): Int? = when (event.packetType) {
        PacketType.Play.Server.SPAWN_ENTITY, PacketType.Play.Server.SPAWN_EXPERIENCE_ORB,
        PacketType.Play.Server.ENTITY_ANIMATION, PacketType.Play.Server.ENTITY_METADATA,
        PacketType.Play.Server.ENTITY_EQUIPMENT, PacketType.Play.Server.ENTITY_VELOCITY,
        PacketType.Play.Server.ENTITY_HEAD_LOOK, PacketType.Play.Server.ENTITY_ROTATION,
        PacketType.Play.Server.ENTITY_RELATIVE_MOVE, PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION,
        PacketType.Play.Server.ENTITY_TELEPORT, PacketType.Play.Server.ENTITY_POSITION_SYNC,
        PacketType.Play.Server.ENTITY_EFFECT, PacketType.Play.Server.REMOVE_ENTITY_EFFECT,
        PacketType.Play.Server.UPDATE_ATTRIBUTES, PacketType.Play.Server.SET_PASSENGERS,
        PacketType.Play.Server.COLLECT_ITEM, PacketType.Play.Server.DAMAGE_EVENT,
        PacketType.Play.Server.HURT_ANIMATION, PacketType.Play.Server.PROJECTILE_POWER,
        PacketType.Play.Server.MOVE_MINECART -> PacketWrapper<Nothing>(event, false).readVarInt()
        PacketType.Play.Server.ENTITY_STATUS, PacketType.Play.Server.ATTACH_ENTITY ->
            PacketWrapper<Nothing>(event, false).readInt()
        PacketType.Play.Server.ENTITY_SOUND_EFFECT -> WrapperPlayServerEntitySoundEffect(event).entityId
        else -> null
    }

    /** Revealing a player with a hideEntity and showEntity pair drops them from the tab list, which we undo here. */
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
