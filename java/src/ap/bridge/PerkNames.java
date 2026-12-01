package ap.bridge;

import zombie.characters.skills.PerkFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PerkNames {
    private static final String[][] ALIASES = {
        {"Carpentry",   "Woodwork"},
        {"Foraging",    "PlantScavenging"},
        {"Lightfooted", "Lightfoot"},
        {"Sneaking",    "Sneak"},
    };

    private PerkNames() {}

    private static String norm(String s) {
        if (s == null) return "";
        int i = s.lastIndexOf(':');
        if (i >= 0) s = s.substring(i + 1);
        return s.trim().toLowerCase(Locale.ROOT);
    }

    public static String canonical(String name) {
        if (name == null) return null;
        String n = norm(name);
        for (String[] group : ALIASES) {
            for (String x : group) {
                if (norm(x).equals(n)) return group[0];
            }
        }
        for (String skill : APClient.SKILLS) {
            if (norm(skill).equals(n)) return skill;
        }
        return name.trim();
    }

    public static PerkFactory.Perk resolve(String name) {
        if (name == null) return null;
        String canon = canonical(name);

        List<String> candidates = new ArrayList<>();
        candidates.add(canon);
        candidates.add(name);
        for (String[] group : ALIASES) {
            if (group[0].equals(canon)) {
                for (int i = 1; i < group.length; i++) candidates.add(group[i]);
            }
        }

        for (String c : candidates) {
            String n = norm(c);
            for (PerkFactory.Perk p : PerkFactory.PerkList) {
                if (norm(String.valueOf(p.getId())).equals(n)) return p;
            }
        }
        for (String c : candidates) {
            String n = norm(c);
            for (PerkFactory.Perk p : PerkFactory.PerkList) {
                if (norm(p.getName()).equals(n)) return p;
            }
        }
        return null;
    }
}
