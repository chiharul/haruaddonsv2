package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * GhastAudioPlayer
 *
 * Plays mono 16-bit PCM audio spatially positioned on the nearest Ghast.
 *
 * PCM data is supplied either by:
 *   (a) loadFromVideo() — called by GhastMediaLoader after MP4 decode (preferred)
 *   (b) loadFromWav()   — legacy fallback if ghast_audio.wav is present
 *
 * Only one source of truth for timing: AL_SEC_OFFSET read from the OpenAL source.
 * GhastSkinAnimator polls getPlaybackOffsetSec() each tick to map this to a frame.
 */
public class GhastAudioPlayer {

    private static final Logger LOGGER = LoggerFactory.getLogger("haruaddon/GhastAudioPlayer");

    // ── Spatial tuning ────────────────────────────────────────────────────────
    private static final float REF_DISTANCE = 8.0f;
    private static final float MAX_DISTANCE = 80.0f;
    private static final float ROLLOFF      = 1.5f;

    // ── OpenAL handles ────────────────────────────────────────────────────────
    private static int     alBuffer      = 0;
    private static int     alSource      = 0;
    private static boolean enabled       = false;
    private static boolean pendingEnable = false;

    private static float pcmDurationSec = 0f;

    // ── Pending PCM (decoded before OpenAL context was ready) ─────────────────
    // When enableWithPcm() is called but alcGetCurrentContext() == 0, we stash
    // the decoded data here so the tick-loop can retry with the real PCM instead
    // of falling back to the WAV path.
    private static byte[] pendingPcmBytes  = null;
    private static int    pendingPcmRate   = 0;
    private static float  pendingPcmDurSec = 0f;

    /** Volume as a 1–200 integer (100 = unity gain). Persisted via ModConfig. */
    public static int volume = 100;

    public static int   getVolume()      { return volume; }
    public static void  setVolume(int v) {
        volume = Math.max(1, Math.min(200, v));
        // Apply immediately to the live source if playing.
        // Must raise AL_MAX_GAIN first — its default of 1.0 clamps AL_GAIN
        // and silently ignores any value above it.
        if (alSource != 0) {
            AL10.alSourcef(alSource, AL10.AL_MAX_GAIN, volumeToGain());
            AL10.alSourcef(alSource, AL10.AL_GAIN, volumeToGain());
        }
    }

    private static float volumeToGain() { return volume / 100f; }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (pendingEnable && org.lwjgl.openal.ALC10.alcGetCurrentContext() != 0L) {
                pendingEnable = false;
                if (pendingPcmBytes != null) {
                    // We have real decoded PCM from the MP4 — use it instead of the WAV fallback
                    byte[] pcm  = pendingPcmBytes;
                    int    rate = pendingPcmRate;
                    float  dur  = pendingPcmDurSec;
                    pendingPcmBytes  = null;
                    pendingPcmRate   = 0;
                    pendingPcmDurSec = 0f;
                    uploadAndPlay(pcm, rate, dur);
                } else {
                    enable();
                }
            }
            if (!enabled) return;
            if (client.level == null || client.player == null) return;
            tickSpatial(client);
        });
    }

    public static boolean isEnabled() { return enabled || pendingEnable || GhastMediaLoader.isLoading(); }

    public static void toggle() {
        if (enabled || pendingEnable || GhastMediaLoader.isLoading()) {
            GhastMediaLoader.cancel();
            disable();
        } else {
            GhastSkinAnimator.toggle();
        }
    }

    // ── Enable ────────────────────────────────────────────────────────────────

    /**
     * Called by GhastMediaLoader after decoding the MP4.
     * PCM must be signed 16-bit LE mono.
     */
    public static void enableWithPcm(byte[] pcmBytes, int sampleRate, float durationSec) {
        if (org.lwjgl.openal.ALC10.alcGetCurrentContext() == 0L) {
            LOGGER.warn("[GhastAudioPlayer] OpenAL not ready during enableWithPcm — deferring.");
            // Stash the decoded PCM so the tick-loop can retry with it rather than
            // falling back to the WAV path.
            pendingPcmBytes  = pcmBytes;
            pendingPcmRate   = sampleRate;
            pendingPcmDurSec = durationSec;
            pendingEnable    = true;
            return;
        }
        cleanup();
        uploadAndPlay(pcmBytes, sampleRate, durationSec);
    }

    /** Called when toggled on manually (no MP4 loaded yet — falls back to WAV). */
    public static void enable() {
        if (enabled) return;

        if (org.lwjgl.openal.ALC10.alcGetCurrentContext() == 0L) {
            pendingEnable = true;
            return;
        }

        // WAV fallback: only used when toggled manually without an MP4 being loaded.
        // GhastMediaLoader.load() calls enableWithPcm() instead.
        Path configDir = FabricLoader.getInstance().getConfigDir().resolve("haruaddon");
        Path wav = configDir.resolve("ghast_audio.wav");
        if (Files.exists(wav)) {
            LOGGER.info("[GhastAudioPlayer] No MP4 loaded; falling back to {}", wav.getFileName());
            try {
                WavData w = WavData.read(wav);
                if (w != null) uploadAndPlay(w.pcm, w.sampleRate, w.durationSec);
            } catch (Exception e) {
                LOGGER.error("[GhastAudioPlayer] WAV fallback failed", e);
            }
        } else {
            LOGGER.warn("[GhastAudioPlayer] No audio source available. Load an MP4 via GhastMediaLoader.");
        }
    }

    public static void disable() {
        enabled        = false;
        pendingEnable  = false;
        pendingPcmBytes  = null;
        pendingPcmRate   = 0;
        pendingPcmDurSec = 0f;
        pcmDurationSec = 0f;
        GhastSkinAnimator.setAudioDuration(0f);
        cleanup();
        LOGGER.info("[GhastAudioPlayer] Disabled.");
    }

    // ── Public sync API ───────────────────────────────────────────────────────

    /** Returns current playback position in seconds, or -1 if not playing. */
    public static float getPlaybackOffsetSec() {
        if (!enabled || alSource == 0) return -1f;
        int state = AL10.alGetSourcei(alSource, AL10.AL_SOURCE_STATE);
        if (state != AL10.AL_PLAYING) return -1f;
        return AL11.alGetSourcef(alSource, AL11.AL_SEC_OFFSET);
    }

    // ── Internal: upload PCM and start playback ───────────────────────────────

    private static void uploadAndPlay(byte[] pcmBytes, int sampleRate, float durationSec) {
        // Flush any pre-existing OpenAL error left by Minecraft itself.
        // checkAL() reads alGetError() which is a sticky flag — if MC left an
        // error in the queue, our very first alGenBuffers check would see it,
        // log a false failure, and abort before creating anything.
        AL10.alGetError();

        // Warn if stereo (can't happen from VideoDecoder which forces -ac 1,
        // but guard for the WAV fallback path)
        if (pcmBytes.length % 2 != 0) {
            LOGGER.error("[GhastAudioPlayer] PCM length is odd — corrupt data?");
            return;
        }

        alBuffer = AL10.alGenBuffers();
        if (checkAL("alGenBuffers")) { cleanup(); return; }

        ByteBuffer buf = ByteBuffer.allocateDirect(pcmBytes.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(pcmBytes).flip();

        AL10.alBufferData(alBuffer, AL10.AL_FORMAT_MONO16, buf, sampleRate);
        if (checkAL("alBufferData")) { cleanup(); return; }

        alSource = AL10.alGenSources();
        if (checkAL("alGenSources")) { cleanup(); return; }

        AL10.alSourcei(alSource, AL10.AL_BUFFER,             alBuffer);
        AL10.alSourcei(alSource, AL10.AL_LOOPING,            AL10.AL_TRUE);
        AL10.alSourcef(alSource, AL10.AL_REFERENCE_DISTANCE, REF_DISTANCE);
        AL10.alSourcef(alSource, AL10.AL_MAX_DISTANCE,       MAX_DISTANCE);
        AL10.alSourcef(alSource, AL10.AL_ROLLOFF_FACTOR,     ROLLOFF);
        AL10.alSourcei(alSource, AL10.AL_SOURCE_RELATIVE,    AL10.AL_FALSE);
        // Raise the gain ceiling before setting gain — AL_MAX_GAIN defaults to 1.0
        // which silently clamps AL_GAIN and prevents any amplification above unity.
        AL10.alSourcef(alSource, AL10.AL_MAX_GAIN,           2.0f); // matches slider max (200/100)
        AL10.alSourcef(alSource, AL10.AL_GAIN,               0.0f); // silent until a ghast is found

        AL10.alSourcePlay(alSource);
        if (checkAL("alSourcePlay")) { cleanup(); return; }

        pcmDurationSec = durationSec;
        enabled = true;

        GhastSkinAnimator.setAudioDuration(durationSec);
        LOGGER.info("[GhastAudioPlayer] Playing — {}Hz mono, {}s", sampleRate, durationSec);
    }

    // ── Per-tick spatial update ───────────────────────────────────────────────

    private static void tickSpatial(Minecraft client) {
        if (alSource == 0) return;

        // Find nearest ghast
        Ghast nearest = null;
        double bestSq = Double.MAX_VALUE;
        for (Entity e : client.level.entitiesForRendering()) {
            if (e instanceof Ghast g) {
                double d = g.distanceToSqr(client.player);
                if (d < bestSq) { bestSq = d; nearest = g; }
            }
        }

        // Keep source always rolling; use gain to silence when no ghast present
        int state = AL10.alGetSourcei(alSource, AL10.AL_SOURCE_STATE);
        if (state != AL10.AL_PLAYING) AL10.alSourcePlay(alSource);

        if (nearest == null) {
            AL10.alSourcef(alSource, AL10.AL_GAIN, 0.0f);
            return;
        }

        // Absolute world position — same coordinate space as MC's Listener
        Vec3 pos = nearest.getPosition(1.0f);
        AL10.alSource3f(alSource, AL10.AL_POSITION,
                (float) pos.x,
                (float)(pos.y + nearest.getBbHeight() / 2.0),
                (float) pos.z);
        AL10.alSourcef(alSource, AL10.AL_MAX_GAIN, volumeToGain());
        AL10.alSourcef(alSource, AL10.AL_GAIN, volumeToGain());
    }

    // ── WAV fallback loader ───────────────────────────────────────────────────

    private record WavData(byte[] pcm, int sampleRate, float durationSec) {
        static WavData read(Path file) {
            try (javax.sound.sampled.AudioInputStream raw =
                         javax.sound.sampled.AudioSystem.getAudioInputStream(file.toFile())) {
                javax.sound.sampled.AudioFormat src = raw.getFormat();
                int rate = (int) src.getSampleRate();

                javax.sound.sampled.AudioFormat target = new javax.sound.sampled.AudioFormat(
                        javax.sound.sampled.AudioFormat.Encoding.PCM_SIGNED,
                        rate, 16, 1, 2, rate, false); // force mono

                try (javax.sound.sampled.AudioInputStream conv =
                             javax.sound.sampled.AudioSystem.getAudioInputStream(target, raw)) {
                    byte[] pcm = conv.readAllBytes();
                    float dur  = (float) pcm.length / (rate * 2f);

                    if (src.getChannels() == 2)
                        LOGGER.warn("[GhastAudioPlayer] WAV was stereo — mixed down to mono for spatialization.");

                    return new WavData(pcm, rate, dur);
                }
            } catch (Exception e) {
                LOGGER.error("[GhastAudioPlayer] Failed to read WAV: {}", e.getMessage());
                return null;
            }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static void cleanup() {
        if (alSource != 0) {
            AL10.alSourceStop(alSource);
            AL10.alDeleteSources(alSource);
            alSource = 0;
        }
        if (alBuffer != 0) {
            AL10.alDeleteBuffers(alBuffer);
            alBuffer = 0;
        }
    }

    private static boolean checkAL(String stage) {
        int err = AL10.alGetError();
        if (err != AL10.AL_NO_ERROR) {
            LOGGER.error("[GhastAudioPlayer] OpenAL error at '{}': 0x{}", stage, Integer.toHexString(err));
            return true;
        }
        return false;
    }
}