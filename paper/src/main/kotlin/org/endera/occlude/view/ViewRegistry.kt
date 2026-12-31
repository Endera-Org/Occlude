package org.endera.occlude.view

import com.github.retrooper.packetevents.netty.channel.ChannelHelper
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import org.bukkit.entity.Entity
import org.endera.occlude.packet.PaperBatch
import org.endera.occlude.packet.PaperFollowUps
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A player's view plus their PacketEvents user and the Bukkit entities we cull for them. */
class PaperView(val user: User) : PlayerView<TileEntity>(user.uuid) {
    // Touched from the player's region thread and trace workers.
    val tracked = ConcurrentHashMap<Int, Entity>()
    /** Tab list removals caused by our own hideEntity calls, which we swallow. */
    val swallowInfoRemove: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    override fun runInLoop(task: Runnable) = ChannelHelper.runInEventLoop(user.channel, task)

    internal val followUps = PaperFollowUps()

    override fun batch(): PaperBatch {
        followUps.flush()
        return PaperBatch(user)
    }
}

class ViewRegistry {
    private val views = ConcurrentHashMap<UUID, PaperView>()

    operator fun get(uuid: UUID): PaperView? = views[uuid]

    fun getOrCreate(user: User): PaperView = views.compute(user.uuid) { _, existing ->
        if (existing?.user === user) existing else PaperView(user)
    }!!

    /** A late disconnect for a replaced connection must not discard the new player's chunks. */
    fun remove(user: User) {
        val uuid = user.uuid ?: return
        views.computeIfPresent(uuid) { _, view -> if (view.user === user) null else view }
    }

    fun all(): Collection<PaperView> = views.values
}
