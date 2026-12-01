package ap.bridge;

public class Main {
    public static void main(String[] args) {
        for (String name : new String[] {
                // A target loaded while another is being patched stays unpatched
                "zombie.characters.IsoGameCharacter",
                "zombie.scripting.entity.components.crafting.CraftRecipe",
                "zombie.inventory.RecipeManager",
                "org.lwjglx.opengl.Display",
                "org.lwjglx.input.Keyboard",
                "org.lwjglx.input.Mouse" }) {
            try {
                Class.forName(name, false, Main.class.getClassLoader());
            } catch (Throwable t) {
                APLog.log("[AP Bridge] could not preload " + name + ": " + t);
            }
        }
    }
}
