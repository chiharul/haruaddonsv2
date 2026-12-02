package hauraddon.mixin.client;

import hauraddon.module.ChatHeightModule;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Overrides the height of the chat HUD while the chat screen is open.
 *
 * Vanilla uses two paths:
 *   getHeight()   → no-arg, calls getHeight(optionValue) internally when focused
 *   getHeight(D)  → takes the raw slider option value (0.0–1.0) and maps it to pixels
 *
 * We intercept getHeight() (no-arg, which is what the renderer calls every frame)
 * and substitute our configured pixel value when the module is enabled AND the chat
 * is currently focused (i.e. the chat screen is open).
 *
 * Yarn: method_1810 = getHeight()I
 *       method_1819 = isChatFocused()Z
 */
@Mixin(ChatComponent.class)
public class MixinChatHudHeight {

    @Inject(
            method = "getHeight()I",
            at = @At("RETURN"),
            cancellable = true
    )
    private void haruaddon$overrideHeight(CallbackInfoReturnable<Integer> cir) {
        if (!ChatHeightModule.isEnabled()) return;

        // Only override when the chat screen is actually open (focused mode).
        ChatComponent self = (ChatComponent) (Object) this;
        if (self.isChatFocused()) {
            cir.setReturnValue(ChatHeightModule.chatHeight);
        }
    }
}