package hauraddon.module;

import hauraddon.gui.KeybindManager;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.List;
import java.util.Optional;

public class TooltipCleaner {

    private static final String GEMSTONE_PREFIX = "Gemstones: ";

    private static boolean enabled = false;

    // Call once from HaruaddonClient.onInitializeClient()
    public static void init() {
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            if (!enabled) return;
            filterTooltip(lines);
        });
    }

    public static boolean isEnabled() { return enabled; }

    public static void toggle() {
        enabled = !enabled;
        KeybindManager.setModuleEnabled("TooltipCleaner", enabled);
    }

    public static void enable()  { if (!enabled) toggle(); }
    public static void disable() { if  (enabled) toggle(); }

    // -------------------------------------------------------------------------

    private static void filterTooltip(List<Component> lines) {
        for (int i = 0; i < lines.size(); i++) {
            Component line = lines.get(i);
            String plain = line.getString();

            int idx = plain.indexOf(GEMSTONE_PREFIX);
            if (idx == -1) continue;

            lines.set(i, removeRange(line, idx, idx + GEMSTONE_PREFIX.length()));
        }
    }

    /**
     * Returns a copy of {@code src} with characters [start, end) removed,
     * preserving all nested colors / styles outside that range.
     */
    private static Component removeRange(Component src, int start, int end) {
        Component before = start > 0        ? copySubText(src, 0,   start) : null;
        Component after  = end < src.getString().length() ? copySubText(src, end, src.getString().length()) : null;

        if (before == null && after == null) return Component.empty();
        if (before == null) return after;
        if (after  == null) return before;

        MutableComponent result = before.copy();
        result.append(after);
        return result;
    }

    /**
     * Copies characters [from, to) from {@code src} using the component visitor
     * so per-character styles (color, bold, italic …) are preserved exactly.
     */
    private static Component copySubText(Component src, int from, int to) {
        MutableComponent out = Component.empty();
        int[] pos = {0};

        src.visit((style, text) -> {
            int segStart = pos[0];
            int segEnd   = pos[0] + text.length();
            pos[0]       = segEnd;

            int clipStart = Math.max(segStart, from);
            int clipEnd   = Math.min(segEnd,   to);
            if (clipStart < clipEnd) {
                String slice = text.substring(clipStart - segStart, clipEnd - segStart);
                out.append(Component.literal(slice).withStyle(style));
            }
            return Optional.empty();   // keep visiting all siblings
        }, Style.EMPTY);

        return out;
    }
}