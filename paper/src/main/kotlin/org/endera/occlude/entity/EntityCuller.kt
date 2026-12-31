package org.endera.occlude.entity

import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities
import org.endera.occlude.view.Eye
import org.endera.occlude.view.PaperView
import org.endera.occlude.view.ViewRegistry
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
 * Anti-ESP: entities the viewer has no line of sight to are removed from their client only.
 * The server keeps them paired, so Bukkit visibility, projectile hits and sounds stay vanilla;
 * [org.endera.occlude.packet.PacketHandler] drops their packets while hidden. Hiding and
 * revealing run on the viewer's thread, the decision on trace workers.
 */
class EntityCuller(
    private val plugin: Plugin,
    private val pool: ExecutorService,
    private val views: ViewRegistry,
) : Listener {
    /** Set while we call hide/showEntity, whose own track events we ignore. */
    private val applying = ThreadLocal.withInitial { false }

    /** Fires before the spawn packets go out, so a hidden entity never reaches the client. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTrack(event: PlayerTrackEntityEvent) {
        if (applying.get()) return
        val view = views[event.player.uniqueId] ?: return
        val profile = view.profile ?: return
        val entity = event.entity
        // Entities hidden by default belong to other plugins' per-player visibility, e.g. NPCs.
        if (!entity.isVisibleByDefault || entity.type.key.toString() !in profile.cullTypes) return
        view.tracked[entity.entityId] = entity
        val settings = profile.config.entities
        if (!settings.enabled || view.bypass || entity is Player && settings.playerOnlySneaking && !entity.isSneaking) {
            view.hiddenEntities.remove(entity.entityId)
        } else view.hiddenEntities += entity.entityId
    }

    @EventHandler
    fun onUntrack(event: PlayerUntrackEntityEvent) {
        if (applying.get()) return
        val view = views[event.player.uniqueId] ?: return
        val entity = event.entity
        if (view.tracked.remove(entity.entityId, entity)) view.hiddenEntities.remove(entity.entityId)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        for (view in views.all()) view.swallowInfoRemove.remove(event.player.uniqueId)
    }

    /** Runs on the viewer's region thread every tick. */
    fun tick(viewer: Player, view: PaperView, eye: Eye) {
        val profile = view.profile ?: return
        if (profile.worldName != eye.worldName) return
        val settings = profile.config.entities
        val moving = EntityTrace.moved(view, eye)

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
            // On Folia even reading an entity from another region throws. It keeps its current
            // state until it is ours again or vanilla untracks it.
            if (!Bukkit.isOwnedByCurrentRegion(entity)) continue
            if (!entity.isValid || entity.world != viewer.world) {
                iterator.remove()
                view.hiddenEntities.remove(id)
                continue
            }
            if (entity.type.key.toString() !in profile.cullTypes) {
                iterator.remove()
                reveal(viewer, view, entity)
                continue
            }
            if (entity is Player && settings.playerOnlySneaking && !entity.isSneaking) {
                reveal(viewer, view, entity)
                continue
            }
            val rate = when {
                entity is Player -> rates.player
                entity is Projectile -> rates.projectile
                moving -> rates.moving
                else -> rates.default
            }.coerceAtLeast(1)
            if (view.ticks % rate != 0L) continue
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
                val (show, hide) = EntityTrace.trace(view, eye, snapshot, settings.maxDistance)
                if (show.isNotEmpty() || hide.isNotEmpty()) {
                    viewer.scheduler.run(plugin, {
                        if (views[view.uuid] === view && view.profile === profile && viewer.world.name == eye.worldName) {
                            apply(viewer, view, show, hide)
                        }
                    }, null)
                }
            } catch (e: Exception) {
                plugin.logger.log(Level.WARNING, "Entity trace failed for ${view.uuid}", e)
            } finally {
                view.culling.set(false)
            }
        }
    }

    private fun apply(viewer: Player, view: PaperView, show: List<Int>, hide: List<Int>) {
        val settings = view.profile?.config?.entities ?: return
        if (view.bypass || !settings.enabled) return
        for (id in hide) {
            val entity = view.tracked[id] ?: continue
            if (!Bukkit.isOwnedByCurrentRegion(entity) || !entity.isValid || entity.world != viewer.world) continue
            if (entity is Player && settings.playerOnlySneaking && !entity.isSneaking) continue
            hide(view, id)
        }
        for (id in show) {
            val entity = view.tracked[id] ?: continue
            if (Bukkit.isOwnedByCurrentRegion(entity) && entity.isValid && entity.world == viewer.world) reveal(viewer, view, entity)
        }
    }

    private fun hide(view: PaperView, id: Int) {
        // Packets of the entity already queued behind this one are dropped once the id is in the set.
        if (view.hiddenEntities.add(id)) view.user.sendPacket(WrapperPlayServerDestroyEntities(id))
    }

    /**
     * Sends a hidden entity to the client again. Paper can't resend an entity on its own, but a
     * hide and show pair re-pairs it with fresh spawn data. Both entity and viewer must be ours.
     */
    private fun reveal(viewer: Player, view: PaperView, entity: Entity) {
        if (!view.hiddenEntities.remove(entity.entityId)) return
        // The pair removes and re-adds players in the tab list; only a visible one gets that removal.
        if (entity is Player && viewer.canSee(entity)) view.swallowInfoRemove += entity.uniqueId
        withApplying {
            viewer.hideEntity(plugin, entity)
            viewer.showEntity(plugin, entity)
        }
    }

    /** Shows everything we hid from [viewer], e.g. when culling gets disabled. Region thread only. */
    fun showAll(viewer: Player, view: PaperView) {
        for (id in view.hiddenEntities.toList()) {
            val entity = view.tracked[id]
            if (entity == null) view.hiddenEntities.remove(id)
            else if (Bukkit.isOwnedByCurrentRegion(entity)) reveal(viewer, view, entity)
        }
    }

    /**
     * Gives players back what we hid from them when the plugin shuts down. Blocks are resent from
     * the netty threads; entities only where this thread owns both sides, and only players, since
     * Paper refuses hideEntity from a disabled plugin and the plugin-less variant covers players only.
     */
    @Suppress("DEPRECATION")
    fun restore(viewer: Player, view: PaperView) {
        for (id in view.hiddenEntities.toList()) {
            val entity = view.tracked[id] as? Player ?: continue
            if (!Bukkit.isOwnedByCurrentRegion(viewer) || !Bukkit.isOwnedByCurrentRegion(entity)) continue
            view.hiddenEntities.remove(id)
            withApplying {
                viewer.hidePlayer(entity)
                viewer.showPlayer(entity)
            }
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
