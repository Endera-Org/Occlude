package org.endera.occlude

import org.endera.occlude.world.CompiledVein
import org.endera.occlude.world.FakeOres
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
    fun `clusters are deterministic varied thick and free of duplicate candidates`() {
        val vein = CompiledVein(intArrayOf(1), 1, 16, -63, 100)
        val clusters = (0 until 200).map { generate(vein, it) }
        assertEquals(clusters, (0 until 200).map { generate(vein, it) })
        assertNotEquals(clusters, (0 until 200).map { generate(vein, it, seed = 4321) })
        assertTrue(clusters.map { it.size }.distinct().size > 5, "Cluster block counts should vary")
        for (blocks in clusters) {
            assertEquals(blocks.size, blocks.toSet().size)
            assertTrue(blocks.all { it.x in 0..15 && it.z in 0..15 && it.y in -63..100 })
        }
        assertTrue(clusters.count { blocks ->
            val positions = blocks.toSet()
            blocks.any { b -> Block(b.x + 1, b.y, b.z) in positions &&
                Block(b.x, b.y + 1, b.z) in positions && Block(b.x + 1, b.y + 1, b.z) in positions }
        } > 100, "Most veins should have thickness, rather than a thin random walk")
    }

    @Test
    fun `veins continue across chunk borders without thinning out`() {
        val vein = CompiledVein(intArrayOf(1), 4, 16, -63, 100)
        val chunks = (0 until 600).map { generate(vein, it) }
        val perColumn = IntArray(16)
        chunks.forEach { blocks -> blocks.forEach { perColumn[it.x]++ } }
        val average = perColumn.average()
        assertTrue(perColumn.all { it > average * 0.85 && it < average * 1.15 }, perColumn.joinToString())
        val joined = (0 until 599).count { chunk ->
            val next = chunks[chunk + 1].toSet()
            chunks[chunk].any { it.x == 15 && Block(0, it.y, it.z) in next }
        }
        assertTrue(joined > 300, "Veins should run through the seam between neighbouring chunks, joined=$joined")
    }

    @Test
    fun `veins starting above the ceiling are skipped`() {
        val open = (0 until 200).flatMap { generate(CompiledVein(intArrayOf(1), 4, 8, 0, 99), it) }
        val capped = (0 until 200).flatMap { generate(CompiledVein(intArrayOf(1), 4, 8, 0, 99, ceiling = 40), it) }
        assertTrue(open.any { it.y > 60 })
        assertTrue(capped.isNotEmpty() && capped.all { it.y <= 43 })
        assertTrue(capped.size < open.size * 0.6)
    }

    @Test
    fun `height peaks bias deposits while legacy entries stay uniform`() {
        fun heights(peak: Int?) = (0 until 6000).map { chunk ->
            generate(CompiledVein(intArrayOf(1), 1, 1, 0, 99, peak), chunk).single().y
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
        val vein = CompiledVein(intArrayOf(1), 10, 16, -60, -60, -100)
        val blocks = generate(vein)
        assertTrue(blocks.isNotEmpty())
        assertTrue(blocks.all { it.y == -60 })
        assertEquals(blocks.size, blocks.toSet().size)
        assertTrue(generate(CompiledVein(intArrayOf(1), 1, 8, 10, 9)).isEmpty())
        assertTrue(generate(CompiledVein(intArrayOf(1), 0, 8, 0, 20)).isEmpty())
        assertTrue(generate(CompiledVein(intArrayOf(1), 1, 0, 0, 20)).isEmpty())
    }
}
