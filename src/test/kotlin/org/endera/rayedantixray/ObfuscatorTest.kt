package org.endera.rayedantixray

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.PacketEventsAPI
import com.github.retrooper.packetevents.manager.server.ServerManager
import com.github.retrooper.packetevents.manager.server.ServerVersion
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound
import com.github.retrooper.packetevents.protocol.nbt.NBTString
import com.github.retrooper.packetevents.protocol.player.ClientVersion
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.protocol.world.chunk.Column
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes
import com.github.retrooper.packetevents.settings.PacketEventsSettings
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData
import org.bukkit.World
import org.bukkit.block.data.BlockData
import org.endera.rayedantixray.block.BlockRegistry
import org.endera.rayedantixray.config.WorldConfig
import org.endera.rayedantixray.config.defaultWorldConfig
import org.endera.rayedantixray.packet.BlockBatch
import org.endera.rayedantixray.packet.Obfuscator
import org.endera.rayedantixray.view.ChunkView
import org.endera.rayedantixray.view.HiddenBlocks
import org.endera.rayedantixray.view.HiddenBlocksBuilder
import org.endera.rayedantixray.view.PlayerView
import org.endera.rayedantixray.world.Kind
import org.endera.rayedantixray.world.WorldProfile
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.Mockito.doAnswer
import org.mockito.ArgumentMatchers.any
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ObfuscatorTest {
    private val defaults = defaultWorldConfig(World.Environment.NORMAL)

    private fun profile(config: WorldConfig = defaults) = WorldProfile(
        "world", config, 0, 16, 0L,
        booleanArrayOf(false, true, false), booleanArrayOf(false, false, true),
        IntArray(16) { 0 }, 0, emptyList(), emptySet(),
    )

    private fun obfuscator(): Obfuscator {
        // Synthetic state ids keep these tests independent of Bukkit's global registry.
        val constructor = BlockRegistry::class.java.getDeclaredConstructor(Array<BlockData?>::class.java)
        constructor.isAccessible = true
        return Obfuscator(constructor.newInstance(arrayOfNulls<BlockData>(3)))
    }

    private fun view(profile: WorldProfile = profile()) = PlayerView(mock(User::class.java)).apply {
        this.profile = profile
    }

    @Test
    fun `an untouched air chunk exposes ores along its loaded neighbour`() {
        val view = view()
        val neighbour = ChunkView(0, 0, 0, 1)
        neighbour.setSection(0, ChunkView.FULL)
        neighbour.hidden = HiddenBlocksBuilder().apply { add(neighbour.local(15, 8, 8), 1, Kind.ORE) }.build()
        view.chunks[ChunkView.key(0, 0)] = neighbour
        val section = Chunk_v1_18(ClientVersion.V_26_1).apply { chunkData.set(0, 0, 0, 0) }
        val air = Column(1, 0, true, arrayOf(section), emptyArray())

        assertNull(obfuscator().onChunk(view, view.profile!!, air))

        assertTrue(neighbour.hidden.has(0, HiddenBlocks.EXPOSED))
    }

    @Test
    fun `queued results cannot hide ores or tiles after their feature is disabled`() {
        for (kind in listOf(Kind.ORE, Kind.TILE)) {
            val disabled = defaults.copy(ores = defaults.ores.copy(enabled = false), tiles = defaults.tiles.copy(enabled = false))
            val view = view(profile(disabled))
            val chunk = ChunkView(0, 0, 0, 1)
            val local = chunk.local(4, 8, 4)
            chunk.hidden = HiddenBlocksBuilder().apply { add(local, 1, kind) }.build()
            chunk.hidden.set(0, HiddenBlocks.REVEALED, true)
            view.chunks[ChunkView.key(0, 0)] = chunk
            val batch = BlockBatch()

            obfuscator().applyVisibility(view, chunk, intArrayOf(local.inv()), 1, batch)

            assertTrue(chunk.hidden.has(0, HiddenBlocks.REVEALED))
            assertTrue(batch.isEmpty)
        }
    }

    @Test
    fun `toggle restores tile blocks but only sends standalone data when chunk NBT exists`() {
        val api = mock(PacketEventsAPI::class.java)
        val server = mock(ServerManager::class.java)
        `when`(api.settings).thenReturn(PacketEventsSettings())
        `when`(api.serverManager).thenReturn(server)
        `when`(server.version).thenReturn(ServerVersion.V_26_1)
        val previous = PacketEvents.getAPI()
        PacketEvents.setAPI(api)
        try {
            val signData = NBTCompound().apply { setTag("test", NBTString("preserved")) }
            for (nbt in listOf(null, NBTCompound(), signData)) {
                val view = view().apply { bypass = true }
                val sent = mutableListOf<PacketWrapper<*>>()
                doAnswer { call ->
                    sent += call.getArgument<PacketWrapper<*>>(0)
                    null
                }.`when`(view.user).sendPacketSilently(any(PacketWrapper::class.java))
                val section = Chunk_v1_18(ClientVersion.V_26_1).apply {
                    chunkData.set(0, 0, 0, 0)
                    chunkData.set(4, 8, 4, 2)
                }
                val type = if (nbt === signData) BlockEntityTypes.SIGN else BlockEntityTypes.CHEST
                val tile = TileEntity(0x44, 8, type.getId(ClientVersion.V_26_1), nbt)
                val column = Column(0, 0, true, arrayOf(section), arrayOf(tile))
                val obfuscator = obfuscator()
                obfuscator.onChunk(view, view.profile!!, column)
                view.bypass = false
                obfuscator.resync(view)
                sent.clear()

                view.bypass = true
                obfuscator.resync(view)

                assertEquals(2, (sent.first() as WrapperPlayServerBlockChange).blockId)
                if (nbt == null) {
                    assertEquals(1, sent.size, "Chunk entries without NBT must not produce a standalone data packet")
                } else {
                    assertEquals(2, sent.size)
                    val data = sent.last() as WrapperPlayServerBlockEntityData
                    assertSame(nbt, data.nbt)
                    assertEquals(type, data.blockEntityType)
                    assertEquals(4, data.position.x)
                    assertEquals(8, data.position.y)
                    assertEquals(4, data.position.z)
                }
            }
        } finally {
            PacketEvents.setAPI(previous)
        }
    }

    @Test
    fun `bypass preserves tile data without changing the outgoing column`() {
        val api = mock(PacketEventsAPI::class.java)
        val server = mock(ServerManager::class.java)
        `when`(api.serverManager).thenReturn(server)
        `when`(server.version).thenReturn(ServerVersion.V_26_1)
        val previous = PacketEvents.getAPI()
        PacketEvents.setAPI(api)
        try {
            val view = view().apply { bypass = true }
            val section = Chunk_v1_18(ClientVersion.V_26_1)
            section.chunkData.set(4, 8, 4, 2)
            val tile = TileEntity(0x44, 8, 0, NBTCompound())
            val column = Column(0, 0, true, arrayOf(section), arrayOf(tile))

            assertNull(obfuscator().onChunk(view, view.profile!!, column))

            val chunk = view.chunk(0, 0)!!
            assertSame(tile, chunk.tiles[chunk.local(4, 8, 4)])
            assertSame(tile, column.tileEntities.single())
            assertEquals(2, section.getBlockId(4, 8, 4))
            assertTrue(chunk.hidden.has(0, HiddenBlocks.REVEALED))
        } finally {
            PacketEvents.setAPI(previous)
        }
    }
}
