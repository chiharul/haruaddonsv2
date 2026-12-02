package hauraddon.overlay;

import com.google.gson.*;
import hauraddon.config.ModConfig;
import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.Path;

/**
 * Extends HaruAddons' existing {@link ModConfig} JSON file with an
 * {@code "overlay"} block so all settings persist in the same file.
 *
 * Call {@link #load()} right after {@code ModConfig.load()} and
 * {@link #save()} wherever ModConfig.save() is called (the ClickGui
 * already calls ModConfig.save() on every toggle — we piggyback).
 *
 * The JSON layout added:
 * <pre>
 * {
 *   ... existing haruaddon fields ...
 *   "overlay": {
 *     "starMobEspEnabled": false,
 *     "espBats": true,
 *     ...
 *     "mapEnabled": true,
 *     "mapX": 0.01,
 *     ...
 *   }
 * }
 * </pre>
 */
public class OverlayModuleConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("haruaddon.json");

    // ── Flat data bag ─────────────────────────────────────────────────────────
    public static class OverlayBlock {
        // StarMob ESP
        public boolean starMobEspEnabled     = false;
        public boolean espBats               = true;
        public boolean espFels               = false;
        public int     starMobColor          = 0xFFFFFF00;
        public int     batColor              = 0xFF00FF00;
        public int     felColor              = 0xFFFFAACC;

        // Dungeon Map
        public boolean mapEnabled            = true;
        public boolean mapHideInBoss         = false;
        public boolean mapExtraInfo          = false;
        public int     checkmarkStyle        = 0;
        public float   textScale             = 1.0f;
        public float   checkmarkScale        = 1.0f;
        public float   playerHeadScale       = 1.0f;
        public float   nameTagScale          = 0.6f;
        public boolean centerCheckmark       = true;
        public boolean hideUnknownCheckmark  = false;
        public boolean limitRoomName         = true;
        public boolean showCheaterMap        = false;
        public boolean highlightMimic        = true;
        public int     mapBackground         = 0x32FFFFFF;
        public int     mapBorderColor        = 0xFFFFFFFF;
        public int     mapBorderWidth        = 1;
        public float   mapX                  = 0.01f;
        public float   mapY                  = 0.01f;
        public float   mapScale              = 1.0f;

        public boolean vanillaMarker        = false;
        public boolean headBorderClassBased = false;
        public boolean playerNameClassBased = false;
        public int     playerNames          = 0;
        public int     mapPlayerHeadColor   = 0xFF000000;


    }

    // ── Public API ────────────────────────────────────────────────────────────

    public static void load() {
        File file = CONFIG_PATH.toFile();
        if (!file.exists()) return;

        try (Reader reader = new FileReader(file)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            JsonObject ov   = root.has("overlay") ? root.getAsJsonObject("overlay") : null;
            if (ov == null) return;

            OverlayBlock block = GSON.fromJson(ov, OverlayBlock.class);
            if (block == null) return;
            applyToStatics(block);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void save() {
        File file = CONFIG_PATH.toFile();

        // Read the existing JSON so we don't wipe other fields
        JsonObject root = new JsonObject();
        if (file.exists()) {
            try (Reader reader = new FileReader(file)) {
                JsonElement el = JsonParser.parseReader(reader);
                if (el.isJsonObject()) root = el.getAsJsonObject();
            } catch (Exception ignored) {}
        }

        root.add("overlay", GSON.toJsonTree(staticsToBlock()));

        try (Writer writer = new FileWriter(file)) {
            GSON.toJson(root, writer);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static void applyToStatics(OverlayBlock b) {
        OverlayConfig_StarMobESP.enabled      = b.starMobEspEnabled;
        OverlayConfig_StarMobESP.espBats      = b.espBats;
        OverlayConfig_StarMobESP.espFels      = b.espFels;
        OverlayConfig_StarMobESP.starMobColor = b.starMobColor;
        OverlayConfig_StarMobESP.batColor     = b.batColor;
        OverlayConfig_StarMobESP.felColor     = b.felColor;

        OverlayConfig_DungeonMap.mapEnabled           = b.mapEnabled;
        OverlayConfig_DungeonMap.mapHideInBoss        = b.mapHideInBoss;
        OverlayConfig_DungeonMap.mapExtraInfo         = b.mapExtraInfo;
        OverlayConfig_DungeonMap.checkmarkStyle       = b.checkmarkStyle;
        OverlayConfig_DungeonMap.textScale            = b.textScale;
        OverlayConfig_DungeonMap.checkmarkScale       = b.checkmarkScale;
        OverlayConfig_DungeonMap.playerHeadScale      = b.playerHeadScale;
        OverlayConfig_DungeonMap.nameTagScale         = b.nameTagScale;
        OverlayConfig_DungeonMap.centerCheckmark      = b.centerCheckmark;
        OverlayConfig_DungeonMap.hideUnknownCheckmark = b.hideUnknownCheckmark;
        OverlayConfig_DungeonMap.limitRoomName        = b.limitRoomName;
        OverlayConfig_DungeonMap.showCheaterMap       = b.showCheaterMap;
        OverlayConfig_DungeonMap.highlightMimic       = b.highlightMimic;
        OverlayConfig_DungeonMap.mapBackground        = b.mapBackground;
        OverlayConfig_DungeonMap.mapBorderColor       = b.mapBorderColor;
        OverlayConfig_DungeonMap.mapBorderWidth       = b.mapBorderWidth;
        OverlayConfig_DungeonMap.mapX                 = b.mapX;
        OverlayConfig_DungeonMap.mapY                 = b.mapY;
        OverlayConfig_DungeonMap.mapScale             = b.mapScale;
        OverlayConfig_DungeonMap.vanillaMarker        = b.vanillaMarker;
        OverlayConfig_DungeonMap.headBorderClassBased = b.headBorderClassBased;
        OverlayConfig_DungeonMap.playerNameClassBased = b.playerNameClassBased;
        OverlayConfig_DungeonMap.playerNames          = b.playerNames;
        OverlayConfig_DungeonMap.mapPlayerHeadColor   = b.mapPlayerHeadColor;
    }

    private static OverlayBlock staticsToBlock() {
        OverlayBlock b = new OverlayBlock();
        b.starMobEspEnabled     = OverlayConfig_StarMobESP.enabled;
        b.espBats               = OverlayConfig_StarMobESP.espBats;
        b.espFels               = OverlayConfig_StarMobESP.espFels;
        b.starMobColor          = OverlayConfig_StarMobESP.starMobColor;
        b.batColor              = OverlayConfig_StarMobESP.batColor;
        b.felColor              = OverlayConfig_StarMobESP.felColor;

        b.mapEnabled            = OverlayConfig_DungeonMap.mapEnabled;
        b.mapHideInBoss         = OverlayConfig_DungeonMap.mapHideInBoss;
        b.mapExtraInfo          = OverlayConfig_DungeonMap.mapExtraInfo;
        b.checkmarkStyle        = OverlayConfig_DungeonMap.checkmarkStyle;
        b.textScale             = OverlayConfig_DungeonMap.textScale;
        b.checkmarkScale        = OverlayConfig_DungeonMap.checkmarkScale;
        b.playerHeadScale       = OverlayConfig_DungeonMap.playerHeadScale;
        b.nameTagScale          = OverlayConfig_DungeonMap.nameTagScale;
        b.centerCheckmark       = OverlayConfig_DungeonMap.centerCheckmark;
        b.hideUnknownCheckmark  = OverlayConfig_DungeonMap.hideUnknownCheckmark;
        b.limitRoomName         = OverlayConfig_DungeonMap.limitRoomName;
        b.showCheaterMap        = OverlayConfig_DungeonMap.showCheaterMap;
        b.highlightMimic        = OverlayConfig_DungeonMap.highlightMimic;
        b.mapBackground         = OverlayConfig_DungeonMap.mapBackground;
        b.mapBorderColor        = OverlayConfig_DungeonMap.mapBorderColor;
        b.mapBorderWidth        = OverlayConfig_DungeonMap.mapBorderWidth;
        b.mapX                  = OverlayConfig_DungeonMap.mapX;
        b.mapY                  = OverlayConfig_DungeonMap.mapY;
        b.mapScale              = OverlayConfig_DungeonMap.mapScale;
        b.vanillaMarker        = OverlayConfig_DungeonMap.vanillaMarker;
        b.headBorderClassBased = OverlayConfig_DungeonMap.headBorderClassBased;
        b.playerNameClassBased = OverlayConfig_DungeonMap.playerNameClassBased;
        b.playerNames          = OverlayConfig_DungeonMap.playerNames;
        b.mapPlayerHeadColor   = OverlayConfig_DungeonMap.mapPlayerHeadColor;
        return b;
    }
}
