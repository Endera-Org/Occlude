package org.endera.occlude.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.endera.occlude.mod.access.OccludeBlockEntityInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData$BlockEntityInfo")
abstract class BlockEntityInfoMixin implements OccludeBlockEntityInfo {
    @Shadow @Final int packedXZ;
    @Shadow @Final int y;
    @Shadow @Final BlockEntityType<?> type;
    @Shadow @Final CompoundTag tag;

    @Override
    public int occludePackedXZ() {
        return packedXZ;
    }

    @Override
    public int occludeY() {
        return y;
    }

    @Override
    public BlockEntityType<?> occludeType() {
        return type;
    }

    @Override
    public CompoundTag occludeTag() {
        return tag;
    }
}
