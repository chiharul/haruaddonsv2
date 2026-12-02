package hauraddon.mixin.client;

import hauraddon.module.TooltipCleaner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;

@Mixin(AbstractContainerScreen.class)
public class TooltipMixin {
    private static final String GEMSTONES_PREFIX = "Gemstones: ";

    @Inject(method = "getTooltipFromContainerItem", at = @At("RETURN"), cancellable = true)
    private void filterTooltip(ItemStack stack, CallbackInfoReturnable<List<Component>> cir) {
        if (!TooltipCleaner.isEnabled()) return;
        List<Component> lines = cir.getReturnValue();
        List<Component> filteredLines = new ArrayList<>(lines.size());
        for (Component line : lines) {
            String raw = line.getString();
            int prefixStart = raw.indexOf(GEMSTONES_PREFIX);
            if (prefixStart != -1) {
                filteredLines.add(removeRange(line, prefixStart, prefixStart + GEMSTONES_PREFIX.length()));
            } else {
                filteredLines.add(line);
            }
        }
        cir.setReturnValue(filteredLines);
    }

    private static Component removeRange(Component source, int start, int end) {
        MutableComponent result = Component.empty();

        if (start > 0) {
            result.append(copySubText(source, 0, start));
        }
        if (end < source.getString().length()) {
            result.append(copySubText(source, end, source.getString().length()));
        }

        return result;
    }

    private static MutableComponent copySubText(Component source, int start, int end) {
        MutableComponent out = Component.empty();
        int[] pos = {0};

        source.visit((style, str) -> {
            int sectionStart = pos[0];
            int sectionEnd = sectionStart + str.length();
            pos[0] = sectionEnd;

            int overlapStart = Math.max(sectionStart, start);
            int overlapEnd = Math.min(sectionEnd, end);

            if (overlapStart < overlapEnd) {
                String slice = str.substring(overlapStart - sectionStart, overlapEnd - sectionStart);
                out.append(Component.literal(slice).setStyle(style));
            }
            return java.util.Optional.empty();
        }, Style.EMPTY);

        return out;
    }
}
