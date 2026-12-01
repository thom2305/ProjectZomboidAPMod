package ap.bridge;

import zombie.characters.IsoGameCharacter;
import zombie.characters.IsoPlayer;
import zombie.scripting.ScriptManager;
import zombie.scripting.entity.components.crafting.CraftRecipe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class APRecipes {
    public static final int TIERS = 5;

    private static final Set<String> SKIP_CATEGORIES = Set.of("Debug");

    // Open from the start with the Starter Recipes option
    private static final Set<String> STARTING_CATEGORIES = Set.of("Packing");
    private static final String[] STARTING_PREFIXES = {
        "Open", "Unpack", "Unstack", "unstack", "stack_items", "Slice", "Rip", "Dismantle",
        "Unmake", "Untie", "Unbundle"
    };
    private static final Set<String> STARTING_NAMES = Set.of(
        "CleanBandage", "DisinfectBandage", "DisinfectRag", "MakeSplint",
        "ChopLog", "MakeFirewoodBundle", "CutSheet", "CutTarp",
        "Campfire", "BarricadePlanks", "BarricadeMetalSheet", "BarricadeMetalBar", "Tarp_Shelter");

    private static boolean initialised = false;
    private static boolean configured = false;
    private static boolean dirty = false;
    private static CraftRecipe firstSeen = null, lockedProbe = null;
    private static Map<CraftRecipe, Boolean> originalFlags = new IdentityHashMap<>();
    private static boolean starterRecipes = false;
    private static boolean magazinesTracked = true;
    private static final Map<String, List<List<String>>> tiers = new TreeMap<>();
    private static final List<String> startingToLearn = new ArrayList<>();
    private static final Set<String> apOnly = new HashSet<>();
    private static final Set<String> reported = new HashSet<>();
    private static int flagged = 0, startingFree = 0, skippedMagazine = 0;

    private APRecipes() {}

    public static synchronized void configure(boolean starter, boolean magazines, boolean evolved) {
        if (!configured || starter != starterRecipes || magazines != magazinesTracked) dirty = true;
        starterRecipes   = starter;
        magazinesTracked = magazines;
        configured = true;
        evolvedLocked = evolved;
    }

    // Returning to the menu can reload every script, unlocked
    private static boolean scriptsReloaded(CraftRecipe first) {
        return first != firstSeen || (lockedProbe != null && !lockedProbe.needToBeLearn());
    }

    public static synchronized boolean ensureInitialised() {
        if (!configured) return false;
        List<CraftRecipe> craft = ScriptManager.instance.getAllCraftRecipes();
        if (craft == null || craft.isEmpty()) return false;
        CraftRecipe first = craft.get(0);
        if (initialised && !dirty && !scriptsReloaded(first)) return true;
        boolean again = initialised;

        List<CraftRecipe> all = new ArrayList<>();
        addAll(all, craft);
        addAll(all, ScriptManager.instance.getAllBuildableRecipes());

        tiers.clear();
        startingToLearn.clear();
        apOnly.clear();
        flagged = startingFree = skippedMagazine = 0;
        firstSeen = first;
        lockedProbe = null;
        dirty = false;
        Map<CraftRecipe, Boolean> flags = new IdentityHashMap<>();
        for (CraftRecipe r : all) {
            Boolean known = originalFlags.get(r);
            flags.put(r, known != null ? known : Boolean.valueOf(r.needToBeLearn()));
        }
        originalFlags = flags;

        Set<String> magazineRecipes = magazineTaughtRecipes();
        for (String n : magazineRecipes) if (!isSeason(n)) apOnly.add(plain(n));
        Field ntlField = findNeedToLearnField();
        if (ntlField == null) {
            APLog.log("[APRecipes] FATAL: CraftRecipe.needToBeLearn field not found - recipes NOT locked.");
            initialised = true;
            return true;
        }

        Map<String, List<CraftRecipe>> byCategory = new LinkedHashMap<>();
        for (CraftRecipe r : all) {
            String name = r.getName();
            String cat = String.valueOf(r.getCategory());
            if (SKIP_CATEGORIES.contains(cat)) continue;

            if (r.autoLearnAny != null) r.autoLearnAny.clear();
            if (r.autoLearnAll != null) r.autoLearnAll.clear();
            r.metaRecipe = null;

            boolean original = originalFlags.get(r);
            if (magazineRecipes.contains(name)) {
                setNeedToLearn(ntlField, r, original);
                skippedMagazine++;
                continue;
            }

            if (isStarting(name, cat)) {
                setNeedToLearn(ntlField, r, original);
                startingFree++;
                if (original) startingToLearn.add(name);
                continue;
            }
            setNeedToLearn(ntlField, r, true);
            apOnly.add(plain(name));
            if (lockedProbe == null) lockedProbe = r;
            flagged++;
            byCategory.computeIfAbsent(cat, k -> new ArrayList<>()).add(r);
        }

        for (Map.Entry<String, List<CraftRecipe>> e : byCategory.entrySet()) {
            List<CraftRecipe> list = e.getValue();
            list.sort((a, b) -> {
                int c = Integer.compare(a.getHighestSkillRequirement(), b.getHighestSkillRequirement());
                return c != 0 ? c : String.valueOf(a.getName()).compareTo(String.valueOf(b.getName()));
            });
            int n = list.size();
            int tierCount = Math.min(TIERS, n);
            List<List<String>> t = new ArrayList<>();
            for (int i = 0; i < tierCount; i++) t.add(new ArrayList<>());
            for (int i = 0; i < n; i++) t.get(i * tierCount / n).add(list.get(i).getName());
            tiers.put(e.getKey(), t);
        }
        initialised = true;
        APLog.log("[APRecipes] " + (again ? "Scripts or options changed: locked again, " : "Locked ") + flagged + " recipes in " + tiers.size() + " categories ("
                + startingFree + " starting recipes left open, " + skippedMagazine + " tracked-magazine recipes untouched).");
        checkPatch();
        return true;
    }

    public static void unlockStarting() {
        if (!ensureInitialised()) return;
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            IsoPlayer p = IsoPlayer.players[i];
            if (p == null) continue;
            if (!starterRecipes) {
                int n = p.getKnownRecipes().size();
                p.getKnownRecipes().clear();
                if (n > 0) APLog.debug("[APRecipes] Hard mode: forgot " + n + " starting recipes of player " + i);
            }
            learn(p, startingToLearn);
        }
    }

    public static void unlockTier(String category, int tier) {
        if (EVOLVED.equals(category)) {
            unlockEvolved(tier);
            return;
        }
        if (!ensureInitialised()) return;
        List<List<String>> t = tiers.get(category);
        if (t == null) {
            APLog.log("[APRecipes] Unknown recipe category '" + category + "' (known: " + tiers.keySet() + ")");
            return;
        }
        int upTo = Math.max(0, Math.min(tier, t.size()));
        List<String> names = new ArrayList<>();
        for (int i = 0; i < upTo; i++) names.addAll(t.get(i));
        int added = 0;
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            IsoPlayer p = IsoPlayer.players[i];
            if (p == null) continue;
            added += learn(p, names);
        }
        APLog.debug("[APRecipes] " + category + " tier " + upTo + "/" + t.size() + ": " + names.size()
                + " recipes (" + added + " newly learned)");
    }

    public static Set<String> categories() {
        ensureInitialised();
        return tiers.keySet();
    }

    public static synchronized String status() {
        if (!initialised) return "recipes are not locked yet (connect to Archipelago first)";
        List<CraftRecipe> craft = ScriptManager.instance.getAllCraftRecipes();
        if (dirty || craft == null || craft.isEmpty() || scriptsReloaded(craft.get(0)))
            return "recipes are NOT locked right now (scripts or options changed; they are locked again while connected)";
        StringBuilder sb = new StringBuilder("Recipes locked: " + flagged + " | starting open: " + startingFree
                + " | tracked-magazine recipes untouched: " + skippedMagazine + "\n");
        for (Map.Entry<String, List<List<String>>> e : tiers.entrySet()) {
            sb.append(e.getKey()).append(": ");
            for (List<String> tier : e.getValue()) sb.append(tier.size()).append(' ');
            sb.append('\n');
        }
        List<String> kinds = evolvedKinds();
        sb.append(EVOLVED).append(": ").append(evolvedLocked
                ? "tier " + evolvedTier() + "/" + TIERS + ", " + countOpen(kinds) + " of " + kinds.size() + " kinds of meals open"
                : "not locked (this seed has no items for them)").append('\n');
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            IsoPlayer p = IsoPlayer.players[i];
            if (p != null && p.isKnowAllRecipes())
                sb.append("WARNING: player ").append(i).append(" has \"know all recipes\" on - everything shows as known.\n");
        }
        return sb.toString();
    }

    static final String EVOLVED = "Evolved";

    private static volatile boolean evolvedLocked = false;
    private static volatile int evolvedTier = 0;
    private static volatile boolean evolvedPatchSeen = false;

    static void leaveWorld() { evolvedLocked = false; evolvedTier = 0; }

    private static String kind(zombie.scripting.objects.EvolvedRecipe r) {
        String k = r.template != null && !r.template.isBlank() ? r.template : r.getOriginalname();
        return String.valueOf(k).trim();
    }

    private static List<String> evolvedKinds() {
        Set<String> kinds = new java.util.TreeSet<>();
        for (Object r : ScriptManager.instance.getAllEvolvedRecipes())
            kinds.add(kind((zombie.scripting.objects.EvolvedRecipe) r));
        return new ArrayList<>(kinds);
    }

    private static int evolvedTier() {
        APClient c = APBridge.getClient();
        if (c != null && c.isActive()) evolvedTier = c.recipeTier(EVOLVED);
        return evolvedTier;
    }

    private static boolean isOpen(int index, int count, int tier) { return index * TIERS / count < tier; }

    private static int countOpen(List<String> kinds) {
        int open = 0, tier = evolvedTier();
        for (int i = 0; i < kinds.size(); i++) if (isOpen(i, kinds.size(), tier)) open++;
        return open;
    }

    private static synchronized void unlockEvolved(int tier) {
        List<String> kinds = evolvedKinds();
        APLog.debug("[APRecipes] " + EVOLVED + " tier " + tier + "/" + TIERS + ": "
                + kinds.subList(0, countOpen(kinds)) + " open");
    }

    public static void hideEvolved(List<zombie.scripting.objects.EvolvedRecipe> offered) {
        if (!evolvedLocked || offered == null) return;
        try {
            if (!evolvedPatchSeen) {
                evolvedPatchSeen = true;
                APLog.debug("[APRecipes] Evolved recipe block is active.");
            }
            if (offered.isEmpty()) return;
            List<String> kinds = evolvedKinds();
            int tier = evolvedTier();
            offered.removeIf(r -> {
                int i = kinds.indexOf(kind(r));
                return i >= 0 && !isOpen(i, kinds.size(), tier);
            });
        } catch (Throwable t) {
            APLog.log("[APRecipes] evolved recipes: " + t);
        }
    }

    private static String plain(String name) {
        String n = String.valueOf(name);
        return n.regionMatches(true, 0, "base.", 0, 5) || n.regionMatches(true, 0, "base:", 0, 5) ? n.substring(5) : n;
    }

    private static boolean isSeason(String name) {
        return name.endsWith(" growing season");
    }

    public static synchronized boolean isApOnly(String name) {
        if (!initialised || dirty || name == null || !apOnly.contains(plain(name))) return false;
        List<CraftRecipe> craft = ScriptManager.instance.getAllCraftRecipes();
        return craft != null && !craft.isEmpty() && !scriptsReloaded(craft.get(0));
    }

    private static final String PROBE = "ap_learn_probe";
    private static volatile boolean patchLive = false;

    private static void checkPatch() {
        IsoPlayer p = IsoPlayer.players[0];
        if (p == null) return;
        patchLive = false;
        p.learnRecipe(PROBE);
        p.getKnownRecipes().remove(PROBE);
        APLog.log(patchLive ? "[APRecipes] Hard mode block is active (reading, TV and research teach no locked recipe)."
                : "[APRecipes] WARNING: hard mode block is NOT active: TV and research can teach locked recipes.");
    }

    public static boolean blockLearning(String name) {
        if (PROBE.equals(name)) { patchLive = true; return true; }
        try {
            if (!isApOnly(name)) return false;
            synchronized (APRecipes.class) {
                if (reported.add(name)) APLog.debug("[APRecipes] Not learned: " + name + " (unlocks via Archipelago).");
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean blockResearch(CraftRecipe r) {
        try {
            return r != null && isApOnly(r.getName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static String snapshot(IsoGameCharacter ch) {
        if (ch == null) return null;
        return String.join(";", new ArrayList<>(ch.getKnownRecipes()));
    }

    public static void restore(IsoGameCharacter ch, String snap, String itemType) {
        if (ch == null || snap == null) return;
        boolean trackedMagazine = initialised && magazinesTracked && itemType != null
                && APClient.MAG_INDEX.containsKey(plain(itemType));
        Set<String> before = new HashSet<>(java.util.Arrays.asList(snap.split(";")));
        List<String> now = new ArrayList<>(ch.getKnownRecipes());
        int removed = 0;
        for (String n : now) {
            if (!before.contains(n) && (isApOnly(n) || (trackedMagazine && isSeason(n)))) {
                ch.getKnownRecipes().remove(n);
                removed++;
            }
        }
        if (removed > 0) APLog.debug("[APRecipes] Took back " + removed + " recipes learned by reading (they unlock via Archipelago).");
    }

    private static int learn(IsoPlayer p, Collection<String> names) {
        int added = 0;
        List<String> known = p.getKnownRecipes();
        for (String n : names) {
            if (!known.contains(n)) { known.add(n); added++; }
        }
        return added;
    }

    private static boolean isStarting(String name, String category) {
        if (!starterRecipes) return false;
        if (STARTING_CATEGORIES.contains(category) || STARTING_NAMES.contains(name)) return true;
        for (String p : STARTING_PREFIXES) if (name.startsWith(p)) return true;
        return false;
    }

    private static void addAll(List<CraftRecipe> out, Collection<?> src) {
        if (src == null) return;
        for (Object o : src) if (o instanceof CraftRecipe) out.add((CraftRecipe) o);
    }

    private static Field findNeedToLearnField() {
        for (Field f : CraftRecipe.class.getDeclaredFields()) {
            if (f.getType() == boolean.class && f.getName().equals("needToBeLearn")) {
                f.setAccessible(true);
                return f;
            }
        }
        return null;
    }

    private static void setNeedToLearn(Field f, CraftRecipe r, boolean v) {
        try { f.setBoolean(r, v); } catch (Throwable t) { APLog.log("[APRecipes] could not flag " + r.getName() + ": " + t); }
    }

    private static Set<String> magazineTaughtRecipes() {
        Set<String> out = new HashSet<>();
        if (!magazinesTracked) return out;
        for (String mag : APClient.MAG_INDEX.keySet()) {
            try {
                zombie.scripting.objects.Item item = ScriptManager.instance.getItem("Base." + mag);
                if (item == null) continue;
                List<String> learned = item.getLearnedRecipes();
                if (learned != null) out.addAll(learned);
            } catch (Throwable t) {
                APLog.log("[APRecipes] could not read recipes of " + mag + ": " + t);
            }
        }
        return out;
    }
}
