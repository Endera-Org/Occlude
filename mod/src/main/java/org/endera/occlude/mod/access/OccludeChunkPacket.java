package org.endera.occlude.mod.access;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.List;

/** The original snapshot stays intact even if a chunk packet is sent to more than one viewer. */
public interface OccludeChunkPacket {
    /** Null when the packet wasn't built from a chunk, e.g. one decoded from bytes. */
    LevelChunkSection[] occludeSections();

    List<?> occludeBlockEntities();

    ClientboundLevelChunkPacketData occludeWithContents(byte[] buffer, List<?> blockEntities);
}
