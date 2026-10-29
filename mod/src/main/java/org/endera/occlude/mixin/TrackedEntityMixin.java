package org.endera.occlude.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.endera.occlude.mod.OccludeMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Culled entities fail the tracker's visibility check, so they are never paired with the viewer. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
abstract class TrackedEntityMixin {
    @WrapOperation(
        method = "updatePlayer",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;broadcastToPlayer(Lnet/minecraft/server/level/ServerPlayer;)Z")
    )
    private boolean occlude$cull(Entity entity, ServerPlayer player, Operation<Boolean> original) {
        if (!original.call(entity, player)) return false;
        OccludeMod mod = OccludeMod.getInstance();
        return mod == null || !mod.getCuller().isCulled(entity, player);
    }
}
