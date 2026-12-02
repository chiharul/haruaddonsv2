package hauraddon.mixin.client;

import hauraddon.proxy.ProxyConfig;
import hauraddon.proxy.ProxyScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds a "Proxy" button to the bottom-left corner of the server selector
 * screen (Mojang name: JoinMultiplayerScreen — Yarn: MultiplayerScreen).
 *
 * If this class name doesn't exist in your 26.1.2 mappings, check the
 * decompiled source for whichever screen class backs "Multiplayer" in the
 * main menu and swap the import + @Mixin target accordingly. Do not guess —
 * confirm against the actual mapped name.
 */
@Mixin(JoinMultiplayerScreen.class)
public abstract class MixinJoinMultiplayerScreen extends Screen {

    protected MixinJoinMultiplayerScreen(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void haruaddon$addProxyButton(CallbackInfo ci) {
        int buttonWidth = 50;
        int buttonHeight = 20;
        int x = 4;
        int y = this.height - buttonHeight - 4;

        Button proxyButton = Button.builder(haruaddon$label(), b -> {
                    this.minecraft.gui.setScreen(new ProxyScreen(this));
                })
                .bounds(x, y, buttonWidth, buttonHeight)
                .build();

        this.addRenderableWidget(proxyButton);
    }

    private static Component haruaddon$label() {
        boolean on = ProxyConfig.get().isEnabled();
        return Component.literal("Proxy" + (on ? " \u2713" : ""));
    }
}