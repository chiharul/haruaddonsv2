package hauraddon.mixin.client;

import hauraddon.module.FriendList;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts PlayerListHud#getPlayerName and passes the already-built text
 * (which may contain Skyblock formatting like "[300] Steve") through
 * FriendList.processMessage(), which finds the player name inside it and
 * injects the [SL] tag around just that part.
 *
 * Targets: net.minecraft.client.gui.hud.PlayerListHud (yarn 1.21.10)
 */
@Mixin(PlayerTabOverlay.class)
public class MixinPlayerListHud {

    @Inject(
            method = "getNameForDisplay",
            at = @At("RETURN"),
            cancellable = true
    )
    private void hauraddon_applyFriendListTag(
            PlayerInfo entry,
            CallbackInfoReturnable<Component> cir
    ) {
        // Get the text vanilla already built — this preserves Skyblock rank/level prefixes
        Component vanillaText = cir.getReturnValue();
        if (vanillaText == null) return;

        // processMessage searches within the full text for any listed player name
        // and wraps just that portion with the [SL] tag + hover, leaving the rest intact
        Component processed = FriendList.processMessage(vanillaText);
        if (processed != vanillaText) {
            cir.setReturnValue(processed);
        }
    }
}