package org.endera.occlude.mixin;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.endera.occlude.mod.access.OccludeChunkWithLight;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ClientboundLevelChunkWithLightPacket.class)
abstract class ChunkWithLightMixin implements OccludeChunkWithLight {
    @Override
    public ClientboundLevelChunkWithLightPacket occludeWithData(ClientboundLevelChunkPacketData data) {
        ClientboundLevelChunkWithLightPacket packet = (ClientboundLevelChunkWithLightPacket) (Object) this;
        return new ClientboundLevelChunkWithLightPacket(packet.x(), packet.z(), data, packet.lightData());
    }
}
