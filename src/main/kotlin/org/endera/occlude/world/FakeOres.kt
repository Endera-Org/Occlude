package org.endera.occlude.world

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
 * Veins belong to the chunk of their origin and spill into its neighbours, so each chunk
 * replays the veins of the surrounding 3x3 and keeps the blocks that land inside it.
 */
object FakeOres {
    fun interface Placer {
        fun place(lx: Int, y: Int, lz: Int, vein: CompiledVein)
    }

    fun generate(seed: Long, chunkX: Int, chunkZ: Int, veins: List<CompiledVein>, placer: Placer) {
        val placed = BitSet()
        veins.forEachIndexed { index, vein ->
            if (vein.maxY < vein.minY || vein.size <= 0 || vein.count <= 0) return@forEachIndexed
            val size = vein.size.coerceAtMost(64)
            placed.clear()
            for (ox in -1..1) for (oz in -1..1) {
                val random = Random(
                    seed xor ((chunkX + ox) * 341873128712L) xor ((chunkZ + oz) * 132897987541L) xor (index * -7046029254386353131L)
                )
                repeat(vein.count) {
                    val originX = ox * 16 + random.nextInt(16) + 0.5
                    val height = sampleHeight(random, vein)
                    val originY = height + 0.5
                    val originZ = oz * 16 + random.nextInt(16) + 0.5
                    if (height > vein.ceiling) return@repeat
                    if (size == 1) {
                        val x = floor(originX).toInt()
                        val y = floor(originY).toInt()
                        val z = floor(originZ).toInt()
                        if (x !in 0..15 || z !in 0..15) return@repeat
                        val local = ((y - vein.minY) shl 8) or (z shl 4) or x
                        if (!placed[local]) {
                            placed.set(local)
                            placer.place(x, y, z, vein)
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
                        for (x in maxOf(0, floor(cx - radius).toInt())..minOf(15, floor(cx + radius).toInt())) {
                            val nx = (x + 0.5 - cx) / radius
                            for (y in maxOf(vein.minY, floor(cy - radius).toInt())..minOf(vein.maxY, floor(cy + radius).toInt())) {
                                val ny = (y + 0.5 - cy) / radius
                                if (nx * nx + ny * ny >= 1.0) continue
                                for (z in maxOf(0, floor(cz - radius).toInt())..minOf(15, floor(cz + radius).toInt())) {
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
