package org.endera.rayedantixray.view

import com.github.retrooper.packetevents.netty.channel.ChannelHelper
import com.github.retrooper.packetevents.protocol.player.User
import org.endera.rayedantixray.trace.OcclusionSource
import org.endera.rayedantixray.world.WorldProfile
import org.bukkit.entity.Entity
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class Eye(val x: Double, val y: Double, val z: Double, val worldName: String)

/**
 * Everything we track for one connected player. Chunk and hidden block state is written only
 * on the player's netty thread (see [runInLoop]); trace workers read it without locks.
 */
class PlayerView(val user: User) {
    val uuid: UUID get() = user.uuid
    val chunks = ConcurrentHashMap<Long, ChunkView>()

    @Volatile var profile: WorldProfile? = null
    @Volatile var eye: Eye? = null
    @Volatile var bypass = false
    /** Something in view changed since the last trace. */
    @Volatile var dirty = true
    val tracing = AtomicBoolean()
    /** Eye position of the last block trace, only touched on the player's region thread. */
    var tracedEye: Eye? = null

    // Entity culling, touched from the player's region thread and trace workers.
    val tracked = ConcurrentHashMap<Int, Entity>()
    val hiddenEntities: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    /** Tab list removals caused by our own hideEntity calls, which we swallow. */
    val swallowInfoRemove: MutableSet<UUID> = ConcurrentHashMap.newKeySet()
    val culling = AtomicBoolean()
    /** Ticks since join and the previous eye position, only touched on the player's region thread. */
    var ticks = 0L
    var lastEye: Eye? = null

    fun chunk(x: Int, z: Int): ChunkView? = chunks[ChunkView.key(x, z)]

    fun runInLoop(task: Runnable) = ChannelHelper.runInEventLoop(user.channel, task)

    /** A fresh world, e.g. after a dimension change. */
    fun reset(profile: WorldProfile?) {
        chunks.clear()
        this.profile = profile
        dirty = true
    }

    /** An occlusion lookup caching the last chunk. Not thread safe, make one per job. */
    fun occlusion(): OcclusionSource = object : OcclusionSource {
        private var last: ChunkView? = null

        override fun isOccluding(x: Int, y: Int, z: Int): Boolean {
            val cx = x shr 4
            val cz = z shr 4
            val chunk = last?.takeIf { it.x == cx && it.z == cz } ?: chunk(cx, cz)?.also { last = it }
            // Unknown chunks count as solid: the client renders nothing there to look through.
            return chunk?.isOccluding(x and 15, y, z and 15) ?: true
        }
    }
}
