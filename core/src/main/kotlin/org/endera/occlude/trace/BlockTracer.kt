package org.endera.occlude.trace

import org.endera.occlude.packet.Obfuscator
import org.endera.occlude.view.ChunkView
import org.endera.occlude.view.Eye
import org.endera.occlude.view.HiddenBlocks.Companion.EXPOSED
import org.endera.occlude.view.HiddenBlocks.Companion.GONE
import org.endera.occlude.view.HiddenBlocks.Companion.REVEALED
import org.endera.occlude.view.PlayerView
import org.endera.occlude.world.Kind
import org.endera.occlude.world.WorldProfile
import java.util.concurrent.ExecutorService
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Decides which hidden ores and tiles a player can see. Tracing runs on the worker pool,
 * the resulting block changes are applied on the player's netty thread.
 */
class BlockTracer<T>(private val pool: ExecutorService, private val obfuscator: Obfuscator<T>, private val logger: Logger) {
    internal class Result<T>(val chunk: ChunkView<T>, val changes: IntArray, val count: Int)

    /** Called every trace interval with the player's current eye position. */
    fun tick(view: PlayerView<T>, eye: Eye) {
        // Even a small final step can open a sightline past a corner. Ignoring it leaves
        // the block hidden indefinitely once the player stops.
        if (view.bypass || view.profile?.worldName != eye.worldName) return
        if (eye == view.tracedEye && !view.dirty) return
        if (!view.tracing.compareAndSet(false, true)) return
        view.dirty = false
        view.tracedEye = eye
        pool.execute {
            var handedOff = false
            try {
                handedOff = trace(view, eye)
            } catch (e: Exception) {
                view.dirty = true
                logger.log(Level.WARNING, "Block trace failed for ${view.uuid}", e)
            } finally {
                if (!handedOff) view.tracing.set(false)
            }
        }
    }

    /**
     * Returns true when results went to the netty thread, which ends the trace once they are applied.
     * Until then no newer trace starts, so stale results can't land after fresher ones.
     */
    private fun trace(view: PlayerView<T>, eye: Eye): Boolean {
        val profile = view.profile?.takeIf { it.worldName == eye.worldName } ?: return false
        if (view.bypass) return false
        val results = view.withOcclusion { occlusion -> collect(view, profile, eye, occlusion) }
        if (results.isEmpty()) return false
        view.runInLoop {
            try {
                // A reload can reveal blocks while this worker still holds the old policy.
                if (view.profile !== profile) {
                    view.dirty = true
                    return@runInLoop
                }
                val batch = view.batch()
                // Only recheck proposed flips if the player moved or packets changed the
                // geometry mid-trace. Dropping every such trace would starve moving players.
                if ((view.eye ?: eye) != eye) view.dirty = true
                val stale = view.dirty
                view.withOcclusion { source ->
                    for (result in results) obfuscator.applyVisibility(
                        view, result.chunk, result.changes, result.count, batch, if (stale) source else null,
                    )
                }
                batch.send()
            } finally {
                view.tracing.set(false)
            }
        }
        return true
    }

    internal fun collect(view: PlayerView<T>, profile: WorldProfile, eye: Eye, occlusion: OcclusionSource): List<Result<T>> {
        val maxSq = profile.maxTraceDistance.let { it * it }
        val oreSq = profile.traceDistance(Kind.ORE).let { it * it }
        val tileSq = profile.traceDistance(Kind.TILE).let { it * it }
        val results = ArrayList<Result<T>>()

        for (chunk in view.chunks.values) {
            val hidden = chunk.hidden
            if (hidden.size == 0) continue
            val nearX = eye.x.coerceIn((chunk.x shl 4).toDouble(), (chunk.x shl 4) + 16.0) - eye.x
            val nearZ = eye.z.coerceIn((chunk.z shl 4).toDouble(), (chunk.z shl 4) + 16.0) - eye.z
            val near = nearX * nearX + nearZ * nearZ <= maxSq
            if (!near && hidden.revealedCount == 0) continue
            var changes: IntArray? = null
            var count = 0

            hidden.forEachCandidate { i ->
                val kind = hidden.kind[i]
                if (kind == Kind.FAKE || hidden.has(i, GONE)) return@forEachCandidate
                if (kind == Kind.ORE && !profile.oresEnabled || kind == Kind.TILE && !profile.tilesEnabled) return@forEachCandidate
                val revealed = hidden.has(i, REVEALED)
                if (!near && !revealed) return@forEachCandidate

                val local = hidden.pos[i]
                val x = (chunk.x shl 4) + (local and 15)
                val y = chunk.minY + (local shr 8)
                val z = (chunk.z shl 4) + ((local shr 4) and 15)
                val visible = near && hidden.has(i, EXPOSED) && run {
                    val dx = x + 0.5 - eye.x
                    val dy = y + 0.5 - eye.y
                    val dz = z + 0.5 - eye.z
                    dx * dx + dy * dy + dz * dz <= (if (kind == Kind.TILE) tileSq else oreSq) &&
                        Raytracer.canSeeBlock(occlusion, eye.x, eye.y, eye.z, x, y, z)
                }
                if (visible == revealed) return@forEachCandidate
                val buffer = changes ?: IntArray(16).also { changes = it }
                if (count == buffer.size) changes = buffer.copyOf(count * 2)
                changes!![count++] = if (visible) local else local.inv()
            }
            changes?.let { results += Result(chunk, it, count) }
        }
        return results
    }
}
