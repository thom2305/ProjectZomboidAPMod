package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.characters.IsoGameCharacter", methodName = "learnRecipe")
public class Patch_LearnRecipe {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) String name) {
        return APRecipes.blockLearning(name);
    }
}
