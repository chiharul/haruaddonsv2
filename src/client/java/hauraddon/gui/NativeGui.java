package hauraddon.gui;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Bridge to the native ClickGUI core (native/clickgui.c, packaged as
 * natives/windows-x64/haruclickgui.dll) over the Java 25 Foreign Function &amp;
 * Memory API. The library owns all menu state, layout, animation and shape
 * rasterisation; Java feeds it input + a model and replays its draw list.
 *
 * When the library can't be loaded (non-Windows, missing DLL, link error) the
 * GUI falls back to the pure-Java Panel implementation in {@link ClickGui}.
 */
final class NativeGui {
    private static final Logger LOG = LoggerFactory.getLogger("haruaddon/NativeGui");
    static final int EXPECTED_VERSION = 4;

    static final int OP_FILL = 1, OP_GRADV = 2, OP_TEXT = 3, OP_CLIP = 4, OP_UNCLIP = 5;
    static final int ACT_TOGGLE = 1, ACT_BOOL = 2, ACT_ENUM = 3, ACT_INT = 4, ACT_TEXT = 5, ACT_KEY = 6, ACT_STYLE_RESET = 7;
    static final int ST_BOOL = 1, ST_INT = 2, ST_ENUM = 3, ST_TEXT = 4, ST_HEADER = 5;
    static final int EV_KEY = 1, EV_CHAR = 2;
    static final int IN_INTS = 40 + 64 * 2;

    private static final int CMD_CAP = 1 << 21, STR_CAP = 1 << 19, ACT_CAP = 4000, ACTSTR_CAP = 1 << 15;

    private static boolean tried = false;
    private static boolean ok = false;

    private static MethodHandle hFrame, hOpen, hCommit;
    private static MemorySegment cmds, strs, acts, actStrs, hdr;
    private static MemorySegment inSeg, modelSeg;
    private static long modelCap;

    /** The screen whose font answers measure() upcalls. */
    static volatile ClickGui measurer;

    private NativeGui() {}

    static synchronized boolean available() {
        if (!tried) {
            tried = true;
            try {
                ok = load();
            } catch (Throwable t) {
                LOG.warn("Native ClickGUI unavailable, using the Java GUI: {}", t.toString());
                ok = false;
            }
        }
        return ok;
    }

    private static boolean load() throws Throwable {
        String os = System.getProperty("os.name", "").toLowerCase();
        String arch = System.getProperty("os.arch", "").toLowerCase();
        if (!os.contains("win") || !(arch.equals("amd64") || arch.equals("x86_64"))) {
            LOG.info("Native ClickGUI is built for Windows x64 only ({} / {}); using the Java GUI", os, arch);
            return false;
        }
        byte[] dll;
        try (InputStream in = NativeGui.class.getResourceAsStream("/natives/windows-x64/haruclickgui.dll")) {
            if (in == null) { LOG.warn("haruclickgui.dll is missing from the jar"); return false; }
            dll = in.readAllBytes();
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dll)).substring(0, 16);
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("haruaddon").resolve("natives");
        Files.createDirectories(dir);
        Path lib = dir.resolve("haruclickgui-" + hash + ".dll");
        if (!Files.exists(lib) || Files.size(lib) != dll.length) {
            Path tmp = Files.createTempFile(dir, "haruclickgui", ".tmp");
            Files.write(tmp, dll);
            Files.move(tmp, lib, StandardCopyOption.REPLACE_EXISTING);
        }

        Linker linker = Linker.nativeLinker();
        SymbolLookup sym = SymbolLookup.libraryLookup(lib, Arena.global());
        MethodHandle version = linker.downcallHandle(sym.findOrThrow("cg_version"), FunctionDescriptor.of(ValueLayout.JAVA_INT));
        int v = (int) version.invokeExact();
        if (v != EXPECTED_VERSION) {
            LOG.warn("Native ClickGUI version {} != {}; using the Java GUI", v, EXPECTED_VERSION);
            return false;
        }
        FunctionDescriptor ptr = FunctionDescriptor.of(ValueLayout.ADDRESS);
        cmds = ((MemorySegment) linker.downcallHandle(sym.findOrThrow("cg_cmds"), ptr).invokeExact()).reinterpret(CMD_CAP * 4L);
        strs = ((MemorySegment) linker.downcallHandle(sym.findOrThrow("cg_strs"), ptr).invokeExact()).reinterpret(STR_CAP);
        acts = ((MemorySegment) linker.downcallHandle(sym.findOrThrow("cg_acts"), ptr).invokeExact()).reinterpret(ACT_CAP * 4L);
        actStrs = ((MemorySegment) linker.downcallHandle(sym.findOrThrow("cg_actstrs"), ptr).invokeExact()).reinterpret(ACTSTR_CAP);
        hdr = ((MemorySegment) linker.downcallHandle(sym.findOrThrow("cg_hdr"), ptr).invokeExact()).reinterpret(16 * 4L);

        hFrame = linker.downcallHandle(sym.findOrThrow("cg_frame"),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        hOpen = linker.downcallHandle(sym.findOrThrow("cg_open"), FunctionDescriptor.ofVoid());
        hCommit = linker.downcallHandle(sym.findOrThrow("cg_commit"), FunctionDescriptor.of(ValueLayout.JAVA_INT));

        MethodHandle measure = MethodHandles.lookup().findStatic(NativeGui.class, "measure",
                MethodType.methodType(float.class, int.class, MemorySegment.class, int.class));
        MemorySegment stub = linker.upcallStub(measure,
                FunctionDescriptor.of(ValueLayout.JAVA_FLOAT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
                Arena.global());
        linker.downcallHandle(sym.findOrThrow("cg_set_measure"), FunctionDescriptor.ofVoid(ValueLayout.ADDRESS))
              .invokeExact(stub);

        inSeg = Arena.global().allocate(IN_INTS * 4L, 8);
        modelCap = 256 * 1024;
        modelSeg = Arena.global().allocate(modelCap, 8);
        LOG.info("Native ClickGUI core loaded ({})", lib.getFileName());
        return true;
    }

    /** Upcall: raw (unscaled) width of a UTF-8 string in the current ClickGUI font. */
    private static float measure(int bold, MemorySegment p, int len) {
        try {
            ClickGui g = measurer;
            if (g == null || len <= 0) return 0f;
            byte[] b = p.reinterpret(len).toArray(ValueLayout.JAVA_BYTE);
            return g.nativeMeasure(new String(b, StandardCharsets.UTF_8), bold != 0);
        } catch (Throwable t) {
            return 0f;
        }
    }

    static void open() {
        try { hOpen.invokeExact(); } catch (Throwable t) { throw new IllegalStateException(t); }
    }

    /** Runs one frame; returns the command count. */
    static int frame(int[] in, byte[] model, int modelLen) {
        try {
            MemorySegment.copy(in, 0, inSeg, ValueLayout.JAVA_INT, 0, IN_INTS);
            if (modelLen > modelCap) {
                modelCap = Math.max(modelLen, modelCap * 2);
                modelSeg = Arena.global().allocate(modelCap, 8);
            }
            MemorySegment.copy(model, 0, modelSeg, ValueLayout.JAVA_BYTE, 0, modelLen);
            return (int) hFrame.invokeExact(inSeg, modelSeg, modelLen);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    static int commit() {
        try { return (int) hCommit.invokeExact(); } catch (Throwable t) { throw new IllegalStateException(t); }
    }

    static int hdr(int i) { return hdr.getAtIndex(ValueLayout.JAVA_INT, i); }
    static float hdrF(int i) { return Float.intBitsToFloat(hdr(i)); }

    static void copyCmds(int[] dst, int n) { MemorySegment.copy(cmds, ValueLayout.JAVA_INT, 0, dst, 0, n); }
    static void copyStrs(byte[] dst, int n) { MemorySegment.copy(strs, ValueLayout.JAVA_BYTE, 0, dst, 0, n); }
    static void copyActs(int[] dst, int n) { MemorySegment.copy(acts, ValueLayout.JAVA_INT, 0, dst, 0, n); }
    static String actString(int off, int len) {
        if (len <= 0) return "";
        byte[] b = new byte[len];
        MemorySegment.copy(actStrs, ValueLayout.JAVA_BYTE, off, b, 0, len);
        return new String(b, StandardCharsets.UTF_8);
    }
}
