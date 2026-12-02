package hauraddon.module;

import net.minecraft.client.Minecraft;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;

public class ChatBypass {

    private static boolean enabled = true;
    private static int mode = 1; // 1 = font, 2 = dots

    private static String prefix = "";
    private static String pendingMessage = "";
    private static long pendingMessageAt = 0L;
    private static boolean replayingBlockedMessage = false;

    private static final String NORMAL = "qwertyuiopasdfghjklzxcvbnmQWERTYUIOPASDFGHJKLZXCVBNM0123456789";
    private static final String CUSTOM =
            "\uFF51\uFF57\uFF45\uFF52\uFF54\uFF59\uFF55\uFF49\uFF4F\uFF50" +
            "\uFF41\uFF53\uFF44\uFF46\uFF47\uFF48\uFF4A\uFF4B\uFF4C\uFF5A" +
            "\uFF58\uFF43\uFF56\uFF42\uFF4E\uFF4D" +
            "\uFF31\uFF37\uFF25\uFF32\uFF34\uFF39\uFF35\uFF29\uFF2F\uFF30" +
            "\uFF21\uFF33\uFF24\uFF26\uFF27\uFF28\uFF2A\uFF2B\uFF2C\uFF3A" +
            "\uFF38\uFF23\uFF36\uFF22\uFF2E\uFF2D" +
            "\uFF10\uFF11\uFF12\uFF13\uFF14\uFF15\uFF16\uFF17\uFF18\uFF19";

    public static boolean isEnabled() {
        return enabled;
    }

    public static void toggle() {
        enabled = !enabled;
    }

    public static int getMode() {
        return mode;
    }

    public static void setMode(int m) {
        mode = m;
    }

    public static String getModeName() {
        return mode == 1 ? "Font" : "Dots";
    }

    public static void init() {

        // Track the last message we actually tried to send so we do not depend on
        // whatever text the server returns when moderation blocks it.
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            prefix = "";
            pendingMessage = "";
            pendingMessageAt = 0L;

            if (replayingBlockedMessage || !enabled) {
                return true;
            }

            if (message.startsWith("/")) {
                String[] split = message.split(" ");
                prefix = split[0];

                boolean supportedWhisper = prefix.equalsIgnoreCase("/msg")
                        || prefix.equalsIgnoreCase("/message")
                        || prefix.equalsIgnoreCase("/t")
                        || prefix.equalsIgnoreCase("/tell")
                        || prefix.equalsIgnoreCase("/w");

                if (!supportedWhisper) {
                    return true;
                }

                if (split.length > 1) {
                    prefix += " " + split[1];
                }

                if (split.length > 2) {
                    pendingMessage = message.substring((prefix + " ").length());
                    pendingMessageAt = System.currentTimeMillis();
                }

                return true;
            }

            pendingMessage = message;
            pendingMessageAt = System.currentTimeMillis();
            return true;
        });

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!enabled || replayingBlockedMessage) {
                return;
            }

            String stripped = message.getString().replaceAll("\u00A7.", "");
            if (!isBlockedMessage(stripped) || pendingMessage.isEmpty()) {
                return;
            }

            if (System.currentTimeMillis() - pendingMessageAt > 10_000L) {
                clearPendingMessage();
                return;
            }

            String bypassedMessage = buildBypassedMessage(pendingMessage);
            clearPendingMessage();

            if (bypassedMessage.isEmpty()) {
                return;
            }

            replayingBlockedMessage = true;
            new Thread(() -> {
                try {
                    Thread.sleep(550);
                    Minecraft client = Minecraft.getInstance();
                    if (client.player != null) {
                        client.player.connection.sendChat(bypassedMessage);
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    replayingBlockedMessage = false;
                }
            }).start();
        });
    }

    private static void clearPendingMessage() {
        pendingMessage = "";
        pendingMessageAt = 0L;
    }

    private static boolean isBlockedMessage(String message) {
        String lower = message.toLowerCase();
        return lower.contains("we blocked your comment")
                || lower.contains("we blocked your message")
                || lower.contains("message was blocked")
                || lower.contains("chat message validation failure")
                || lower.contains("couldn't send chat message");
    }

    private static String buildBypassedMessage(String originalMessage) {
        StringBuilder newMessage = new StringBuilder();

        if (!prefix.isEmpty()) {
            newMessage.append(prefix).append(" ");
        }

        for (char c : originalMessage.toCharArray()) {
            if (mode == 2) {
                newMessage.append(c);
                if (c != ' ') {
                    newMessage.append("\u02CC");
                }
                continue;
            }

            int index = NORMAL.indexOf(c);
            if (index != -1) {
                newMessage.append(CUSTOM.charAt(index));
            } else {
                newMessage.append(c);
            }
        }

        return newMessage.toString();
    }
}
