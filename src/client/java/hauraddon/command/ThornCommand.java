package hauraddon.command;

import net.minecraft.network.chat.Component;
import hauraddon.module.ThornModule;
import hauraddon.module.routines.Routine;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;
import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static com.mojang.brigadier.arguments.StringArgumentType.word;

public class ThornCommand {

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(
                        literal("testroutine")
                                .then(argument("name", word())
                                        .suggests((ctx, builder) -> {
                                            for (Routine r : ThornModule.getRoutines())
                                                builder.suggest(r.getName());
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> {
                                            String name = getString(ctx, "name");

                                            if (!ThornModule.isEnabled()) {
                                                ctx.getSource().sendFeedback(
                                                        Component.literal("§cThornBot is disabled. Enable it in the GUI first.")
                                                );
                                                return 0;
                                            }

                                            // Find the routine by name
                                            Routine target = null;
                                            for (Routine r : ThornModule.getRoutines()) {
                                                if (r.getName().equalsIgnoreCase(name)) { target = r; break; }
                                            }

                                            if (target == null) {
                                                StringBuilder available = new StringBuilder("§cUnknown routine \"" + name + "\". Available: ");
                                                for (Routine r : ThornModule.getRoutines()) available.append(r.getName()).append(" ");
                                                ctx.getSource().sendFeedback(Component.literal(available.toString().trim()));
                                                return 0;
                                            }

                                            ThornModule.triggerManually(target);
                                            ctx.getSource().sendFeedback(
                                                    Component.literal("§aStarted routine: §f" + target.getName())
                                            );
                                            return 1;
                                        })
                                )
                )
        );
    }
}