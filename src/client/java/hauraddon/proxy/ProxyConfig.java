package hauraddon.proxy;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Backing store for the proxy feature. Persists to:
 *   <run>/config/haruaddon/haruaddon_proxy.json
 *
 * ProxyHandler (used by other modules) calls ProxyConfig.get() to read the
 * currently active settings — this class owns load/save, ProxyHandler only
 * owns connection logic.
 */
public final class ProxyConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("haruaddon")
            .resolve("haruaddon_proxy.json");

    private static ProxyConfig INSTANCE;

    // ── Fields (match haruaddon_proxy.json) ─────────────────────────────────
    private boolean enabled = false;
    private String host = "";
    private int port = 1080;
    private ProxyType type = ProxyType.SOCKS5;
    private String username = "";
    private String password = "";

    private ProxyConfig() {}

    // ── Singleton access ─────────────────────────────────────────────────────

    public static synchronized ProxyConfig get() {
        if (INSTANCE == null) {
            INSTANCE = load();
        }
        return INSTANCE;
    }

    /** Forces a re-read from disk (e.g. if something else edited the file). */
    public static synchronized ProxyConfig reload() {
        INSTANCE = load();
        return INSTANCE;
    }

    private static ProxyConfig load() {
        try {
            if (Files.exists(FILE)) {
                try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    ProxyConfig cfg = GSON.fromJson(reader, ProxyConfig.class);
                    if (cfg != null) {
                        cfg.sanitize();
                        return cfg;
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[Haruaddon] Failed to load proxy config, using defaults: " + e);
        }
        ProxyConfig fresh = new ProxyConfig();
        fresh.sanitize();
        return fresh;
    }

    public synchronized void save() {
        sanitize();
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            System.err.println("[Haruaddon] Failed to save proxy config: " + e);
        }
    }

    private void sanitize() {
        if (host == null) host = "";
        if (username == null) username = "";
        if (password == null) password = "";
        if (type == null) type = ProxyType.SOCKS5;
        if (port < 1 || port > 65535) port = 1080;
    }

    // ── Derived state ─────────────────────────────────────────────────────────

    public boolean isActive() {
        return enabled && !host.isBlank();
    }

    public boolean hasAuth() {
        return !username.isBlank() && !password.isBlank();
    }

    // ── Getters / setters ────────────────────────────────────────────────────

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getHost() { return host; }
    public void setHost(String host) { this.host = host == null ? "" : host.trim(); }

    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }

    public ProxyType getType() { return type; }
    public void setType(ProxyType type) { this.type = type; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username == null ? "" : username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password == null ? "" : password; }
}