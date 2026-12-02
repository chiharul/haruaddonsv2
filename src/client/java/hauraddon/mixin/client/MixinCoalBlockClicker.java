package hauraddon.mixin.client;

import hauraddon.module.CoalBlockClicker;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class MixinCoalBlockClicker {

    @Inject(method = "handleBlockUpdate", at = @At("TAIL"))
    private void hauraddon_coalOnBlockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        CoalBlockClicker.onBlockUpdate(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("TAIL"))
    private void hauraddon_coalOnChunkDeltaUpdate(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        packet.runUpdates((pos, state) ->
            CoalBlockClicker.onBlockUpdate(pos.immutable(), state)
        );
    }
}