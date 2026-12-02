package hauraddon.module;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

public class AutoConversationModule {

    private static boolean enabled = false;

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {

            if (!enabled) return;

            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;

            String raw = message.getString();
            if (!raw.contains("Select an option:")) return;

            String command = findFirstCommand(message);

            if (command != null && !command.isEmpty()) {
                final String cmd = command;
                mc.execute(() -> mc.player.connection.sendCommand(
                    cmd.startsWith("/") ? cmd.substring(1) : cmd
                ));
            }
        });
    }

    private static String findFirstCommand(Component text) {
        ClickEvent click = text.getStyle().getClickEvent();
        if (click instanceof ClickEvent.RunCommand runCommand) {
            String value = runCommand.command();
            if (value.startsWith("/selectnpcoption")) return value;
        }
        for (Component sibling : text.getSiblings()) {
            String result = findFirstCommand(sibling);
            if (result != null) return result;
        }
        return null;
    }

    public static BlockPos getEyePos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return BlockPos.ZERO;
        return BlockPos.containing(mc.player.getEyePosition());
    }

    public static void toggle() { enabled = !enabled; }
    public static void setEnabled(boolean val) { enabled = val; }
    public static boolean isEnabled() { return enabled; }
}