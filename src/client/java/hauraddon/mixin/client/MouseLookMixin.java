package hauraddon.mixin.client;

import hauraddon.module.thorn.InputLock;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseLookMixin {
    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void thorn$blockMouseLook(CallbackInfo ci) {
        if (InputLock.INSTANCE.isLocked()) ci.cancel();
    }
}