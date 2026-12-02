package hauraddon.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLSurface;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_Surface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Sets the window icon right after Minecraft finishes init, bypassing the
 * resource-pack based Window#setIcon. 26.3 uses SDL3, so the icons become
 * SDL surfaces (the larger one primary, the rest as alternate images).
 */
@Mixin(Minecraft.class)
public class MixinWindowIcon {

    @Shadow
    private Window window;

    /** SDL_PIXELFORMAT_ABGR8888 — NativeImage's RGBA byte order; same value Window uses. */
    private static final int PIXEL_FORMAT = 376840196;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void hauraddon_setCustomWindowIcon(CallbackInfo ci) {
        List<NativeImage> images = new ArrayList<>();
        SDL_Surface primary = null;
        try {
            for (String path : new String[] { "/icons/icon_32x32.png", "/icons/icon_16x16.png" }) {
                try (InputStream is = MixinWindowIcon.class.getResourceAsStream(path)) {
                    if (is == null) continue;
                    NativeImage img = NativeImage.read(is);
                    images.add(img);
                    SDL_Surface s = SDLSurface.SDL_CreateSurfaceFrom(img.getWidth(), img.getHeight(), PIXEL_FORMAT,
                            img.getPixelBytes(), img.getWidth() * 4);
                    if (s == null) continue;
                    if (primary == null) primary = s;
                    else { SDLSurface.SDL_AddSurfaceAlternateImage(primary, s); SDLSurface.SDL_DestroySurface(s); }
                } catch (Exception e) {
                    System.out.println("[HaruAddon] Could not load icon " + path + ": " + e.getMessage());
                }
            }
            if (primary != null) SDLVideo.SDL_SetWindowIcon(window.handle(), primary);
        } catch (Throwable t) {
            System.out.println("[HaruAddon] Failed to set window icon: " + t.getMessage());
        } finally {
            if (primary != null) SDLSurface.SDL_DestroySurface(primary);
            images.forEach(NativeImage::close);
        }
    }
}
