package hauraddon.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import hauraddon.module.FriendList;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.*;

public class FriendListCommand {

    public static void init() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {

            dispatcher.register(
                literal("reason")
                    .then(argument("player", StringArgumentType.word())
                        .executes(ctx -> {
                            String player = StringArgumentType.getString(ctx, "player");
                            sendReasons(player);
                            return 1;
                        })
                    )
            );

            dispatcher.register(
                literal("why")
                    .then(argument("player", StringArgumentType.word())
                        .executes(ctx -> {
                            String player = StringArgumentType.getString(ctx, "player");
                            sendReasons(player);
                            return 1;
                        })
                    )
            );

        });
    }

    private static void sendReasons(String player) {
        Minecraft mc = Minecraft.getInstance();

        if (mc.player == null) return;

        List<String> reasons = FriendList.getReasons(player);

        if (reasons == null) {
            mc.player.sendSystemMessage(Component.literal("§cNo data for player: " + player));
            return;
        }

        mc.player.sendSystemMessage(Component.literal("§6Reasons for " + player + ":"));

        for (String r : reasons) {
            mc.player.sendSystemMessage(Component.literal("§7- " + r));
        }
    }
}