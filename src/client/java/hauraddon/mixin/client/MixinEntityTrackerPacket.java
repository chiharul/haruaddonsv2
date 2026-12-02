package hauraddon.mixin.client;

import hauraddon.overlay.OverlayDataCollector;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts incoming entity data tracker packets so OverlayDataCollector
 * can detect ✯ star mobs from their armor-stand health-bar name tags.
 *
 * Add "hauraddon.mixin.MixinEntityTrackerPacket" to your mixins.json.
 */
@Mixin(ClientPacketListener.class)
public class MixinEntityTrackerPacket {

    @Inject(
        method = "handleSetEntityData",
        at = @At("TAIL")
    )
    private void haruaddon$onEntityTrackerUpdate(ClientboundSetEntityDataPacket packet,
                                                  CallbackInfo ci) {
        OverlayDataCollector.onEntityTrackerUpdate(packet);
    }
}