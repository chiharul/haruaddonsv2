package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.phys.AABB;
import java.util.Random;

public class AutoFishHaruMode {

    private static boolean enabled = false;
    private static final Random random = new Random();
    private static long triggerTime = -1;
    private static boolean waiting = false;
    private static long lastBobberSeenTime = System.currentTimeMillis();
    private static boolean timeoutRecast = false;
    private static boolean isActionLocked = false;

    public static boolean isEnabled() { return enabled; }
    public static void toggle() { enabled = !enabled; }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(AutoFishHaruMode::onTick);
    }

    private static void onTick(Minecraft client) {
        if (!enabled) return;
        if (client.player == null || client.level == null) return;
        if (client.gui.screen() != null) return;

        LocalPlayer player = client.player;
        FishingHook bobber = player.fishing;

        if (bobber == null) {
            reset();
            if (!timeoutRecast && System.currentTimeMillis() - lastBobberSeenTime >= 10) {
                timeoutRecast = true;
                recastRod(client);
            }
            return;
        }

        lastBobberSeenTime = System.currentTimeMillis();
        timeoutRecast = false;

        AABB box = bobber.getBoundingBox().inflate(1.5);
        boolean foundTrigger = false;

        for (Entity entity : client.level.getEntities(bobber, box)) {
            if (entity.getCustomName() != null) {
                String name = entity.getCustomName().getString();
                if (name.contains("!!!")) {
                    foundTrigger = true;
                    break;
                }
            }
        }

        if (foundTrigger && !waiting) {
            waiting = true;
            triggerTime = System.currentTimeMillis() + (75 + random.nextInt(25));
            client.player.sendSystemMessage(Component.literal("§a[AutoFish] §fFish detected! Reeling in..."));
        }

        if (waiting && System.currentTimeMillis() >= triggerTime) {
            reelIn(client);
            reset();
        }
    }

    private static void recastRod(Minecraft client) {
        if (client.gameMode == null || client.player == null) return;
        if (isActionLocked) return;
        isActionLocked = true;
        client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
        new Thread(() -> {
            try { Thread.sleep(10); } catch (InterruptedException ignored) {}
            isActionLocked = false;
        }).start();
    }

    private static void reelIn(Minecraft client) {
        if (client.gameMode == null || client.player == null) return;
        if (isActionLocked) return;
        isActionLocked = true;
        client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
        new Thread(() -> {
            try { Thread.sleep(50); } catch (InterruptedException ignored) {}
            isActionLocked = false;
        }).start();
    }

    private static void reset() {
        waiting = false;
        triggerTime = -1;
    }
}