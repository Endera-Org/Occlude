package org.endera.occlude

import org.endera.occlude.config.defaultWorldConfig
import org.endera.occlude.packet.Obfuscator
import org.endera.occlude.trace.BlockTracer
import org.endera.occlude.trace.OcclusionSource
import org.endera.occlude.view.ChunkView
import org.endera.occlude.view.Eye
import org.endera.occlude.view.HiddenBlocks
import org.endera.occlude.view.HiddenBlocksBuilder
import org.endera.occlude.world.Dimension
import org.endera.occlude.world.Kind
import org.endera.occlude.world.WorldProfile
import java.util.concurrent.Executors
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals

class BlockTracerTest {
    @Test
    fun `traces exposed blocks and hides revealed blocks that lose exposure or leave range`() {
        val profile = WorldProfile(
            "world", defaultWorldConfig(Dimension.OVERWORLD), 0, 16, 0,
            booleanArrayOf(), booleanArrayOf(), IntArray(16), 0, emptyList(), emptySet(),
        )
        val view = TestView().apply { this.profile = profile }
        fun chunk(x: Int) = ChunkView<String>(x, 0, 0, 1).apply {
            hidden = HiddenBlocksBuilder().apply {
                for (lx in 4..7) add(local(lx, 8, 4), 1, if (lx == 7) Kind.FAKE else Kind.ORE)
            }.build()
            view.chunks[ChunkView.key(x, 0)] = this
        }
        val near = chunk(0)
        near.hidden.set(0, HiddenBlocks.EXPOSED, true)
        near.hidden.set(1, HiddenBlocks.REVEALED, true)
        near.hidden.set(3, HiddenBlocks.EXPOSED, true)
        val distant = chunk(10)
        distant.hidden.set(0, HiddenBlocks.REVEALED, true)
        distant.hidden.set(2, HiddenBlocks.EXPOSED, true)
        val obfuscator = Obfuscator<String>(BooleanArray(2))
        val tracer = BlockTracer(Executors.newSingleThreadExecutor(), obfuscator, Logger.getAnonymousLogger())
        val results = tracer.collect(view, profile, Eye(8.5, 8.5, 4.5, "world"), OcclusionSource { _, _, _ -> false })
        val changes = results.associate { it.chunk to it.changes.take(it.count).toSet() }

        assertEquals(setOf(near.local(4, 8, 4), near.local(5, 8, 4).inv()), changes[near])
        assertEquals(setOf(distant.local(4, 8, 4).inv()), changes[distant])

        // Once hidden, an out-of-range chunk with no revealed entries needs no work.
        distant.hidden.set(0, HiddenBlocks.REVEALED, false)
        val next = tracer.collect(view, profile, Eye(8.5, 8.5, 4.5, "world"), OcclusionSource { _, _, _ -> false })
        assertEquals(listOf(near), next.map { it.chunk })
    }
}
