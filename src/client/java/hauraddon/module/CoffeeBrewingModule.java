package hauraddon.module;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * CoffeeBrewingModule
 *
 * === "Brewing Stand" large chest ===
 *  1. If slots 38, 40, 42 are all empty, scan the player inventory for
 *     "Cheap Coffee" player heads.
 *  2. Fewer than 3 found  → close GUI, log "not enough coffee to go around".
 *  3. Three or more found → place one into each slot (267 ms apart),
 *     logging "coffee for slot <id>" per placement.
 *  4. Poll until all three slots contain "Speed V Potion", then log "brewed",
 *     shift-click each slot (267 ms apart) to collect, and loop.
 *
 * === "Trades" large chest ===
 *  Scan every slot for "Speed V Potion" items.  Middle-click each one found,
 *  waiting a random delay (tradeDelayMin–tradeDelayMax ms) between clicks.
 *  After the last click, close the GUI.
 */
public class CoffeeBrewingModule {

    // -------------------------------------------------------------------------
    // Module toggle
    // -------------------------------------------------------------------------
    private static boolean enabled = false;

    public static boolean isEnabled() { return enabled; }

    public static void toggle() { enabled = !enabled; }

    // -------------------------------------------------------------------------
    // Constants – Brewing Stand
    // -------------------------------------------------------------------------
    private static final int[]  BREW_SLOTS      = {38, 40, 42};
    private static final long   BREW_CLICK_MS   = 267;
    private static final String TITLE_BREWING   = "Brewing Stand";
    private static final String COFFEE_NAME     = "Cheap Coffee";
    private static final String BREW_POTION_NAME  = "Speed V Potion";
    private static final String TRADE_POTION_NAME = "Speed V Potion x1";

    // -------------------------------------------------------------------------
    // Constants / config – Trades
    // -------------------------------------------------------------------------
    private static final String TITLE_TRADES    = "Trades";

    /** Minimum random delay (ms) between middle-clicks in the Trades GUI. */
    public static int tradeDelayMin = 5;

    /** Maximum random delay (ms) between middle-clicks in the Trades GUI. */
    public static int tradeDelayMax = 50;

    /**
     * Click mode for the Trades GUI.
     * 0 = Left, 1 = Right, 2 = Middle, 3 = Drop
     */
    public static int tradeClickMode = 2;

    private static final Random RNG = new Random();

    // -------------------------------------------------------------------------
    // Brewing state machine
    // -------------------------------------------------------------------------
    private enum BrewState {
        IDLE,
        PLACING,
        WAITING_BREW,
        COLLECTING
    }

    private static BrewState brewState  = BrewState.IDLE;
    private static int        brewIndex = 0;
    private static final int[] coffeeInventorySlots = {-1, -1, -1};

    // -------------------------------------------------------------------------
    // Trades state machine
    // -------------------------------------------------------------------------
    private enum TradeState {
        IDLE,
        CLICKING
    }

    private static TradeState       tradeState       = TradeState.IDLE;
    private static List<Integer>    tradePotionSlots = new ArrayList<>();
    private static int              tradeIndex       = 0;

    // -------------------------------------------------------------------------
    // Shared timing
    // -------------------------------------------------------------------------
    private static long lastClickTime  = 0;
    private static long nextClickDelay = BREW_CLICK_MS; // updated per action

    // -------------------------------------------------------------------------
    // Init
    // -------------------------------------------------------------------------
    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!enabled) {
                if (brewState  != BrewState.IDLE)  resetBrew();
                if (tradeState != TradeState.IDLE) resetTrade();
                return;
            }
            tick(client);
        });
    }

    // -------------------------------------------------------------------------
    // Main tick – route to the right handler based on open GUI title
    // -------------------------------------------------------------------------
    private static void tick(Minecraft client) {
        if (client.player == null || client.level == null) return;

        if (!(client.gui.screen() instanceof ContainerScreen screen)) {
            if (brewState  != BrewState.IDLE)  resetBrew();
            if (tradeState != TradeState.IDLE) resetTrade();
            return;
        }

        String title = screen.getTitle().getString();
        ChestMenu handler = screen.getMenu();

        if (title.equals(TITLE_BREWING)) {
            if (tradeState != TradeState.IDLE) resetTrade();
            tickBrewing(client, handler);
        } else if (title.equals(TITLE_TRADES)) {
            if (brewState != BrewState.IDLE) resetBrew();
            tickTrades(client, handler);
        } else {
            if (brewState  != BrewState.IDLE)  resetBrew();
            if (tradeState != TradeState.IDLE) resetTrade();
        }
    }

    // =========================================================================
    // BREWING STAND logic
    // =========================================================================

    private static void tickBrewing(Minecraft client,
                                    ChestMenu handler) {
        switch (brewState) {
            case IDLE         -> brewIdle(client, handler);
            case PLACING      -> brewPlacing(client, handler);
            case WAITING_BREW -> brewWaiting(client, handler);
            case COLLECTING   -> brewCollecting(client, handler);
        }
    }

    private static void brewIdle(Minecraft client,
                                 ChestMenu handler) {
        for (int slot : BREW_SLOTS) {
            if (!handler.getSlot(slot).getItem().isEmpty()) return;
        }

        int chestSize = handler.getRowCount() * 9;
        int found = 0;
        for (int i = 0; i < coffeeInventorySlots.length; i++) coffeeInventorySlots[i] = -1;

        for (int idx = chestSize; idx < handler.slots.size() && found < 3; idx++) {
            if (isCheapCoffee(handler.getSlot(idx).getItem())) {
                coffeeInventorySlots[found++] = idx;
            }
        }

        if (found < 3) {
            sendChat(client, "not enough coffee to go around");
            client.player.closeContainer();
            resetBrew();
            return;
        }

        brewIndex     = 0;
        lastClickTime = 0;
        nextClickDelay = BREW_CLICK_MS;
        brewState     = BrewState.PLACING;
    }

    private static void brewPlacing(Minecraft client,
                                    ChestMenu handler) {
        if (brewIndex >= BREW_SLOTS.length) {
            brewState = BrewState.WAITING_BREW;
            return;
        }
        if (!canAct()) return;

        int invSlot  = coffeeInventorySlots[brewIndex];
        int brewSlot = BREW_SLOTS[brewIndex];

        if (invSlot < 0) { resetBrew(); return; }

        client.gameMode.handleContainerInput(handler.containerId, invSlot,  0, ContainerInput.PICKUP,     client.player);
        client.gameMode.handleContainerInput(handler.containerId, brewSlot, 0, ContainerInput.PICKUP,     client.player);

        sendChat(client, "coffee for slot " + brewSlot);
        recordClick(BREW_CLICK_MS);
        brewIndex++;
    }

    private static void brewWaiting(Minecraft client,
                                    ChestMenu handler) {
        for (int slot : BREW_SLOTS) {
            if (!isBrewPotion(handler.getSlot(slot).getItem())) return;
        }
        sendChat(client, "brewed");
        brewIndex      = 0;
        lastClickTime  = 0;
        nextClickDelay = BREW_CLICK_MS;
        brewState      = BrewState.COLLECTING;
    }

    private static void brewCollecting(Minecraft client,
                                       ChestMenu handler) {
        if (brewIndex >= BREW_SLOTS.length) {
            brewState = BrewState.IDLE;
            return;
        }
        if (!canAct()) return;

        client.gameMode.handleContainerInput(
                handler.containerId, BREW_SLOTS[brewIndex], 0, ContainerInput.QUICK_MOVE, client.player);

        recordClick(BREW_CLICK_MS);
        brewIndex++;
    }

    private static void resetBrew() {
        brewState = BrewState.IDLE;
        brewIndex = 0;
    }

    // =========================================================================
    // TRADES logic
    // =========================================================================

    private static void tickTrades(Minecraft client,
                                   ChestMenu handler) {
        switch (tradeState) {
            case IDLE     -> tradesIdle(client, handler);
            case CLICKING -> tradesClicking(client, handler);
        }
    }

    private static void tradesIdle(Minecraft client,
                                   ChestMenu handler) {
        // Scan the player's inventory slots (after the chest slots) for Speed V Potions.
        tradePotionSlots = new ArrayList<>();
        int chestSize = handler.getRowCount() * 9;

        for (int i = chestSize; i < handler.slots.size(); i++) {
            if (isTradePotion(handler.getSlot(i).getItem())) {
                tradePotionSlots.add(i);
            }
        }

        if (tradePotionSlots.isEmpty()) return; // nothing to click yet, keep polling

        tradeIndex     = 0;
        lastClickTime  = 0;
        nextClickDelay = randomTradeDelay();
        tradeState     = TradeState.CLICKING;
    }

    private static void tradesClicking(Minecraft client,
                                       ChestMenu handler) {
        if (tradeIndex >= tradePotionSlots.size()) {
            // All done — close the GUI.
            client.player.closeContainer();
            resetTrade();
            return;
        }
        if (!canAct()) return;

        int slot = tradePotionSlots.get(tradeIndex);

        // Click the slot using the configured click mode.
        performTradeClick(client, handler, slot);

        sendChat(client, "clicked potion at slot " + slot + " (" + (tradeIndex + 1) + "/" + tradePotionSlots.size() + ")");

        // Schedule the next click with a fresh random delay.
        recordClick(randomTradeDelay());
        tradeIndex++;
    }

    private static void performTradeClick(Minecraft client,
                                          ChestMenu handler,
                                          int slot) {
        switch (tradeClickMode) {
            case 0 -> // Left click
                    client.gameMode.handleContainerInput(handler.containerId, slot, 0, ContainerInput.PICKUP, client.player);
            case 1 -> // Right click
                    client.gameMode.handleContainerInput(handler.containerId, slot, 1, ContainerInput.PICKUP, client.player);
            case 2 -> // Middle click
                    client.gameMode.handleContainerInput(handler.containerId, slot, 2, ContainerInput.PICKUP, client.player);
            case 3 -> // Drop (Q)
                    client.gameMode.handleContainerInput(handler.containerId, slot, 0, ContainerInput.THROW, client.player);
        }
    }

    private static void resetTrade() {
        tradeState       = TradeState.IDLE;
        tradeIndex       = 0;
        tradePotionSlots = new ArrayList<>();
    }

    /** Returns a random delay (ms) in [tradeDelayMin, tradeDelayMax]. */
    private static long randomTradeDelay() {
        int lo = Math.min(tradeDelayMin, tradeDelayMax);
        int hi = Math.max(tradeDelayMin, tradeDelayMax);
        return lo + (hi > lo ? RNG.nextInt(hi - lo + 1) : 0);
    }

    // =========================================================================
    // Shared helpers
    // =========================================================================

    private static boolean canAct() {
        return System.currentTimeMillis() - lastClickTime >= nextClickDelay;
    }

    private static void recordClick(long delayMs) {
        lastClickTime  = System.currentTimeMillis();
        nextClickDelay = delayMs;
    }

    private static boolean isCheapCoffee(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() != Items.PLAYER_HEAD) return false;
        return stripFormatting(stack.getHoverName().getString()).contains(COFFEE_NAME);
    }

    private static boolean isBrewPotion(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stripFormatting(stack.getHoverName().getString()).contains(BREW_POTION_NAME);
    }

    private static boolean isTradePotion(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stripFormatting(stack.getHoverName().getString()).contains(TRADE_POTION_NAME);
    }

    private static String stripFormatting(String raw) {
        return raw.replaceAll("§[0-9a-fk-or]", "");
    }

    private static void sendChat(Minecraft client, String message) {
        if (client.player != null)
            client.player.sendSystemMessage(Component.literal("[CoffeeBrew] " + message));
    }
}