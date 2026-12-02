package hauraddon.proxy;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Standalone proxy-settings GUI. Opened from a button injected into the
 * server selector screen (see MixinJoinMultiplayerScreen). Reads/writes
 * ProxyConfig, which is the same backing store ProxyHandler uses.
 *
 * NOTE ON 26.1.2's RENDERING REWORK:
 * Screen no longer has a `render(GuiGraphicsExtractor, ...)` method to override —
 * rendering is now split into an "extract" phase. We override
 * `extractRenderState(GuiGraphicsExtractor, int, int, float)` instead, and
 * GuiGraphics itself was renamed to GuiGraphicsExtractor.
 */
public class ProxyScreen extends Screen {

    private static final int FIELD_WIDTH = 200;
    private static final int FIELD_HEIGHT = 20;

    private final Screen parent;
    private final ProxyConfig cfg = ProxyConfig.get();

    private EditBox hostBox;
    private EditBox portBox;
    private EditBox usernameBox;
    private EditBox passwordBox;
    private Button typeButton;
    private Button enabledButton;
    private Button testButton;

    private ProxyType selectedType;

    private Component statusMessage = Component.empty();
    private int statusColor = 0xFFAAAAAA;

    // Bumped each time Test is pressed so a stale background result can't
    // overwrite the status text of a newer test.
    private volatile int testRequestId = 0;

    public ProxyScreen(Screen parent) {
        super(Component.literal("Proxy Manager"));
        this.parent = parent;
        this.selectedType = cfg.getType();
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int top = this.height / 2 - 90;
        int fieldX = centerX - FIELD_WIDTH / 2;
        int y = top;

        // Enabled toggle
        enabledButton = Button.builder(
                        enabledLabel(),
                        b -> {
                            cfg.setEnabled(!cfg.isEnabled());
                            b.setMessage(enabledLabel());
                        })
                .bounds(fieldX, y, FIELD_WIDTH, FIELD_HEIGHT)
                .build();
        this.addRenderableWidget(enabledButton);
        y += 24;

        // Proxy type — cycles through ProxyType.values() on click.
        typeButton = Button.builder(typeLabel(), b -> {
                    ProxyType[] values = ProxyType.values();
                    int next = (selectedType.ordinal() + 1) % values.length;
                    selectedType = values[next];
                    b.setMessage(typeLabel());
                })
                .bounds(fieldX, y, FIELD_WIDTH, FIELD_HEIGHT)
                .build();
        this.addRenderableWidget(typeButton);
        y += 24;

        // Host
        hostBox = new EditBox(this.font, fieldX, y, FIELD_WIDTH, FIELD_HEIGHT, Component.literal("Host"));
        hostBox.setMaxLength(255);
        hostBox.setHint(Component.literal("Host / IP"));
        hostBox.setValue(cfg.getHost());
        this.addRenderableWidget(hostBox);
        y += 24;

        // Port — validated on Save/Test rather than via a live input filter
        // (EditBox#setFilter isn't available on this widget in 26.1.2).
        portBox = new EditBox(this.font, fieldX, y, FIELD_WIDTH, FIELD_HEIGHT, Component.literal("Port"));
        portBox.setMaxLength(5);
        portBox.setHint(Component.literal("Port"));
        portBox.setValue(Integer.toString(cfg.getPort()));
        this.addRenderableWidget(portBox);
        y += 24;

        // Username
        usernameBox = new EditBox(this.font, fieldX, y, FIELD_WIDTH, FIELD_HEIGHT, Component.literal("Username"));
        usernameBox.setMaxLength(128);
        usernameBox.setHint(Component.literal("Username (optional)"));
        usernameBox.setValue(cfg.getUsername());
        this.addRenderableWidget(usernameBox);
        y += 24;

        // Password — shown in plain text. EditBox#setFormatter isn't
        // available on this widget in 26.1.2, so masking isn't applied;
        // if you want masking, it'll need a small AbstractWidget wrapper
        // built against your actual decompiled EditBox/EditBoxWidget API.
        passwordBox = new EditBox(this.font, fieldX, y, FIELD_WIDTH, FIELD_HEIGHT, Component.literal("Password"));
        passwordBox.setMaxLength(128);
        passwordBox.setHint(Component.literal("Password (optional)"));
        passwordBox.setValue(cfg.getPassword());
        this.addRenderableWidget(passwordBox);
        y += 24;

        // Test connection
        testButton = Button.builder(Component.literal("Test Connection"), b -> testConnection())
                .bounds(fieldX, y, FIELD_WIDTH, FIELD_HEIGHT)
                .build();
        this.addRenderableWidget(testButton);
        y += 34; // extra gap reserved for the status line drawn under the test button

        // Done / Cancel
        int halfWidth = FIELD_WIDTH / 2 - 2;
        this.addRenderableWidget(Button.builder(Component.literal("Save"), b -> {
                    applyFieldsToConfig();
                    cfg.save();
                    this.minecraft.gui.setScreen(parent);
                })
                .bounds(fieldX, y, halfWidth, FIELD_HEIGHT)
                .build());

        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> this.minecraft.gui.setScreen(parent))
                .bounds(fieldX + halfWidth + 4, y, halfWidth, FIELD_HEIGHT)
                .build());
    }

    private Component enabledLabel() {
        return Component.literal("Proxy: " + (cfg.isEnabled() ? "ON" : "OFF"));
    }

    private Component typeLabel() {
        return Component.literal("Type: " + selectedType.getDisplayName());
    }

    private void applyFieldsToConfig() {
        cfg.setHost(hostBox.getValue());
        cfg.setUsername(usernameBox.getValue());
        cfg.setPassword(passwordBox.getValue());
        cfg.setType(selectedType);

        String portText = portBox.getValue().trim().replaceAll("[^0-9]", "");
        int parsedPort;
        try {
            parsedPort = portText.isEmpty() ? cfg.getPort() : Integer.parseInt(portText);
        } catch (NumberFormatException e) {
            parsedPort = cfg.getPort();
        }
        cfg.setPort(parsedPort);
    }

    private void testConnection() {
        applyFieldsToConfig();

        String host = cfg.getHost();
        int port = cfg.getPort();

        if (host.isBlank()) {
            setStatus(Component.literal("Enter a host first."), 0xFFFF5555);
            return;
        }

        final int requestId = ++testRequestId;
        testButton.active = false;
        setStatus(Component.literal("Testing..."), 0xFFFFFF55);

        Thread thread = new Thread(() -> {
            boolean success;
            String detail = "";
            long start = System.currentTimeMillis();
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), 5000);
                success = true;
            } catch (IOException | IllegalArgumentException e) {
                success = false;
                detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            long elapsed = System.currentTimeMillis() - start;

            boolean finalSuccess = success;
            String finalDetail = detail;
            if (this.minecraft != null) {
                this.minecraft.execute(() -> {
                    if (requestId != testRequestId) return; // stale result, ignore
                    testButton.active = true;
                    if (finalSuccess) {
                        setStatus(Component.literal("Connected in " + elapsed + "ms"), 0xFF55FF55);
                    } else {
                        setStatus(Component.literal("Failed: " + finalDetail), 0xFFFF5555);
                    }
                });
            }
        }, "haruaddon-proxy-test");
        thread.setDaemon(true);
        thread.start();
    }

    private void setStatus(Component message, int argbColor) {
        this.statusMessage = message;
        this.statusColor = argbColor;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);

        String titleText = this.title.getString();
        graphics.text(this.font, titleText, this.width / 2 - this.font.width(titleText) / 2,
                this.height / 2 - 110, 0xFFFFFFFF, true);

        if (testButton != null) {
            String statusText = statusMessage.getString();
            graphics.text(this.font, statusText, this.width / 2 - this.font.width(statusText) / 2,
                    testButton.getY() + FIELD_HEIGHT + 8, statusColor, true);
        }
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(parent);
    }
}