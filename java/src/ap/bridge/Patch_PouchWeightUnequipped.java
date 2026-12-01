package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.inventory.InventoryItem", methodName = "getUnequippedWeight")
public class Patch_PouchWeightUnequipped {
    @Patch.OnExit
    public static void exit(@Patch.This zombie.inventory.InventoryItem self,
                            @Patch.Return(readOnly = false) float result) {
        if (APBridge.isPouch(self)) result = 0f;
    }
}
