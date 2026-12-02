package hauraddon.accessor;

import net.minecraft.world.InteractionHand;

public interface LivingEntityAccessor {
    boolean getSwinging();
    void setSwinging(boolean swinging);
    void setSwingingArm(InteractionHand hand);
    void setSwingTime(int swingTime);
}