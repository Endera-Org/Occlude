package org.endera.occlude.mod

import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.Projectile
import org.endera.occlude.entity.EntityTrace
import org.endera.occlude.entity.Target
import org.endera.occlude.mixin.ChunkMapAccessor
import org.endera.occlude.mixin.TrackedEntityAccessor
import org.endera.occlude.view.Eye
import org.endera.occlude.world.WorldProfile
import java.util.concurrent.ExecutorService
import java.util.logging.Level

/**
 * Anti-ESP on top of vanilla entity tracking: an entity we cull fails the tracker's
 * visibility check, so the client never gets it. Entities of culled types start hidden
 * the first time a player could track them; trace workers then decide when to reveal them,
 * and we ask the tracker to re-check that player. Everything but tracing runs on the server thread.
 */
class ModEntityCuller(private val mod: OccludeMod, private val pool: ExecutorService) {

    /** Called from the tracker whenever vanilla would let [player] see [entity]. */
    fun isCulled(entity: Entity, player: ServerPlayer): Boolean {
        val view = mod.views[player.uuid] ?: return false
        val profile = mod.profile(player.level().dimension()) ?: return false
        val settings = profile.config.entities
        val id = entity.id
        if (!settings.enabled || view.bypass || EntityType.getKey(entity.type).toString() !in profile.cullTypes) {
            view.tracked.remove(id)
            view.hiddenEntities.remove(id)
            return false
        }
        // A respawn can reuse an id with a different entity object.
        val previous = view.tracked.put(id, entity)
        if (previous != null && previous !== entity) view.entityRevision++
        if (standing(entity, settings.playerOnlySneaking)) view.hiddenEntities.remove(id)
        else if (previous !== entity) view.hiddenEntities += id
        return id in view.hiddenEntities
    }

    fun tick(player: ServerPlayer, view: ModView, eye: Eye) {
        val profile = mod.profile(player.level().dimension()) ?: return
        val settings = profile.config.entities
        val moving = EntityTrace.moved(view, eye)

        if (!settings.enabled || view.bypass) {
            if (view.tracked.isNotEmpty()) refreshPolicy(player, view)
            return
        }
        if (view.tracked.isEmpty() || view.culling.get() || view.profile !== profile) return

        val rates = settings.updateRate
        val expand = settings.boundingBoxExpansion
        val range = (mod.server.playerList.viewDistance + 1) * 16.0
        var targets: ArrayList<Target>? = null
        val iterator = view.tracked.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entity) = iterator.next()
            // Vanilla skips broadcastToPlayer entirely outside tracking range. Forget the
            // entity there so returning to a distant area starts with fresh visibility.
            if (entity.isRemoved || entity.level() !== player.level() ||
                kotlin.math.abs(entity.x - eye.x) > range || kotlin.math.abs(entity.z - eye.z) > range
            ) {
                iterator.remove()
                view.hiddenEntities.remove(id)
                continue
            }
            if (standing(entity, settings.playerOnlySneaking)) {
                show(player, view, entity)
                continue
            }
            val rate = when (entity) {
                is Player -> rates.player
                is Projectile -> rates.projectile
                else -> if (moving) rates.moving else rates.default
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

        val revision = view.entityRevision
        pool.execute {
            var queued = false
            try {
                val (show, hide) = EntityTrace.trace(view, eye, snapshot, settings.maxDistance)
                if (show.isNotEmpty() || hide.isNotEmpty()) {
                    mod.server.execute {
                        try {
                            if (view.entityRevision == revision) apply(player, view, profile, show, hide)
                        } finally {
                            view.culling.set(false)
                        }
                    }
                    queued = true
                }
            } catch (e: Exception) {
                mod.logger.log(Level.WARNING, "Entity trace failed for ${view.uuid}", e)
            } finally {
                if (!queued) view.culling.set(false)
            }
        }
    }

    private fun apply(player: ServerPlayer, view: ModView, profile: WorldProfile, show: List<Int>, hide: List<Int>) {
        if (mod.views[view.uuid] !== view || mod.server.playerList.getPlayer(view.uuid) !== player ||
            view.bypass || view.profile !== profile || mod.profile(player.level().dimension()) !== profile
        ) return
        for (id in hide) {
            val entity = view.tracked[id] ?: continue
            if (standing(entity, profile.config.entities.playerOnlySneaking)) continue
            if (view.hiddenEntities.add(id)) refresh(player, entity)
        }
        for (id in show) view.tracked[id]?.let { show(player, view, it) }
    }

    private fun show(player: ServerPlayer, view: ModView, entity: Entity) {
        if (view.hiddenEntities.remove(entity.id)) refresh(player, entity)
    }

    /** A stationary viewer and stationary targets may never get another vanilla tracking check. */
    fun refreshPolicy(player: ServerPlayer, view: ModView) {
        view.entityRevision++
        val profile = mod.profile(player.level().dimension())
        if (view.bypass || profile == null || !profile.config.entities.enabled) {
            for (id in view.hiddenEntities.toList()) view.tracked[id]?.let { show(player, view, it) }
            view.hiddenEntities.clear()
            view.tracked.clear()
            return
        }
        // Newly configured types may already be visible. Re-run the tracker for them too.
        @Suppress("USELESS_CAST") // Older targets declare ServerPlayer.level() as Level.
        val level = player.level() as ServerLevel
        val trackers = (level.chunkSource.chunkMap as ChunkMapAccessor).occludeEntityMap()
        for (tracked in trackers.values.toList()) {
            (tracked as TrackedEntityAccessor).occludeUpdatePlayer(player)
        }
    }

    /** Players that aren't sneaking stay visible when only sneaking ones are culled; name tags show through walls anyway. */
    private fun standing(entity: Entity, onlySneaking: Boolean) = entity is Player && onlySneaking && !entity.isShiftKeyDown

    /** Makes the tracker re-run its visibility check, which pairs or unpairs [entity] for [player]. */
    private fun refresh(player: ServerPlayer, entity: Entity) {
        if (entity.isRemoved || entity.level() !== player.level()) return
        val level = entity.level() as? ServerLevel ?: return
        val tracked = (level.chunkSource.chunkMap as ChunkMapAccessor).occludeEntityMap().get(entity.id) ?: return
        (tracked as TrackedEntityAccessor).occludeUpdatePlayer(player)
    }
}
