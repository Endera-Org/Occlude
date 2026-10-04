package org.endera.rayedantixray.world

import kotlin.random.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.BitSet

/**
 * Deterministic fake ore veins. The same chunk always yields the same candidate positions,
 * so relogging or reloading a chunk can't expose fakes by making them move.
 * Overlapping spheres form irregular ore clusters, similar to vanilla's ore feature.
 * Candidates outside the chunk's safe interior are discarded, never clamped onto an edge.
 */
object FakeOres {
    fun interface Placer {
        fun place(lx: Int, y: Int, lz: Int, vein: CompiledVein)
    }

    fun generate(seed: Long, chunkX: Int, chunkZ: Int, veins: List<CompiledVein>, placer: Placer) {
        veins.forEachIndexed { index, vein ->
            if (vein.maxY < vein.minY || vein.size <= 0 || vein.count <= 0) return@forEachIndexed
            val random = Random(seed xor (chunkX * 341873128712L) xor (chunkZ * 132897987541L) xor (index * -7046029254386353131L))
            val size = vein.size.coerceAtMost(64)
            val placed = BitSet()
            repeat(vein.count) {
                val originX = random.nextInt(1, 15) + 0.5
                val originY = sampleHeight(random, vein) + 0.5
                val originZ = random.nextInt(1, 15) + 0.5
                if (size == 1) {
                    val y = floor(originY).toInt()
                    val local = ((y - vein.minY) shl 8) or (originZ.toInt() shl 4) or originX.toInt()
                    if (!placed[local]) {
                        placed.set(local)
                        placer.place(originX.toInt(), y, originZ.toInt(), vein)
                    }
                    return@repeat
                }
                val angle = random.nextDouble() * PI
                val dx = sin(angle) * size / 8.0
                val dz = cos(angle) * size / 8.0
                val startY = originY + random.nextInt(-1, 2)
                val endY = originY + random.nextInt(-1, 2)

                repeat(size) { step ->
                    val progress = step.toDouble() / (size - 1)
                    val cx = originX + dx * (1.0 - 2.0 * progress)
                    val cy = startY + (endY - startY) * progress
                    val cz = originZ + dz * (1.0 - 2.0 * progress)
                    val radius = ((sin(PI * progress) + 1.0) * random.nextDouble() * size / 16.0 + 1.0) / 2.0
                    for (x in maxOf(1, floor(cx - radius).toInt())..minOf(14, floor(cx + radius).toInt())) {
                        val nx = (x + 0.5 - cx) / radius
                        for (y in maxOf(vein.minY, floor(cy - radius).toInt())..minOf(vein.maxY, floor(cy + radius).toInt())) {
                            val ny = (y + 0.5 - cy) / radius
                            if (nx * nx + ny * ny >= 1.0) continue
                            for (z in maxOf(1, floor(cz - radius).toInt())..minOf(14, floor(cz + radius).toInt())) {
                                val nz = (z + 0.5 - cz) / radius
                                if (nx * nx + ny * ny + nz * nz >= 1.0) continue
                                val local = ((y - vein.minY) shl 8) or (z shl 4) or x
                                if (placed[local]) continue
                                placed.set(local)
                                placer.place(x, y, z, vein)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Inverse triangular CDF supports both a central peak and a bias towards either depth limit. */
    private fun sampleHeight(random: Random, vein: CompiledVein): Int {
        val peak = vein.peakY ?: return random.nextInt(vein.minY, vein.maxY + 1)
        val low = vein.minY.toDouble()
        val high = vein.maxY + 1.0
        val mode = peak.coerceIn(vein.minY, vein.maxY).toDouble()
        val width = high - low
        val u = random.nextDouble()
        val height = if (u < (mode - low) / width) low + sqrt(u * width * (mode - low))
        else high - sqrt((1.0 - u) * width * (high - mode))
        return floor(height).toInt().coerceIn(vein.minY, vein.maxY)
    }
}
