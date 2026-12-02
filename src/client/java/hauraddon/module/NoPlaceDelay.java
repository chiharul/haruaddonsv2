package hauraddon.module;

import hauraddon.mixin.client.MinecraftClientAccessor;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

public class NoPlaceDelay {

    private static boolean enabled = false;

    public static boolean isEnabled() {
        return enabled;
    }

    public static void toggle() {
        enabled = !enabled;
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(NoPlaceDelay::onTick);
    }

    private static void onTick(Minecraft client) {
        if (!enabled || client.player == null || client.level == null) return;

        ItemStack stack = client.player.getMainHandItem();
        if (stack == null) return;

        // Must be holding valid item
        if (!isValidItem(stack)) return;

        // Must be looking at a block
        if (!(client.hitResult instanceof BlockHitResult hit)) return;

        Block block = client.level.getBlockState(hit.getBlockPos()).getBlock();

        // ✅ ONLY buttons
        if (!isButton(block)) return;

        // Remove delay
        ((MinecraftClientAccessor) client).setItemUseCooldown(0);
    }

    private static boolean isValidItem(ItemStack stack) {
        // Bow
        if (stack.is(Items.BOW)) return true;

        // Pickaxes
        return stack.is(Items.WOODEN_PICKAXE)
                || stack.is(Items.STONE_PICKAXE)
                || stack.is(Items.IRON_PICKAXE)
                || stack.is(Items.GOLDEN_PICKAXE)
                || stack.is(Items.DIAMOND_PICKAXE)
                || stack.is(Items.NETHERITE_PICKAXE);
    }

    private static boolean isButton(Block block) {
        return block == Blocks.STONE_BUTTON
                || block == Blocks.OAK_BUTTON
                || block == Blocks.SPRUCE_BUTTON
                || block == Blocks.BIRCH_BUTTON
                || block == Blocks.JUNGLE_BUTTON
                || block == Blocks.ACACIA_BUTTON
                || block == Blocks.DARK_OAK_BUTTON
                || block == Blocks.MANGROVE_BUTTON
                || block == Blocks.CHERRY_BUTTON
                || block == Blocks.BAMBOO_BUTTON
                || block == Blocks.CRIMSON_BUTTON
                || block == Blocks.WARPED_BUTTON
                || block == Blocks.POLISHED_BLACKSTONE_BUTTON;
    }
}