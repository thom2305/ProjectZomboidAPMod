package ap.bridge;

import se.krka.kahlua.integration.annotations.LuaMethod;
import zombie.Lua.LuaManager;

public class APBridge {
    private static volatile APClient client = null;

    public static volatile boolean luaReady = false;

    public static synchronized void register() {
        ensurePouchLocation();
        if (LuaManager.exposer == null) {
            APLog.debug("[AP Bridge] LuaManager.exposer not ready yet, will retry on next call.");
            return;
        }
        APEvents.register();
        LuaManager.exposer.exposeGlobalFunctions(new APBridge());
        luaReady = true;
    }

    @LuaMethod(global = true, name = "apDebugEnabled")
    public static boolean debugEnabled() {
        return APLog.debugEnabled();
    }

    private static final String DEBUG_OFF = "Archipelago test commands are off (create " + APLog.DEBUG_FILE + " to use them).";

    private static boolean debugOff() {
        if (debugEnabled()) return false;
        APLog.log("[AP Debug] " + DEBUG_OFF);
        return true;
    }

    // Public: patched game classes call it
    public static boolean isPouch(zombie.inventory.InventoryItem item) {
        return item instanceof zombie.inventory.types.InventoryContainer
                && "Base.APBackpack".equals(item.getFullType());
    }

    static APClient getClient() {return client;}

    @LuaMethod(global = true, name = "apInit")
    public static void init(String address, String slotName, String password) {
        start(address, slotName, password, null);
    }

    static synchronized void start(String address, String slotName, String password, APLogin.Attempt login) {
        if (client != null) {
            if (client.isConnected()) {
                APLog.debug("[AP Bridge] Already connected, ignoring apInit.");
                return;
            }
            discardActive();
            try { client.disconnect(); } catch (Exception ignored) { }
            client.dispose();
            client = null;
        }
        try {
            APHints.clear();
            client = new APClient();
            client.setLogin(login);
            client.setName(slotName);
            if (password != null && !password.isEmpty()) {
                client.setPassword(password);
            }
            client.connectAsync(address, APLogin.worldDir());
            APLog.log("[AP Bridge] Connecting as '" + slotName + "' to " + address);
        } catch (Exception e) {
            APLog.log("[AP Bridge] apInit failed: " + e);
            client = null;
            APLogin.failed(login);
            APEvents.fireConnectionRefused("Could not start connection: " + e.getMessage());
        }
    }

    private static void discardActive() {
        client.abandon();
        if (!client.isOffline()) return;
        client.flushSave();
        APConsole.add("Offline mode ended.", APConsole.ORANGE);
        APEvents.fireDisconnected();
    }

    @LuaMethod(global = true, name = "apIsConnected")
    public static boolean isConnected() {
        return client != null && client.isConnected();
    }

    @LuaMethod(global = true, name = "apShutdown")
    public static synchronized void shutdown() {
        if (client != null) {
            client.flushSave();
            discardActive();
            try { client.disconnect(); } catch (Exception e) {
                APLog.debug("[AP Bridge] disconnect failed: " + e.getMessage());
            }
            client.dispose();
            client = null;
            APHints.clear();
        }
        APLog.debug("[AP Bridge] Shutdown.");
    }

    @LuaMethod(global = true, name = "apSend")
    public static void send(String msg) {
        if (client == null) {
            APLog.debug("[AP Bridge] apSend: no client - " + msg);
            return;
        }
        client.handleFromLua(msg);
    }

    @LuaMethod(global = true, name = "apReplay")
    public static void replay() {
        if (client == null) return;
        client.replayReceivedItems();
    }

    @LuaMethod(global = true, name = "apTickActions")
    public static boolean tickActions() {
        return APActions.tick();
    }

    @LuaMethod(global = true, name = "apTickReplay")
    public static boolean tickReplay() {
        return APActions.tick();
    }

    @LuaMethod(global = true, name = "apReplayPending")
    public static double replayPending() {
        return APActions.pendingCount();
    }

    @LuaMethod(global = true, name = "apActionsPending")
    public static double actionsPending() {
        return APActions.pendingCount();
    }

    @LuaMethod(global = true, name = "apCleanTraits")
    public static void cleanTraits() {
        APActions.queueCleanTraits();
    }

    @LuaMethod(global = true, name = "apCleanPlayerTraits")
    public static boolean cleanPlayerTraits(zombie.characters.IsoPlayer player) {
        return APActions.cleanPlayerTraits(player);
    }

    @LuaMethod(global = true, name = "apGetReceivedTraits")
    public static String getReceivedTraits() {
        if (client == null) return "";
        return client.getReceivedTraits();
    }

    @LuaMethod(global = true, name = "apGetReceivedMagazines")
    public static String getReceivedMagazines() {
        if (client == null) return "";
        return client.getReceivedMagazines();
    }

    @LuaMethod(global = true, name = "apDebugItem")
    public static void debugItem(String msg) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Firing item: " + msg);
        APEvents.fireItemReceived(msg);
    }

    @LuaMethod(global = true, name = "apDebugMultiplier")
    public static String debugMultiplier(String skill, int tier) {
        if (debugOff()) return DEBUG_OFF;
        if (client == null) return "not connected";
        String result = client.debugSetMultiplierTier(skill, tier);
        APLog.debug("[AP Debug] XP multiplier " + result);
        return result;
    }

    @LuaMethod(global = true, name = "apDebugRecipeTier")
    public static String debugRecipeTier(String category, int tier) {
        if (debugOff()) return DEBUG_OFF;
        if (client == null) return "not connected";
        return client.debugSetRecipeTier(category, tier);
    }

    @LuaMethod(global = true, name = "apRecipeStatus")
    public static String recipeStatus() {
        return APRecipes.status();
    }

    @LuaMethod(global = true, name = "apRecipeSnapshot")
    public static String recipeSnapshot(zombie.characters.IsoGameCharacter ch) {
        return APRecipes.snapshot(ch);
    }

    @LuaMethod(global = true, name = "apRecipeRestore")
    public static void recipeRestore(zombie.characters.IsoGameCharacter ch, String snapshot, String itemType) {
        APRecipes.restore(ch, snapshot, itemType);
    }

    @LuaMethod(global = true, name = "apFlushSave")
    public static void flushSave() {
        if (client != null) client.flushSave();
    }

    @LuaMethod(global = true, name = "apOverlayToggle")
    public static boolean overlayToggle() {
        String problem = APOverlay.toggle();
        if (problem != null) APOverlay.report(problem);
        return problem == null;
    }

    @LuaMethod(global = true, name = "apOverlayIsOpen")
    public static boolean overlayIsOpen() {
        return APOverlay.isOpen();
    }

    @LuaMethod(global = true, name = "apOverlayClose")
    public static void overlayClose() {
        APOverlay.close();
    }

    @LuaMethod(global = true, name = "apLockedFood")
    public static String lockedFood(zombie.inventory.InventoryItem item) {
        return APConsume.lockedFood(item);
    }

    @LuaMethod(global = true, name = "apLockedFluid")
    public static String lockedFluid(zombie.entity.components.fluids.FluidContainer fluids) {
        return APConsume.lockedFluid(fluids);
    }

    @LuaMethod(global = true, name = "apLockedWater")
    public static String lockedWater() {
        return APConsume.lockedWater();
    }

    @LuaMethod(global = true, name = "apDebugUnlock")
    public static String debugUnlock(String kind) {
        if (debugOff()) return DEBUG_OFF;
        if (client == null) return "no client";
        if (!APConsume.KINDS.contains(kind)) return "kinds: " + APConsume.KINDS;
        client.debugUnlock(kind);
        return String.valueOf(APConsume.status());
    }

    @LuaMethod(global = true, name = "apTakeLuaRequest")
    public static boolean takeLuaRequest() {
        return APOverlay.takeLuaRequest();
    }

    @LuaMethod(global = true, name = "apState")
    public static String state() {
        return APConsole.state().name();
    }

    @LuaMethod(global = true, name = "apWaitingChecks")
    public static double waitingChecks() {
        return APConsole.waitingChecks();
    }

    @LuaMethod(global = true, name = "apConsoleVersion")
    public static double consoleVersion() {
        return APConsole.version();
    }

    @LuaMethod(global = true, name = "apConsoleText")
    public static String consoleText(double lines) {
        return APConsole.richText((int) lines);
    }

    @LuaMethod(global = true, name = "apConsoleSubmit")
    public static void consoleSubmit(String line) {
        APConsole.submit(line);
    }

    @LuaMethod(global = true, name = "apLoginVersion")
    public static double loginVersion() {
        return APConsole.loginVersion();
    }

    @LuaMethod(global = true, name = "apLoginField")
    public static String loginField(String field) {
        return switch (field) {
            case "host" -> APConsole.host();
            case "slot" -> APConsole.slot();
            default     -> APConsole.password();
        };
    }

    @LuaMethod(global = true, name = "apLoginSet")
    public static void loginSet(String host, String slot, String password) {
        APConsole.setLogin(host, slot, password);
    }

    @LuaMethod(global = true, name = "apLoginConnect")
    public static void loginConnect() {
        APConsole.connect();
    }

    @LuaMethod(global = true, name = "apLoginRemember")
    public static boolean loginRemember() {
        return APLogin.remember();
    }

    @LuaMethod(global = true, name = "apLoginAuto")
    public static boolean loginAuto() {
        return APLogin.autoconnect();
    }

    @LuaMethod(global = true, name = "apLoginSetRemember")
    public static void loginSetRemember(boolean on) {
        APLogin.setRemember(on);
    }

    @LuaMethod(global = true, name = "apLoginSetAuto")
    public static void loginSetAuto(boolean on) {
        APLogin.setAutoconnect(on);
    }

    @LuaMethod(global = true, name = "apDebugOverlayFail")
    public static void debugOverlayFail() {
        if (debugOff()) return;
        APOverlay.failForTest();
    }

    @LuaMethod(global = true, name = "apEnterWorld")
    public static void enterWorld() {
        try {
            APLogin.enterWorld(java.nio.file.Paths.get(zombie.ZomboidFileSystem.instance.getCurrentSaveDir()));
        } catch (RuntimeException e) {
            APLog.log("[AP Login] " + e);
        }
    }

    @LuaMethod(global = true, name = "apLeaveWorld")
    public static void leaveWorld() {
        APLogin.leaveWorld();
        APRecipes.leaveWorld();
        APConsume.leaveWorld();
        APOverlay.forgetLuaRequest();
    }

    @LuaMethod(global = true, name = "apOverlayHide")
    public static void overlayHide(boolean hide) {
        APOverlay.setHidden(hide);
    }

    @LuaMethod(global = true, name = "apLogDetail")
    public static void logDetail(String text) {
        APLog.debug(text);
    }

    @LuaMethod(global = true, name = "apConsolePrint")
    public static void consolePrint(String text) {
        APConsole.add(text, APConsole.ORANGE);
    }

    @LuaMethod(global = true, name = "apDebugTrait")
    public static void debugTrait(String traitName, boolean isNegative) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Queuing trait: " + traitName + " negative=" + isNegative);
        APActions.queueTrait(traitName, isNegative);
    }

    @LuaMethod(global = true, name = "apDebugMag")
    public static void debugMag(String magName) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Queuing magazine: " + magName);
        APActions.queueRecipe(magName);
    }

    @LuaMethod(global = true, name = "apDebugBook")
    public static void debugBook(String fullType) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Simulating book read: " + fullType);
        if (client == null) { APLog.log("[AP Debug] No client."); return; }
        client.handleFromLua("PZ_FINISHBOOK_" + fullType + "_Debug");
    }

    @LuaMethod(global = true, name = "apDebugReadMag")
    public static void debugReadMag(String magName) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Simulating magazine read: " + magName);
        if (client == null) { APLog.log("[AP Debug] No client."); return; }
        client.handleFromLua("PZ_FINISHMAG_" + magName + "_Debug");
    }

    @LuaMethod(global = true, name = "apDebugXP")
    public static void debugXP(String perkName, int amount) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Queuing XP: " + perkName + " x" + amount);
        APActions.queueXp(perkName, amount);
    }

    @LuaMethod(global = true, name = "apDebugDeathLink")
    public static void debugDeathLink(String cause) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Queuing DeathLink: " + cause);
        APActions.queueDeathLink(cause);
    }

    @LuaMethod(global = true, name = "apDebugKills")
    public static void debugKills(int count) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Simulating kill count: " + count);
        if (client == null) { APLog.log("[AP Debug] No client."); return; }
        client.debugSetKills(count);
    }

    @LuaMethod(global = true, name = "apPlaySound")
    public static void playSound(String soundName) {
        APActions.queueSound(soundName);
    }

    @LuaMethod(global = true, name = "apJumpscare")
    public static void jumpscare() {
        APActions.queueJumpscare();
    }
    @LuaMethod(global = true, name = "apDebugTrap")
    public static void debugTrap(String traitName) {
        if (debugOff()) return;
        APLog.debug("[AP Debug] Queuing trap: " + traitName);
        APActions.queueTrait(traitName, true);
    }

    @LuaMethod(global = true, name = "apGetReadLiterature")
    public static java.util.ArrayList<String> getReadLiterature(zombie.characters.IsoGameCharacter character) {
        java.util.ArrayList<String> result = new java.util.ArrayList<>();
        if (character == null) return result;
        java.util.HashMap<String, Integer> map = character.getReadLiterature();
        if (map == null) return result;
        result.addAll(map.keySet());
        return result;
    }

    @LuaMethod(global = true, name = "apDebugUtility")
    public static String debugUtility(String kind, String what) {
        if (debugOff()) return DEBUG_OFF;
        if (client == null) return "not connected";
        boolean water = kind.toLowerCase().startsWith("w");
        boolean restore = what.toLowerCase().startsWith("r");
        APActions.queueUtilityItem(water ? "water" : "elec", restore);
        return (water ? "water " : "elec ") + (restore ? "restore" : "trap") + " queued";
    }

    @LuaMethod(global = true, name = "apUtilityStatus")
    public static String utilityStatus() {
        return APUtilities.status();
    }

    @LuaMethod(global = true, name = "apResetWater")
    public static void resetWater() {
        APActions.queueWaterReset();
    }

    @LuaMethod(global = true, name = "apResetElec")
    public static void resetElec() {
        APActions.queueElecReset();
    }

    @LuaMethod(global = true, name = "apResolvePerk")
    public static zombie.characters.skills.PerkFactory.Perk resolvePerk(String name) {
        return PerkNames.resolve(name);
    }

    @LuaMethod(global = true, name = "apIsGivingXp")
    public static boolean isGivingXp() {
        return APActions.isGivingXp();
    }

    @LuaMethod(global = true, name = "apDumpRecipes")
    public static String dumpRecipes() {
        if (debugOff()) return DEBUG_OFF;
        try {
            return APRecipeDump.run();
        } catch (Throwable t) {
            APLog.log("[APRecipeDump] failed: " + t);
            return "recipe dump failed: " + t;
        }
    }

    @LuaMethod(global = true, name = "apDumpNames")
    public static String dumpNames() {
        if (debugOff()) return DEBUG_OFF;
        try {
            return APNameDump.run();
        } catch (Throwable t) {
            APLog.log("[APNameDump] failed: " + t);
            return "name dump failed: " + t;
        }
    }

    @LuaMethod(global = true, name = "apDebugSave")
    public static void debugSave() {
        if (client == null) { APLog.log("[AP Debug] No client."); return; }
        APLog.log("[AP Debug] Save state:");
        APLog.log("  lastItemIndex  : " + client.getLastReceivedItemIndex());
        APLog.log("  killCount      : " + client.getKillCount());
        APLog.log("  receivedTraits : " + client.getReceivedTraits());
        APLog.log("  receivedMags   : " + client.getReceivedMagazines());
        APLog.log("  completedSkills: " + client.getCompletedSkillsCount());
        APLog.log("  actionsPending : " + APActions.pendingCount());
    }

    private static zombie.scripting.objects.ItemBodyLocation pouchLocation;

    private static synchronized void ensurePouchLocation() {
        if (pouchLocation != null) {
            try {
                pouchLocation.toString();
                return;
            } catch (Throwable stale) {
                APLog.debug("[AP Bridge] APPouch location registered again (the game reloaded its scripts).");
                pouchLocation = null;
            }
        }
        try {
            zombie.scripting.objects.ItemBodyLocation created =
                zombie.scripting.objects.ItemBodyLocation.register("archipelago:appouch");
            pouchLocation = created;
        } catch (Throwable t) {
            APLog.log("[AP Bridge] ItemBodyLocation APPouch creation failed: " + t);
        }
    }

    @LuaMethod(global = true, name = "apPouchSerialize")
    public static String pouchSerialize(zombie.inventory.ItemContainer container) {
        if (container == null) return null;
        try {
            return APPouchStore.serialize(container);
        } catch (Throwable t) {
            APLog.log("[AP Bridge] apPouchSerialize failed: " + t);
            return null;
        }
    }

    @LuaMethod(global = true, name = "apPouchDeserialize")
    public static int pouchDeserialize(zombie.inventory.ItemContainer container, String data) {
        if (container == null || data == null || data.isEmpty()) return -1;
        try {
            return APPouchStore.deserialize(container, data);
        } catch (Throwable t) {
            APLog.log("[AP Bridge] apPouchDeserialize failed: " + t);
            return -1;
        }
    }

    @LuaMethod(global = true, name = "apPouchIsWorn")
    public static boolean pouchIsWorn(zombie.characters.IsoPlayer player, zombie.inventory.InventoryItem item) {
        try {
            ensurePouchLocation();
            return player != null && item != null && pouchLocation != null
                    && player.getWornItem(pouchLocation) == item;
        } catch (Throwable t) {
            return false;
        }
    }

    @LuaMethod(global = true, name = "apWearPouch")
    public static boolean wearPouch(zombie.characters.IsoPlayer player, zombie.inventory.InventoryItem item) {
        try {
            ensurePouchLocation();
            if (player == null || item == null || pouchLocation == null) return false;
            player.removeFromHands(item);
            player.setWornItem(pouchLocation, item);
            return true;
        } catch (Throwable t) {
            APLog.log("[AP Bridge] apWearPouch failed: " + t);
            return false;
        }
    }

    @LuaMethod(global = true, name = "apRegisterPouchSlot")
    public static void registerPouchSlot() {
        try {
            ensurePouchLocation();
            zombie.scripting.objects.ItemBodyLocation pouchLoc = pouchLocation;
            if (pouchLoc == null) throw new IllegalStateException("APPouch location was not created");

            var human =
                zombie.characters.WornItems.BodyLocations.getGroup("Human");
            if (human == null) throw new IllegalStateException("body location group Human not found");
            human.getOrCreateLocation(pouchLoc);

            String shown;
            try { shown = String.valueOf(pouchLoc); } catch (Throwable t) { shown = "(name unavailable: " + t + ")"; }
            APLog.debug("[AP Bridge] APPouch body location registered in group Human as: " + shown);
        } catch (Throwable e) {
            APLog.log("[AP Bridge] APPouch registration failed: " + e);
        }
    }
}
