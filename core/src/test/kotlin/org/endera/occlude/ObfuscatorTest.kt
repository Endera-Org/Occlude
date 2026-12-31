package org.endera.occlude

import org.endera.occlude.config.WorldConfig
import org.endera.occlude.config.defaultWorldConfig
import org.endera.occlude.packet.BlockChanges
import org.endera.occlude.packet.Obfuscator
import org.endera.occlude.view.ChunkView
import org.endera.occlude.view.Eye
import org.endera.occlude.view.HiddenBlocks
import org.endera.occlude.view.HiddenBlocksBuilder
import org.endera.occlude.world.CompiledVein
import org.endera.occlude.world.Dimension
import org.endera.occlude.world.Kind
import org.endera.occlude.world.WorldProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObfuscatorTest {
    private val defaults = defaultWorldConfig(Dimension.OVERWORLD)

    // State 0 is air, 1 an ore and 2 a tile entity block.
    private fun profile(config: WorldConfig = defaults) = WorldProfile(
        "world", config, 0, 16, 0L,
        booleanArrayOf(false, true, false), booleanArrayOf(false, false, true),
        IntArray(16) { 0 }, 0, emptyList(), emptySet(),
    )

    private fun view(profile: WorldProfile = profile()) = TestView().apply { this.profile = profile }

    @Test
    fun `a block update opening a tunnel and refreshing the ore sends a single consistent result in either order`() {
        val obfuscator = Obfuscator<String>(booleanArrayOf(false, true, false, true))
        for (oreFirst in listOf(false, true)) {
            val view = view().apply { eye = Eye(2.5, 8.5, 4.5, "world") }
            val section = TestSection(IntArray(4096) { 3 })
            fun at(x: Int) = (8 shl 8) or (4 shl 4) or x
            for (x in 2..4) section[at(x)] = 0
            section[at(6)] = 1
            obfuscator.onChunk(view, view.profile!!, TestChunk(0, 0, listOf(section)), view.batch())
            val hidden = view.chunk(0, 0)!!.hidden
            assertFalse(hidden.has(0, HiddenBlocks.EXPOSED))

            for (wall in listOf(0, 3, 0)) {
                val changes = BlockChanges(2)
                if (oreFirst) changes.add(6, 8, 4, 1)
                changes.add(5, 8, 4, wall)
                if (!oreFirst) changes.add(6, 8, 4, 1)
                val batch = view.batch()
                obfuscator.onBlockChanges(view, view.profile!!, changes, batch)
                assertEquals(if (wall == 0) 1 else 0, changes.state[if (oreFirst) 0 else 1])
                assertEquals(wall == 0, hidden.has(0, HiddenBlocks.REVEALED))
                assertTrue(batch.isEmpty, "no conflicting follow-up for the ore in this packet")
            }
        }
    }

    @Test
    fun `mining across chunk and section boundaries reveals the real ore without player movement`() {
        val p = WorldProfile(
            "world", defaults, -64, -32, 0L, booleanArrayOf(false, true), BooleanArray(4),
            IntArray(32) { 3 }, 0, emptyList(), emptySet(),
        )
        val view = view(p).apply { eye = Eye(-2.5, -47.5, 3.5, "world") }
        val obfuscator = Obfuscator<String>(booleanArrayOf(false, true, false, true))
        val ore = TestSection(IntArray(4096) { 3 }).apply { states[3 shl 4] = 1 }
        val stone = TestSection(IntArray(4096) { 3 })
        obfuscator.onChunk(view, p, TestChunk(0, 0, listOf(stone, ore)), view.batch())
        val tunnel = TestSection(IntArray(4096) { 3 })
        for (x in 13..14) tunnel[(3 shl 4) or x] = 0
        obfuscator.onChunk(view, p, TestChunk(-1, 0, listOf(stone, tunnel)), view.batch())
        val changes = BlockChanges(1).apply { add(-1, -48, 3, 0) }
        val batch = view.batch()
        obfuscator.onBlockChanges(view, p, changes, batch)
        batch.send()
        assertEquals(listOf(listOf(0, -48, 3, 1)), view.sent.blocks)
        val hidden = view.chunk(0, 0)!!.hidden
        assertTrue(hidden.has(0, HiddenBlocks.EXPOSED))
        view.dirty = false
        obfuscator.onUnload(view, -1, 0)
        assertTrue(view.dirty)
        assertFalse(hidden.has(0, HiddenBlocks.EXPOSED))
        obfuscator.onChunk(view, p, TestChunk(-1, 0, listOf(stone, TestSection())), view.batch())
        assertTrue(hidden.has(0, HiddenBlocks.EXPOSED))
    }

    @Test
    fun `the last update wins when a packet repeats a new position`() {
        val view = view()
        val engine = Obfuscator<String>(booleanArrayOf(false, true, false))
        engine.onChunk(view, view.profile!!, TestChunk(0, 0, listOf(TestSection())), view.batch())
        val changes = BlockChanges(4).apply {
            add(4, 6, 4, 1)
            add(4, 6, 4, 0)
            add(5, 6, 4, 2)
            add(5, 6, 4, 1)
        }
        engine.onBlockChanges(view, view.profile!!, changes, view.batch())
        view.bypass = true
        engine.resync(view)
        assertEquals(listOf(listOf(5, 6, 4, 1)), view.sent.blocks)
    }

    @Test
    fun `a hidden tile keeps its tag across state changes but not across block types`() {
        val p = WorldProfile(
            "world", defaults, 0, 16, 0L, BooleanArray(4), booleanArrayOf(false, true, true, true),
            IntArray(16), 0, emptyList(), emptySet(),
        )
        val view = view(p)
        val engine = Obfuscator<String>(BooleanArray(4)) { if (it == 3) "chest" else "sign" }
        val section = TestSection().apply { states[0] = 1 }
        engine.onChunk(view, p, TestChunk(0, 0, listOf(section), mapOf(0 to "text")), view.batch())
        val tiles = view.chunk(0, 0)!!.tiles
        engine.onBlockChanges(view, p, BlockChanges(1).apply { add(0, 0, 0, 2) }, view.batch())
        assertEquals("text", tiles[0])
        engine.onBlockChanges(view, p, BlockChanges(1).apply { add(0, 0, 0, 3) }, view.batch())
        assertTrue(tiles.isEmpty())
        assertTrue(engine.onTileData(view, 0, 0, 0, "inventory"))
        view.bypass = true
        engine.resync(view)
        assertEquals(listOf(listOf(0, 0, 0) to "inventory"), view.sent.tiles)
    }

    @Test
    fun `an untouched air chunk exposes ores along its loaded neighbour`() {
        val view = view()
        val neighbour = ChunkView<String>(0, 0, 0, 1)
        neighbour.setSection(0, ChunkView.FULL)
        neighbour.hidden = HiddenBlocksBuilder().apply { add(neighbour.local(15, 8, 8), 1, Kind.ORE) }.build()
        view.chunks[ChunkView.key(0, 0)] = neighbour

        assertFalse(Obfuscator<String>(BooleanArray(3)).onChunk(view, view.profile!!, TestChunk(1, 0, listOf(TestSection())), view.batch()))

        assertTrue(neighbour.hidden.has(0, HiddenBlocks.EXPOSED))
    }

    @Test
    fun `border fakes wait for the neighbour chunk and stay out of exposed walls`() {
        val obfuscator = Obfuscator<String>(booleanArrayOf(false, true, true))
        val vein = CompiledVein(intArrayOf(-1, 2), count = 40, size = 8, minY = 2, maxY = 13)
        val view = view(WorldProfile(
            "world", defaults, 0, 16, 0L, BooleanArray(3), BooleanArray(3), IntArray(16), 0, listOf(vein), emptySet(),
        ))
        fun send(x: Int, z: Int, state: Int): Pair<TestSection, TestBatch> {
            val section = TestSection(IntArray(4096) { state })
            val batch = view.batch()
            obfuscator.onChunk(view, view.profile!!, TestChunk(x, z, listOf(section)), batch)
            return section to batch
        }
        fun ChunkView<String>.liveFakes(onBorder: (lx: Int, lz: Int) -> Boolean) = (0 until hidden.size).count { i ->
            hidden.kind[i] == Kind.FAKE && !hidden.has(i, HiddenBlocks.GONE) && !hidden.has(i, HiddenBlocks.REVEALED) &&
                onBorder(hidden.pos[i] and 15, (hidden.pos[i] shr 4) and 15)
        }

        val (section, batch) = send(0, 0, 1)
        val chunk = view.chunk(0, 0)!!
        assertTrue(batch.isEmpty)
        assertTrue(chunk.borderFakes.isNotEmpty())
        for (y in 0..15) for (i in 0..15) {
            for ((x, z) in listOf(0 to i, 15 to i, i to 0, i to 15)) assertEquals(1, section.at(x, y, z))
        }
        assertTrue(chunk.liveFakes { lx, lz -> lx in 1..14 && lz in 1..14 } > 0)

        assertTrue(send(-1, 0, 0).second.isEmpty, "An open neighbour must not get fakes in its wall")
        assertEquals(0, chunk.liveFakes { lx, _ -> lx == 0 })
        assertTrue(chunk.borderFakes.keys.none { it and 15 == 0 && (it shr 4) and 15 in 1..14 })

        assertTrue(!send(1, 0, 1).second.isEmpty, "A solid neighbour settles the fakes facing it")
        assertTrue(chunk.liveFakes { lx, lz -> lx == 15 && lz in 1..14 } > 0)
        assertEquals(0, chunk.liveFakes { _, lz -> lz == 0 || lz == 15 })
        assertFalse(send(1, 0, 0).second.isEmpty, "Resending a mined neighbour must remove exposed fakes")
        assertEquals(0, chunk.liveFakes { lx, _ -> lx == 15 })
        view.profile = profile(defaults.copy(fakeOres = defaults.fakeOres.copy(enabled = false)))
        obfuscator.resync(view)
        assertTrue(chunk.borderFakes.isEmpty())
        assertTrue(send(0, 1, 1).second.isEmpty)
    }

    @Test
    fun `queued results cannot hide ores or tiles after their feature is disabled`() {
        for (kind in listOf(Kind.ORE, Kind.TILE)) {
            val disabled = defaults.copy(ores = defaults.ores.copy(enabled = false), tiles = defaults.tiles.copy(enabled = false))
            val view = view(profile(disabled))
            val chunk = ChunkView<String>(0, 0, 0, 1)
            val local = chunk.local(4, 8, 4)
            chunk.hidden = HiddenBlocksBuilder().apply { add(local, 1, kind) }.build()
            chunk.hidden.set(0, HiddenBlocks.REVEALED, true)
            view.chunks[ChunkView.key(0, 0)] = chunk
            val batch = view.batch()

            Obfuscator<String>(BooleanArray(3)).applyVisibility(view, chunk, intArrayOf(local.inv()), 1, batch)

            assertTrue(chunk.hidden.has(0, HiddenBlocks.REVEALED))
            assertTrue(batch.isEmpty)
        }
    }

    @Test
    fun `a block entity configured as an ore also hides events and restores the most recent tag`() {
        val view = view()
        val section = TestSection().apply { states[0] = 1 }
        val packet = TestChunk(0, 0, listOf(section), mapOf(0 to "old"))
        val engine = Obfuscator<String>(booleanArrayOf(false, true, false))
        engine.onChunk(view, view.profile!!, packet, view.batch())
        assertTrue(packet.tiles.isEmpty())
        assertTrue(engine.isHiddenTile(view, 0, 0, 0))
        assertTrue(engine.onTileData(view, 0, 0, 0, "new"))
        view.bypass = true
        engine.resync(view)
        assertEquals(listOf(listOf(0, 0, 0) to "new"), view.sent.tiles)
        assertFalse(engine.isHiddenTile(view, 0, 0, 0))
    }

    @Test
    fun `hidden tiles are stripped from the packet and restored with their data on toggle`() {
        val view = view()
        val section = TestSection().apply { states[(8 shl 8) or (4 shl 4) or 4] = 2 }
        val packet = TestChunk(0, 0, listOf(section), mapOf(((8 shl 8) or (4 shl 4) or 4) to "chest"))
        val obfuscator = Obfuscator<String>(BooleanArray(3))

        assertTrue(obfuscator.onChunk(view, view.profile!!, packet, view.batch()))
        assertTrue(packet.tiles.isEmpty())
        assertEquals(0, section.at(4, 8, 4))

        view.bypass = true
        obfuscator.resync(view)

        assertEquals(listOf(listOf(4, 8, 4, 2)), view.sent.blocks)
        assertEquals(listOf(listOf(4, 8, 4) to "chest"), view.sent.tiles)
    }

    @Test
    fun `bypass preserves tile data without changing the outgoing packet`() {
        val view = view().apply { bypass = true }
        val section = TestSection().apply { states[(8 shl 8) or (4 shl 4) or 4] = 2 }
        val packet = TestChunk(0, 0, listOf(section), mapOf(((8 shl 8) or (4 shl 4) or 4) to "chest"))

        assertFalse(Obfuscator<String>(BooleanArray(3)).onChunk(view, view.profile!!, packet, view.batch()))

        val chunk = view.chunk(0, 0)!!
        assertEquals("chest", chunk.tiles[chunk.local(4, 8, 4)])
        assertEquals("chest", packet.tiles.single().second)
        assertEquals(2, section.at(4, 8, 4))
        assertTrue(chunk.hidden.has(0, HiddenBlocks.REVEALED))
    }
}
