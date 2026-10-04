package org.endera.rayedantixray

import org.endera.rayedantixray.world.CompiledVein
import org.endera.rayedantixray.world.FakeOres
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FakeOresTest {
    private data class Block(val x: Int, val y: Int, val z: Int)

    private fun generate(vein: CompiledVein, chunk: Int = 0, seed: Long = 1234) = buildList {
        FakeOres.generate(seed, chunk, -5, listOf(vein)) { x, y, z, _ -> add(Block(x, y, z)) }
    }

    @Test
    fun `clusters are deterministic compact varied and free of duplicate candidates`() {
        val vein = CompiledVein(1, booleanArrayOf(true), 1, 16, -63, 100)
        val clusters = (0 until 200).map { generate(vein, it) }
        assertEquals(clusters, (0 until 200).map { generate(vein, it) })
        assertNotEquals(clusters, (0 until 200).map { generate(vein, it, seed = 4321) })
        assertTrue(clusters.map { it.size }.distinct().size > 5, "Cluster block counts should vary")
        for (blocks in clusters) {
            assertEquals(blocks.size, blocks.toSet().size)
            assertTrue(blocks.all { it.x in 1..14 && it.z in 1..14 && it.y in -63..100 })
            if (blocks.isEmpty()) continue
            assertTrue(blocks.maxOf { it.x } - blocks.minOf { it.x } <= 7)
            assertTrue(blocks.maxOf { it.z } - blocks.minOf { it.z } <= 7)
            assertTrue(blocks.maxOf { it.y } - blocks.minOf { it.y } <= 5)
        }
        assertTrue(clusters.count { blocks ->
            val positions = blocks.toSet()
            blocks.any { b -> Block(b.x + 1, b.y, b.z) in positions &&
                Block(b.x, b.y + 1, b.z) in positions && Block(b.x + 1, b.y + 1, b.z) in positions }
        } > 100, "Most veins should have thickness, rather than a thin random walk")
    }

    @Test
    fun `height peaks bias deposits while legacy entries stay uniform`() {
        fun heights(peak: Int?) = (0 until 6000).map { chunk ->
            generate(CompiledVein(1, booleanArrayOf(true), 1, 1, 0, 99, peak), chunk).single().y
        }
        val uniform = heights(null)
        val low = heights(0)
        val high = heights(99)
        val middle = heights(50)
        assertTrue(uniform.average() in 47.0..52.0)
        assertTrue(low.average() in 30.0..36.0)
        assertTrue(high.average() in 63.0..69.0)
        assertTrue(middle.count { it in 40..59 } > 3 * middle.count { it < 10 || it >= 90 })
    }

    @Test
    fun `thin height bands and disabled entries are safe`() {
        val vein = CompiledVein(1, booleanArrayOf(true), 10, 16, -60, -60, -100)
        val blocks = generate(vein)
        assertTrue(blocks.isNotEmpty())
        assertTrue(blocks.all { it.y == -60 })
        assertEquals(blocks.size, blocks.toSet().size)
        assertTrue(generate(CompiledVein(1, booleanArrayOf(true), 1, 8, 10, 9)).isEmpty())
        assertTrue(generate(CompiledVein(1, booleanArrayOf(true), 0, 8, 0, 20)).isEmpty())
        assertTrue(generate(CompiledVein(1, booleanArrayOf(true), 1, 0, 0, 20)).isEmpty())
    }
}
