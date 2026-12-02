package hauraddon.mixin.client;

import hauraddon.module.thorn.InputLock;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void thorn$blockKeys(long window, int scancode, KeyEvent keyInput, CallbackInfo ci) {
        if (InputLock.INSTANCE.isLocked()) ci.cancel();
    }
}