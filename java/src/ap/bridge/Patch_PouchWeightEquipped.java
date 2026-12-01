package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.inventory.types.InventoryContainer", methodName = "getEquippedWeight")
public class Patch_PouchWeightEquipped {
    @Patch.OnExit
    public static void exit(@Patch.This zombie.inventory.InventoryItem self,
                            @Patch.Return(readOnly = false) float result) {
        if (APBridge.isPouch(self)) result = 0f;
    }
}
