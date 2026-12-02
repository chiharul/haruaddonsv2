package hauraddon.module;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

public class LmChatModule {

    private static boolean enabled = false;
    public static boolean isEnabled() { return enabled; }
    public static void toggle() { enabled = !enabled; }
    public static void setEnabled(boolean v) { enabled = v; }

    private static final String API_URL   = "http://127.0.0.1:1234/v1/chat/completions";
    private static final String MODEL     = "local-model";
    private static final int    CHAT_LIMIT = 256;
    private static final long   SEND_DELAY = 1000L;

    // "Party > [MVP+] Steve: heychat ..."
    private static final Pattern PARTY_PATTERN =
            Pattern.compile("^Party > (?:\\[.+?\\] )?([A-Za-z0-9_]+): (.+)$");

    // "From [VIP] oops476: heychat ..."  (current Hypixel PM format)
    private static final Pattern PM_PATTERN =
            Pattern.compile("^From (?:\\[.+?\\] )?([A-Za-z0-9_]+): (.+)$");

    private static final String TRIGGER = "heychat ";
    private static final Gson   GSON    = new Gson();

    public static boolean handleIncomingMessage(String rawText) {
        System.out.println("[LmChat] handleIncomingMessage called. enabled=" + enabled + " text=" + rawText);

        if (!enabled) {
            System.out.println("[LmChat] Module is disabled, skipping.");
            return false;
        }

        // --- party chat ---
        Matcher party = PARTY_PATTERN.matcher(rawText);
        if (party.matches()) {
            System.out.println("[LmChat] Matched PARTY pattern.");
            String body = party.group(2);
            if (body.startsWith(TRIGGER)) {
                String prompt = body.substring(TRIGGER.length()).trim();
                System.out.println("[LmChat] Party prompt: " + prompt);
                if (!prompt.isEmpty()) {
                    asyncReply(prompt, ReplyMode.PARTY, null);
                    return true;
                }
            }
            return false;
        }

        // --- private message ---
        Matcher dm = PM_PATTERN.matcher(rawText);
        if (dm.matches()) {
            System.out.println("[LmChat] Matched PM pattern.");
            String sender = dm.group(1);
            String body   = dm.group(2);
            if (body.startsWith(TRIGGER)) {
                String prompt = body.substring(TRIGGER.length()).trim();
                System.out.println("[LmChat] PM prompt from " + sender + ": " + prompt);
                if (!prompt.isEmpty()) {
                    asyncReply(prompt, ReplyMode.PM, sender);
                    return true;
                }
            }
            return false;
        }

        System.out.println("[LmChat] No pattern matched.");
        return false;
    }

    private enum ReplyMode { PARTY, PM }

    private static void asyncReply(String prompt, ReplyMode mode, String sender) {
        Thread t = new Thread(() -> {
            try {
                System.out.println("[LmChat] Calling LM Studio...");
                String fullReply = callLmStudio(prompt);
                System.out.println("[LmChat] Got reply: " + fullReply);

                if (fullReply == null || fullReply.isBlank()) {
                    System.out.println("[LmChat] Reply was null or blank, aborting.");
                    return;
                }

                List<String> chunks = chunkReply(fullReply, mode, sender);
                System.out.println("[LmChat] Sending " + chunks.size() + " chunk(s).");
                for (String chunk : chunks) {
                    System.out.println("[LmChat] Sending: " + chunk);
                    sendChat(chunk);
                    Thread.sleep(SEND_DELAY);
                }
            } catch (InterruptedException ignored) {
            } catch (Exception e) {
                System.out.println("[LmChat] Exception in asyncReply: " + e.getMessage());
                e.printStackTrace();
            }
        }, "haruaddon-lmchat");
        t.setDaemon(true);
        t.start();
    }

    private static String callLmStudio(String userPrompt) throws IOException {
        URL url = new URL(API_URL);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);

        JsonObject message = new JsonObject();
        message.addProperty("role", "user");
        message.addProperty("content", userPrompt);

        JsonArray messages = new JsonArray();
        messages.add(message);

        JsonObject body = new JsonObject();
        body.addProperty("model", MODEL);
        body.add("messages", messages);
        body.addProperty("max_tokens", 300);
        body.addProperty("temperature", 0.7);
        body.addProperty("stream", false);

        String requestJson = GSON.toJson(body);
        System.out.println("[LmChat] Request JSON: " + requestJson);

        byte[] requestBytes = requestJson.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(requestBytes);
        }

        int status = conn.getResponseCode();
        System.out.println("[LmChat] HTTP status: " + status);

        InputStream is = (status >= 200 && status < 300)
                ? conn.getInputStream()
                : conn.getErrorStream();

        if (is == null) {
            System.out.println("[LmChat] InputStream is null!");
            return null;
        }

        String responseText = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        System.out.println("[LmChat] Raw response: " + responseText);
        conn.disconnect();

        JsonObject response = GSON.fromJson(responseText, JsonObject.class);
        return response
                .getAsJsonArray("choices")
                .get(0).getAsJsonObject()
                .getAsJsonObject("message")
                .get("content").getAsString()
                .trim();
    }

    private static List<String> chunkReply(String text, ReplyMode mode, String sender) {
        String prefix = (mode == ReplyMode.PARTY) ? "/pc " : "/r ";
        int maxPayload = CHAT_LIMIT - prefix.length();
        List<String> chunks = new ArrayList<>();

        String[] words = text.split(" ");
        StringBuilder current = new StringBuilder();

        for (String word : words) {
            if (current.length() == 0) {
                if (word.length() > maxPayload) {
                    chunks.add(prefix + word.substring(0, maxPayload));
                } else {
                    current.append(word);
                }
            } else {
                if (current.length() + 1 + word.length() <= maxPayload) {
                    current.append(' ').append(word);
                } else {
                    chunks.add(prefix + current);
                    current = new StringBuilder(word);
                }
            }
        }
        if (current.length() > 0) chunks.add(prefix + current);

        return chunks;
    }

    private static void sendChat(String message) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            System.out.println("[LmChat] client.player is null, cannot send.");
            return;
        }
        // Strip leading slash — sendChatCommand takes the command without the /
        String cmd = message.startsWith("/") ? message.substring(1) : message;
        System.out.println("[LmChat] sendChatCommand: " + cmd);
        client.execute(() -> client.player.connection.sendCommand(cmd));
    }
}