package hauraddon.overlay;

import hauraddon.overlay.ipc.OverlayIpcServer;
import hauraddon.overlay.ipc.OverlayPacket;
import hauraddon.overlay.ipc.OverlayPacket.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public class OverlayDataCollector {

    private static final double ESP_BOX_PADDING = 0.05;
    private static int tickCounter = 0;
    private static final int PUSH_INTERVAL = 2;

    // Star mob entity IDs detected from armor stand health bar name tags
    private static final Set<Integer> STAR_MOBS = new HashSet<>();
    // Armor stands we already checked so we don't re-process them
    private static final Set<Integer> CHECKED_ARMOR_STANDS = new HashSet<>();
    // Latest projected ESP boxes — written on render thread, read on sender thread.
    // AtomicReference: render thread never blocks, just swaps the reference.
    private static final AtomicReference<List<StarMobEntry>> LATEST_STAR_MOBS =
            new AtomicReference<>(java.util.Collections.emptyList());

    // Config/floor snapshot cached by the tick thread so the render thread never
    // does reflection or heap-allocates an OverlayConfig object every frame.
    private static volatile OverlayConfig CACHED_CONFIG   = new OverlayConfig();
    private static volatile int           CACHED_FLOOR    = 0;
    private static volatile int           CACHED_SCREEN_W = 0;
    private static volatile int           CACHED_SCREEN_H = 0;

    // Sentinel: last list actually sent, so the sender thread skips duplicate frames.
    private static volatile List<StarMobEntry> LAST_SENT = java.util.Collections.emptyList();

    // Signals the sender thread exactly once per rendered frame that produced new mobs.
    // Sender blocks on acquire() — zero CPU when idle, zero render-thread blocking.
    private static final java.util.concurrent.Semaphore ESP_SIGNAL =
            new java.util.concurrent.Semaphore(0);

    public static void init() {
        OverlayIpcServer.getInstance().start();

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, world) -> onWorldChange());

        // Render thread: project boxes, atomic swap, signal sender. Zero I/O.
        LevelRenderEvents.END_MAIN.register(OverlayDataCollector::renderStarMobEsp);

        // Sender thread: wakes exactly when the render thread produces new mobs.
        // All blocking I/O lives here — never on the render thread.
        Thread espSender = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    ESP_SIGNAL.acquire();           // blocks until render thread signals
                    // Do NOT drainPermits — forward every frame so ESP is smooth
                    OverlayConfig cfg = CACHED_CONFIG;
                    if (!cfg.starMobEspEnabled) continue;
                    List<StarMobEntry> mobs = LATEST_STAR_MOBS.get();
                    LAST_SENT = mobs;
                    OverlayPacket espPacket = new OverlayPacket();
                    espPacket.config  = cfg;
                    espPacket.espOnly = true;       // tells receiver to merge mobs without clobbering the map
                    espPacket.starMobs.addAll(mobs);
                    OverlayIpcServer.getInstance().push(espPacket);
                } catch (InterruptedException ex) {
                    break;
                } catch (Exception ignored) {}
            }
        }, "haruaddon-esp-sender");
        espSender.setDaemon(true);
        espSender.start();

        // Main packet tick: build and push the full overlay packet (map + config).
        // Also refreshes the cached config/floor/screen values used by the render thread.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Always refresh render-thread cache regardless of push interval
            CACHED_CONFIG   = overlayConfigSnapshot();
            CACHED_FLOOR    = currentFloor();
            CACHED_SCREEN_W = (client.getWindow() != null) ? client.getWindow().getWidth()  : 0;
            CACHED_SCREEN_H = (client.getWindow() != null) ? client.getWindow().getHeight() : 0;

            if (++tickCounter < PUSH_INTERVAL) return;
            tickCounter = 0;
            OverlayIpcServer.getInstance().push(buildPacket(client));
        });
    }

    /**
     * Called by MixinEntityTrackerPacket on EVERY EntityTrackerUpdateS2CPacket.
     * This is how we detect ✯ star mobs — NoammAddons names them via an armor-stand
     * health bar that contains "✯" and ends with "❤".
     */
    public static void onEntityTrackerUpdate(ClientboundSetEntityDataPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        if (!isInDungeon() || isInBoss()) return;

        Entity entity = mc.level.getEntity(packet.id());
        if (entity instanceof ArmorStand armorStand) {
            if (armorStand.getCustomName() == null) return;
            String name = armorStand.getCustomName().getString();
            // Star mob label format: "<name> ✯ <hp>❤"
            if (name.endsWith("❤") && name.contains("✯")) {
                checkStarMob(armorStand, name, mc);
            }
        } else if (entity instanceof Player player) {
            // Some special dungeon "players" are always star mobs
            String name = player.getName().getString();
            if (equalsOneOf(name, "Shadow Assassin", "Lost Adventurer", "Diamond Guy", "King Midas")) {
                STAR_MOBS.add(player.getId());
            }
        }
    }

    public static void onWorldChange() {
        STAR_MOBS.clear();
        CHECKED_ARMOR_STANDS.clear();
    }

    // ── Packet builder ────────────────────────────────────────────────────────
    private static OverlayPacket buildPacket(Minecraft mc) {
        OverlayPacket p = new OverlayPacket();
        fillConfig(p.config);
        fillMap(p, mc);
        // Do NOT add starMobs here — the dedicated ESP sender handles those
        // every game frame. Adding them in the tick packet would overwrite
        // fresh ESP data with potentially stale tick-rate data.
        return p;
    }

    private static void fillConfig(OverlayConfig cfg) {
        cfg.starMobEspEnabled    = OverlayConfig_StarMobESP.enabled;
        cfg.espBats              = OverlayConfig_StarMobESP.espBats;
        cfg.espFels              = OverlayConfig_StarMobESP.espFels;
        cfg.starMobColor         = OverlayConfig_StarMobESP.starMobColor;
        cfg.batColor             = OverlayConfig_StarMobESP.batColor;
        cfg.felColor             = OverlayConfig_StarMobESP.felColor;
        cfg.mapEnabled           = OverlayConfig_DungeonMap.mapEnabled;
        cfg.mapHideInBoss        = OverlayConfig_DungeonMap.mapHideInBoss;
        cfg.mapExtraInfo         = OverlayConfig_DungeonMap.mapExtraInfo;
        cfg.checkmarkStyle       = OverlayConfig_DungeonMap.checkmarkStyle;
        cfg.textScale            = OverlayConfig_DungeonMap.textScale;
        cfg.checkmarkScale       = OverlayConfig_DungeonMap.checkmarkScale;
        cfg.playerHeadScale      = OverlayConfig_DungeonMap.playerHeadScale;
        cfg.nameTagScale         = OverlayConfig_DungeonMap.nameTagScale;
        cfg.centerCheckmark      = OverlayConfig_DungeonMap.centerCheckmark;
        cfg.hideUnknownCheckmark = OverlayConfig_DungeonMap.hideUnknownCheckmark;
        cfg.limitRoomName        = OverlayConfig_DungeonMap.limitRoomName;
        cfg.showCheaterMap       = OverlayConfig_DungeonMap.showCheaterMap;
        cfg.highlightMimic       = OverlayConfig_DungeonMap.highlightMimic;
        cfg.mapBackground        = OverlayConfig_DungeonMap.mapBackground;
        cfg.mapBorderColor       = OverlayConfig_DungeonMap.mapBorderColor;
        cfg.mapBorderWidth       = OverlayConfig_DungeonMap.mapBorderWidth;
        cfg.mapX                 = OverlayConfig_DungeonMap.mapX;
        cfg.mapY                 = OverlayConfig_DungeonMap.mapY;
        cfg.mapScale             = OverlayConfig_DungeonMap.mapScale;
        cfg.vanillaMarker        = OverlayConfig_DungeonMap.vanillaMarker;
        cfg.headBorderClassBased = OverlayConfig_DungeonMap.headBorderClassBased;
        cfg.playerNameClassBased = OverlayConfig_DungeonMap.playerNameClassBased;
        cfg.playerNames          = OverlayConfig_DungeonMap.playerNames;
        cfg.mapPlayerHeadColor   = OverlayConfig_DungeonMap.mapPlayerHeadColor;
    }

    private static void fillMap(OverlayPacket p, Minecraft mc) {
        try {
            Class<?> locUtils = Class.forName("com.github.noamm9.utils.location.LocationUtils");
            boolean inDungeon = locUtils.getField("inDungeon").getBoolean(null);
            boolean inBoss    = locUtils.getField("inBoss").getBoolean(null);
            Object floorObj   = locUtils.getField("dungeonFloorNumber").get(null);

            p.map.inDungeon = inDungeon;
            p.map.inBoss    = inBoss;
            p.map.floor     = (floorObj == null) ? 0 : (int) floorObj;
            p.map.screenWidth  = mc.getWindow().getScreenWidth();
            p.map.screenHeight = mc.getWindow().getScreenHeight();

            if (!inDungeon) return;

            Class<?> dungeonInfoClass = Class.forName("com.github.noamm9.utils.dungeons.map.DungeonInfo");
            Object dungeonInfo = dungeonInfoClass.getField("INSTANCE").get(null);
            Object[] tiles     = (Object[]) dungeonInfoClass.getMethod("getDungeonList").invoke(dungeonInfo);
            p.map.totalSecrets = (int) dungeonInfoClass.getMethod("getSecretCount").invoke(dungeonInfo);

            Class<?> mapUtilsClass = Class.forName("com.github.noamm9.utils.dungeons.map.utils.MapUtils");
            Object mapUtils = mapUtilsClass.getField("INSTANCE").get(null);
            p.map.roomSize = (int) mapUtilsClass.getMethod("getMapRoomSize").invoke(mapUtils);

            Object startCorner = mapUtilsClass.getMethod("getStartCorner").invoke(mapUtils);
            if (startCorner != null) {
                Object f = startCorner.getClass().getMethod("getFirst").invoke(startCorner);
                Object s = startCorner.getClass().getMethod("getSecond").invoke(startCorner);
                p.map.startX = (f == null) ? 0 : (int) f;
                p.map.startZ = (s == null) ? 0 : (int) s;
            }

            Class<?> hmcpClass = Class.forName("com.github.noamm9.utils.dungeons.map.handlers.HotbarMapColorParser");
            Object hmcp = hmcpClass.getField("INSTANCE").get(null);
            int quarterRoom = (int) hmcpClass.getMethod("getQuarterRoom").invoke(hmcp);
            p.map.connectorSize = (quarterRoom <= 0) ? 4 : quarterRoom;

            p.map.tiles = new TileEntry[121];
            for (int i = 0; i < tiles.length && i < 121; i++) {
                p.map.tiles[i] = tileToEntry(tiles[i], i);
            }
            for (int i = 0; i < 121; i++) {
                if (p.map.tiles[i] == null) {
                    TileEntry t = new TileEntry();
                    t.type = "unknown"; t.state = "UNDISCOVERED";
                    t.gridCol = i % 11; t.gridRow = i / 11;
                    p.map.tiles[i] = t;
                }
            }

            Class<?> scoreClass = Class.forName("com.github.noamm9.utils.dungeons.map.handlers.ScoreCalculation");
            Object score = scoreClass.getField("INSTANCE").get(null);
            p.map.mimicKilled  = (boolean) scoreClass.getMethod("getMimicKilled").invoke(score);
            p.map.princeKilled = (boolean) scoreClass.getMethod("getPrinceKilled").invoke(score);
            p.map.deaths       = (int)     scoreClass.getMethod("getDeathCount").invoke(score);
            p.map.foundSecrets = (int)     scoreClass.getMethod("getFoundSecrets").invoke(score);
            p.map.crypts       = (int)     scoreClass.getMethod("getCryptsCount").invoke(score);
            p.map.score        = (int)     scoreClass.getMethod("getScore").invoke(score);

            Class<?> dlClass = Class.forName("com.github.noamm9.utils.dungeons.DungeonListener");
            Object dl = dlClass.getField("INSTANCE").get(null);
            java.util.List<?> teammates =
                    (java.util.List<?>) dlClass.getMethod("getDungeonTeammates").invoke(dl);
            for (Object teammate : teammates) {
                p.map.players.add(playerToEntry(teammate, mc));
            }

        } catch (Exception ignored) {}
    }

    // ── StarMob ESP (render thread) ───────────────────────────────────────────
    private static void renderStarMobEsp(LevelRenderContext context) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.gameRenderer == null) {
            LATEST_STAR_MOBS.set(java.util.Collections.emptyList());
            return;
        }

        OverlayConfig cfg = CACHED_CONFIG; // written by tick thread — no allocation here
        if (!cfg.starMobEspEnabled || !isInDungeon() || isInBoss()) {
            LATEST_STAR_MOBS.set(java.util.Collections.emptyList());
            return;
        }

        pruneTrackedEntities(mc);

        net.minecraft.client.Camera camera = mc.gameRenderer.mainCamera();
        Vec3 cameraPos = camera.position();
        int floor   = CACHED_FLOOR;
        int screenW = CACHED_SCREEN_W > 0 ? CACHED_SCREEN_W : mc.getWindow().getScreenWidth();
        int screenH = CACHED_SCREEN_H > 0 ? CACHED_SCREEN_H : mc.getWindow().getScreenHeight();

        // 26.2: the camera exposes its combined view-rotation * projection matrix
        // directly (camera-relative, same space as the boxes below).
        Matrix4f mvp = camera.getViewRotationProjectionMatrix(new Matrix4f());

        java.util.ArrayList<StarMobEntry> projected = new java.util.ArrayList<>();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == null || !entity.isAlive() || entity == mc.player) continue;

            int color = resolveStarMobColor(entity, cfg, floor, mc);
            if (color == 0) continue;

            AABB box = entity.getBoundingBox()
                    .inflate(ESP_BOX_PADDING)
                    .move(-cameraPos.x, -cameraPos.y, -cameraPos.z);

            StarMobEntry entry = projectBox(entity, box, mvp, screenW, screenH, color);
            if (entry == null) continue;
            entry.kind = classifyStarMob(entity);
            projected.add(entry);
        }

        // Atomic swap — zero blocking, zero I/O.
        // Release one permit so the sender thread wakes and pushes this frame's data.
        LATEST_STAR_MOBS.set(projected);
        ESP_SIGNAL.release();
    }

    /**
     * Project the 8 corners of an AABB to screen space and find a tight 2D
     * bounding rect, exactly like StalkTracer does for its box.
     */
    private static StarMobEntry projectBox(Entity entity, AABB box, Matrix4f mvp,
                                           int screenW, int screenH, int color) {
        // Project all 8 corners
        double[] xs = { box.minX, box.maxX };
        double[] ys = { box.minY, box.maxY };
        double[] zs = { box.minZ, box.maxZ };

        double minSx = Double.MAX_VALUE, maxSx = -Double.MAX_VALUE;
        double minSy = Double.MAX_VALUE, maxSy = -Double.MAX_VALUE;
        boolean anyVisible = false;

        for (double wx : xs) for (double wy : ys) for (double wz : zs) {
            ScreenPoint sp = projectPoint(wx, wy, wz, mvp, screenW, screenH);
            if (sp == null) continue;
            anyVisible = true;
            minSx = Math.min(minSx, sp.x);
            maxSx = Math.max(maxSx, sp.x);
            minSy = Math.min(minSy, sp.y);
            maxSy = Math.max(maxSy, sp.y);
        }

        if (!anyVisible) return null;

        double height = maxSy - minSy;
        if (height < 4.0) return null;

        // Clamp to screen + generous margin
        double left   = Math.max(-screenW,      minSx);
        double top    = Math.max(-screenH,       minSy);
        double right  = Math.min(screenW * 2.0, maxSx);
        double bottom = Math.min(screenH * 2.0, maxSy);
        if (right < 0 || left > screenW || bottom < 0 || top > screenH) return null;

        StarMobEntry e = new StarMobEntry();
        e.entityId = entity.getId();
        e.left   = left;
        e.top    = top;
        e.right  = right;
        e.bottom = bottom;
        e.color  = color;
        e.label  = "";
        return e;
    }

    private static ScreenPoint projectPoint(double x, double y, double z,
                                            Matrix4f mvp, int screenW, int screenH) {
        Vector4f clip = new Vector4f((float) x, (float) y, (float) z, 1.0f);
        mvp.transform(clip);
        if (clip.w <= 0.05f) return null;

        float ndcX = clip.x / clip.w;
        float ndcY = clip.y / clip.w;
        float ndcZ = clip.z / clip.w;
        if (ndcZ < -1.0f || ndcZ > 1.0f) return null;

        double sx = (ndcX * 0.5 + 0.5) * screenW;
        double sy = (1.0 - (ndcY * 0.5 + 0.5)) * screenH;
        return new ScreenPoint(sx, sy);
    }

    // ── Star mob detection helpers ────────────────────────────────────────────
    private static int resolveStarMobColor(Entity entity, OverlayConfig cfg, int floor, Minecraft mc) {
        if (STAR_MOBS.contains(entity.getId())) return cfg.starMobColor;
        return getEntityColor(entity, cfg, floor, mc);
    }

    private static int getEntityColor(Entity entity, OverlayConfig cfg, int floor, Minecraft mc) {
        if (entity instanceof Bat bat) {
            return (cfg.espBats && !bat.isInvisible() && !bat.isPassenger()) ? cfg.batColor : 0;
        }
        if (entity instanceof Enderman enderman) {
            return (cfg.espFels && "Dinnerbone".equals(enderman.getName().getString())) ? cfg.felColor : 0;
        }
        if (entity instanceof Player player) {
            String name = player.getName().getString();
            if (name == null || name.isBlank()) return 0;
            if (name.contains("Shadow Assassin")) return cfg.starMobColor;
            if (floor != 4) {
                return switch (name) {
                    case "Lost Adventurer" -> cfg.starMobColor;
                    case "Diamond Guy" -> {
                        String boots = player.getItemBySlot(EquipmentSlot.FEET)
                                .getHoverName().getString();
                        yield boots.contains("Perfect Boots") ? cfg.starMobColor : 0;
                    }
                    default -> 0;
                };
            }
        }
        return 0;
    }

    private static String classifyStarMob(Entity entity) {
        if (entity instanceof Bat) return "bat";
        if (entity instanceof Enderman e && "Dinnerbone".equals(e.getName().getString()))
            return "fel";
        return "star";
    }

    /**
     * Finds the actual mob entity that belongs to the given star armor stand.
     * NoammAddons offsets: normal mobs are 1 entity ID below the armor stand,
     * Withermancers are 3 below.
     */
    private static void checkStarMob(ArmorStand armorStand, String name, Minecraft mc) {
        if (!CHECKED_ARMOR_STANDS.add(armorStand.getId())) return;

        String stripped = stripFormatting(name).toUpperCase();
        int offset = stripped.contains("WITHERMANCER") ? 3 : 1;
        int id = armorStand.getId() - offset;

        if (mc.level == null) return;

        Entity mob = mc.level.getEntity(id);
        if (mob != null && !(mob instanceof ArmorStand) && !STAR_MOBS.contains(id)) {
            STAR_MOBS.add(id);
            return;
        }

        // Fallback: scan entities in the armor stand's bounding box
        for (Entity candidate : mc.level.getEntities(
                armorStand,
                armorStand.getBoundingBox().move(0.0, -1.0, 0.0),
                e -> !(e instanceof ArmorStand))) {
            if (STAR_MOBS.contains(candidate.getId())) continue;
            if (candidate instanceof Player player) {
                if (player.isInvisible()) continue;
                if (mc.player != null && player == mc.player) continue;
                if (player.getUUID().version() != 2) continue;
            } else if (candidate instanceof WitherBoss) {
                continue;
            }
            // If the entity wouldn't be highlighted by normal rules, it must be a star mob
            if (getEntityColor(candidate, new OverlayConfig(), 0, mc) == 0) {
                STAR_MOBS.add(candidate.getId());
                return;
            }
        }
    }

    private static void pruneTrackedEntities(Minecraft mc) {
        if (mc.level == null) return;
        STAR_MOBS.removeIf(id -> {
            Entity e = mc.level.getEntity(id);
            return e == null || !e.isAlive();
        });
        CHECKED_ARMOR_STANDS.removeIf(id -> {
            Entity e = mc.level.getEntity(id);
            return !(e instanceof ArmorStand) || !e.isAlive();
        });
    }

    // ── Tile / player helpers ─────────────────────────────────────────────────
    private static TileEntry tileToEntry(Object tile, int index) throws Exception {
        TileEntry t = new TileEntry();
        t.gridCol = index % 11;
        t.gridRow = index / 11;
        if (tile == null) { t.type = "unknown"; t.state = "UNDISCOVERED"; return t; }

        switch (tile.getClass().getSimpleName()) {
            case "Unknown" -> { t.type = "unknown"; t.state = "UNDISCOVERED"; }
            case "Room" -> {
                Class<?> cls = tile.getClass();
                t.type = "room";
                Object st = cls.getMethod("getState").invoke(tile);
                t.state = (st == null) ? "UNDISCOVERED" : st.toString();
                t.color = colorToArgb(cls.getMethod("getColor").invoke(tile));
                Object data = cls.getMethod("getData").invoke(tile);
                Class<?> dc = data.getClass();
                t.name     = (String) dc.getMethod("getName").invoke(data);
                t.roomType = dc.getMethod("getType").invoke(data).toString();
                t.secrets  = (int) dc.getMethod("getSecrets").invoke(data);
                Object ur  = cls.getMethod("getUniqueRoom").invoke(tile);
                if (ur != null) {
                    t.foundSecrets   = (int)     ur.getClass().getMethod("getFoundSecrets").invoke(ur);
                    t.hasMimic       = (boolean) ur.getClass().getMethod("getHasMimic").invoke(ur);
                    // Use identity hash as the unique room key — consistent within a session
                    t.uniqueRoomKey  = "ur@" + Integer.toHexString(System.identityHashCode(ur));
                }
            }
            case "Door" -> {
                Class<?> cls = tile.getClass();
                t.type = "door"; t.isDoor = true;
                Object st = cls.getMethod("getState").invoke(tile);
                t.state    = (st == null) ? "UNDISCOVERED" : st.toString();
                t.color    = colorToArgb(cls.getMethod("getColor").invoke(tile));
                Object dt  = cls.getMethod("getType").invoke(tile);
                t.doorType = (dt == null) ? "UNKNOWN" : dt.toString();
                t.isOpen   = (boolean) cls.getMethod("getOpened").invoke(tile);
            }
            default -> { t.type = "unknown"; t.state = "UNDISCOVERED"; }
        }
        return t;
    }

    private static PlayerHead playerToEntry(Object teammate, Minecraft mc) throws Exception {
        PlayerHead ph = new PlayerHead();
        Class<?> cls  = teammate.getClass();
        ph.name   = (String) cls.getMethod("getName").invoke(teammate);
        ph.mapX   = (float)  cls.getMethod("getMapX").invoke(teammate);
        ph.mapZ   = (float)  cls.getMethod("getMapZ").invoke(teammate);
        ph.yaw    = (float)  cls.getMethod("getYaw").invoke(teammate);
        ph.isSelf = mc.player != null && ph.name.equals(mc.player.getName().getString());

        // Try to get the live player entity to extract head pixels directly from the skin texture.
        // This works for both self and visible teammates without any network call.
        Object entity = null;
        try { entity = cls.getMethod("getEntity").invoke(teammate); } catch (Exception ignored) {}

        if (ph.isSelf && mc.player != null) {
            ph.playerUuid = mc.player.getStringUUID();
            ph.headPixels = extractHeadPixels(mc.player, mc);
        } else if (entity != null) {
            // Extract pixels from the teammate's loaded skin texture (no network needed)
            int[] pixels = extractHeadPixels(entity, mc);
            if (pixels.length >= 64) {
                ph.headPixels = pixels;
            }
            // Always capture UUID as fallback for Crafatar if skin texture isn't loaded yet
            try {
                java.util.UUID uuid = (java.util.UUID) entity.getClass().getMethod("getUuid").invoke(entity);
                if (uuid != null) ph.playerUuid = uuid.toString();
            } catch (Exception ignored) {}
        }

        Object clazz = cls.getMethod("getClazz").invoke(teammate);
        ph.clazz = (clazz == null) ? "UNKNOWN" : clazz.toString();
        ph.skinColor = 0xFFFFAA80;
        return ph;
    }

    private static int[] extractHeadPixels(Object player, Minecraft mc) {
        try {
            Object textures   = player.getClass().getMethod("getSkin").invoke(player);
            if (textures == null) return new int[0];
            Object textureId  = textures.getClass().getMethod("texture").invoke(textures);
            if (textureId == null) return new int[0];

            java.util.Optional<net.minecraft.server.packs.resources.Resource> res =
                    mc.getResourceManager().getResource((net.minecraft.resources.Identifier) textureId);
            if (res.isEmpty()) return new int[0];

            try (java.io.InputStream in = res.get().open()) {
                BufferedImage skin = ImageIO.read(in);
                if (skin == null) return new int[0];
                int scale  = Math.max(1, skin.getWidth() / 64);
                int[] pixels = new int[64];
                for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
                    int base = skin.getRGB((8 + x) * scale, (8 + y) * scale);
                    int hat  = skin.getRGB((40 + x) * scale, (8 + y) * scale);
                    pixels[y * 8 + x] = blendHeadPixel(base, hat);
                }
                return pixels;
            }
        } catch (Exception ignored) { return new int[0]; }
    }

    private static int blendHeadPixel(int base, int hat) {
        int hatA = (hat >>> 24) & 0xFF;
        if (hatA == 0) return base;
        float a = hatA / 255f;
        int r = Math.round(((base >>> 16 & 0xFF) * (1 - a)) + ((hat >>> 16 & 0xFF) * a));
        int g = Math.round(((base >>>  8 & 0xFF) * (1 - a)) + ((hat >>>  8 & 0xFF) * a));
        int b = Math.round(((base        & 0xFF) * (1 - a)) + ((hat        & 0xFF) * a));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ── Misc helpers ──────────────────────────────────────────────────────────
    private static OverlayConfig overlayConfigSnapshot() {
        OverlayConfig cfg = new OverlayConfig();
        fillConfig(cfg);
        return cfg;
    }

    private static int currentFloor() {
        try {
            Class<?> loc = Class.forName("com.github.noamm9.utils.location.LocationUtils");
            Object f = loc.getField("dungeonFloorNumber").get(null);
            return (f == null) ? 0 : (int) f;
        } catch (Exception ignored) { return 0; }
    }

    private static boolean isInDungeon() {
        try {
            return Class.forName("com.github.noamm9.utils.location.LocationUtils")
                    .getField("inDungeon").getBoolean(null);
        } catch (Exception ignored) { return false; }
    }

    private static boolean isInBoss() {
        try {
            return Class.forName("com.github.noamm9.utils.location.LocationUtils")
                    .getField("inBoss").getBoolean(null);
        } catch (Exception ignored) { return false; }
    }

    private static boolean equalsOneOf(String value, String... opts) {
        for (String o : opts) if (o.equals(value)) return true;
        return false;
    }

    private static String stripFormatting(String s) {
        return s == null ? "" : s.replaceAll("(?i)§[0-9A-FK-ORX]", "");
    }

    private static int colorToArgb(Object c) {
        if (c == null) return 0xFFAAAAAA;
        try {
            int r = (int) c.getClass().getMethod("getRed").invoke(c);
            int g = (int) c.getClass().getMethod("getGreen").invoke(c);
            int b = (int) c.getClass().getMethod("getBlue").invoke(c);
            int a = (int) c.getClass().getMethod("getAlpha").invoke(c);
            return (a << 24) | (r << 16) | (g << 8) | b;
        } catch (Exception e) { return 0xFFAAAAAA; }
    }

    private record ScreenPoint(double x, double y) {}
}