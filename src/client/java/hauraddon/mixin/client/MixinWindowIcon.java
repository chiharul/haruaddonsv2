package hauraddon.mixin.client;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.Window;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Sets the GLFW window icon directly after Minecraft finishes init,
 * bypassing the ResourcePack-based Window#setIcon entirely.
 */
@Mixin(Minecraft.class)
public class MixinWindowIcon {

    @Shadow
    private Window window;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void hauraddon_setCustomWindowIcon(CallbackInfo ci) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            // Try both sizes; fall back gracefully if either is missing
            GLFWImage.Buffer icons = loadIcons(stack,
                    new String[]{"/icons/icon_32x32.png", "/icons/icon_16x16.png"});
            if (icons != null) {
                GLFW.glfwSetWindowIcon(window.handle(), icons);
            }
        } catch (Exception e) {
            System.out.println("[HaruAddon] Failed to set window icon: " + e.getMessage());
        }
    }

    private static GLFWImage.Buffer loadIcons(MemoryStack stack, String[] paths) {
        // Count how many we can actually load
        int count = 0;
        for (String path : paths) {
            if (MixinWindowIcon.class.getResourceAsStream(path) != null) count++;
        }
        if (count == 0) return null;

        GLFWImage.Buffer buffer = GLFWImage.malloc(count, stack);
        int idx = 0;
        for (String path : paths) {
            InputStream is = MixinWindowIcon.class.getResourceAsStream(path);
            if (is == null) continue;
            try {
                BufferedImage img = ImageIO.read(is);
                int w = img.getWidth(), h = img.getHeight();
                int[] pixels = img.getRGB(0, 0, w, h, null, 0, w);

                // GLFW wants RGBA bytes
                ByteBuffer pixelBuf = stack.malloc(w * h * 4);
                for (int pixel : pixels) {
                    pixelBuf.put((byte)((pixel >> 16) & 0xFF)); // R
                    pixelBuf.put((byte)((pixel >> 8)  & 0xFF)); // G
                    pixelBuf.put((byte)( pixel        & 0xFF)); // B
                    pixelBuf.put((byte)((pixel >> 24) & 0xFF)); // A
                }
                pixelBuf.flip();

                buffer.position(idx).width(w).height(h).pixels(pixelBuf);
                idx++;
            } catch (Exception e) {
                System.out.println("[HaruAddon] Could not load icon " + path + ": " + e.getMessage());
            }
        }
        buffer.position(0);
        return buffer;
    }
}