package org.endera.occlude.mod.access;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;

public interface OccludeChunkWithLight {
    ClientboundLevelChunkWithLightPacket occludeWithData(ClientboundLevelChunkPacketData data);
}
