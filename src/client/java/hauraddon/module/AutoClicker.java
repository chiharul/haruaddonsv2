package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.util.Random;

public class AutoClicker {

    private static boolean enabled = true;

    private static long lastClickTime = 0;
    private static long nextDelay = 0;

    private static final Random random = new Random();

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(AutoClicker::onTick);
    }

    public static void toggle() {
        enabled = !enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    private static void onTick(Minecraft client) {
        if (!enabled || client.player == null) return;

        // ✅ NEW: Don't run in GUIs
        if (client.gui.screen() != null) return;

        // Check left click held
        boolean holdingLeftClick = GLFW.glfwGetMouseButton(
                client.getWindow().handle(),
                GLFW.GLFW_MOUSE_BUTTON_1
        ) == GLFW.GLFW_PRESS;

        if (!holdingLeftClick) return;

        // Check item
        ItemStack stack = client.player.getMainHandItem();

        if (!isValidWeapon(stack)) return;

        long now = System.currentTimeMillis();

        if (now - lastClickTime >= nextDelay) {
            click(client);

            lastClickTime = now;

            int cps = 7 + random.nextInt(4);
            nextDelay = 1000L / cps;
        }
    }

    private static boolean isValidWeapon(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;

        String name = stack.getHoverName().getString();

        return (stack.is(Items.STONE_SWORD) && name.contains("Dark Claymore")) ||
                (stack.is(Items.STONE_SWORD) && name.contains("Stone Sword"))||
                (stack.is(Items.IRON_SWORD) && name.contains("Hyperion")) ||
                (stack.is(Items.IRON_SWORD) && name.contains("Iron Sword")) ||
                (stack.is(Items.DIAMOND_SWORD) && name.contains("Diamond Sword"));
    }

    private static void click(Minecraft client) {
        client.options.keyAttack.setDown(true);
        client.player.swing(client.player.getUsedItemHand());
        client.options.keyAttack.setDown(false);
    }
}