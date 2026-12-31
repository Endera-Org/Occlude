package org.endera.occlude.mixin;

import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.endera.occlude.mod.OccludeMod;
import org.endera.occlude.mod.access.OccludeChunkPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Keeps a copy of the sections a chunk packet was encoded from. The server jar can't decode the
 * packet's bytes, so the netty thread overlays edits on this snapshot and encodes them again.
 */
@Mixin(ClientboundLevelChunkPacketData.class)
abstract class ClientboundLevelChunkPacketDataMixin implements OccludeChunkPacket, Cloneable {
    @Shadow @Final @Mutable private byte[] buffer;
    @Shadow @Final @Mutable private List blockEntitiesData;
    @Unique private LevelChunkSection[] occlude$sections;

    @Inject(method = "<init>(Lnet/minecraft/world/level/chunk/LevelChunk;)V", at = @At("TAIL"))
    private void occlude$capture(LevelChunk chunk, CallbackInfo ci) {
        if (OccludeMod.getInstance() == null) return;
        LevelChunkSection[] sections = chunk.getSections();
        LevelChunkSection[] copies = new LevelChunkSection[sections.length];
        // Biome containers are replaced rather than edited in place, so the copy can share them.
        for (int i = 0; i < sections.length; i++) copies[i] = new LevelChunkSection(sections[i].getStates().copy(), sections[i].getBiomes());
        occlude$sections = copies;
    }

    @Override
    public LevelChunkSection[] occludeSections() {
        return occlude$sections;
    }

    @Override
    public List<?> occludeBlockEntities() {
        return blockEntitiesData;
    }

    @Override
    public ClientboundLevelChunkPacketData occludeWithContents(byte[] buffer, List<?> blockEntities) {
        try {
            ClientboundLevelChunkPacketDataMixin copy = (ClientboundLevelChunkPacketDataMixin) super.clone();
            copy.buffer = buffer;
            copy.blockEntitiesData = blockEntities;
            copy.occlude$sections = null;
            return (ClientboundLevelChunkPacketData) (Object) copy;
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
