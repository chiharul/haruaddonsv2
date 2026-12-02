package hauraddon.mixin.client;

import hauraddon.accessor.MinecraftAccessor;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin implements MinecraftAccessor {

    // startAttack returns boolean — the previous void signature caused "No candidates found"
    @Invoker("startAttack")
    public abstract boolean invokeStartAttack();

    @Invoker("continueAttack")
    public abstract void invokeContinueAttack(boolean breaking);
}