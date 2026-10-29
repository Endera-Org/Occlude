package org.endera.occlude.mod

import net.minecraft.world.level.chunk.LevelChunkSection

/** Copied palettes resize their own container here, so section copies take writes as they are. */
fun writable(section: LevelChunkSection): LevelChunkSection = section
