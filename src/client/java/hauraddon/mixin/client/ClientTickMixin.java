package hauraddon.mixin.client;

import hauraddon.module.ThornModule;
import hauraddon.util.RotationUtils;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class ClientTickMixin {

    /**
     * Injected at the end of each client tick.
     * Advances the Bezier rotation and the ThornModule state machine.
     */
    @Inject(method = "tick", at = @At("TAIL"))
    private void onTick(CallbackInfo ci) {
        RotationUtils.tick();
        ThornModule.onClientTick();
    }
}