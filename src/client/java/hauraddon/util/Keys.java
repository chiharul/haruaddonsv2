package hauraddon.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

/**
 * Input helpers for Minecraft 26.3+, which replaced GLFW with SDL3.
 *
 * Key codes are now SDL scancodes (A = 4, Esc = 41, ...) and mouse buttons
 * are 1-based (left = 1, middle = 2, right = 3). Everything in the mod goes
 * through here instead of calling GLFW.
 */
public final class Keys {
    private Keys() {}

    public static final int MOUSE_LEFT = InputConstants.MOUSE_BUTTON_LEFT;
    public static final int MOUSE_MIDDLE = InputConstants.MOUSE_BUTTON_MIDDLE;
    public static final int MOUSE_RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;

    /** True while the key (SDL scancode) is held. */
    public static boolean isDown(int key) {
        if (key < 0) return false;
        try { return InputConstants.isKeyDown(key); } catch (Throwable t) { return false; }
    }

    public static boolean shiftDown() { return isDown(InputConstants.KEY_LSHIFT) || isDown(InputConstants.KEY_RSHIFT); }
    public static boolean ctrlDown() { return isDown(InputConstants.KEY_LCONTROL) || isDown(InputConstants.KEY_RCONTROL); }

    public static boolean leftMouseDown() { return Minecraft.getInstance().mouseHandler.isLeftPressed(); }
    public static boolean rightMouseDown() { return Minecraft.getInstance().mouseHandler.isRightPressed(); }

    /** Short display name for a key, e.g. "R", "LSHIFT", "F5". */
    public static String name(int key) {
        if (key < 0) return "NONE";
        String special = switch (key) {
            case InputConstants.KEY_LSHIFT -> "LSHIFT";
            case InputConstants.KEY_RSHIFT -> "RSHIFT";
            case InputConstants.KEY_LCONTROL -> "LCTRL";
            case InputConstants.KEY_RCONTROL -> "RCTRL";
            case InputConstants.KEY_LALT -> "LALT";
            case InputConstants.KEY_RALT -> "RALT";
            case InputConstants.KEY_SPACE -> "SPACE";
            case InputConstants.KEY_TAB -> "TAB";
            case InputConstants.KEY_CAPSLOCK -> "CAPS";
            case InputConstants.KEY_BACKSPACE -> "BACK";
            case InputConstants.KEY_DELETE -> "DEL";
            case InputConstants.KEY_INSERT -> "INS";
            case InputConstants.KEY_HOME -> "HOME";
            case InputConstants.KEY_END -> "END";
            case InputConstants.KEY_PAGEUP -> "PGUP";
            case InputConstants.KEY_PAGEDOWN -> "PGDN";
            case InputConstants.KEY_UP -> "UP";
            case InputConstants.KEY_DOWN -> "DOWN";
            case InputConstants.KEY_LEFT -> "LEFT";
            case InputConstants.KEY_RIGHT -> "RIGHT";
            default -> null;
        };
        if (special != null) return special;
        if (key >= InputConstants.KEY_F1 && key <= InputConstants.KEY_F12) return "F" + (key - InputConstants.KEY_F1 + 1);
        try {
            String s = InputConstants.Type.KEYBOARD.getOrCreate(key).getDisplayName().getString();
            if (s != null && !s.isBlank()) return s.toUpperCase();
        } catch (Throwable ignored) { }
        return "KEY_" + key;
    }

    /**
     * Converts a GLFW key code (what 26.2 and older saved) to the SDL scancode
     * 26.3 uses, so existing keybind configs keep working. Returns -1 for
     * codes with no equivalent.
     */
    public static int fromGlfw(int g) {
        if (g < 0) return -1;
        if (g >= 65 && g <= 90) return 4 + (g - 65);           // A..Z
        if (g >= 49 && g <= 57) return 30 + (g - 49);          // 1..9
        if (g == 48) return 39;                                 // 0
        if (g >= 290 && g <= 301) return 58 + (g - 290);       // F1..F12
        if (g >= 321 && g <= 329) return 89 + (g - 321);       // KP1..KP9
        return switch (g) {
            case 320 -> 98;   // KP0
            case 335 -> 88;   // KP enter
            case 257 -> 40;   // enter
            case 256 -> 41;   // escape
            case 259 -> 42;   // backspace
            case 258 -> 43;   // tab
            case 32 -> 44;    // space
            case 45 -> 45;    // minus
            case 61 -> 46;    // equal
            case 91 -> 47;    // [
            case 93 -> 48;    // ]
            case 92 -> 49;    // backslash
            case 59 -> 51;    // ;
            case 39 -> 52;    // '
            case 96 -> 53;    // `
            case 44 -> 54;    // ,
            case 46 -> 55;    // .
            case 47 -> 56;    // /
            case 280 -> 57;   // caps lock
            case 260 -> 73;   // insert
            case 268 -> 74;   // home
            case 266 -> 75;   // page up
            case 261 -> 76;   // delete
            case 269 -> 77;   // end
            case 267 -> 78;   // page down
            case 262 -> 79;   // right
            case 263 -> 80;   // left
            case 264 -> 81;   // down
            case 265 -> 82;   // up
            case 341 -> 224;  // left ctrl
            case 340 -> 225;  // left shift
            case 342 -> 226;  // left alt
            case 343 -> 227;  // left super
            case 345 -> 228;  // right ctrl
            case 344 -> 229;  // right shift
            case 346 -> 230;  // right alt
            case 347 -> 231;  // right super
            default -> -1;
        };
    }
}
