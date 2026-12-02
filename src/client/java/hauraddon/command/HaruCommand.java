package hauraddon.command;

import hauraddon.gui.ClickGui;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;

public class HaruCommand {

    private static int openGuiCountdown = -1; // ticks remaining before opening GUI

    private static boolean isHaruCommand(String value) {
        String normalized = value.trim().toLowerCase();
        if (normalized.startsWith("/")) normalized = normalized.substring(1);
        return normalized.equals("haru") || normalized.equals("har")
                || normalized.startsWith("haru ") || normalized.startsWith("har ");
    }

    private static void scheduleOpenGui() {
        openGuiCountdown = 2; // open after 2 ticks — enough for chat to close
    }

    public static void register() {
        // Fabric client-side command
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("haru")
                        .executes(ctx -> {
                            scheduleOpenGui();
                            return 1;
                        }))
        );

        // Intercept chat messages before server
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (isHaruCommand(message)) {
                scheduleOpenGui();
                return false;
            }
            return true;
        });

        // Intercept slash commands before server
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            if (isHaruCommand(command)) {
                scheduleOpenGui();
                return false;
            }
            return true;
        });

        // Tick handler — opens GUI after countdown reaches 0
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (openGuiCountdown < 0) return;
            openGuiCountdown--;
            if (openGuiCountdown == 0) {
                openGuiCountdown = -1;
                if (client.player != null) {
                    client.gui.setScreen(new ClickGui());
                }
            }
        });
    }
}