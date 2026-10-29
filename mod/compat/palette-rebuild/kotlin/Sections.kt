package org.endera.occlude.mod

import net.minecraft.world.level.chunk.LevelChunkSection

/**
 * A copied 1.21.1 palette still resizes the live container it was copied from, so a section
 * gets a container of its own before we write to it.
 */
fun writable(section: LevelChunkSection): LevelChunkSection {
    val source = section.states
    val states = source.recreate()
    for (y in 0..15) for (z in 0..15) for (x in 0..15) states.getAndSetUnchecked(x, y, z, source.get(x, y, z))
    return LevelChunkSection(states, section.biomes)
}
