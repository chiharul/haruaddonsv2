package hauraddon.mixin.client;

import hauraddon.module.PickaxeSwap;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftHandleKeybindsMixin {

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void onHandleKeybindsHead(CallbackInfo ci) {
        PickaxeSwap.onBeforeHandleKeybinds((Minecraft) (Object) this);
    }
}