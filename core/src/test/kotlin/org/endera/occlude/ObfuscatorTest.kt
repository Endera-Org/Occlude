package org.endera.occlude

import org.endera.occlude.config.WorldConfig
import org.endera.occlude.config.defaultWorldConfig
import org.endera.occlude.packet.Obfuscator
import org.endera.occlude.view.ChunkView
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
