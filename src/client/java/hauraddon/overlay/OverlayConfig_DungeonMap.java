package hauraddon.overlay;

/**
 * Static config holders for the DungeonMap overlay settings.
 */
public final class OverlayConfig_DungeonMap {
    public static boolean mapEnabled            = true;
    public static boolean mapHideInBoss         = false;
    public static boolean mapExtraInfo          = false;
    public static int     checkmarkStyle        = 0;
    public static float   textScale             = 1.0f;
    public static float   checkmarkScale        = 1.0f;
    public static float   playerHeadScale       = 1.0f;
    public static float   nameTagScale          = 0.6f;
    public static boolean centerCheckmark       = true;
    public static boolean hideUnknownCheckmark  = false;
    public static boolean limitRoomName         = true;
    public static boolean showCheaterMap        = false;
    public static boolean highlightMimic        = true;
    public static int     mapBackground         = 0x32FFFFFF;
    public static int     mapBorderColor        = 0xFFFFFFFF;
    public static int     mapBorderWidth        = 1;

    public static boolean vanillaMarker        = false;
    public static boolean headBorderClassBased = false;
    public static boolean playerNameClassBased = false;
    public static int     playerNames          = 0;
    public static int     mapPlayerHeadColor   = 0xFF000000;  // 0=Off 1=HoldingLeap 2=Always

    /** Screen-relative position and scale of the overlay window (0..1). */
    public static float   mapX                  = 0.01f;
    public static float   mapY                  = 0.01f;
    public static float   mapScale              = 1.0f;

    private OverlayConfig_DungeonMap() {}
}
