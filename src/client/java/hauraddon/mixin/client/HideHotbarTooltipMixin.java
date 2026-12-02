package hauraddon.mixin.client;

import hauraddon.module.HideItemTooltip;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public class HideHotbarTooltipMixin {

    @Inject(method = "extractSelectedItemName", at = @At("HEAD"), cancellable = true)
    private void cancelHeldItemTooltip(GuiGraphicsExtractor context, CallbackInfo ci) {
        if (HideItemTooltip.isEnabled()) ci.cancel();
    }
}