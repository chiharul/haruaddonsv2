package hauraddon.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import hauraddon.config.ModConfig;
import hauraddon.module.*;
import hauraddon.module.routines.Routine;
import hauraddon.overlay.OverlayConfig_DungeonMap;
import hauraddon.overlay.OverlayConfig_StarMobESP;
import hauraddon.overlay.OverlayGuiPanel;
import hauraddon.overlay.OverlayModuleConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * haruaddon ClickGUI — a faithful Java port of OpenSunstead's ClickGUI "Panel"
 * layout (src/Modules/Visual/ClickGUI.cpp, MIT License, Copyright (c) 2026
 * WinterDev).
 *
 * The structure mirrors the C++ immediate-mode code function by function:
 * drawToggle / drawBoolRow / drawNumberRow / drawEnumRow / drawStringRow /
 * drawKeybindRow / drawCard / drawPanelShell / drawRailItem / drawSearchText
 * and OnRender (open/close zoom + fade through a UiTransform, Bloom
 * easeOutBack spring, backdrop blur + dim, eased hover, spring dropdowns,
 * pin glyphs, accent glow, live search with per-glyph reveal).
 *
 * Sizes are the C++ 1080p pixel values multiplied by {@code S} (GUI units per
 * C++ pixel). Module wiring in buildPanels() is haruaddon's own.
 *
 * Controls (as in OpenSunstead): left-click a card = toggle, right-click =
 * settings, click the pin to pin a module to the top, drag the header to move,
 * type anywhere to search, ESC clears the search / closes.
 */
public class ClickGui extends Screen {

    // =========================================================================
    // Entries (data model) + per-entry animation state (the C++ Setting fields)
    // =========================================================================
    private static class TextEntry {
        String name;
        java.util.function.Supplier<String> getValue;
        java.util.function.Consumer<String> setValue;
        boolean editing = false;
        String editBuffer = "";
        TextEntry(String name, java.util.function.Supplier<String> g, java.util.function.Consumer<String> s) {
            this.name = name; this.getValue = g; this.setValue = s;
        }
    }

    private static class CheckEntry {
        String name;
        java.util.function.Supplier<Boolean> getValue;
        java.util.function.Consumer<Boolean> setValue;
        float boolScale = Float.NaN;
        CheckEntry(String name, java.util.function.Supplier<Boolean> g, java.util.function.Consumer<Boolean> s) {
            this.name = name; this.getValue = g; this.setValue = s;
        }
    }

    private static class SettingEntry {
        String name; String[] options;
        java.util.function.Supplier<String> getValue;
        java.util.function.Consumer<String> setValue;
        boolean enumExtended = false;
        float   enumSlide    = 0f;
        float   enumSelAnim  = Float.NaN;
        SettingEntry(String n, String[] o, java.util.function.Supplier<String> g, java.util.function.Consumer<String> s) {
            name=n; options=o; getValue=g; setValue=s;
        }
        int index() {
            String cur = getValue.get();
            for (int i = 0; i < options.length; i++) if (options[i].equals(cur)) return i;
            return 0;
        }
    }

    private static class SliderEntry {
        String name; int min, max;
        java.util.function.Supplier<Integer> getValue;
        java.util.function.Consumer<Integer> setValue;
        float sliderEase = Float.NaN;
        java.util.function.IntFunction<String> fmt = null;
        SliderEntry fmt(java.util.function.IntFunction<String> f) { fmt = f; return this; }
        SliderEntry(String n, int mn, int mx, java.util.function.Supplier<Integer> g, java.util.function.Consumer<Integer> s) {
            name=n; min=mn; max=mx; getValue=g; setValue=s;
        }
    }

    private static class ModuleEntry {
        String name;
        Runnable toggle;
        java.util.function.Supplier<Boolean> isEnabled;
        List<SettingEntry> settings = new ArrayList<>();
        List<SliderEntry>  sliders  = new ArrayList<>();
        List<TextEntry>    texts    = new ArrayList<>();
        List<CheckEntry>   checks   = new ArrayList<>();
        boolean expanded        = false;   // C++ showSettings
        int     keybind         = -1;
        boolean listeningForKey = false;
        float   cAnim       = 0f;
        float   enableAnim  = Float.NaN;
        float   guiPinShow  = 0f;
        float   guiPinAnim  = 0f;
        float   searchAnim  = 1f;
        ModuleEntry(String n, Runnable t, java.util.function.Supplier<Boolean> e) {
            name=n; toggle=t; isEnabled=e;
        }
        /** Settings in declaration order (the C++ mSettings list). */
        List<Object> rows() {
            List<Object> r = new ArrayList<>(settings.size() + sliders.size() + texts.size() + checks.size());
            r.addAll(settings); r.addAll(sliders); r.addAll(texts); r.addAll(checks);
            return r;
        }
    }

    /** A category (shown as a rail entry). */
    private static class Panel {
        String title;
        int accentColor;
        List<ModuleEntry> modules = new ArrayList<>();
        Panel(String title, int accentColor, int x, int y) {
            this.title = title; this.accentColor = accentColor;
        }
    }

    // Legacy per-category colours (still referenced by buildPanels()).
    private static final int ACC_DUNGEONS = 0xFF5865F2;
    private static final int ACC_FISHING  = 0xFF3BA55D;
    private static final int ACC_MISC     = 0xFFEB459E;
    private static final int ACC_RENDER   = 0xFF8855FF;

    // =========================================================================
    // Constants (ClickGUI.cpp) and ClickGUI module setting defaults
    // =========================================================================
    private static final float K_PANEL_W = 960f;
    private static final float K_PANEL_H = 690f;
    private static final float K_RAIL_W  = 164f;
    private static final float K_HEAD_H  = 52f;
    private static final float K_PAD     = 14f;

    private static final int K_PANEL    = 0x171A21;   // rgb(23,26,33)
    private static final int K_TEXT_HI  = 0xFFFFFF;
    private static final int K_TEXT_MID = 0xB3B3B8;   // (0.70,0.70,0.72)
    private static final int K_TEXT_LO  = 0x737378;   // (0.45,0.45,0.47)
    private static final int INK        = 0xECEFF7;   // (0.925,0.937,0.969)
    private static final int INK_MID    = 0x969EB0;   // (0.588,0.620,0.690)
    private static final int INK_LO     = 0x666D7E;   // (0.400,0.427,0.494)
    private static final int[] AURORA   = { 0x3AE2C7, 0x4895EF, 0x8160F0, 0x4895EF };

    // Live style values, synced from GuiStyle (the "Settings" tab) every frame.
    private static int     SET_ANIM, SET_THEME, SET_FONT;
    private static float   SET_EASE_SPEED, SET_DIM, SET_OPACITY, SET_ROUNDING, SET_ROW_HEIGHT,
                           SET_UI_SCALE, SET_GLOW, SET_SHADOW_STRENGTH, SET_COLOR_SPEED;
    private static boolean SET_BLUR, SET_SHADOW, SET_TEXT_SHADOW, SET_BOLD;
    static { syncStyle(); }

    private static void syncStyle() {
        GuiStyle st = GuiStyle.INSTANCE;
        SET_ANIM = st.animation;          SET_THEME = st.theme;       SET_FONT = st.font;
        SET_EASE_SPEED = st.easeSpeed;    SET_DIM = st.dim / 100f;    SET_OPACITY = st.opacity / 100f;
        SET_ROUNDING = st.rounding;       SET_ROW_HEIGHT = st.rowHeight;
        SET_UI_SCALE = st.uiScale / 100f; SET_GLOW = st.glow / 100f;
        SET_SHADOW = st.shadow;           SET_SHADOW_STRENGTH = st.shadowStrength / 100f;
        SET_COLOR_SPEED = st.colorSpeed / 10f;
        SET_BLUR = st.blur;               SET_TEXT_SHADOW = st.textShadow; SET_BOLD = st.boldTitles;
    }

    // =========================================================================
    // Global state (the C++ g_* variables)
    // =========================================================================
    private final List<Panel> panels = new ArrayList<>();

    private static int     gCategory = -1;     // -1 = All
    private static int     gTab      = 0;      // 0 modules, 1 settings
    private final List<Object> styleRows = new ArrayList<>();
    private float styleBodyH = 0f;
    private static boolean gPlaced   = false;
    private static float   gPanelX, gPanelY;
    private static String  gSearch   = "";
    private static final Set<String> PINNED = new HashSet<>();

    private float   gOpen = 0f;
    private boolean closing = false, closeQueued = false;
    private float   lastAlpha = 0f;
    private boolean gDragging;
    private float   gDragDX, gDragDY;
    private float   gTabFade = 1f;
    private float   gScroll = 0f, gScrollTarget = 0f;
    private Object      gSlider  = null;   // SliderEntry being dragged
    private TextEntry   gStrEdit = null;   // TextEntry whose modal is open
    private ModuleEntry gBinding = null;   // module waiting for a key
    private final List<float[]> gSearchReveal = new ArrayList<>();
    private float   sAnchorX = -1f;
    private final Map<String, Float> gHover = new HashMap<>();

    // Per-frame values
    private GuiGraphicsExtractor G;
    private long  lastNanos = 0L;
    private float dt = 0f;
    private float ga = 1f;          // UiDrawRange fade
    private float S = 0.5f;         // GUI units per C++ pixel (c.scale)
    private int   accent = AURORA[0];
    private float mx, my;           // logical (untransformed) mouse
    private boolean mouseDown;

    // Raw input queued by the event callbacks, consumed by the next frame
    private boolean pendL, pendR, downL;
    private double  wheelAcc;

    private final Deque<float[]> clips = new ArrayDeque<>();

    private static final String VERSION = FabricLoader.getInstance().getModContainer("haruaddon")
            .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");

    // Native core (NativeGui): menu state, layout and rasterisation live in C.
    private final boolean nativeMode;
    private final List<ModuleEntry> flatMods = new ArrayList<>();
    private final List<List<Object>> flatModRows = new ArrayList<>();
    private final List<Object> flatSets = new ArrayList<>();
    private final int[] nIn = new int[NativeGui.IN_INTS];
    private final List<int[]> nEvents = new ArrayList<>();
    private boolean nRequestClose = false, nCloseQueued = false, nBlur = false;
    private int[] nCmd = new int[1 << 16];
    private byte[] nStr = new byte[1 << 14];
    private int[] nAct = new int[256];
    private byte[] nModel = new byte[1 << 16];
    private int nModelLen = 0;
    private final Map<String, byte[]> utf8 = new HashMap<>();

    public ClickGui() {
        super(Component.literal("haruaddon"));
        buildPanels();
        buildStyleRows();
        boolean nat = false;
        try {
            if (NativeGui.available()) {
                for (Panel p : panels)
                    for (ModuleEntry m : p.modules) {
                        List<Object> rows = m.rows();
                        flatMods.add(m);
                        flatModRows.add(rows);
                        flatSets.addAll(rows);
                    }
                flatSets.addAll(styleRows);
                NativeGui.measurer = this;
                NativeGui.open();
                nat = true;
            }
        } catch (Throwable t) {
            nat = false;
        }
        nativeMode = nat;
    }

    // =========================================================================
    // Native host: model serialisation, draw-list replay, action application
    // =========================================================================
    float nativeMeasure(String s, boolean bold) { return rawW(s, bold); }

    private void ensureModel(int extra) {
        if (nModelLen + extra > nModel.length)
            nModel = java.util.Arrays.copyOf(nModel, Math.max(nModel.length * 2, nModelLen + extra));
    }

    private void w32(int v) {
        ensureModel(4);
        nModel[nModelLen++] = (byte) v;
        nModel[nModelLen++] = (byte) (v >>> 8);
        nModel[nModelLen++] = (byte) (v >>> 16);
        nModel[nModelLen++] = (byte) (v >>> 24);
    }

    private void wBytes(byte[] b) {
        w32(b.length);
        ensureModel(b.length);
        System.arraycopy(b, 0, nModel, nModelLen, b.length);
        nModelLen += b.length;
    }

    private static final byte[] NO_BYTES = new byte[0];

    /** Static strings (names, options) are encoded once; values are encoded per frame. */
    private void wStrC(String s) {
        wBytes(s == null ? NO_BYTES : utf8.computeIfAbsent(s, k -> k.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private void wStrD(String s) {
        wBytes(s == null ? NO_BYTES : s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void writeSet(Object o) {
        if (o instanceof String h) {
            w32(NativeGui.ST_HEADER); wStrC(h); w32(0); w32(0); w32(0); w32(0); w32(0);
        } else if (o instanceof CheckEntry e) {
            w32(NativeGui.ST_BOOL); wStrC(e.name); w32(Boolean.TRUE.equals(e.getValue.get()) ? 1 : 0);
            w32(0); w32(0); w32(0); w32(0);
        } else if (o instanceof SliderEntry e) {
            int v = e.getValue.get();
            w32(NativeGui.ST_INT); wStrC(e.name); w32(v); w32(e.min); w32(e.max);
            wStrD(e.fmt != null ? e.fmt.apply(v) : ""); w32(0);
        } else if (o instanceof SettingEntry e) {
            w32(NativeGui.ST_ENUM); wStrC(e.name); w32(e.index()); w32(0); w32(Math.max(0, e.options.length - 1)); w32(0);
            w32(e.options.length);
            for (String opt : e.options) wStrC(opt);
        } else if (o instanceof TextEntry e) {
            w32(NativeGui.ST_TEXT); wStrC(e.name); w32(0); w32(0); w32(0); wStrD(e.getValue.get()); w32(0);
        } else {
            w32(NativeGui.ST_HEADER); wStrC(""); w32(0); w32(0); w32(0); w32(0); w32(0);
        }
    }

    private void buildModel() {
        nModelLen = 0;
        wStrC(VERSION);
        w32(panels.size());
        int k = 0;
        for (Panel p : panels) {
            wStrC(p.title);
            w32(p.modules.size());
            for (ModuleEntry m : p.modules) {
                List<Object> rows = flatModRows.get(k++);
                wStrC(m.name);
                w32(Boolean.TRUE.equals(m.isEnabled.get()) ? 1 : 0);
                w32(m.keybind);
                wStrD(KeybindManager.getKeyName(m.keybind));
                w32(rows.size());
                for (Object o : rows) writeSet(o);
            }
        }
        w32(styleRows.size());
        for (Object o : styleRows) writeSet(o);
    }

    private void applyActions(int nInts) {
        if (nInts > nAct.length) nAct = new int[nInts];
        NativeGui.copyActs(nAct, nInts);
        for (int i = 0; i + 5 <= nInts; i += 5) {
            int type = nAct[i], a = nAct[i + 1], b = nAct[i + 2], off = nAct[i + 3], len = nAct[i + 4];
            try {
                switch (type) {
                    case NativeGui.ACT_TOGGLE -> {
                        if (a >= 0 && a < flatMods.size()) { flatMods.get(a).toggle.run(); ModConfig.save(); }
                    }
                    case NativeGui.ACT_BOOL -> {
                        if (a >= 0 && a < flatSets.size() && flatSets.get(a) instanceof CheckEntry e) e.setValue.accept(b != 0);
                    }
                    case NativeGui.ACT_ENUM -> {
                        if (a >= 0 && a < flatSets.size() && flatSets.get(a) instanceof SettingEntry e && b >= 0 && b < e.options.length)
                            e.setValue.accept(e.options[b]);
                    }
                    case NativeGui.ACT_INT -> {
                        if (a >= 0 && a < flatSets.size() && flatSets.get(a) instanceof SliderEntry e) e.setValue.accept(b);
                    }
                    case NativeGui.ACT_TEXT -> {
                        if (a >= 0 && a < flatSets.size() && flatSets.get(a) instanceof TextEntry e)
                            e.setValue.accept(NativeGui.actString(off, len));
                    }
                    case NativeGui.ACT_KEY -> {
                        if (a >= 0 && a < flatMods.size()) {
                            ModuleEntry m = flatMods.get(a);
                            m.keybind = b;
                            KeybindManager.setKey(m.name, b);
                            ModConfig.save();
                        }
                    }
                    case NativeGui.ACT_STYLE_RESET -> { GuiStyle.reset(); fontStyles.clear(); }
                    default -> { }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static int fb(float f) { return Float.floatToRawIntBits(f); }

    private void nativeRender(GuiGraphicsExtractor g) {
        G = g;
        long now = System.nanoTime();
        dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;
        syncStyle();
        if (nCloseQueued) return;

        Window win = this.minecraft.getWindow();
        float gs = px();
        boolean clickL = pendL, clickR = pendR;
        pendL = pendR = false;
        float wheel = (float) wheelAcc;
        wheelAcc = 0;

        int[] in = nIn;
        java.util.Arrays.fill(in, 0);
        in[0] = fb(this.width); in[1] = fb(this.height); in[2] = fb(gs); in[3] = fb(dt);
        in[4] = fb((float) this.minecraft.mouseHandler.getScaledXPos(win));
        in[5] = fb((float) this.minecraft.mouseHandler.getScaledYPos(win));
        in[6] = fb(wheel); in[7] = clickL ? 1 : 0; in[8] = clickR ? 1 : 0; in[9] = downL ? 1 : 0;
        long ms = System.currentTimeMillis();
        in[10] = (int) ms; in[11] = (int) (ms >>> 32);
        in[12] = nRequestClose ? 1 : 0;
        nRequestClose = false;
        int ne = Math.min(64, nEvents.size());
        in[13] = ne;
        GuiStyle st = GuiStyle.INSTANCE;
        int[] sv = { st.theme, st.font, st.boldTitles ? 1 : 0, st.easeSpeed, st.blur ? 1 : 0, st.dim, st.opacity,
                     st.rounding, st.rowHeight, st.uiScale, st.glow, st.shadow ? 1 : 0, st.shadowStrength,
                     st.colorSpeed, st.textShadow ? 1 : 0, st.layout, st.columnsStyle, st.animation };
        System.arraycopy(sv, 0, in, 16, sv.length);
        for (int i = 0; i < ne; i++) { int[] e = nEvents.get(i); in[40 + 2 * i] = e[0]; in[41 + 2 * i] = e[1]; }
        nEvents.subList(0, ne).clear();

        buildModel();
        NativeGui.measurer = this;
        int n = NativeGui.frame(in, nModel, nModelLen);
        int nact = NativeGui.hdr(8);
        if (nact > 0) applyActions(nact);
        if (NativeGui.hdr(0) == 1) {
            nBlur = false;
            if (!nCloseQueued) { nCloseQueued = true; this.minecraft.execute(super::onClose); }
            return;
        }
        float zoom = NativeGui.hdrF(1), pivX = NativeGui.hdrF(2), pivY = NativeGui.hdrF(3), slide = NativeGui.hdrF(4);
        float dim = NativeGui.hdrF(5);
        nBlur = NativeGui.hdr(6) != 0;
        int nstr = NativeGui.hdr(9);

        ga = 1f;
        if (dim > 0.002f) g.fill(0, 0, this.width, this.height, col(0x020304, dim));
        if (n > nCmd.length) nCmd = new int[Math.max(n, nCmd.length * 2)];
        NativeGui.copyCmds(nCmd, n);
        if (nstr > nStr.length) nStr = new byte[Math.max(nstr, nStr.length * 2)];
        NativeGui.copyStrs(nStr, nstr);

        g.pose().pushMatrix();
        g.pose().translate(pivX, pivY + slide);
        g.pose().scale(zoom, zoom);
        g.pose().translate(-pivX, -pivY);
        replay(n, gs);
        g.pose().popMatrix();
    }

    private void replay(int n, float gs) {
        int[] c = nCmd;
        var pose = G.pose();
        float inv = 1f / gs;
        java.util.ArrayDeque<ScreenRectangle> clips = new java.util.ArrayDeque<>();
        ScreenRectangle screen = new ScreenRectangle(0, 0, this.width, this.height);
        // current run of rects
        int[] q = null; int qn = 0;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        int i = 0;
        while (i < n) {
            int op = c[i];
            if (op == NativeGui.OP_FILL || op == NativeGui.OP_GRADV) {
                int x0 = c[i + 1], y0 = c[i + 2], x1 = c[i + 3], y1 = c[i + 4];
                int ct = c[i + 5], cb = op == NativeGui.OP_GRADV ? c[i + 6] : ct;
                i += op == NativeGui.OP_FILL ? 6 : 7;
                if (x1 <= x0 || y1 <= y0) continue;
                if (q == null) { q = new int[Math.max(96, (n - i) / 4 * 6)]; qn = 0; }
                else if ((qn + 1) * 6 > q.length) q = java.util.Arrays.copyOf(q, q.length * 2);
                int o = qn * 6;
                q[o] = x0; q[o + 1] = y0; q[o + 2] = x1; q[o + 3] = y1; q[o + 4] = ct; q[o + 5] = cb;
                qn++;
                if (x0 < minX) minX = x0; if (y0 < minY) minY = y0;
                if (x1 > maxX) maxX = x1; if (y1 > maxY) maxY = y1;
                continue;
            }
            // any other command ends the current run
            if (qn > 0) {
                flushBatch(q, qn, pose, inv, clips.peekLast(), minX, minY, maxX, maxY);
                q = null; qn = 0;
                minX = minY = Integer.MAX_VALUE; maxX = maxY = Integer.MIN_VALUE;
            }
            switch (op) {
                case NativeGui.OP_TEXT -> {
                    float x = Float.intBitsToFloat(c[i + 1]), y = Float.intBitsToFloat(c[i + 2]), t = Float.intBitsToFloat(c[i + 3]);
                    int off = c[i + 6], len = c[i + 7];
                    if (off >= 0 && len > 0 && off + len <= nStr.length) {
                        String s = new String(nStr, off, len, java.nio.charset.StandardCharsets.UTF_8);
                        pose.pushMatrix();
                        pose.translate(x, y);
                        pose.scale(t, t);
                        G.text(this.font, comp(s, (c[i + 5] & 1) != 0), 0, 0, c[i + 4], (c[i + 5] & 2) != 0);
                        pose.popMatrix();
                    }
                    i += 8;
                }
                case NativeGui.OP_CLIP -> {
                    G.enableScissor(c[i + 1], c[i + 2], c[i + 3], c[i + 4]);
                    ScreenRectangle r = new ScreenRectangle(c[i + 1], c[i + 2], c[i + 3] - c[i + 1], c[i + 4] - c[i + 2]).transformAxisAligned(pose);
                    ScreenRectangle parent = clips.isEmpty() ? screen : clips.peekLast();
                    ScreenRectangle x = r.intersection(parent);
                    clips.addLast(x != null ? x : ScreenRectangle.empty());
                    i += 5;
                }
                case NativeGui.OP_UNCLIP -> {
                    G.disableScissor();
                    if (!clips.isEmpty()) clips.removeLast();
                    i += 1;
                }
                default -> i = n;
            }
        }
        if (qn > 0) flushBatch(q, qn, pose, inv, clips.peekLast(), minX, minY, maxX, maxY);
    }

    private void flushBatch(int[] q, int qn, org.joml.Matrix3x2fStack pose, float inv, ScreenRectangle scissor,
                            int minX, int minY, int maxX, int maxY) {
        org.joml.Matrix3x2f m = new org.joml.Matrix3x2f(pose).scale(inv);
        ScreenRectangle raw = new ScreenRectangle(minX, minY, maxX - minX, maxY - minY);
        NativeBatch b = new NativeBatch(q, qn, m, scissor, raw);
        if (b.visible()) G.guiRenderState.addGuiElement(b);
    }

    // =========================================================================
    // Build panels
    // =========================================================================
    private void buildPanels() {
        // --- DUNGEONS ---
        Panel dungeons = new Panel("Dungeons", ACC_DUNGEONS, 20, 20);

        dungeons.modules.add(mod("PickaxeSwap",    PickaxeSwap::toggle,      PickaxeSwap::isEnabled));
        ModuleEntry sl = mod("ShitterList", ShitterList::toggle, ShitterList::isEnabled);
        sl.settings.add(setting("Format", new String[]{"[SL] name", "☢name☢"},
                () -> ShitterList.displayMode == 1 ? "[SL] name" : "☢name☢",
                v -> { ShitterList.displayMode = v.equals("[SL] name") ? 1 : 2; ShitterList.saveSettings(); }));
        sl.settings.add(setting("F7", new String[]{"ON","OFF"}, () -> ShitterList.f7Enabled?"ON":"OFF", v -> { ShitterList.f7Enabled=v.equals("ON"); ShitterList.saveSettings(); }));
        sl.settings.add(setting("M4", new String[]{"ON","OFF"}, () -> ShitterList.m4Enabled?"ON":"OFF", v -> { ShitterList.m4Enabled=v.equals("ON"); ShitterList.saveSettings(); }));
        sl.settings.add(setting("M5", new String[]{"ON","OFF"}, () -> ShitterList.m5Enabled?"ON":"OFF", v -> { ShitterList.m5Enabled=v.equals("ON"); ShitterList.saveSettings(); }));
        sl.settings.add(setting("M6", new String[]{"ON","OFF"}, () -> ShitterList.m6Enabled?"ON":"OFF", v -> { ShitterList.m6Enabled=v.equals("ON"); ShitterList.saveSettings(); }));
        sl.settings.add(setting("M7", new String[]{"ON","OFF"}, () -> ShitterList.m7Enabled?"ON":"OFF", v -> { ShitterList.m7Enabled=v.equals("ON"); ShitterList.saveSettings(); }));
        sl.settings.add(setting("Refresh", new String[]{"Click"}, () -> "↺ refresh", v -> ShitterList.refreshFromGithub()));
        dungeons.modules.add(sl);

        dungeons.modules.add(mod("GhastUse",       GhastRightClick::toggle,  GhastRightClick::isEnabled));

        ModuleEntry ac = mod("AutoClicker", AutoClicker::toggle, AutoClicker::isEnabled);
        dungeons.modules.add(ac);

        dungeons.modules.add(mod("ItemFrameClick", ItemFrameClicker::toggle, ItemFrameClicker::isEnabled));
        dungeons.modules.add(mod("HideTooltip",   HideItemTooltip::toggle,  HideItemTooltip::isEnabled));
        dungeons.modules.add(mod("LeverFlipper",  LeverFlipper::toggle,     LeverFlipper::isEnabled));

        ModuleEntry sb = mod("SpiritBear", SpiritBearClicker::toggle, SpiritBearClicker::isEnabled);
        sb.sliders.add(slider("Delay", 1, 10, () -> SpiritBearClicker.delayTicks, v -> { SpiritBearClicker.delayTicks = v; ModConfig.save(); }));
        dungeons.modules.add(sb);

        ModuleEntry ss = mod("SimonSays", SimonSays::toggle, SimonSays::isEnabled);
        ss.settings.add(setting("Announce", new String[]{"ON","OFF"},
                () -> SimonSays.announceTime ? "ON" : "OFF",
                v -> { SimonSays.announceTime = v.equals("ON"); ModConfig.save(); }));
        dungeons.modules.add(ss);
        dungeons.modules.add(mod("CoalClicker", CoalBlockClicker::toggle, CoalBlockClicker::isEnabled));
        dungeons.modules.add(mod("CoalXray", CoalXray::toggle, CoalXray::isEnabled));
        ModuleEntry thorn = mod("ThornBot", ThornModule::toggle, ThornModule::isEnabled);
        for (Routine r : ThornModule.getRoutines()) {
            String rName = r.getName();
            thorn.checks.add(check(rName,
                    () -> ThornModule.isRoutineEnabled(rName),
                    v  -> { if (ThornModule.isRoutineEnabled(rName) != v) ThornModule.toggleRoutine(rName); ModConfig.save(); }
            ));
        }
        dungeons.modules.add(thorn);

        panels.add(dungeons);

        // --- FISHING ---
        Panel fishing = new Panel("Fishing", ACC_FISHING, 210, 20);

        ModuleEntry fish = new ModuleEntry("AutoFish",
                () -> { if (KeybindManager.selectedFishMode == 1) AutoFishHaruMode.toggle(); else AutoFishZenMode.toggle(); },
                () -> (KeybindManager.selectedFishMode == 1 && AutoFishHaruMode.isEnabled())
                        || (KeybindManager.selectedFishMode == 2 && AutoFishZenMode.isEnabled()));
        fish.settings.add(setting("Mode", new String[]{"HaruMode", "ZenMode"},
                () -> KeybindManager.selectedFishMode == 1 ? "HaruMode" : "ZenMode",
                val -> {
                    boolean was = (KeybindManager.selectedFishMode == 1 && AutoFishHaruMode.isEnabled())
                            || (KeybindManager.selectedFishMode == 2 && AutoFishZenMode.isEnabled());
                    if (AutoFishHaruMode.isEnabled()) AutoFishHaruMode.toggle();
                    if (AutoFishZenMode.isEnabled())  AutoFishZenMode.toggle();
                    KeybindManager.selectedFishMode = val.equals("HaruMode") ? 1 : 2;
                    if (was) { if (KeybindManager.selectedFishMode == 1) AutoFishHaruMode.toggle(); else AutoFishZenMode.toggle(); }
                    ModConfig.save();
                }));
        fishing.modules.add(fish);
        panels.add(fishing);

        // --- MISC ---
        Panel misc = new Panel("Misc", ACC_MISC, 400, 20);

        ModuleEntry cb = mod("ChatBypass", ChatBypass::toggle, ChatBypass::isEnabled);
        cb.settings.add(setting("Mode", new String[]{"Font","Dots"}, ChatBypass::getModeName,
                val -> { ChatBypass.setMode(val.equals("Font") ? 1 : 2); ModConfig.save(); }));
        misc.modules.add(cb);

        ModuleEntry fl = mod("FriendList", FriendList::toggle, FriendList::isEnabled);
        fl.settings.add(setting("Format", new String[]{"[BFF] name","[name]"},
                () -> FriendList.displayMode == 1 ? "[BFF] name" : "[name]",
                val -> { FriendList.displayMode = val.equals("[BFF] name") ? 1 : 2; ModConfig.save(); }));
        fl.settings.add(setting("F7", new String[]{"ON","OFF"}, () -> FriendList.f7Enabled?"ON":"OFF", v -> { FriendList.f7Enabled=v.equals("ON"); ModConfig.save(); }));
        fl.settings.add(setting("M4", new String[]{"ON","OFF"}, () -> FriendList.m4Enabled?"ON":"OFF", v -> { FriendList.m4Enabled=v.equals("ON"); ModConfig.save(); }));
        fl.settings.add(setting("M5", new String[]{"ON","OFF"}, () -> FriendList.m5Enabled?"ON":"OFF", v -> { FriendList.m5Enabled=v.equals("ON"); ModConfig.save(); }));
        fl.settings.add(setting("M6", new String[]{"ON","OFF"}, () -> FriendList.m6Enabled?"ON":"OFF", v -> { FriendList.m6Enabled=v.equals("ON"); ModConfig.save(); }));
        fl.settings.add(setting("M7", new String[]{"ON","OFF"}, () -> FriendList.m7Enabled?"ON":"OFF", v -> { FriendList.m7Enabled=v.equals("ON"); ModConfig.save(); }));
        fl.settings.add(setting("Refresh", new String[]{"Click"}, () -> "↺ refresh", v -> FriendList.refreshFromGithub()));
        misc.modules.add(fl);

        ModuleEntry pt = mod("ParticleTrail", ParticleTrail::toggle, ParticleTrail::isEnabled);
        pt.texts.add(text("Hex Color", () -> ParticleTrail.hexColor, v -> { ParticleTrail.hexColor = v; ModConfig.save(); }));
        pt.sliders.add(slider("Size",     1, 10, () -> (int)(ParticleTrail.size*10), v -> { ParticleTrail.size=v/10f;    ModConfig.save(); }));
        pt.sliders.add(slider("Count",    1, 20, () -> ParticleTrail.count,          v -> { ParticleTrail.count=v;       ModConfig.save(); }));
        pt.sliders.add(slider("Interval", 1, 20, () -> ParticleTrail.interval,       v -> { ParticleTrail.interval=v;   ModConfig.save(); }));
        misc.modules.add(pt);

        ModuleEntry ig = mod("IGBridge", InstagramBridge::toggle, InstagramBridge::isEnabled);
        ig.settings.add(setting("Sound", new String[]{"ON","OFF"},
                () -> InstagramBridge.soundEnabled ? "ON" : "OFF",
                v -> { InstagramBridge.soundEnabled = v.equals("ON"); ModConfig.save(); }));
        ig.sliders.add(slider("Volume", 1, 10,
                () -> Math.round(InstagramBridge.soundVolume * 10),
                v -> { InstagramBridge.soundVolume = v / 10f; ModConfig.save(); }));
        ig.texts.add(text("Sound ID",
                () -> InstagramBridge.soundId,
                v -> { InstagramBridge.soundId = v.isBlank() ? "haruaddon:ig_notify" : v; ModConfig.save(); }));
        misc.modules.add(ig);

        misc.modules.add(mod("ChatClickItems", hauraddon.module.ChatClickItems::toggle, hauraddon.module.ChatClickItems::isEnabled));
        misc.modules.add(mod("NoPlaceDelay", NoPlaceDelay::toggle, NoPlaceDelay::isEnabled));
        misc.modules.add(mod("TooltipCleaner", TooltipCleaner::toggle, TooltipCleaner::isEnabled));
        misc.modules.add(mod("AutoConversation", AutoConversationModule::toggle, AutoConversationModule::isEnabled));
        ModuleEntry coffeeBrew = mod("CoffeeBrew", CoffeeBrewingModule::toggle, CoffeeBrewingModule::isEnabled);
        coffeeBrew.settings.add(setting("Click Mode", new String[]{"Left", "Right", "Middle", "Drop"},
                () -> new String[]{"Left","Right","Middle","Drop"}[CoffeeBrewingModule.tradeClickMode],
                v  -> {
                    switch (v) {
                        case "Left"   -> CoffeeBrewingModule.tradeClickMode = 0;
                        case "Right"  -> CoffeeBrewingModule.tradeClickMode = 1;
                        case "Middle" -> CoffeeBrewingModule.tradeClickMode = 2;
                        case "Drop"   -> CoffeeBrewingModule.tradeClickMode = 3;
                    }
                    ModConfig.save();
                }));
        coffeeBrew.sliders.add(slider("Trade Min ms", 5, 1000,
                () -> CoffeeBrewingModule.tradeDelayMin,
                v  -> { CoffeeBrewingModule.tradeDelayMin = v; ModConfig.save(); }));
        coffeeBrew.sliders.add(slider("Trade Max ms", 5, 1000,
                () -> CoffeeBrewingModule.tradeDelayMax,
                v  -> { CoffeeBrewingModule.tradeDelayMax = v; ModConfig.save(); }));
        misc.modules.add(coffeeBrew);


        ModuleEntry chatH = mod("ChatHeight",
                ChatHeightModule::toggle, ChatHeightModule::isEnabled);
        chatH.sliders.add(slider("Height px", 40, 400,
                () -> ChatHeightModule.chatHeight,
                v  -> { ChatHeightModule.chatHeight = v; ModConfig.save(); }));
        misc.modules.add(chatH);

        // ── Chat Copy (shift/ctrl-click) ─────────────────────────────────────
        misc.modules.add(mod("ChatCopy",
                ChatCopyModule::toggle, ChatCopyModule::isEnabled));

        // ── Chat Scroll Lock ─────────────────────────────────────────────────
        misc.modules.add(mod("ChatScrollLock",
                ChatScrollLockModule::toggle, ChatScrollLockModule::isEnabled));

        // ── LM Studio AI Chat ─────────────────────────────────────────────────
        misc.modules.add(mod("LmChat",
                LmChatModule::toggle, LmChatModule::isEnabled));

        panels.add(misc);

        // ── OVERLAY (external transparent overlay) ────────────────────────────
        Panel overlay = new Panel("Overlay", OverlayGuiPanel.ACC_OVERLAY, 590, 20);

        // StarMob ESP
        ModuleEntry sme = new ModuleEntry("StarMobESP",
                () -> { OverlayConfig_StarMobESP.enabled = !OverlayConfig_StarMobESP.enabled; OverlayModuleConfig.save(); },
                () -> OverlayConfig_StarMobESP.enabled);
        sme.checks.add(check("Bats",
                () -> OverlayConfig_StarMobESP.espBats,
                v  -> { OverlayConfig_StarMobESP.espBats = v; OverlayModuleConfig.save(); }));
        sme.checks.add(check("Fels",
                () -> OverlayConfig_StarMobESP.espFels,
                v  -> { OverlayConfig_StarMobESP.espFels = v; OverlayModuleConfig.save(); }));
        overlay.modules.add(sme);

        // Dungeon Map
        ModuleEntry dm = new ModuleEntry("DungeonMap",
                () -> { OverlayConfig_DungeonMap.mapEnabled = !OverlayConfig_DungeonMap.mapEnabled; OverlayModuleConfig.save(); },
                () -> OverlayConfig_DungeonMap.mapEnabled);

// ── Toggles ──
        dm.checks.add(check("Hide In Boss",
                () -> OverlayConfig_DungeonMap.mapHideInBoss,
                v  -> { OverlayConfig_DungeonMap.mapHideInBoss = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Extra Info",
                () -> OverlayConfig_DungeonMap.mapExtraInfo,
                v  -> { OverlayConfig_DungeonMap.mapExtraInfo = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Cheater Map",
                () -> OverlayConfig_DungeonMap.showCheaterMap,
                v  -> { OverlayConfig_DungeonMap.showCheaterMap = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Highlight Mimic",
                () -> OverlayConfig_DungeonMap.highlightMimic,
                v  -> { OverlayConfig_DungeonMap.highlightMimic = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Hide Unknown Checkmark",
                () -> OverlayConfig_DungeonMap.hideUnknownCheckmark,
                v  -> { OverlayConfig_DungeonMap.hideUnknownCheckmark = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Limit Room Name Size",
                () -> OverlayConfig_DungeonMap.limitRoomName,
                v  -> { OverlayConfig_DungeonMap.limitRoomName = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Vanilla Head Marker",
                () -> OverlayConfig_DungeonMap.vanillaMarker,
                v  -> { OverlayConfig_DungeonMap.vanillaMarker = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Head Border Class Based",
                () -> OverlayConfig_DungeonMap.headBorderClassBased,
                v  -> { OverlayConfig_DungeonMap.headBorderClassBased = v; OverlayModuleConfig.save(); }));
        dm.checks.add(check("Player Name Class Based",
                () -> OverlayConfig_DungeonMap.playerNameClassBased,
                v  -> { OverlayConfig_DungeonMap.playerNameClassBased = v; OverlayModuleConfig.save(); }));

// ── Dropdowns ──
        dm.settings.add(setting("Checkmark Style",
                new String[]{"Checkmarks","Secrets","Name","Name+Secrets"},
                () -> new String[]{"Checkmarks","Secrets","Name","Name+Secrets"}[OverlayConfig_DungeonMap.checkmarkStyle],
                v  -> {
                    String[] opts = {"Checkmarks","Secrets","Name","Name+Secrets"};
                    for (int i = 0; i < opts.length; i++) if (opts[i].equals(v)) { OverlayConfig_DungeonMap.checkmarkStyle = i; break; }
                    OverlayModuleConfig.save();
                }));
        dm.settings.add(setting("Player Names",
                new String[]{"Off","Holding Leap","Always"},
                () -> new String[]{"Off","Holding Leap","Always"}[OverlayConfig_DungeonMap.playerNames],
                v  -> {
                    String[] opts = {"Off","Holding Leap","Always"};
                    for (int i = 0; i < opts.length; i++) if (opts[i].equals(v)) { OverlayConfig_DungeonMap.playerNames = i; break; }
                    OverlayModuleConfig.save();
                }));

// ── Sliders ──
        dm.sliders.add(slider("Component Scale", 4, 15,
                () -> Math.round(OverlayConfig_DungeonMap.textScale * 10),
                v  -> { OverlayConfig_DungeonMap.textScale = v / 10f; OverlayModuleConfig.save(); }));
        dm.sliders.add(slider("Checkmark Scale", 3, 15,
                () -> Math.round(OverlayConfig_DungeonMap.checkmarkScale * 10),
                v  -> { OverlayConfig_DungeonMap.checkmarkScale = v / 10f; OverlayModuleConfig.save(); }));
        dm.sliders.add(slider("Player Head Scale", 3, 15,
                () -> Math.round(OverlayConfig_DungeonMap.playerHeadScale * 10),
                v  -> { OverlayConfig_DungeonMap.playerHeadScale = v / 10f; OverlayModuleConfig.save(); }));
        dm.sliders.add(slider("Player Name Scale", 3, 15,
                () -> Math.round(OverlayConfig_DungeonMap.nameTagScale * 10),
                v  -> { OverlayConfig_DungeonMap.nameTagScale = v / 10f; OverlayModuleConfig.save(); }));
        dm.sliders.add(slider("Border Thickness", 1, 5,
                () -> OverlayConfig_DungeonMap.mapBorderWidth,
                v  -> { OverlayConfig_DungeonMap.mapBorderWidth = v; OverlayModuleConfig.save(); }));
        dm.sliders.add(slider("Map Scale", 5, 30,
                () -> Math.round(OverlayConfig_DungeonMap.mapScale * 10),
                v  -> { OverlayConfig_DungeonMap.mapScale = v / 10f; OverlayModuleConfig.save(); }));

        overlay.modules.add(dm);

        panels.add(overlay);


// --- RENDER ---
        Panel render = new Panel("Render", ACC_RENDER, 760, 20);

        ModuleEntry customGhast = mod("CustomGhast",
                GhastSkinAnimator::toggle,
                GhastSkinAnimator::isEnabled);
        customGhast.sliders.add(slider("Volume", 1, 200,
                GhastAudioPlayer::getVolume,
                v -> { GhastAudioPlayer.setVolume(v); ModConfig.save(); }));
        render.modules.add(customGhast);

        panels.add(render);




        // Init keybinds
        for (Panel p : panels)
            for (ModuleEntry m : p.modules)
                m.keybind = KeybindManager.getKey(m.name);
    }

    // Helpers
    private ModuleEntry mod(String n, Runnable t, java.util.function.Supplier<Boolean> e) { return new ModuleEntry(n,t,e); }
    private SettingEntry setting(String n, String[] o, java.util.function.Supplier<String> g, java.util.function.Consumer<String> s) { return new SettingEntry(n,o,g,s); }
    private SliderEntry slider(String n, int mn, int mx, java.util.function.Supplier<Integer> g, java.util.function.Consumer<Integer> s) { return new SliderEntry(n,mn,mx,g,s); }
    private TextEntry text(String n, java.util.function.Supplier<String> g, java.util.function.Consumer<String> s) { return new TextEntry(n,g,s); }
    private CheckEntry check(String n, java.util.function.Supplier<Boolean> g, java.util.function.Consumer<Boolean> s) { return new CheckEntry(n,g,s); }

    // =========================================================================
    // Animation helpers (hoverOf / easeOutCubic / easeOutExpo / easeOutBack)
    // =========================================================================
    private static float clamp(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
    private static float clamp01(float v) { return clamp(v, 0f, 1f); }

    private float hoverOf(String key, boolean hovered) {
        float v = gHover.getOrDefault(key, 0f);
        float speed = clamp01(dt * (hovered ? 16f : 9f));
        v += ((hovered ? 1f : 0f) - v) * speed;
        if (v < 0.002f) v = 0f;
        if (v > 0.998f) v = 1f;
        gHover.put(key, v);
        return v;
    }

    private static float easeOutCubic(float t) { t = clamp01(t); float u = 1f - t; return 1f - u * u * u; }

    private static float easeOutBack(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        final float c1 = 1.70158f, c3 = c1 + 1f;
        float u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    /** v += (target - v) * clamp(dt * rate) with the C++ end snapping; NaN snaps. */
    private float chase(float v, float target, float rate) {
        if (Float.isNaN(v)) return target;
        v += (target - v) * clamp01(dt * rate);
        if (Math.abs(v - target) < 0.002f) v = target;
        return v;
    }

    private static int mix(int a, int b, float t) {
        t = clamp01(t);
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** col32: rgb + alpha, times the window fade. */
    private int col(int rgb, float a) {
        int al = Math.round(clamp01(a * ga) * 255f);
        return (al << 24) | (rgb & 0xFFFFFF);
    }

    /** ColorUtils::getThemedColor(0) for the Aurora theme (LerpColors). */
    private static int themedColor() {
        long ms = System.currentTimeMillis();
        if (SET_THEME == GuiStyle.SPECTRUM) {          // Rainbow(speed seconds)
            float period = Math.max(200f, SET_COLOR_SPEED * 1000f);
            return java.awt.Color.HSBtoRGB((ms % (long) period) / period, 1f, 1f) & 0xFFFFFF;
        }
        int[] pal = GuiStyle.PALETTES[SET_THEME];
        float time = Math.max(200f, 10000f / Math.max(0.1f, SET_COLOR_SPEED));
        float angle = ms % (long) time;
        float seg = time / pal.length;
        int k = (int) (angle / seg);
        return mix(pal[k % pal.length], pal[(k + 1) % pal.length], angle / seg - k);
    }

    // =========================================================================
    // over() / clip rects (logical space; the scissor follows the pose)
    // =========================================================================
    private boolean over(float x0, float y0, float x1, float y1) {
        if (mx < x0 || my < y0 || mx > x1 || my > y1) return false;
        float[] c = clips.peek();
        return c == null || (mx >= c[0] && my >= c[1] && mx <= c[2] && my <= c[3]);
    }

    private void pushClip(float x0, float y0, float x1, float y1) {
        float[] p = clips.peek();
        if (p != null) { x0 = Math.max(x0, p[0]); y0 = Math.max(y0, p[1]); x1 = Math.min(x1, p[2]); y1 = Math.min(y1, p[3]); }
        if (x1 < x0) x1 = x0;
        if (y1 < y0) y1 = y0;
        clips.push(new float[] { x0, y0, x1, y1 });
        G.enableScissor((int) Math.floor(x0), (int) Math.floor(y0), (int) Math.ceil(x1), (int) Math.ceil(y1));
    }

    private void popClip() {
        clips.pop();
        G.disableScissor();
    }

    // =========================================================================
    // Draw primitives — rasterised at physical-pixel resolution
    // (fill / stroke / gradientH / circle / addGlowCircle / fillShadowRectangle)
    // =========================================================================
    private float px() { return (float) Math.max(1.0, this.minecraft.getWindow().getGuiScale()); }

    private static int cornerInset(int r, int i) {
        double d = r - i - 0.5;
        return (int) Math.round(r - Math.sqrt(Math.max(0, (double) r * r - d * d)));
    }

    private void fill(float x0, float y0, float x1, float y1, int rgb, float a, float round) {
        fill(x0, y0, x1, y1, rgb, a, round, true, true);
    }

    private void fill(float x0, float y0, float x1, float y1, int rgb, float a, float round,
                      boolean roundTop, boolean roundBottom) {
        if (a <= 0.002f || x1 - x0 < 0.25f || y1 - y0 < 0.25f) return;
        int color = col(rgb, a);
        if ((color >>> 24) == 0) return;
        float s = px();
        int X0 = Math.round(x0 * s), Y0 = Math.round(y0 * s), X1 = Math.round(x1 * s), Y1 = Math.round(y1 * s);
        int w = X1 - X0, h = Y1 - Y0;
        if (w <= 0 || h <= 0) return;
        int ri = Math.min(Math.round(round * s), Math.min(w, h) / 2);
        G.pose().pushMatrix();
        G.pose().scale(1f / s, 1f / s);
        if (ri <= 0) {
            G.fill(X0, Y0, X1, Y1, color);
        } else {
            int top = roundTop ? Y0 + ri : Y0, bot = roundBottom ? Y1 - ri : Y1;
            if (bot > top) G.fill(X0, top, X1, bot, color);
            for (int i = 0; i < ri; i++) {
                int in = cornerInset(ri, i);
                if (roundTop)    G.fill(X0 + in, Y0 + i, X1 - in, Y0 + i + 1, color);
                if (roundBottom) G.fill(X0 + in, Y1 - 1 - i, X1 - in, Y1 - i, color);
            }
        }
        G.pose().popMatrix();
    }

    /** 1 physical-pixel rounded outline. */
    private void stroke(float x0, float y0, float x1, float y1, int rgb, float a, float round) {
        if (a <= 0.002f) return;
        int color = col(rgb, a);
        if ((color >>> 24) == 0) return;
        float s = px();
        int X0 = Math.round(x0 * s), Y0 = Math.round(y0 * s), X1 = Math.round(x1 * s), Y1 = Math.round(y1 * s);
        int w = X1 - X0, h = Y1 - Y0;
        if (w <= 1 || h <= 1) return;
        int ri = Math.min(Math.round(round * s), Math.min(w, h) / 2);
        G.pose().pushMatrix();
        G.pose().scale(1f / s, 1f / s);
        G.fill(X0 + ri, Y0, X1 - ri, Y0 + 1, color);
        G.fill(X0 + ri, Y1 - 1, X1 - ri, Y1, color);
        G.fill(X0, Y0 + ri, X0 + 1, Y1 - ri, color);
        G.fill(X1 - 1, Y0 + ri, X1, Y1 - ri, color);
        for (int i = 0; i < ri; i++) {
            int in = cornerInset(ri, i);
            int prev = i == 0 ? ri : cornerInset(ri, i - 1);
            int end = Math.max(in + 1, prev);
            G.fill(X0 + in, Y0 + i, X0 + end, Y0 + i + 1, color);
            G.fill(X1 - end, Y0 + i, X1 - in, Y0 + i + 1, color);
            G.fill(X0 + in, Y1 - 1 - i, X0 + end, Y1 - i, color);
            G.fill(X1 - end, Y1 - 1 - i, X1 - in, Y1 - i, color);
        }
        G.pose().popMatrix();
    }

    /** Horizontal two-stop rounded gradient. */
    private void gradientH(float x0, float y0, float x1, float y1, int left, int right, float a, float round) {
        if (a * ga <= 0.004f) return;
        float s = px();
        int X0 = Math.round(x0 * s), Y0 = Math.round(y0 * s), X1 = Math.round(x1 * s), Y1 = Math.round(y1 * s);
        int w = X1 - X0, h = Y1 - Y0;
        if (w <= 0 || h <= 0) return;
        int ri = Math.min(Math.round(round * s), Math.min(w, h) / 2);
        int step = Math.max(1, Math.round(s / 2f));
        G.pose().pushMatrix();
        G.pose().scale(1f / s, 1f / s);
        for (int i = 0; i < w; i += step) {
            int cw = Math.min(step, w - i);
            int c = i + cw / 2;
            int dy = 0;
            if (c < ri) dy = cornerInset(ri, c);
            else if (c >= w - ri) dy = cornerInset(ri, w - 1 - c);
            G.fill(X0 + i, Y0 + dy, X0 + i + cw, Y1 - dy, col(mix(left, right, w <= 1 ? 0 : (float) c / (w - 1)), a));
        }
        G.pose().popMatrix();
    }

    private void circle(float cx, float cy, float r, int rgb, float a) {
        int color = col(rgb, a);
        if ((color >>> 24) == 0 || r <= 0) return;
        float s = px();
        float CX = cx * s, CY = cy * s, R = r * s;
        G.pose().pushMatrix();
        G.pose().scale(1f / s, 1f / s);
        int top = (int) Math.floor(CY - R), bot = (int) Math.ceil(CY + R);
        for (int y = top; y < bot; y++) {
            double dy = y + 0.5 - CY;
            double q = R * R - dy * dy;
            if (q <= 0) continue;
            double hw = Math.sqrt(q);
            G.fill((int) Math.round(CX - hw), y, (int) Math.round(CX + hw), y + 1, color);
        }
        G.pose().popMatrix();
    }

    /** 1-pixel circle outline (ImDrawList::AddCircle). */
    private void circleOutline(float cx, float cy, float r, int rgb, float a) {
        int color = col(rgb, a);
        if ((color >>> 24) == 0 || r <= 0) return;
        float s = px();
        float CX = cx * s, CY = cy * s, R = r * s;
        int n = Math.max(12, (int) (R * 6));
        G.pose().pushMatrix();
        G.pose().scale(1f / s, 1f / s);
        for (int i = 0; i < n; i++) {
            double ang = i * Math.PI * 2 / n;
            int x = (int) Math.floor(CX + Math.cos(ang) * (R - 0.5)), y = (int) Math.floor(CY + Math.sin(ang) * (R - 0.5));
            G.fill(x, y, x + 1, y + 1, color);
        }
        G.pose().popMatrix();
    }

    /** ImRenderUtils::addGlowCircle — radial fade from `a` at the centre to 0 at r. */
    private void glowCircle(float cx, float cy, float r, int rgb, float a) {
        if (a * ga <= 0.004f || r <= 0.5f) return;
        final int n = 8;
        float k = 1f - (float) Math.pow(1f - clamp(a, 0f, 0.999f), 1.0 / n);
        for (int i = 0; i < n; i++) circle(cx, cy, r * (1f - i / (float) n), rgb, k);
    }

    /** ImRenderUtils::fillShadowRectangle — penumbra fading outwards over `thickness`. */
    private void shadowRect(float x0, float y0, float x1, float y1, float round, float thickness, float alpha) {
        if (alpha <= 0f || thickness <= 0f) return;
        final int n = 8;
        float k = 1f - (float) Math.pow(1f - clamp(alpha, 0f, 0.999f), 1.0 / n);
        for (int i = n; i >= 1; i--) {
            float e = thickness * i / n;
            fill(x0 - e, y0 - e, x1 + e, y1 + e, 0x000000, k, round + e);
        }
    }

    /** ImDrawList::AddLine. */
    private void line(float x0, float y0, float x1, float y1, float width, int rgb, float a) {
        int color = col(rgb, a);
        if ((color >>> 24) == 0) return;
        float s = px();
        float X0 = x0 * s, Y0 = y0 * s, X1 = x1 * s, Y1 = y1 * s, W = Math.max(1f, width * s);
        G.pose().pushMatrix();
        G.pose().scale(1f / s, 1f / s);
        if (Y0 == Y1 || X0 == X1) {
            int hw = Math.round(W);
            G.fill(Math.round(Math.min(X0, X1)), Math.round(Math.min(Y0, Y1)),
                   Math.round(Math.max(X0, X1)) + (X0 == X1 ? hw : 0), Math.round(Math.max(Y0, Y1)) + (Y0 == Y1 ? hw : 0), color);
        } else {
            int n = (int) Math.ceil(Math.max(Math.abs(X1 - X0), Math.abs(Y1 - Y0)));
            float half = W / 2f;
            for (int i = 0; i <= n; i++) {
                float t = (float) i / n;
                float x = X0 + (X1 - X0) * t, y = Y0 + (Y1 - Y0) * t;
                G.fill(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half), color);
            }
        }
        G.pose().popMatrix();
    }

    /** One physical pixel, in GUI units (ImGui's 1.0f thickness). */
    private float hair() { return 1f / px(); }

    // =========================================================================
    // Text (text / measure / elide). Font sizes are C++ pixel sizes; the vanilla
    // font is scaled to them in whole physical pixels per texel so it stays crisp.
    // =========================================================================
    private static boolean ttfFont() { return SET_FONT >= 2; }

    private final Map<String, Style> fontStyles = new HashMap<>();

    /** The text as a component in the chosen ClickGUI font (bold = title weight). */
    private Component comp(String s, boolean bold) {
        boolean b = bold && SET_BOLD;
        MutableComponent c = Component.literal(s);
        String id = GuiStyle.FONT_IDS[SET_FONT];
        if (id == null) return b ? c.withStyle(ChatFormatting.BOLD) : c;
        boolean ttf = ttfFont();
        String fid = ttf && b ? id + "_bold" : id;
        Style st = fontStyles.computeIfAbsent(fid + (b ? "#b" : ""), k -> {
            Style x = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(fid)));
            return b && !ttf ? x.withBold(true) : x;
        });
        return c.setStyle(st);
    }

    private float ts(float fs) {
        if (ttfFont()) return fs * S / 7.25f;          // smooth TTF glyphs scale freely
        float gs = px();
        float t = fs * S / 7.25f;
        return Math.max(2f / gs, Math.round(t * gs) / gs);   // >= 2 px per texel keeps glyphs legible
    }

    /** Visual glyph height for a size (cap height of the vanilla font). */
    private float fh(float fs) { return 7f * ts(fs); }

    private int rawW(String s, boolean bold) {
        return this.font.width(comp(s, bold));
    }

    private float measure(boolean bold, float fs, String s) { return rawW(s, bold) * ts(fs); }

    private void text(boolean bold, float fs, float x, float y, String s, int rgb, float a, boolean shadow) {
        textScaled(bold, ts(fs), x, y, s, rgb, a, shadow);
    }

    private void textScaled(boolean bold, float t, float x, float y, String s, int rgb, float a, boolean shadow) {
        if (s == null || s.isEmpty() || a * ga <= 0.02f) return;
        int color = col(rgb, a);
        G.pose().pushMatrix();
        G.pose().translate(x, y);
        G.pose().scale(t, t);
        G.text(this.font, comp(s, bold), 0, 0, color, shadow);
        G.pose().popMatrix();
    }

    private String elide(boolean bold, float fs, String s, float maxW) {
        if (measure(bold, fs, s) <= maxW) return s;
        while (s.length() > 1 && measure(bold, fs, s + "...") > maxW) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private static String modeOf(ModuleEntry m) {
        for (SettingEntry e : m.settings) {
            String v = e.getValue.get();
            if (v != null && !v.isEmpty()) return v;
        }
        return "";
    }

    // =========================================================================
    // Draw context
    // =========================================================================
    private static final class Ctx {
        float a = 1f;
        boolean live, lmb, rmb;
        Ctx copy() { Ctx c = new Ctx(); c.a = a; c.live = live; c.lmb = lmb; c.rmb = rmb; return c; }
    }

    private float rowH()  { return SET_ROW_HEIGHT * S; }
    private float round() { return SET_ROUNDING * S; }

    // =========================================================================
    // drawToggle
    // =========================================================================
    private void drawToggle(Ctx c, float x0, float y0, float x1, float y1, float on, float hover) {
        float h = y1 - y0;
        float rad = h * 0.5f;
        fill(x0, y0, x1, y1, 0xFFFFFF, (0.07f + 0.05f * hover) * c.a, rad);
        if (on > 0.004f) {
            int lo = mix(accent, 0xFFFFFF, 0.28f);
            gradientH(x0, y0, x1, y1, accent, lo, on * c.a, rad);
        }
        stroke(x0, y0, x1, y1, 0xFFFFFF, (0.10f + 0.10f * hover) * c.a, rad);

        float knobR = rad - 3f * S;
        float cx = (x0 + rad) + ((x1 - rad) - (x0 + rad)) * clamp01(on);
        float cy = (y0 + y1) * 0.5f;
        if (on > 0.02f && SET_GLOW > 0.01f)
            glowCircle(cx, cy, knobR * 3.4f, accent, 0.30f * SET_GLOW * on * c.a);
        circle(cx, cy, Math.max(hair(), knobR), 0xFFFFFF, (0.92f + 0.08f * hover) * c.a);
        circleOutline(cx, cy, knobR, 0xFFFFFF, 0.22f * c.a * (1f - 0.6f * clamp01(on)));
    }

    // =========================================================================
    // Setting rows
    // =========================================================================
    private void tickAnims(ModuleEntry m, boolean bodyOpen) {
        m.cAnim = chase(m.cAnim, m.expanded ? 1f : 0f, m.expanded ? 12f : 15f);
        boolean en = m.isEnabled.get();
        m.enableAnim = chase(m.enableAnim, en ? 1f : 0f, en ? 15f : 18f);
        tickRows(m.rows(), bodyOpen);
    }

    private void tickRows(List<Object> rows, boolean bodyOpen) {
        for (Object o : rows) {
            if (o instanceof SettingEntry s) {
                boolean wantOpen = s.enumExtended && bodyOpen;
                s.enumSlide = chase(s.enumSlide, wantOpen ? 1f : 0f, wantOpen ? 16f : 19f);
                s.enumSelAnim = chase(s.enumSelAnim, s.index(), 15f);
            } else if (o instanceof CheckEntry s) {
                s.boolScale = chase(s.boolScale, s.getValue.get() ? 1f : 0f, 16f);
            }
        }
    }

    private float optionHeight() { return rowH() * 0.80f; }

    private float settingHeight(Object s) {
        float h = rowH();
        if (s instanceof SettingEntry e)
            h += e.options.length * optionHeight() * easeOutBack(clamp01(e.enumSlide));
        return h;
    }

    private float labelX() { return 12f * S; }

    private void drawBoolRow(Ctx c, CheckEntry s, float x0, float y0, float x1, float y1) {
        String key = "b" + s.name + System.identityHashCode(s);
        boolean hov = c.live && over(x0, y0, x1, y1);
        float h = hoverOf(key, hov);
        fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c.a, 7f * S);
        boolean val = s.getValue.get();
        if (hov && c.lmb) { val = !val; s.setValue.accept(val); }

        float fs = 14.5f;
        float tw = 36f * S, th = 19f * S;
        text(false, fs, x0 + labelX(), (y0 + y1 - fh(fs)) * 0.5f,
             elide(false, fs, s.name, (x1 - x0) - labelX() - tw - 20f * S), val ? INK : INK_MID, c.a, SET_TEXT_SHADOW);

        float sx1 = x1 - 12f * S, sx0 = sx1 - tw;
        float sy0 = (y0 + y1 - th) * 0.5f;
        drawToggle(c, sx0, sy0, sx1, sy0 + th, easeOutCubic(clamp01(s.boolScale)), h);
    }

    private void drawNumberRow(Ctx c, SliderEntry s, float x0, float y0, float x1, float y1) {
        String key = "n" + System.identityHashCode(s);
        boolean hov = c.live && over(x0, y0, x1, y1);
        float h = hoverOf(key, hov);
        fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c.a, 7f * S);

        float fs = 14.5f;
        float padX = 12f * S;
        float lx = labelX();
        float ty = y0 + (y1 - y0 - 7.5f * S - fh(fs)) * 0.5f;   // centred above the underline track
        int value = s.getValue.get();
        String val = s.fmt != null ? s.fmt.apply(value) : String.valueOf(value);
        float vw = measure(true, fs, val);
        text(false, fs, x0 + lx, ty, elide(false, fs, s.name, (x1 - x0) - lx - padX - vw - 8f * S),
             INK_MID, c.a, SET_TEXT_SHADOW);
        text(true, fs, x1 - padX - vw, ty, val, INK, c.a, SET_TEXT_SHADOW);

        float range = (s.max - s.min) > 0 ? (s.max - s.min) : 1f;
        float trackY = y1 - 7.5f * S;
        float trackH = 3.5f * S;
        float tx0 = x0 + lx, tx1 = x1 - padX;
        float trackW = Math.max(1f, tx1 - tx0);

        if (hov && c.lmb) gSlider = s;
        if (!mouseDown && gSlider == s) gSlider = null;
        if (gSlider == s && mouseDown && c.live) {
            float v = (mx - tx0) / trackW * range + s.min;
            int iv = Math.round(clamp(v, s.min, s.max));
            if (iv != value) { s.setValue.accept(iv); value = iv; }
        }

        float want = (value - s.min) / range * trackW;
        float speed = (gSlider == s) ? 30f : 16f;
        s.sliderEase = Float.isNaN(s.sliderEase) ? want : s.sliderEase + (want - s.sliderEase) * clamp01(dt * speed);

        // Panel look: the track hugs the row's bottom edge as a slim underline.
        fill(tx0, trackY, tx1, trackY + trackH, 0xFFFFFF, 0.10f * c.a, 2f * S);
        if (s.sliderEase > 0.5f * S) {
            gradientH(tx0, trackY, tx0 + s.sliderEase, trackY + trackH,
                      mix(accent, 0xFFFFFF, 0.35f), accent, c.a, 2f * S);
            float kx = tx0 + s.sliderEase, ky = trackY + trackH * 0.5f;
            float kr = (4f + 1.5f * h) * S;
            if (SET_GLOW > 0.01f) glowCircle(kx, ky, kr * 3f, accent, 0.35f * SET_GLOW * c.a);
            circle(kx, ky, kr, 0xFFFFFF, c.a);
            circleOutline(kx, ky, kr, 0xFFFFFF, 0.28f * c.a);
        }
    }

    private void chevron(float cx, float cy, float t, int rgb, float a) {
        float w = 4f * S, d = 2.5f * S * (1f - 2f * t);
        line(cx - w, cy - d, cx, cy + d, 1.6f * S, rgb, a);
        line(cx, cy + d, cx + w, cy - d, 1.6f * S, rgb, a);
    }

    private void drawEnumRow(Ctx c, SettingEntry s, float x0, float y0, float x1, float y1) {
        float base = y0 + rowH();
        String key = "e" + System.identityHashCode(s);
        boolean hov = c.live && over(x0, y0, x1, base);
        float h = hoverOf(key, hov);
        fill(x0, y0, x1, base, 0xFFFFFF, 0.035f * h * c.a, 7f * S);

        float fs = 14.5f;
        float padX = 12f * S;
        float lx = labelX();
        int cur = s.index();
        String curS = s.options.length > 0 ? s.options[cur] : "";
        float cw = measure(true, fs, curS);
        float chevW = 12f * S;
        float px0 = x1 - padX - cw - chevW - 16f * S, py0 = y0 + 5f * S, px1 = x1 - padX, py1 = base - 5f * S;
        text(false, fs, x0 + lx, (y0 + base - fh(fs)) * 0.5f,
             elide(false, fs, s.name, px0 - x0 - lx - 4f * S), INK_MID, c.a, SET_TEXT_SHADOW);
        fill(px0, py0, px1, py1, 0xFFFFFF, (0.05f + 0.04f * h) * c.a, (py1 - py0) * 0.5f);
        text(true, fs, px0 + 8f * S, (py0 + py1 - fh(fs)) * 0.5f, curS, INK, c.a, SET_TEXT_SHADOW);

        // Chevron rotates with the reveal, so the row states which way it will go.
        chevron(px1 - 10f * S, (py0 + py1) * 0.5f, easeOutCubic(s.enumSlide), INK_MID, c.a);

        if (hov && c.lmb) s.enumExtended = !s.enumExtended;
        if (hov && c.rmb && s.options.length > 0)
            s.setValue.accept(s.options[(cur + 1) % s.options.length]);

        float reveal = easeOutBack(clamp01(s.enumSlide));
        if (reveal <= 0.002f) return;

        float optH = optionHeight();
        int n = s.options.length;
        float visible = n * optH * reveal;
        float listA = clamp01(s.enumSlide * 2.2f);
        float clipPad = 48f * S;
        pushClip(x0 - clipPad, base, x1 + clipPad, base + visible);

        fill(x0 + 8f * S, base, x1 - 8f * S, base + visible, 0x000000, 0.28f * c.a, 7f * S, false, true);

        float optFs = 13.5f;
        float optInset = 10f * S;
        int sel0 = s.index();
        for (int i = 0; i < n; i++) {
            float ox0 = x0 + optInset, oy0 = base + i * optH, ox1 = x1 - optInset, oy1 = base + (i + 1) * optH;
            if (oy0 >= base + visible) break;

            float sel = 1f - clamp01(Math.abs(i - (Float.isNaN(s.enumSelAnim) ? sel0 : s.enumSelAnim)));
            boolean oHov = c.live && reveal > 0.6f && over(ox0, oy0, ox1, oy1);
            float oh = hoverOf(key + "o" + i, oHov);
            // Picking an option collapses the list.
            if (oHov && c.lmb) { s.setValue.accept(s.options[i]); s.enumExtended = false; }

            if (sel > 0.004f || oh > 0.004f)
                fill(ox0, oy0 + hair(), ox1, oy1 - hair(), accent, (0.14f * sel + 0.06f * oh) * c.a * listA, 6f * S);
            if (sel > 0.004f)
                fill(ox0, oy0 + 5f * S, ox0 + 2.5f * S, oy1 - 5f * S, accent, sel * c.a * listA, 1.5f * S);
            int tc = mix(INK_LO, INK, sel);
            text(false, optFs, ox0 + 14f * S, (oy0 + oy1 - fh(optFs)) * 0.5f, s.options[i], tc, c.a * listA, SET_TEXT_SHADOW);
        }
        popClip();
    }

    private void drawStringRow(Ctx c, TextEntry s, float x0, float y0, float x1, float y1) {
        String key = "s" + System.identityHashCode(s);
        boolean active = gStrEdit == s;
        boolean hov = c.live && over(x0, y0, x1, y1);
        float h = hoverOf(key, hov);
        fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c.a, 7f * S);

        float fs = 14.5f;
        float padX = 12f * S;
        float lx = labelX();

        String value = active ? s.editBuffer : s.getValue.get();
        if (value == null) value = "";
        float maxW = (x1 - x0) * 0.40f;
        String shown = elide(false, 13f, value.isEmpty() ? "click to edit" : value, maxW);
        float tw = measure(false, 13f, shown);
        float px0 = x1 - padX - tw - 16f * S, py0 = y0 + 5f * S, px1 = x1 - padX, py1 = y1 - 5f * S;
        text(false, fs, x0 + lx, (y0 + y1 - fh(fs)) * 0.5f, elide(false, fs, s.name, px0 - x0 - lx - 4f * S),
             INK_MID, c.a, SET_TEXT_SHADOW);
        fill(px0, py0, px1, py1, 0xFFFFFF, (active ? 0.12f : 0.05f + 0.04f * h) * c.a, (py1 - py0) * 0.5f);
        text(false, 13f, px0 + 8f * S, (py0 + py1 - fh(13f)) * 0.5f, shown,
             value.isEmpty() ? INK_LO : INK, c.a, false);

        if (hov && (c.lmb || c.rmb)) {
            if (active) commitEdit();
            else { gStrEdit = s; s.editing = true; s.editBuffer = s.getValue.get() == null ? "" : s.getValue.get(); }
        }
    }

    private void drawKeybindRow(Ctx c, ModuleEntry mod, float x0, float y0, float x1, float y1) {
        String key = "k" + mod.name;
        boolean hov = c.live && over(x0, y0, x1, y1);
        float h = hoverOf(key, hov);
        fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c.a, 7f * S);
        if (hov && c.lmb) gBinding = mod;

        float fs = 14.5f;
        float padX = 12f * S;
        float lx = labelX();
        text(false, fs, x0 + lx, (y0 + y1 - fh(fs)) * 0.5f, "Keybind", INK_MID, c.a, SET_TEXT_SHADOW);

        boolean waiting = gBinding == mod;
        String name = waiting ? "press a key..." : KeybindManager.getKeyName(mod.keybind);
        float tw = measure(true, fs, name);
        float px0 = x1 - padX - tw - 16f * S, py0 = y0 + 5f * S, px1 = x1 - padX, py1 = y1 - 5f * S;
        if (waiting) fill(px0, py0, px1, py1, accent, 0.22f * c.a, (py1 - py0) * 0.5f);
        else         fill(px0, py0, px1, py1, 0xFFFFFF, (0.05f + 0.04f * h) * c.a, (py1 - py0) * 0.5f);
        text(true, fs, px0 + 8f * S, (py0 + py1 - fh(fs)) * 0.5f, name, waiting ? accent : INK, c.a, SET_TEXT_SHADOW);
    }

    private void drawSetting(Ctx c, Object s, float x0, float y0, float x1, float y1) {
        if (s instanceof CheckEntry e)        drawBoolRow(c, e, x0, y0, x1, y1);
        else if (s instanceof SliderEntry e)  drawNumberRow(c, e, x0, y0, x1, y1);
        else if (s instanceof SettingEntry e) drawEnumRow(c, e, x0, y0, x1, y1);
        else if (s instanceof TextEntry e)    drawStringRow(c, e, x0, y0, x1, y1);
    }

    // =========================================================================
    // Module cards
    // =========================================================================
    private float cardHeaderHeight() { return 40f * S; }

    private float cardBodyHeight(ModuleEntry m) {
        float h = 0f;
        for (Object s : m.rows()) h += settingHeight(s);
        h += rowH();                  // keybind row (every haruaddon module can bind)
        if (h > 0f) h += 8f * S;      // bottom breathing room
        return h;
    }

    private float cardHeight(ModuleEntry m) {
        return cardHeaderHeight() + cardBodyHeight(m) * easeOutBack(clamp01(m.cAnim));
    }

    /** Thumbtack glyph (stands in for the icon font's "j"). */
    private void drawPinGlyph(float x, float y, float sz, int rgb, float a) {
        float cx = x + sz * 0.5f;
        fill(cx - sz * 0.26f, y + sz * 0.08f, cx + sz * 0.26f, y + sz * 0.42f, rgb, a, sz * 0.10f);
        fill(cx - sz * 0.40f, y + sz * 0.42f, cx + sz * 0.40f, y + sz * 0.54f, rgb, a, sz * 0.06f);
        line(cx, y + sz * 0.54f, cx, y + sz * 0.95f, Math.max(hair(), sz * 0.09f), rgb, a);
    }

    private void drawCard(Ctx c, ModuleEntry mod, float bx0, float by0, float bx1, float by1, String casedName) {
        float headH = cardHeaderHeight();
        float hy1 = by0 + headH;
        float en = easeOutCubic(clamp01(mod.enableAnim));

        String key = "card" + mod.name;
        boolean hovHead = c.live && over(bx0, by0, bx1, hy1);
        float h = hoverOf(key, hovHead);
        float cardRound = 6f * S;

        // Hover darkens the card without changing its geometry.
        fill(bx0, by0, bx1, by1, 0x000000, 0.16f * SET_OPACITY * c.a, cardRound);
        if (h > 0.004f) fill(bx0, by0, bx1, by1, 0x000000, 0.10f * h * c.a, cardRound);

        // Pin glyph: revealed by hovering anywhere on the card (latched while pinned).
        boolean pinned = PINNED.contains(mod.name);
        boolean hovCard = c.live && over(bx0, by0, bx1, by1);
        float pinShowTarget = (pinned || hovCard) ? 1f : 0f;
        mod.guiPinShow = chase(mod.guiPinShow, pinShowTarget, pinShowTarget > 0.5f ? 15f : 10f);
        mod.guiPinAnim = chase(mod.guiPinAnim, pinned ? 1f : 0f, pinned ? 17f : 13f);

        float pinS = 14f * S;
        float pinHome = bx1 - 12f * S - pinS;
        float pinShow = easeOutCubic(mod.guiPinShow);
        float pinX = pinHome + (1f - pinShow) * 10f * S;
        float prx0 = pinHome - 4f * S, prx1 = pinHome + pinS + 4f * S;
        boolean pinClicked = hovHead && c.lmb && over(prx0, by0, prx1, hy1);

        if (hovHead) {
            if (pinClicked) {
                if (pinned) PINNED.remove(mod.name); else PINNED.add(mod.name);
            } else if (c.lmb) {
                mod.toggle.run();
                ModConfig.save();
            }
            if (c.rmb) mod.expanded = !mod.expanded;
        }

        // Enabled names switch to the current accent.
        float nameSize = 15f;
        float nameX = bx0 + 12f * S;
        String mode = modeOf(mod);
        boolean hasDesc = !mode.isEmpty();
        float nameY = hasDesc ? by0 + 6f * S : by0 + (headH - fh(nameSize)) * 0.5f;
        int nameCol = en > 0.5f ? accent : 0xFFFFFF;
        float nameMax = (pinHome - 18f * S - 8f * S) - nameX;
        String shownName = elide(true, nameSize, casedName, nameMax);
        text(true, nameSize, nameX, nameY, shownName, nameCol, c.a, SET_TEXT_SHADOW);

        // The first enum value doubles as the module's mode label (under the name,
        // in the description slot — haruaddon modules carry no descriptions).
        if (hasDesc) {
            float ds = 11.5f;
            float descMaxW = (bx1 - 12f * S - pinS - 16f * S - 18f * S) - nameX;
            text(false, ds, nameX, nameY + fh(nameSize) + 2.5f * S, elide(false, ds, mode, descMaxW),
                 K_TEXT_LO, 0.9f * c.a, false);
        }

        // Chevron (settings affordance) at the right, before the pin.
        boolean hasBody = cardBodyHeight(mod) > 0.5f;
        if (hasBody)
            chevron(pinHome - 18f * S, by0 + headH * 0.5f, easeOutCubic(mod.cAnim), K_TEXT_LO, (0.6f + 0.4f * h) * c.a);

        if (mod.guiPinShow > 0.004f) {
            float pinHover = hoverOf(key + "pin", c.live && over(prx0, by0, prx1, hy1));
            float pa = easeOutCubic(mod.guiPinAnim);
            float pinA = pinShow * (0.42f + 0.30f * pinHover + 0.28f * pa) * c.a;
            if (pinA > 0.01f) {
                float lift = pa * 1.5f * S;
                drawPinGlyph(pinX, by0 + (headH - pinS) * 0.5f - lift, pinS, mix(K_TEXT_LO, accent, pa), pinA);
            }
        }

        if (mod.cAnim <= 0.002f || !hasBody) return;

        float openT = clamp01(mod.cAnim);
        float bodyH = cardBodyHeight(mod) * easeOutBack(openT);
        float contentA = clamp01(openT * 2.2f);
        float drop = (1f - easeOutCubic(clamp01(openT * 1.5f))) * 7f * S;
        float bdy0 = hy1, bdy1 = hy1 + bodyH;
        fill(bx0, bdy0, bx1, bdy1, 0x000000, 0.22f * SET_OPACITY * c.a * contentA, cardRound, false, true);
        line(bx0 + 10f * S, bdy0, bx1 - 10f * S, bdy0, hair(), 0xFFFFFF, 0.05f * c.a * contentA);

        Ctx bc = c.copy();
        bc.a = c.a * contentA;
        if (openT < 0.85f) { bc.live = false; bc.lmb = false; bc.rmb = false; }

        pushClip(bx0, bdy0, bx1, bdy1);
        float y = bdy0 + 4f * S + drop;
        float inset = 8f * S;
        for (Object s : mod.rows()) {
            float sh = settingHeight(s);
            if (y < bdy1 && y + sh > bdy0) drawSetting(bc, s, bx0 + inset, y, bx1 - inset, y + sh);
            y += sh;
        }
        if (y < bdy1) drawKeybindRow(bc, mod, bx0 + inset, y, bx1 - inset, y + rowH());
        popClip();
    }

    // =========================================================================
    // Panel chrome: shell, rail items, search text
    // =========================================================================
    private void drawPanelShell(Ctx c, float px0, float py0, float px1, float py1, float railX1) {
        if (c.a <= 0.004f) return;
        float r = round();
        if (SET_SHADOW && SET_SHADOW_STRENGTH > 0.001f)
            shadowRect(px0, py0, px1, py1, r, 20f * S, 0.55f * SET_SHADOW_STRENGTH * c.a * 0.85f);
        fill(px0, py0, px1, py1, K_PANEL, 0.985f * SET_OPACITY * c.a, r);
        stroke(px0, py0, px1, py1, 0xFFFFFF, 0.055f * c.a, r);
        // Sidebar separator: a single 1px line where the rail ends.
        line(railX1, py0 + r * 0.5f, railX1, py1 - r * 0.5f, hair(), 0xFFFFFF, 0.05f * c.a);
    }

    private float drawRailItem(Ctx c, float x0, float y0, float x1, float y1, String label,
                               boolean active, String key, float labelScale) {
        boolean hov = c.live && over(x0, y0, x1, y1);
        float h = hoverOf(key, hov);
        if (h > 0.004f && !active) fill(x0, y0, x1, y1, 0xFFFFFF, 0.04f * h * c.a, 7f * S);
        if (active)                fill(x0, y0, x1, y1, 0xFFFFFF, 0.055f * c.a, 7f * S);

        float tx = x0 + 14f * S + 2f * h * S;
        int tc = active ? accent : K_TEXT_MID;
        float ta = active ? 1f : 0.72f + 0.28f * h;
        textScaled(active, labelScale, tx, (y0 + y1 - 7f * labelScale) * 0.5f, label, tc, c.a * ta, SET_TEXT_SHADOW);
        return h;
    }

    private void feedSearchChar(int ch) {
        if (!wantsSearchKeys()) return;
        if (ch == 0x08) {
            if (gSearch.isEmpty()) return;
            int cut = gSearch.offsetByCodePoints(gSearch.length(), -1);
            gSearch = gSearch.substring(0, cut);
        } else if (ch >= 0x20 && ch != 0x7F) {
            if (gSearch.codePointCount(0, gSearch.length()) >= 48) return;
            gSearch = gSearch + new String(Character.toChars(ch));
            gSearchReveal.add(new float[] { 0f });
        }
    }

    private boolean wantsSearchKeys() { return gBinding == null && gStrEdit == null; }

    private void drawSearchText(Ctx c, float cx0, float cy0, float cx1, float cy1) {
        String q = gSearch;
        float fs = 18f;
        int len = q.codePointCount(0, q.length());

        // Empty query: a centered hint, same slot the typed query occupies.
        if (len == 0) {
            String hint = "Type anything to search...";
            float hw = measure(false, fs, hint);
            text(false, fs, (cx0 + cx1) * 0.5f - hw * 0.5f, cy0 + 2f * S, hint, K_TEXT_LO, 0.85f * c.a, false);
            return;
        }

        while (gSearchReveal.size() < len) gSearchReveal.add(new float[] { 1f });
        while (gSearchReveal.size() > len) gSearchReveal.remove(gSearchReveal.size() - 1);

        float totalW = measure(false, fs, q);
        // Ease the anchor instead of moving the text abruptly after each character.
        float targetX = (cx0 + cx1) * 0.5f - totalW * 0.5f;
        if (sAnchorX < 0f) sAnchorX = targetX;
        sAnchorX += (targetX - sAnchorX) * clamp01(dt * 12f);
        if (Math.abs(targetX - sAnchorX) < 0.25f * S) sAnchorX = targetX;

        float textY = cy0 + 2f * S;
        float revealSpeed = clamp01(dt * 9f);
        float x = sAnchorX;

        pushClip(cx0, cy0 - 4f * S, cx1, cy0 + fh(fs) + 8f * S);
        int i = 0;
        for (int off = 0; off < q.length(); ) {
            int cp = q.codePointAt(off);
            String glyph = new String(Character.toChars(cp));
            off += Character.charCount(cp);
            float[] r = gSearchReveal.get(i++);
            r[0] += (1f - r[0]) * revealSpeed;
            if (r[0] > 0.996f) r[0] = 1f;
            float e = easeOutBack(r[0]);
            float w = measure(false, fs, glyph);
            // Each code point rises into place.
            text(false, fs, x, textY + (1f - e) * 4f * S, glyph, 0xFFFFFF, clamp01(e) * c.a, SET_TEXT_SHADOW);
            x += w;
        }
        popClip();

        // Caret immediately follows the rendered code points.
        float caretA = (float) ((Math.sin(System.currentTimeMillis() / 150.0) + 1.0) * 0.5);
        fill(x + 3f * S, textY - hair(), x + 4.5f * S, textY + fh(fs) + hair(), 0xFFFFFF, (0.25f + 0.75f * caretA) * c.a, hair());
    }

    // =========================================================================
    // Settings tab: ClickGUI style options (drawSettingsBody)
    // =========================================================================
    private static String pct(int v) { return v + "%"; }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return 0;
    }

    private void buildStyleRows() {
        styleRows.add("Menu");
        styleRows.add(setting("Layout", GuiStyle.LAYOUTS, () -> GuiStyle.LAYOUTS[GuiStyle.INSTANCE.layout],
                v -> { GuiStyle.INSTANCE.layout = indexOf(GuiStyle.LAYOUTS, v); GuiStyle.save(); }));
        styleRows.add(setting("Columns Style", GuiStyle.COLUMN_STYLES, () -> GuiStyle.COLUMN_STYLES[GuiStyle.INSTANCE.columnsStyle],
                v -> { GuiStyle.INSTANCE.columnsStyle = indexOf(GuiStyle.COLUMN_STYLES, v); GuiStyle.save(); }));

        styleRows.add("Appearance");
        styleRows.add(setting("Theme", GuiStyle.THEMES, () -> GuiStyle.THEMES[GuiStyle.INSTANCE.theme],
                v -> { GuiStyle.INSTANCE.theme = indexOf(GuiStyle.THEMES, v); GuiStyle.save(); }));
        styleRows.add(setting("Font", GuiStyle.FONTS, () -> GuiStyle.FONTS[GuiStyle.INSTANCE.font],
                v -> { GuiStyle.INSTANCE.font = indexOf(GuiStyle.FONTS, v); GuiStyle.save(); }));
        styleRows.add(check("Bold Titles", () -> GuiStyle.INSTANCE.boldTitles,
                v -> { GuiStyle.INSTANCE.boldTitles = v; GuiStyle.save(); }));
        styleRows.add(check("Text Shadow", () -> GuiStyle.INSTANCE.textShadow,
                v -> { GuiStyle.INSTANCE.textShadow = v; GuiStyle.save(); }));
        styleRows.add(slider("Color Speed", 1, 100, () -> GuiStyle.INSTANCE.colorSpeed,
                v -> { GuiStyle.INSTANCE.colorSpeed = v; GuiStyle.save(); }).fmt(v -> String.format("%.1f", v / 10f)));

        styleRows.add("Window");
        styleRows.add(slider("UI Scale", 60, 160, () -> GuiStyle.INSTANCE.uiScale,
                v -> { GuiStyle.INSTANCE.uiScale = v; GuiStyle.save(); }).fmt(ClickGui::pct));
        styleRows.add(slider("Rounding", 0, 26, () -> GuiStyle.INSTANCE.rounding,
                v -> { GuiStyle.INSTANCE.rounding = v; GuiStyle.save(); }));
        styleRows.add(slider("Row Height", 26, 44, () -> GuiStyle.INSTANCE.rowHeight,
                v -> { GuiStyle.INSTANCE.rowHeight = v; GuiStyle.save(); }));
        styleRows.add(slider("Opacity", 35, 100, () -> GuiStyle.INSTANCE.opacity,
                v -> { GuiStyle.INSTANCE.opacity = v; GuiStyle.save(); }).fmt(ClickGui::pct));
        styleRows.add(slider("Glow", 0, 150, () -> GuiStyle.INSTANCE.glow,
                v -> { GuiStyle.INSTANCE.glow = v; GuiStyle.save(); }).fmt(ClickGui::pct));
        styleRows.add(check("Shadow", () -> GuiStyle.INSTANCE.shadow,
                v -> { GuiStyle.INSTANCE.shadow = v; GuiStyle.save(); }));
        styleRows.add(slider("Shadow Strength", 0, 200, () -> GuiStyle.INSTANCE.shadowStrength,
                v -> { GuiStyle.INSTANCE.shadowStrength = v; GuiStyle.save(); }).fmt(ClickGui::pct));

        styleRows.add("Animation");
        styleRows.add(setting("Animation", GuiStyle.ANIMATIONS, () -> GuiStyle.ANIMATIONS[GuiStyle.INSTANCE.animation],
                v -> { GuiStyle.INSTANCE.animation = indexOf(GuiStyle.ANIMATIONS, v); GuiStyle.save(); }));
        styleRows.add(slider("Ease Speed", 3, 30, () -> GuiStyle.INSTANCE.easeSpeed,
                v -> { GuiStyle.INSTANCE.easeSpeed = v; GuiStyle.save(); }));
        styleRows.add(check("Background Blur", () -> GuiStyle.INSTANCE.blur,
                v -> { GuiStyle.INSTANCE.blur = v; GuiStyle.save(); }));
        styleRows.add(slider("Backdrop Dim", 0, 100, () -> GuiStyle.INSTANCE.dim,
                v -> { GuiStyle.INSTANCE.dim = v; GuiStyle.save(); }).fmt(ClickGui::pct));
    }

    private void drawStyleBody(Ctx c, Ctx cc, float cx0, float cy0, float cx1, float cy1, float wheel, float contentSlide) {
        tickRows(styleRows, true);
        float viewH = cy1 - cy0;
        float maxScroll = Math.max(0f, styleBodyH - viewH);
        if (c.live && over(cx0, cy0, cx1, cy1) && wheel != 0f) gScrollTarget -= wheel * 60f * S;
        gScrollTarget = clamp(gScrollTarget, 0f, maxScroll);
        gScroll += (gScrollTarget - gScroll) * clamp01(dt * 14f);

        float y = cy0 - gScroll + contentSlide;
        float top = y;
        for (Object o : styleRows) {
            if (o instanceof String h) {
                y += (y == top ? 2f : 12f) * S;
                text(true, 12.5f, cx0 + 12f * S, y, h.toUpperCase(), K_TEXT_LO, cc.a, false);
                y += fh(12.5f) + 8f * S;
                continue;
            }
            float sh = settingHeight(o);
            if (y + sh > cy0 && y < cy1) drawSetting(cc, o, cx0, y, cx1, y + sh);
            y += sh;
        }

        // Reset-to-defaults pill (drawResetPill)
        y += 12f * S;
        float pw = 140f * S, ph = 24f * S;
        float bx = cx0 + 12f * S;
        boolean hov = cc.live && over(bx, y, bx + pw, y + ph);
        float h = hoverOf("stylereset", hov);
        fill(bx, y, bx + pw, y + ph, 0x1E212A, 0.85f * cc.a, 4f * S);
        if (h > 0.004f) fill(bx, y, bx + pw, y + ph, 0xFFFFFF, 0.05f * h * cc.a, 4f * S);
        stroke(bx, y, bx + pw, y + ph, 0xFFFFFF, (0.08f + 0.14f * h) * cc.a, 4f * S);
        String label = "Reset to defaults";
        text(false, 12f, bx + (pw - measure(false, 12f, label)) * 0.5f, y + (ph - fh(12f)) * 0.5f, label,
             hov ? INK : INK_LO, cc.a, false);
        if (hov && cc.lmb) { GuiStyle.reset(); fontStyles.clear(); }
        y += ph + 8f * S;
        styleBodyH = y - top;

        if (maxScroll > 1f) {
            float trackX = cx1 + 3f * S;
            float thumbH = Math.max(28f * S, viewH * viewH / Math.max(viewH, styleBodyH));
            float thumbY = cy0 + (viewH - thumbH) * (gScroll / maxScroll);
            fill(trackX, cy0, trackX + 3f * S, cy1, 0xFFFFFF, 0.04f * c.a, 1.5f * S);
            fill(trackX, thumbY, trackX + 3f * S, thumbY + thumbH, accent, 0.55f * c.a, 1.5f * S);
        }
    }

    // =========================================================================
    // OnRender
    // =========================================================================
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        if (this.minecraft.level == null) this.extractPanorama(g, a);
        if (nativeMode) { if (nBlur) this.extractBlurredBackground(g); return; }
        if (SET_BLUR && lastAlpha > 0.05f) this.extractBlurredBackground(g);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (nativeMode) { nativeRender(g); return; }
        G = g;
        long now = System.nanoTime();
        dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;

        syncStyle();
        boolean on = !closing;
        boolean bloomAnim = SET_ANIM == 1;
        float openRate = Math.max(6f, SET_EASE_SPEED * 0.6f);
        float base = clamp01(dt * openRate);
        float step = on ? base : Math.min(1f, base * (bloomAnim ? 1.15f : 2.4f));
        gOpen += ((on ? 1f : 0f) - gOpen) * step;
        gOpen = clamp01(gOpen);
        if (!on && gOpen < 0.004f) {
            gOpen = 0f; lastAlpha = 0f;
            if (!closeQueued) { closeQueued = true; this.minecraft.execute(super::onClose); }
            return;
        }
        if (on && gOpen > 0.996f) gOpen = 1f;

        float gEase = SET_ANIM == 2 ? (on ? 1f : gOpen) : easeOutBack(gOpen);   // Cascade + Bloom: springy
        // Fade and zoom share progress; only zoom uses the overshooting curve.
        float alpha = clamp01(gOpen <= 0f ? 0f : easeOutCubic(gOpen));
        lastAlpha = alpha;

        boolean clickL = pendL, clickR = pendR;
        pendL = pendR = false;
        mouseDown = downL || clickL;
        float wheel = (float) wheelAcc;
        wheelAcc = 0;

        // Backdrop dim (outside the UI transform).
        ga = 1f;
        g.fill(0, 0, this.width, this.height, col(0x020304, SET_DIM * alpha));

        // Saved positions and widget layout always use the unzoomed panel.
        S = SET_UI_SCALE * Math.min(0.5f, (this.width - 16f) / K_PANEL_W);
        float restW = K_PANEL_W * S;
        float restH = Math.min(K_PANEL_H * S, this.height - 20f);

        if (!gPlaced) {
            gPanelX = (this.width - restW) * 0.5f;
            gPanelY = (this.height - restH) * 0.5f;
            gPlaced = true;
        }
        // Keep the panel reachable after a resolution change.
        gPanelX = clamp(gPanelX, -restW * 0.35f, this.width - restW * 0.65f);
        gPanelY = clamp(gPanelY, 0f, Math.max(0f, this.height - K_HEAD_H * S));

        float slideEase = on ? gEase : easeOutCubic(gOpen);
        float slide = (1f - slideEase) * (SET_ANIM == 0 ? 48f : 12f) * S;
        float minZoom = bloomAnim ? 0.72f : 0.90f;
        float zoom;
        if (on) {
            float zoomEase = bloomAnim ? easeOutBack(gOpen) : easeOutCubic(gOpen);
            zoom = SET_ANIM == 2 ? 1f : clamp(minZoom + (1f - minZoom) * zoomEase, 0.75f, 1.06f);
        } else {
            zoom = (float) Math.pow(easeOutCubic(gOpen), 1.7);
        }
        float pivotX = gPanelX + restW * 0.5f, pivotY = gPanelY + restH * 0.5f;

        // guiMousePos(): screen -> logical through the UiTransform
        Window win = this.minecraft.getWindow();
        double rmx = this.minecraft.mouseHandler.getScaledXPos(win);
        double rmy = this.minecraft.mouseHandler.getScaledYPos(win);
        float inv = 1f / Math.max(0.01f, zoom);
        mx = (float) (pivotX + (rmx - pivotX) * inv);
        my = (float) (pivotY + (rmy - slide - pivotY) * inv);

        accent = themedColor();
        ga = alpha;   // UiDrawRange::finish(alpha)
        clips.clear();

        g.pose().pushMatrix();
        g.pose().translate(pivotX, pivotY + slide);
        g.pose().scale(zoom, zoom);
        g.pose().translate(-pivotX, -pivotY);

        Ctx c = new Ctx();
        c.a = 1f;
        c.live = on && alpha > 0.55f && gStrEdit == null;
        c.lmb = c.live && clickL;
        c.rmb = c.live && clickR;

        float px0 = gPanelX, py0 = gPanelY, px1 = gPanelX + restW, py1 = gPanelY + restH;
        float railW = K_RAIL_W * S;
        float rx0 = px0, ry0 = py0, rx1 = px0 + railW, ry1 = py1;

        drawPanelShell(c, px0, py0, px1, py1, rx1);

        float headH = K_HEAD_H * S;
        float hx0 = rx1, hy0 = py0, hx1 = px1, hy1 = py0 + headH;
        {
            if (c.live && !gDragging && clickL && over(hx0, hy0, hx1, hy1)) {
                gDragging = true;
                gDragDX = mx - gPanelX;
                gDragDY = my - gPanelY;
            }
            if (gDragging) {
                if (mouseDown) { gPanelX = mx - gDragDX; gPanelY = my - gDragDY; }
                else gDragging = false;
            }

            String title = gTab == 1 ? "Settings"
                    : gCategory < 0 || gCategory >= panels.size() ? "All" : panels.get(gCategory).title;
            float tsz = 21f;
            text(true, tsz, hx0 + K_PAD * S, hy0 + (headH - fh(tsz)) * 0.5f - hair(), title, K_TEXT_HI, c.a, SET_TEXT_SHADOW);
            line(hx0 + K_PAD * S, hy1, hx1 - K_PAD * S, hy1, hair(), 0xFFFFFF, 0.055f * c.a);
        }

        // --- rail ------------------------------------------------------------
        {
            // Brand block: name in white, version in the theme accent.
            float bs = 17f;
            text(true, bs, rx0 + 14f * S, ry0 + 18f * S, "haruaddon", K_TEXT_HI, c.a, SET_TEXT_SHADOW);
            float bw = measure(true, bs, "haruaddon");
            if (!VERSION.isEmpty()) {
                String ver = "v" + VERSION;
                float vx = rx0 + 14f * S + bw + 6f * S;
                if (vx + measure(false, 11f, ver) <= rx1 - 6f * S)
                    text(false, 11f, vx, ry0 + 18f * S + (fh(bs) - fh(11f)), ver, accent, c.a, false);
                else   // narrow rail: the version drops under the name instead of into the header
                    text(false, 11f, rx0 + 14f * S, ry0 + 18f * S + fh(bs) + 3f * S, ver, accent, c.a, false);
            }

            float itemH = 34f * S;
            float top = ry0 + headH + 6f * S;
            float ix = rx0 + 8f * S;
            float iw = rx1 - 8f * S;

            // Category titles share one size that fits the widest label.
            float gs = px();
            float railTs = ts(19f);
            float avail = (iw - ix) - 14f * S;
            float widest = rawW("Close", false);
            for (Panel p : panels) widest = Math.max(widest, rawW(p.title, false));
            widest = Math.max(widest, rawW("Settings", false));
            if (ttfFont()) railTs = Math.min(railTs, avail / Math.max(1f, widest));
            else while (railTs > 1f / gs && widest * railTs > avail) railTs -= 1f / gs;

            int railEntryCount = panels.size() + 1;
            for (int e = 0; e < railEntryCount; e++) {
                boolean isAll = e == 0;
                float r0 = top + e * itemH, r1 = top + (e + 1) * itemH;
                boolean active = gTab == 0 && (isAll ? gCategory < 0 : gCategory == e - 1);
                drawRailItem(c, ix, r0, iw, r1, isAll ? "All" : panels.get(e - 1).title, active, "rail" + e, railTs);
                if (c.live && c.lmb && over(ix, r0, iw, r1)) {
                    int newCat = isAll ? -1 : e - 1;
                    if (gTab != 0 || gCategory != newCat) { gTabFade = 0f; gScrollTarget = gScroll = 0f; }
                    gTab = 0;
                    gCategory = newCat;
                }
            }

            // Extras: the ClickGUI style settings.
            float extraTop = top + railEntryCount * itemH + 20f * S;
            line(ix + 6f * S, extraTop - 11f * S, iw - 6f * S, extraTop - 11f * S, hair(), 0xFFFFFF, 0.045f * c.a);
            drawRailItem(c, ix, extraTop, iw, extraTop + itemH, "Settings", gTab == 1, "railx0", railTs);
            if (c.live && c.lmb && over(ix, extraTop, iw, extraTop + itemH)) {
                if (gTab != 1) { gTabFade = 0f; gScrollTarget = gScroll = 0f; }
                gTab = 1;
            }

            float cl0 = ry1 - 42f * S, cl1 = ry1 - 12f * S;
            drawRailItem(c, ix, cl0, iw, cl1, "Close", false, "railclose", railTs);
            if (c.live && c.lmb && over(ix, cl0, iw, cl1)) onClose();
        }

        // --- content ---------------------------------------------------------
        gTabFade += (1f - gTabFade) * clamp01(dt * 11f);
        if (gTabFade > 0.996f) gTabFade = 1f;

        Ctx cc = c.copy();
        cc.a = c.a * gTabFade;
        float contentSlide = (1f - easeOutCubic(gTabFade)) * 16f * S;

        float cx0 = rx1 + K_PAD * S, cy0 = hy1 + K_PAD * S - 4f * S, cx1 = px1 - K_PAD * S, cy1 = py1 - K_PAD * S;

        pushClip(cx0 - 6f * S, cy0, cx1 + 6f * S, cy1);
        if (gTab == 1) {
            drawStyleBody(c, cc, cx0, cy0, cx1, cy1, wheel, contentSlide);
        } else {
            // Search line, always reserved at the top of the module list.
            float searchLineH = 18f * S + 14f * S;
            drawSearchText(c, cx0, cy0, cx1, cy0 + searchLineH);

            // Collect the modules for the active rail entry, honouring search.
            List<ModuleEntry> mods = new ArrayList<>();
            String query = gSearch.toLowerCase();
            List<ModuleEntry> pool = new ArrayList<>();
            if (gCategory < 0) for (Panel p : panels) pool.addAll(p.modules);
            else pool.addAll(panels.get(Math.max(0, Math.min(gCategory, panels.size() - 1))).modules);
            for (ModuleEntry m : pool) {
                boolean match = query.isEmpty() || m.name.toLowerCase().contains(query);
                m.searchAnim += ((match ? 1f : 0f) - m.searchAnim) * clamp01(dt * (match ? 14f : 17f));
                if (m.searchAnim < 0.002f) m.searchAnim = 0f;
                if (m.searchAnim > 0.998f) m.searchAnim = 1f;
                if (m.searchAnim > 0.004f) mods.add(m);
            }
            int matchCount = 0;
            for (ModuleEntry m : mods) if (m.searchAnim > 0.5f) matchCount++;
            mods.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
            // Pinned modules float to the top; stable keeps their relative order.
            mods.sort((a, b) -> Boolean.compare(PINNED.contains(b.name), PINNED.contains(a.name)));

            // Animations advance before measuring so reported and drawn heights match.
            for (ModuleEntry m : mods) tickAnims(m, m.expanded);

            float cardGap = 9f * S;
            final int kCols = 2;
            float cardW = (cx1 - cx0 - cardGap * (kCols - 1)) / kCols;
            int modCount = mods.size();
            int rowCount = (modCount + kCols - 1) / kCols;
            float[] slot = new float[modCount];
            for (int i = 0; i < modCount; i++) slot[i] = cardHeight(mods.get(i)) * easeOutCubic(mods.get(i).searchAnim);
            float total = 0f;
            for (int r = 0; r < rowCount; r++) {
                float rh = 0f;
                for (int k = 0; k < kCols && r * kCols + k < modCount; k++) rh = Math.max(rh, slot[r * kCols + k]);
                total += rh + cardGap;
            }
            total = Math.max(0f, total - cardGap);

            float viewH = cy1 - cy0 - searchLineH;
            float maxScroll = Math.max(0f, total - viewH);
            if (c.live && over(cx0, cy0, cx1, cy1) && wheel != 0f) gScrollTarget -= wheel * 60f * S;
            gScrollTarget = clamp(gScrollTarget, 0f, maxScroll);
            gScroll += (gScrollTarget - gScroll) * clamp01(dt * 14f);

            float y = cy0 - gScroll + contentSlide + searchLineH;
            for (int r = 0; r < rowCount; r++) {
                float rowH = 0f;
                for (int k = 0; k < kCols; k++) {
                    int idx = r * kCols + k;
                    if (idx >= modCount) break;
                    rowH = Math.max(rowH, slot[idx] + cardGap * easeOutCubic(mods.get(idx).searchAnim));
                }
                for (int k = 0; k < kCols; k++) {
                    int idx = r * kCols + k;
                    if (idx >= modCount) break;
                    ModuleEntry m = mods.get(idx);
                    float sa = easeOutCubic(m.searchAnim);
                    float ch = slot[idx];
                    float x = cx0 + k * (cardW + cardGap);
                    if (y + ch > cy0 - 4f && y < cy1 + 4f && ch > 1f) {
                        Ctx sc = cc.copy();
                        sc.a = cc.a * sa;
                        sc.live = cc.live && sa > 0.85f;   // no clicks on a card mid-exit
                        sc.lmb = sc.live && cc.lmb;
                        sc.rmb = sc.live && cc.rmb;
                        float sl = (1f - sa) * 26f * S;
                        pushClip(x - 6f * S, y, x + cardW + 6f * S, y + ch);
                        drawCard(sc, m, x + sl, y, x + cardW + sl, y + ch, m.name);
                        popClip();
                    }
                }
                y += rowH;
            }

            if (matchCount == 0) {
                String msg = !gSearch.isEmpty() ? "No modules match that search." : "This category is empty.";
                text(false, 14.5f, cx0 + hair() * 2, cy0 + 10f * S + searchLineH, msg, K_TEXT_LO, cc.a, false);
            }

            // Scrollbar, only while it has something to indicate.
            if (maxScroll > 1f) {
                float trackX = cx1 + 3f * S;
                float frac = viewH / Math.max(viewH, total);
                float thumbH = Math.max(28f * S, viewH * frac);
                float t = gScroll / maxScroll;
                float thumbY = cy0 + (viewH - thumbH) * t;
                fill(trackX, cy0, trackX + 3f * S, cy1, 0xFFFFFF, 0.04f * c.a, 1.5f * S);
                fill(trackX, thumbY, trackX + 3f * S, thumbY + thumbH, accent, 0.55f * c.a, 1.5f * S);
            }
        }
        popClip();

        // --- string editor modal ---------------------------------------------
        if (gStrEdit != null) {
            TextEntry ss = gStrEdit;
            float pw = 420f * S, ph = 140f * S;
            float mx0 = (this.width - pw) * 0.5f, my0 = (this.height - ph) * 0.5f;
            float mx1 = mx0 + pw, my1 = my0 + ph;

            fill(-this.width, -this.height, this.width * 2f, this.height * 2f, 0x000000, 0.45f, 0f);
            shadowRect(mx0, my0, mx1, my1, 14f * S, 30f * S, 0.9f * 0.95f);
            fill(mx0, my0, mx1, my1, K_PANEL, 0.99f, 14f * S);
            stroke(mx0, my0, mx1, my1, 0xFFFFFF, 0.12f, 14f * S);
            fill(mx0, my0, mx1, my0 + 3f * S, accent, 1f, 14f * S * 0.25f, true, false);

            text(true, 17f, mx0 + 20f * S, my0 + 18f * S, "Edit " + ss.name, K_TEXT_HI, 1f, true);

            float bx = mx0 + 20f * S, by = my0 + 56f * S;
            float bw = pw - 40f * S, bh = 34f * S;
            fill(bx, by, bx + bw, by + bh, 0xFFFFFF, 0.07f, 8f * S);
            stroke(bx, by, bx + bw, by + bh, accent, 0.5f, 8f * S);

            pushClip(bx + 2f * S, by, bx + bw - 2f * S, by + bh);
            float fs = 14.5f;
            String buf = ss.editBuffer;
            float bufW = measure(false, fs, buf);
            float tx = bx + 9f * S - Math.max(0f, bufW - (bw - 24f * S));
            float ty = by + (bh - fh(fs)) * 0.5f;
            text(false, fs, tx, ty, buf, K_TEXT_HI, 1f, false);
            if ((System.currentTimeMillis() / 530) % 2 == 0)
                fill(tx + bufW + hair(), ty - hair(), tx + bufW + 2f * hair(), ty + fh(fs) + hair(), K_TEXT_HI, 1f, 0f);
            popClip();

            text(false, 12.5f, mx0 + 20f * S, my1 - 26f * S, "Enter or Esc to close", K_TEXT_LO, 1f, false);
        }

        g.pose().popMatrix();
        ga = 1f;
    }

    // =========================================================================
    // Input — events are queued and consumed by the next frame, matching the
    // C++ immediate-mode flow (IsMouseClicked / IsMouseDown / MouseWheel).
    // =========================================================================
    private void commitEdit() {
        if (gStrEdit != null) {
            gStrEdit.setValue.accept(gStrEdit.editBuffer);
            gStrEdit.editing = false;
            gStrEdit = null;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (closing) return true;
        if (click.button() == hauraddon.util.Keys.MOUSE_LEFT) { pendL = true; downL = true; }
        else if (click.button() == hauraddon.util.Keys.MOUSE_RIGHT) pendR = true;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (click.button() == hauraddon.util.Keys.MOUSE_LEFT) downL = false;
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        wheelAcc += scrollY;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        int k = input.key();
        if (nativeMode) {
            nEvents.add(new int[] { NativeGui.EV_KEY, k });
            if (k == com.mojang.blaze3d.platform.InputConstants.KEY_V && input.hasControlDownWithQuirk()) {
                String clip = this.minecraft.keyboardHandler.getClipboard();
                if (clip != null)
                    clip.replace("\r", "").replace("\n", "").codePoints()
                        .forEach(cp -> nEvents.add(new int[] { NativeGui.EV_CHAR, cp }));
            }
            return true;
        }
        if (closing) return true;

        // Key capture for a keybind row; Escape clears the bind.
        if (gBinding != null) {
            gBinding.keybind = k == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE ? -1 : k;
            KeybindManager.setKey(gBinding.name, gBinding.keybind);
            ModConfig.save();
            gBinding = null;
            return true;
        }

        // String editor modal: Enter or Esc closes (the value is kept).
        if (gStrEdit != null) {
            if (k == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || k == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER || k == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
                commitEdit();
            } else if (k == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE) {
                String b = gStrEdit.editBuffer;
                if (!b.isEmpty()) gStrEdit.editBuffer = b.substring(0, b.offsetByCodePoints(b.length(), -1));
            } else if (k == com.mojang.blaze3d.platform.InputConstants.KEY_V && input.hasControlDownWithQuirk()) {
                String clip = this.minecraft.keyboardHandler.getClipboard();
                if (clip != null) gStrEdit.editBuffer += clip.replaceAll("[\\r\\n]", "");
            }
            return true;
        }

        if (k == com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE) {
            // EscapeClearsSearch: the first Escape empties the query.
            if (!gSearch.isEmpty()) { gSearch = ""; gSearchReveal.clear(); return true; }
            onClose();
            return true;
        }

        if (wantsSearchKeys()) {
            if (k == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE) { feedSearchChar(0x08); return true; }
            if (k == com.mojang.blaze3d.platform.InputConstants.KEY_V && input.hasControlDownWithQuirk()) {
                String clip = this.minecraft.keyboardHandler.getClipboard();
                if (clip != null) clip.codePoints().forEach(cp -> feedSearchChar(cp < 0x10000 ? cp : '?'));
                return true;
            }
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean charTyped(CharacterEvent input) {
        if (closing) return true;
        if (!input.isAllowedChatCharacter()) return false;
        if (nativeMode) {
            input.codepointAsString().codePoints().forEach(cp -> nEvents.add(new int[] { NativeGui.EV_CHAR, cp }));
            return true;
        }
        if (gStrEdit != null) { gStrEdit.editBuffer += input.codepointAsString(); return true; }
        if (wantsSearchKeys()) {
            input.codepointAsString().codePoints().forEach(this::feedSearchChar);
            return true;
        }
        return super.charTyped(input);
    }

    /** Closing plays the reverse animation; the screen is removed once it ends. */
    @Override
    public void onClose() {
        if (nativeMode) { nRequestClose = true; return; }
        if (closing) return;
        closing = true;
        commitEdit();
        gBinding = null;
        gDragging = false;
        gSlider = null;
    }

    @Override
    public void removed() {
        if (nativeMode) {
            try { int n = NativeGui.commit(); if (n > 0) applyActions(n); } catch (Throwable ignored) { }
            if (NativeGui.measurer == this) NativeGui.measurer = null;
        }
        commitEdit();
        ModConfig.save();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
