package ap.bridge;

import zombie.characters.IsoPlayer;
import zombie.characters.traits.CharacterTraits;
import zombie.scripting.objects.CharacterTrait;
import zombie.scripting.objects.Registries;
import zombie.scripting.objects.ResourceLocation;
import zombie.characters.skills.PerkFactory;

import java.util.concurrent.ConcurrentLinkedQueue;

public class APActions {
    public abstract static class Action {
        public abstract void run();
    }

    public static class TraitAction extends Action {
        public final String traitName;
        public final boolean isTrap;
        public TraitAction(String traitName, boolean isTrap) {
            this.traitName = traitName;
            this.isTrap    = isTrap;
        }
        @Override public void run() { applyTrait(traitName, isTrap); }
    }

    public static class XpAction extends Action {
        public final String perkName;
        public final float  amount;
        public XpAction(String perkName, float amount) {
            this.perkName = perkName;
            this.amount   = amount;
        }
        @Override public void run() { giveXp(perkName, amount); }
    }

    public static class RecipeAction extends Action {
        public final String magName;
        public RecipeAction(String magName) { this.magName = magName; }
        @Override public void run() { unlockRecipes(magName); }
    }

    public static class UtilityItemAction extends Action {
        public final String key; public final boolean restore;
        public UtilityItemAction(String key, boolean restore) { this.key = key; this.restore = restore; }
        @Override public void run() { APUtilities.onItem(key, restore); }
    }

    public static class RecipeTierAction extends Action {
        public final String category; public final int tier;
        public RecipeTierAction(String category, int tier) { this.category = category; this.tier = tier; }
        @Override public void run() { APRecipes.unlockTier(category, tier); }
    }

    public static class StartingRecipesAction extends Action {
        @Override public void run() { APRecipes.unlockStarting(); }
    }

    public static class DeathLinkAction extends Action {
        public final String cause;
        public DeathLinkAction(String cause) { this.cause = cause; }
        @Override public void run() { killAllPlayers(cause); }
    }

    public static class CleanTraitsAction extends Action {
        @Override public void run() { cleanAllPlayerTraits(); }
    }

    public static class LuaAction extends Action {
        private final Runnable task;
        public LuaAction(Runnable task) { this.task = task; }
        @Override public void run() { task.run(); }
    }

    public static class SoundAction extends Action {
        public final String soundName;
        public SoundAction(String soundName) { this.soundName = soundName; }
        @Override public void run() { playClientSound(soundName); }
    }

    public static class WaterResetAction extends Action {
        @Override public void run() { resetwater(); }
    }

    public static class ElecResetAction extends Action {
        @Override public void run() { resetelec(); }
    }

    public static void queueSound(String soundName) {
        pendingActions.add(new SoundAction(soundName));
    }

    // Filled from any thread, drained on the game thread
    private static final ConcurrentLinkedQueue<Action> pendingActions =
            new ConcurrentLinkedQueue<>();

    // Lua must not count XP given by Java
    private static volatile boolean givingXp = false;
    public static boolean isGivingXp() { return givingXp; }

    private static volatile long lastDeathLinkKillMs = 0;
    public static long msSinceDeathLinkKill() { return System.currentTimeMillis() - lastDeathLinkKillMs; }

    public static void queueTrait(String traitName, boolean isTrap) {
        pendingActions.add(new TraitAction(traitName, isTrap));
    }

    public static void queueLua(Runnable task) {
        pendingActions.add(new LuaAction(task));
    }

    public static void queueXp(String perkName, float amount) {
        pendingActions.add(new XpAction(perkName, amount));
    }

    public static void queueRecipe(String magName) {
        pendingActions.add(new RecipeAction(magName));
    }

    public static void queueUtilityItem(String key, boolean restore) {
        pendingActions.add(new UtilityItemAction(key, restore));
    }

    public static void queueRecipeTier(String category, int tier) {
        pendingActions.add(new RecipeTierAction(category, tier));
    }

    public static void queueStartingRecipes() {
        pendingActions.add(new StartingRecipesAction());
    }

    public static void queueDeathLink(String cause) {
        pendingActions.add(new DeathLinkAction(cause));
    }

    public static void queueCleanTraits() {
        pendingActions.add(new CleanTraitsAction());
    }

    public static void queueWaterReset() {
        pendingActions.add(new WaterResetAction());
    }

    public static void queueElecReset() {
        pendingActions.add(new ElecResetAction());
    }

    public static int pendingCount() {
        return pendingActions.size();
    }

    private static final int BATCH_SIZE = 8;

    private static int utilityTicks = 0;

    public static boolean tick() {
        playPendingScare();
        if (++utilityTicks >= 120) {
            utilityTicks = 0;
            try { APUtilities.tick(); } catch (Throwable t) { APLog.log("[APUtilities] tick failed: " + t); }
            try {
                APClient c = APBridge.getClient();
                if (c != null && c.isActive()) APRecipes.ensureInitialised();
            } catch (Throwable t) { APLog.log("[APRecipes] check failed: " + t); }
        }
        int ran = 0;
        while (ran < BATCH_SIZE) {
            Action a = pendingActions.poll();
            if (a == null) break;
            try {
                a.run();
            } catch (Exception e) {
                APLog.log("[APActions] Action failed: " + e.getMessage());
            }
            ran++;
        }
        return !pendingActions.isEmpty() || pendingScares.get() > 0;
    }

    // illiterate would make every book check impossible
    private static final java.util.Set<String> UNAPPLIABLE_TRAITS = java.util.Set.of("illiterate");

    private static void applyTrait(String traitName, boolean isTrap) {
        if (traitName != null && UNAPPLIABLE_TRAITS.contains(traitName.toLowerCase(java.util.Locale.ROOT))) {
            APLog.debug("[APActions] Skipping trait '" + traitName + "' (would block the run).");
            if (isTrap) {
                for (int i = 0; i < IsoPlayer.numPlayers; i++) {
                    if (IsoPlayer.players[i] != null) {
                        APEvents.fireItemReceived("AP_TRAP_NOTIFY_" + traitName);
                        break;
                    }
                }
            }
            return;
        }
        CharacterTrait trait = lookupTrait(traitName);
        if (trait == null) {
            APLog.log("[APActions] Unknown trait: " + traitName);
            return;
        }

        boolean negative = NEGATIVE.contains(traitName);
        boolean anyPlayer = false;
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            IsoPlayer player = IsoPlayer.players[i];
            if (player == null) continue;
            CharacterTraits traits = player.getCharacterTraits();
            if (traits == null) continue;
            anyPlayer = true;
            if (negative) {
                CharacterTrait better = oppositeOwned(traits, trait, false);
                if (better != null) {
                    APLog.log("[APActions] Trait '" + traitName + "' not applied: " + better.getName() + " overrules it.");
                    continue;
                }
            } else {
                CharacterTrait worse;
                while ((worse = oppositeOwned(traits, trait, true)) != null) {
                    traits.remove(worse);
                    APLog.log("[APActions] '" + traitName + "' removed '" + worse.getName() + "'.");
                }
            }
            if (!traits.get(trait)) {
                traits.add(trait);
                player.resetModelNextFrame();
                APLog.debug("[APActions] Applied trait '" + traitName
                        + "' to player " + i);
            }
        }

        if (isTrap && anyPlayer) {
            APEvents.fireItemReceived("AP_TRAP_NOTIFY_" + traitName);
        }
    }

    private static final java.util.Set<String> NEGATIVE = java.util.Set.of(APClient.NEGATIVE_TRAITS);
    private static final java.util.Set<String> POSITIVE = java.util.Set.of(APClient.POSITIVE_TRAITS);

    private static CharacterTrait oppositeOwned(CharacterTraits owned, CharacterTrait trait, boolean negative) {
        for (String name : negative ? NEGATIVE : POSITIVE) {
            CharacterTrait other = lookupTrait(name);
            if (other != null && owned.get(other) && (excludes(trait, other) || excludes(other, trait))) return other;
        }
        return null;
    }

    private static boolean excludes(CharacterTrait a, CharacterTrait b) {
        var definition = zombie.characters.traits.CharacterTraitDefinition.getCharacterTraitDefinition(a);
        return definition != null && definition.getMutuallyExclusiveTraits().contains(b);
    }

    private static void cleanAllPlayerTraits() {
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            cleanPlayerTraits(IsoPlayer.players[i]);
        }
    }

    public static boolean cleanPlayerTraits(IsoPlayer player) {
        if (player == null) return false;
        CharacterTraits traits = player.getCharacterTraits();
        if (traits == null) return false;
        for (CharacterTrait t : zombie.scripting.objects.Registries.CHARACTER_TRAIT.values()) {
            if (traits.get(t)) traits.remove(t);
        }
        player.resetModelNextFrame();
        APLog.debug("[APActions] Cleaned traits for " + player.getUsername());
        return true;
    }

    private static void giveXp(String perkName, float amount) {
        PerkFactory.Perk perk = PerkNames.resolve(perkName);
        if (perk == null) {
            APLog.log("[APActions] Unknown perk: " + perkName);
            return;
        }
        givingXp = true;
        try {
            for (int i = 0; i < IsoPlayer.numPlayers; i++) {
                IsoPlayer player = IsoPlayer.players[i];
                if (player == null) continue;
                player.getXp().AddXPNoMultiplier(perk, amount);
                APLog.debug("[APActions] Gave " + amount + " XP in "
                        + perkName + " to player " + i);
            }
        } finally {
            givingXp = false;
        }
    }

    private static void unlockRecipes(String magName) {
        zombie.scripting.objects.Item scriptItem =
                zombie.scripting.ScriptManager.instance.getItem("Base." + magName);
        if (scriptItem == null) {
            APLog.log("[APActions] Unknown mag: " + magName);
            return;
        }
        java.util.List<String> recipes = scriptItem.getLearnedRecipes();
        if (recipes == null || recipes.isEmpty()) return;
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            IsoPlayer player = IsoPlayer.players[i];
            if (player == null) continue;
            for (String r : recipes) {
                if (!player.getKnownRecipes().contains(r)) {
                    player.getKnownRecipes().add(r);
                }
            }
        }
        APLog.debug("[APActions] Unlocked recipes for: " + magName);
    }

    private static final long SCARE_SPACING_MS = 2500;
    private static final java.util.concurrent.atomic.AtomicInteger pendingScares =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static long lastScareMs = 0;

    public static void queueJumpscare() {
        pendingScares.incrementAndGet();
    }

    private static void playPendingScare() {
        if (pendingScares.get() <= 0) return;
        long now = System.currentTimeMillis();
        if (now - lastScareMs < SCARE_SPACING_MS) return;
        pendingScares.decrementAndGet();
        lastScareMs = now;
        playClientSound("ZombieSurprisedPlayer");
    }

    private static void playClientSound(String soundName) {
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            IsoPlayer player = IsoPlayer.players[i];
            if (player == null) continue;
            long inst = player.getEmitter().playSoundImpl(soundName, (zombie.iso.IsoObject) null);
            if (soundName.equals("ZombieSurprisedPlayer")) {
                player.getEmitter().setVolume(inst, zombie.core.Core.getInstance().getOptionJumpScareVolume() / 10.0f);
            }
            APLog.debug("[APActions] Played sound: " + soundName);
            return;
        }
    }

    private static void killAllPlayers(String cause) {
        APLog.log("[APActions] DeathLink: " + cause);
        lastDeathLinkKillMs = System.currentTimeMillis();
        for (int i = 0; i < IsoPlayer.numPlayers; i++) {
            IsoPlayer player = IsoPlayer.players[i];
            if (player != null && !player.isDead()) {
                player.Kill(null);
            }
        }
        APEvents.fireItemReceived("AP_DEATHLINK_NOTIFY_" + cause);
    }

    private static CharacterTrait lookupTrait(String name) {
        CharacterTrait t = Registries.CHARACTER_TRAIT.get(
                ResourceLocation.of("base:" + name.toLowerCase()));
        if (t != null) return t;

        for (ResourceLocation key : Registries.CHARACTER_TRAIT.keys()) {
            if (key.getPath().equalsIgnoreCase(name)) {
                return Registries.CHARACTER_TRAIT.get(key);
            }
        }
        return null;
    }

    private static void resetwater() {
        APUtilities.refresh("water");
    }

    private static void resetelec() {
        APUtilities.refresh("elec");
    }
}
