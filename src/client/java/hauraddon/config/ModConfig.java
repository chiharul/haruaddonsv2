package hauraddon.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import hauraddon.overlay.OverlayModuleConfig;
import net.fabricmc.loader.api.FabricLoader;
import hauraddon.module.*;
import hauraddon.module.routines.Routine;
import hauraddon.gui.KeybindManager;


import java.io.*;
import java.nio.file.Path;

public class ModConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("haruaddon.json");

    public static class ConfigData {
        public boolean pickaxeSwap = true;
        public boolean ghastRightClick = false;
        public boolean autoClicker = false;
        public boolean autoFishHaruMode = false;
        public boolean autoFishZenMode = false;
        public boolean itemFrameClicker = false;
        public boolean hideItemTooltip = false;
        public boolean leverFlipper = false;
        public boolean spiritBear = false;
        public int fishMode = 1;
        public boolean bFFList = false;
        public boolean particles = false;
        public boolean instagramBridge = false;
        public boolean igSoundEnabled = true;
        public float igSoundVolume = 1.0f;
        public String igSoundId = "haruaddon:ig_notify";
        //shitterlist
        public boolean friendListF7 = true;
        public boolean friendListM4 = true;
        public boolean friendListM5 = true;
        public boolean friendListM6 = true;
        public boolean friendListM7 = true;
        public int friendListMode = 1;
        //sstriggerbot
        public boolean simonSays = false;
        public boolean simonSaysAnnounce = true;

        public boolean chatClickItems = true;

        public boolean tooltipCleaner = false;
        public boolean autoConversation = false;

        public boolean coalXray = false;
        public boolean thornModule = false;
        public String thornRoutine = ""; // name of the selected routine
        public boolean coffeeBrew = false;
        public int tradeDelayMin = 5;
        public int tradeDelayMax = 50;

        // keybinds (keyFormat 2 = SDL scancodes, 26.3+; older files hold GLFW codes)
        public int keyFormat = 0;
        public int pickaxeSwapKey = -1;
        public int ghastRightClickKey = -1;
        public int autoClickerKey = -1;
        public int autoFishKey = -1;
        public int itemFrameClickerKey = -1;
        public int hideItemTooltipKey = -1;
        public int leverFlipperKey = -1;
        public int chatBypassKey = -1;
        public boolean chatBypass = true;
        public int chatBypassMode = 1;
        public int spiritBearKey = -1;
        public int spiritBearDelay = 1;
        //trail
        public float particleSize = 1.0f;
        public int particleCount = 3;
        public int particleInterval = 2;
        public String particleColor = "FF0000";
        public int particleMode = 1;
        public int particleMaxPoints = 20;
        public int tradeClickMode = 2;

        public boolean noPlaceDelay = false;

        public boolean coalClicker = false;

        public String stalkTracerColor = "FF5555";


        public boolean ghastSkinAnimator = false;
        public boolean ghastAudioPlayer = false;
        public int ghastAudioVolume = 100;

        public boolean chatHeightModule = false;
        public int     chatHeightValue  = 160;

        public boolean chatCopyModule   = false;

        public boolean chatScrollLock   = false;
        public boolean lmChat = false;
    }

    public static void save() {
        ConfigData data = new ConfigData();
        data.keyFormat = 2;
        data.pickaxeSwap = PickaxeSwap.isEnabled();
        data.ghastRightClick = GhastRightClick.isEnabled();
        data.autoClicker = AutoClicker.isEnabled();
        data.autoFishHaruMode = AutoFishHaruMode.isEnabled();
        data.autoFishZenMode = AutoFishZenMode.isEnabled();
        data.itemFrameClicker = ItemFrameClicker.isEnabled();
        data.hideItemTooltip = HideItemTooltip.isEnabled();
        data.leverFlipper = LeverFlipper.isEnabled();
        data.particles = ParticleTrail.isEnabled();
        data.instagramBridge = InstagramBridge.isEnabled();
        data.igSoundEnabled = InstagramBridge.soundEnabled;
        data.igSoundVolume = InstagramBridge.soundVolume;
        data.igSoundId = InstagramBridge.soundId;

        data.fishMode = KeybindManager.selectedFishMode;
        data.bFFList = FriendList.isEnabled();

        //shitterlist
        data.friendListF7 = FriendList.f7Enabled;
        data.friendListM4 = FriendList.m4Enabled;
        data.friendListM5 = FriendList.m5Enabled;
        data.friendListM6 = FriendList.m6Enabled;
        data.friendListM7 = FriendList.m7Enabled;
        data.friendListMode = FriendList.displayMode;
        data.spiritBearDelay = hauraddon.module.SpiritBearClicker.delayTicks;

        // keybinds
        data.pickaxeSwapKey = KeybindManager.getKey("PickaxeSwap");
        data.ghastRightClickKey = KeybindManager.getKey("GhastUse");
        data.autoClickerKey = KeybindManager.getKey("AutoClicker");
        data.autoFishKey = KeybindManager.getKey("AutoFish");
        data.itemFrameClickerKey = KeybindManager.getKey("ItemFrameClick");
        data.hideItemTooltipKey = KeybindManager.getKey("HideTooltip");
        data.leverFlipperKey = KeybindManager.getKey("LeverFlipper");
        data.chatBypassKey = KeybindManager.getKey("ChatBypass");
        data.chatBypass = ChatBypass.isEnabled();
        data.chatBypassMode = ChatBypass.getMode();
        data.spiritBearKey = KeybindManager.getKey("SpiritBear");

        //trail
        data.particleSize = ParticleTrail.size;
        data.particleCount = ParticleTrail.count;
        data.particleInterval = ParticleTrail.interval;
        data.particleColor = ParticleTrail.hexColor;
        //sstriggerbot
        data.simonSays = SimonSays.isEnabled();
        data.simonSaysAnnounce = SimonSays.announceTime;
        data.chatClickItems = hauraddon.module.ChatClickItems.isEnabled();
        data.noPlaceDelay = NoPlaceDelay.isEnabled();
        data.coalClicker = CoalBlockClicker.isEnabled();
        data.tooltipCleaner = TooltipCleaner.isEnabled();
        data.stalkTracerColor = StalkTracer.getColorHex();
        data.autoConversation = AutoConversationModule.isEnabled();
        data.coalXray = CoalXray.isEnabled();
        data.thornModule = ThornModule.isEnabled();
        // save whichever routine is currently selected
        data.thornRoutine = ThornModule.getRoutines().stream()
                .filter(r -> ThornModule.isRoutineEnabled(r.getName()))
                .map(r -> r.getName())
                .findFirst().orElse("");

        data.coffeeBrew = CoffeeBrewingModule.isEnabled();
        data.tradeDelayMin = CoffeeBrewingModule.tradeDelayMin;
        data.tradeDelayMax = CoffeeBrewingModule.tradeDelayMax;
        data.tradeClickMode = CoffeeBrewingModule.tradeClickMode;

        data.ghastSkinAnimator = GhastSkinAnimator.isEnabled();
        data.ghastAudioPlayer = GhastAudioPlayer.isEnabled();
        data.ghastAudioVolume = GhastAudioPlayer.getVolume();


        data.chatHeightModule = ChatHeightModule.isEnabled();
        data.chatHeightValue  = ChatHeightModule.chatHeight;
        data.chatCopyModule   = ChatCopyModule.isEnabled();
        data.chatScrollLock   = ChatScrollLockModule.isEnabled();

        data.lmChat = LmChatModule.isEnabled();




        try (Writer writer = new FileWriter(CONFIG_PATH.toFile())) {
            GSON.toJson(data, writer);
        } catch (IOException e) {
            e.printStackTrace();
        }

        // Write the overlay block into the same file after the base fields are written.
        // OverlayModuleConfig.save() reads the file back, merges in the "overlay" key,
        // and rewrites — so the base fields are never lost.
        OverlayModuleConfig.save();
    }

    public static void load() {
        if (!CONFIG_PATH.toFile().exists()) return;

        try (Reader reader = new FileReader(CONFIG_PATH.toFile())) {
            ConfigData data = GSON.fromJson(reader, ConfigData.class);
            if (data == null) return;

            if (data.pickaxeSwap != PickaxeSwap.isEnabled()) PickaxeSwap.toggle();
            if (data.ghastRightClick != GhastRightClick.isEnabled()) GhastRightClick.toggle();
            if (data.chatBypass != ChatBypass.isEnabled()) ChatBypass.toggle();
            ChatBypass.setMode(data.chatBypassMode == 2 ? 2 : 1);
            if (data.autoClicker != AutoClicker.isEnabled()) AutoClicker.toggle();
            if (data.autoFishHaruMode != AutoFishHaruMode.isEnabled()) AutoFishHaruMode.toggle();
            if (data.autoFishZenMode != AutoFishZenMode.isEnabled()) AutoFishZenMode.toggle();
            if (data.itemFrameClicker != ItemFrameClicker.isEnabled()) ItemFrameClicker.toggle();
            if (data.hideItemTooltip != HideItemTooltip.isEnabled()) HideItemTooltip.toggle();
            if (data.leverFlipper != LeverFlipper.isEnabled()) LeverFlipper.toggle();
            if (data.spiritBear != SpiritBearClicker.isEnabled()) SpiritBearClicker.toggle();
            if (data.particles != ParticleTrail.isEnabled()) ParticleTrail.toggle();

            if (data.instagramBridge != InstagramBridge.isEnabled()) InstagramBridge.toggle();
            InstagramBridge.soundEnabled = data.igSoundEnabled;
            InstagramBridge.soundVolume = data.igSoundVolume;
            InstagramBridge.soundId = data.igSoundId != null ? data.igSoundId : "haruaddon:ig_notify";

            //friendslist
            if (data.bFFList != FriendList.isEnabled()) FriendList.toggle();
            FriendList.f7Enabled = data.friendListF7;
            FriendList.m4Enabled = data.friendListM4;
            FriendList.m5Enabled = data.friendListM5;
            FriendList.m6Enabled = data.friendListM6;
            FriendList.m7Enabled = data.friendListM7;
            FriendList.displayMode = data.friendListMode;

            //sstriggerbot
            if (data.simonSays != SimonSays.isEnabled()) SimonSays.toggle();
            SimonSays.announceTime = data.simonSaysAnnounce;

            if (data.chatClickItems != hauraddon.module.ChatClickItems.isEnabled())
                hauraddon.module.ChatClickItems.toggle();

            if (data.noPlaceDelay != NoPlaceDelay.isEnabled())
                NoPlaceDelay.toggle();

            if (data.coalClicker != CoalBlockClicker.isEnabled()) CoalBlockClicker.toggle();
            if (data.tooltipCleaner != TooltipCleaner.isEnabled()) TooltipCleaner.toggle();
            StalkTracer.setColorHex(data.stalkTracerColor);
            // spirit bear
            hauraddon.module.SpiritBearClicker.delayTicks = data.spiritBearDelay;
            KeybindManager.selectedFishMode = data.fishMode;

            // keybinds
            KeybindManager.setKeyIfBound("PickaxeSwap", data.keyFormat >= 2 ? data.pickaxeSwapKey : hauraddon.util.Keys.fromGlfw(data.pickaxeSwapKey));
            KeybindManager.setKeyIfBound("GhastUse", data.keyFormat >= 2 ? data.ghastRightClickKey : hauraddon.util.Keys.fromGlfw(data.ghastRightClickKey));
            KeybindManager.setKeyIfBound("AutoClicker", data.keyFormat >= 2 ? data.autoClickerKey : hauraddon.util.Keys.fromGlfw(data.autoClickerKey));
            KeybindManager.setKeyIfBound("AutoFish", data.keyFormat >= 2 ? data.autoFishKey : hauraddon.util.Keys.fromGlfw(data.autoFishKey));
            KeybindManager.setKeyIfBound("ItemFrameClick", data.keyFormat >= 2 ? data.itemFrameClickerKey : hauraddon.util.Keys.fromGlfw(data.itemFrameClickerKey));
            KeybindManager.setKeyIfBound("HideTooltip", data.keyFormat >= 2 ? data.hideItemTooltipKey : hauraddon.util.Keys.fromGlfw(data.hideItemTooltipKey));
            KeybindManager.setKeyIfBound("LeverFlipper", data.keyFormat >= 2 ? data.leverFlipperKey : hauraddon.util.Keys.fromGlfw(data.leverFlipperKey));
            KeybindManager.setKeyIfBound("ChatBypass", data.keyFormat >= 2 ? data.chatBypassKey : hauraddon.util.Keys.fromGlfw(data.chatBypassKey));
            KeybindManager.setKeyIfBound("SpiritBear", data.keyFormat >= 2 ? data.spiritBearKey : hauraddon.util.Keys.fromGlfw(data.spiritBearKey));

            //trail
            ParticleTrail.size = data.particleSize;
            ParticleTrail.count = data.particleCount;
            ParticleTrail.interval = data.particleInterval;
            ParticleTrail.hexColor = data.particleColor;

            if (data.autoConversation != AutoConversationModule.isEnabled()) AutoConversationModule.toggle();
            if (data.coalXray != CoalXray.isEnabled())
                CoalXray.toggle();

            if (data.thornModule != ThornModule.isEnabled()) ThornModule.toggle();
            // restore selected routine
            if (data.thornRoutine != null && !data.thornRoutine.isEmpty()) {
                ThornModule.getRoutines().forEach(r -> {
                    boolean shouldBeOn = r.getName().equals(data.thornRoutine);
                    if (ThornModule.isRoutineEnabled(r.getName()) != shouldBeOn)
                        ThornModule.toggleRoutine(r.getName());
                });
            }
            if (data.coffeeBrew != CoffeeBrewingModule.isEnabled()) CoffeeBrewingModule.toggle();
            CoffeeBrewingModule.tradeDelayMin = data.tradeDelayMin;
            CoffeeBrewingModule.tradeDelayMax = data.tradeDelayMax;
            CoffeeBrewingModule.tradeClickMode = data.tradeClickMode;

            // Ghast modules are deferred — actual decode starts when the player joins
            // a world (see HaruaddonClient JOIN listener), so the resource manager,
            // OpenAL context, and entity textures are guaranteed to be ready.
            if (data.ghastSkinAnimator) GhastSkinAnimator.setWantsToBeEnabled(true);
            GhastAudioPlayer.setVolume(data.ghastAudioVolume);




            if (data.chatHeightModule != ChatHeightModule.isEnabled()) ChatHeightModule.toggle();
            ChatHeightModule.chatHeight = data.chatHeightValue;
            if (data.chatCopyModule != ChatCopyModule.isEnabled()) ChatCopyModule.toggle();
            if (data.chatScrollLock != ChatScrollLockModule.isEnabled()) ChatScrollLockModule.toggle();

            if (data.lmChat != LmChatModule.isEnabled()) LmChatModule.toggle();




        } catch (IOException e) {
            e.printStackTrace();
        }

        // Load the overlay block separately — it reads the same file and pulls
        // out the "overlay" JSON key without disturbing anything else.
        OverlayModuleConfig.load();
    }
}