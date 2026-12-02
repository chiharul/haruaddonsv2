package hauraddon.mixin.client;

import hauraddon.module.ChatCopyModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Intercepts left-clicks inside ChatScreen.
 *
 * When ChatCopyModule is on:
 *
 *   SHIFT + LMB → copies the single RENDERED LINE that was clicked.
 *   CTRL  + LMB → copies the FULL original message that owns the clicked line.
 *
 * 26.2: the private hit-test helpers were removed from ChatComponent, so the
 * clicked line index is computed from the same layout maths that
 * ChatComponent.extractRenderState uses (scale, chatBottom, entryHeight).
 */
@Mixin(ChatScreen.class)
public class MixinChatScreenCopy {

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void haruaddon$onMouseClicked(MouseButtonEvent click, boolean doubled,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (!ChatCopyModule.isEnabled()) return;
        if (click.button() != 0) return;

        Minecraft mc = Minecraft.getInstance();
        long handle = mc.getWindow().handle();

        boolean shift = GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_SHIFT)    == GLFW.GLFW_PRESS
                     || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_RIGHT_SHIFT)   == GLFW.GLFW_PRESS;
        boolean ctrl  = GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_CONTROL)  == GLFW.GLFW_PRESS
                     || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS;
        if (!shift && !ctrl) return;

        ChatComponent chat = mc.gui.hud.getChat();
        GuiMessage.Line line = haruaddon$lineAt(mc, chat, click.x(), click.y());
        if (line == null) return;

        if (shift) {
            String plain = ChatCopyModule.stripFormatting(orderedTextToString(line.content()));
            mc.keyboardHandler.setClipboard(plain);
            chat.addClientSystemMessage(Component.literal("§7[haruaddon] §aCopied line."));
        } else {
            String plain = ChatCopyModule.stripFormatting(line.parent().content().getString());
            mc.keyboardHandler.setClipboard(plain);
            chat.addClientSystemMessage(Component.literal("§7[haruaddon] §aCopied message."));
        }
        cir.setReturnValue(true);
    }

    /** Mirrors ChatComponent's foreground layout to find the line under the mouse. */
    private static GuiMessage.Line haruaddon$lineAt(Minecraft mc, ChatComponent chat, double mouseX, double mouseY) {
        AccessorChatHud acc = (AccessorChatHud) chat;
        List<GuiMessage.Line> lines = acc.haruaddon$getVisibleMessages();
        if (lines.isEmpty()) return null;

        double scale     = acc.haruaddon$invokeGetScale();
        int    maxWidth  = Mth.ceil(acc.haruaddon$invokeGetWidth() / scale);
        int    screenH   = mc.getWindow().getGuiScaledHeight();
        int    chatBottom = Mth.floor((screenH - 40) / scale);
        double spacing   = mc.options.chatLineSpacing().get();
        int    entryH    = (int) (9 * (spacing + 1.0));
        if (entryH <= 0) return null;

        double x = mouseX / scale - 4.0;
        double y = mouseY / scale;
        if (x < -4 || x > maxWidth + 8) return null;
        if (y > chatBottom) return null;

        int lineIndex = (int) Math.floor((chatBottom - y) / entryH);
        int scroll    = acc.haruaddon$getScrollPos();
        int visible   = Math.min(lines.size() - scroll, chat.getLinesPerPage());
        if (lineIndex < 0 || lineIndex >= visible) return null;

        int idx = lineIndex + scroll;
        return idx >= 0 && idx < lines.size() ? lines.get(idx) : null;
    }

    /** Collects all codepoints from a FormattedCharSequence into a plain String. */
    private static String orderedTextToString(FormattedCharSequence orderedText) {
        StringBuilder sb = new StringBuilder();
        orderedText.accept((index, style, codePoint) -> {
            sb.appendCodePoint(codePoint);
            return true;
        });
        return sb.toString();
    }
}
