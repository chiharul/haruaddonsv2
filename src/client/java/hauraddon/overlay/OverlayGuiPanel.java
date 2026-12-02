package hauraddon.overlay;

import net.minecraft.network.chat.Component;
import hauraddon.gui.ClickGui;
import hauraddon.overlay.OverlayModuleConfig;

/**
 * Call {@link #buildPanel()} and add the returned object to
 * {@code ClickGui}'s panel list.
 *
 * Because ClickGui uses package-private inner classes we replicate only
 * the bits we need here and inject via the static helper below.
 *
 * Usage in ClickGui.buildPanels():
 * <pre>
 *   panels.add(OverlayGuiPanel.buildPanel(ACC_OVERLAY, 590, 20));
 * </pre>
 */
public class OverlayGuiPanel {

    /** Accent colour for the Overlay panel (teal). */
    public static final int ACC_OVERLAY = 0xFF00C8C8;

    /**
     * Injects the Overlay panel into an already-constructed ClickGui instance.
     * Call this at the end of ClickGui.buildPanels() after panels.add(misc).
     *
     * We need access to ClickGui's private Panel / ModuleEntry types.
     * The cleanest way without touching ClickGui.java is to extract a small
     * factory method here and have ClickGui call it.
     *
     * See the patched ClickGui.java diff at the bottom of this file.
     */
    public static Object[] buildEntries() {
        // Returns raw Object[] because ClickGui's inner types are package-private.
        // The actual wiring is done inside ClickGui.buildPanels() – see the diff below.
        return new Object[0];
    }

    // =========================================================================
    //  ClickGui.java diff
    //  Add these lines to buildPanels(), right before panels.add(misc):
    // =========================================================================
    /*
    --- a/hauraddon/gui/ClickGui.java
    +++ b/hauraddon/gui/ClickGui.java
    @@ import hauraddon.module.*;
    +import hauraddon.overlay.OverlayConfig_DungeonMap;
    +import hauraddon.overlay.OverlayConfig_StarMobESP;
    +import hauraddon.overlay.OverlayGuiPanel;
    +import hauraddon.overlay.OverlayModuleConfig;

     // at the end of buildPanels(), after panels.add(misc):

    +    // ── OVERLAY ──────────────────────────────────────────────────────────
    +    Panel overlay = new Panel("Overlay", OverlayGuiPanel.ACC_OVERLAY, 590, 20);
    +
    +    // StarMob ESP
    +    ModuleEntry sme = new ModuleEntry("StarMobESP",
    +        () -> { OverlayConfig_StarMobESP.enabled = !OverlayConfig_StarMobESP.enabled; OverlayModuleConfig.save(); },
    +        () -> OverlayConfig_StarMobESP.enabled);
    +    sme.checks.add(check("Bats",
    +        () -> OverlayConfig_StarMobESP.espBats,
    +        v  -> { OverlayConfig_StarMobESP.espBats = v; OverlayModuleConfig.save(); }));
    +    sme.checks.add(check("Fels",
    +        () -> OverlayConfig_StarMobESP.espFels,
    +        v  -> { OverlayConfig_StarMobESP.espFels = v; OverlayModuleConfig.save(); }));
    +    overlay.modules.add(sme);
    +
    +    // Dungeon Map
    +    ModuleEntry dm = new ModuleEntry("DungeonMap",
    +        () -> { OverlayConfig_DungeonMap.mapEnabled = !OverlayConfig_DungeonMap.mapEnabled; OverlayModuleConfig.save(); },
    +        () -> OverlayConfig_DungeonMap.mapEnabled);
    +    dm.checks.add(check("Hide In Boss",
    +        () -> OverlayConfig_DungeonMap.mapHideInBoss,
    +        v  -> { OverlayConfig_DungeonMap.mapHideInBoss = v; OverlayModuleConfig.save(); }));
    +    dm.checks.add(check("Extra Info",
    +        () -> OverlayConfig_DungeonMap.mapExtraInfo,
    +        v  -> { OverlayConfig_DungeonMap.mapExtraInfo = v; OverlayModuleConfig.save(); }));
    +    dm.checks.add(check("Cheater Map",
    +        () -> OverlayConfig_DungeonMap.showCheaterMap,
    +        v  -> { OverlayConfig_DungeonMap.showCheaterMap = v; OverlayModuleConfig.save(); }));
    +    dm.checks.add(check("Highlight Mimic",
    +        () -> OverlayConfig_DungeonMap.highlightMimic,
    +        v  -> { OverlayConfig_DungeonMap.highlightMimic = v; OverlayModuleConfig.save(); }));
    +    dm.settings.add(setting("Checkmarks", new String[]{"Checkmarks","Secrets","Name","Name+Secrets"},
    +        () -> new String[]{"Checkmarks","Secrets","Name","Name+Secrets"}[OverlayConfig_DungeonMap.checkmarkStyle],
    +        v  -> {
    +            int idx = 0;
    +            String[] opts = {"Checkmarks","Secrets","Name","Name+Secrets"};
    +            for (int i=0;i<opts.length;i++) if (opts[i].equals(v)) idx=i;
    +            OverlayConfig_DungeonMap.checkmarkStyle = idx;
    +            OverlayModuleConfig.save();
    +        }));
    +    dm.sliders.add(slider("Component Scale", 4, 15,
    +        () -> Math.round(OverlayConfig_DungeonMap.textScale * 10),
    +        v  -> { OverlayConfig_DungeonMap.textScale = v / 10f; OverlayModuleConfig.save(); }));
    +    dm.sliders.add(slider("Map Scale", 5, 30,
    +        () -> Math.round(OverlayConfig_DungeonMap.mapScale * 10),
    +        v  -> { OverlayConfig_DungeonMap.mapScale = v / 10f; OverlayModuleConfig.save(); }));
    +    overlay.modules.add(dm);
    +
    +    panels.add(overlay);
    */
}
