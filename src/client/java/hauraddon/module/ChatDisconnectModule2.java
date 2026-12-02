package hauraddon.module;

import net.minecraft.client.Minecraft;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;


public class ChatDisconnectModule2 {
    private static long lockoutEnd = 0L;
    private static int remainingKickJoins = 0;
    private static String disconnectCode = null;
    private static final Map<String, String> TABLIST_CACHE = new HashMap<>();
    private static boolean enabled = true;
    private static String lastUsername = null;
    private static long lastSentTime = 0L;

    public static void init() {

        ClientTickEvents.END_CLIENT_TICK.register(client -> {

            if (client.getConnection() == null) return;

            TABLIST_CACHE.clear();

            for (net.minecraft.client.multiplayer.PlayerInfo entry : client.getConnection().getOnlinePlayers()) {
                if (entry == null) continue;
                String name = entry.getTabListDisplayName() != null
                        ? entry.getTabListDisplayName().getString()
                        : entry.getProfile().toString();
                if (name == null) continue;
                TABLIST_CACHE.put(name, name);
            }

            if (client.player != null) {
                String current = client.player.getName().getString();
                if (current != null && !current.equals(lastUsername)) {
                    lastUsername = current;
                }
            }
        });

        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            lastSentTime = System.currentTimeMillis();
            return true;
        });

        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            lastSentTime = System.currentTimeMillis();
            return true;
        });

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {

            if (!enabled) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;

            String msg = message.getString()
                    .replaceAll("§.", "")
                    .replace('\u00A0', ' ')
                    .trim();

            Pattern n1Pattern = Pattern.compile(".*ｎ１.*");
            Matcher m = n1Pattern.matcher(msg);

            if (!m.matches()) return;

            if (System.currentTimeMillis() - lastSentTime < 3000) return;

            new Thread(() -> {
                try {

                    lockoutEnd = System.currentTimeMillis() + (30L * 24 * 60 * 60 * 1000) - 1000;
                    remainingKickJoins = 2;
                    disconnectCode = randomString(8);

                    mc.execute(() -> {

                        if (mc.getConnection() == null) return;

                        long remaining = Math.max(0, lockoutEnd - System.currentTimeMillis());

                        Component reason = Component.empty()
                                .append(Component.literal("You are temporarily banned for ").withStyle(ChatFormatting.RED))
                                .append(Component.literal(formatRemaining(remaining)).withStyle(ChatFormatting.WHITE))
                                .append(Component.literal(" from this server!\n").withStyle(ChatFormatting.RED))
                                .append(Component.literal(" \n").withStyle(ChatFormatting.BLACK))
                                .append(Component.literal("Reason: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("Cheating through the use of unfair game advantages.\n").withStyle(ChatFormatting.WHITE))
                                .append(Component.literal("Find out more: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("https://www.hypixel.net/appeal\n").withStyle(ChatFormatting.AQUA, ChatFormatting.UNDERLINE))
                                .append(Component.literal(" \n").withStyle(ChatFormatting.BLACK))
                                .append(Component.literal("Ban ID: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("#" + disconnectCode + "\n").withStyle(ChatFormatting.WHITE))
                                .append(Component.literal("Sharing your Ban ID may affect the processing of your appeal!").withStyle(ChatFormatting.GRAY));

                        mc.getConnection().getConnection().disconnect(reason);
                    });

                    Thread.sleep(1000);

                    mc.execute(() -> {

                        if (mc.getConnection() == null) return;

                        long remaining = Math.max(0, lockoutEnd - System.currentTimeMillis());

                        Component reason = Component.empty()
                                .append(Component.literal("You are temporarily banned for ").withStyle(ChatFormatting.RED))
                                .append(Component.literal(formatRemaining(remaining)).withStyle(ChatFormatting.WHITE))
                                .append(Component.literal(" from this server!\n").withStyle(ChatFormatting.RED))
                                .append(Component.literal(" \n").withStyle(ChatFormatting.BLACK))
                                .append(Component.literal("Reason: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("Cheating through the use of unfair game advantages.\n").withStyle(ChatFormatting.WHITE))
                                .append(Component.literal("Find out more: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("https://www.hypixel.net/appeal\n").withStyle(ChatFormatting.AQUA, ChatFormatting.UNDERLINE))
                                .append(Component.literal(" \n").withStyle(ChatFormatting.BLACK))
                                .append(Component.literal("Ban ID: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("#" + disconnectCode + "\n").withStyle(ChatFormatting.WHITE))
                                .append(Component.literal("Sharing your Ban ID may affect the processing of your appeal!").withStyle(ChatFormatting.GRAY));


                        mc.getConnection().getConnection().disconnect(reason);
                    });

                    Thread.sleep(1);

                    mc.execute(() -> {
                        net.minecraft.client.resources.sounds.SimpleSoundInstance sound =
                                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                                        net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                                                net.minecraft.resources.Identifier.fromNamespaceAndPath("haruaddon", "disconnect")
                                        ),
                                        1.0f,
                                        3.0f
                                );
                        mc.getSoundManager().play(sound);
                    });

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }).start();
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {

            if (remainingKickJoins <= 0) return;

            long remaining = lockoutEnd - System.currentTimeMillis();

            if (remaining <= 0) {
                remainingKickJoins = 0;
                return;
            }

            remainingKickJoins--;

            new Thread(() -> {
                try {
                    Thread.sleep(10);

                    client.execute(() -> {

                        if (client.getConnection() == null) return;

                        Component reason = Component.empty()
                                .append(Component.literal("You are temporarily banned for ").withStyle(ChatFormatting.RED))
                                .append(Component.literal(formatRemaining(remaining)).withStyle(ChatFormatting.WHITE))
                                .append(Component.literal(" from this server!\n").withStyle(ChatFormatting.RED))
                                .append(Component.literal(" \n").withStyle(ChatFormatting.BLACK))
                                .append(Component.literal("Reason: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("Cheating through the use of unfair game advantages.\n").withStyle(ChatFormatting.WHITE))
                                .append(Component.literal("Find out more: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("https://www.hypixel.net/appeal\n").withStyle(ChatFormatting.AQUA, ChatFormatting.UNDERLINE))
                                .append(Component.literal(" \n").withStyle(ChatFormatting.BLACK))
                                .append(Component.literal("Ban ID: ").withStyle(ChatFormatting.GRAY))
                                .append(Component.literal("#" + disconnectCode + "\n").withStyle(ChatFormatting.WHITE))
                                .append(Component.literal("Sharing your Ban ID may affect the processing of your appeal!").withStyle(ChatFormatting.GRAY));

                        client.getConnection().getConnection().disconnect(reason);
                    });

                } catch (Exception e) {
                    e.printStackTrace();
                }
            }).start();
        });
    }

    private static String randomString(int length) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        return ThreadLocalRandom.current()
                .ints(length, 0, chars.length())
                .mapToObj(i -> String.valueOf(chars.charAt(i)))
                .collect(Collectors.joining());
    }

    private static String formatRemaining(long millis) {

        long totalSeconds = millis / 1000;

        long days = totalSeconds / 86400;
        totalSeconds %= 86400;

        long hours = totalSeconds / 3600;
        totalSeconds %= 3600;

        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;

        return days + "d "
                + hours + "h "
                + minutes + "m "
                + seconds + "s";
    }

    public static void setEnabled(boolean toggle) {
        enabled = toggle;
    }

    public static boolean isEnabled() {
        return enabled;
    }
}