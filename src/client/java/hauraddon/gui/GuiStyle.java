package hauraddon.gui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * ClickGUI style options (the OpenSunstead ClickGUI module settings), persisted
 * to config/haruaddon-clickgui.json. Edited from the "Settings" tab of the GUI.
 */
public final class GuiStyle {

    public static final String[] THEMES = {
            "Aurora", "Ember", "Frost", "Neon", "Mint", "Void", "Sakura", "Spectrum",
            "Fire", "Water", "Smoke", "Sunset", "Cotton Candy", "Forest", "Ocean",
            "Purple Haze", "Lemonade", "Copper", "Abyss"
    };
    /** Four-stop palettes, same order as THEMES (Spectrum = hue cycle, palette unused). */
    public static final int[][] PALETTES = {
            { 0x3AE2C7, 0x4895EF, 0x8160F0, 0x4895EF },   // Aurora
            { 0xFFC454, 0xFF7A30, 0xE83A4E, 0xFF7A30 },   // Ember
            { 0x8CD6FF, 0xE2F4FF, 0x7EA2D0, 0xB4E2FF },   // Frost
            { 0xFF2EA6, 0xA83EFF, 0x2EE2FF, 0xA83EFF },   // Neon
            { 0x78F5A8, 0x40E0D0, 0x96FADC, 0x40E0D0 },   // Mint
            { 0x5E54D6, 0x9E58D6, 0xC46CC4, 0x704CC4 },   // Void
            { 0xFFA8C8, 0xFFD6E2, 0xFAE2AA, 0xFFBED2 },   // Sakura
            { 0xFF0000, 0x00FF00, 0x0000FF, 0xFF0000 },   // Spectrum
            { 0xFF6600, 0xFFC400, 0xE83A2C, 0xFF6600 },   // Fire
            { 0x3C96FF, 0x50DCFF, 0x345AC8, 0x3C96FF },   // Water
            { 0x787C8C, 0xAAAEBE, 0x5A5C69, 0x787C8C },   // Smoke
            { 0xFF7850, 0xFF50A0, 0x7850FF, 0xFF7850 },   // Sunset
            { 0xFF96DC, 0x96C8FF, 0xC878FF, 0xFF96DC },   // Cotton Candy
            { 0x3CB45A, 0x78C850, 0x287846, 0x3CB45A },   // Forest
            { 0x00B4DC, 0x0078C8, 0x3CDCF0, 0x00B4DC },   // Ocean
            { 0x9650FF, 0x643CC8, 0xC88CFF, 0x9650FF },   // Purple Haze
            { 0xFFEC80, 0xC6E95C, 0x7CC778, 0xFFEC80 },   // Lemonade
            { 0xD98C4F, 0xF1C17C, 0xAC563E, 0xD98C4F },   // Copper
            { 0x26407C, 0x1A6585, 0x132A5C, 0x26407C },   // Abyss
    };
    public static final int SPECTRUM = 7;

    public static final String[] LAYOUTS = { "Panel", "Columns" };
    public static final String[] COLUMN_STYLES = { "Machined", "Clean" };
    public static final String[] ANIMATIONS = { "Cascade", "Bloom", "None" };
    public static final String[] FONTS = { "Minecraft", "Uniform", "Manrope", "Geist", "Open Sans", "Comfortaa" };
    /** Font resource ids (null = vanilla default); bold variants add "_bold" for TTF fonts. */
    public static final String[] FONT_IDS = { null, "minecraft:uniform", "haruaddon:manrope", "haruaddon:geist",
            "haruaddon:opensans", "haruaddon:comfortaa" };

    // ---- values (defaults = OpenSunstead's) --------------------------------
    public int     layout         = 0;      // Panel
    public int     columnsStyle   = 0;      // Machined
    public int     theme          = 0;
    public int     animation      = 1;      // Bloom
    public int     font           = 0;
    public boolean boldTitles     = true;
    public int     easeSpeed      = 12;     // 3..30
    public boolean blur           = true;
    public int     dim            = 18;     // % 0..100
    public int     opacity        = 100;    // % 35..100
    public int     rounding       = 10;     // 0..26
    public int     rowHeight      = 32;     // 26..44
    public int     uiScale        = 100;    // % 60..160
    public int     glow           = 85;     // % 0..150
    public boolean shadow         = true;
    public int     shadowStrength = 70;     // % 0..200
    public int     colorSpeed     = 20;     // tenths, 1..100 (2.0)
    public boolean textShadow     = true;

    public static GuiStyle INSTANCE = new GuiStyle();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("haruaddon-clickgui.json");

    public static void load() {
        try {
            if (Files.exists(PATH)) {
                try (Reader r = Files.newBufferedReader(PATH)) {
                    GuiStyle s = GSON.fromJson(r, GuiStyle.class);
                    if (s != null) INSTANCE = s;
                }
            }
        } catch (Exception ignored) {
            INSTANCE = new GuiStyle();
        }
        INSTANCE.clampAll();
    }

    public static void save() {
        try (Writer w = Files.newBufferedWriter(PATH)) {
            GSON.toJson(INSTANCE, w);
        } catch (Exception ignored) {
        }
    }

    public static void reset() {
        INSTANCE = new GuiStyle();
        save();
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private void clampAll() {
        layout = clamp(layout, 0, LAYOUTS.length - 1);
        columnsStyle = clamp(columnsStyle, 0, COLUMN_STYLES.length - 1);
        theme = clamp(theme, 0, THEMES.length - 1);
        animation = clamp(animation, 0, ANIMATIONS.length - 1);
        font = clamp(font, 0, FONTS.length - 1);
        easeSpeed = clamp(easeSpeed, 3, 30);
        dim = clamp(dim, 0, 100);
        opacity = clamp(opacity, 35, 100);
        rounding = clamp(rounding, 0, 26);
        rowHeight = clamp(rowHeight, 26, 44);
        uiScale = clamp(uiScale, 60, 160);
        glow = clamp(glow, 0, 150);
        shadowStrength = clamp(shadowStrength, 0, 200);
        colorSpeed = clamp(colorSpeed, 1, 100);
    }
}
