package hauraddon.mixin.client;

import hauraddon.accessor.LivingEntityAccessor;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin implements LivingEntityAccessor {

    @Shadow public boolean swinging;
    @Shadow public InteractionHand swingingArm;
    @Shadow public int swingTime;

    @Override
    public boolean getSwinging() {
        return this.swinging;
    }

    @Override
    public void setSwinging(boolean swinging) {
        this.swinging = swinging;
    }

    @Override
    public void setSwingingArm(InteractionHand hand) {
        this.swingingArm = hand;
    }

    @Override
    public void setSwingTime(int swingTime) {
        this.swingTime = swingTime;
    }
}