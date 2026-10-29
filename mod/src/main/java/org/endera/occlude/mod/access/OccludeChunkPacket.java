package org.endera.occlude.mod.access;

import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.List;

/** Added to ClientboundLevelChunkPacketData: the section copies it was built from, and setters for its contents. */
public interface OccludeChunkPacket {
    /** Null when the packet wasn't built from a chunk, e.g. one decoded from bytes. */
    LevelChunkSection[] occludeSections();

    List<?> occludeBlockEntities();

    void occludeSetBuffer(byte[] buffer);

    void occludeSetBlockEntities(List<?> blockEntities);
}
