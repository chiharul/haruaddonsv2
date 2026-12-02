package hauraddon.module;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * VideoDecoder
 *
 * Decodes an MP4 (or any FFmpeg-supported video) into:
 *   - a list of ABGR int[] arrays (one per frame, scaled to targetSize×targetSize)
 *   - a signed 16-bit mono PCM byte array + sample rate
 *   - the exact frame rate as a double
 *
 * Two-pass strategy to avoid pipe deadlock:
 *   Pass 1: audio only → temp file   (fast, small output)
 *   Pass 2: video only → stdout      (large; read on calling thread)
 *
 * Keeping them separate eliminates the stdout-fill deadlock that occurs when
 * FFmpeg tries to write both streams simultaneously.
 */
public class VideoDecoder {

    private static final Logger LOGGER = LoggerFactory.getLogger("haruaddon/VideoDecoder");

    // The currently running FFmpeg process — held so GhastMediaLoader can kill it on disable
    static volatile Process activeProcess = null;

    public record Result(
            List<int[]> frames,
            byte[]      audioPcm,
            int         audioSampleRate,
            double      fps,
            float       durationSec
    ) {}

    // ── Public entry point ────────────────────────────────────────────────────

    public static Result decode(Path videoPath, int targetPx)
            throws IOException, InterruptedException {

        String ffmpeg = findFFmpeg(videoPath.getParent());
        double fps    = probeFrameRate(ffmpeg, videoPath);
        LOGGER.info("[VideoDecoder] Detected fps={}", fps);

        // Pass 1: extract audio to temp file
        Path tempAudio = Files.createTempFile("haruaddon_audio_", ".raw");
        try {
            extractAudio(ffmpeg, videoPath, tempAudio);
            byte[] audioPcm = Files.readAllBytes(tempAudio);
            LOGGER.info("[VideoDecoder] Audio: {} bytes ({} samples at 44100 Hz)",
                    audioPcm.length, audioPcm.length / 2);

            // Pass 2: extract video frames from stdout
            List<int[]> frames = extractVideoFrames(ffmpeg, videoPath, targetPx);

            float durationSec = (float) frames.size() / (float) fps;
            LOGGER.info("[VideoDecoder] Done: {} frames, {:.3f}s", frames.size(), durationSec);

            return new Result(frames, audioPcm, 44100, fps, durationSec);
        } finally {
            Files.deleteIfExists(tempAudio);
        }
    }

    // ── FFmpeg location ───────────────────────────────────────────────────────

    static String findFFmpeg(Path configDir) throws IOException {
        // 1. Bundled in config/haruaddon/
        for (String name : new String[]{"ffmpeg.exe", "ffmpeg"}) {
            Path p = configDir.resolve(name);
            if (Files.exists(p)) {
                LOGGER.info("[VideoDecoder] Using bundled FFmpeg: {}", p);
                return p.toAbsolutePath().toString();
            }
        }
        // 2. System PATH
        try {
            Process test = new ProcessBuilder("ffmpeg", "-version")
                    .redirectErrorStream(true).start();
            test.getInputStream().transferTo(OutputStream.nullOutputStream());
            test.waitFor();
            if (test.exitValue() == 0) {
                LOGGER.info("[VideoDecoder] Using system FFmpeg from PATH.");
                return "ffmpeg";
            }
        } catch (Exception ignored) {}

        throw new IOException(
                "FFmpeg not found. Place ffmpeg.exe in config/haruaddon/ or install it on your PATH.\n" +
                        "Download: https://ffmpeg.org/download.html"
        );
    }

    // ── Frame rate probe ──────────────────────────────────────────────────────

    private static double probeFrameRate(String ffmpeg, Path video)
            throws IOException, InterruptedException {
        Process p = new ProcessBuilder(ffmpeg, "-i", video.toAbsolutePath().toString())
                .redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes());
        p.waitFor();

        for (String line : output.split("\n")) {
            if (!line.contains("Video:")) continue;
            Matcher m;
            m = Pattern.compile("([\\d.]+) fps").matcher(line);
            if (m.find()) return Double.parseDouble(m.group(1));
            m = Pattern.compile("(\\d+)/(\\d+)\\s+fps").matcher(line);
            if (m.find()) return (double) Long.parseLong(m.group(1)) / Long.parseLong(m.group(2));
            m = Pattern.compile("([\\d.]+) tbr").matcher(line);
            if (m.find()) return Double.parseDouble(m.group(1));
        }
        LOGGER.warn("[VideoDecoder] Could not detect fps; defaulting to 24.");
        return 24.0;
    }

    // ── Pass 1: audio → temp file ─────────────────────────────────────────────

    private static void extractAudio(String ffmpeg, Path video, Path outFile)
            throws IOException, InterruptedException {

        // -y: overwrite temp file without asking
        ProcessBuilder pb = new ProcessBuilder(
                ffmpeg, "-y",
                "-i", video.toAbsolutePath().toString(),
                "-map", "0:a:0",
                "-f", "s16le", "-ar", "44100", "-ac", "1",
                outFile.toAbsolutePath().toString()
        ).redirectErrorStream(true); // merge stderr so we can log it

        Process proc = pb.start();
        activeProcess = proc;

        // Drain stdout/stderr on a thread so the process doesn't block
        AtomicReference<String> ffmpegLog = new AtomicReference<>("");
        Thread drainer = new Thread(() -> {
            try { ffmpegLog.set(new String(proc.getInputStream().readAllBytes())); }
            catch (IOException ignored) {}
        }, "haruaddon-ffmpeg-audio-drain");
        drainer.setDaemon(true);
        drainer.start();

        proc.waitFor();
        drainer.join(5000);
        activeProcess = null;

        if (proc.exitValue() != 0) {
            LOGGER.error("[VideoDecoder] FFmpeg audio pass failed (exit {}):\n{}",
                    proc.exitValue(), ffmpegLog.get());
            throw new IOException("FFmpeg audio extraction failed (exit " + proc.exitValue() + ")");
        }
        LOGGER.info("[VideoDecoder] Audio pass complete.");
    }

    // ── Pass 2: video frames → stdout ─────────────────────────────────────────

    private static List<int[]> extractVideoFrames(String ffmpeg, Path video, int targetPx)
            throws IOException, InterruptedException {

        ProcessBuilder pb = new ProcessBuilder(
                ffmpeg,
                "-i", video.toAbsolutePath().toString(),
                "-map", "0:v:0",
                "-f", "rawvideo",
                "-pix_fmt", "rgb24",
                "-vf", "scale=" + targetPx + ":" + targetPx + ":flags=bilinear",
                "pipe:1"           // raw RGB24 → stdout
        ).redirectErrorStream(false); // keep stderr separate so stdout stays clean

        Process proc = pb.start();
        activeProcess = proc;

        // Drain stderr on a background thread so it never blocks FFmpeg
        AtomicReference<String> stderrLog = new AtomicReference<>("");
        Thread stderrDrainer = new Thread(() -> {
            try { stderrLog.set(new String(proc.getErrorStream().readAllBytes())); }
            catch (IOException ignored) {}
        }, "haruaddon-ffmpeg-video-stderr");
        stderrDrainer.setDaemon(true);
        stderrDrainer.start();

        // Read all raw RGB24 frames from stdout (this is the main data path)
        byte[] videoBytes = proc.getInputStream().readAllBytes();

        proc.waitFor();
        stderrDrainer.join(5000);
        activeProcess = null;

        if (proc.exitValue() != 0) {
            LOGGER.error("[VideoDecoder] FFmpeg video pass failed (exit {}):\n{}",
                    proc.exitValue(), stderrLog.get());
            throw new IOException("FFmpeg video extraction failed (exit " + proc.exitValue() + ")");
        }

        // Parse raw RGB24 → ABGR int[] per frame
        int frameBytes  = targetPx * targetPx * 3;
        int totalFrames = videoBytes.length / frameBytes;
        LOGGER.info("[VideoDecoder] Video pass complete: {} frames ({} bytes each)",
                totalFrames, frameBytes);

        List<int[]> frames = new ArrayList<>(totalFrames);
        for (int fi = 0; fi < totalFrames; fi++) {
            int   offset = fi * frameBytes;
            int[] abgr   = new int[targetPx * targetPx];
            for (int i = 0; i < targetPx * targetPx; i++) {
                int r = videoBytes[offset + i * 3]     & 0xFF;
                int g = videoBytes[offset + i * 3 + 1] & 0xFF;
                int b = videoBytes[offset + i * 3 + 2] & 0xFF;
                abgr[i] = (0xFF << 24) | (b << 16) | (g << 8) | r;
            }
            frames.add(abgr);
        }
        return frames;
    }
}