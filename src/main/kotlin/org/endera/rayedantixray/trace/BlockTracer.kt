package org.endera.rayedantixray.trace

import org.endera.rayedantixray.packet.BlockBatch
import org.endera.rayedantixray.packet.Obfuscator
import org.endera.rayedantixray.view.ChunkView
import org.endera.rayedantixray.view.Eye
import org.endera.rayedantixray.view.HiddenBlocks.Companion.EXPOSED
import org.endera.rayedantixray.view.HiddenBlocks.Companion.GONE
import org.endera.rayedantixray.view.HiddenBlocks.Companion.REVEALED
import org.endera.rayedantixray.view.PlayerView
import org.endera.rayedantixray.world.Kind
import org.endera.rayedantixray.world.WorldProfile
import java.util.concurrent.ExecutorService
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Decides which hidden ores and tiles a player can see. Tracing runs on the worker pool,
 * the resulting block changes are applied on the player's netty thread.
 */
class BlockTracer(private val pool: ExecutorService, private val obfuscator: Obfuscator, private val logger: Logger) {
    internal class Result(val chunk: ChunkView, val changes: IntArray, val count: Int)

    /** Called every trace interval with the player's current eye position. */
    fun tick(view: PlayerView, eye: Eye) {
        val lastTraced = view.tracedEye
        val moved = lastTraced == null || lastTraced.worldName != eye.worldName ||
            (eye.x - lastTraced.x).let { it * it } + (eye.y - lastTraced.y).let { it * it } +
            (eye.z - lastTraced.z).let { it * it } > 0.0025
        if (!moved && !view.dirty) return
        if (!view.tracing.compareAndSet(false, true)) return
        view.dirty = false
        view.tracedEye = eye
        pool.execute {
            try {
                trace(view, eye)
            } catch (e: Exception) {
                logger.log(Level.WARNING, "Block trace failed for ${view.uuid}", e)
            } finally {
                view.tracing.set(false)
            }
        }
    }

    private fun trace(view: PlayerView, eye: Eye) {
        val profile = view.profile?.takeIf { it.worldName == eye.worldName } ?: return
        if (view.bypass) return
        val results = view.withOcclusion { occlusion -> collect(view, profile, eye, occlusion) }
        if (results.isEmpty()) return
        view.runInLoop {
            // A reload can reveal blocks while this worker still holds the old policy.
            if (view.profile !== profile) {
                view.dirty = true
                return@runInLoop
            }
            val batch = BlockBatch()
            for (result in results) obfuscator.applyVisibility(view, result.chunk, result.changes, result.count, batch)
            batch.send(view.user)
        }
    }

    internal fun collect(view: PlayerView, profile: WorldProfile, eye: Eye, occlusion: OcclusionSource): List<Result> {
        val max = profile.traceDistance
        val maxSq = max * max
        val results = ArrayList<Result>()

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
                    dx * dx + dy * dy + dz * dz <= maxSq &&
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
