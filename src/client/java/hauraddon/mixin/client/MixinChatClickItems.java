package hauraddon.mixin.client;

import hauraddon.module.ChatClickItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/**
 * Scans incoming chat messages for known item names and makes them
 * clickable — clicking runs /bz <item name>.
 */
@Mixin(ChatComponent.class)
public class MixinChatClickItems {

    // Item name → bazaar command argument
    private static final Map<String, String> ITEMS = new LinkedHashMap<>();
    static {
        ITEMS.put("FTX 3070",              "FTX 3070");
        ITEMS.put("Electron Transmitter",  "Electron Transmitter");
        ITEMS.put("Robotron Reflector",    "Robotron Reflector");
        ITEMS.put("Superlite Motor",       "Superlite Motor");
        ITEMS.put("Control Switch",        "Control Switch");
        ITEMS.put("Synthetic Heart",       "Synthetic Heart");
    }

    @ModifyVariable(
            method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("HEAD"),
            argsOnly = true
    )
    private Component hauraddon_makeItemsClickable(Component message) {
        // ✅ Use your module toggle
        if (!ChatClickItems.isEnabled()) return message;

        String raw = message.getString();

        // Check if any item name appears
        boolean hasMatch = false;
        for (String item : ITEMS.keySet()) {
            if (raw.contains(item)) {
                hasMatch = true;
                break;
            }
        }
        if (!hasMatch) return message;

        return rewrite(message);
    }

    private static Component rewrite(Component original) {
        String raw = original.getString();

        String matchedItem = null;
        int matchStart = Integer.MAX_VALUE;

        // Find earliest match
        for (String item : ITEMS.keySet()) {
            int idx = raw.indexOf(item);
            if (idx != -1 && idx < matchStart) {
                matchStart = idx;
                matchedItem = item;
            }
        }

        if (matchedItem == null) return original;

        int matchEnd = matchStart + matchedItem.length();
        String bzArg = ITEMS.get(matchedItem);

        MutableComponent result = Component.empty();

        // Before match
        if (matchStart > 0) {
            result.append(copySubText(original, 0, matchStart));
        }

        // Clickable item
        String command = "/bz " + bzArg;
        MutableComponent link = Component.literal(matchedItem)
                .withStyle(s -> s
                        .withClickEvent(new ClickEvent.RunCommand(command))
                        .withUnderlined(true)
                        .withColor(ChatFormatting.AQUA)
                );

        result.append(link);

        // After match (recursive)
        if (matchEnd < raw.length()) {
            Component rest = copySubText(original, matchEnd, raw.length());
            result.append(rewrite(rest));
        }

        return result;
    }

    private static MutableComponent copySubText(Component source, int start, int end) {
        MutableComponent out = Component.empty();
        int[] pos = {0};

        source.visit((style, str) -> {
            int sStart = pos[0];
            int sEnd = sStart + str.length();
            pos[0] = sEnd;

            int overlapStart = Math.max(sStart, start);
            int overlapEnd = Math.min(sEnd, end);

            if (overlapStart < overlapEnd) {
                String slice = str.substring(overlapStart - sStart, overlapEnd - sStart);
                out.append(Component.literal(slice).setStyle(style));
            }
            return java.util.Optional.empty();
        }, Style.EMPTY);

        return out;
    }
}