package hauraddon.module;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import hauraddon.proxy.ProxyHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class FriendList {

    private static boolean enabled = false;
    public static int displayMode = 1;

    public static boolean f7Enabled = true;
    public static boolean m4Enabled = true;
    public static boolean m5Enabled = true;
    public static boolean m6Enabled = true;
    public static boolean m7Enabled = true;
    public static boolean allEnabled = true;

    private static final Map<String, String> FLOOR_URLS = new LinkedHashMap<>();
    static {
        FLOOR_URLS.put("ALL", "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/all.txt");
        FLOOR_URLS.put("F7", "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/f7.txt");
        FLOOR_URLS.put("M4", "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m4.txt");
        FLOOR_URLS.put("M5", "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m5.txt");
        FLOOR_URLS.put("M6", "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m6.txt");
        FLOOR_URLS.put("M7", "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m7.txt");
    }

    private static final Map<String, Map<String, String[]>> entries = new HashMap<>();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path getFloorCachePath(String floor) {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("haruaddons")
                .resolve("haruaddon_friendlist_" + floor.toLowerCase() + ".json");
    }

    public static boolean isEnabled() { return enabled; }
    public static void toggle() { enabled = !enabled; }

    public static void init() {
        loadFromCache();
        refreshFromGithub();
    }

    public static void refreshFromGithub() {
        new Thread(() -> {
            for (Map.Entry<String, String> floorEntry : FLOOR_URLS.entrySet()) {
                String floor = floorEntry.getKey();
                String url = floorEntry.getValue();
                try {
                    HttpClient client = ProxyHandler.createHttpClient();
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .build();
                    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

                    Map<String, String[]> floorEntries = new LinkedHashMap<>();
                    for (String line : response.body().split("\n")) {
                        line = line.trim();
                        if (line.isEmpty()) continue;
                        String[] parts = line.split(":", 4);
                        String name, color, reason;
                        if (parts.length >= 4) {
                            name = parts[0].trim().toLowerCase();
                            color = parts[2].trim();
                            reason = parts[3].trim().replace(":", ";");
                        } else if (parts.length == 3) {
                            name = parts[0].trim().toLowerCase();
                            color = "white";
                            reason = parts[2].trim().replace(":", ";");
                        } else continue;
                        floorEntries.put(name, new String[]{color, reason});
                    }

                    Path floorPath = getFloorCachePath(floor);
                    Files.createDirectories(floorPath.getParent());
                    try (Writer writer = new FileWriter(floorPath.toFile())) {
                        GSON.toJson(floorEntries, writer);
                    }

                    for (Map.Entry<String, String[]> fe : floorEntries.entrySet()) {
                        entries.computeIfAbsent(fe.getKey(), k -> new LinkedHashMap<>())
                                .put(floor, fe.getValue());
                    }

                    System.out.println("[FriendList] Loaded " + floor + " (" + floorEntries.size() + " entries)");
                } catch (Exception e) {
                    System.out.println("[FriendList] Error loading " + floor + ": " + e.getMessage());
                }
            }
        }).start();
    }

    @SuppressWarnings("unchecked")
    private static void loadFromCache() {
        entries.clear();

        for (String floor : FLOOR_URLS.keySet()) {
            Path floorPath = getFloorCachePath(floor);
            try {
                Files.createDirectories(floorPath.getParent());
            } catch (IOException e) {
                e.printStackTrace();
            }
            if (!floorPath.toFile().exists()) continue;
            try (Reader reader = new FileReader(floorPath.toFile())) {
                Map<String, ?> loaded = GSON.fromJson(reader, Map.class);
                if (loaded != null) {
                    for (Map.Entry<String, ?> e : loaded.entrySet()) {
                        if (e.getValue() instanceof List) {
                            List<String> list = (List<String>) e.getValue();
                            if (list.size() >= 2) {
                                entries.computeIfAbsent(e.getKey(), k -> new LinkedHashMap<>())
                                        .put(floor, new String[]{list.get(0), list.get(1)});
                            }
                        }
                    }
                }
                System.out.println("[FriendList] Loaded cached " + floor);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private static boolean isFloorEnabled(String floor) {
        return switch (floor) {
            case "ALL" -> allEnabled;
            case "F7" -> f7Enabled;
            case "M4" -> m4Enabled;
            case "M5" -> m5Enabled;
            case "M6" -> m6Enabled;
            case "M7" -> m7Enabled;
            default -> false;
        };
    }

    private static ChatFormatting getColorFromString(String color) {
        return switch (color.toLowerCase()) {
            case "gold" -> ChatFormatting.GOLD;
            case "light_blue" -> ChatFormatting.AQUA;
            case "light_green" -> ChatFormatting.GREEN;
            case "grey", "gray" -> ChatFormatting.GRAY;
            case "yellow" -> ChatFormatting.YELLOW;
            case "red" -> ChatFormatting.RED;
            case "dark_green" -> ChatFormatting.DARK_GREEN;
            case "blue" -> ChatFormatting.BLUE;
            case "purple" -> ChatFormatting.DARK_PURPLE;
            default -> ChatFormatting.WHITE;
        };
    }

    // -------------------------------------------------------------------------
    // applyToPlayerName — used by mixins for tab list & entity name tooltips.
    // Pass the plain player name (e.g. "Steve"); returns a tagged Component if the
    // player is on the list, or null if they are not.
    // -------------------------------------------------------------------------
    public static Component applyToPlayerName(String playerName) {
        if (!enabled) return null;

        String nameLower = playerName.toLowerCase();
        Map<String, String[]> floorData = entries.get(nameLower);
        if (floorData == null) return null;

        List<String> hoverLines = new ArrayList<>();
        String color = "white";
        for (Map.Entry<String, String[]> fe : floorData.entrySet()) {
            if (isFloorEnabled(fe.getKey())) {
                color = fe.getValue()[0];
                hoverLines.add("§7[" + fe.getKey() + "] " + fe.getValue()[1]);
            }
        }
        if (hoverLines.isEmpty()) return null;

        final ChatFormatting nameColor = getColorFromString(color);
        final String hover = String.join("\n", hoverLines);

        MutableComponent result = Component.empty();

        if (displayMode == 1) {
            result.append(Component.literal("[SL] ")
                    .withStyle(s -> s
                            .withColor(ChatFormatting.DARK_RED)
                            .withBold(true)
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))
                    ));
            result.append(Component.literal(playerName)
                    .withStyle(s -> s.withColor(nameColor).withBold(false)));
        } else {
            result.append(Component.literal("☢" + playerName + "☢")
                    .withStyle(s -> s
                            .withColor(ChatFormatting.DARK_RED)
                            .withBold(true)
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))
                    ));
        }

        return result;
    }

    // -------------------------------------------------------------------------
    // processMessage — unchanged, used for chat message highlighting
    // -------------------------------------------------------------------------
    public static Component processMessage(Component message) {
        if (!enabled) return message;

        String raw = message.getString();
        String rawLower = raw.toLowerCase();

        List<int[]> matches = new ArrayList<>();
        List<Object[]> matchData = new ArrayList<>();

        for (Map.Entry<String, Map<String, String[]>> entry : entries.entrySet()) {
            String name = entry.getKey();
            Map<String, String[]> floorData = entry.getValue();

            List<String> hoverLines = new ArrayList<>();
            String color = "white";
            for (Map.Entry<String, String[]> fe : floorData.entrySet()) {
                if (isFloorEnabled(fe.getKey())) {
                    color = fe.getValue()[0];
                    hoverLines.add("§7[" + fe.getKey() + "] " + fe.getValue()[1]);
                }
            }
            if (hoverLines.isEmpty()) continue;

            final String finalColor = color;
            final String finalHover = String.join("\n", hoverLines);

            int searchFrom = 0;
            while (true) {
                int idx = rawLower.indexOf(name, searchFrom);
                if (idx == -1) break;
                matches.add(new int[]{idx, idx + name.length()});
                matchData.add(new Object[]{finalColor, finalHover});
                searchFrom = idx + 1;
            }
        }

        if (matches.isEmpty()) return message;

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < matches.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(matches.get(a)[0], matches.get(b)[0]));

        MutableComponent result = Component.empty();
        int lastEnd = 0;

        for (int i : order) {
            int start = matches.get(i)[0];
            int end = matches.get(i)[1];
            String color = (String) matchData.get(i)[0];
            final String hover = (String) matchData.get(i)[1];
            ChatFormatting nameColor = getColorFromString(color);

            if (start > lastEnd) {
                result.append(copySubText(message, lastEnd, start));
            }

            if (displayMode == 1) {
                result.append(Component.literal("[SL] ")
                        .withStyle(s -> s
                                .withColor(ChatFormatting.DARK_RED)
                                .withBold(true)
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))
                        ));
                result.append(Component.literal(raw.substring(start, end))
                        .withStyle(s -> s.withColor(nameColor).withBold(false)));
            } else {
                String matchedName = raw.substring(start, end);
                result.append(Component.literal("☢" + matchedName + "☢")
                        .withStyle(s -> s
                                .withColor(ChatFormatting.DARK_RED)
                                .withBold(true)
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))
                        ));
            }

            lastEnd = end;
        }

        if (lastEnd < raw.length()) {
            result.append(copySubText(message, lastEnd, raw.length()));
        }

        return result;
    }

    private static MutableComponent copySubText(Component source, int start, int end) {
        MutableComponent out = Component.empty();
        int[] pos = {0};

        source.visit((style, str) -> {
            int sStart = pos[0];
            int sEnd = sStart + str.length();
            pos[0] = sEnd;

            int overlapStart = Math.max(sStart, start);
            int overlapEnd = Math.min(sEnd, end);

            if (overlapStart < overlapEnd) {
                String slice = str.substring(overlapStart - sStart, overlapEnd - sStart);
                out.append(Component.literal(slice).setStyle(style));
            }
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);

        return out;
    }
    public static List<String> getReasons(String playerName) {
        String nameLower = playerName.toLowerCase();
        Map<String, String[]> floorData = entries.get(nameLower);

        if (floorData == null) return null;

        List<String> reasons = new ArrayList<>();

        for (Map.Entry<String, String[]> entry : floorData.entrySet()) {
            String floor = entry.getKey();

            if (!isFloorEnabled(floor)) continue;

            String reason = entry.getValue()[1];
            reasons.add("[" + floor + "] " + reason);
        }

        return reasons.isEmpty() ? null : reasons;
    }
}
