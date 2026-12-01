package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.characters.IsoGameCharacter", methodName = "Eat")
public class Patch_Eat {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.This zombie.characters.IsoGameCharacter self,
                                @Patch.Argument(0) zombie.inventory.InventoryItem item) {
        return APConsume.blockEating(self, item);
    }
}
