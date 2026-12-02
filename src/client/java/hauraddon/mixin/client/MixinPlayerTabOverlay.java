package hauraddon.mixin.client;

import hauraddon.module.ShitterList;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts PlayerTabOverlay#getNameForDisplay — the method that produces
 * each player's name text for the Tab screen.
 *
 * Mojang mapping (26.1.x): net.minecraft.client.gui.components.PlayerTabOverlay
 * Method: getNameForDisplay(PlayerInfo) -> Component
 *
 * We pass the already-built vanilla text (which may contain Hypixel rank/level
 * prefixes like "[300] Steve") through ShitterList.processMessage() so the
 * [SL] tag is inserted around just the matched player name, leaving other
 * formatting intact.
 */
@Mixin(PlayerTabOverlay.class)
public class MixinPlayerTabOverlay {

    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void haruaddon_applyShitterListTag(
            PlayerInfo info,
            CallbackInfoReturnable<Component> cir
    ) {
        Component vanilla = cir.getReturnValue();
        if (vanilla == null) return;

        Component tagged = ShitterList.processMessage(vanilla);
        if (tagged != vanilla) cir.setReturnValue(tagged);
    }
}