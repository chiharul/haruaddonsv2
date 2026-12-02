package hauraddon.module;

/**
 * ChatCopyModule
 * --------------
 * When enabled, adds two copy shortcuts inside the chat screen:
 *
 *   SHIFT + left-click on a message line  →  copies only the clicked line
 *   CTRL  + left-click on a message line  →  copies the full message (all lines
 *                                             that belong to the same original
 *                                             chat message, i.e. wrapped lines
 *                                             are joined back together)
 *
 * Both copy as plain unformatted text (all § colour/format codes stripped).
 *
 * The actual interception is handled in MixinChatScreenCopy.
 */
public class ChatCopyModule {

    private static boolean enabled = false;

    public static boolean isEnabled() { return enabled; }

    public static void toggle() { enabled = !enabled; }

    public static void setEnabled(boolean value) { enabled = value; }

    // -----------------------------------------------------------------------
    // Utility – strip Minecraft formatting codes from a string
    // -----------------------------------------------------------------------
    public static String stripFormatting(String text) {
        if (text == null) return "";
        // Remove §x codes (§ followed by any character)
        return text.replaceAll("§[0-9a-fk-orA-FK-OR]", "");
    }
}