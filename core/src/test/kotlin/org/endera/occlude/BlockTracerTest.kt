package org.endera.occlude

import org.endera.occlude.config.defaultWorldConfig
import org.endera.occlude.packet.BlockChanges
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
import java.util.concurrent.TimeUnit
import java.util.logging.Logger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BlockTracerTest {
    private val profile = WorldProfile(
        "world", defaultWorldConfig(Dimension.OVERWORLD), 0, 16, 0,
        booleanArrayOf(false, true, false), BooleanArray(3), IntArray(16) { 2 }, 0, emptyList(), emptySet(),
    )
    private val engine = Obfuscator<String>(booleanArrayOf(false, true, true))

    /** Run the real worker, but hold the Netty callback until after simulated world updates. */
    private fun withTracer(run: (TestView, (Eye) -> Unit, ArrayDeque<Runnable>) -> Unit) {
        val queue = ArrayDeque<Runnable>()
        val view = TestView { queue.addLast(it) }.also { it.profile = profile }
        val pool = Executors.newSingleThreadExecutor()
        try {
            val tracer = BlockTracer(pool, engine, Logger.getAnonymousLogger())
            run(view, { eye ->
                view.eye = eye
                tracer.tick(view, eye)
                pool.submit {}.get(5, TimeUnit.SECONDS)
            }, queue)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `a tiny final step across the range limit reveals ore even when no blocks changed`() = withTracer { view, tick, queue ->
        val ore = TestSection().apply { states[(8 shl 8) or (4 shl 4) or 4] = 1 }
        engine.onChunk(view, profile, TestChunk(4, 0, listOf(ore)), view.batch())
        for (x in 0..3) engine.onChunk(view, profile, TestChunk(x, 0, listOf(TestSection())), view.batch())
        tick(Eye(4.49, 8.5, 4.5, "world"))
        assertTrue(queue.isEmpty())
        assertFalse(view.dirty)
        tick(Eye(4.51, 8.5, 4.5, "world"))
        queue.removeFirst().run()
        assertEquals(listOf(listOf(68, 8, 4, 1)), view.sent.blocks)
    }

    @Test
    fun `a stale worker cannot undo a tunnel being closed or reopened while standing still`() = withTracer { view, tick, queue ->
        val eye = Eye(2.5, 8.5, 4.5, "world")
        val section = TestSection().apply { states[(8 shl 8) or (4 shl 4) or 7] = 1 }
        engine.onChunk(view, profile, TestChunk(0, 0, listOf(section)), view.batch())
        fun wall(state: Int) {
            val batch = view.batch()
            engine.onBlockChanges(view, profile, BlockChanges(1).apply { add(4, 8, 4, state) }, batch)
            batch.send()
        }
        tick(eye)
        wall(2)
        queue.removeFirst().run()
        assertTrue(view.sent.blocks.isEmpty(), "queued reveal behind a new wall")
        wall(0)
        tick(eye)
        queue.removeFirst().run()
        assertEquals(listOf(listOf(7, 8, 4, 1)), view.sent.blocks)
        wall(2)
        tick(eye)
        wall(0)
        queue.removeFirst().run()
        assertEquals(1, view.sent.blocks.size, "queued hide after the wall was mined")
        tick(eye)
        assertTrue(queue.isEmpty())
        assertFalse(view.tracing.get())
    }

    @Test
    fun `stationary client sees exactly the first ore through repeated mining and rebuilding`() = withTracer { view, tick, queue ->
        // A straight tunnel with its first two cells open. Reconstruct the client from
        // actual rewritten packets and follow-ups, independent of any internal flags.
        val eye = Eye(1.5, 8.5, 4.5, "world")
        val random = Random(9348)
        val world = IntArray(16) { if (it >= 2) 1 else 0 }
        val client = IntArray(16)
        val offset = (8 shl 8) or (4 shl 4)
        fun sendChunk() {
            val section = TestSection(IntArray(4096) { 2 })
            world.copyInto(section.states, offset)
            engine.onChunk(view, profile, TestChunk(0, 0, listOf(section)), view.batch())
            section.states.copyInto(client, 0, offset, offset + 16)
        }
        fun receive() {
            for ((x, _, _, state) in view.sent.blocks) client[x] = state
            view.sent.blocks.clear()
        }
        sendChunk()
        repeat(250) { step ->
            if (step % 25 == 0) sendChunk()
            tick(eye)
            // Advance the packet stream before the worker's result reaches Netty.
            val changes = BlockChanges(6)
            repeat(random.nextInt(1, 7)) {
                val x = random.nextInt(2, 16)
                world[x] = random.nextInt(3)
                changes.add(x, 8, 4, world[x])
            }
            val batch = view.batch()
            engine.onBlockChanges(view, profile, changes, batch)
            for (i in 0 until changes.size) client[changes.x[i]] = changes.state[i]
            batch.send()
            while (queue.isNotEmpty()) queue.removeFirst().run()
            receive()
            tick(eye)
            while (queue.isNotEmpty()) queue.removeFirst().run()
            receive()
            val front = world.indexOfFirst { it != 0 }
            for (x in world.indices) {
                val expected = if (world[x] == 1 && x != front) 2 else world[x]
                assertEquals(expected, client[x], "packet $step, x=$x")
            }
        }
    }

    @Test
    fun `a queued trace from a previous chunk cannot affect a replacement at identical coordinates`() = withTracer { view, tick, queue ->
        val eye = Eye(2.5, 8.5, 4.5, "world")
        val section = TestSection().apply { states[(8 shl 8) or (4 shl 4) or 7] = 1 }
        engine.onChunk(view, profile, TestChunk(0, 0, listOf(section)), view.batch())
        tick(eye)
        engine.onUnload(view, 0, 0)
        engine.onChunk(view, profile, TestChunk(0, 0, listOf(TestSection())), view.batch())
        queue.removeFirst().run()
        assertTrue(view.sent.blocks.isEmpty())
        assertTrue(view.dirty)
    }

    @Test
    fun `traces exposed blocks and hides revealed blocks that lose exposure or leave range`() {
        val view = TestView().also { it.profile = profile }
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
