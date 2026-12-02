package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

public class SimonSays {

    private static boolean enabled = false;
    public static boolean announceTime = true;

    // Ported from quoi AutoSS
    private static long    lastClickTime = 0L;
    private static int     progress      = 0;
    private static boolean doneFirst     = false;
    private static boolean doingSS       = false;
    private static long    startTime     = 0L;
    private static int     seqNumber     = 0;

    private static final List<BlockPos> clicks     = new ArrayList<>();
    private static final List<BlockPos> allButtons = new ArrayList<>();

    private static final BlockPos START_BUTTON   = new BlockPos(110, 121, 91);
    private static final BlockPos DETECT_BUTTON  = new BlockPos(110, 123, 92);
    private static final int      CLICK_DELAY_MS = 200;

    public static boolean isEnabled() { return enabled; }
    public static void toggle() {
        enabled = !enabled;
        if (!enabled) reset();
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(SimonSays::onTick);
    }

    // -------------------------------------------------------------------------
    // Block update — detect sea lanterns to build sequence
    // Ported from quoi's BlockEvent.Update handler
    // -------------------------------------------------------------------------
    public static void onBlockUpdate(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (!enabled) return;
        if (pos.getY() < 120 || pos.getY() > 123) return;
        if (pos.getZ() < 92  || pos.getZ() > 95)  return;

        if (pos.getX() == 111 && state.getBlock() == Blocks.SEA_LANTERN) {
            BlockPos buttonPos = new BlockPos(110, pos.getY(), pos.getZ());

            Minecraft.getInstance().execute(() -> {
                // quoi: if first button shown again, reset progress
                if (!clicks.isEmpty() && clicks.get(0).equals(buttonPos)) {
                    progress = 0;
                }

                // quoi: doneFirst quirk — first button appears twice
                if (clicks.size() == 2 && clicks.get(0).equals(buttonPos) && !doneFirst) {
                    doneFirst = true;
                    clicks.remove(0);
                    if (!allButtons.isEmpty()) allButtons.remove(0);
                }

                if (!clicks.contains(buttonPos)) {
                    progress = 0;
                    clicks.add(buttonPos);
                    allButtons.add(buttonPos);
                    System.out.println("[SS] Added button: " + buttonPos + " | total: " + clicks.size());
                }

                doingSS = true;
                if (startTime == 0) startTime = System.currentTimeMillis();
            });
        }

        // Track button powered state for progress (quoi uses this too)
        if (pos.getX() == 110
                && state.getBlock() == Blocks.STONE_BUTTON
                && state.hasProperty(BlockStateProperties.POWERED)
                && state.getValue(BlockStateProperties.POWERED)) {
            int idx = clicks.indexOf(pos);
            if (idx != -1) {
                Minecraft.getInstance().execute(() -> progress = idx + 1);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tick — auto click next button in sequence
    // Ported from quoi's TickEvent.Start handler
    // -------------------------------------------------------------------------
    private static void onTick(Minecraft client) {
        if (!enabled || client.player == null || client.level == null) return;
        if (!doingSS) return;
        if (System.currentTimeMillis() - lastClickTime < CLICK_DELAY_MS) return;

        // Must be close to start button (quoi: distanceToSqr > 25)
        Vec3 playerPos  = new Vec3(client.player.getX(), client.player.getY(), client.player.getZ());
        Vec3 startCenter = Vec3.atCenterOf(START_BUTTON);
        if (playerPos.distanceToSqr(startCenter) > 25) return;

        // quoi: canClick = BlockPos(110, 123, 92) is a stone_button
        boolean canClick = client.level.getBlockState(DETECT_BUTTON).getBlock() == Blocks.STONE_BUTTON;

        if (!canClick) return;

        // quoi: doneFirst quirk — if 3 buttons and not done first, remove first
        if (!doneFirst && clicks.size() == 3) {
            clicks.remove(0);
            if (!allButtons.isEmpty()) allButtons.remove(0);
        }
        doneFirst = true;

        if (progress >= clicks.size()) return;

        BlockPos nextPos = clicks.get(progress);

        // quoi: only click if the block is actually a stone button
        if (client.level.getBlockState(nextPos).getBlock() != Blocks.STONE_BUTTON) return;

        System.out.println("[SS] Clicking " + progress + ": " + nextPos);
        clickButton(client, nextPos);
        progress++;
    }

    // -------------------------------------------------------------------------
    // Click a button — sends packet exactly like quoi
    // -------------------------------------------------------------------------
    private static void clickButton(Minecraft client, BlockPos pos) {
        if (client.player == null || client.getConnection() == null) return;

        lastClickTime = System.currentTimeMillis();

        // quoi uses Direction.WEST
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.WEST, pos, false);
        client.getConnection().send(
                new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, seqNumber++)
        );
        client.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
    }

    // -------------------------------------------------------------------------
    // Reset
    // -------------------------------------------------------------------------
    public static void reset() {
        clicks.clear();
        allButtons.clear();
        progress   = 0;
        doneFirst  = false;
        doingSS    = false;
        startTime  = 0L;
        lastClickTime = 0L;
    }
}