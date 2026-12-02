package hauraddon.mixin.client;

import hauraddon.module.GhastSkinAnimator;
import net.minecraft.client.renderer.entity.GhastRenderer;
import net.minecraft.client.renderer.entity.state.GhastRenderState;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GhastRenderer.class)
public abstract class GhastEntityRendererMixin {

    @Inject(
            method = "getTextureLocation(Lnet/minecraft/client/renderer/entity/state/GhastRenderState;)Lnet/minecraft/resources/Identifier;",
            at = @At("RETURN"),
            cancellable = true
    )
    private void haruaddon$redirectGhastTexture(GhastRenderState state,
                                                CallbackInfoReturnable<Identifier> cir) {
        if (!GhastSkinAnimator.isEnabled()) return;

        Identifier original = cir.getReturnValue();
        if (original == null) return;

        String path = original.getPath();
        if (path.contains("ghast_shooting")) {
            cir.setReturnValue(GhastSkinAnimator.ID_GHAST_SHOOTING);
        } else if (path.contains("ghast")) {
            cir.setReturnValue(GhastSkinAnimator.ID_GHAST);
        }
    }
}