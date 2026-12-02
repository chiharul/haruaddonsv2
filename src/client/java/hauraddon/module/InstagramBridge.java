package hauraddon.module;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import hauraddon.proxy.ProxyHandler;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

public class InstagramBridge {

    private static final String BASE_URL = "http://localhost:3000";
    private static final Gson GSON = new Gson();

    private static boolean enabled = false;
    private static ScheduledExecutorService scheduler;

    public static boolean soundEnabled = true;
    public static float soundVolume = 1.0f;

    // FIXED NAMESPACE
    public static String soundId = "haruaddon:ig_notify";

    public static boolean isEnabled() {
        return enabled;
    }

    public static void enable() {

        if (enabled) return;

        enabled = true;

        scheduler = Executors.newSingleThreadScheduledExecutor();

        scheduler.scheduleAtFixedRate(
                InstagramBridge::pollMessages,
                0,
                3,
                TimeUnit.SECONDS
        );

        sendToChat(buildPlain(
                ChatFormatting.GREEN +
                        "[IG Bridge] Connected — polling for messages."
        ));
    }

    public static void disable() {

        if (!enabled) return;

        enabled = false;

        if (scheduler != null) {
            scheduler.shutdownNow();
        }

        sendToChat(buildPlain(
                ChatFormatting.RED +
                        "[IG Bridge] Disconnected."
        ));
    }

    public static void toggle() {

        if (enabled) {
            disable();
        } else {
            enable();
        }
    }

    public static void sendMessage(String text) {

        if (!enabled) {

            sendToChat(buildPlain(
                    ChatFormatting.RED +
                            "[IG Bridge] Not enabled. Use /igbridge to toggle."
            ));

            return;
        }

        new Thread(() -> {

            try {

                JsonObject body = new JsonObject();
                body.addProperty("text", text);

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(BASE_URL + "/send"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                        .build();

                HttpResponse<String> response =
                        ProxyHandler.createHttpClient().send(
                                request,
                                HttpResponse.BodyHandlers.ofString()
                        );

                if (response.statusCode() == 200) {

                    sendToChat(buildPlain(
                            ChatFormatting.LIGHT_PURPLE +
                                    "[MC -> IG]: " +
                                    ChatFormatting.WHITE +
                                    text
                    ));

                } else {

                    sendToChat(buildPlain(
                            ChatFormatting.RED +
                                    "[IG Bridge] Send failed: HTTP " +
                                    response.statusCode()
                    ));
                }

            } catch (Exception e) {

                sendToChat(buildPlain(
                        ChatFormatting.RED +
                                "[IG Bridge] Send error: " +
                                e.getMessage()
                ));
            }

        }).start();
    }

    private static void pollMessages() {

        try {

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/messages"))
                    .GET()
                    .build();

            HttpResponse<String> response =
                    ProxyHandler.createHttpClient().send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

            if (response.statusCode() != 200) return;

            JsonArray messages =
                    GSON.fromJson(response.body(), JsonArray.class);

            if (messages == null || messages.isEmpty()) return;

            for (var el : messages) {

                JsonObject msg = el.getAsJsonObject();

                String sender =
                        msg.has("sender")
                                ? msg.get("sender").getAsString()
                                : "?";

                String type =
                        msg.has("type")
                                ? msg.get("type").getAsString()
                                : "unknown";

                String replyTo =
                        msg.has("reply_to")
                                ? msg.get("reply_to").getAsString()
                                : null;

                Component chatLine = switch (type) {

                    case "text" -> {

                        String text =
                                msg.has("text")
                                        ? msg.get("text").getAsString()
                                        : "";

                        yield buildPlain(
                                ChatFormatting.LIGHT_PURPLE +
                                        "[IG] " +
                                        ChatFormatting.AQUA +
                                        sender +
                                        ": " +
                                        ChatFormatting.WHITE +
                                        text
                        );
                    }

                    case "image" -> buildPlain(
                            ChatFormatting.LIGHT_PURPLE +
                                    "[IG] " +
                                    ChatFormatting.AQUA +
                                    sender +
                                    ChatFormatting.GRAY +
                                    " sent an image."
                    );

                    case "video" -> buildPlain(
                            ChatFormatting.LIGHT_PURPLE +
                                    "[IG] " +
                                    ChatFormatting.AQUA +
                                    sender +
                                    ChatFormatting.GRAY +
                                    " sent a video."
                    );

                    case "voice" -> buildPlain(
                            ChatFormatting.LIGHT_PURPLE +
                                    "[IG] " +
                                    ChatFormatting.AQUA +
                                    sender +
                                    ChatFormatting.GRAY +
                                    " sent a voice message."
                    );

                    case "reel" -> buildLinkMessage(
                            sender,
                            msg.has("url")
                                    ? msg.get("url").getAsString()
                                    : "",
                            "reel"
                    );

                    case "link" -> buildLinkMessage(
                            sender,
                            msg.has("url")
                                    ? msg.get("url").getAsString()
                                    : "",
                            "link"
                    );

                    case "reaction" -> {

                        String emoji =
                                msg.has("text")
                                        ? msg.get("text").getAsString()
                                        : "👍";

                        yield buildPlain(
                                ChatFormatting.LIGHT_PURPLE +
                                        "[IG] " +
                                        ChatFormatting.AQUA +
                                        sender +
                                        ChatFormatting.GRAY +
                                        " reacted: " +
                                        ChatFormatting.WHITE +
                                        emoji
                        );
                    }

                    default -> buildPlain(
                            ChatFormatting.LIGHT_PURPLE +
                                    "[IG] " +
                                    ChatFormatting.AQUA +
                                    sender +
                                    ChatFormatting.GRAY +
                                    " sent a message."
                    );
                };

                if (replyTo != null && !replyTo.isEmpty()) {

                    sendToChat(buildPlain(
                            ChatFormatting.DARK_GRAY +
                                    "  ↩ replying to: " +
                                    ChatFormatting.GRAY +
                                    replyTo +
                                    " ⬇"
                    ));
                }

                sendToChat(chatLine);

                playNotifySound();
            }

        } catch (Exception ignored) {
        }
    }

    private static void playNotifySound() {

        if (!soundEnabled) return;

        Minecraft mc = Minecraft.getInstance();

        if (mc == null) return;

        mc.execute(() -> {

            try {

                SoundEvent sound;

                String id =
                        soundId == null || soundId.isBlank()
                                ? "haruaddon:ig_notify"
                                : soundId;

                if (id.equals("haruaddon:ig_notify")) {

                    sound = ModSounds.IG_NOTIFY;

                } else {

                    String[] parts = id.contains(":")
                            ? id.split(":", 2)
                            : new String[]{"haruaddon", id};

                    sound = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.getValue(
                            Identifier.fromNamespaceAndPath(parts[0], parts[1])
                    );

                    if (sound == null) {
                        sound = ModSounds.IG_NOTIFY;
                    }
                }

                SimpleSoundInstance instance =
                        SimpleSoundInstance.forUI(
                                sound,
                                1.0f,
                                soundVolume
                        );

                mc.getSoundManager().play(instance);

            } catch (Exception e) {

                System.out.println(
                        "[IG Sound] Error: " + e.getMessage()
                );

                e.printStackTrace();
            }
        });
    }

    private static Component buildLinkMessage(
            String sender,
            String url,
            String kind
    ) {

        String label =
                kind.equals("reel")
                        ? "sent a reel: "
                        : "sent a link: ";

        String linkText =
                kind.equals("reel")
                        ? "open reel"
                        : "open link";

        Component prefix = Component.literal(
                ChatFormatting.LIGHT_PURPLE +
                        "[IG] " +
                        ChatFormatting.AQUA +
                        sender +
                        ChatFormatting.GRAY +
                        " " +
                        label
        );

        if (url == null || url.isEmpty()) {

            return Component.empty()
                    .append(prefix)
                    .append(Component.literal(
                            ChatFormatting.DARK_GRAY +
                                    "[unavailable]"
                    ));
        }

        Component link = Component.literal(
                        ChatFormatting.AQUA +
                                "" +
                                ChatFormatting.UNDERLINE +
                                linkText
                )
                .withStyle(s -> s
                        .withClickEvent(
                                new ClickEvent.OpenUrl(
                                        URI.create(url)
                                )
                        )
                        .withHoverEvent(
                                new HoverEvent.ShowText(
                                        Component.literal(url)
                                )
                        )
                        .withUnderlined(true)
                        .withColor(ChatFormatting.AQUA)
                );

        return Component.empty()
                .append(prefix)
                .append(link);
    }

    private static Component buildPlain(String message) {
        return Component.literal(message);
    }

    private static void sendToChat(Component message) {

        Minecraft mc = Minecraft.getInstance();

        if (mc == null) return;

        mc.execute(() -> {

            if (mc.player != null) {
                mc.player.sendSystemMessage(message);
            }
        });
    }
}