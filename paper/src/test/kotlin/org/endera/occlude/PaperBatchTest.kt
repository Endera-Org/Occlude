package org.endera.occlude

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.PacketEventsAPI
import com.github.retrooper.packetevents.manager.server.ServerManager
import com.github.retrooper.packetevents.manager.server.ServerVersion
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound
import com.github.retrooper.packetevents.protocol.nbt.NBTString
import com.github.retrooper.packetevents.protocol.player.ClientVersion
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.settings.PacketEventsSettings
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData
import org.endera.occlude.packet.PaperBatch
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class PaperBatchTest {
    @Test
    fun `restored tiles only send standalone data when the chunk carried NBT`() {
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
                val user = mock(User::class.java)
                val sent = mutableListOf<PacketWrapper<*>>()
                doAnswer { call ->
                    sent += call.getArgument<PacketWrapper<*>>(0)
                    null
                }.`when`(user).sendPacketSilently(any(PacketWrapper::class.java))
                val type = if (nbt === signData) BlockEntityTypes.SIGN else BlockEntityTypes.CHEST

                PaperBatch(user).apply {
                    block(4, 8, 4, 2)
                    tile(4, 8, 4, TileEntity(0x44, 8, type.getId(ClientVersion.V_26_1), nbt))
                }.send()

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
}
