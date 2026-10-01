package org.endera.rayedantixray

import org.endera.rayedantixray.view.ChunkView
import org.endera.rayedantixray.view.HiddenBlocks
import org.endera.rayedantixray.view.HiddenBlocksBuilder
import org.endera.rayedantixray.world.CompiledVein
import org.endera.rayedantixray.world.FakeOres
import org.endera.rayedantixray.world.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ViewDataTest {
    @Test
    fun `occlusion bits survive switching between uniform and mixed sections`() {
        val chunk = ChunkView(0, 0, minY = -64, sectionCount = 24)
        chunk.setSection(0, ChunkView.FULL)
        assertTrue(chunk.isOccluding(3, -60, 7))

        chunk.setOccluding(3, -60, 7, false)
        assertFalse(chunk.isOccluding(3, -60, 7))
        assertTrue(chunk.isOccluding(4, -60, 7))

        chunk.setOccluding(15, 319, 15, true)
        assertTrue(chunk.isOccluding(15, 319, 15))
        assertFalse(chunk.isOccluding(14, 319, 15))
        assertFalse(chunk.isOccluding(0, 400, 0))
    }

    @Test
    fun `hidden blocks stay sorted and searchable after a merge`() {
        fun blocks(vararg entries: Triple<Int, Int, Byte>) = HiddenBlocksBuilder().apply {
            entries.forEach { (local, real, kind) -> add(local, real, kind) }
        }.build()
        val base = blocks(Triple(900, 11, Kind.ORE), Triple(5, 12, Kind.TILE), Triple(300, 13, Kind.FAKE))
        base.set(1, HiddenBlocks.REVEALED, true)
        // 300 is already present and keeps its entry, the duplicate 1000 is added once.
        val hidden = base.merged(blocks(Triple(1000, 16, Kind.ORE), Triple(400, 14, Kind.ORE), Triple(300, 15, Kind.ORE), Triple(1000, 16, Kind.ORE)))

        assertEquals(listOf(5, 300, 400, 900, 1000), hidden.pos.toList())
        assertEquals(listOf(12, 13, 14, 11, 16), hidden.real.toList())
        assertTrue(hidden.has(1, HiddenBlocks.REVEALED))
        assertEquals(2, hidden.indexOf(400))
        assertEquals(-1, hidden.indexOf(401))

        hidden.set(2, HiddenBlocks.REVEALED, true)
        assertTrue(hidden.has(2, HiddenBlocks.REVEALED))
        hidden.set(2, HiddenBlocks.REVEALED, false)
        assertFalse(hidden.has(2, HiddenBlocks.REVEALED))
    }

    @Test
    fun `fake veins are deterministic and keep off chunk borders`() {
        val vein = CompiledVein(fakeState = 1, replaces = BooleanArray(2), count = 5, size = 8, minY = -60, maxY = 10)
        fun positions(seed: Long) = buildList {
            FakeOres.generate(seed, 4, -9, listOf(vein)) { x, y, z, _ -> add(Triple(x, y, z)) }
        }

        val first = positions(42)
        assertEquals(first, positions(42))
        assertTrue(first != positions(43))
        assertEquals(5 * 8, first.size)
        assertTrue(first.all { (x, y, z) -> x in 1..14 && z in 1..14 && y in -60..10 })
    }
}
