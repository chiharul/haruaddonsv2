package hauraddon.mixin.client;

import net.minecraft.client.renderer.chunk.VisGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VisGraph.class)
public class MixinChunkOcclusion {

    @Inject(method = "setOpaque", at = @At("HEAD"), cancellable = true)
    private void coalxray$disableCaveCulling(CallbackInfo ci) {
        ci.cancel();
    }
}