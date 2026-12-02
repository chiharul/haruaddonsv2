package hauraddon.mixin.client;

import hauraddon.accessor.InventoryAccessor;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

// In 26.1 (Mojang/unobfuscated mappings):
//   net.minecraft.entity.player.PlayerInventory  ->  net.minecraft.world.entity.player.Inventory
//   field `selectedSlot`                         ->  field `selected`
@Mixin(Inventory.class)
public abstract class PlayerInventoryMixin implements InventoryAccessor {

    @Shadow
    public int selected;

    @Override
    public int getSelected() {
        return this.selected;
    }

    @Override
    public void setSelected(int slot) {
        this.selected = slot;
    }
}