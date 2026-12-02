package hauraddon.mixin.client;

import hauraddon.module.thorn.InputLock;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseButtonMixin {

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void thorn$blockMouseButtons(long window, MouseButtonInfo mouseInput, int action, CallbackInfo ci) {
        if (InputLock.INSTANCE.isLocked()) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void thorn$blockScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (InputLock.INSTANCE.isLocked()) ci.cancel();
    }
}