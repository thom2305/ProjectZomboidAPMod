package ap.bridge;

import zombie.scripting.ScriptManager;
import zombie.scripting.objects.Item;
import zombie.scripting.objects.Registries;
import zombie.scripting.objects.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

public final class APNameDump {
    private static final Path FILE = Paths.get(System.getProperty("user.home"), "Zomboid", "ap-names-dump.txt");

    // In the game, left out on purpose
    private static final Set<String> UNUSED_TRAITS = Set.of(
        "blacksmith2", "cook2", "herbalist_prof", "inventive_prof", "mechanics2", "nutritionist2",
        "emaciated", "obese", "overweight", "underweight", "very underweight");

    private APNameDump() {}

    public static String run() {
        Set<String> traits = new TreeSet<>(), mags = new TreeSet<>(), books = new TreeSet<>();
        for (ResourceLocation key : Registries.CHARACTER_TRAIT.keys()) traits.add(key.getPath().toLowerCase(Locale.ROOT));
        for (Item item : ScriptManager.instance.getAllItems()) {
            String name = item.getName();
            List<String> recipes = item.getLearnedRecipes();
            if (name.contains("Mag") && recipes != null && !recipes.isEmpty()) mags.add(name);
            if (name.matches("Book\\D+\\d+")) books.add(name.replaceAll("^Book|\\d+$", ""));
        }

        List<String> missing = new ArrayList<>(), added = new ArrayList<>();
        for (String skill : APClient.SKILLS) if (PerkNames.resolve(skill) == null) missing.add("skill " + skill);
        Set<String> modTraits = new TreeSet<>(Set.of(APClient.POSITIVE_TRAITS));
        modTraits.addAll(Set.of(APClient.NEGATIVE_TRAITS));
        compare("trait ", modTraits, traits, UNUSED_TRAITS, missing, added);
        compare("magazine ", APClient.MAG_INDEX.keySet(), mags, Set.of(), missing, added);
        compare("book ", APClient.BOOK_SKILL_MAP.keySet(), books, Set.of(), missing, added);

        StringBuilder out = new StringBuilder();
        list(out, "Missing from the game", missing);
        list(out, "New in the game", added);
        try {
            Files.writeString(FILE, out);
        } catch (IOException e) {
            return "name dump failed: " + e;
        }
        String summary = "[APNameDump] " + missing.size() + " missing, " + added.size() + " new (" + FILE + ")";
        if (missing.isEmpty() && added.isEmpty()) APLog.debug(summary);
        else APLog.log(summary);
        return summary;
    }

    private static void compare(String what, Collection<String> mod, Set<String> game, Set<String> ignored,
                                List<String> missing, List<String> added) {
        for (String n : new TreeSet<>(mod)) if (!game.contains(n)) missing.add(what + n);
        for (String n : game) if (!mod.contains(n) && !ignored.contains(n)) added.add(what + n);
    }

    private static void list(StringBuilder out, String title, List<String> names) {
        out.append(title).append(": ").append(names.isEmpty() ? "none" : "").append('\n');
        for (String n : names) out.append("  ").append(n).append('\n');
    }
}
