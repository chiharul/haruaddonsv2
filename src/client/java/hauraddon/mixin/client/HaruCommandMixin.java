package hauraddon.mixin.client;

import hauraddon.gui.ClickGui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class HaruCommandMixin {

    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void hauraddon_openClickGuiForHaru(String command, CallbackInfo ci) {
        String normalized = command.trim();
        if (!normalized.equalsIgnoreCase("har") && !normalized.equalsIgnoreCase("haru")) {
            return;
        }

        Minecraft client = Minecraft.getInstance();
        client.execute(() -> client.gui.setScreen(new ClickGui()));
        ci.cancel();
    }
}
