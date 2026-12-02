package hauraddon.mixin.client;

import hauraddon.module.ThornModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.world.BossEvent;

@Mixin(BossHealthOverlay.class)
public class BossBarHudMixin {

    // Shadow the package-private bossBars map so we can read it after the
    // packet has already been processed by vanilla logic.
    // The field type is Map<UUID, BossBar> in 1.21 Yarn (BossBar, not ClientBossBar).
    @Shadow
    Map<UUID, BossEvent> events;

    /**
     * Called at the TAIL of handlePacket — vanilla has already applied the
     * packet to bossBars by this point, so we just scan the map for "Thorn".
     */
    @Inject(method = "update", at = @At("TAIL"))
    private void onHandlePacket(ClientboundBossEventPacket packet, CallbackInfo ci) {
        if (events == null) return;
        for (BossEvent bar : events.values()) {
            if (bar.getName() != null && bar.getName().getString().contains("Thorn")) {
                ThornModule.onBossBarDetected(bar.getName());
                return; // only need to trigger once
            }
        }
    }
}