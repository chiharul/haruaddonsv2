package hauraddon.overlay;

/**
 * Static config holders for StarMobESP overlay settings.
 *
 * These are written by {@link OverlayModuleConfig} (which reads from ModConfig)
 * and read by {@link OverlayDataCollector}.
 *
 * Having them as plain static fields keeps the reflection surface small
 * and makes GUI binding trivial.
 */
public final class OverlayConfig_StarMobESP {
    public static boolean enabled      = false;
    public static boolean espBats      = true;
    public static boolean espFels      = false;
    public static int     starMobColor = 0xFFFFFF00;
    public static int     batColor     = 0xFF00FF00;
    public static int     felColor     = 0xFFFFAACC;

    private OverlayConfig_StarMobESP() {}
}
