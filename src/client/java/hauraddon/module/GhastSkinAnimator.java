package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * GhastSkinAnimator
 *
 * When enabled, intercepts both ghast textures (ghast.png and ghast_shooting.png)
 * and replaces every pink square (6 × 16×16 regions on the 64×32 sheet) with
 * a looping PNG slideshow at 24 fps.
 *
 * Memory strategy (v2): only the scaled region pixels for each frame are kept in
 * memory (one int[] per frame). The two base sheets are kept as a single int[] each.
 * paintFrame() composites on the fly — 6 System.arraycopy calls per sheet — and
 * then uploads. This is O(frame_count × region_pixels) rather than
 * O(frame_count × sheet_pixels × 2), which is ~43× smaller for 512-px frames
 * (32× scale → sheet is 2048×1024, region is 512×512; 2048×1024×2 vs 512×512).
 *
 * Frames are loaded from:
 *   .minecraft/config/haruaddon/ghast_frames/frame_00000.png
 *   .minecraft/config/haruaddon/ghast_frames/frame_00001.png
 *   …
 *
 * Pink-region bounding boxes on the vanilla 64×32 sheet (pixel coords, inclusive):
 *   (16,0)→(31,15)   (32,0)→(47,15)
 *   (0,16)→(15,31)   (16,16)→(31,31)   (32,16)→(47,31)   (48,16)→(63,31)
 */
public class GhastSkinAnimator {

    private static final Logger LOGGER = LoggerFactory.getLogger("haruaddon/GhastSkinAnimator");

    // ── Vanilla sheet dimensions & pink-region bounding boxes ────────────────
    private static final int VANILLA_SHEET_W = 64;
    private static final int VANILLA_SHEET_H = 32;

    private static final int[][] PINK_REGIONS = {
            {16,  0, 31, 15},
            {32,  0, 47, 15},
            { 0, 16, 15, 31},
            {16, 16, 31, 31},
            {32, 16, 47, 31},
            {48, 16, 63, 31},
    };

    private static final int VANILLA_REGION_W = 16;
    private static final int VANILLA_REGION_H = 16;

    // Fallback fps used only when audio sync is unavailable
    private static final long FRAME_DURATION_MS = 1000L / 24; // ~41 ms

    // ── State ────────────────────────────────────────────────────────────────
    private static boolean enabled           = false;
    private static boolean pendingEnable     = false;
    /**
     * Set by ModConfig.load() when the config says the module should be on.
     * Actual decode/enable is deferred until the player joins a world via
     * HaruaddonClient's JOIN listener, guaranteeing the resource manager,
     * OpenAL context, and entity textures are all ready.
     */
    private static boolean wantsToBeEnabled  = false;

    /** Called once by HaruaddonClient when the player joins a world. */
    public static void scheduleEnableOnJoin() {
        if (!wantsToBeEnabled) return;
        wantsToBeEnabled = false;
        if (!enabled && !pendingEnable && !GhastMediaLoader.isLoading()) {
            GhastMediaLoader.load(512);
        }
    }

    /** Called by ModConfig.load() to mark that the module should start on world join. */
    public static void setWantsToBeEnabled(boolean v) { wantsToBeEnabled = v; }

    private static int scale          = 1;
    private static int scaledRegionW  = VANILLA_REGION_W;
    private static int scaledRegionH  = VANILLA_REGION_H;
    private static int sheetW, sheetH; // scaled sheet dimensions

    /**
     * One int[] per frame: scaledRegionW × scaledRegionH ABGR pixels.
     * This is ALL we keep per-frame. Memory cost at 512-px frames, 100 frames:
     *   100 × 512×512 × 4 bytes = ~100 MB  (vs ~3 GB with the old baked approach).
     */
    private static List<int[]> frameRegionPixels = new ArrayList<>();
    private static int frameCount = 0;

    /**
     * Base sheets — kept as flat int[] arrays (sheetW × sheetH) for fast arraycopy.
     * Two arrays, loaded once at enable time, never reallocated.
     */
    private static int[] baseGhastPixels    = null;
    private static int[] baseShootingPixels = null;

    /**
     * Scratch buffers: one per sheet, reused every frame to avoid allocating
     * a fresh array on every paintFrame() call.
     */
    private static int[] scratchGhast    = null;
    private static int[] scratchShooting = null;

    /**
     * Direct (off-heap) long pointers into each NativeImage's pixel buffer.
     * Obtained once at enable time via NativeImage.getPointer().
     * Used by uploadSheet() for a single MemoryUtil.memCopy instead of
     * 2M individual setColorArgb calls.
     */
    private static long nativePointerGhast    = 0L;
    private static long nativePointerShooting = 0L;

    private static int  currentFrame    = 0;
    private static long lastFrameTimeMs = 0;

    /**
     * Total duration of the audio clip in seconds, supplied by GhastAudioPlayer
     * so we can map AL_SEC_OFFSET → frame index.  0 means audio sync is inactive
     * and we fall back to the wall-clock timer.
     */
    private static float audioDurationSec = 0f;

    // Dynamic textures that we overwrite each frame
    private static DynamicTexture dynGhast         = null;
    private static DynamicTexture dynGhastShooting = null;

    public static final Identifier ID_GHAST =
            Identifier.fromNamespaceAndPath("hauraddon", "dynamic/ghast_animated");
    public static final Identifier ID_GHAST_SHOOTING =
            Identifier.fromNamespaceAndPath("hauraddon", "dynamic/ghast_shooting_animated");

    private static final String VANILLA_GHAST          = "textures/entity/ghast/ghast.png";
    private static final String VANILLA_GHAST_SHOOTING = "textures/entity/ghast/ghast_shooting.png";

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Retry deferred enable each tick until the resource manager is ready
            if (pendingEnable && !GhastMediaLoader.isLoading()
                    && Minecraft.getInstance().getResourceManager() != null) {
                pendingEnable = false;
                enable();
            }
            if (!enabled || client.level == null) return;
            tickAnimation(client);
        });
    }

    public static boolean isEnabled() { return enabled || wantsToBeEnabled || GhastMediaLoader.isLoading(); }

    public static void toggle() {
        if (enabled || wantsToBeEnabled || GhastMediaLoader.isLoading()) {
            wantsToBeEnabled = false;
            GhastMediaLoader.cancel();
            disable();
            return;
        }
        GhastMediaLoader.load(512);
    }

    // ── Enable / Disable ──────────────────────────────────────────────────────

    public static void enable() {
        Minecraft client = Minecraft.getInstance();

        if (client.getResourceManager() == null) {
            pendingEnable = true;
            return;
        }

        // 1. Load frame PNGs as raw region pixel arrays (sets scale / scaledRegionW/H)
        List<int[]> regionFrames = loadFrames();
        if (regionFrames.isEmpty()) {
            LOGGER.warn("[GhastSkinAnimator] No frames found – staying disabled.");
            GhastMediaLoader.notifyMissingMedia();
            return;
        }

        sheetW = VANILLA_SHEET_W * scale;
        sheetH = VANILLA_SHEET_H * scale;

        // 2. Load and upscale base vanilla sheets into int[] for fast compositing.
        //    These are kept in memory permanently while enabled — just two arrays.
        try {
            NativeImage vg  = loadVanillaTexture(client, VANILLA_GHAST);
            NativeImage vgs = loadVanillaTexture(client, VANILLA_GHAST_SHOOTING);
            baseGhastPixels    = readAndUpscaleSheet(vg);
            baseShootingPixels = readAndUpscaleSheet(vgs);
            vg.close();
            vgs.close();
        } catch (IOException e) {
            LOGGER.error("[GhastSkinAnimator] Failed to load vanilla ghast textures", e);
            return;
        }

        // 3. Store the frame region pixels. No pre-baking of full sheets.
        frameRegionPixels.clear();
        frameRegionPixels.addAll(regionFrames);
        frameCount = frameRegionPixels.size();

        // 4. Allocate reusable scratch buffers (one per sheet, size = full sheet).
        scratchGhast    = new int[sheetW * sheetH];
        scratchShooting = new int[sheetW * sheetH];

        // 5. Register dynamic textures by painting frame 0 into the scratch buffers.
        compositeIntoScratch(frameRegionPixels.get(0));
        dynGhast         = registerDynamic(client, ID_GHAST,          scratchGhast);
        dynGhastShooting = registerDynamic(client, ID_GHAST_SHOOTING,  scratchShooting);

        // 6. Cache the native (off-heap) pointer for each NativeImage so uploadSheet()
        //    can use a single MemoryUtil.memCopy instead of millions of setColorArgb calls.
        nativePointerGhast    = nativeImagePointer(dynGhast.getPixels());
        nativePointerShooting = nativeImagePointer(dynGhastShooting.getPixels());

        currentFrame    = 0;
        lastFrameTimeMs = System.currentTimeMillis();
        audioDurationSec = 0f;

        enabled = true;

        long regionBytes = (long) scaledRegionW * scaledRegionH * 4;
        long totalMB     = (regionBytes * frameCount) / (1024 * 1024);
        LOGGER.info("[GhastSkinAnimator] Enabled – {} frames, {}× scale ({} × {} sheet). "
                        + "Frame store: ~{} MB (region pixels only, no pre-baked sheets).",
                frameCount, scale, sheetW, sheetH, totalMB);
    }

    private static void disable() {
        Minecraft client = Minecraft.getInstance();
        enabled = false;

        if (dynGhast != null) {
            client.getTextureManager().release(ID_GHAST);
            dynGhast.close();
            dynGhast = null;
        }
        if (dynGhastShooting != null) {
            client.getTextureManager().release(ID_GHAST_SHOOTING);
            dynGhastShooting.close();
            dynGhastShooting = null;
        }

        frameRegionPixels.clear();
        baseGhastPixels    = null;
        baseShootingPixels = null;
        scratchGhast       = null;
        scratchShooting    = null;
        nativePointerGhast    = 0L;
        nativePointerShooting = 0L;
        frameCount         = 0;
        scale              = 1;

        LOGGER.info("[GhastSkinAnimator] Disabled.");
    }

    /**
     * Called by GhastMediaLoader after MP4 decode.
     * Frames are already targetPx×targetPx ABGR int[] arrays — same format
     * as the PNG loader produces, so the rest of the pipeline is identical.
     * fps is used to derive audioDurationSec cross-check only; actual sync
     * is driven by GhastAudioPlayer.getPlaybackOffsetSec() / AL_SEC_OFFSET.
     */
    public static void enableWithFrames(java.util.List<int[]> decodedFrames, double fps) {
        Minecraft client = Minecraft.getInstance();
        if (client.getResourceManager() == null) {
            pendingEnable = true;
            return;
        }

        // Derive scale from the frame pixel size (frames are square: targetPx × targetPx)
        if (decodedFrames.isEmpty()) {
            LOGGER.warn("[GhastSkinAnimator] enableWithFrames() called with empty frame list.");
            return;
        }

        int framePixels = decodedFrames.get(0).length; // targetPx * targetPx
        int targetPx    = (int) Math.round(Math.sqrt(framePixels));
        int raw         = targetPx / VANILLA_REGION_W;
        scale           = Integer.highestOneBit(Math.max(1, Math.min(raw, 64)));
        scaledRegionW   = VANILLA_REGION_W * scale;
        scaledRegionH   = VANILLA_REGION_H * scale;
        sheetW          = VANILLA_SHEET_W * scale;
        sheetH          = VANILLA_SHEET_H * scale;

        LOGGER.info("[GhastSkinAnimator] enableWithFrames: {} frames, {}px → {}× scale",
                decodedFrames.size(), targetPx, scale);

        // Load vanilla base sheets
        try {
            NativeImage vg  = loadVanillaTexture(client, VANILLA_GHAST);
            NativeImage vgs = loadVanillaTexture(client, VANILLA_GHAST_SHOOTING);
            baseGhastPixels    = readAndUpscaleSheet(vg);
            baseShootingPixels = readAndUpscaleSheet(vgs);
            vg.close();
            vgs.close();
        } catch (java.io.IOException e) {
            LOGGER.error("[GhastSkinAnimator] Failed to load vanilla ghast textures", e);
            return;
        }

        frameRegionPixels.clear();
        frameRegionPixels.addAll(decodedFrames);
        frameCount = frameRegionPixels.size();

        scratchGhast    = new int[sheetW * sheetH];
        scratchShooting = new int[sheetW * sheetH];

        compositeIntoScratch(frameRegionPixels.get(0));
        dynGhast         = registerDynamic(client, ID_GHAST,         scratchGhast);
        dynGhastShooting = registerDynamic(client, ID_GHAST_SHOOTING, scratchShooting);

        nativePointerGhast    = nativeImagePointer(dynGhast.getPixels());
        nativePointerShooting = nativeImagePointer(dynGhastShooting.getPixels());

        currentFrame     = 0;
        lastFrameTimeMs  = System.currentTimeMillis();
        // audioDurationSec will be set by GhastAudioPlayer.enableWithPcm() → setAudioDuration()

        enabled = true;
        LOGGER.info("[GhastSkinAnimator] Enabled via MP4 — {} frames @ {} fps.", frameCount, fps);
    }

    // ── Tick ──────────────────────────────────────────────────────────────────

    private static void tickAnimation(Minecraft client) {
        if (frameCount == 0 || dynGhast == null) return;

        int nextFrame;

        if (audioDurationSec > 0f) {
            // ── Audio-driven sync ─────────────────────────────────────────────
            // Read the current playback offset from OpenAL and map it directly
            // to a frame index.  This keeps visuals perfectly in-step with audio
            // regardless of tick rate jitter.
            float offsetSec = GhastAudioPlayer.getPlaybackOffsetSec();
            if (offsetSec < 0f) {
                // Source not created yet or genuinely stopped — use wall-clock
                // fallback so the animation doesn't freeze.
                long now = System.currentTimeMillis();
                if (now - lastFrameTimeMs < FRAME_DURATION_MS) return;
                lastFrameTimeMs += FRAME_DURATION_MS;
                if (now - lastFrameTimeMs > FRAME_DURATION_MS) lastFrameTimeMs = now;
                nextFrame = (currentFrame + 1) % frameCount;
            } else {
                // Wrap offset within the clip duration, then scale to frame index.
                // Do NOT skip painting when nextFrame == currentFrame here — at low
                // offsets (start of loop) the computed frame is 0 which matches the
                // initial currentFrame=0, and the old early-return froze the animation
                // on frame 0 for the entire first play-through.
                float loopPos = offsetSec % audioDurationSec;
                nextFrame = (int) (loopPos / audioDurationSec * frameCount) % frameCount;
                if (nextFrame == currentFrame) return;
                currentFrame = nextFrame;
                paintFrame(currentFrame);
                return;
            }
        } else {
            // ── Wall-clock fallback (no audio loaded / audio disabled) ────────
            long now = System.currentTimeMillis();
            if (now - lastFrameTimeMs < FRAME_DURATION_MS) return;
            lastFrameTimeMs += FRAME_DURATION_MS;
            if (now - lastFrameTimeMs > FRAME_DURATION_MS) lastFrameTimeMs = now;
            nextFrame = (currentFrame + 1) % frameCount;
        }

        if (nextFrame == currentFrame) return;
        currentFrame = nextFrame;
        paintFrame(currentFrame);
    }

    /**
     * Called by GhastAudioPlayer once the audio buffer is loaded so we can
     * sync frame timing to the clip length.
     *
     * @param durationSec total PCM duration in seconds (0 to disable audio sync)
     */
    public static void setAudioDuration(float durationSec) {
        audioDurationSec = durationSec;
        LOGGER.info("[GhastSkinAnimator] Audio duration set to {}s – sync {}.",
                durationSec, durationSec > 0f ? "ENABLED" : "DISABLED (wall-clock fallback)");
    }

    // ── Painting (hot path) ───────────────────────────────────────────────────

    /**
     * Composites the given frame's region pixels into both scratch buffers,
     * then uploads each to the GPU. No heap allocation — reuses scratch arrays.
     *
     * Cost per call:
     *   - 2× System.arraycopy of sheetW*sheetH ints  (copy base → scratch)
     *   - 6×2 System.arraycopy of scaledRegionW ints per row (stamp regions)
     *   - 2× NativeImage pixel write + GPU upload
     */
    private static void paintFrame(int f) {
        compositeIntoScratch(frameRegionPixels.get(f));
        uploadSheet(dynGhast,         scratchGhast,    nativePointerGhast);
        uploadSheet(dynGhastShooting, scratchShooting, nativePointerShooting);
    }

    /**
     * Copies both base sheets into the scratch buffers and stamps all 6
     * pink regions with the given region pixel array. Called on the tick thread.
     */
    private static void compositeIntoScratch(int[] regionPixels) {
        System.arraycopy(baseGhastPixels,    0, scratchGhast,    0, sheetW * sheetH);
        System.arraycopy(baseShootingPixels, 0, scratchShooting, 0, sheetW * sheetH);
        stampRegions(scratchGhast,    regionPixels);
        stampRegions(scratchShooting, regionPixels);
    }

    /**
     * Stamps all 6 pink regions into a sheet buffer using bulk row copies.
     */
    private static void stampRegions(int[] sheet, int[] regionPixels) {
        for (int[] region : PINK_REGIONS) {
            int rx1 = region[0] * scale;
            int ry1 = region[1] * scale;

            for (int py = 0; py < scaledRegionH; py++) {
                int srcRow = py * scaledRegionW;
                int dstRow = (ry1 + py) * sheetW + rx1;
                System.arraycopy(regionPixels, srcRow, sheet, dstRow, scaledRegionW);
            }
        }
    }

    private static void uploadSheet(DynamicTexture dyn, int[] pixels, long nativePtr) {
        if (dyn == null || nativePtr == 0L) return;

        // Write the entire scratch buffer to the NativeImage's off-heap memory in one
        // native copy — no per-pixel Java calls, no division/modulo, no GC pressure.
        // pixels.length * 4 bytes = full sheet in ABGR.
        MemoryUtil.memIntBuffer(nativePtr, pixels.length).put(0, pixels);
        dyn.upload();
    }

    // ── Frame Loading ─────────────────────────────────────────────────────────

    /**
     * Loads all frame_NNNNN.png files. Returns one int[] per frame containing
     * scaledRegionW × scaledRegionH ABGR pixels (in NativeImage's native layout).
     * Sets scale / scaledRegionW / scaledRegionH from the first frame's resolution.
     */
    private static List<int[]> loadFrames() {
        List<int[]> frames = new ArrayList<>();

        Path framesDir = FabricLoader.getInstance().getConfigDir()
                .resolve("haruaddon")
                .resolve("ghast_frames");

        if (!Files.isDirectory(framesDir)) {
            LOGGER.warn("[GhastSkinAnimator] Frames dir not found: {}", framesDir);
            return frames;
        }

        int index = 0;
        while (true) {
            String name = String.format("frame_%05d.png", index);
            Path   file = framesDir.resolve(name);
            if (!Files.exists(file)) break;

            try (InputStream is = Files.newInputStream(file)) {
                NativeImage src = NativeImage.read(is);

                if (index == 0) {
                    int frameSize = Math.min(src.getWidth(), src.getHeight());
                    int raw = frameSize / VANILLA_REGION_W;
                    scale         = Integer.highestOneBit(Math.max(1, Math.min(raw, 64)));
                    scaledRegionW = VANILLA_REGION_W * scale;
                    scaledRegionH = VANILLA_REGION_H * scale;
                    LOGGER.info("[GhastSkinAnimator] Frame size {}×{} → {}× scale, region {}×{}",
                            src.getWidth(), src.getHeight(), scale, scaledRegionW, scaledRegionH);
                }

                // Bilinear-scale to scaledRegionW × scaledRegionH, keep native ABGR layout
                int[] scaled = bilinearScale(src, scaledRegionW, scaledRegionH);
                src.close();
                frames.add(scaled);
                index++;

            } catch (IOException e) {
                LOGGER.warn("[GhastSkinAnimator] Failed to read {}: {}", file, e.getMessage());
                break;
            }
        }
        return frames;
    }

    // ── Sheet helpers ──────────────────────────────────────────────────────────

    /**
     * Reads the NativeImage into an int[] and upscales by {@code scale} using
     * nearest-neighbour. Returns an array of sheetW × sheetH pixels in ABGR layout.
     */
    private static int[] readAndUpscaleSheet(NativeImage src) {
        int dstW = src.getWidth()  * scale;
        int dstH = src.getHeight() * scale;
        int[] dst = new int[dstW * dstH];

        for (int dy = 0; dy < dstH; dy++) {
            int srcY = dy / scale;
            for (int dx = 0; dx < dstW; dx++) {
                dst[dy * dstW + dx] = src.getPixel(dx / scale, srcY);
            }
        }
        return dst;
    }

    // ── Bilinear scaling ──────────────────────────────────────────────────────

    /**
     * Scales {@code src} to {@code dstW × dstH} using bilinear interpolation.
     *
     * NativeImage stores pixels as ABGR. getColorArgb() returns that raw layout,
     * so bits 0–7 = blue, 8–15 = green, 16–23 = red, 24–31 = alpha.
     * We blend each channel independently using the correct bit positions.
     */
    private static int[] bilinearScale(NativeImage src, int dstW, int dstH) {
        int srcW = src.getWidth();
        int srcH = src.getHeight();
        int[] out = new int[dstW * dstH];

        for (int dy = 0; dy < dstH; dy++) {
            float fy = (dy + 0.5f) * srcH / dstH - 0.5f;
            int y0 = Math.max(0, Math.min(srcH - 1, (int) Math.floor(fy)));
            int y1 = Math.max(0, Math.min(srcH - 1, y0 + 1));
            float wy = fy - (float) Math.floor(fy);

            for (int dx = 0; dx < dstW; dx++) {
                float fx = (dx + 0.5f) * srcW / dstW - 0.5f;
                int x0 = Math.max(0, Math.min(srcW - 1, (int) Math.floor(fx)));
                int x1 = Math.max(0, Math.min(srcW - 1, x0 + 1));
                float wx = fx - (float) Math.floor(fx);

                int c00 = src.getPixel(x0, y0);
                int c10 = src.getPixel(x1, y0);
                int c01 = src.getPixel(x0, y1);
                int c11 = src.getPixel(x1, y1);

                int b0 = blendChannel(c00, c10, c01, c11, 0,  wx, wy);
                int b1 = blendChannel(c00, c10, c01, c11, 8,  wx, wy);
                int b2 = blendChannel(c00, c10, c01, c11, 16, wx, wy);
                int b3 = blendChannel(c00, c10, c01, c11, 24, wx, wy);

                out[dy * dstW + dx] = (b3 << 24) | (b2 << 16) | (b1 << 8) | b0;
            }
        }
        return out;
    }

    /** Bilinear-blends one 8-bit channel (extracted at {@code shift}) across four corner pixels. */
    private static int blendChannel(int c00, int c10, int c01, int c11, int shift, float wx, float wy) {
        int v00 = (c00 >> shift) & 0xFF;
        int v10 = (c10 >> shift) & 0xFF;
        int v01 = (c01 >> shift) & 0xFF;
        int v11 = (c11 >> shift) & 0xFF;
        float top    = v00 + wx * (v10 - v00);
        float bottom = v01 + wx * (v11 - v01);
        return Math.round(top + wy * (bottom - top));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Reads the private {@code pointer} field from a {@link NativeImage} via reflection.
     * NativeImage stores pixels in off-heap memory; this gives us the raw address so
     * we can bulk-copy with {@link MemoryUtil} instead of calling setColorArgb per pixel.
     *
     * The field is resolved and cached the first time this is called. It is named
     * "pointer" in intermediary/yarn mappings for 1.21.x.
     */
    private static Field nativeImagePointerField = null;

    private static long nativeImagePointer(NativeImage img) {
        return img.getPointer();   // public in 26.2 (field "pixels")
    }

    private static NativeImage loadVanillaTexture(Minecraft client, String path) throws IOException {
        try (InputStream is = client.getResourceManager()
                .getResourceOrThrow(Identifier.withDefaultNamespace(path))
                .open()) {
            return NativeImage.read(is);
        }
    }

    private static DynamicTexture registerDynamic(
            Minecraft client, Identifier id, int[] pixels) {
        NativeImage img = new NativeImage(sheetW, sheetH, false);
        // Bulk-copy the pixel array into the NativeImage's off-heap buffer.
        MemoryUtil.memIntBuffer(nativeImagePointer(img), pixels.length).put(0, pixels);
        DynamicTexture tex = new DynamicTexture(id::toString, img);
        client.getTextureManager().register(id, tex);
        return tex;
    }
}