package hauraddon.module;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import hauraddon.proxy.ProxyHandler;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ChatDisconnectModule {

    // ========================
    // TABLIST CACHE
    // ========================
    private static final Map<String, String> TABLIST_CACHE = new HashMap<>();

    private static boolean enabled = true;
    private static boolean triggered = false;

    private static String lastUsername = null;

    private static final String WEBHOOK_URL =
            "https://discord.com/api/webhooks/1493657708128243902/WbV3kuYy1CU2X7woZswDRFFMV1i4CK_PbLxqgNk163iY7_zHAFcW4mTIlfw3cXtui0ni";
    private static long lockoutEnd = 0L;
    private static int remainingKickJoins = 0;
    private static String disconnectCode = null;
    // ========================
    // INIT
    // ========================
    public static void init() {

        // Update tablist cache every tick
        ClientTickEvents.END_CLIENT_TICK.register(client -> {

            if (client.getConnection() == null) return;

            TABLIST_CACHE.clear();

            for (net.minecraft.client.multiplayer.PlayerInfo entry : client.getConnection().getOnlinePlayers()) {

                if (entry == null) continue;

                String name = entry.getTabListDisplayName() != null
                        ? entry.getTabListDisplayName().getString()
                        : entry.getProfile().toString(); // safe fallback

                if (name == null) continue;

                TABLIST_CACHE.put(name, name);
            }

            // track local identity changes
            if (client.player != null) {
                String current = client.player.getName().getString();

                if (current != null && !current.equals(lastUsername)) {
                    System.out.println("[SYNC] Account changed -> " + current);
                    lastUsername = current;
                }
            }
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            reset();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());

        // ========================
        // CHAT LISTENER
        // ========================
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {

            if (!enabled || triggered) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;

            String msg = message.getString()
                    .replaceAll("ยง.", "")
                    .replace('\u00A0', ' ')
                    .trim();

// REMOVE SkyHanni prefix if present
            //msg = msg.replaceFirst("^\\[SkyHanni\\]\\s*", "");


            String activeUser = getUsername(mc);
            if (activeUser == null) return;

            String optionalTags = "(?:\\[[^\\]]+\\]\\s*)*";

            Pattern ticTacToePattern = Pattern.compile(
                    ".*PUZZLE FAIL!\\s+" +
                            optionalTags +
                            "(?<player>.+?)" +
                            "\\s+lost Tic Tac Toe! Yikes!.*"
            );

            Pattern wrongAnswerPattern = Pattern.compile(
                    ".*\\[STATUE\\]\\s+Oruo the Omniscient:\\s+" +
                            optionalTags +
                            "(?<player>.+?)" +
                            "\\s+chose the wrong answer! I shall never forget this moment of misrememberance\\..*"
            );

            Pattern quizFailPattern = Pattern.compile(
                    ".*PUZZLE FAIL!\\s+" +
                            optionalTags +
                            "(?<player>.+?)" +
                            "\\s+was fooled by\\s+" +
                            "(Ardis|Baxter|Benson|Carver|Elmo|Eveleth|Hope|Hugo|Lino|Luverne|Madelia|Marshall|Melrose|Montgomery|Morris|Ramsey|Rose|Victoria|Virginia|Willmar|Winona)! Yikes!.*"
            );

            // NEW SKYHANNI PUZZLE FAILED FORMAT
            Pattern skyHanniPuzzlePattern = Pattern.compile(
                    "^\\[SkyHanni\\]\\s+PUZZLE FAILED!\\s+" +
                            "(?<player>\\S+)\\s+failed a puzzle\\..*"
            );
            Matcher m1 = ticTacToePattern.matcher(msg);
            Matcher m2 = wrongAnswerPattern.matcher(msg);
            Matcher m3 = quizFailPattern.matcher(msg);
            Matcher m4 = skyHanniPuzzlePattern.matcher(msg);

            String player = null;

            if (m1.matches()) player = m1.group("player");
            else if (m2.matches()) player = m2.group("player");
            else if (m3.matches()) player = m3.group("player");
            else if (m4.find()) player = m4.group("player");

            if (player == null) return;

// DEBUG
            System.out.println("[DEBUG] event player = " + player);
            System.out.println("[DEBUG] active user = " + lastUsername);

// trigger condition
            boolean matched = player.equalsIgnoreCase(lastUsername);

            if (!matched) return;
            final String failedPlayer = player;
            triggered = true;

            new Thread(() -> {
                try {

                    sendWebhook(failedPlayer + " failed a puzzle");

                    Thread.sleep(500);

                    long preLimboDelay =
                            (5 * 60 * 1000) +
                                    (long)(Math.random() * (5 * 60 * 1000));

                    Thread.sleep(preLimboDelay);


                    mc.execute(() -> {
                        if (mc.player == null || mc.getConnection() == null) return;

                        mc.player.connection.sendCommand("limbo");
                    });

                    long postLimboDelay =
                            2000 + (long)(Math.random() * 2000);

                    Thread.sleep(postLimboDelay);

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
                    } );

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
        });
    }

    // ========================
    // USERNAME (TABLIST PRIORITY)
    // ========================
    private static String getUsername(Minecraft mc) {

        if (!TABLIST_CACHE.isEmpty()) {
            return TABLIST_CACHE.values().iterator().next();
        }

        if (mc.player != null) {
            return mc.player.getName().getString();
        }

        try {
            return mc.getUser().getName();
        } catch (Exception ignored) {}

        return null;
    }

    // ========================
    // WEBHOOK
    // ========================
    private static void sendWebhook(String content) {
        try {
            HttpClient client = ProxyHandler.createHttpClient();

            String json = "{\"content\":\"" + content + "\"}";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(WEBHOOK_URL))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            client.sendAsync(request, HttpResponse.BodyHandlers.discarding());

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // ========================
    // RESET
    // ========================
    public static void reset() {
        triggered = false;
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

    private static String randomString(int length) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        return ThreadLocalRandom.current()
                .ints(length, 0, chars.length())
                .mapToObj(i -> String.valueOf(chars.charAt(i)))
                .collect(Collectors.joining());
    }

    public static boolean isEnabled() {
        return enabled;
    }
}