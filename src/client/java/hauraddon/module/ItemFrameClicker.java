package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import java.util.*;

public class ItemFrameClicker {

    private static boolean enabled = false;

    private static final BlockPos DEVICE_CORNER = new BlockPos(-2, 120, 75);

    private static final Map<Integer, Long> recentClicks = new HashMap<>();
    private static final Map<Integer, CachedFrame> persistentFrames = new HashMap<>();

    private static class CachedFrame {
        ItemFrame entity;
        int rotation;

        CachedFrame(ItemFrame entity, int rotation) {
            this.entity = entity;
            this.rotation = rotation;
        }
    }

    private static final List<List<Integer>> SOLUTIONS = List.of(
            Arrays.asList(7,7,7,7,null,1,null,null,null,null,1,3,3,3,3,null,null,null,null,1,null,7,7,7,1),
            Arrays.asList(null,null,null,null,null,1,null,1,null,1,1,null,1,null,1,1,null,1,null,1,null,null,null,null,null),
            Arrays.asList(5,3,3,3,null,5,null,null,null,null,7,7,null,null,null,1,null,null,null,null,1,3,3,3,null),
            Arrays.asList(null,null,null,null,null,null,1,null,1,null,7,1,7,1,3,1,null,1,null,1,null,null,null,null,null),
            Arrays.asList(null,null,7,7,5,null,7,1,null,5,null,null,null,null,null,null,7,5,null,1,null,null,7,7,1),
            Arrays.asList(7,7,null,null,null,1,null,null,null,null,1,3,3,3,3,null,null,null,null,1,null,null,null,7,1),
            Arrays.asList(5,3,3,3,3,5,null,null,null,1,7,7,null,null,1,null,null,null,null,1,null,7,7,7,1),
            Arrays.asList(7,7,null,null,null,1,null,null,null,null,1,3,null,7,5,null,null,null,null,5,null,null,null,3,3),
            Arrays.asList(null,null,null,null,null,1,3,3,3,3,null,null,null,null,1,7,7,7,7,1,null,null,null,null,null)
    );

    public static boolean isEnabled() { return enabled; }
    public static void toggle() { enabled = !enabled; }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ItemFrameClicker::onTick);
    }

    private static void onTick(Minecraft mc) {
        if (!enabled || mc.player == null || mc.level == null || mc.gui.screen() != null) return;

        // only work when looking at an arrow item frame
        HitResult hit = mc.hitResult;
        if (!(hit instanceof EntityHitResult ehr)) return;
        if (!(ehr.getEntity() instanceof ItemFrame lookedFrame)) return;
        if (!lookedFrame.getItem().is(Items.ARROW)) return;

        // collect all nearby frames and their rotations
        List<CachedFrame> frames = getCurrentFrames(mc);
        if (frames.isEmpty()) return;

        List<Integer> rotations = new ArrayList<>();
        for (CachedFrame f : frames) rotations.add(f == null ? null : f.rotation);

        // find first matching solution
        List<Integer> solution = null;
        outer:
        for (List<Integer> sol : SOLUTIONS) {
            for (int i = 0; i < 25; i++) {
                Integer a = sol.get(i);
                Integer b = rotations.get(i);
                if ((a == null) != (b == null)) continue outer;
            }
            solution = sol;
            break;
        }
        if (solution == null) return;

        // determine index of the looked frame
        int index = getIndex(lookedFrame.blockPosition());
        if (index < 0 || index >= 25) return;

        CachedFrame frameData = persistentFrames.get(index);
        if (frameData == null) return;

        int target = solution.get(index) == null ? -1 : solution.get(index);
        if (target == -1) return;

        int clicksNeeded = (target - frameData.rotation + 8) % 8;

// count how many frames are still incorrect
        int incorrectCount = 0;
        for (int i = 0; i < 25; i++) {
            CachedFrame f = persistentFrames.get(i);
            if (f == null) continue;

            Integer solVal = solution.get(i);
            if (solVal == null) continue;

            int needed = (solVal - f.rotation + 8) % 8;
            if (needed != 0) incorrectCount++;
        }

// if this is the LAST incorrect frame, leave it 1 off
        if (incorrectCount == 1 && clicksNeeded > 0) {
            clicksNeeded -= 1;
        }

// if nothing to do, stop
        if (clicksNeeded <= 0) return;

// anti‑spam with random delay
        long last = recentClicks.getOrDefault(index, 0L);
        long delay = 20 + new Random().nextInt(11); // 20ms base + 0-10ms random
        if (System.currentTimeMillis() - last < delay) return;

        // update client rotation immediately
        frameData.rotation = (frameData.rotation + 1) % 8;
        recentClicks.put(index, System.currentTimeMillis());

        // send interact packet to rotate the frame
        mc.getConnection().send(
                new ServerboundInteractPacket(frameData.entity.getId(), InteractionHand.MAIN_HAND,
                        frameData.entity.getBoundingBox().getCenter().subtract(frameData.entity.position()),
                        mc.player.isShiftKeyDown())
        );

        mc.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
    }

    private static int getIndex(BlockPos pos) {
        return (pos.getY() - DEVICE_CORNER.getY()) +
                (pos.getZ() - DEVICE_CORNER.getZ()) * 5;
    }

    private static List<CachedFrame> getCurrentFrames(Minecraft mc) {
        AABB box = new AABB(DEVICE_CORNER).inflate(5,5,5).inflate(1);

        List<ItemFrame> entities = mc.level.getEntitiesOfClass(
                ItemFrame.class,
                box,
                e -> e.getItem().is(Items.ARROW)
        );

        Map<BlockPos, ItemFrame> map = new HashMap<>();
        for (ItemFrame e : entities) map.put(e.blockPosition(), e);

        List<CachedFrame> result = new ArrayList<>();
        for (int dz = 0; dz < 5; dz++) {
            for (int dy = 0; dy < 5; dy++) {
                int idx = dy + dz * 5;
                if (persistentFrames.containsKey(idx) &&
                        System.currentTimeMillis() - recentClicks.getOrDefault(idx, 0L) < 1000) {
                    result.add(persistentFrames.get(idx));
                    continue;
                }

                BlockPos pos = new BlockPos(
                        DEVICE_CORNER.getX(),
                        DEVICE_CORNER.getY()+dy,
                        DEVICE_CORNER.getZ()+dz
                );

                ItemFrame frame = map.get(pos);
                if (frame != null) {
                    CachedFrame cached = new CachedFrame(frame, frame.getRotation());
                    persistentFrames.put(idx, cached);
                    result.add(cached);
                } else {
                    persistentFrames.remove(idx);
                    result.add(null);
                }
            }
        }
        return result;
    }
}