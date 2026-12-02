package hauraddon.module;

/**
 * ChatHeightModule
 * ----------------
 * When enabled, overrides the vanilla chat height so the chat window is as
 * tall as the configured value (in pixels) while the chat screen is open.
 *
 * Wired up via MixinChatScreen (see MixinChatScreen.java).
 */
public class ChatHeightModule {

    private static boolean enabled = false;

    /** Height in pixels that the chat box should occupy while open. */
    public static int chatHeight = 160; // vanilla default is ~90 for "focused" height

    public static boolean isEnabled() { return enabled; }

    public static void toggle() { enabled = !enabled; }

    public static void setEnabled(boolean value) { enabled = value; }
}
