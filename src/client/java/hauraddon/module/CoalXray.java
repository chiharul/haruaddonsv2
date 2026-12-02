package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import java.util.HashSet;
import java.util.Set;

public class CoalXray {

    private static boolean enabled = false;

    private final Minecraft mc = Minecraft.getInstance();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    private static final int RADIUS = 30;
    private static final int TICK_DELAY = 5;

    private int tickCounter = 0;

    // ONLY for visual tracking
    private final Set<BlockPos> activeVisuals = new HashSet<>();

    public CoalXray() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> onTick());
    }

    public static void toggle() {
        enabled = !enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    private void onTick() {
        Level world = mc.level;
        if (world == null || mc.player == null) return;

        if (!enabled) {
            activeVisuals.clear();
            return;
        }

        if (++tickCounter < TICK_DELAY) return;
        tickCounter = 0;

        Set<BlockPos> newVisuals = new HashSet<>();

        BlockPos playerPos = mc.player.blockPosition();

        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int y = -RADIUS; y <= RADIUS; y++) {
                for (int z = -RADIUS; z <= RADIUS; z++) {

                    BlockPos start = new BlockPos(
                            playerPos.getX() + x,
                            playerPos.getY() + y,
                            playerPos.getZ() + z
                    );

                    if (isFullCoalCube(world, start)) {
                        markCube(world, start, newVisuals);
                    }
                }
            }
        }

        // Remove visuals that are no longer valid
        activeVisuals.clear();
        activeVisuals.addAll(newVisuals);
    }

    // 3x3x4 coal check
    private boolean isFullCoalCube(Level world, BlockPos start) {

        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 3; z++) {

                    cursor.set(
                            start.getX() + x,
                            start.getY() + y,
                            start.getZ() + z
                    );

                    if (!world.getBlockState(cursor).is(Blocks.COAL_BLOCK)) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    // ONLY visual override (no world modification)
    private void markCube(Level world, BlockPos start, Set<BlockPos> out) {

        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 3; z++) {

                    cursor.set(
                            start.getX() + x,
                            start.getY() + y,
                            start.getZ() + z
                    );

                    BlockPos pos = cursor.immutable();

                    world.setBlock(cursor, Blocks.GLASS.defaultBlockState(), 19);
                    out.add(pos);
                }
            }
        }
    }
}