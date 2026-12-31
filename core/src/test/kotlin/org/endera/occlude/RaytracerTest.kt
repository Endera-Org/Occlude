package org.endera.occlude

import org.endera.occlude.trace.OcclusionSource
import org.endera.occlude.trace.Raytracer
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RaytracerTest {
    private fun solid(vararg blocks: Triple<Int, Int, Int>): OcclusionSource {
        val set = blocks.toSet()
        return OcclusionSource { x, y, z -> Triple(x, y, z) in set }
    }

    @Test
    fun `a complete wall rules out the face without tracing eight more rays`() {
        var lookups = 0
        val wall = OcclusionSource { x, _, _ -> lookups++; x == 4 }
        assertFalse(Raytracer.canSeeBlock(wall, 0.5, 1.5, 0.5, 8, 1, 0))
        assertTrue(lookups < 10, "Expected one walk plus the coverage check, got $lookups lookups")
    }

    @Test
    fun `projected blockers agree with all nine face samples in varied terrain`() {
        val random = Random(93456)
        val samples = doubleArrayOf(0.001, 0.5, 0.999)
        val cells = BooleanArray(32 * 32 * 32)
        val source = OcclusionSource { x, y, z ->
            cells[((x and 31) shl 10) or ((y and 31) shl 5) or (z and 31)]
        }
        repeat(10_000) { trial ->
            if (trial % 100 == 0) for (i in cells.indices) cells[i] = random.nextInt(8) == 0
            val base = if (trial % 2 == 0) 29_000_000 else -29_000_000
            val x = base + random.nextInt(-24, 25)
            val y = random.nextInt(-24, 25)
            val z = base + random.nextInt(-24, 25)
            val ex = base + if (trial % 3 == 0) 0.0 else random.nextDouble()
            val ey = random.nextDouble()
            val ez = base + random.nextDouble()
            fun visible(): Boolean {
                if (ex >= x && ex <= x + 1 && ey >= y && ey <= y + 1 && ez >= z && ez <= z + 1) return true
                for (u in samples) for (v in samples) {
                    if (ex < x && !source.isOccluding(x - 1, y, z) &&
                        Raytracer.clearLine(source, ex, ey, ez, x.toDouble(), y + u, z + v)) return true
                    if (ex > x + 1 && !source.isOccluding(x + 1, y, z) &&
                        Raytracer.clearLine(source, ex, ey, ez, x + 1.0, y + u, z + v)) return true
                    if (ey < y && !source.isOccluding(x, y - 1, z) &&
                        Raytracer.clearLine(source, ex, ey, ez, x + u, y.toDouble(), z + v)) return true
                    if (ey > y + 1 && !source.isOccluding(x, y + 1, z) &&
                        Raytracer.clearLine(source, ex, ey, ez, x + u, y + 1.0, z + v)) return true
                    if (ez < z && !source.isOccluding(x, y, z - 1) &&
                        Raytracer.clearLine(source, ex, ey, ez, x + u, y + v, z.toDouble())) return true
                    if (ez > z + 1 && !source.isOccluding(x, y, z + 1) &&
                        Raytracer.clearLine(source, ex, ey, ez, x + u, y + v, z + 1.0)) return true
                }
                return false
            }
            assertEquals(visible(), Raytracer.canSeeBlock(source, ex, ey, ez, x, y, z), "trial $trial")
        }
    }

    @Test
    fun `ore in open air is visible`() {
        assertTrue(Raytracer.canSeeBlock(solid(), 0.5, 1.6, 0.5, 5, 1, 0))
    }

    @Test
    fun `wall between eye and ore hides it`() {
        val wall = (-3..3).flatMap { y -> (-3..3).map { z -> Triple(3, y, z) } }.toTypedArray()
        assertFalse(Raytracer.canSeeBlock(solid(*wall), 0.5, 1.6, 0.5, 5, 1, 0))
    }

    @Test
    fun `ore buried on the facing side is hidden even with a clear path around it`() {
        // Only the far side of the ore is open, which the eye can't look at.
        val cover = arrayOf(Triple(4, 1, 0), Triple(5, 0, 0), Triple(5, 2, 0), Triple(5, 1, -1), Triple(5, 1, 1))
        assertFalse(Raytracer.canSeeBlock(solid(*cover), 0.5, 1.6, 0.5, 5, 1, 0))
    }

    @Test
    fun `ore peeking around a corner is visible`() {
        val wall = (-3..3).flatMap { y -> (-3..0).map { z -> Triple(3, y, z) } }.toTypedArray()
        assertTrue(Raytracer.canSeeBlock(solid(*wall), 0.5, 1.6, 0.5, 5, 1, 1))
    }

    @Test
    fun `a narrow visible strip of ore is enough but a fully covered face stays hidden`() {
        val wall = OcclusionSource { x, _, z -> x == 3 && z <= 0 }
        // At this angle only the last 5% of the face clears the wall.
        assertTrue(Raytracer.canSeeBlock(wall, 0.5, 1.5, -0.1875, 5, 1, 1))
        assertFalse(Raytracer.canSeeBlock(wall, 0.5, 1.5, -0.30, 5, 1, 1))
    }

    @Test
    fun `offset steps leave the middle of an ore edge visible while covering every corner and center`() {
        // The ore sits flush with a wall at x=6. Only a strip near z=3 is visible.
        val steps = OcclusionSource { x, y, z ->
            x == 6 || (x == 2 && y == 0 && z == 1) || (x == 3 && y == 1 && z == 2)
        }
        assertTrue(Raytracer.clearLine(steps, 0.5, 1.62, 0.5, 6.0, 0.5, 3.001))
        assertTrue(Raytracer.canSeeBlock(steps, 0.5, 1.62, 0.5, 6, 0, 3))
        val closed = OcclusionSource { x, y, z -> x == 4 || steps.isOccluding(x, y, z) }
        assertFalse(Raytracer.canSeeBlock(closed, 0.5, 1.62, 0.5, 6, 0, 3))
    }

    @Test
    fun `a grazing ray stops at the ore face without entering the wall beside it`() {
        val wall = OcclusionSource { x, _, z -> x == 5 && z in 0..5 }
        assertTrue(Raytracer.canSeeBlock(wall, 4.9999, 1.5, 0.5, 5, 1, 5))
        assertTrue(Raytracer.canSeeBlock(wall, 6.0001, 1.5, 0.5, 5, 1, 5))
        assertFalse(Raytracer.canSeeBlock(wall, 5.01, 1.5, 0.5, 5, 1, 5))
    }

    @Test
    fun `diagonal rays can graze one block in either direction but cannot cross a closed seam`() {
        val corner = solid(Triple(-1, -60, 0))
        val seam = solid(Triple(-1, -60, 0), Triple(0, -60, -1))
        for ((a, b) in listOf(-0.5 to 0.5, 0.5 to -0.5)) {
            assertTrue(Raytracer.clearLine(corner, a, -59.5, a, b, -59.5, b))
            assertFalse(Raytracer.clearLine(seam, a, -59.5, a, b, -59.5, b))
        }
    }

    @Test
    fun `corner crossing needs a connected route between all three grid planes`() {
        val open = solid(Triple(1, 0, 0), Triple(0, 1, 0), Triple(1, 0, 1))
        val closed = solid(Triple(1, 0, 0), Triple(0, 1, 0), Triple(1, 0, 1), Triple(0, 1, 1))
        for ((a, b) in listOf(0.5 to 1.5, 1.5 to 0.5)) {
            assertTrue(Raytracer.clearLine(open, a, a, a, b, b, b))
            assertFalse(Raytracer.clearLine(closed, a, a, a, b, b, b))
        }
    }

    @Test
    fun `line ending at a wall is clear from either side but one ending inside is blocked`() {
        val wall = solid(Triple(2, 0, 0))
        assertTrue(Raytracer.clearLine(wall, 0.5, 0.5, 0.5, 2.0, 0.5, 0.5))
        assertTrue(Raytracer.clearLine(wall, 4.5, 0.5, 0.5, 3.0, 0.5, 0.5))
        assertFalse(Raytracer.clearLine(wall, 0.5, 0.5, 0.5, 2.01, 0.5, 0.5))
        assertFalse(Raytracer.clearLine(wall, 4.5, 0.5, 0.5, 2.99, 0.5, 0.5))
    }

    @Test
    fun `eye stuck inside a block still sees out`() {
        assertTrue(Raytracer.canSeeBlock(solid(Triple(0, 1, 0)), 0.5, 1.6, 0.5, 5, 1, 0))
    }

    @Test
    fun `entity behind a pillar shows once any corner clears it`() {
        val pillar = (0..3).map { y -> Triple(3, y, 0) }.toTypedArray()
        val source = solid(*pillar)
        assertFalse(Raytracer.canSeeBox(source, 0.5, 1.6, 0.5, 5.3, 0.0, 0.3, 5.7, 1.8, 0.7))
        assertTrue(Raytracer.canSeeBox(source, 0.5, 1.6, 0.5, 5.3, 0.0, 0.3, 5.7, 1.8, 1.7))
    }

    @Test
    fun `entity shows through a window even when the box center and all corners are obscured`() {
        val wall = OcclusionSource { x, y, z -> x == 4 && (y != 1 || z != 1) }
        assertFalse(Raytracer.clearLine(wall, 0.5, 1.5, 0.5, 6.0, 1.5, 1.2))
        assertTrue(Raytracer.canSeeBox(wall, 0.5, 1.5, 0.5, 5.0, 0.0, 0.3, 7.0, 3.0, 2.1))
    }
}
