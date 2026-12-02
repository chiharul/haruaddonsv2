package hauraddon.module;

import hauraddon.module.routines.Routine;
import hauraddon.module.routines.SemiThornRoutine;
import hauraddon.module.routines.ThornRoutine;
import hauraddon.module.thorn.InputLock;
import hauraddon.module.thorn.Step;
import hauraddon.module.thorn.Steps;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;

import static hauraddon.module.ThornModule.StepFactories.*;

/**
 * ThornModule
 *
 * Detects the "Thorn" bossbar (or /startthorn) and runs whichever routines
 * are currently enabled. Routines are selected via the click GUI dropdown.
 *
 * To add a new routine:
 *   1. Create a class in hauraddon.module.routines implementing Routine
 *   2. Register it in buildRegistry() below
 */
public class ThornModule {

    // -----------------------------------------------------------------------
    // Toggle
    // -----------------------------------------------------------------------
    private static boolean enabled = false;
    public static boolean isEnabled() { return enabled; }
    public static void toggle() { enabled = !enabled; if (!enabled) runner.cancel(); }
    public static void init() {}

    // -----------------------------------------------------------------------
    // Runner
    // -----------------------------------------------------------------------
    private static final RoutineRunner runner = new RoutineRunner("§6[Thorn] ");
    private static boolean fired = false;

    // -----------------------------------------------------------------------
    // Routine registry
    // Key   = routine name (shown in GUI)
    // Value = [Routine instance, enabled boolean]
    // -----------------------------------------------------------------------
    private static final List<Routine> ALL_ROUTINES = new ArrayList<>();
    private static final Map<String, Boolean> ENABLED_ROUTINES = new LinkedHashMap<>();

    static {
        register(new ThornRoutine());
        register(new SemiThornRoutine());
    }

    private static void register(Routine r) {
        ALL_ROUTINES.add(r);
        ENABLED_ROUTINES.put(r.getName(), false); // disabled by default
    }

    // -----------------------------------------------------------------------
    // GUI API — called by your click GUI
    // -----------------------------------------------------------------------

    /** Returns all registered routines in display order. */
    public static List<Routine> getRoutines() {
        return ALL_ROUTINES;
    }

    /** Returns true if the given routine is currently selected. */
    public static boolean isRoutineEnabled(String name) {
        return ENABLED_ROUTINES.getOrDefault(name, false);
    }

    /** Toggles a single routine on or off. */
    public static void toggleRoutine(String name) {
        if (ENABLED_ROUTINES.containsKey(name)) {
            ENABLED_ROUTINES.put(name, !ENABLED_ROUTINES.get(name));
        }
    }

    /** Returns the currently active (enabled) routine, or null if none selected. */
    private static Routine getActiveRoutine() {
        for (Routine r : ALL_ROUTINES) {
            if (ENABLED_ROUTINES.getOrDefault(r.getName(), false)) return r;
        }
        return null;
    }

    // -----------------------------------------------------------------------
    // Entry points
    // -----------------------------------------------------------------------

    /** Called by BossBarHudMixin. */
    public static void onBossBarDetected(Component name) {
        if (!enabled || runner.isRunning() || fired) return;
        if (name != null && name.getString().contains("Thorn")) {
            Routine active = getActiveRoutine();
            if (active == null) return;
            fired = true;
            runner.start(active.buildSteps());
        }
    }

    /** Called by /testroutine — runs a specific routine by reference, bypassing the fired guard. */
    public static void triggerManually(Routine routine) {
        if (!enabled || runner.isRunning()) return;
        runner.start(routine.buildSteps());
    }

    /** Called internally / by GUI trigger — runs the currently selected routine. */
    public static void triggerManually() {
        if (!enabled || runner.isRunning() || fired) return;
        Routine active = getActiveRoutine();
        if (active == null) return;
        fired = true;
        runner.start(active.buildSteps());
    }

    /** Called on world change. */
    public static void onWorldChange() {
        InputLock.INSTANCE.unlock(); // ← add this
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc != null) {
            mc.options.keyUse.setDown(false);
            mc.options.keyAttack.setDown(false);
        }
        runner.cancel();
        fired = false;
        if (GhastRightClick.isEnabled()) GhastRightClick.toggle();
    }

    /** Called by ClientTickMixin every client tick. */
    public static void onClientTick() {
        if (!enabled) return;
        runner.tick();
    }

    // -----------------------------------------------------------------------
    // Step factory shorthands — used by Routine implementations
    // -----------------------------------------------------------------------
    public static class StepFactories {
        public static Step crouch()                                                                              { return new Steps.Crouch(); }
        public static Step uncrouch()                                                                            { return new Steps.Uncrouch(); }
        public static Step lookat(float[] pitch, float[] yaw, int speed)                                        { return new hauraddon.module.thorn.LookAt(pitch, yaw, speed, false); }
        public static Step lookat(float[] pitch, float[] yaw, int speed, boolean humanMistakes)                 { return new hauraddon.module.thorn.LookAt(pitch, yaw, speed, humanMistakes); }
        public static Step lookat(float[] pitch, float[] yaw, int speed, boolean humanMistakes, float chance)   { return new hauraddon.module.thorn.LookAt(pitch, yaw, speed, humanMistakes, chance); }
        public static Step lookat(float[] pitch, float[] yaw, int[] speedRange, boolean humanMistakes, float chance)        { return new hauraddon.module.thorn.LookAt(pitch, yaw, speedRange, humanMistakes, chance); }
        public static Step lookat(float[] pitch, float[] yaw, int speed, boolean humanMistakes, float[] chanceRange)        { return new hauraddon.module.thorn.LookAt(pitch, yaw, speed, humanMistakes, chanceRange); }
        public static Step lookat(float[] pitch, float[] yaw, int[] speedRange, boolean humanMistakes, float[] chanceRange) { return new hauraddon.module.thorn.LookAt(pitch, yaw, speedRange, humanMistakes, chanceRange); }
        public static Step swapto(String name)                                                                   { return new Steps.SwapTo(name); }
        public static Step rightclick()                                                                          { return new Steps.RightClick(); }
        public static Step holdclick()                                                                           { return new Steps.HoldClick(); }
        public static Step releaseclick()                                                                        { return new Steps.ReleaseClick(); }
        public static Step leftclick()                                                                           { return new Steps.LeftClick(); }
        public static Step holdleft()                                                                            { return new Steps.HoldLeft(); }
        public static Step releaseleft()                                                                         { return new Steps.ReleaseLeft(); }
        public static Step aftertickssince(long ticks)                                                           { return new Steps.AfterTicksSince(ticks); }
        public static Step pause(int ticks)                                                                      { return new Steps.Wait(ticks); }
        public static Step clientchat(String msg)                                                                { return new Steps.ClientChat(msg); }
        public static Step serverchat(String msg)                                                                { return new Steps.ServerChat(msg); }
        public static Step enablemodule(String label, java.util.function.BooleanSupplier isEnabled, Runnable toggle)  { return new Steps.EnableModule(label, isEnabled, toggle); }
        public static Step disablemodule(String label, java.util.function.BooleanSupplier isEnabled, Runnable toggle) { return new Steps.DisableModule(label, isEnabled, toggle); }
        public static Step lockinputs(int ticks) { return new Steps.LockInputs(ticks); }
        public static Step drop()      { return new Steps.Drop(false); }
        public static Step dropstack() { return new Steps.Drop(true); }
    }
}