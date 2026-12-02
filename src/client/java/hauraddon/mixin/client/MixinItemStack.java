package hauraddon.mixin.client;

import hauraddon.module.ShitterList;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Intercepts ItemStack#getTooltipLines to scan each tooltip line for listed
 * player names and inject the [SL] tag.  Useful for Skyblock lobby selectors
 * or any item that shows a player username in its tooltip.
 *
 * Mojang mapping (26.1.x): net.minecraft.world.item.ItemStack
 * Method: getTooltipLines(Item.TooltipContext, Player, TooltipFlag) -> List<Component>
 *
 * Note: In some 26.1.x builds this method was renamed or the signature was
 * adjusted.  If this mixin fails, check mcsrc.dev for the current overload and
 * update the method string below.
 */
@Mixin(ItemStack.class)
public class MixinItemStack {

    @Inject(
        method = "getTooltipLines(Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/TooltipFlag;)Ljava/util/List;",
        at = @At("RETURN"),
        cancellable = true
    )
    private void haruaddon_processTooltipLines(
            Item.TooltipContext context,
            Player player,
            TooltipFlag flag,
            CallbackInfoReturnable<List<Component>> cir
    ) {
        List<Component> original = cir.getReturnValue();
        if (original == null || original.isEmpty()) return;

        List<Component> modified = null;
        for (int i = 0; i < original.size(); i++) {
            Component line = original.get(i);
            Component processed = ShitterList.processMessage(line);
            if (processed != line) {
                if (modified == null) modified = new ArrayList<>(original);
                modified.set(i, processed);
            }
        }
        if (modified != null) cir.setReturnValue(modified);
    }
}