package org.endera.rayedantixray.world

import kotlin.random.Random

/**
 * Deterministic fake ore veins. The same chunk always yields the same candidate positions,
 * so relogging or reloading a chunk can't expose fakes by making them move.
 * Veins stay one block away from chunk borders so all neighbours are known when placing.
 */
object FakeOres {
    fun interface Placer {
        fun place(lx: Int, y: Int, lz: Int, vein: CompiledVein)
    }

    fun generate(seed: Long, chunkX: Int, chunkZ: Int, veins: List<CompiledVein>, placer: Placer) {
        veins.forEachIndexed { index, vein ->
            if (vein.maxY < vein.minY || vein.size <= 0) return@forEachIndexed
            val random = Random(seed xor (chunkX * 341873128712L) xor (chunkZ * 132897987541L) xor (index * -7046029254386353131L))
            repeat(vein.count) {
                var x = random.nextInt(1, 15)
                var y = random.nextInt(vein.minY, vein.maxY + 1)
                var z = random.nextInt(1, 15)
                repeat(vein.size) {
                    placer.place(x, y, z, vein)
                    when (random.nextInt(3)) {
                        0 -> x = (x + if (random.nextBoolean()) 1 else -1).coerceIn(1, 14)
                        1 -> y = (y + if (random.nextBoolean()) 1 else -1).coerceIn(vein.minY, vein.maxY)
                        else -> z = (z + if (random.nextBoolean()) 1 else -1).coerceIn(1, 14)
                    }
                }
            }
        }
    }
}
