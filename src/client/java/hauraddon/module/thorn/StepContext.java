package hauraddon.module.thorn;

import hauraddon.module.RoutineRunner;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Shared context passed to every Step.tick() call.
 * Holds the Minecraft reference, the routine start tick,
 * and helper utilities so steps don't need to import everything themselves.
 */
public class StepContext {

    public final Minecraft mc;
    /** world.getTime() recorded when the routine was triggered. */
    public long routineStartTick;

    /** Set true by holdclick(), false by releaseclick(). RoutineRunner fires interactItem every tick while true. */
    public boolean holdingRightClick = false;
    /** Set true by holdleft(), false by releaseleft(). RoutineRunner presses attackKey every tick while true. */
    public boolean holdingLeftClick  = false;
    // StepContext.java
    public boolean holdingSneak = false;
    private static final Random RANDOM = new Random();

    public StepContext(Minecraft mc) {
        this.mc = mc;
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    public void chat(String message) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(message));
        }
    }
    // StepContext.java — add field and method
    public RoutineRunner runner; // set by RoutineRunner.start()

    public void addBackgroundTask(hauraddon.module.thorn.BackgroundTask task) {
        if (runner != null) runner.addBackgroundTask(task);
    }
    public float randomFloat(float min, float max) {
        return min + RANDOM.nextFloat() * (max - min);
    }

    /**
     * Searches hotbar slots 0–8 for any item whose custom name contains
     * nameFragment (case-insensitive).
     *
     * @return slot index 0–8, or -1 if not found.
     */
    public int findHotbarSlot(String nameFragment) {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            Component name = stack.getCustomName();
            if (name != null) {
                String stripped = name.getString().replaceAll("§[0-9a-fk-or]", "").toLowerCase();
                if (stripped.contains(nameFragment.toLowerCase())) {
                    return i;
                }
            }
        }
        return -1;
    }
}