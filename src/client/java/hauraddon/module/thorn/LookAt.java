package hauraddon.module.thorn;

import hauraddon.util.RotationUtils;
import java.util.Random;
import net.minecraft.client.Minecraft;

/**
 * LookAt step — smoothly rotates the camera to a randomised pitch/yaw target
 * using a Bezier curve, with an optional human-like overshoot + correction.
 *
 * Constructor args:
 *   pitchRange     float[]{min, max}  — target pitch picked randomly in this range
 *   yawRange       float[]{min, max}  — target yaw picked randomly in this range
 *   speedRange     int[]{min, max}    — ticks for the move, picked randomly each run
 *   humanMistakes  boolean            — if true, randomly overshoots then corrects
 *   chanceRange    float[]{min, max}  — overshoot probability picked randomly each run (0.0–1.0)
 *
 * Convenience overloads also accept a single int speed / single float chance
 * if you don't need randomisation on those axes.
 */
public class LookAt implements Step {

    // -----------------------------------------------------------------------
    // Config
    // -----------------------------------------------------------------------
    private final float[] pitchRange;
    private final float[] yawRange;
    private final int[]   speedRange;
    private final boolean humanMistakes;
    private final float[] chanceRange;

    // -----------------------------------------------------------------------
    // Runtime — re-rolled every time the step is entered from IDLE
    // -----------------------------------------------------------------------
    private enum Phase { IDLE, MAIN, OVERSHOOT, CORRECT, DONE }

    private Phase   phase       = Phase.IDLE;
    private float   targetPitch;
    private float   targetYaw;
    private int     speed;        // rolled in IDLE
    private float   chance;       // rolled in IDLE
    private boolean willMistake;

    private static final Random RNG = new Random();

    // -----------------------------------------------------------------------
    // Constructors
    // -----------------------------------------------------------------------

    /** Full constructor — ranges for everything. */
    public LookAt(float[] pitchRange, float[] yawRange, int[] speedRange, boolean humanMistakes, float[] chanceRange) {
        this.pitchRange    = pitchRange;
        this.yawRange      = yawRange;
        this.speedRange    = speedRange;
        this.humanMistakes = humanMistakes;
        this.chanceRange   = chanceRange;
    }

    /** Single fixed speed, range for chance. */
    public LookAt(float[] pitchRange, float[] yawRange, int speed, boolean humanMistakes, float[] chanceRange) {
        this(pitchRange, yawRange, new int[]{ speed, speed }, humanMistakes, chanceRange);
    }

    /** Range for speed, single fixed chance. */
    public LookAt(float[] pitchRange, float[] yawRange, int[] speedRange, boolean humanMistakes, float chance) {
        this(pitchRange, yawRange, speedRange, humanMistakes, new float[]{ chance, chance });
    }

    /** Single fixed speed and chance. */
    public LookAt(float[] pitchRange, float[] yawRange, int speed, boolean humanMistakes, float chance) {
        this(pitchRange, yawRange, new int[]{ speed, speed }, humanMistakes, new float[]{ chance, chance });
    }

    /** humanMistakes with default 0.55 chance, fixed speed. */
    public LookAt(float[] pitchRange, float[] yawRange, int speed, boolean humanMistakes) {
        this(pitchRange, yawRange, new int[]{ speed, speed }, humanMistakes, new float[]{ 0.55f, 0.55f });
    }

    /** No human mistakes, fixed speed. */
    public LookAt(float[] pitchRange, float[] yawRange, int speed) {
        this(pitchRange, yawRange, new int[]{ speed, speed }, false, new float[]{ 0f, 0f });
    }

    // -----------------------------------------------------------------------
    // Step
    // -----------------------------------------------------------------------

    @Override
    public Steps.StepResult tick(StepContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return Steps.StepResult.DONE;

        // ── IDLE: roll all random values for this run ────────────────────────
        if (phase == Phase.IDLE) {
            targetPitch = randomIn(pitchRange);
            targetYaw   = randomIn(yawRange);
            speed       = randomIntIn(speedRange);
            chance      = randomIn(chanceRange);
            willMistake = humanMistakes && RNG.nextFloat() < chance;

            ctx.chat("§6[LookAt] §epitch=§f" + String.format("%.2f", targetPitch)
                    + " §eyaw=§f"   + String.format("%.2f", targetYaw)
                    + " §espeed=§f" + speed
                    + (willMistake ? " §7(overshoot, chance=" + String.format("%.2f", chance) + ")" : ""));

            if (willMistake) {
                startOvershoot();
            } else {
                startMain();
            }
        }

        // ── MAIN: single smooth move to target ──────────────────────────────
        if (phase == Phase.MAIN) {
            if (!RotationUtils.isRotating()) phase = Phase.DONE;
            return Steps.StepResult.CONTINUE;
        }

        // ── OVERSHOOT: move past the real target ────────────────────────────
        if (phase == Phase.OVERSHOOT) {
            if (!RotationUtils.isRotating()) startCorrection();
            return Steps.StepResult.CONTINUE;
        }

        // ── CORRECT: nudge back to the true target ──────────────────────────
        if (phase == Phase.CORRECT) {
            if (!RotationUtils.isRotating()) phase = Phase.DONE;
            return Steps.StepResult.CONTINUE;
        }

        // ── DONE ────────────────────────────────────────────────────────────
        return Steps.StepResult.DONE;
    }

    @Override
    public void reset() {
        phase = Phase.IDLE;
    }

    // -----------------------------------------------------------------------
    // Phase launchers
    // -----------------------------------------------------------------------

    private void startMain() {
        phase = Phase.MAIN;
        RotationUtils.rotatePlayer(targetPitch, targetYaw, speed);
    }

    /** Flick slightly past the real target in a random direction. */
    private void startOvershoot() {
        phase = Phase.OVERSHOOT;

        float overshootPitch = targetPitch + randomSign() * (2f + RNG.nextFloat() * 7f);
        float overshootYaw   = targetYaw   + randomSign() * (2f + RNG.nextFloat() * 7f);
        int   overshootSpeed = Math.max(3, (int)(speed * (0.75f + RNG.nextFloat() * 0.2f)));

        RotationUtils.rotatePlayer(overshootPitch, overshootYaw, overshootSpeed);
    }

    /** Slower, deliberate correction back onto the real target. */
    private void startCorrection() {
        phase = Phase.CORRECT;

        int correctSpeed = Math.max(4, (int)(speed * (0.8f + RNG.nextFloat() * 0.4f)));
        RotationUtils.rotatePlayer(targetPitch, targetYaw, correctSpeed);
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private static float randomIn(float[] range) {
        if (range[0] == range[1]) return range[0];
        return range[0] + RNG.nextFloat() * (range[1] - range[0]);
    }

    private static int randomIntIn(int[] range) {
        if (range[0] == range[1]) return range[0];
        return range[0] + RNG.nextInt(range[1] - range[0] + 1);
    }

    private static float randomSign() {
        return RNG.nextBoolean() ? 1f : -1f;
    }
}