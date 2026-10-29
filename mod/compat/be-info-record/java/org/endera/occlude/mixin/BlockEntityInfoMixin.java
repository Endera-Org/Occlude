package org.endera.occlude.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.endera.occlude.mod.access.OccludeBlockEntityInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Optional;

@Mixin(targets = "net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData$BlockEntityInfo")
abstract class BlockEntityInfoMixin implements OccludeBlockEntityInfo {
    @Shadow @Final private byte packedXZ;
    @Shadow @Final private short y;
    @Shadow @Final private BlockEntityType<?> type;
    @Shadow @Final private Optional<CompoundTag> tag;

    @Override
    public int occludePackedXZ() {
        return packedXZ & 0xFF;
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
        return tag.orElse(null);
    }
}
