package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import java.util.Set;

public class LeverFlipper {

    private static boolean enabled = false;
    private static boolean hasFired = false;

    private static final Set<BlockPos> LEVER_POSITIONS = Set.of(
            new BlockPos(62, 136, 142),
            new BlockPos(62, 133, 142),
            new BlockPos(60, 135, 142),
            new BlockPos(60, 134, 142),
            new BlockPos(58, 136, 142),
            new BlockPos(58, 133, 142),
            new BlockPos(106, 124, 113),
            new BlockPos(94, 124, 113),
            new BlockPos(27, 124, 127),
            new BlockPos(23,132,138),
            new BlockPos(14, 122, 55),
            new BlockPos(2, 122, 55),
            new BlockPos(86, 128, 46),
            new BlockPos(84, 121, 34)






    );

    public static boolean isEnabled() { return enabled; }
    public static void toggle() { enabled = !enabled; }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(LeverFlipper::onTick);
    }

    private static void onTick(Minecraft client) {
        if (!enabled) return;
        if (client.player == null || client.level == null) return;
        if (client.gui.screen() != null) return;

        HitResult target = client.hitResult;
        if (target == null || target.getType() != HitResult.Type.BLOCK) {
            hasFired = false;
            return;
        }

        BlockPos pos = ((BlockHitResult) target).getBlockPos();

        if (!LEVER_POSITIONS.contains(pos)) {
            hasFired = false;
            return;
        }

        if (hasFired) return;

        // only flip if lever is currently off
        net.minecraft.world.level.block.state.BlockState state = client.level.getBlockState(pos);
        if (state.getValue(net.minecraft.world.level.block.LeverBlock.POWERED)) return;

        client.gameMode.useItemOn(
                client.player,
                InteractionHand.MAIN_HAND,
                (BlockHitResult) target
        );
        client.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
        hasFired = true;
    }
}