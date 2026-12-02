package hauraddon.module;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

public class SpiritBearClicker {

    private static boolean enabled = false;

    private static boolean triggered = false;
    public static int delayTicks = 1;
    private static int tickCounter = 0;

    public static boolean isEnabled() {
        return enabled;
    }

    public static void toggle() {
        enabled = !enabled;
    }

    public static void init() {

        // =========================
        // CHAT DETECTION
        // =========================
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!enabled) return;

            String msg = message.getString();

            // strip formatting + brackets
            msg = msg.replaceAll("§.", "");
            msg = msg.replaceAll("\\[.*?\\]", "").trim();

            if (msg.startsWith("A Spirit Bear has appeared!")) {
                triggered = true;
                tickCounter = 0;
            }
        });

        // =========================
        // TICK HANDLER
        // =========================
        ClientTickEvents.END_CLIENT_TICK.register(SpiritBearClicker::onTick);
    }

    private static void onTick(Minecraft client) {
        if (!enabled) return;
        if (client.player == null || client.level == null) return;
        if (client.gui.screen() != null) return;

        if (!triggered) return;

        tickCounter++;

        if (tickCounter == delayTicks) {

            // optional debug
            client.player.sendSystemMessage(Component.literal("§a[SpiritBear] Click triggered"));

            // =========================
            // YOUR CLICK LOGIC (MERGED)
            // =========================
            if (client.hitResult != null &&
                    client.hitResult.getType() == HitResult.Type.ENTITY) {

                EntityHitResult entityHit = (EntityHitResult) client.hitResult;

                client.gameMode.attack(client.player, entityHit.getEntity());
                client.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);

            } else {
                client.options.keyAttack.setDown(true);
                client.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);

                client.execute(() ->
                        client.options.keyAttack.setDown(false)
                );
            }

            triggered = false;
            tickCounter = 0;
        }
    }
}