package hauraddon.module;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.phys.AABB;
import java.util.Random;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

public class AutoFishZenMode {

    private static boolean enabled = false;
    private static final Random random = new Random();

    private static String triggerName = "!!!";
    private static int minDelay = 75;
    private static int maxDelay = 100;
    private static int minCastDelay = 65;
    private static int maxCastDelay = 85;

    private static long triggerTime = -1;
    private static long bobberStartTime = -1;
    private static long noBobberStartTime = -1;
    private static long lastBobberSeenTime = System.currentTimeMillis();

    private static boolean waiting = false;
    private static boolean timeoutRecast = false;
    private static boolean isActionLocked = false;
    private static boolean shouldRecastAfterReel = false;

    public static boolean isEnabled() { return enabled; }
    public static void toggle() {
        enabled = !enabled;
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal("§a[ZenMode] §f" + (enabled ? "Enabled" : "Disabled")));
        }
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(AutoFishZenMode::onTick);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {

            dispatcher.register(literal("zen_settrigger")
                    .then(argument("value", StringArgumentType.word())
                            .executes(context -> {
                                triggerName = StringArgumentType.getString(context, "value");
                                Minecraft.getInstance().player.sendSystemMessage(Component.literal("§a[ZenMode] §fTrigger set to: " + triggerName));
                                return 1;
                            })
                    )
            );

            dispatcher.register(literal("zen_setdelay")
                    .then(argument("value", StringArgumentType.word())
                            .executes(context -> {
                                try {
                                    int value = Integer.parseInt(StringArgumentType.getString(context, "value"));
                                    minDelay = Math.max(0, value - 10);
                                    maxDelay = value;
                                    Minecraft.getInstance().player.sendSystemMessage(Component.literal("§a[ZenMode] §fReel delay set to ~" + value + "ms"));
                                } catch (Exception e) {
                                    Minecraft.getInstance().player.sendSystemMessage(Component.literal("§c[ZenMode] Invalid number"));
                                }
                                return 1;
                            })
                    )
            );

            dispatcher.register(literal("zen_setcastdelay")
                    .then(argument("value", StringArgumentType.word())
                            .executes(context -> {
                                try {
                                    int value = Integer.parseInt(StringArgumentType.getString(context, "value"));
                                    minCastDelay = Math.max(0, value - 10);
                                    maxCastDelay = value;
                                    Minecraft.getInstance().player.sendSystemMessage(Component.literal("§a[ZenMode] §fCast delay set to ~" + value + "ms"));
                                } catch (Exception e) {
                                    Minecraft.getInstance().player.sendSystemMessage(Component.literal("§c[ZenMode] Invalid number"));
                                }
                                return 1;
                            })
                    )
            );
        });
    }

    private static void onTick(Minecraft client) {
        if (!enabled) return;
        if (client.player == null || client.level == null) return;
        if (client.gui.screen() != null) return;

        if (shouldRecastAfterReel) {
            shouldRecastAfterReel = false;
            if (client.player.getMainHandItem().getItem() instanceof FishingRodItem) {
                recastRod(client);
            }
        }

        LocalPlayer player = client.player;
        FishingHook bobber = player.fishing;

        if (bobber == null) {
            if (noBobberStartTime == -1) noBobberStartTime = System.currentTimeMillis();

            if (System.currentTimeMillis() - noBobberStartTime >= 3000) {
                boolean isHoldingRod = client.player.getMainHandItem().getItem() instanceof FishingRodItem
                        || client.player.getOffhandItem().getItem() instanceof FishingRodItem;
                if (isHoldingRod) recastRod(client);
                noBobberStartTime = System.currentTimeMillis();
            }

            reset();
            bobberStartTime = -1;

            if (!timeoutRecast && System.currentTimeMillis() - lastBobberSeenTime >= 10) {
                timeoutRecast = true;
                if (client.player.getMainHandItem().getItem() instanceof FishingRodItem) {
                    recastRod(client);
                }
            }
            return;
        }

        noBobberStartTime = -1;
        lastBobberSeenTime = System.currentTimeMillis();
        timeoutRecast = false;

        if (bobberStartTime == -1) bobberStartTime = System.currentTimeMillis();

        AABB box = bobber.getBoundingBox().inflate(1.5);
        boolean foundTrigger = false;

        for (Entity entity : client.level.getEntities(bobber, box)) {
            if (entity.getCustomName() != null) {
                String name = entity.getCustomName().getString();
                if (name.contains(triggerName)) {
                    foundTrigger = true;
                    break;
                }
            }
        }

        if (foundTrigger && !waiting) {
            waiting = true;
            triggerTime = System.currentTimeMillis() + (minDelay + random.nextInt(maxDelay - minDelay + 1));
            client.player.sendSystemMessage(Component.literal("§a[ZenMode] §fFish detected! Reeling in..."));
        }

        if (waiting && System.currentTimeMillis() >= triggerTime) {
            reelIn(client);
            reset();
        }

        if (!waiting && bobberStartTime != -1 && System.currentTimeMillis() - bobberStartTime >= 4000) {
            reelIn(client);
            bobberStartTime = -1;
            reset();
        }
    }

    private static void recastRod(Minecraft client) {
        if (client.gameMode == null || client.player == null) return;
        if (isActionLocked) return;
        isActionLocked = true;
        client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
        new Thread(() -> {
            try { Thread.sleep(minCastDelay + random.nextInt(maxCastDelay - minCastDelay + 1)); }
            catch (InterruptedException ignored) {}
            isActionLocked = false;
        }).start();
    }

    private static void reelIn(Minecraft client) {
        shouldRecastAfterReel = true;
        if (client.gameMode == null || client.player == null) return;
        if (isActionLocked) return;
        isActionLocked = true;
        client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
        new Thread(() -> {
            try { Thread.sleep(minDelay + random.nextInt(maxDelay - minDelay + 1)); }
            catch (InterruptedException ignored) {}
            isActionLocked = false;
        }).start();
    }

    private static void reset() {
        waiting = false;
        triggerTime = -1;
    }
}