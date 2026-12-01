package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.inventory.RecipeManager", methodName = "getEvolvedRecipe")
public class Patch_EvolvedRecipe {
    @Patch.OnExit
    public static void exit(@Patch.Return java.util.ArrayList<zombie.scripting.objects.EvolvedRecipe> result) {
        APRecipes.hideEvolved(result);
    }
}
