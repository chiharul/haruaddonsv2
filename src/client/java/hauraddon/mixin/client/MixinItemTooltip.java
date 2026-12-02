package hauraddon.mixin.client;

import hauraddon.module.FriendList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * Intercepts ItemStack#getTooltip and runs each tooltip line through
 * FriendList.processMessage() so flagged player names are highlighted.
 *
 * Targets: net.minecraft.item.ItemStack (yarn 1.21.10)
 */
@Mixin(ItemStack.class)
public class MixinItemTooltip {

    @Inject(
            method = "getTooltipLines",
            at = @At("RETURN"),
            cancellable = true
    )
    private void hauraddon_processTooltipLines(
            Item.TooltipContext context,
            Player player,
            TooltipFlag type,
            CallbackInfoReturnable<List<Component>> cir
    ) {
        List<Component> original = cir.getReturnValue();
        if (original == null || original.isEmpty()) return;

        List<Component> modified = null;

        for (int i = 0; i < original.size(); i++) {
            Component line = original.get(i);
            Component processed = FriendList.processMessage(line);
            if (processed != line) {
                if (modified == null) {
                    modified = new ArrayList<>(original);
                }
                modified.set(i, processed);
            }
        }

        if (modified != null) {
            cir.setReturnValue(modified);
        }
    }
}