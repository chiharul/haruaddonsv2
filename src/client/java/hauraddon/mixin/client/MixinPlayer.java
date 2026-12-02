package hauraddon.mixin.client;

import hauraddon.module.ShitterList;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts Player#getDisplayName so flagged players get the [SL] tag on
 * their in-world nametag and in kill/death messages.
 *
 * Mojang mapping (26.1.x): net.minecraft.world.entity.player.Player
 * Method: getDisplayName() -> Component   (overrides Entity)
 *
 * Fix: GameProfile is now a Java record in 26.1.2 — accessor is .name(), not .getName()
 */
@Mixin(Player.class)
public class MixinPlayer {

    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void haruaddon_applyShitterListToDisplayName(
            CallbackInfoReturnable<Component> cir
    ) {
        Player self = (Player)(Object) this;
        // 26.1.2: GameProfile is a record — use .name() not .getName()
        String name = self.getGameProfile().name();
        Component tagged = ShitterList.applyToPlayerName(name);
        if (tagged != null) cir.setReturnValue(tagged);
    }
}