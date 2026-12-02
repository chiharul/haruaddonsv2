package hauraddon.module;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.OptionalInt;

public final class StalkTracer {
    private static final float BOX_ALPHA = 1.0f;
    private static final float FILL_ALPHA = 0.16f;
    private static final float BOX_PADDING = 0.05f;
    private static final float LINE_START_OFFSET = 0.25f;
    private static final float LINE_WIDTH = 2.5f;

    private static String trackedPlayerName;
    private static String colorHex = "FF5555";
    private static int colorRgb = 0xFF5555;

    private StalkTracer() {
    }

    public static void init() {
        // 26.2: world-space debug shapes go through the Gizmos API, collected right before vanilla draws gizmos
        LevelRenderEvents.BEFORE_GIZMOS.register(context -> render());
    }

    public static void setTrackedPlayer(String playerName) {
        trackedPlayerName = playerName == null ? null : playerName.trim();
    }

    public static void clearTrackedPlayer() {
        trackedPlayerName = null;
    }

    public static String getTrackedPlayerName() {
        return trackedPlayerName;
    }

    public static String getColorHex() {
        return colorHex;
    }

    public static boolean setColorHex(String value) {
        OptionalInt parsed = parseHexColor(value);
        if (parsed.isEmpty()) {
            return false;
        }

        colorRgb = parsed.getAsInt();
        colorHex = String.format(Locale.ROOT, "%06X", colorRgb);
        return true;
    }

    public static boolean isHexColor(String value) {
        return parseHexColor(value).isPresent();
    }

    private static OptionalInt parseHexColor(String value) {
        if (value == null) {
            return OptionalInt.empty();
        }

        String normalized = value.trim();
        if (normalized.startsWith("#")) {
            normalized = normalized.substring(1);
        } else if (normalized.regionMatches(true, 0, "0x", 0, 2)) {
            normalized = normalized.substring(2);
        }

        if (!normalized.matches("[0-9a-fA-F]{6}")) {
            return OptionalInt.empty();
        }

        try {
            return OptionalInt.of(Integer.parseInt(normalized, 16));
        } catch (NumberFormatException ignored) {
            return OptionalInt.empty();
        }
    }

    public static AbstractClientPlayer findTrackedPlayer() {
        if (trackedPlayerName == null || trackedPlayerName.isBlank()) {
            return null;
        }

        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            return null;
        }

        String query = trackedPlayerName.trim();
        AbstractClientPlayer prefixMatch = null;

        for (AbstractClientPlayer player : client.level.players()) {
            String name = player.getName().getString();
            if (name.equalsIgnoreCase(query)) {
                return player;
            }

            if (name.regionMatches(true, 0, query, 0, query.length())) {
                if (prefixMatch != null) {
                    return null;
                }
                prefixMatch = player;
            }
        }

        return prefixMatch;
    }

    private static void render() {
        AbstractClientPlayer target = findTrackedPlayer();
        if (target == null) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        Entity cameraEntity = client.getCameraEntity();
        if (cameraEntity == null) {
            return;
        }

        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 cameraPos = client.gameRenderer.mainCamera().position();

        // Interpolate the target box so it doesn't jitter between ticks
        Vec3 offset = target.getPosition(partialTick).subtract(target.position());
        AABB targetBox = target.getBoundingBox().move(offset).inflate(BOX_PADDING);
        Vec3 targetCenter = targetBox.getCenter();
        Vec3 lineStart = cameraPos.add(cameraEntity.getViewVector(partialTick).scale(LINE_START_OFFSET));

        int lineColor = ((int) (BOX_ALPHA * 255) << 24) | colorRgb;
        int fillColor = ((int) (FILL_ALPHA * 255) << 24) | colorRgb;

        Gizmos.cuboid(targetBox, GizmoStyle.strokeAndFill(lineColor, LINE_WIDTH, fillColor)).setAlwaysOnTop();
        Gizmos.line(lineStart, targetCenter, lineColor, LINE_WIDTH).setAlwaysOnTop();
    }
}
