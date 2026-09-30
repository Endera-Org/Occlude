package org.endera.rayedantixray

import org.endera.rayedantixray.trace.OcclusionSource
import org.endera.rayedantixray.trace.Raytracer
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RaytracerTest {
    private fun solid(vararg blocks: Triple<Int, Int, Int>): OcclusionSource {
        val set = blocks.toSet()
        return OcclusionSource { x, y, z -> Triple(x, y, z) in set }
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
}
