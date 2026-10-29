package org.endera.occlude.mod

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
        if (EntityType.getKey(entity.type).toString() !in profile.cullTypes) return false
        val settings = profile.config.entities
        val id = entity.id
        if (view.tracked.putIfAbsent(id, entity) == null && settings.enabled && !view.bypass && !standing(entity, settings.playerOnlySneaking)) {
            view.hiddenEntities += id
        }
        return id in view.hiddenEntities
    }

    fun tick(player: ServerPlayer, view: ModView, eye: Eye) {
        val settings = mod.profile(player.level().dimension())?.config?.entities ?: return
        val moving = EntityTrace.moved(view, eye)

        if (!settings.enabled || view.bypass) {
            if (view.hiddenEntities.isNotEmpty()) showAll(player, view)
            return
        }
        if (view.tracked.isEmpty() || view.culling.get()) return

        val rates = settings.updateRate
        val expand = settings.boundingBoxExpansion
        var targets: ArrayList<Target>? = null
        val iterator = view.tracked.entries.iterator()
        while (iterator.hasNext()) {
            val (id, entity) = iterator.next()
            if (entity.isRemoved || entity.level() !== player.level()) {
                iterator.remove()
                view.hiddenEntities.remove(id)
                continue
            }
            val rate = when (entity) {
                is Player -> rates.player
                is Projectile -> rates.projectile
                else -> if (moving) rates.moving else rates.default
            }.coerceAtLeast(1)
            if (view.ticks % rate != 0L) continue
            if (standing(entity, settings.playerOnlySneaking)) {
                show(player, view, entity)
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
                val (show, hide) = EntityTrace.trace(view, eye, snapshot, settings.maxDistance)
                if (show.isNotEmpty() || hide.isNotEmpty()) mod.server.execute { apply(view, show, hide) }
            } catch (e: Exception) {
                mod.logger.log(Level.WARNING, "Entity trace failed for ${player.scoreboardName}", e)
            } finally {
                view.culling.set(false)
            }
        }
    }

    private fun apply(view: ModView, show: List<Int>, hide: List<Int>) {
        // A respawn replaces the player object, so look up the current one.
        val player = mod.server.playerList.getPlayer(view.uuid) ?: return
        val settings = mod.profile(player.level().dimension())?.config?.entities
        if (view.bypass || settings?.enabled != true) return
        for (id in hide) {
            val entity = view.tracked[id] ?: continue
            if (view.hiddenEntities.add(id)) refresh(player, entity)
        }
        for (id in show) view.tracked[id]?.let { show(player, view, it) }
    }

    private fun show(player: ServerPlayer, view: ModView, entity: Entity) {
        if (view.hiddenEntities.remove(entity.id)) refresh(player, entity)
    }

    /** Shows everything we hid from [player], e.g. when culling gets disabled. */
    fun showAll(player: ServerPlayer, view: ModView) {
        for (id in view.hiddenEntities.toList()) {
            view.hiddenEntities.remove(id)
            view.tracked[id]?.let { refresh(player, it) }
        }
    }

    /** Players that aren't sneaking stay visible when only sneaking ones are culled; name tags show through walls anyway. */
    private fun standing(entity: Entity, onlySneaking: Boolean) = entity is Player && onlySneaking && !entity.isShiftKeyDown

    /** Makes the tracker re-run its visibility check, which pairs or unpairs [entity] for [player]. */
    private fun refresh(player: ServerPlayer, entity: Entity) {
        val level = entity.level() as? net.minecraft.server.level.ServerLevel ?: return
        val tracked = (level.chunkSource.chunkMap as ChunkMapAccessor).occludeEntityMap().get(entity.id) ?: return
        (tracked as TrackedEntityAccessor).occludeUpdatePlayer(player)
    }
}
