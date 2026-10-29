package org.endera.occlude.mod.access;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.jetbrains.annotations.Nullable;

/** Added to a chunk packet's block entity entries, whose class is private. */
public interface OccludeBlockEntityInfo {
    /** Chunk-local x in the high nibble, z in the low one. */
    int occludePackedXZ();

    int occludeY();

    BlockEntityType<?> occludeType();

    @Nullable CompoundTag occludeTag();
}
