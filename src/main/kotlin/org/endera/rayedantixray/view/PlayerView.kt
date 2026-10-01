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

    /** Runs [block] with occlusion lookups backed by the calling thread's chunk cache. */
    inline fun <T> withOcclusion(block: (OcclusionSource) -> T): T {
        val cache = OcclusionCache.local.get()
        cache.view = this
        try {
            return block(cache)
        } finally {
            cache.clear()
        }
    }
}

/**
 * Chunk lookups keyed by primitive coordinates, so rays crossing chunk borders don't box map keys.
 * Direct mapped over a 16 by 16 chunk window, which covers a full trace radius.
 */
@PublishedApi
internal class OcclusionCache : OcclusionSource {
    private val xs = IntArray(SLOTS)
    private val zs = IntArray(SLOTS)
    private val known = BooleanArray(SLOTS)
    private val chunks = arrayOfNulls<ChunkView>(SLOTS)
    var view: PlayerView? = null
    private var last: ChunkView? = null

    /** Drops every reference so an idle thread doesn't pin a player's chunks. */
    fun clear() {
        view = null
        last = null
        known.fill(false)
        chunks.fill(null)
    }

    override fun isOccluding(x: Int, y: Int, z: Int): Boolean {
        val cx = x shr 4
        val cz = z shr 4
        val previous = last
        val chunk = if (previous != null && previous.x == cx && previous.z == cz) previous else lookup(cx, cz)
        // Unknown chunks count as solid: the client renders nothing there to look through.
        return chunk?.isOccluding(x and 15, y, z and 15) ?: true
    }

    private fun lookup(cx: Int, cz: Int): ChunkView? {
        val slot = ((cx and 15) shl 4) or (cz and 15)
        val chunk = if (known[slot] && xs[slot] == cx && zs[slot] == cz) chunks[slot] else {
            view?.chunk(cx, cz).also {
                xs[slot] = cx
                zs[slot] = cz
                known[slot] = true
                chunks[slot] = it
            }
        }
        if (chunk != null) last = chunk
        return chunk
    }

    companion object {
        const val SLOTS = 256
        val local: ThreadLocal<OcclusionCache> = ThreadLocal.withInitial(::OcclusionCache)
    }
}
