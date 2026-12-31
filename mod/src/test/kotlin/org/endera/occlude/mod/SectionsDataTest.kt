package org.endera.occlude.mod

import net.minecraft.SharedConstants
import net.minecraft.core.Holder
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunkSection
import net.minecraft.world.level.chunk.PalettedContainerRO
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SectionsDataTest {
    companion object {
        init {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
    }

    private val stone = Blocks.STONE.defaultBlockState()
    private val ore = Blocks.DIAMOND_ORE.defaultBlockState()

    // The biome writer is independent of the block palette. Omit those bytes in both
    // samples so this test can use vanilla's section writer without a server or a world.
    @Suppress("UNCHECKED_CAST")
    private val biomes = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(PalettedContainerRO::class.java),
    ) { _, _, _ -> null } as PalettedContainerRO<Holder<Biome>>

    private fun snapshot(initial: BlockState) = arrayOf(LevelChunkSection(blockPalette(initial), biomes))
    private fun viewer(sections: Array<LevelChunkSection>) = SectionsData(0, 0, sections, emptyList<Any>())

    @Test
    fun maskingASectionLeavesTheSharedSnapshotIntactForTheNextViewer() {
        val shared = snapshot(stone)
        shared[0].setBlockState(5, 4, 3, ore, false)
        val original = viewer(shared).encode()
        val index = (4 shl 8) or (3 shl 4) or 5
        val masked = viewer(shared)
        masked.section(0)[index] = Block.getId(stone)
        assertContentEquals(viewer(snapshot(stone)).encode(), masked.encode())

        val next = viewer(shared)
        assertEquals(Block.getId(ore), next.section(0)[index])
        assertContentEquals(original, next.encode())
    }

    @Test
    fun replacingTheFirstPaletteEntryLeavesNoRecordOfTheOriginalOre() {
        val masked = viewer(snapshot(ore))
        val section = masked.section(0)
        for (i in 0 until 4096) section[i] = Block.getId(stone)
        assertContentEquals(viewer(snapshot(stone)).encode(), masked.encode())
    }
}
