package ap.bridge;

import zombie.characters.IsoGameCharacter;
import zombie.characters.IsoPlayer;
import zombie.characters.animals.IsoAnimal;
import zombie.entity.components.fluids.Fluid;
import zombie.entity.components.fluids.FluidCategory;
import zombie.entity.components.fluids.FluidContainer;
import zombie.inventory.InventoryItem;
import zombie.inventory.types.Food;
import zombie.scripting.ScriptManager;
import zombie.scripting.objects.EvolvedRecipe;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class APConsume {
    private APConsume() {}

    // Same names as EXTREME_KINDS in the APWorld
    static final String WATER = "Water", DRINKS = "Other Drinks", CANNED = "Canned Food", PLANTS = "Fruit and Vegetables",
            MEAT = "Meat and Fish", GRAINS = "Bread and Grains", SNACKS = "Snacks and Sweets", MEALS = "Cooked Meals";
    static final List<String> KINDS = List.of(WATER, DRINKS, CANNED, PLANTS, MEAT, GRAINS, SNACKS, MEALS);

    private static volatile boolean on = false;
    private static Set<String> unlocked = Set.of();

    static void configure(boolean extreme) {
        if (!extreme) unlocked = Set.of();
        on = extreme;
    }

    static void leaveWorld() { on = false; unlocked = Set.of(); }

    private static synchronized boolean locked(String kind) {
        if (!on || kind == null) return false;
        APClient c = APBridge.getClient();
        if (c != null && c.isActive() && c.isSaveLoaded()) unlocked = c.unlockedKinds();
        return !unlocked.contains(kind);
    }

    private static final Set<String> FREE_CATEGORIES = Set.of("Junk", "FirstAid", "Tool", "Material", "Memento");

    private static final Pattern P_DRINK  = Pattern.compile("^HotDrink.*|^Coffee2$|^Teabag2$");
    private static final Pattern P_CANNED = Pattern.compile(".*(Canned|Tinned).*|^(TunaTin|OpenBeans|Dogfood|MysteryCan|DentedCan|WaterRationCan).*");
    private static final Pattern P_MEAL   = Pattern.compile(".*(Bowl|BowlClay)$|.*(Fried|Dumpling)$|^(PotOf|PotForged|BucketOf|PanFried|GriddlePanFried"
            + "|Pancakes|Waffles|Sushi|Pizza|Burger|Burrito|Pasta(Pan|Pot|Bowl)|Rice(Pan|Pot)).*|^(Taco|Sandwich|BaguetteSandwich|Corndog|Fries|Maki|MeatSteamBun|NoodleSoup"
            + "|Onigiri|Perogies|PotatoPancakes|Springroll|CabbageRoll|TVDinner|Macandcheese|Smore|Hotdog|EggOmelette|EggPoached|EggScrambled)$");
    private static final Pattern P_MEAT   = Pattern.compile("^(Dead|Frozen_Chicken|Frozen_Fish|Fish|Egg(?!plant)).*|.*(Bass|Catfish|Crappie|Sunfish|Bluegill|Walleye|Sauger"
            + "|Muskellunge|Perch|Drum|AligatorGar|Paddlefish|Mussels|BaitFish|Leech|Tadpole|ChickenFoot|MeatStick|PorkRinds|Ladybug|HotdogPack)$");
    private static final Pattern P_GRAIN  = Pattern.compile(".*(Sheaf|SheafDried|Dough|Buns.*|Bagel.*|Croissant|Cereal|OatsRaw|Cornbread|Biscuit)$"
            + "|^(TacoShell|RicePaper|Cone|GrahamCrackers|Tortilla|HayTuft|GrassTuft|BarleySeed|RyeSeed|WheatSeed|PiePrep|CakePrep|Water(Pot|Saucepan).*)$");
    private static final Pattern P_PLANT  = Pattern.compile("^(Hops|Flax|Hemp|SugarBeet|Poppy|Sunflower|Frozen_French|Frozen_Tato|FrenchFries|Ginger(Root|Pickled)|HalloweenPumpkin|Pumpkin|Squash|Pickles|Seaweed|Ginseng|Violets).*");

    private static final Map<String, String> BY_FOOD_TYPE = new java.util.HashMap<>();
    static {
        for (String t : new String[] {"Vegetables", "Vegetable", "Herb", "Fruits", "Berry", "Bean", "Mushroom", "Seed",
                "HotPepper", "Greens", "Nut", "Citrus"}) BY_FOOD_TYPE.put(t, PLANTS);
        for (String t : new String[] {"Insect", "Meat", "Seafood", "Egg", "Poultry", "Beef", "Fish", "Sausage", "Game",
                "Bacon", "Cheese", "Roe", "Venison"}) BY_FOOD_TYPE.put(t, MEAT);
        for (String t : new String[] {"Bread", "Rice", "Pasta", "Thickener"}) BY_FOOD_TYPE.put(t, GRAINS);
        for (String t : new String[] {"Milk", "Juice", "Coffee", "Tea"}) BY_FOOD_TYPE.put(t, DRINKS);
        for (String t : new String[] {"DogFood", "CatFood"}) BY_FOOD_TYPE.put(t, CANNED);
    }

    private static Set<String> mealItems = null;

    private static synchronized Set<String> mealItems() {
        if (mealItems == null || mealItems.isEmpty()) {
            mealItems = new HashSet<>();
            if (ScriptManager.instance != null) {
                for (Object o : ScriptManager.instance.getAllEvolvedRecipes()) mealItems.add(plain(((EvolvedRecipe) o).resultItem));
            }
        }
        return mealItems;
    }

    private static String plain(String type) {
        String t = String.valueOf(type);
        return t.substring(t.lastIndexOf('.') + 1);
    }

    static String kindOfFood(String type, String displayCategory, String foodType) {
        if (displayCategory != null && FREE_CATEGORIES.contains(displayCategory)) return null;
        String n = plain(type);
        if (P_DRINK.matcher(n).matches())  return DRINKS;
        if (P_CANNED.matcher(n).matches()) return CANNED;
        if (P_GRAIN.matcher(n).matches())  return GRAINS;
        if (P_MEAL.matcher(n).matches() || mealItems().contains(n)) return MEALS;
        if (P_MEAT.matcher(n).matches() || "AnimalPart".equals(displayCategory)) return MEAT;
        if (P_PLANT.matcher(n).matches())  return PLANTS;
        return foodType == null ? SNACKS : BY_FOOD_TYPE.getOrDefault(foodType, SNACKS);
    }

    private static String kindOf(InventoryItem item) {
        if (!(item instanceof Food f)) return null;
        zombie.scripting.objects.Item script = item.getScriptItem();
        return kindOfFood(item.getFullType(), script == null ? null : script.getDisplayCategory(), f.getFoodType());
    }

    public static String lockedFood(InventoryItem item) {
        String kind = on ? kindOf(item) : null;
        return locked(kind) ? kind : null;
    }

    public static String lockedFluid(FluidContainer fluids) {
        if (!on || fluids == null || fluids.isEmpty()) return null;
        for (Fluid f : Fluid.getAllFluids()) {
            if (!fluids.contains(f)) continue;
            String kind = f.isCategory(FluidCategory.Water) ? WATER : DRINKS;
            if (locked(kind)) return kind;
        }
        return null;
    }

    public static String lockedWater() { return locked(WATER) ? WATER : null; }

    private static boolean probing = false, probed = false;

    private static boolean isPlayer(IsoGameCharacter c) { return c instanceof IsoPlayer && !(c instanceof IsoAnimal); }

    public static boolean blockEating(IsoGameCharacter who, InventoryItem item) {
        if (probing) { probed = true; return true; }
        try {
            return on && isPlayer(who) && lockedFood(item) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean blockDrinking(IsoGameCharacter who, FluidContainer fluids) {
        if (probing) { probed = true; return true; }
        try {
            return on && isPlayer(who) && lockedFluid(fluids) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    static void checkPatches() {
        IsoPlayer p = IsoPlayer.players[0];
        if (!on || p == null) return;
        boolean eat   = probe(() -> p.Eat((InventoryItem) null, 0f, false));
        boolean drink = probe(() -> p.DrinkFluid((FluidContainer) null, 0f, false));
        APLog.log(eat && drink ? "[APConsume] Extreme mode is active: " + status()
                : "[APConsume] WARNING: extreme mode is NOT active (eat " + eat + ", drink " + drink + ").");
    }

    private static boolean probe(Runnable call) {
        probed = false;
        probing = true;
        try {
            call.run();
        } catch (Throwable ignored) {
        } finally {
            probing = false;
        }
        return probed;
    }

    static String status() {
        if (!on) return null;
        StringBuilder open = new StringBuilder();
        for (String k : KINDS) if (!locked(k)) open.append(open.length() == 0 ? "" : ", ").append(k);
        return open.length() == 0 ? "everything is locked" : "unlocked: " + open;
    }
}
