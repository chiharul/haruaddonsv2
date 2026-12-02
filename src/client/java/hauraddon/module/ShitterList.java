package hauraddon.module;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import hauraddon.gui.KeybindManager;
import hauraddon.proxy.ProxyHandler;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.util.*;

/**
 * ShitterList — downloads per-floor player lists from GitHub and highlights
 * flagged players in tab, chat, nameplates, and item tooltips.
 *
 * Component file format per line:  username:floor:color:reason
 *   or legacy:               username:color:reason   (floor = ALL)
 *
 * 26.1.2 fix: HoverEvent became a sealed interface.
 *   OLD: new HoverEvent(HoverEvent.Action.SHOW_TEXT, component)
 *   NEW: new HoverEvent.ShowText(component)
 */
public class ShitterList {

    // ── State ─────────────────────────────────────────────────────────────────
    private static boolean enabled = false;
    public static int displayMode = 1;   // 1 = [SL] prefix, 2 = ☢name☢

    // Per-floor toggles
    public static boolean allEnabled = true;
    public static boolean f7Enabled  = true;
    public static boolean m4Enabled  = true;
    public static boolean m5Enabled  = true;
    public static boolean m6Enabled  = true;
    public static boolean m7Enabled  = true;

    // ── Data URLs ─────────────────────────────────────────────────────────────
    private static final Map<String, String> FLOOR_URLS = new LinkedHashMap<>();
    static {
        FLOOR_URLS.put("ALL", "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/all.txt");
        FLOOR_URLS.put("F7",  "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/f7.txt");
        FLOOR_URLS.put("M4",  "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m4.txt");
        FLOOR_URLS.put("M5",  "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m5.txt");
        FLOOR_URLS.put("M6",  "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m6.txt");
        FLOOR_URLS.put("M7",  "https://raw.githubusercontent.com/chiharul/will_not_play_with_these_people/refs/heads/main/m7.txt");
    }

    // name (lowercase) -> floor -> [color, reason]
    private static final Map<String, Map<String, String[]>> entries = new HashMap<>();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // ── Settings persistence ──────────────────────────────────────────────────
    // Stored at: config/haruaddons/config/shitterlist_settings.properties
    private static Path settingsPath() {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("haruaddons")
                .resolve("config")
                .resolve("shitterlist_settings.properties");
    }

    public static void saveSettings() {
        Path p = settingsPath();
        try {
            Files.createDirectories(p.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(p)) {
                w.write("displayMode=" + displayMode); w.newLine();
                w.write("allEnabled=" + allEnabled);   w.newLine();
                w.write("f7Enabled="  + f7Enabled);    w.newLine();
                w.write("m4Enabled="  + m4Enabled);    w.newLine();
                w.write("m5Enabled="  + m5Enabled);    w.newLine();
                w.write("m6Enabled="  + m6Enabled);    w.newLine();
                w.write("m7Enabled="  + m7Enabled);    w.newLine();
            }
        } catch (IOException e) {
            System.out.println("[ShitterList] Failed to save settings: " + e.getMessage());
        }
    }

    public static void loadSettings() {
        Path p = settingsPath();
        if (!Files.exists(p)) return;
        try (BufferedReader r = Files.newBufferedReader(p)) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("=", 2);
                if (parts.length != 2) continue;
                switch (parts[0].trim()) {
                    case "displayMode" -> { try { displayMode = Integer.parseInt(parts[1].trim()); } catch (NumberFormatException ignored) {} }
                    case "allEnabled"  -> allEnabled = Boolean.parseBoolean(parts[1].trim());
                    case "f7Enabled"   -> f7Enabled  = Boolean.parseBoolean(parts[1].trim());
                    case "m4Enabled"   -> m4Enabled  = Boolean.parseBoolean(parts[1].trim());
                    case "m5Enabled"   -> m5Enabled  = Boolean.parseBoolean(parts[1].trim());
                    case "m6Enabled"   -> m6Enabled  = Boolean.parseBoolean(parts[1].trim());
                    case "m7Enabled"   -> m7Enabled  = Boolean.parseBoolean(parts[1].trim());
                }
            }
        } catch (IOException e) {
            System.out.println("[ShitterList] Failed to load settings: " + e.getMessage());
        }
    }

    // ── Module API ────────────────────────────────────────────────────────────
    public static boolean isEnabled() { return enabled; }

    public static void toggle() {
        enabled = !enabled;
        KeybindManager.setModuleEnabled("ShitterList", enabled);
    }

    public static void enable()  { if (!enabled) toggle(); }
    public static void disable() { if  (enabled) toggle(); }

    public static void init() {
        loadSettings();
        loadFromCache();
        refreshFromGithub();
    }

    // ── Networking ────────────────────────────────────────────────────────────
    public static void refreshFromGithub() {
        Thread t = new Thread(() -> {
            for (Map.Entry<String, String> fe : FLOOR_URLS.entrySet()) {
                String floor = fe.getKey();
                String url   = fe.getValue();
                try {
                    HttpClient  client  = ProxyHandler.createHttpClient();
                    HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).build();
                    HttpResponse<String> resp = client.send(request, HttpResponse.BodyHandlers.ofString());

                    Map<String, String[]> floorMap = new LinkedHashMap<>();
                    for (String line : resp.body().split("\n")) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        String[] parts = line.split(":", 4);
                        String name, color, reason;
                        if (parts.length >= 4) {
                            name   = parts[0].trim().toLowerCase();
                            color  = parts[2].trim();
                            reason = parts[3].trim().replace(":", ";");
                        } else if (parts.length == 3) {
                            name   = parts[0].trim().toLowerCase();
                            color  = "white";
                            reason = parts[2].trim().replace(":", ";");
                        } else continue;
                        floorMap.put(name, new String[]{color, reason});
                    }

                    // Cache to disk
                    Path p = getCachePath(floor);
                    Files.createDirectories(p.getParent());
                    try (Writer w = new FileWriter(p.toFile())) { GSON.toJson(floorMap, w); }

                    // Merge into live map
                    synchronized (entries) {
                        for (Map.Entry<String, String[]> e : floorMap.entrySet()) {
                            entries.computeIfAbsent(e.getKey(), k -> new LinkedHashMap<>())
                                    .put(floor, e.getValue());
                        }
                    }
                    System.out.println("[ShitterList] Loaded " + floor + " (" + floorMap.size() + " entries)");
                } catch (Exception e) {
                    System.out.println("[ShitterList] Error loading " + floor + ": " + e.getMessage());
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @SuppressWarnings("unchecked")
    private static void loadFromCache() {
        synchronized (entries) { entries.clear(); }
        for (String floor : FLOOR_URLS.keySet()) {
            Path p = getCachePath(floor);
            try { Files.createDirectories(p.getParent()); } catch (IOException ignored) {}
            if (!p.toFile().exists()) continue;
            try (Reader r = new FileReader(p.toFile())) {
                Map<String, ?> loaded = GSON.fromJson(r, Map.class);
                if (loaded == null) continue;
                synchronized (entries) {
                    for (Map.Entry<String, ?> e : loaded.entrySet()) {
                        if (e.getValue() instanceof List<?> list && list.size() >= 2) {
                            entries.computeIfAbsent(e.getKey(), k -> new LinkedHashMap<>())
                                    .put(floor, new String[]{list.get(0).toString(), list.get(1).toString()});
                        }
                    }
                }
                System.out.println("[ShitterList] Loaded cache: " + floor);
            } catch (IOException e) { e.printStackTrace(); }
        }
    }

    private static Path getCachePath(String floor) {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("haruaddons")
                .resolve("shitterlist_" + floor.toLowerCase() + ".json");
    }

    // ── Helpers ───────────────────────────────────────────────────────────────
    private static boolean isFloorEnabled(String floor) {
        return switch (floor) {
            case "ALL" -> allEnabled;
            case "F7"  -> f7Enabled;
            case "M4"  -> m4Enabled;
            case "M5"  -> m5Enabled;
            case "M6"  -> m6Enabled;
            case "M7"  -> m7Enabled;
            default    -> false;
        };
    }

    private static int getColor(String color) {
        return switch (color.toLowerCase()) {
            case "gold"                -> 0xFFAA00;
            case "light_blue", "aqua" -> 0x55FFFF;
            case "light_green","green" -> 0x55FF55;
            case "grey", "gray"       -> 0xAAAAAA;
            case "yellow"             -> 0xFFFF55;
            case "red"                -> 0xFF5555;
            case "dark_green"         -> 0x00AA00;
            case "blue"               -> 0x5555FF;
            case "purple"             -> 0xAA00AA;
            default                   -> 0xFFFFFF;
        };
    }

    public static List<String> getReasons(String playerName) {
        Map<String, String[]> fd = entries.get(playerName.toLowerCase());
        if (fd == null) return null;
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String[]> e : fd.entrySet()) {
            if (isFloorEnabled(e.getKey()))
                out.add("[" + e.getKey() + "] " + e.getValue()[1]);
        }
        return out.isEmpty() ? null : out;
    }

    // ── Component builders ─────────────────────────────────────────────────────────

    public static Component applyToPlayerName(String playerName) {
        if (!enabled) return null;

        Map<String, String[]> fd = entries.get(playerName.toLowerCase());
        if (fd == null) return null;

        List<String> hoverLines = new ArrayList<>();
        String color = "white";
        for (Map.Entry<String, String[]> e : fd.entrySet()) {
            if (isFloorEnabled(e.getKey())) {
                color = e.getValue()[0];
                hoverLines.add("§7[" + e.getKey() + "] " + e.getValue()[1]);
            }
        }
        if (hoverLines.isEmpty()) return null;

        int rgb  = getColor(color);
        String hover = String.join("\n", hoverLines);

        MutableComponent result = Component.empty();
        if (displayMode == 1) {
            result.append(Component.literal("[SL] ")
                    .withStyle(s -> s
                            .withColor(0xAA0000)
                            .withBold(true)
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))));
            result.append(Component.literal(playerName)
                    .withStyle(s -> s.withColor(rgb).withBold(false)));
        } else {
            result.append(Component.literal("☢" + playerName + "☢")
                    .withStyle(s -> s
                            .withColor(0xAA0000)
                            .withBold(true)
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))));
        }
        return result;
    }

    public static Component processMessage(Component message) {
        if (!enabled) return message;

        String raw      = message.getString();
        String rawLower = raw.toLowerCase();

        List<int[]>    spans = new ArrayList<>();
        List<Object[]> meta  = new ArrayList<>();

        synchronized (entries) {
            for (Map.Entry<String, Map<String, String[]>> entry : entries.entrySet()) {
                String name = entry.getKey();
                Map<String, String[]> fd = entry.getValue();

                List<String> hoverLines = new ArrayList<>();
                String color = "white";
                for (Map.Entry<String, String[]> fe : fd.entrySet()) {
                    if (isFloorEnabled(fe.getKey())) {
                        color = fe.getValue()[0];
                        hoverLines.add("§7[" + fe.getKey() + "] " + fe.getValue()[1]);
                    }
                }
                if (hoverLines.isEmpty()) continue;

                final int rgb = getColor(color);
                final String hover = String.join("\n", hoverLines);

                int from = 0;
                while (true) {
                    int idx = rawLower.indexOf(name, from);
                    if (idx == -1) break;
                    spans.add(new int[]{idx, idx + name.length()});
                    meta.add(new Object[]{rgb, hover});
                    from = idx + 1;
                }
            }
        }

        if (spans.isEmpty()) return message;

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < spans.size(); i++) order.add(i);
        order.sort((a, b) -> Integer.compare(spans.get(a)[0], spans.get(b)[0]));

        MutableComponent result = Component.empty();
        int lastEnd = 0;

        for (int i : order) {
            int    start = spans.get(i)[0];
            int    end   = spans.get(i)[1];
            int    rgb   = (int)  meta.get(i)[0];
            String hover = (String) meta.get(i)[1];

            if (start > lastEnd) result.append(copySubText(message, lastEnd, start));

            if (displayMode == 1) {
                result.append(Component.literal("[SL] ")
                        .withStyle(s -> s
                                .withColor(0xAA0000).withBold(true)
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))));
                result.append(Component.literal(raw.substring(start, end))
                        .withStyle(s -> s.withColor(rgb).withBold(false)));
            } else {
                result.append(Component.literal("☢" + raw.substring(start, end) + "☢")
                        .withStyle(s -> s
                                .withColor(0xAA0000).withBold(true)
                                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover)))));
            }
            lastEnd = end;
        }

        if (lastEnd < raw.length()) result.append(copySubText(message, lastEnd, raw.length()));
        return result;
    }

    // ── Style-preserving text splice ──────────────────────────────────────────
    private static MutableComponent copySubText(Component src, int from, int to) {
        MutableComponent out = Component.empty();
        int[] pos = {0};
        src.visit((style, text) -> {
            int sS = pos[0], sE = pos[0] + text.length();
            pos[0] = sE;
            int cS = Math.max(sS, from), cE = Math.min(sE, to);
            if (cS < cE) out.append(Component.literal(text.substring(cS - sS, cE - sS)).withStyle(style));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }
}