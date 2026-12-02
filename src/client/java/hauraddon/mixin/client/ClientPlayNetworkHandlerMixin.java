package hauraddon.mixin.client;

import hauraddon.module.ThornModule;
import hauraddon.overlay.OverlayDataCollector;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class ClientPlayNetworkHandlerMixin {

    /**
     * Fires when the client joins a world (or rejoins after a server switch).
     * Resets ThornModule so the bossbar trigger is live again for the new session.
     */
    @Inject(method = "handleLogin", at = @At("TAIL"))
    private void onWorldJoin(ClientboundLoginPacket packet, CallbackInfo ci) {
        ThornModule.onWorldChange();
        OverlayDataCollector.onWorldChange();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void onUnloadWorld(CallbackInfo ci) {
        OverlayDataCollector.onWorldChange();
    }

    @Inject(method = "handleSetEntityData", at = @At("TAIL"))
    private void onEntityTrackerUpdate(ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
        OverlayDataCollector.onEntityTrackerUpdate(packet);
    }
}
