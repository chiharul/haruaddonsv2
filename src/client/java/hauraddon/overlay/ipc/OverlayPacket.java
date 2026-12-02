package hauraddon.overlay.ipc;

/**
 * All data the overlay needs, serialized to JSON and pushed through a
 * local TCP socket (localhost:47823) every tick.
 *
 * The in-game side writes this; the overlay process reads it.
 */
public class OverlayPacket {

    public OverlayConfig config = new OverlayConfig();
    public java.util.List<StarMobEntry> starMobs = new java.util.ArrayList<>();
    public MapState map = new MapState();
    /** True for per-frame ESP packets so the receiver merges mobs without clobbering the map. */
    public boolean espOnly = false;

    public static class OverlayConfig {
        // StarMobESP
        public boolean starMobEspEnabled     = false;
        public boolean espBats               = true;
        public boolean espFels               = false;
        public int     starMobColor          = 0xFFFFFF00;
        public int     batColor              = 0xFF00FF00;
        public int     felColor              = 0xFFFFAACC;

        // DungeonMap
        public boolean mapEnabled            = true;
        public boolean mapHideInBoss         = false;
        public boolean mapExtraInfo          = false;
        public int     checkmarkStyle        = 0;   // 0=checkmarks 1=secrets 2=name 3=name+secrets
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

        public float mapX = 0.01f;
        public float mapY = 0.01f;
        public float mapScale = 1.0f;
        public boolean vanillaMarker        = false;
        public boolean headBorderClassBased = false;
        public boolean playerNameClassBased = false;
        public int     playerNames          = 0;
        public int     mapPlayerHeadColor   = 0xFF000000;
    }

    public static class StarMobEntry {
        public int     entityId;
        public double  left;
        public double  top;
        public double  right;
        public double  bottom;
        public int     color;
        public String  label = "";
        public String  kind = "";
    }

    public static class MapState {
        public boolean inDungeon   = false;
        public boolean inBoss      = false;
        public int     floor       = 0;
        public int     screenWidth = 0;
        public int     screenHeight = 0;

        /** 11x11 room grid, row-major. */
        public TileEntry[] tiles   = new TileEntry[121];

        public java.util.List<PlayerHead> players = new java.util.ArrayList<>();

        public int     foundSecrets = 0;
        public int     totalSecrets = 0;
        public int     crypts       = 0;
        public int     deaths       = 0;
        public int     score        = 0;
        public boolean mimicKilled  = false;
        public boolean princeKilled = false;

        public int     roomSize      = 18;
        public int     connectorSize = 4;
        public int     startX        = 0;
        public int     startZ        = 0;
    }

    public static class TileEntry {
        public String  type;       // "room" | "door" | "unknown"
        public String  roomType;
        public String  state;
        public String  name = "";
        public int     color;
        public int     secrets;
        public int     foundSecrets;
        public boolean hasMimic;
        public boolean isDoor;
        public boolean isOpen;
        public String  doorType;
        public int     gridCol;
        public int     gridRow;
        public String  uniqueRoomKey = "";
    }

    public static class PlayerHead {
        public String  name;
        public float   mapX, mapZ;
        public float   yaw;
        public boolean isSelf;
        public int     skinColor = 0xFFFFAA80;
        public String  clazz;
        public String  playerUuid = "";
        public int[]   headPixels = new int[0];
    }
}
