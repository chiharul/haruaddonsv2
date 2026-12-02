package hauraddon.mixin.client;

import hauraddon.module.FriendList;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts PlayerEntity#getDisplayName so flagged players show the [SL] tag
 * wherever a player name is shown — nameplate hover, kill messages, etc.
 *
 * getDisplayName is defined on PlayerEntity (overrides Entity), not on
 * net.minecraft.client.player.AbstractClientPlayer, so we target PlayerEntity here.
 *
 * Targets: net.minecraft.entity.player.PlayerEntity (yarn 1.21.10)
 */
@Mixin(Player.class)
public class MixinClientPlayerEntity {

    @Inject(
            method = "getDisplayName",
            at = @At("RETURN"),
            cancellable = true
    )
    private void hauraddon_applyFriendListTagToDisplayName(
            CallbackInfoReturnable<Component> cir
    ) {
        Player self = (Player)(Object) this;
        // authlib GameProfile is a record in 1.21.9+ — use .name()
        String name = self.getGameProfile().name();
        Component tagged = FriendList.applyToPlayerName(name);
        if (tagged != null) {
            cir.setReturnValue(tagged);
        }
    }
}