package org.endera.rayedantixray

import com.github.retrooper.packetevents.protocol.player.User
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import io.papermc.paper.event.player.PlayerUntrackEntityEvent
import org.bukkit.Bukkit
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.util.BoundingBox
import org.endera.rayedantixray.config.defaultWorldConfig
import org.endera.rayedantixray.entity.EntityCuller
import org.endera.rayedantixray.view.ViewRegistry
import org.endera.rayedantixray.view.Eye
import org.endera.rayedantixray.world.WorldProfile
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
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
    fun `non sneaking players show directly while sneaking players still enter the trace worker`() {
        val plugin = mock(Plugin::class.java)
        val viewer = mock(Player::class.java)
        val user = mock(User::class.java)
        val target = mock(Player::class.java)
        val world = mock(World::class.java)
        val pool = mock(ExecutorService::class.java)
        val server = mock(Server::class.java)
        val uuid = UUID.randomUUID()
        `when`(user.uuid).thenReturn(UUID.randomUUID())
        `when`(target.uniqueId).thenReturn(uuid)
        `when`(target.entityId).thenReturn(42)
        `when`(target.isValid).thenReturn(true)
        `when`(target.world).thenReturn(world)
        `when`(viewer.world).thenReturn(world)
        `when`(server.isOwnedByCurrentRegion(target)).thenReturn(true)
        val views = ViewRegistry()
        val view = views.getOrCreate(user)
        val defaults = defaultWorldConfig(World.Environment.NORMAL)
        val config = defaults.copy(entities = defaults.entities.copy(
            playerOnlySneaking = true, updateRate = defaults.entities.updateRate.copy(player = 1),
        ))
        view.profile = WorldProfile(
            "world", config, 0, 16, 0,
            booleanArrayOf(), booleanArrayOf(), IntArray(16), 0, emptyList(), setOf(EntityType.PLAYER),
        )
        view.tracked[42] = target
        view.hiddenEntities += 42
        view.swallowInfoRemove += uuid
        val culler = EntityCuller(plugin, pool, views)

        // The Bukkit singleton delegates Folia ownership checks to this test server.
        val serverField = Bukkit::class.java.getDeclaredField("server").apply { isAccessible = true }
        val previous = serverField.get(null)
        serverField.set(null, server)
        try {
            val eye = Eye(0.5, 1.6, 0.5, "world")
            culler.tick(viewer, view, eye)
            culler.tick(viewer, view, eye)

            verify(viewer, times(1)).showEntity(plugin, target)
            verify(target, never()).boundingBox
            verify(pool, never()).execute(org.mockito.ArgumentMatchers.any(Runnable::class.java))
            assertFalse(42 in view.hiddenEntities)
            assertFalse(uuid in view.swallowInfoRemove)

            `when`(target.isSneaking).thenReturn(true)
            `when`(target.boundingBox).thenReturn(BoundingBox(4.0, 0.0, 4.0, 5.0, 2.0, 5.0))
            culler.tick(viewer, view, eye)
            verify(target).boundingBox
            verify(pool).execute(org.mockito.ArgumentMatchers.any(Runnable::class.java))
        } finally {
            serverField.set(null, previous)
        }
    }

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
