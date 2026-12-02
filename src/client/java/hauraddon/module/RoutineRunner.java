package hauraddon.module;

import hauraddon.module.thorn.BackgroundTask;
import hauraddon.module.thorn.Step;
import hauraddon.module.thorn.StepContext;
import hauraddon.module.thorn.Steps;
import hauraddon.util.RotationUtils;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

/**
 * RoutineRunner
 *
 * A generic, reusable step-by-step routine executor.
 * Decoupled from any specific module — any feature can create an instance,
 * supply a List<Step>, and call tick() every client tick.
 *
 * Usage:
 *
 *   // 1. Create a runner (once per module, stored as a field)
 *   private final RoutineRunner runner = new RoutineRunner("[MyModule]");
 *
 *   // 2. Start it with a routine
 *   runner.start(List.of(crouch(), wait(10), rightclick()));
 *
 *   // 3. Drive it from your tick handler
 *   public void onClientTick() {
 *       runner.tick();
 *   }
 *
 *   // 4. Cancel early if needed
 *   runner.cancel();
 */
public class RoutineRunner {

    // -----------------------------------------------------------------------
    // Config
    // -----------------------------------------------------------------------

    /** Prefix shown in chat messages, e.g. "§6[Thorn] §e" */
    private final String chatPrefix;

    /** Optional callback fired when the routine finishes naturally. */
    private Consumer<RoutineRunner> onComplete = null;

    /** Optional callback fired when the routine is cancelled or reset. */
    private Consumer<RoutineRunner> onCancel = null;

    // -----------------------------------------------------------------------
    // Runtime state
    // -----------------------------------------------------------------------
    private List<Step>  routine   = null;
    private int         stepIndex = 0;
    private StepContext ctx       = null;
    private boolean     running   = false;

    // -----------------------------------------------------------------------
    // Constructor
    // -----------------------------------------------------------------------

    public RoutineRunner(String chatPrefix) {
        this.chatPrefix = chatPrefix;
    }

    // -----------------------------------------------------------------------
    // Configuration helpers (fluent)
    // -----------------------------------------------------------------------

    public RoutineRunner onComplete(Consumer<RoutineRunner> callback) {
        this.onComplete = callback;
        return this;
    }

    public RoutineRunner onCancel(Consumer<RoutineRunner> callback) {
        this.onCancel = callback;
        return this;
    }
    // add public method
    public void addBackgroundTask(BackgroundTask task) {
        backgroundTasks.add(task);
    }


    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /** Start executing the given routine. No-op if already running. */
    public void start(List<Step> steps) {
        if (running) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        this.routine   = steps;
        this.stepIndex = 0;
        this.ctx       = new StepContext(mc);
        ctx.runner = this; // ← add this line
        ctx.routineStartTick = mc.level.getGameTime();
        this.running   = true;

        ctx.chat(chatPrefix + "§eRoutine started (" + steps.size() + " steps).");
    }

    /**
     * Advance the routine by one client tick.
     * Call this from your module's onClientTick() handler.
     * Also ticks RotationUtils for Bezier animations.
     */
    public void tick() {
        RotationUtils.tick();
        // in tick(), right after RotationUtils.tick():
        backgroundTasks.removeIf(t -> !t.tick());

        if (!running) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            cancel();
            return;
        }

        // Sustain held inputs every tick
        if (ctx.holdingRightClick) {
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (ctx.holdingLeftClick) {
            mc.options.keyAttack.setDown(true);
        }

        if (stepIndex >= routine.size()) {
            ctx.chat(chatPrefix + "§aRoutine complete!");
            finish();
            return;
        }

        Step current = routine.get(stepIndex);
        Steps.StepResult result = current.tick(ctx);

        if (result == Steps.StepResult.DONE) {
            stepIndex++;
        }
    }

    /** Stop and clean up without firing the onComplete callback. */
    public void cancel() {
        if (onCancel != null && running) onCancel.accept(this);
        reset();
    }

    public boolean isRunning() { return running; }
    // add field after `running`
    private final java.util.List<BackgroundTask> backgroundTasks = new java.util.ArrayList<>();
    // -----------------------------------------------------------------------
    // Internal
    // -----------------------------------------------------------------------

    private void finish() {
        Consumer<RoutineRunner> cb = onComplete;
        reset();
        if (cb != null) cb.accept(this);
    }

    private void reset() {
        // Release any held inputs before wiping ctx
        if (ctx != null) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                if (ctx.holdingRightClick) mc.options.keyUse.setDown(false);
                if (ctx.holdingLeftClick)  mc.options.keyAttack.setDown(false);
            }
        }
        if (routine != null) routine.forEach(Step::reset);
        // in reset(), before setting running = false:
        backgroundTasks.clear();
        routine   = null;
        stepIndex = 0;
        ctx       = null;
        running   = false;
        RotationUtils.cancelRotation();
    }
}