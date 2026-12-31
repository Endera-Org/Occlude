package org.endera.occlude

import com.github.retrooper.packetevents.protocol.player.User
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import org.bukkit.Bukkit
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.util.BoundingBox
import org.endera.occlude.config.defaultWorldConfig
import org.endera.occlude.world.Dimension
import org.endera.occlude.entity.EntityCuller
import org.endera.occlude.view.ViewRegistry
import org.endera.occlude.view.Eye
import org.endera.occlude.world.WorldProfile
import org.mockito.Mockito.inOrder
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
    fun `a delayed disconnect cannot remove a replacement session with the same uuid`() {
        val uuid = UUID.randomUUID()
        fun user() = mock(User::class.java).also { `when`(it.uuid).thenReturn(uuid) }
        val old = user()
        val current = user()
        val views = ViewRegistry()
        views.getOrCreate(old).bypass = true
        val replacement = views.getOrCreate(current)
        views.remove(old)
        assertSame(replacement, views[uuid])
        assertSame(current, replacement.user)
        assertFalse(replacement.bypass)
        views.remove(current)
        assertTrue(views[uuid] == null)
    }

    @Test
    fun `non sneaking players are revealed with a hide and show pair while sneaking players enter the trace worker`() {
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
        `when`(target.type).thenReturn(EntityType.PLAYER)
        `when`(viewer.world).thenReturn(world)
        `when`(viewer.canSee(target)).thenReturn(true)
        `when`(server.isOwnedByCurrentRegion(target)).thenReturn(true)
        val views = ViewRegistry()
        val view = views.getOrCreate(user)
        val defaults = defaultWorldConfig(Dimension.OVERWORLD)
        val config = defaults.copy(entities = defaults.entities.copy(
            playerOnlySneaking = true, updateRate = defaults.entities.updateRate.copy(player = 1),
        ))
        view.profile = WorldProfile(
            "world", config, 0, 16, 0,
            booleanArrayOf(), booleanArrayOf(), IntArray(16), 0, emptyList(), setOf("minecraft:player"),
        )
        view.tracked[42] = target
        view.hiddenEntities += 42
        val culler = EntityCuller(plugin, pool, views)

        // The Bukkit singleton delegates Folia ownership checks to this test server.
        val serverField = Bukkit::class.java.getDeclaredField("server").apply { isAccessible = true }
        val previous = serverField.get(null)
        serverField.set(null, server)
        try {
            val eye = Eye(0.5, 1.6, 0.5, "world")
            culler.tick(viewer, view, eye)
            culler.tick(viewer, view, eye)

            val order = inOrder(viewer)
            order.verify(viewer).hideEntity(plugin, target)
            order.verify(viewer).showEntity(plugin, target)
            verify(viewer, times(1)).showEntity(plugin, target)
            verify(target, never()).boundingBox
            verify(pool, never()).execute(org.mockito.ArgumentMatchers.any(Runnable::class.java))
            assertFalse(42 in view.hiddenEntities)
            // The pair's tab list removal is swallowed by the packet handler.
            assertTrue(uuid in view.swallowInfoRemove)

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
    fun `initial tracking hides the entity from packets only, leaving Bukkit visibility alone`() {
        val plugin = mock(Plugin::class.java)
        val viewer = mock(Player::class.java)
        val user = mock(User::class.java)
        val entity = mock(ArmorStand::class.java)
        val uuid = UUID.randomUUID()
        `when`(viewer.uniqueId).thenReturn(uuid)
        `when`(user.uuid).thenReturn(uuid)
        `when`(entity.entityId).thenReturn(42)
        `when`(entity.type).thenReturn(EntityType.ARMOR_STAND)
        `when`(entity.isVisibleByDefault).thenReturn(true)
        val views = ViewRegistry()
        val view = views.getOrCreate(user)
        view.profile = WorldProfile(
            "world", defaultWorldConfig(Dimension.OVERWORLD), 0, 16, 0,
            booleanArrayOf(), booleanArrayOf(), IntArray(16), 0, emptyList(), setOf("minecraft:armor_stand"),
        )
        val culler = EntityCuller(plugin, mock(ExecutorService::class.java), views)
        val event = PlayerTrackEntityEvent(viewer, entity)

        culler.onTrack(event)

        assertFalse(event.isCancelled)
        verify(viewer, never()).hideEntity(plugin, entity)
        assertSame(entity, view.tracked[42])
        assertTrue(42 in view.hiddenEntities)

        // Bypass permits new entities immediately.
        view.hiddenEntities.clear()
        view.bypass = true
        culler.onTrack(PlayerTrackEntityEvent(viewer, entity))
        assertFalse(42 in view.hiddenEntities)

        // Entities other plugins hide by default are theirs to manage.
        view.bypass = false
        view.tracked.clear()
        `when`(entity.isVisibleByDefault).thenReturn(false)
        culler.onTrack(PlayerTrackEntityEvent(viewer, entity))
        assertTrue(view.tracked.isEmpty())
        assertFalse(42 in view.hiddenEntities)
    }
}
