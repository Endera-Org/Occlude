package org.endera.occlude.mixin;

import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;
import org.endera.occlude.mod.access.OccludeSectionUpdate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** Keep a rewritten update as one packet, including when it is already part of a vanilla bundle. */
@Mixin(ClientboundSectionBlocksUpdatePacket.class)
abstract class SectionUpdateMixin implements OccludeSectionUpdate, Cloneable {
    @Shadow @Final @Mutable private BlockState[] states;

    @Override
    public BlockState[] occludeStates() {
        return states;
    }

    @Override
    public ClientboundSectionBlocksUpdatePacket occludeWithStates(BlockState[] states) {
        try {
            SectionUpdateMixin copy = (SectionUpdateMixin) super.clone();
            copy.states = states;
            return (ClientboundSectionBlocksUpdatePacket) (Object) copy;
        } catch (CloneNotSupportedException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
