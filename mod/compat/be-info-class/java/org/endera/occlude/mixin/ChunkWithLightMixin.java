package org.endera.occlude.mixin;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.endera.occlude.mod.access.OccludeChunkWithLight;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** Before 26.3 the only public constructor needs a live chunk, unavailable on the netty thread. */
@Mixin(ClientboundLevelChunkWithLightPacket.class)
abstract class ChunkWithLightMixin implements OccludeChunkWithLight, Cloneable {
    @Shadow @Final @Mutable private ClientboundLevelChunkPacketData chunkData;

    @Override
    public ClientboundLevelChunkWithLightPacket occludeWithData(ClientboundLevelChunkPacketData data) {
        try {
            ChunkWithLightMixin copy = (ChunkWithLightMixin) super.clone();
            copy.chunkData = data;
            return (ClientboundLevelChunkWithLightPacket) (Object) copy;
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
