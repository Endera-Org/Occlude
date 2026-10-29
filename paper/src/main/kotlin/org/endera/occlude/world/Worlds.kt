package org.endera.occlude.world

import org.bukkit.World

fun World.info() = WorldInfo(
    id = name,
    dimension = when (environment) {
        World.Environment.NETHER -> Dimension.NETHER
        World.Environment.THE_END -> Dimension.END
        else -> Dimension.OVERWORLD
    },
    minY = minHeight,
    maxY = maxHeight,
    seed = seed,
)
