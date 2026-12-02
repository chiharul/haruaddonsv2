package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.DustParticleOptions;

public class ParticleTrail {

    private static boolean enabled = false;
    public static float size = 1.0f;
    public static int count = 3;
    public static int interval = 2;
    public static String hexColor = "FF0000";

    private static int tickCounter = 0;

    public static boolean isEnabled() { return enabled; }
    public static void toggle() { enabled = !enabled; }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ParticleTrail::onTick);
    }

    private static void onTick(Minecraft client) {
        if (!enabled) return;
        if (client.player == null || client.level == null) return;

        tickCounter++;
        if (tickCounter < interval) return;
        tickCounter = 0;

        int colorInt = hexToInt(hexColor);
        DustParticleOptions particle = new DustParticleOptions(colorInt, size);

        double x = client.player.getX();
        double y = client.player.getY(); // feet level
        double z = client.player.getZ();

        for (int i = 0; i < count; i++) {
            double offsetX = (Math.random() - 0.5) * 0.3;
            double offsetY = (Math.random()) * 0.1;
            double offsetZ = (Math.random() - 0.5) * 0.3;
            client.particleEngine.createParticle(
                    particle,
                    x + offsetX, y + offsetY, z + offsetZ,
                    0.0, 0.0, 0.0
            );
        }
    }

    private static int hexToInt(String hex) {
        hex = hex.replace("#", "");
        try {
            return (int) Long.parseLong("FF" + hex, 16);
        } catch (Exception e) {
            return 0xFFFF0000;
        }
    }
}