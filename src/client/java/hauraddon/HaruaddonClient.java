package hauraddon;

import com.mojang.blaze3d.platform.InputConstants;
import hauraddon.command.*;
import hauraddon.config.ModConfig;
import hauraddon.gui.ClickGui;
import hauraddon.gui.KeybindManager;
import hauraddon.module.*;
import hauraddon.overlay.OverlayDataCollector;
import hauraddon.overlay.OverlayModuleConfig;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

public class HaruaddonClient implements ClientModInitializer {

	public static KeyMapping openGuiKey;
	public static CoalXray coalXray;

	@Override
	public void onInitializeClient() {
		// 1. Keybind manager first — module toggles persist through it, so its
		//    config path must exist before ModConfig.load() starts toggling modules.
		KeybindManager.init();

		// 2. Config
		ModSounds.initialize();
		GhastSkinAnimator.init();
		GhastAudioPlayer.init();
		hauraddon.gui.GuiStyle.load();
		ModConfig.load();
		OverlayModuleConfig.load();

		// 3. GUI keybind (Right Shift by default, rebindable in Controls)
		openGuiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"open_gui",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_RIGHT_SHIFT,
				KeyMapping.Category.MISC
		));

		// 4. Commands
		HaruCommand.register();
		InstagramCommand.register();
		FriendListCommand.init();
		StalkTracerCommand.init();
		ThornCommand.register();

		// 5. Modules
		SpiritBearClicker.init();
		ItemFrameClicker.init();
		AutoClicker.init();
		PickaxeSwap.init();
		GhastRightClick.init();
		AutoFishHaruMode.init();
		AutoFishZenMode.init();
		ChatBypass.init();
		LeverFlipper.init();
		FriendList.init();
		ShitterList.init();
		TooltipCleaner.init();
		ChatDisconnectModule.init();
		ChatDisconnectModule2.init();
		ParticleTrail.init();
		StalkTracer.init();
		SimonSays.init();
		NoPlaceDelay.init();
		CoalBlockClicker.init();
		AutoConversationModule.init();
		ThornModule.init();
		CoffeeBrewingModule.init();
		coalXray = new CoalXray();

		LmChatModule.setEnabled(false); // off by default; toggle via GUI or config

		// ShitterList keeps its enabled state in keybinds.txt (not haruaddon.json)
		KeybindManager.registerModule("ShitterList", ShitterList::enable, ShitterList::disable);
		KeybindManager.applyEnabledStates();

		// 6. Toggle keybinds — every module listed in the ClickGui can be bound.
		//    (PickaxeSwap is excluded: its key is a hold-to-mine key handled in PickaxeSwap itself.)
		registerToggles();

		// Starts the TCP server and the per-tick data push
		OverlayDataCollector.init();

		// Ghast modules need the resource manager + OpenAL context, which are only
		// guaranteed once the player is actually in a world. Fire the deferred enable here.
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
				GhastSkinAnimator.scheduleEnableOnJoin());

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openGuiKey.consumeClick()) {
				client.gui.setScreen(new ClickGui());
			}
		});
	}

	private static void registerToggles() {
		KeybindManager.registerToggle("GhastUse",        GhastRightClick::toggle);
		KeybindManager.registerToggle("AutoClicker",     AutoClicker::toggle);
		KeybindManager.registerToggle("AutoFish", () -> {
			if (KeybindManager.selectedFishMode == 1) AutoFishHaruMode.toggle();
			else AutoFishZenMode.toggle();
		});
		KeybindManager.registerToggle("ItemFrameClick",  ItemFrameClicker::toggle);
		KeybindManager.registerToggle("HideTooltip",     HideItemTooltip::toggle);
		KeybindManager.registerToggle("LeverFlipper",    LeverFlipper::toggle);
		KeybindManager.registerToggle("ChatBypass",      ChatBypass::toggle);
		KeybindManager.registerToggle("SpiritBear",      SpiritBearClicker::toggle);
		KeybindManager.registerToggle("SimonSays",       SimonSays::toggle);
		KeybindManager.registerToggle("CoalClicker",     CoalBlockClicker::toggle);
		KeybindManager.registerToggle("CoalXray",        CoalXray::toggle);
		KeybindManager.registerToggle("ThornBot",        ThornModule::toggle);
		KeybindManager.registerToggle("ShitterList",     ShitterList::toggle);
		KeybindManager.registerToggle("FriendList",      FriendList::toggle);
		KeybindManager.registerToggle("ParticleTrail",   ParticleTrail::toggle);
		KeybindManager.registerToggle("IGBridge",        InstagramBridge::toggle);
		KeybindManager.registerToggle("ChatClickItems",  ChatClickItems::toggle);
		KeybindManager.registerToggle("NoPlaceDelay",    NoPlaceDelay::toggle);
		KeybindManager.registerToggle("TooltipCleaner",  TooltipCleaner::toggle);
		KeybindManager.registerToggle("AutoConversation", AutoConversationModule::toggle);
		KeybindManager.registerToggle("CoffeeBrew",      CoffeeBrewingModule::toggle);
		KeybindManager.registerToggle("ChatHeight",      ChatHeightModule::toggle);
		KeybindManager.registerToggle("ChatCopy",        ChatCopyModule::toggle);
		KeybindManager.registerToggle("ChatScrollLock",  ChatScrollLockModule::toggle);
		KeybindManager.registerToggle("LmChat",          LmChatModule::toggle);
		KeybindManager.registerToggle("CustomGhast",     GhastSkinAnimator::toggle);
	}
}
