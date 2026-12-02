package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.Optional;

public class GhastRightClick {

	private static boolean enabled = false;
	private static int cooldown = 0;

	public static boolean isEnabled() { return enabled; }
	public static void toggle() { enabled = !enabled; }

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(GhastRightClick::onTick);
	}

	// =========================
	// CHECK: Tribal Spear
	// =========================
	private static boolean isHoldingTribalSpear(Minecraft client) {
		if (client.player == null) return false;

		var stack = client.player.getMainHandItem();

		if (stack.isEmpty()) return false;
		if (!stack.is(Items.STICK)) return false;
		if (stack.getCustomName() == null) return false;

		return stack.getHoverName().getString().equals("Tribal Spear");
	}

	// =========================
	// MAIN LOGIC (NO useKey)
	// =========================
	private static void onTick(Minecraft client) {

		if (!enabled || client.player == null || client.level == null
				|| client.gameMode == null) {
			return;
		}

		// ONLY run if holding spear
		if (!isHoldingTribalSpear(client)) return;

		Vec3 eyePos = client.player.getEyePosition();
		Vec3 look   = client.player.getViewVector(1.0F).normalize();
		Vec3 end    = eyePos.add(look.scale(20.0));

		Entity closestGhast = null;
		double closestDist  = Double.MAX_VALUE;

		for (Entity entity : client.level.entitiesForRendering()) {
			if (!(entity instanceof Ghast)) continue;

			AABB box = entity.getBoundingBox().inflate(0.3);
			Optional<Vec3> intersect = box.clip(eyePos, end);

			if (intersect.isPresent()) {
				double dist = eyePos.distanceToSqr(intersect.get());
				if (dist < closestDist) {
					closestDist = dist;
					closestGhast = entity;
				}
			}
		}

		if (closestGhast != null) {

			// simulate right click ONLY when needed
			if (cooldown <= 0) {
				client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
				cooldown = 4; // vanilla timing
			} else {
				cooldown--;
			}

		} else {
			cooldown = 0;
		}
	}
}