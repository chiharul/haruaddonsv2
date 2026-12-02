package hauraddon.mixin.client;

import hauraddon.module.SimonSays;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class MixinSimonSays {

    @Inject(method = "handleBlockUpdate", at = @At("TAIL"))
    private void hauraddon_onBlockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        SimonSays.onBlockUpdate(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("TAIL"))
    private void hauraddon_onChunkDeltaUpdate(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        packet.runUpdates((pos, state) ->
                SimonSays.onBlockUpdate(pos.immutable(), state)
        );
    }
}