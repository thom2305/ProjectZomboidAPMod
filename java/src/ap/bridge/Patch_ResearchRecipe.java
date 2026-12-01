package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.scripting.entity.components.crafting.CraftRecipe", methodName = "canResearch")
public class Patch_ResearchRecipe {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.This zombie.scripting.entity.components.crafting.CraftRecipe self) {
        return APRecipes.blockResearch(self);
    }
}
