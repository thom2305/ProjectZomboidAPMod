package ap.bridge;

import zombie.scripting.ScriptManager;
import zombie.scripting.entity.components.crafting.CraftRecipe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class APRecipeDump {
    private static final Path FILE = Paths.get(System.getProperty("user.home"), "Zomboid", "ap-recipes-dump.txt");

    private APRecipeDump() {}

    public static String run() {
        List<CraftRecipe> all = new ArrayList<>(ScriptManager.instance.getAllCraftRecipes());
        all.addAll(ScriptManager.instance.getAllBuildableRecipes());

        Map<String, List<String>> byCategory = new TreeMap<>();
        for (CraftRecipe r : all) {
            byCategory.computeIfAbsent(String.valueOf(r.getCategory()), k -> new ArrayList<>()).add(describe(r));
        }

        StringBuilder out = new StringBuilder();
        byCategory.forEach((category, recipes) -> {
            recipes.sort(String.CASE_INSENSITIVE_ORDER);
            out.append(category).append(" (").append(recipes.size()).append(")\n");
            for (String r : recipes) out.append("  ").append(r).append('\n');
        });
        try {
            Files.writeString(FILE, out);
        } catch (IOException e) {
            return "recipe dump failed: " + e;
        }
        return all.size() + " recipes written to " + FILE;
    }

    private static String describe(CraftRecipe r) {
        StringBuilder s = new StringBuilder(r.getName());
        for (int i = 0; i < r.getRequiredSkillCount(); i++) {
            s.append(i == 0 ? ": " : ", ").append(r.getRequiredSkill(i).getPerk().getId())
             .append(' ').append(r.getRequiredSkill(i).getLevel());
        }
        return s.toString();
    }
}
