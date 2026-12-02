package hauraddon.module;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

public class ModSounds {

    public static final SoundEvent IG_NOTIFY = register("ig_notify");
    public static final SoundEvent DISCONNECT = register("disconnect");

    private static SoundEvent register(String id) {
        Identifier identifier = Identifier.fromNamespaceAndPath("haruaddon", id);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, identifier, SoundEvent.createVariableRangeEvent(identifier));
    }

    public static void initialize() {}
}