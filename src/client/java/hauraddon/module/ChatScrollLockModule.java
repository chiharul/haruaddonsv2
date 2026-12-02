package hauraddon.module;

/**
 * ChatScrollLockModule
 * ---------------------
 * When enabled, prevents the chat HUD from auto-scrolling back to the
 * bottom whenever a new message is added while the player has manually
 * scrolled up to read older messages.
 *
 * Vanilla behaviour: every time a new chat message is received,
 * {@code ChatHud#addMessage} resets the scroll offset to 0 (bottom) if the
 * chat is not currently held at the bottom. This module suppresses that reset.
 *
 * The interception is in MixinChatHudScrollLock.
 */
public class ChatScrollLockModule {

    private static boolean enabled = false;

    public static boolean isEnabled() { return enabled; }

    public static void toggle() { enabled = !enabled; }

    public static void setEnabled(boolean value) { enabled = value; }
}
