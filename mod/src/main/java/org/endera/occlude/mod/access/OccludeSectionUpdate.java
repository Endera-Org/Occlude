package org.endera.occlude.mod.access;

import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;

public interface OccludeSectionUpdate {
    BlockState[] occludeStates();

    ClientboundSectionBlocksUpdatePacket occludeWithStates(BlockState[] states);
}
