package hauraddon.mixin.client;

import hauraddon.module.LmChatModule;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(net.minecraft.client.multiplayer.ClientPacketListener.class)
public class MixinLmChat {

    @Inject(
            method = "handleSystemChat",
            at = @At("HEAD"),
            cancellable = false
    )
    private void haruaddon_onGameMessage(ClientboundSystemChatPacket packet, CallbackInfo ci) {
        if (packet.overlay()) return;

        Component message = packet.content();
        if (message == null) return;

        // getString() keeps §-codes — strip them with ChatFormatting.strip()
        String plain = ChatFormatting.stripFormatting(message.getString());
        if (plain == null) return;

        LmChatModule.handleIncomingMessage(plain);
    }
}