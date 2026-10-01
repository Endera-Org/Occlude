package org.endera.rayedantixray

import com.github.retrooper.packetevents.protocol.player.User
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import io.papermc.paper.event.player.PlayerUntrackEntityEvent
import org.bukkit.World
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.endera.rayedantixray.config.defaultWorldConfig
import org.endera.rayedantixray.entity.EntityCuller
import org.endera.rayedantixray.view.ViewRegistry
import org.endera.rayedantixray.world.WorldProfile
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.UUID
import java.util.concurrent.ExecutorService
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EntityCullerTest {
    @Test
    fun `initial tracking is cancelled and untracked before spawn while retaining our target`() {
        val plugin = mock(Plugin::class.java)
        val viewer = mock(Player::class.java)
        val user = mock(User::class.java)
        val entity = mock(ArmorStand::class.java)
        val uuid = UUID.randomUUID()
        `when`(viewer.uniqueId).thenReturn(uuid)
        `when`(user.uuid).thenReturn(uuid)
        `when`(entity.entityId).thenReturn(42)
        `when`(entity.type).thenReturn(EntityType.ARMOR_STAND)
        val views = ViewRegistry()
        val view = views.getOrCreate(user)
        view.profile = WorldProfile(
            "world", defaultWorldConfig(World.Environment.NORMAL), 0, 16, 0,
            booleanArrayOf(), booleanArrayOf(), IntArray(16), 0, emptyList(), setOf(EntityType.ARMOR_STAND),
        )
        val culler = EntityCuller(plugin, mock(ExecutorService::class.java), views)
        // Paper synchronously emits an untrack event when hideEntity removes its tracker entry.
        doAnswer { culler.onUntrack(PlayerUntrackEntityEvent(viewer, entity)); null }
            .`when`(viewer).hideEntity(plugin, entity)
        val event = PlayerTrackEntityEvent(viewer, entity)

        culler.onTrack(event)

        assertTrue(event.isCancelled)
        verify(viewer).hideEntity(plugin, entity)
        assertSame(entity, view.tracked[42])
        assertTrue(42 in view.hiddenEntities)

        // Bypass permits new entities immediately, without cancelling their spawn.
        view.bypass = true
        val bypassEvent = PlayerTrackEntityEvent(viewer, entity)
        culler.onTrack(bypassEvent)
        assertFalse(bypassEvent.isCancelled)
        verify(viewer, times(1)).hideEntity(plugin, entity)
    }
}
