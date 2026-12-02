package hauraddon.module;

import hauraddon.accessor.InventoryAccessor;
import hauraddon.gui.KeybindManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

// Instead of fighting tick event ordering, we inject directly into
// handleKeybinds() at HEAD via MinecraftHandleKeybindsMixin.
// This guarantees keyAttack.setDown(true) is set at exactly the right
// moment — before vanilla reads it to call startAttack/continueAttack,
// which handles mining progress AND the swing animation correctly.

public class PickaxeSwap {

    private static int     previousSlot      = -1;
    private static boolean wasHolding        = false;
    private static boolean enabled           = false;
    private static int     swapCooldown      = 0;
    private static boolean firedUseThisPress = false;
    private static boolean swungInAir        = false;

    public static boolean isEnabled() { return enabled; }
    public static void toggle() {
        enabled = !enabled;
        KeybindManager.setModuleEnabled("PickaxeSwap", enabled);
    }
    public static void init() {
        // Nothing to register here — we use MinecraftHandleKeybindsMixin
    }

    // Called from MinecraftHandleKeybindsMixin at the HEAD of handleKeybinds()
    public static void onBeforeHandleKeybinds(Minecraft client) {
        if (!enabled) {
            // Only suppress keyAttack/keyUse that WE set; let vanilla left click pass through.
            // Swap back if we were mid-hold when toggled off.
            if (wasHolding && previousSlot != -1 && client.player != null) {
                ((InventoryAccessor) client.player.getInventory()).setSelected(previousSlot);
            }
            previousSlot      = -1;
            wasHolding        = false;
            swungInAir        = false;
            firedUseThisPress = false;
            swapCooldown      = 0;
            return;
        }

        if (client.player == null || client.level == null) return;
        if (client.gui.screen() != null) return;

        long window = client.getWindow().handle();

        int boundKey = hauraddon.gui.KeybindManager.getKey("PickaxeSwap");
        boolean keyDown = boundKey != -1 &&
                GLFW.glfwGetKey(window, boundKey) == GLFW.GLFW_PRESS;

        boolean holdingRightClick =
                GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_2) == GLFW.GLFW_PRESS;

        // Left click is now fully vanilla — we only drive attack from the keybind.
        boolean shouldMine = keyDown;

        // ── Slot swap ───────────────────────────────────────────
        if (keyDown) {
            if (!wasHolding) {
                previousSlot      = ((InventoryAccessor) client.player.getInventory()).getSelected();
                wasHolding        = true;
                swungInAir        = false;
                firedUseThisPress = false;
                swapCooldown      = 3;
            }
            swapToDungeonBreaker(client);
        } else if (wasHolding) {
            if (previousSlot != -1) {
                ((InventoryAccessor) client.player.getInventory()).setSelected(previousSlot);
            }
            previousSlot      = -1;
            wasHolding        = false;
            swungInAir        = false;
            swapCooldown      = 0;
            firedUseThisPress = false;
            // Explicitly clear the attack key so mining doesn't linger one frame
            // after the keybind is released. Without this, the last setDown(true)
            // we wrote persists into vanilla's read on the same tick.
            client.options.keyAttack.setDown(false);
        }

        // ── Left click / mining (keybind only) ──────────────────
        // When the keybind isn't held we don't touch keyAttack at all,
        // so vanilla left click behaviour is completely unaffected.
        if (shouldMine) {
            HitResult target = client.hitResult;
            boolean lookingAtChest = false;

            if (target != null && target.getType() == HitResult.Type.BLOCK) {
                BlockPos pos   = ((BlockHitResult) target).getBlockPos();
                Block    block = client.level.getBlockState(pos).getBlock();

                if (block != Blocks.CHEST && block != Blocks.TRAPPED_CHEST &&
                        block != Blocks.LEVER && block != Blocks.PLAYER_HEAD &&
                        block != Blocks.STONE_BUTTON) {
                    // Vanilla handleKeybinds reads this right after we set it,
                    // calls startAttack/continueAttack, and handles swing itself.
                    client.options.keyAttack.setDown(true);
                    swungInAir = false;
                } else {
                    lookingAtChest = true;
                    client.options.keyAttack.setDown(false);
                }
            } else {
                // Looking at air — still drive the attack key so a swing animation plays.
                client.options.keyAttack.setDown(true);
                if (!swungInAir) swungInAir = true;
            }

            if (lookingAtChest) {
                firedUseThisPress = false;
            }

            // ── Right click / interact (keybind) ─────────────────
            if (swapCooldown > 0) swapCooldown--;

            if (!firedUseThisPress && swapCooldown == 0) {
                firedUseThisPress = true;
                HitResult target2 = client.hitResult;
                if (target2 != null && target2.getType() == HitResult.Type.BLOCK) {
                    client.gameMode.useItemOn(
                            client.player,
                            client.player.getUsedItemHand(),
                            (BlockHitResult) target2);
                } else {
                    client.gameMode.useItem(client.player, client.player.getUsedItemHand());
                }
            }
        } else {
            // Keybind not held — reset keybind-driven state but don't touch keyAttack,
            // leaving vanilla free to set it from the mouse button as normal.
            swungInAir = false;
            if (swapCooldown > 0) swapCooldown--;
        }

        // Right click key mirrors vanilla right-click OR our keybind hold.
        client.options.keyUse.setDown(keyDown || holdingRightClick);
    }

    private static void swapToDungeonBreaker(Minecraft client) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND_PICKAXE)
                    && (stack.getHoverName().getString().equals("Dungeonbreaker")
                    || stack.getHoverName().getString().equals("Diamond Pickaxe"))) {
                ((InventoryAccessor) client.player.getInventory()).setSelected(i);
                return;
            }
        }
    }
}