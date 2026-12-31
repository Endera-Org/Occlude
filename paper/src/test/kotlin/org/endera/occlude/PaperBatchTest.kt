package org.endera.occlude

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.PacketEventsAPI
import com.github.retrooper.packetevents.event.PacketSendEvent
import com.github.retrooper.packetevents.manager.server.ServerManager
import com.github.retrooper.packetevents.manager.server.ServerVersion
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound
import com.github.retrooper.packetevents.protocol.nbt.NBTString
import com.github.retrooper.packetevents.protocol.player.ClientVersion
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.settings.PacketEventsSettings
import com.github.retrooper.packetevents.util.LogManager
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockChange
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBlockEntityData
import org.endera.occlude.packet.PaperBatch
import org.endera.occlude.packet.PaperFollowUps
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal fun withPacketEvents(version: ServerVersion = ServerVersion.V_26_1, test: () -> Unit) {
    val api = mock(PacketEventsAPI::class.java)
    val server = mock(ServerManager::class.java)
    val logs = mock(LogManager::class.java)
    `when`(api.logManager).thenReturn(logs)
    `when`(api.settings).thenReturn(PacketEventsSettings())
    `when`(api.serverManager).thenReturn(server)
    `when`(server.version).thenReturn(version)
    val previous = PacketEvents.getAPI()
    PacketEvents.setAPI(api)
    try {
        test()
    } finally {
        PacketEvents.setAPI(previous)
    }
}

class PaperBatchTest {
    @Test
    fun `restored tiles only send standalone data when the chunk carried NBT`() = withPacketEvents {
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
    }

    @Test
    fun `follow ups wait for the triggering write but never overwrite later updates`() = withPacketEvents {
        val user = mock(User::class.java)
        val sent = mutableListOf<Int>()
        doAnswer { call ->
            sent += call.getArgument<WrapperPlayServerBlockChange>(0).blockId
            null
        }.`when`(user).sendPacketSilently(any(PacketWrapper::class.java))
        val queue = PaperFollowUps()
        fun enqueue(id: Int, cancelled: Boolean = false): PacketSendEvent {
            val event = mock(PacketSendEvent::class.java)
            `when`(event.postTasks).thenReturn(ArrayList())
            `when`(event.tasksAfterSend).thenReturn(ArrayList())
            `when`(event.isCancelled).thenReturn(cancelled)
            queue.sendAfter(event, PaperBatch(user).apply { block(4, 8, 4, id) })
            event.postTasks.forEach(Runnable::run)
            return event
        }

        val first = enqueue(1)
        assertTrue(sent.isEmpty())
        queue.flush() // Netty has another write before the first promise completes.
        val second = enqueue(2)
        first.tasksAfterSend.forEach(Runnable::run)
        assertEquals(listOf(1), sent)
        second.tasksAfterSend.forEach(Runnable::run)
        enqueue(3, cancelled = true).tasksAfterSend.forEach(Runnable::run)
        queue.flush()
        assertEquals(listOf(1, 2), sent)
    }
}
