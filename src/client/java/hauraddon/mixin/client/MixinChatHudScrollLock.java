package hauraddon.mixin.client;

import hauraddon.module.ChatScrollLockModule;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Keeps the chat scroll position when new messages arrive while the user has
 * scrolled up.
 *
 * 26.2: every message path (client system, server system, player) funnels
 * into the private 4-arg addMessage(Component, MessageSignature,
 * GuiMessageSource, GuiMessageTag), so that is the injection point.
 */
@Mixin(ChatComponent.class)
public class MixinChatHudScrollLock {

    @Shadow
    private int chatScrollbarPos;

    private int haruaddon$savedScroll      = 0;
    private int haruaddon$savedVisibleSize = 0;

    private static final String ADD_MESSAGE =
            "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;"
          + "Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V";

    @Inject(method = ADD_MESSAGE, at = @At("HEAD"))
    private void haruaddon$preAddMessage(Component contents, MessageSignature signature,
                                         GuiMessageSource source, GuiMessageTag tag, CallbackInfo ci) {
        haruaddon$savedScroll = chatScrollbarPos;
        List<GuiMessage.Line> visible = ((AccessorChatHud) this).haruaddon$getVisibleMessages();
        haruaddon$savedVisibleSize = visible.size();
    }

    @Inject(method = ADD_MESSAGE, at = @At("RETURN"))
    private void haruaddon$postAddMessage(Component contents, MessageSignature signature,
                                          GuiMessageSource source, GuiMessageTag tag, CallbackInfo ci) {
        if (!ChatScrollLockModule.isEnabled()) return;
        if (haruaddon$savedScroll <= 0) return;

        List<GuiMessage.Line> visible = ((AccessorChatHud) this).haruaddon$getVisibleMessages();
        int delta = visible.size() - haruaddon$savedVisibleSize;
        if (delta < 1) delta = 1;

        chatScrollbarPos = haruaddon$savedScroll + delta;
    }
}
