package org.endera.occlude.world

enum class Dimension { OVERWORLD, NETHER, END }

/**
 * A loaded world as profiles see it. [id] is what eye positions carry and names the config file:
 * the world name on Paper, the dimension key such as `minecraft:the_nether` on mods.
 * [maxY] is exclusive.
 */
class WorldInfo(val id: String, val dimension: Dimension, val minY: Int, val maxY: Int, val seed: Long) {
    /** `world` stays `world`, `minecraft:the_nether` becomes `the_nether`, `mymod:moon` becomes `mymod_moon`. */
    val fileName get() = id.removePrefix("minecraft:").replace(':', '_')
}
