package hauraddon.proxy;

// No Minecraft imports — nothing to change for 26.1.2
public enum ProxyType {
    SOCKS4("SOCKS4"),
    SOCKS4A("SOCKS4a"),
    SOCKS5("SOCKS5"),
    HTTP("HTTP");

    private final String displayName;

    ProxyType(String displayName) { this.displayName = displayName; }

    public String getDisplayName() { return displayName; }

    @Override
    public String toString() { return displayName; }
}