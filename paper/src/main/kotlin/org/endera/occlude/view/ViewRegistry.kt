package org.endera.occlude.view

import com.github.retrooper.packetevents.netty.channel.ChannelHelper
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import org.bukkit.entity.Entity
import org.endera.occlude.packet.PaperBatch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A player's view plus their PacketEvents user and the Bukkit entities we cull for them. */
class PaperView(val user: User) : PlayerView<TileEntity>(user.uuid) {
    // Touched from the player's region thread and trace workers.
    val tracked = ConcurrentHashMap<Int, Entity>()
    /** Tab list removals caused by our own hideEntity calls, which we swallow. */
    val swallowInfoRemove: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    override fun runInLoop(task: Runnable) = ChannelHelper.runInEventLoop(user.channel, task)

    override fun batch() = PaperBatch(user)
}

class ViewRegistry {
    private val views = ConcurrentHashMap<UUID, PaperView>()

    operator fun get(uuid: UUID): PaperView? = views[uuid]

    fun getOrCreate(user: User): PaperView = views.computeIfAbsent(user.uuid) { PaperView(user) }

    fun remove(uuid: UUID) = views.remove(uuid)

    fun all(): Collection<PaperView> = views.values
}
