package hauraddon.gui;

import hauraddon.config.ModConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class KeybindManager {

    // Module name -> SDL scancode (-1 = unbound)
    private static final Map<String, Integer> keybinds = new LinkedHashMap<>();

    // Module name -> enabled state (persisted alongside keybinds)
    private static final Map<String, Boolean> enabledStates = new LinkedHashMap<>();

    // Callbacks to apply saved enabled states back to module classes on load
    // Register these before calling init(), or call applyEnabledStates() after registering.
    private static final Map<String, Runnable> enableCallbacks  = new LinkedHashMap<>();
    private static final Map<String, Runnable> disableCallbacks = new LinkedHashMap<>();

    // Module name -> toggle action fired when its bound key is pressed (from the 1.21.10 build)
    private static final Map<String, Runnable> toggleActions = new LinkedHashMap<>();
    private static final Map<String, Boolean>  prevKeyState  = new HashMap<>();

    /** AutoFish mode: 1 = HaruMode, 2 = ZenMode. */
    public static int selectedFishMode = 1;

    private static Path configPath;
    private static boolean tickRegistered = false;

    public static void init() {
        configPath = FabricLoader.getInstance().getConfigDir()
                .resolve("haruaddons").resolve("config").resolve("keybinds.txt");
        try {
            Files.createDirectories(configPath.getParent());
        } catch (IOException e) {
            e.printStackTrace();
        }

        // Register default modules
        keybinds.putIfAbsent("PickaxeSwap", -1);
        enabledStates.putIfAbsent("PickaxeSwap", false);

        keybinds.putIfAbsent("TooltipCleaner", -1);
        enabledStates.putIfAbsent("TooltipCleaner", false);

        keybinds.putIfAbsent("ShitterList", -1);
        enabledStates.putIfAbsent("ShitterList", false);
        load();

        if (!tickRegistered) {
            tickRegistered = true;
            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                if (client.player == null) return;
                if (client.gui.screen() != null) return;
                long handle = client.getWindow().handle();
                for (Map.Entry<String, Runnable> e : toggleActions.entrySet()) {
                    checkKey(handle, e.getKey(), e.getValue());
                }
            });
        }
    }

    /** Register the action that runs when the module's bound key is pressed. */
    public static void registerToggle(String name, Runnable toggle) {
        keybinds.putIfAbsent(name, -1);
        toggleActions.put(name, toggle);
    }

    private static void checkKey(long handle, String module, Runnable action) {
        int key = keybinds.getOrDefault(module, -1);
        if (key == -1) { prevKeyState.put(module, false); return; }

        boolean pressed    = hauraddon.util.Keys.isDown(key);
        boolean wasPressed = prevKeyState.getOrDefault(module, false);

        if (pressed && !wasPressed) {
            action.run();
            ModConfig.save();
        }
        prevKeyState.put(module, pressed);
    }

    // ── Module registration ───────────────────────────────────────────────────

    public static void registerModule(String name) {
        keybinds.putIfAbsent(name, -1);
        enabledStates.putIfAbsent(name, false);
    }

    /**
     * Register a module with callbacks that will be invoked on load
     * to restore its enabled/disabled state.
     *
     * Example:
     *   KeybindManager.registerModule("PickaxeSwap",
     *       PickaxeSwap::enable,   // called when saved state is ON
     *       PickaxeSwap::disable); // called when saved state is OFF
     *
     * Or if your module only has a toggle() + isEnabled():
     *   KeybindManager.registerModule("PickaxeSwap",
     *       () -> { if (!PickaxeSwap.isEnabled()) PickaxeSwap.toggle(); },
     *       () -> { if  (PickaxeSwap.isEnabled()) PickaxeSwap.toggle(); });
     */
    public static void registerModule(String name, Runnable onEnable, Runnable onDisable) {
        keybinds.putIfAbsent(name, -1);
        enabledStates.putIfAbsent(name, false);
        enableCallbacks.put(name, onEnable);
        disableCallbacks.put(name, onDisable);
    }

    /**
     * Apply all saved enabled states to the actual module classes.
     * Call this once after all modules have been registered and init() has run.
     */
    public static void applyEnabledStates() {
        for (Map.Entry<String, Boolean> e : enabledStates.entrySet()) {
            String  name    = e.getKey();
            boolean enabled = e.getValue();
            Runnable cb = enabled ? enableCallbacks.get(name) : disableCallbacks.get(name);
            if (cb != null) cb.run();
        }
    }

    // ── Keybind API ───────────────────────────────────────────────────────────

    public static int getKey(String module) {
        return keybinds.getOrDefault(module, -1);
    }

    public static void setKey(String module, int key) {
        keybinds.put(module, key);
        save();
    }

    /** Only applies a key if it is bound — used to migrate keys from the old haruaddon.json. */
    public static void setKeyIfBound(String module, int key) {
        if (key != -1) setKey(module, key);
    }

    public static Map<String, Integer> getAll() {
        return Collections.unmodifiableMap(keybinds);
    }

    // ── Enabled state API ─────────────────────────────────────────────────────

    /**
     * Call this from each module's toggle() method so the new state is persisted.
     *
     * Example in PickaxeSwap:
     *   public static void toggle() {
     *       enabled = !enabled;
     *       KeybindManager.setModuleEnabled("PickaxeSwap", enabled);
     *   }
     */
    public static void setModuleEnabled(String module, boolean enabled) {
        enabledStates.put(module, enabled);
        save();
    }

    public static boolean getModuleEnabled(String module) {
        return enabledStates.getOrDefault(module, false);
    }

    // ── Key name helper ───────────────────────────────────────────────────────

    public static String getKeyName(int key) {
        return hauraddon.util.Keys.name(key);
    }

    // ── File I/O ──────────────────────────────────────────────────────────────
    // Format:
    //   format=sdl                 (absent = GLFW codes from 26.2 and older; migrated on load)
    //   bind.PickaxeSwap=7         (SDL scancode, -1 = unbound)
    //   enabled.PickaxeSwap=true

    private static void save() {
        if (configPath == null) return;
        try (BufferedWriter w = Files.newBufferedWriter(configPath)) {
            w.write("format=sdl");
            w.newLine();
            for (Map.Entry<String, Integer> e : keybinds.entrySet()) {
                w.write("bind." + e.getKey() + "=" + e.getValue());
                w.newLine();
            }
            for (Map.Entry<String, Boolean> e : enabledStates.entrySet()) {
                w.write("enabled." + e.getKey() + "=" + e.getValue());
                w.newLine();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void load() {
        if (!Files.exists(configPath)) return;
        boolean sdl = false;
        Map<String, Integer> read = new HashMap<>();
        try (BufferedReader r = Files.newBufferedReader(configPath)) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("=", 2);
                if (parts.length != 2) continue;
                String key = parts[0].trim();
                String val = parts[1].trim();

                if (key.equals("format")) {
                    sdl = val.equalsIgnoreCase("sdl");

                } else if (key.startsWith("bind.")) {
                    String module = key.substring(5);
                    try { read.put(module, Integer.parseInt(val)); }
                    catch (NumberFormatException ignored) {}

                } else if (key.startsWith("enabled.")) {
                    String module = key.substring(8);
                    enabledStates.put(module, Boolean.parseBoolean(val));

                } else {
                    // Legacy format: bare "PickaxeSwap=65" — treat as keybind
                    try { read.put(key, Integer.parseInt(val)); }
                    catch (NumberFormatException ignored) {}
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        for (Map.Entry<String, Integer> e : read.entrySet())
            keybinds.put(e.getKey(), sdl ? e.getValue() : hauraddon.util.Keys.fromGlfw(e.getValue()));
        if (!sdl && !read.isEmpty()) save();   // rewrite once in the new format
    }
}