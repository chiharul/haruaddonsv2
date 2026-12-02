package hauraddon.module;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * GhastMediaLoader
 *
 * Finds the MP4 in config/haruaddon/, decodes it on a background thread via
 * VideoDecoder (FFmpeg), then feeds frames to GhastSkinAnimator and PCM to
 * GhastAudioPlayer. Both modules share the same decode result, guaranteeing sync.
 *
 * Drop your video as:
 *   .minecraft/config/haruaddon/ghast_video.mp4   (or .mkv, .webm, .avi, .mov)
 *
 * FFmpeg must be on your PATH or placed as:
 *   .minecraft/config/haruaddon/ffmpeg.exe
 */
public class GhastMediaLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger("haruaddon/GhastMediaLoader");

    private static final String[] VIDEO_EXTENSIONS = {
            "ghast_video.mp4", "ghast_video.mkv", "ghast_video.webm",
            "ghast_video.avi", "ghast_video.mov"
    };

    private static volatile boolean loading = false;
    private static Thread decoderThread = null;

    // ── Public API ────────────────────────────────────────────────────────────

    public static boolean isLoading() { return loading; }

    /**
     * Starts an async decode. Safe to call from the main thread.
     * No-op if already loading.
     */
    public static void load(int targetPx) {
        if (loading) return;

        Path configDir = FabricLoader.getInstance().getConfigDir().resolve("haruaddon");
        Path videoFile = findVideo(configDir);

        if (videoFile == null) {
            LOGGER.warn("[GhastMediaLoader] No video file found in {}.", configDir);
            LOGGER.warn("[GhastMediaLoader] Place your video as: {}/ghast_video.mp4", configDir);
            LOGGER.warn("[GhastMediaLoader] Falling back to PNG frame sequence + WAV (legacy mode).");
            GhastSkinAnimator.enable();
            GhastAudioPlayer.enable();
            return;
        }

        loading = true;
        LOGGER.info("[GhastMediaLoader] Starting decode of {} at {}px", videoFile.getFileName(), targetPx);

        decoderThread = new Thread(() -> {
            try {
                VideoDecoder.Result result = VideoDecoder.decode(videoFile, targetPx);

                if (!loading) {
                    // Was cancelled while decoding
                    LOGGER.info("[GhastMediaLoader] Decode finished but was cancelled — discarding.");
                    return;
                }

                LOGGER.info("[GhastMediaLoader] Decode complete: {} frames @ {} fps, {}s",
                        result.frames().size(), result.fps(), result.durationSec());

                Minecraft.getInstance().execute(() -> {
                    if (!loading) return; // cancelled between decode and apply
                    loading = false;
                    applyResult(result);
                });

            } catch (InterruptedException e) {
                LOGGER.info("[GhastMediaLoader] Decode interrupted (cancelled).");
                loading = false;
            } catch (Exception e) {
                LOGGER.error("[GhastMediaLoader] Decode failed: {}", e.getMessage(), e);
                LOGGER.warn("[GhastMediaLoader] Falling back to legacy PNG + WAV mode.");
                loading = false;
                Minecraft.getInstance().execute(() -> {
                    GhastSkinAnimator.enable();
                    GhastAudioPlayer.enable();
                });
            }
        }, "haruaddon-video-decoder");

        decoderThread.setDaemon(true);
        decoderThread.start();
    }

    /**
     * Cancels any in-progress decode and resets state.
     * Called by GhastSkinAnimator.disable() and GhastAudioPlayer.disable().
     */
    public static void cancel() {
        if (!loading) return;
        loading = false;

        // Kill the FFmpeg subprocess if one is running
        Process active = VideoDecoder.activeProcess;
        if (active != null && active.isAlive()) {
            active.destroyForcibly();
            LOGGER.info("[GhastMediaLoader] Killed active FFmpeg process.");
        }

        // Interrupt the decoder thread
        if (decoderThread != null && decoderThread.isAlive()) {
            decoderThread.interrupt();
        }
        decoderThread = null;
        LOGGER.info("[GhastMediaLoader] Decode cancelled.");
    }

    // ── Apply result on main thread ───────────────────────────────────────────

    private static void applyResult(VideoDecoder.Result result) {
        GhastSkinAnimator.enableWithFrames(result.frames(), result.fps());
        GhastAudioPlayer.enableWithPcm(
                result.audioPcm(),
                result.audioSampleRate(),
                result.durationSec()
        );
        LOGGER.info("[GhastMediaLoader] Both modules started.");
    }

    /** Tells the player in chat why CustomGhast could not turn on. */
    public static void notifyMissingMedia() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("haruaddon");
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.gui.hud.getChat().addClientSystemMessage(net.minecraft.network.chat.Component.literal(
                "§7[haruaddon] §cCustomGhast: no media found. §7Put §fghast_video.mp4§7 "
              + "(needs ffmpeg) or a §fghast_frames§7 folder + §fghast_audio.wav§7 in §f" + dir)));
    }

    // ── File search ───────────────────────────────────────────────────────────

    private static Path findVideo(Path dir) {
        for (String name : VIDEO_EXTENSIONS) {
            Path p = dir.resolve(name);
            if (Files.exists(p)) return p;
        }
        return null;
    }
}