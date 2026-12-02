package hauraddon.mixin.client;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/**
 * Exposes private state of ChatComponent (26.2 Mojang names).
 *
 * 26.2 removed screenToChatX/Y, getMessageLineIndexAt and getMessageEndIndexAt,
 * so the clicked line is now computed from the same geometry ChatComponent
 * uses when it renders (see MixinChatScreenCopy).
 *
 * GuiMessage.Line is a public record in 26.2 — content() and parent() are
 * called directly, no accessor needed.
 */
@Mixin(ChatComponent.class)
public interface AccessorChatHud {

    /** Full (unwrapped) messages, newest first. */
    @Accessor("allMessages")
    List<GuiMessage> haruaddon$getMessages();

    /** Rendered (wrapped) lines, newest first. */
    @Accessor("trimmedMessages")
    List<GuiMessage.Line> haruaddon$getVisibleMessages();

    @Accessor("chatScrollbarPos")
    int haruaddon$getScrollPos();

    @Invoker("getScale")
    double haruaddon$invokeGetScale();

    @Invoker("getWidth")
    int haruaddon$invokeGetWidth();
}
