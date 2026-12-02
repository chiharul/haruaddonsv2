package hauraddon.accessor;

/**
 * Mixin accessor for net.minecraft.world.entity.player.Inventory —
 * lets us directly set the selected hotbar slot without going through the
 * normal slot-switching packet, which would cause lag.
 *
 * In 26.1 (Mojang mappings) the class is named Inventory (not PlayerInventory)
 * and the field is `selected` (not `selectedSlot`).
 *
 * The actual @Mixin + @Accessor implementation lives in PlayerInventoryMixin.
 * This interface is the contract that callers use.
 */
public interface InventoryAccessor {
    int getSelected();
    void setSelected(int slot);
}