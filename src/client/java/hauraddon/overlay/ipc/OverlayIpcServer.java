package hauraddon.overlay.ipc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tiny TCP server that runs inside the Minecraft process.
 *
 * - Listens on localhost:47823
 * - Accepts one overlay client at a time
 * - On every call to {@link #push(OverlayPacket)}, serialises the packet as
 *   a single-line JSON string and writes it to the connected client
 * - Reconnects automatically if the overlay restarts
 *
 * Start once from HaruaddonClient.onInitializeClient().
 */
public class OverlayIpcServer {

    public static final int PORT = 47823;

    private static final Gson GSON = new GsonBuilder().create();
    private static final OverlayIpcServer INSTANCE = new OverlayIpcServer();

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<PrintWriter> clientWriter = new AtomicReference<>(null);
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "haruaddon-overlay-ipc");
        t.setDaemon(true);
        return t;
    });

    private OverlayIpcServer() {}

    public static OverlayIpcServer getInstance() { return INSTANCE; }

    /** Call once on mod init. Safe to call multiple times. */
    public void start() {
        if (running.getAndSet(true)) return;
        executor.submit(this::acceptLoop);
    }

    /** Call this every tick (or whenever state changes) to send data to the overlay. */
    public void push(OverlayPacket packet) {
        PrintWriter pw = clientWriter.get();
        if (pw == null) return;
        try {
            pw.println(GSON.toJson(packet));
            if (pw.checkError()) {
                clientWriter.set(null);
            }
        } catch (Exception ignored) {
            clientWriter.set(null);
        }
    }

    private void acceptLoop() {
        while (running.get()) {
            try (ServerSocket server = new ServerSocket(PORT)) {
                server.setReuseAddress(true);
                while (running.get()) {
                    Socket sock = server.accept();
                    sock.setTcpNoDelay(true);
                    PrintWriter pw = new PrintWriter(
                            new BufferedWriter(new OutputStreamWriter(sock.getOutputStream())), true);
                    clientWriter.set(pw);
                    // Wait for this connection to close, then accept the next
                    executor.submit(() -> {
                        try { sock.getInputStream().read(); } catch (IOException ignored) {}
                        clientWriter.compareAndSet(pw, null);
                    });
                }
            } catch (IOException e) {
                // Server socket closed or port busy — back off then retry
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            }
        }
    }

    public void stop() {
        running.set(false);
        clientWriter.set(null);
        executor.shutdownNow();
    }
}
