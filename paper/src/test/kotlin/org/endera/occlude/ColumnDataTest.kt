package org.endera.occlude

import com.github.retrooper.packetevents.manager.server.ServerVersion
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound
import com.github.retrooper.packetevents.protocol.nbt.NBTLongArray
import com.github.retrooper.packetevents.protocol.player.ClientVersion
import com.github.retrooper.packetevents.protocol.world.chunk.Column
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes
import org.endera.occlude.packet.ColumnData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame

class ColumnDataTest {
    @Test
    fun `palette growth keeps counts and compaction drops the replaced state`() = withPacketEvents {
        val chunk = Chunk_v1_18(ClientVersion.V_26_1)
        // Fill a 4-bit palette. The first block in storage has palette id 1, but becomes
        // id 0 after a resize. Looking up 0 in the old palette would report air.
        chunk.chunkData.set(15, 0, 0, 0)
        for (id in 1..15) chunk.chunkData.set(id - 1, 0, 0, id)
        chunk.blockCount = 15
        val column = ColumnData(Column(0, 0, true, arrayOf(chunk), emptyArray(), emptyMap()))
        val section = column.section(0)!!
        val water = WrappedBlockState.getDefaultState(ClientVersion.V_26_1, StateTypes.WATER).globalId
        section[0] = water
        column.compactPalettes()
        assertEquals(15, chunk.blockCount)
        assertEquals(1, chunk.fluidCount)
        assertEquals(water, section[0])
        assertFalse(1 in section.palette()!!)
        for (id in 2..15) assertEquals(id, section[id - 1])
        section[0] = 0
        assertEquals(14, chunk.blockCount)
        assertEquals(0, chunk.fluidCount)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `removing tiles preserves original pre 1_21_5 heightmap tags`() = withPacketEvents(ServerVersion.V_1_21_1) {
        val heights = NBTCompound().apply { setTag("EXTRA", NBTLongArray(longArrayOf(123L))) }
        val first = TileEntity(0, 5, 1, null)
        val second = TileEntity(1, 5, 1, null)
        val column = ColumnData(Column(-2, 1, true, emptyArray(), arrayOf(first, second), heights))
        column.removeTiles(booleanArrayOf(true, false))
        assertSame(heights, column.column.heightMaps)
        assertSame(second, column.tile(0))
    }
}
