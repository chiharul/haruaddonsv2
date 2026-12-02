package hauraddon.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import hauraddon.config.ModConfig;
import hauraddon.module.StalkTracer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

public final class StalkTracerCommand {
    private StalkTracerCommand() {
    }

    public static void init() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(
                        literal("stalkt")
                                .executes(ctx -> {
                                    sendStatus();
                                    return 1;
                                })
                                .then(literal("hex")
                                        .then(argument("color", StringArgumentType.word()).executes(ctx -> {
                                            String input = StringArgumentType.getString(ctx, "color");
                                            if (!StalkTracer.isHexColor(input)) {
                                                sendMessage("Invalid hex color. Use /stalkt hex #RRGGBB.", ChatFormatting.RED);
                                                return 0;
                                            }

                                            StalkTracer.setColorHex(input);
                                            ModConfig.save();
                                            sendMessage("Set stalk tracer color to #" + StalkTracer.getColorHex() + ".", ChatFormatting.LIGHT_PURPLE);
                                            return 1;
                                        })))
                                .then(literal("off").executes(ctx -> {
                                    StalkTracer.clearTrackedPlayer();
                                    sendMessage("Cleared tracked player.", ChatFormatting.YELLOW);
                                    return 1;
                                }))
                                .then(argument("input", StringArgumentType.word()).executes(ctx -> {
                                    String playerName = StringArgumentType.getString(ctx, "input");
                                    StalkTracer.setTrackedPlayer(playerName);

                                    net.minecraft.client.player.AbstractClientPlayer player = StalkTracer.findTrackedPlayer();
                                    if (player == null) {
                                        sendMessage("Tracking " + playerName + ". Overlay will appear when a unique matching player is loaded.", ChatFormatting.GREEN);
                                    } else {
                                        String resolvedName = player.getName().getString();
                                        StalkTracer.setTrackedPlayer(resolvedName);
                                        sendMessage("Tracking " + resolvedName + ".", ChatFormatting.GREEN);
                                    }

                                    return 1;
                                }))
                )
        );
    }

    private static void sendStatus() {
        String tracked = StalkTracer.getTrackedPlayerName();
        if (tracked == null || tracked.isBlank()) {
            sendMessage("No tracked player. Color #" + StalkTracer.getColorHex() + ". Use /stalkt <player> or /stalkt hex #RRGGBB.", ChatFormatting.YELLOW);
            return;
        }

        sendMessage("Currently tracking " + tracked + " with color #" + StalkTracer.getColorHex() + ".", ChatFormatting.AQUA);
    }

    private static void sendMessage(String message, ChatFormatting color) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return;
        }

        client.player.sendSystemMessage(Component.literal(message).withStyle(color));
    }
}
