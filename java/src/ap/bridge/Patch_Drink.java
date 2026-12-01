package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.characters.IsoGameCharacter", methodName = "DrinkFluid")
public class Patch_Drink {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.This zombie.characters.IsoGameCharacter self,
                                @Patch.Argument(0) zombie.entity.components.fluids.FluidContainer fluids) {
        return APConsume.blockDrinking(self, fluids);
    }
}
