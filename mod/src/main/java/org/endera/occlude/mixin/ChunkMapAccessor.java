package org.endera.occlude.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChunkMap.class)
public interface ChunkMapAccessor {
    /** Values are ChunkMap.TrackedEntity, which is package private; cast them to {@link TrackedEntityAccessor}. */
    @Accessor("entityMap")
    Int2ObjectMap<?> occludeEntityMap();
}
