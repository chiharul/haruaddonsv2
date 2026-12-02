package hauraddon.util;

import net.minecraft.client.Minecraft;

/**
 * Utility for smooth Bezier-curve camera rotations.
 */
public class RotationUtils {

    /**
     * Holds a scheduled Bezier rotation that is ticked each client frame.
     * Call {@link #rotatePlayer} to start one, then call {@link #tick} every
     * client tick (e.g. from a ClientTickEvent mixin) so it progresses.
     */
    private static BezierRotation activeRotation = null;

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /**
     * Begins a smooth cubic Bezier rotation of the player camera.
     *
     * <p>The curve goes from the player's <em>current</em> pitch/yaw to the
     * supplied {@code targetPitch}/{@code targetYaw}.  Two control points are
     * generated automatically so the curve "eases in" from the current look
     * direction and "eases out" into the target.
     *
     * @param targetPitch  destination pitch in degrees  (clamped to ±90 by MC)
     * @param targetYaw    destination yaw   in degrees
     * @param speed        how many client ticks the animation lasts.
     *                     Lower  → faster rotation  (e.g. 5  ticks ≈ very fast).
     *                     Higher → slower  rotation  (e.g. 40 ticks ≈ very slow).
     *                     A value of 0 or less applies the rotation instantly.
     * @param onFinished   optional callback invoked when the rotation completes
     *                     (may be {@code null}).
     */
    public static void rotatePlayer(float targetPitch,
                                    float targetYaw,
                                    int speed,
                                    Runnable onFinished) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        float startPitch = mc.player.getXRot();
        float startYaw   = mc.player.getYRot();

        if (speed <= 0) {
            // Instant – no animation needed.
            applyRotation(mc, targetPitch, targetYaw);
            if (onFinished != null) onFinished.run();
            return;
        }

        // Build two Bezier control points.
        // CP1 is biased toward the start direction (ease-in).
        // CP2 is biased toward the target direction (ease-out).
        float cp1Pitch = startPitch  + (targetPitch - startPitch)  * 0.25f;
        float cp1Yaw   = startYaw    + (targetYaw   - startYaw)    * 0.25f;
        float cp2Pitch = targetPitch - (targetPitch - startPitch)  * 0.25f;
        float cp2Yaw   = targetYaw   - (targetYaw   - startYaw)    * 0.25f;

        activeRotation = new BezierRotation(
                startPitch, startYaw,
                cp1Pitch,   cp1Yaw,
                cp2Pitch,   cp2Yaw,
                targetPitch, targetYaw,
                speed,
                onFinished
        );
    }

    /**
     * Convenience overload without a completion callback.
     */
    public static void rotatePlayer(float targetPitch, float targetYaw, int speed) {
        rotatePlayer(targetPitch, targetYaw, speed, null);
    }

    /**
     * Call this once per client tick (e.g. from your tick event handler).
     * Advances the active Bezier rotation by one step if one is running.
     */
    public static void tick() {
        if (activeRotation == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            activeRotation = null;
            return;
        }

        activeRotation.currentTick++;

        float t = (float) activeRotation.currentTick / (float) activeRotation.durationTicks;
        t = Math.min(t, 1.0f);

        float pitch = cubicBezier(
                activeRotation.startPitch,
                activeRotation.cp1Pitch,
                activeRotation.cp2Pitch,
                activeRotation.endPitch,
                t);
        float yaw = cubicBezier(
                activeRotation.startYaw,
                activeRotation.cp1Yaw,
                activeRotation.cp2Yaw,
                activeRotation.endYaw,
                t);

        applyRotation(mc, pitch, yaw);

        if (t >= 1.0f) {
            Runnable cb = activeRotation.onFinished;
            activeRotation = null;
            if (cb != null) cb.run();
        }
    }

    /** Returns {@code true} while a Bezier rotation is in progress. */
    public static boolean isRotating() {
        return activeRotation != null;
    }

    /** Immediately cancels any running rotation (camera stays where it is). */
    public static void cancelRotation() {
        activeRotation = null;
    }

    // -----------------------------------------------------------------------
    // Internal helpers
    // -----------------------------------------------------------------------

    /**
     * Evaluates a cubic Bezier B(t) for a single axis.
     *
     * B(t) = (1-t)³·P0 + 3(1-t)²t·P1 + 3(1-t)t²·P2 + t³·P3
     */
    private static float cubicBezier(float p0, float p1, float p2, float p3, float t) {
        float u  = 1f - t;
        float tt = t * t;
        float uu = u * u;
        return (uu * u * p0)
                + (3f * uu * t * p1)
                + (3f * u  * tt * p2)
                + (tt * t  * p3);
    }

    private static void applyRotation(Minecraft mc, float pitch, float yaw) {
        mc.player.setXRot(pitch);
        mc.player.setYRot(yaw);
        // Keep the render entity in sync so the server sees the new angles.
        if (mc.player.getVehicle() != null) {
            mc.player.getVehicle().setYRot(yaw);
        }
    }

    // -----------------------------------------------------------------------
    // Internal state container
    // -----------------------------------------------------------------------

    private static final class BezierRotation {
        final float    startPitch, startYaw;
        final float    cp1Pitch,   cp1Yaw;
        final float    cp2Pitch,   cp2Yaw;
        final float    endPitch,   endYaw;
        final int      durationTicks;
        final Runnable onFinished;
        int            currentTick = 0;

        BezierRotation(float startPitch, float startYaw,
                       float cp1Pitch,   float cp1Yaw,
                       float cp2Pitch,   float cp2Yaw,
                       float endPitch,   float endYaw,
                       int durationTicks,
                       Runnable onFinished) {
            this.startPitch    = startPitch;
            this.startYaw      = startYaw;
            this.cp1Pitch      = cp1Pitch;
            this.cp1Yaw        = cp1Yaw;
            this.cp2Pitch      = cp2Pitch;
            this.cp2Yaw        = cp2Yaw;
            this.endPitch      = endPitch;
            this.endYaw        = endYaw;
            this.durationTicks = durationTicks;
            this.onFinished    = onFinished;
        }
    }
}