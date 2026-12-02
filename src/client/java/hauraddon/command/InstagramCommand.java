package hauraddon.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import hauraddon.module.InstagramBridge;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

public class InstagramCommand {

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {

            // /igbridge  — toggle the bridge on/off
            dispatcher.register(
                ClientCommands.literal("ig")
                    .executes(ctx -> {
                        InstagramBridge.toggle();
                        return 1;
                    })
                    // /igbridge <message>  — send a message to Instagram
                    .then(
                        ClientCommands.argument("message", StringArgumentType.greedyString())
                            .executes(ctx -> {
                                String msg = StringArgumentType.getString(ctx, "message");
                                InstagramBridge.sendMessage(msg);
                                return 1;
                            })
                    )
            );
        });
    }
}