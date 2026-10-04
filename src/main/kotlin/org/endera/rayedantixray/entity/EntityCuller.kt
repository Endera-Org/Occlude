package org.endera.rayedantixray.entity

import org.endera.rayedantixray.trace.Raytracer
import org.endera.rayedantixray.view.Eye
import org.endera.rayedantixray.view.PlayerView
import org.endera.rayedantixray.view.ViewRegistry
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import io.papermc.paper.event.player.PlayerUntrackEntityEvent
import org.bukkit.Bukkit
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.Plugin
import java.util.concurrent.ExecutorService
import java.util.logging.Level

/**
 * Anti-ESP: entities the viewer has no line of sight to are hidden with Paper's
 * hideEntity. Initial tracking is cancelled and hidden before any spawn is sent;
 * workers then decide when to reveal it. Later hide and show run on the viewer's thread.
 */
class EntityCuller(
    private val plugin: Plugin,
    private val pool: ExecutorService,
    private val views: ViewRegistry,
) : Listener {
    /** Set while we call hide/showEntity, whose own track events we ignore. */
    private val applying = ThreadLocal.withInitial { false }

    private class Target(
        val id: Int,
        val minX: Double, val minY: Double, val minZ: Double,
        val maxX: Double, val maxY: Double, val maxZ: Double,
    )

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onTrack(event: PlayerTrackEntityEvent) {
        if (applying.get()) return
        val view = views[event.player.uniqueId] ?: return
        val profile = view.profile ?: return
        val entity = event.entity
        if (entity.type !in profile.cullTypes) return
        view.tracked[entity.entityId] = entity
        if (!profile.config.entities.enabled || view.bypass) return

        // Cancelling alone leaves Paper's seenBy entry in place, allowing position updates.
        // hideEntity removes that entry without removing the entity from the world.
        event.isCancelled = true
        withApplying { hide(event.player, view, entity) }
    }

    @EventHandler
    fun onUntrack(event: PlayerUntrackEntityEvent) {
        if (applying.get()) return
        val view = views[event.player.uniqueId] ?: return
        view.tracked.remove(event.entity.entityId)
        view.hiddenEntities.remove(event.entity.entityId)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        for (view in views.all()) view.swallowInfoRemove.remove(event.player.uniqueId)
    }

    /** Runs on the viewer's region thread every tick. */
    fun tick(viewer: Player, view: PlayerView, eye: Eye) {
        val settings = view.profile?.config?.entities ?: return
        val moving = view.lastEye?.let { last ->
            (eye.x - last.x).let { it * it } + (eye.y - last.y).let { it * it } + (eye.z - last.z).let { it * it } > 1e-4
        } ?: true
        view.lastEye = eye

        if (!settings.enabled || view.bypass) {
            if (view.hiddenEntities.isNotEmpty()) showAll(viewer, view)
            return
        }
        if (view.tracked.isEmpty() || view.culling.get()) return

        val rates = settings.updateRate
        val expand = settings.boundingBoxExpansion
        var targets: ArrayList<Target>? = null
        val iterator = view.tracked.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entity) = iterator.next()
            // On Folia even reading an entity from another region throws. Hidden ones wait until
            // they can be shown again, visible ones are simply forgotten.
            if (!Bukkit.isOwnedByCurrentRegion(entity)) {
                if (id !in view.hiddenEntities) iterator.remove()
                continue
            }
            if (!entity.isValid || entity.world != viewer.world) {
                iterator.remove()
                if (view.hiddenEntities.remove(id)) withApplying { viewer.showEntity(plugin, entity) }
                continue
            }
            val rate = when {
                entity is Player -> rates.player
                entity is Projectile -> rates.projectile
                moving -> rates.moving
                else -> rates.default
            }.coerceAtLeast(1)
            if (view.ticks % rate != 0L) continue
            if (entity is Player && settings.playerOnlySneaking && !entity.isSneaking) {
                withApplying { show(viewer, view, entity) }
                continue
            }
            val box = entity.boundingBox
            val list = targets ?: ArrayList<Target>().also { targets = it }
            list += Target(
                id = id,
                minX = box.minX - expand, minY = box.minY - expand, minZ = box.minZ - expand,
                maxX = box.maxX + expand, maxY = box.maxY + expand, maxZ = box.maxZ + expand,
            )
        }
        val snapshot = targets ?: return
        if (!view.culling.compareAndSet(false, true)) return

        pool.execute {
            try {
                val (show, hide) = trace(view, eye, snapshot, settings.maxDistance)
                if (show.isNotEmpty() || hide.isNotEmpty()) {
                    viewer.scheduler.run(plugin, { apply(viewer, view, show, hide) }, null)
                }
            } catch (e: Exception) {
                plugin.logger.log(Level.WARNING, "Entity trace failed for ${viewer.name}", e)
            } finally {
                view.culling.set(false)
            }
        }
    }

    private fun trace(view: PlayerView, eye: Eye, targets: List<Target>, maxDistance: Double) = view.withOcclusion { occlusion ->
        val maxSq = maxDistance * maxDistance
        val show = ArrayList<Int>()
        val hide = ArrayList<Int>()
        for (t in targets) {
            val dx = (t.minX + t.maxX) / 2 - eye.x
            val dy = (t.minY + t.maxY) / 2 - eye.y
            val dz = (t.minZ + t.maxZ) / 2 - eye.z
            val visible = dx * dx + dy * dy + dz * dz <= maxSq &&
                Raytracer.canSeeBox(occlusion, eye.x, eye.y, eye.z, t.minX, t.minY, t.minZ, t.maxX, t.maxY, t.maxZ)
            val hidden = t.id in view.hiddenEntities
            if (visible && hidden) show += t.id
            if (!visible && !hidden) hide += t.id
        }
        show to hide
    }

    private fun apply(viewer: Player, view: PlayerView, show: List<Int>, hide: List<Int>) = withApplying {
        if (view.bypass || view.profile?.config?.entities?.enabled != true) return@withApplying
        for (id in hide) {
            val entity = view.tracked[id] ?: continue
            if (!Bukkit.isOwnedByCurrentRegion(entity)) continue
            hide(viewer, view, entity)
        }
        for (id in show) {
            val entity = view.tracked[id] ?: continue
            if (Bukkit.isOwnedByCurrentRegion(entity)) show(viewer, view, entity)
        }
    }

    private fun show(viewer: Player, view: PlayerView, entity: Entity) {
        if (!view.hiddenEntities.remove(entity.entityId)) return
        if (entity is Player) view.swallowInfoRemove -= entity.uniqueId
        viewer.showEntity(plugin, entity)
    }

    private fun hide(viewer: Player, view: PlayerView, entity: Entity) {
        if (!view.hiddenEntities.add(entity.entityId)) return
        if (entity is Player) view.swallowInfoRemove += entity.uniqueId
        viewer.hideEntity(plugin, entity)
    }

    /** Shows everything we hid from [viewer], e.g. when culling gets disabled. Region thread only. */
    fun showAll(viewer: Player, view: PlayerView) = withApplying {
        for (id in view.hiddenEntities.toList()) {
            val entity: Entity? = view.tracked[id]
            if (entity != null && !Bukkit.isOwnedByCurrentRegion(entity)) continue
            view.hiddenEntities.remove(id)
            if (entity == null) continue
            if (entity is Player) view.swallowInfoRemove -= entity.uniqueId
            viewer.showEntity(plugin, entity)
        }
    }

    private inline fun withApplying(block: () -> Unit) {
        applying.set(true)
        try {
            block()
        } finally {
            applying.set(false)
        }
    }
}
