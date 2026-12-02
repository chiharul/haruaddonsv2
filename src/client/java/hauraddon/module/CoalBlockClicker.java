package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;

public class CoalBlockClicker {

    private static boolean enabled = false;

    private static final BlockPos WATCH_POS = new BlockPos(7, 77, 34);

    // Ported from M4State: bearTimer = -1 means not spawning
    // counts down each server tick, fires at 0
    private static int  bearTimer       = -1;
    private static long lastWorldTime   = -1;
    private static long lastDetectTime  = -1; // debounce duplicate detections

    public static boolean isEnabled() { return enabled; }
    public static void toggle() {
        enabled = !enabled;
        bearTimer      = -1;
        lastWorldTime  = -1;
        lastDetectTime = -1;
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(CoalBlockClicker::onTick);
    }

    // Called by mixin on block update
    public static void onBlockUpdate(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (!enabled) return;
        if (!pos.equals(WATCH_POS)) return;

        if (state.getBlock() == Blocks.COAL_BLOCK) {
            sendToChat("§e[CoalClicker] §fCoal block detected at §b7 77 34§f! Waiting for sea lantern...");
        }

        // Ported from M4State: bearTimer = 69 when sea lantern appears
        // Debounce: ignore duplicate packets within 500ms
        if (state.getBlock() == Blocks.SEA_LANTERN && bearTimer == -1) {
            long now = System.currentTimeMillis();
            if (now - lastDetectTime > 500) {
                lastDetectTime = now;
                bearTimer = 69;
                sendToChat("§e[CoalClicker] §fSea lantern detected! Clicking in §a69 §fserver ticks...");
            }
        }
    }

    private static void onTick(Minecraft client) {
        if (!enabled || bearTimer < 0) return;
        if (client.player == null || client.level == null) return;

        // Only decrement on actual server ticks (world time advancing)
        // Ported from M4State: on<TickEvent.Server> { if (bearTimer > 0) bearTimer-- }
        long currentWorldTime = client.level.getGameTime();
        if (currentWorldTime == lastWorldTime) return; // same tick, skip
        lastWorldTime = currentWorldTime;

        if (bearTimer > 0) {
            bearTimer--;

            if (bearTimer == 10) {
                sendToChat("§e[CoalClicker] §f10 server ticks remaining!");
            }
        }

        if (bearTimer == 0) {
            bearTimer = -1;
            doLeftClick(client);
        }
    }

    private static void doLeftClick(Minecraft client) {
        sendToChat("§a[CoalClicker] §fFiring left click!");
        if (client.gameMode != null) {
            client.gameMode.startDestroyBlock(WATCH_POS, Direction.UP);
            client.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        }
    }

    private static void sendToChat(String message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        mc.execute(() -> {
            if (mc.player != null)
                mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(message));
        });
    }
}