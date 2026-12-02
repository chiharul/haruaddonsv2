package hauraddon.proxy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.Authenticator;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import io.netty.channel.ChannelHandler;

// 26.1.2 (Mojang mappings): Yarn's "ClientConnection" is "Connection"
import net.minecraft.network.Connection;

public final class ProxyHandler {

    private ProxyHandler() {}

    public static void apply() {
        // JVM-global proxy properties interfere with the Netty connection path
        // used by Minecraft. Per-client configuration is used instead.
    }

    public static void clearAll() {
        // Intentionally left blank. We avoid mutating JVM-global proxy state.
    }

    @SuppressWarnings("unused")
    public static java.net.Proxy buildJavaProxy() {
        ProxyConfig cfg = ProxyConfig.get();
        if (!cfg.isActive()) return java.net.Proxy.NO_PROXY;

        java.net.Proxy.Type javaType = switch (cfg.getType()) {
            case SOCKS4, SOCKS4A, SOCKS5 -> java.net.Proxy.Type.SOCKS;
            case HTTP -> java.net.Proxy.Type.HTTP;
        };
        return new java.net.Proxy(javaType, new InetSocketAddress(cfg.getHost(), cfg.getPort()));
    }

    public static HttpClient createHttpClient() {
        ProxyConfig cfg = ProxyConfig.get();
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15));

        if (!cfg.isActive()) return builder.build();

        builder.proxy(new FixedProxySelector(buildJavaProxy()));
        if (cfg.hasAuth()) builder.authenticator(createAuthenticator(cfg));
        return builder.build();
    }

    /**
     * Applies ViaFabricPlus compatibility to a connection if that mod is present.
     *
     * Yarn name : ClientConnection  →  Mojang name : net.minecraft.network.Connection
     */
    public static void prepareConnectionCompatibility(Connection connection) {
        try {
            Method getTargetVersion = connection.getClass()
                    .getMethod("viaFabricPlus$getTargetVersion");
            Object targetVersion = getTargetVersion.invoke(connection);
            if (targetVersion == null) {
                targetVersion = resolveViaFabricPlusTargetVersion();
            }
            if (targetVersion != null) {
                Method setTargetVersion = connection.getClass().getMethod(
                        "viaFabricPlus$setTargetVersion", targetVersion.getClass());
                setTargetVersion.invoke(connection, targetVersion);
            }
        } catch (ReflectiveOperationException ignored) {
            // ViaFabricPlus is optional.
        }
    }

    /**
     * Builds a Netty proxy handler configured with the proxy's own host:port.
     * Equivalent to calling createNettyProxyHandler() with no further
     * argument — see that method for the full explanation of how this
     * constructor argument is actually used by Netty.
     */
    public static ChannelHandler createNettyProxyHandler() {
        ProxyConfig cfg = ProxyConfig.get();
        if (!cfg.isActive()) return null;

        InetSocketAddress proxyAddress = new InetSocketAddress(cfg.getHost(), cfg.getPort());

        try {
            return (ChannelHandler) switch (cfg.getType()) {
                case HTTP -> cfg.hasAuth()
                        ? instantiate("io.netty.handler.proxy.HttpProxyHandler",
                        proxyAddress, cfg.getUsername(), cfg.getPassword())
                        : instantiate("io.netty.handler.proxy.HttpProxyHandler",
                        proxyAddress);
                case SOCKS4, SOCKS4A -> cfg.hasAuth()
                        ? instantiate("io.netty.handler.proxy.Socks4ProxyHandler",
                        proxyAddress, cfg.getUsername())
                        : instantiate("io.netty.handler.proxy.Socks4ProxyHandler",
                        proxyAddress);
                case SOCKS5 -> cfg.hasAuth()
                        ? instantiate("io.netty.handler.proxy.Socks5ProxyHandler",
                        proxyAddress, cfg.getUsername(), cfg.getPassword())
                        : instantiate("io.netty.handler.proxy.Socks5ProxyHandler",
                        proxyAddress);
            };
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "[Haruaddon] Netty proxy classes are unavailable in the runtime classpath.", e);
        }
    }

    /**
     * Builds the Netty proxy handler used to tunnel a connection to
     * {@code targetAddress} (the real Minecraft server) through the
     * configured proxy.
     *
     * IMPORTANT — Netty's {@code ProxyHandler} subclasses (HttpProxyHandler,
     * Socks4ProxyHandler, Socks5ProxyHandler) take the PROXY's own address
     * as their constructor argument, NOT the destination/target address.
     * The destination address is derived automatically by Netty from
     * whatever address {@code Bootstrap.connect(...)} is called with on the
     * same channel — see every example in Netty's own test suite and docs:
     * {@code new Socks5ProxyHandler(proxyAddress, user, pass)} paired with
     * {@code bootstrap.connect(targetAddress)}.
     *
     * The earlier version of this method passed {@code targetAddress} into
     * the handler constructor while {@code MixinConnection} called
     * {@code bootstrap.connect(proxyAddress)} — i.e. the two addresses were
     * swapped relative to Netty's actual contract. That made Netty treat
     * the real Minecraft server as the "proxy" and the actual proxy server
     * as the "destination," so the SOCKS5 CONNECT request sent to the real
     * proxy effectively asked it to tunnel to itself. Proxies correctly
     * reject or reset that, which is exactly the "Connection reset" /
     * "disconnected" failures this was producing.
     *
     * {@code targetAddress} is accepted here only so callers don't need to
     * duplicate cfg.getHost()/getPort() lookups, but it is intentionally
     * NOT passed to the handler constructor — it must instead be the value
     * passed to {@code Bootstrap.connect(...)} by the caller (see
     * MixinConnection for the correct wiring).
     *
     * Netty's proxy handler base class automatically defers all pipeline
     * read/write events until the handshake to the destination completes,
     * so handlers added after this one (compression, encryption, the MC
     * packet codec) never see traffic before the tunnel is actually open.
     */
    public static ChannelHandler createNettyProxyHandlerFor(InetSocketAddress targetAddress) {
        // targetAddress is intentionally unused in handler construction —
        // see Javadoc above. Kept as a parameter for call-site clarity and
        // potential future per-target handler customization.
        return createNettyProxyHandler();
    }

    @SuppressWarnings("unused")
    public static void connectThroughHttpProxy(Socket socket, String targetHost, int targetPort)
            throws IOException {
        ProxyConfig cfg = ProxyConfig.get();
        OutputStream out = socket.getOutputStream();
        InputStream  in  = socket.getInputStream();

        StringBuilder req = new StringBuilder();
        req.append("CONNECT ").append(targetHost).append(':').append(targetPort)
                .append(" HTTP/1.1\r\n")
                .append("Host: ").append(targetHost).append(':').append(targetPort).append("\r\n");

        if (cfg.hasAuth()) {
            String encoded = Base64.getEncoder().encodeToString(
                    (cfg.getUsername() + ":" + cfg.getPassword())
                            .getBytes(StandardCharsets.UTF_8));
            req.append("Proxy-Authorization: Basic ").append(encoded).append("\r\n");
        }
        req.append("\r\n");
        out.write(req.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();

        String statusLine = readLine(in);
        if (statusLine == null || !statusLine.contains("200"))
            throw new IOException("[Haruaddon] HTTP proxy rejected CONNECT: " + statusLine);

        while (true) {
            String line = readLine(in);
            if (line == null || line.isEmpty()) break;
        }
    }

    @SuppressWarnings("unused")
    public static void connectThroughSocks4(Socket socket, String targetHost, int targetPort)
            throws IOException {
        ProxyConfig cfg = ProxyConfig.get();
        boolean is4a = cfg.getType() == ProxyType.SOCKS4A || !isNumericIp(targetHost);
        OutputStream out  = socket.getOutputStream();
        InputStream  in   = socket.getInputStream();
        byte[]       user = cfg.getUsername().getBytes(StandardCharsets.UTF_8);

        ByteBuffer buffer;
        if (is4a) {
            byte[] host = targetHost.getBytes(StandardCharsets.UTF_8);
            buffer = ByteBuffer.allocate(10 + user.length + host.length)
                    .put((byte) 4).put((byte) 1).putShort((short) targetPort)
                    .put(new byte[]{0, 0, 0, 1})
                    .put(user).put((byte) 0).put(host).put((byte) 0);
        } else {
            InetAddress address = InetAddress.getByName(targetHost);
            buffer = ByteBuffer.allocate(9 + user.length)
                    .put((byte) 4).put((byte) 1).putShort((short) targetPort)
                    .put(address.getAddress()).put(user).put((byte) 0);
        }
        out.write(buffer.array());
        out.flush();

        byte[] response = in.readNBytes(8);
        if (response.length < 2 || response[0] != 0 || response[1] != 90)
            throw new IOException("[Haruaddon] SOCKS4 handshake failed, code="
                    + (response.length >= 2 ? response[1] : -1));
    }

    @SuppressWarnings("unused")
    public static void connectThroughSocks5(Socket socket, String targetHost, int targetPort)
            throws IOException {
        ProxyConfig cfg      = ProxyConfig.get();
        OutputStream out     = socket.getOutputStream();
        InputStream  in      = socket.getInputStream();
        boolean      wantAuth = cfg.hasAuth();

        out.write(new byte[]{5, (byte)(wantAuth ? 2 : 1), 0, (byte)(wantAuth ? 2 : 0)});
        out.flush();

        byte[] choice = in.readNBytes(2);
        if (choice.length < 2 || choice[0] != 5)
            throw new IOException("[Haruaddon] SOCKS5: bad server greeting");
        if (choice[1] == (byte) 0xFF)
            throw new IOException("[Haruaddon] SOCKS5: no acceptable auth method");

        if (choice[1] == 2) {
            byte[] username = cfg.getUsername().getBytes(StandardCharsets.UTF_8);
            byte[] password = cfg.getPassword().getBytes(StandardCharsets.UTF_8);
            ByteBuffer auth = ByteBuffer.allocate(3 + username.length + password.length)
                    .put((byte) 1).put((byte) username.length).put(username)
                    .put((byte) password.length).put(password);
            out.write(auth.array());
            out.flush();

            byte[] authResp = in.readNBytes(2);
            if (authResp.length < 2 || authResp[1] != 0)
                throw new IOException("[Haruaddon] SOCKS5: authentication failed");
        }

        byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
        ByteBuffer request = ByteBuffer.allocate(7 + hostBytes.length)
                .put((byte) 5).put((byte) 1).put((byte) 0).put((byte) 3)
                .put((byte) hostBytes.length).put(hostBytes).putShort((short) targetPort);
        out.write(request.array());
        out.flush();

        byte[] response = in.readNBytes(4);
        if (response.length < 2 || response[0] != 5 || response[1] != 0)
            throw new IOException("[Haruaddon] SOCKS5 CONNECT failed, rep="
                    + (response.length >= 2 ? response[1] : -1));

        switch (response[3]) {
            case 1 -> in.readNBytes(6);
            case 3 -> { int len = in.read(); if (len >= 0) in.readNBytes(len + 2); }
            case 4 -> in.readNBytes(18);
            default -> {}
        }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private static Authenticator createAuthenticator(ProxyConfig cfg) {
        final String host = cfg.getHost();
        final int    port = cfg.getPort();
        return new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                String rh = getRequestingHost();
                if (rh != null && rh.equalsIgnoreCase(host) && getRequestingPort() == port)
                    return new PasswordAuthentication(
                            cfg.getUsername(), cfg.getPassword().toCharArray());
                return super.getPasswordAuthentication();
            }
        };
    }

    private static boolean isNumericIp(String host) {
        return host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+");
    }

    private static Object resolveViaFabricPlusTargetVersion() throws ReflectiveOperationException {
        Class<?> pt = Class.forName(
                "com.viaversion.viafabricplus.protocoltranslator.ProtocolTranslator");
        Object target = pt.getMethod("getTargetVersion").invoke(null);
        if (target == null) return null;

        Object autoDetect = pt.getField("AUTO_DETECT_PROTOCOL").get(null);
        if (target == autoDetect) return pt.getField("NATIVE_VERSION").get(null);
        return target;
    }

    private static Object instantiate(String className, Object... args)
            throws ReflectiveOperationException {
        Class<?> type = Class.forName(className);
        for (Constructor<?> ctor : type.getConstructors()) {
            if (!isCompatible(ctor.getParameterTypes(), args)) continue;
            try {
                return ctor.newInstance(args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ReflectiveOperationException r) throw r;
                throw e;
            }
        }
        throw new NoSuchMethodException("No compatible constructor found for " + className);
    }

    private static boolean isCompatible(Class<?>[] paramTypes, Object[] args) {
        if (paramTypes.length != args.length) return false;
        for (int i = 0; i < paramTypes.length; i++) {
            Object arg = args[i];
            if (arg == null) { if (paramTypes[i].isPrimitive()) return false; continue; }
            if (!paramTypes[i].isAssignableFrom(arg.getClass())) return false;
        }
        return true;
    }

    private static final class FixedProxySelector extends ProxySelector {
        private final List<Proxy> proxies;
        private FixedProxySelector(Proxy proxy) { this.proxies = List.of(proxy); }

        @Override public List<Proxy> select(URI uri) { return proxies; }
        @Override public void connectFailed(URI uri, java.net.SocketAddress sa, IOException e) {}
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int v;
        while ((v = in.read()) != -1) {
            if (v == '\r') {
                int next = in.read();
                if (next == '\n') return sb.toString();
                sb.append((char) v);
                if (next != -1) sb.append((char) next);
            } else if (v == '\n') {
                return sb.toString();
            } else {
                sb.append((char) v);
            }
        }
        return sb.isEmpty() ? null : sb.toString();
    }
}