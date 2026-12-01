package ap.bridge;

import io.github.archipelagomw.Client;
import io.github.archipelagomw.ClientStatus;
import io.github.archipelagomw.events.ArchipelagoEventListener;
import io.github.archipelagomw.events.ConnectionAttemptEvent;
import io.github.archipelagomw.events.ConnectionResultEvent;
import io.github.archipelagomw.events.DeathLinkEvent;
import io.github.archipelagomw.events.ReceiveItemEvent;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class APClient extends Client {
    static {
        try {
            int[] wanted = {0, 6, 6};
            String[] names = {"major", "minor", "build"};
            for (int i = 0; i < names.length; i++) {
                java.lang.reflect.Field f = protocolVersion.getClass().getDeclaredField(names[i]);
                f.setAccessible(true);
                f.setInt(protocolVersion, wanted[i]);
            }
        } catch (Throwable t) {
            APLog.log("[APClient] WARNING: protocol version not set, the server may refuse us: " + t);
        }
    }

    private static final boolean GIVE_BACK_XP = false;

    public static final int LOCATION_BASE       = 20050000;
    public static final int SKILL_LOCATION_BASE = 20051000;

    // Same order as the APWorld, IDs depend on it, only append
    public static final String[] SKILLS = {
        "Axe", "Blunt", "SmallBlunt", "LongBlade", "SmallBlade", "Spear", "Maintenance",
        "Aiming", "Reloading",
        "Carpentry", "Carving", "Cooking", "Electricity", "Glassmaking",
        "FlintKnapping", "Masonry", "Blacksmith", "Mechanics", "Pottery", "Tailoring", "MetalWelding",
        "Farming", "Husbandry", "Butchering",
        "Fitness", "Strength", "Lightfooted", "Nimble", "Sprinting", "Sneaking",
        "Fishing", "Foraging", "Tracking", "Trapping", "Doctor",
    };

    public static class SlotData {
        public int     enable_kill_goal            = 1;
        public int     enable_skill_goal           = 0;
        public int     enable_book_locations       = 1;
        public int     enable_trait_locations      = 1;
        public int     enable_magazine_locations   = 1;
        public int     death_link                  = 0;
        public int     kill_goal                   = 100;
        public int     milestone_interval          = 5;
        public int     required_completed_skills   = 5;
        public int     xp_progression              = 2;
        public int     utility_mode                = 0;
        public int     water_restore_days          = 3;
        public int     elec_restore_days           = 3;
        public int     water_outage_days           = 2;
        public int     elec_outage_days            = 2;
        public int     starter_recipes             = 0;
        public int     extreme_mode                = 0;
        public int     evolved_recipes             = 0;
        public double[] xp_multipliers             = {3, 5, 8, 12, 16};
        public int     max_xp_required             = 32775;
        public int     checks_per_skill            = 10;
        public int     media_milestone_count       = 0;
        public int     vhs_milestone_count         = 200;
        public int     maxfoodrandom               = 20;
        public int     maxclothrandom              = 5;
        public int     maxmedicrandom              = 5;
        public int     maxweaponrandom             = 5;
        public int     maxliteraturerandom         = 5;
        public int     maxcontainerrandom          = 5;
        public int     maxdrainablerandom          = 5;
        public int     maxkeyrandom                = 5;
        public int     maxnormalrandom             = 5;
        public int     maxradiorandom              = 5;
        public int     maxalarmclockrandom         = 5;
        public int     maxmoveablerandom           = 5;
        public int     maxweaponpartrandom         = 5;
        public int     maxmaprandom                = 5;
        public int     maxalarmclockclothingrandom = 5;
        public int     maxammorandom               = 5;
        public int     maxtoolrandom               = 5;
        public int     maxexplosivesrandom         = 5;
        public int     maxmaterialrandom           = 5;
        public int     maxcarpartrandom            = 5;
        public int     maxgardeningrandom          = 5;
        public int     maxbagrandom                = 5;
        public int     maxelectronicsrandom        = 5;
    }

    private final AtomicBoolean victorySent     = new AtomicBoolean(false);
    private final AtomicBoolean disconnectFired = new AtomicBoolean(false);
    private java.util.concurrent.ScheduledExecutorService saveScheduler =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "AP-Save");
                t.setDaemon(true);
                return t;
            });
    private java.util.concurrent.ScheduledFuture<?> pendingSave = null;

    private static final long SAVE_QUIET_MS = 2_000, SAVE_MAX_WAIT_MS = 10_000;
    private long    dirtySince = 0;
    private boolean dirty      = false;
    private boolean localDirty = false;

    private synchronized void scheduleSave() {
        long now = System.nanoTime();
        if (!dirty) { dirty = true; dirtySince = now; }
        long waited = (now - dirtySince) / 1_000_000;
        localDirty = true;
        if (pendingSave != null) pendingSave.cancel(false);
        try {
            pendingSave = saveScheduler.schedule(this::flushSave,
                    Math.max(0, Math.min(SAVE_QUIET_MS, SAVE_MAX_WAIT_MS - waited)), TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
        }
    }

    public synchronized void flushSave() {
        if (!saveLoaded) return;
        if (pendingSave != null) pendingSave.cancel(false);
        dirtySince = System.nanoTime();
        writeLocal();
        if (!dirty || apSave == null || offline || !isConnected()) return;
        try {
            if (apSave.save(save)) dirty = false;
        } catch (Exception e) {
            APLog.log("[APClient] Save failed: " + e.getMessage());
        }
    }

    private synchronized void writeLocal() {
        if (!localDirty || worldDir == null || saveSeed == null) return;
        APOffline.State s = new APOffline.State();
        s.seed = saveSeed;
        s.slot = getMyName();
        s.host = connectedHost;
        s.goalReached = goalReached;
        s.slotData = sd;
        s.save = save;
        s.missing.addAll(getLocationManager().getMissingLocations());
        s.checked.addAll(getLocationManager().getCheckedLocations());
        s.unsent.addAll(unsent);
        s.sent.addAll(sent);
        try {
            APOffline.write(worldDir, s);
            localDirty = false;
        } catch (java.io.IOException | RuntimeException e) {
            APLog.log("[AP Offline] Progress could not be written to the save folder: " + e);
        }
    }

    private volatile boolean offline = false;
    private volatile boolean abandoned = false;
    private volatile boolean answered = false;
    private volatile boolean otherSeed = false;
    private volatile java.nio.file.Path worldDir = null;
    private volatile String address = null, connectedHost = null;
    private final Set<Long> unsent = ConcurrentHashMap.newKeySet(), sent = ConcurrentHashMap.newKeySet();

    public boolean isOffline()   { return offline; }
    public boolean isActive()    { return saveLoaded && (offline || isConnected()); }
    void abandon()               { abandoned = true; login = null; }
    int  waitingChecks()         { return unsent.size(); }

    private static final String OFFLINE_HINT =
            "Offline mode: your checks are recorded, but no items can be received. /reconnect tries the server again.";

    private boolean startOffline() {
        APOffline.State s = APOffline.findByHost(worldDir, address, getMyName());
        if (s == null) return false;
        sd            = s.slotData;
        seedName      = s.seed;
        connectedHost = s.host;
        goalReached   = s.goalReached;
        getLocationManager().setMissingLocations(s.missing);
        getLocationManager().addCheckedLocations(s.checked);
        unsent.addAll(s.unsent);
        sent.addAll(s.sent);
        adopt(s.save, s.seed);
        dirty = true;
        deathLinkEnabled = false;
        APRecipes.configure(sd.starter_recipes == 1, sd.enable_magazine_locations == 1, sd.evolved_recipes == 1);
        APConsume.configure(sd.extreme_mode == 1);
        APActions.queueLua(APRecipes::ensureInitialised);
        APActions.queueLua(APConsume::checkPatches);
        offline = true;
        saveLoaded = true;
        APLog.log("[APClient] Offline mode (seed " + seedName + ", " + unsent.size() + " checks waiting).");
        return true;
    }

    private synchronized void adopt(APSave.SaveData data, String seed) {
        save     = data;
        saveSeed = seed;
        lastReceivedItemIndex = save.lastReceivedItemIndex;
        currentXpTotals.clear();
        for (Map.Entry<String, Map<String, Double>> uidEntry : save.xpByUid.entrySet()) {
            for (Map.Entry<String, Double> xpEntry : uidEntry.getValue().entrySet()) {
                currentXpTotals.merge(PerkNames.canonical(xpEntry.getKey()), xpEntry.getValue(), Double::sum);
            }
        }
        lastReportedKills = save.lastKills;
        currentKillCount  = save.killBase + save.lastKills;
    }

    private boolean sendChecks(Collection<Long> ids) {
        if (!offline && saveLoaded) {
            try {
                sent.addAll(ids);
                if (checkLocations(new ArrayList<>(ids)).getCode() == io.github.archipelagomw.APResult.ResultCode.SUCCESS) {
                    scheduleSave();
                    return true;
                }
            } catch (RuntimeException e) {
                APLog.log("[APClient] Checks not sent: " + e);
            }
            sent.removeAll(ids);
        }
        unsent.addAll(ids);
        getLocationManager().addCheckedLocations(new HashSet<>(ids));
        APLog.log("[APClient] Recorded offline: " + ids + " (" + unsent.size() + " waiting)");
        for (long id : ids) {
            String name = null;
            try { name = getDataPackage().getLocation(id, getGame()); } catch (RuntimeException ignored) { }
            APConsole.add("Recorded offline: " + (name == null ? "location " + id : name)
                    + " (" + unsent.size() + " waiting)", APConsole.ORANGE);
        }
        scheduleSave();
        return false;
    }

    private void resendChecks() {
        Set<Long> missing = getLocationManager().getMissingLocations();
        Set<Long> todo = new HashSet<>(unsent);
        int recorded = 0;
        for (long id : todo) if (missing.contains(id)) recorded++;
        todo.addAll(sent);
        Set<Long> had = new HashSet<>(todo);
        for (int id : save.checkedMilestones) todo.add((long) id);
        save.checkedSkills.forEach((skill, level) -> {
            int i = indexOf(SKILLS, skill);
            for (int l = 1; i >= 0 && l <= level; l++) todo.add(SKILL_LOCATION_BASE + i * 1000L + l);
        });
        for (int i = 1; i <= Math.min(save.watchedVhs.size(), mediaLimit()); i++) todo.add((long) MEDIA_LOCATION_BASE + i);
        todo.retainAll(missing);
        unsent.removeAll(had);
        sent.removeAll(had);
        if (!todo.isEmpty()) {
            APLog.log("[APClient] Sending checks the server does not have: " + todo);
            sendChecks(todo);
            if (recorded > 0) APConsole.add(recorded + (recorded == 1 ? " check" : " checks") + " recorded offline sent.", APConsole.GREEN);
        }
    }

    void cancelAttempt() { failConnect("Cancelled.", false); }

    void tryAgain(String newAddress, APLogin.Attempt newLogin) {
        address = newAddress;
        if (newLogin != null) login = newLogin;
        startAttempt();
    }

    private static final long CONNECT_TIMEOUT_SECONDS = 20;
    private static final ScheduledExecutorService WATCHDOG =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "AP-Watchdog");
                t.setDaemon(true);
                return t;
            });
    private volatile ScheduledFuture<?> watchdog = null;
    private final AtomicBoolean attemptResolved = new AtomicBoolean(false);
    private final AtomicBoolean attemptFailed   = new AtomicBoolean(false);

    private void cancelWatchdog() {
        ScheduledFuture<?> w = watchdog;
        if (w != null) w.cancel(false);
    }

    private void failConnect(String reason, boolean unreachable) {
        if (attemptResolved.get()) return;
        boolean retry = offline;
        synchronized (attemptResolved) {
            if (attemptResolved.get()) return;
            boolean goesOn = retry || (unreachable && !abandoned && startOffline());
            attemptFailed.set(!goesOn);
            attemptResolved.set(true);
        }
        cancelWatchdog();
        APLog.log("[APClient] Connection failed: " + reason);
        APConsole.add("Connection failed: " + reason, APConsole.RED);
        disconnectFired.set(true);
        if (!retry) {
            APEvents.fireConnectionRefused(reason);
            APLogin.failed(login);
        }
        if (offline) {
            APConsole.add(OFFLINE_HINT, APConsole.ORANGE);
            if (!retry) APEvents.fireOffline();
        }
        try { disconnect(); } catch (Exception ignored) { }
    }

    public void dispose() {
        disposed = true;
        cancelWatchdog();
        saveScheduler.shutdownNow();
    }

    private volatile boolean disposed = false;

    private volatile APLogin.Attempt login = null;

    APLogin.Attempt login()             { return login; }
    void setLogin(APLogin.Attempt used) { login = used; }

    @Override
    public void reconnect() {
        if (!disposed && !abandoned && offline && attemptResolved.get() && !isConnected()) super.reconnect();
    }

    private SlotData sd       = new SlotData();
    private volatile String seedName = null;
    private APSave apSave     = null;

    private volatile int     lastReceivedItemIndex = 0;
    private volatile boolean saveLoaded            = false;
    private final java.util.concurrent.ConcurrentLinkedQueue<io.github.archipelagomw.events.ReceiveItemEvent>
                             pendingItems          = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private volatile int currentKillCount      = 0;
    private volatile boolean deathLinkEnabled  = false;
    private volatile long    lastDeathLinkSentMs = 0;
    private volatile int     lastReportedKills   = 0;
    private final Map<String, Double> currentXpTotals = new ConcurrentHashMap<>();
    private volatile APSave.SaveData save = new APSave.SaveData();
    private volatile String saveSeed = null;

    public APClient() {
        super();
        setGame("Project Zomboid");
        setItemsHandlingFlags(0b011);
        getEventManager().registerListener(this);
    }

    public void connectAsync(String address, java.nio.file.Path worldDir) {
        this.address  = address;
        this.worldDir = worldDir;
        victorySent.set(false);
        saveLoaded = false;
        startAttempt();
    }

    private void startAttempt() {
        String address = this.address;
        disconnectFired.set(false);
        answered = false;
        pendingItems.clear();
        attemptResolved.set(false);
        attemptFailed.set(false);
        cancelWatchdog();
        watchdog = WATCHDOG.schedule(() -> failConnect("Timed out after " + CONNECT_TIMEOUT_SECONDS
                + "s (server unreachable, wrong address, or save data did not load)", !answered),
                CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        Thread t = new Thread(() -> {
            try {
                connect(address);
            } catch (Exception e) {
                APLog.log("[APClient] connect() threw: " + e);
                failConnect("Could not connect: " + e.getMessage(), false);
            }
        }, "AP-Connect");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onError(Exception ex) {
        APLog.debug("[APClient] WebSocket error: " + ex.getMessage());
        if (!attemptResolved.get()) {
            failConnect("Connection error: " + ex.getMessage(), !answered);
        }
    }

    @Override
    public void onClose(String reason, int attemptingReconnect) {
        if (attemptResolved.get() && disconnectFired.get()) {
            if (attemptingReconnect <= 0) reconnecting = false;
            return;
        }
        APLog.log("[APClient] Disconnected: " + reason
                + (attemptingReconnect > 0 ? " (reconnecting)" : ""));
        if (!attemptResolved.get()) {
            failConnect("Connection closed: " + reason, !answered);
            return;
        }
        reconnecting = attemptingReconnect > 0;
        if (disconnectFired.compareAndSet(false, true)) {
            if (saveLoaded && !abandoned) {
                offline = true;
                APConsole.add("Lost connection to the server.", APConsole.ORANGE);
                APConsole.add(OFFLINE_HINT, APConsole.ORANGE);
                APLog.log("[APClient] Offline mode (connection lost).");
                flushSave();
                return;
            }
            APConsole.add(reconnecting ? "Lost connection to the server, trying to reconnect..."
                    : "Disconnected from the server.", APConsole.ORANGE);
            APEvents.fireDisconnected();
        }
    }

    @ArchipelagoEventListener
    public void onConnectionAttempt(ConnectionAttemptEvent event) {
        otherSeed = saveLoaded && !Objects.equals(event.getSeedName(), saveSeed);
        if (otherSeed) return;
        seedName = event.getSeedName();

        try {
            SlotData parsed = event.getSlotData(SlotData.class);
            if (parsed != null) sd = parsed;
            if (sd.xp_progression == 2) sd.checks_per_skill = 10;
        } catch (Exception e) {
            APLog.log("[APClient] slot_data parse error: " + e.getMessage());
        }
        APRecipes.configure(sd.starter_recipes == 1, sd.enable_magazine_locations == 1, sd.evolved_recipes == 1);
        APConsume.configure(sd.extreme_mode == 1);

        APLog.log("[APClient] Connected! Seed: " + seedName
                + (sd.enable_kill_goal  == 1 ? ", kill goal " + sd.kill_goal : "")
                + (sd.enable_skill_goal == 1 ? ", skill goal " + sd.required_completed_skills : "")
                + (sd.death_link   == 1 ? ", DeathLink" : "")
                + (sd.extreme_mode == 1 ? ", extreme" : ""));

        if (apSave == null) apSave = new APSave(this, getMyName());
    }

    @ArchipelagoEventListener
    public void onConnectionResult(ConnectionResultEvent event) {
        answered = true;
        io.github.archipelagomw.network.ConnectionResult result = event.getResult();
        if (result != io.github.archipelagomw.network.ConnectionResult.Success) {
            String reason = switch (result) {
                case InvalidSlot         -> "Invalid slot name.";
                case SlotAlreadyTaken    -> "Slot already taken.";
                case IncompatibleVersion -> "Incompatible version.";
                case InvalidPassword     -> "Invalid password.";
                case InvalidGame         -> "Invalid game.";
                default                  -> "Connection refused: " + result;
            };
            failConnect(reason, false);
            return;
        }
        if (otherSeed) {
            String reason = "That server runs another seed. To play it, /disconnect first and connect again.";
            if (attemptResolved.get()) APConsole.add(reason, APConsole.RED);
            failConnect(reason, false);
            try { disconnect(); } catch (Exception ignored) { }
            return;
        }

        disconnectFired.set(false);
        pendingItems.clear();
        syncing = true;

        deathLinkEnabled = (sd.death_link == 1);
        if (deathLinkEnabled) {
            setDeathLinkEnabled(true);
        }
        apSave.load(this::onServerSave);
    }

    private volatile boolean syncing = false;

    private void onServerSave(APSave.SaveData server) {
        if (attemptFailed.get() || abandoned || !isConnected()) { syncing = false; return; }
        synchronized (this) {
            if (saveLoaded) {
                APOffline.merge(save, server);
                adopt(save, seedName);
            } else {
                APOffline.State local = APOffline.find(worldDir, seedName, getMyName());
                if (local != null) {
                    APOffline.merge(local.save, server);
                    server = local.save;
                    unsent.addAll(local.unsent);
                    sent.addAll(local.sent);
                    goalReached |= local.goalReached;
                }
                adopt(server, seedName);
            }
        }
        connectedHost = address;
        attemptResolved.set(true);
        cancelWatchdog();
        APLog.debug("[APClient] Save data loaded (lastItemIndex=" + lastReceivedItemIndex + "), firing OnApConnected.");
        offline    = false;
        saveLoaded = true;
        syncing    = false;
        io.github.archipelagomw.events.ReceiveItemEvent pending;
        while ((pending = pendingItems.poll()) != null) {
            processItem(pending);
        }
        resendChecks();
        APActions.queueLua(APRecipes::ensureInitialised);
        APActions.queueLua(APConsume::checkPatches);
        APActions.queueLua(() -> {
            recheckSkillMilestones();
            checkVictory();
        });
        fireConnected();
        scheduleSave();
    }

    private void fireConnected() {
        reconnecting = false;
        APConsole.add("Connected. /help lists the commands, /status shows how far you are.", APConsole.GREEN);
        dataStorageGet(List.of(clientStatusKey()));
        APHints.setPercent(getRoomInfo().hintCost);
        dataStorageSetNotify(List.of(hintsKey()));
        dataStorageGet(List.of(hintsKey()));
        APLogin.connected(login);
        APEvents.fireConnected(
            seedName,
            sd.enable_kill_goal == 1  ? sd.kill_goal                : 0,
            sd.enable_skill_goal == 1 ? sd.required_completed_skills : 0
        );
    }

    @ArchipelagoEventListener
    public void onReceiveItem(ReceiveItemEvent event) {
        if (!saveLoaded || syncing) {
            pendingItems.add(event);
            return;
        }
        processItem(event);
    }

    private void processItem(ReceiveItemEvent event) {
        int index = (int) event.getIndex();
        if (index < lastReceivedItemIndex) return;
        lastReceivedItemIndex = index + 1;
        save.lastReceivedItemIndex = lastReceivedItemIndex;
        scheduleSave();

        String name = event.getItemName();
        if (name == null) return;
        APLog.log("[APClient] Received: " + name);

        String msg = switch (name) {
            case "Random Food"               -> "AP_RAND_FOOD_"               + sd.maxfoodrandom;
            case "Random Cloth"              -> "AP_RAND_CLOTH_"              + sd.maxclothrandom;
            case "Random Medic"              -> "AP_RAND_MEDIC_"              + sd.maxmedicrandom;
            case "Random Weapon"             -> "AP_RAND_WEAPON_"             + sd.maxweaponrandom;
            case "Random Literature"         -> "AP_RAND_LITERATURE_"         + sd.maxliteraturerandom;
            case "Random Container"          -> "AP_RAND_CONTAINER_"          + sd.maxcontainerrandom;
            case "Random Drainable"          -> "AP_RAND_DRAINABLE_"          + sd.maxdrainablerandom;
            case "Random Key"                -> "AP_RAND_KEY_"                + sd.maxkeyrandom;
            case "Random Normal"             -> "AP_RAND_NORMAL_"             + sd.maxnormalrandom;
            case "Random Radio"              -> "AP_RAND_RADIO_"              + sd.maxradiorandom;
            case "Random Alarmclock"         -> "AP_RAND_ALARMCLOCK_"         + sd.maxalarmclockrandom;
            case "Random Moveable"           -> "AP_RAND_MOVEABLE_"           + sd.maxmoveablerandom;
            case "Random Weaponpart"         -> "AP_RAND_WEAPONPART_"         + sd.maxweaponpartrandom;
            case "Random Map"                -> "AP_RAND_MAP_"                + sd.maxmaprandom;
            case "Random AlarmClockClothing" -> "AP_RAND_ALARMCLOCKCLOTHING_" + sd.maxalarmclockclothingrandom;
            case "Random Ammo"               -> "AP_RAND_AMMO_"               + sd.maxammorandom;
            case "Random Tool"               -> "AP_RAND_TOOL_"               + sd.maxtoolrandom;
            case "Random Explosives"         -> "AP_RAND_EXPLOSIVES_"         + sd.maxexplosivesrandom;
            case "Random Material"           -> "AP_RAND_MATERIAL_"           + sd.maxmaterialrandom;
            case "Random Car Part"           -> "AP_RAND_CARPART_"            + sd.maxcarpartrandom;
            case "Random Gardening"          -> "AP_RAND_GARDENING_"          + sd.maxgardeningrandom;
            case "Random Bag"                -> "AP_RAND_BAG_"                + sd.maxbagrandom;
            case "Random Electronics"        -> "AP_RAND_ELECTRONICS_"        + sd.maxelectronicsrandom;
            case "Junk"                      -> "AP_RAND_JUNK_5";
            case "Water Supply"  -> { APActions.queueUtilityItem("water", true);  yield null; }
            case "Electricity"   -> { APActions.queueUtilityItem("elec",  true);  yield null; }
            case "Water Shutoff" -> { APActions.queueUtilityItem("water", false); yield null; }
            case "Power Outage"  -> { APActions.queueUtilityItem("elec",  false); yield null; }
            case "Victory"                   -> null;
            default -> {
                if (name.startsWith("Unlock ")) {
                    save.unlockedKinds.add(name.substring("Unlock ".length()));
                    scheduleSave();
                    APLog.debug("[APClient] -> " + name);
                    yield null;
                }
                if (name.startsWith("Progressive ") && name.endsWith(" Recipes")) {
                    String category = name.substring("Progressive ".length(), name.length() - " Recipes".length());
                    int tier = Math.min(save.recipeTiers.getOrDefault(category, 0) + 1, APRecipes.TIERS);
                    save.recipeTiers.put(category, tier);
                    save.lastReceivedItemIndex = lastReceivedItemIndex;
                    scheduleSave();
                    APActions.queueRecipeTier(category, tier);
                    APLog.debug("[APClient] -> recipes: " + category + " tier " + tier);
                    yield null;
                }
                if (name.startsWith("Progressive ") && name.endsWith(" Multiplier")) {
                    String skillName = PerkNames.canonical(
                            name.substring("Progressive ".length(), name.length() - " Multiplier".length()));
                    int tiers = multiplierTable().length;
                    int tier = Math.min(save.xpMultiplierTiers.getOrDefault(skillName, 0) + 1, tiers);
                    save.xpMultiplierTiers.put(skillName, tier);
                    save.lastReceivedItemIndex = lastReceivedItemIndex;
                    scheduleSave();
                    APLog.debug("[APClient] XP multiplier for " + skillName + ": tier " + tier
                            + " -> x" + formatMultiplier(multiplierTable()[tier - 1]));
                    APEvents.fireItemReceived("AP_XPMULT_" + skillName + "_" + tier + "_"
                            + formatMultiplier(multiplierTable()[tier - 1]));
                    yield null;
                } else if (name.startsWith("Progressive Skill ")) {
                    String skillName = PerkNames.canonical(name.substring(18));
                    int currentCount = save.progressiveSkills.getOrDefault(skillName, 0) + 1;
                    save.progressiveSkills.put(skillName, currentCount);
                    save.lastReceivedItemIndex = lastReceivedItemIndex;
                    scheduleSave();
                    APEvents.fireItemReceived("AP_PROGRESSIVE_SKILL_" + skillName + "_" + currentCount);
                    yield null;
                } else if (name.startsWith("Progressive Book ")) {
                    save.lastReceivedItemIndex = lastReceivedItemIndex;
                    scheduleSave();
                    APLog.debug("[APClient] Ignoring '" + name + "' (books no longer give multipliers).");
                    yield null;
                } else if (name.startsWith("Trait ")) {
                    handleTraitReceived(name.substring(6), false);
                    yield null;
                } else if (name.startsWith("Trap ")) {
                    handleTraitReceived(name.substring(5), true);
                    yield null;
                } else if (name.startsWith("Magazine ")) {
                    String magName = name.substring(9);
                    APLog.debug("[APClient] -> queuing magazine: " + magName);
                    APActions.queueRecipe(magName);
                    save.receivedMagazines.add(magName);
                    save.lastReceivedItemIndex = lastReceivedItemIndex;
                    scheduleSave();
                    yield null;
                }
                yield null;
            }
        };

        if (msg != null) {
            save.lastReceivedItemIndex = lastReceivedItemIndex;
            scheduleSave();
            APLog.debug("[APClient] -> Lua item: " + msg);
            APEvents.fireItemReceived(msg);
        }
    }

    public void handleFromLua(String data) {
        if (data == null || data.isEmpty() || !saveLoaded) return;

        if (data.startsWith("KILLCNT:")) {
            String[] parts = data.split(":");
            if (parts.length == 3) {
                try {
                    updateKills(parts[2].trim(), Integer.parseInt(parts[1].trim()));
                } catch (NumberFormatException e) {
                    APLog.log("[APClient] Bad KILLCNT: " + data);
                }
            }
        } else if (data.startsWith("PZ_ADDXP_")) {
            String[] parts = data.substring(9).split("_", 3);
            if (parts.length == 3) {
                try {
                    String perkName = PerkNames.canonical(parts[0].trim());
                    updateXp(parts[2].trim(), perkName, Double.parseDouble(parts[1].trim()));
                } catch (NumberFormatException e) {
                    APLog.log("[APClient] Bad PZ_ADDXP: " + data);
                }
            }
        } else if (data.startsWith("PZ_DEATHLINK:")) {
            long now = System.currentTimeMillis();
            if (APActions.msSinceDeathLinkKill() < 15_000) {
                APLog.debug("[APClient] Death caused by DeathLink, not echoing it.");
            } else if (now - lastDeathLinkSentMs < 5_000) {
                APLog.debug("[APClient] DeathLink already sent for this death, skipping.");
            } else if (deathLinkEnabled && !offline) {
                lastDeathLinkSentMs = now;
                String[] parts = data.substring(13).split(":", 2);
                String playerName = parts.length > 1 ? parts[1] : "Unknown";
                String cause = playerName + " died in Project Zomboid";
                sendDeathlink(playerName, cause);
                APLog.log("[APClient] DeathLink sent: " + cause);
            }
        } else if (data.startsWith("PZ_FINISHBOOK_")) {
            if (sd.enable_book_locations == 1) {
                String payload = data.substring(14);
                String fullType = payload.contains("_") ? payload.substring(0, payload.indexOf('_')) : payload;
                handleBookRead(fullType);
            }
        } else if (data.startsWith("PZ_FINISHMAG_")) {
            if (sd.enable_magazine_locations == 1) {
                String magName = data.substring(13);
                if (magName.contains("_")) magName = magName.substring(0, magName.indexOf('_'));
                if (magName.contains(".")) magName = magName.substring(magName.lastIndexOf('.') + 1);
                handleMagazineRead(magName);
            }
        } else if (data.startsWith("PZ_FINISHMEDIA_")) {
            String mediaType = data.substring(15);
            if (save.watchedVhs == null) save.watchedVhs = ConcurrentHashMap.newKeySet();
            if (save.watchedVhs.add(mediaType)) {
                APLog.debug("[APClient] Media done: " + mediaType);
                handleMediaDone();
                scheduleSave();
            } else {
                APLog.debug("[APClient] Media already counted: " + mediaType);
            }
        }
    }

    static final java.util.Map<String, String> BOOK_SKILL_MAP = new java.util.HashMap<>();
    static {
        BOOK_SKILL_MAP.put("Carpentry",    "Carpentry");
        BOOK_SKILL_MAP.put("Carving",      "Carving");
        BOOK_SKILL_MAP.put("Cooking",      "Cooking");
        BOOK_SKILL_MAP.put("Electrician",  "Electricity");
        BOOK_SKILL_MAP.put("Farming",      "Farming");
        BOOK_SKILL_MAP.put("FirstAid",     "Doctor");
        BOOK_SKILL_MAP.put("Fishing",      "Fishing");
        BOOK_SKILL_MAP.put("FlintKnapping","FlintKnapping");
        BOOK_SKILL_MAP.put("Foraging",     "Foraging");
        BOOK_SKILL_MAP.put("Glassmaking",  "Glassmaking");
        BOOK_SKILL_MAP.put("Husbandry",    "Husbandry");
        BOOK_SKILL_MAP.put("Masonry",      "Masonry");
        BOOK_SKILL_MAP.put("Mechanic",     "Mechanics");
        BOOK_SKILL_MAP.put("MetalWelding", "MetalWelding");
        BOOK_SKILL_MAP.put("Blacksmith",   "Blacksmith");
        BOOK_SKILL_MAP.put("Pottery",      "Pottery");
        BOOK_SKILL_MAP.put("Tailoring",    "Tailoring");
        BOOK_SKILL_MAP.put("Trapping",     "Trapping");
        BOOK_SKILL_MAP.put("Aiming",       "Aiming");
        BOOK_SKILL_MAP.put("Reloading",    "Reloading");
        BOOK_SKILL_MAP.put("Butchering",   "Butchering");
        BOOK_SKILL_MAP.put("Tracking",     "Tracking");
        BOOK_SKILL_MAP.put("LongBlade",    "LongBlade");
        BOOK_SKILL_MAP.put("Maintenance",  "Maintenance");
    }

    private static final int BOOK_LOCATION_BASE  = 20090000;
    private static final int MAG_LOCATION_BASE   = 20092000;

    // Same order as RECIPE_MAGAZINES in the APWorld, only append
    static final java.util.Map<String, Integer> MAG_INDEX = new java.util.HashMap<>();
    static {
        String[] mags = {
            "SmithingMag1","SmithingMag2","SmithingMag3","SmithingMag4","SmithingMag5",
            "SmithingMag6","SmithingMag7","SmithingMag8","SmithingMag9","SmithingMag10","SmithingMag11",
            "ArmorMag1","ArmorMag2","ArmorMag3","ArmorMag4","ArmorMag5","ArmorMag6","ArmorMag7",
            "CookingMag1","CookingMag2","CookingMag3","CookingMag4","CookingMag5","CookingMag6",
            "ElectronicsMag1","ElectronicsMag2","ElectronicsMag3","ElectronicsMag4","ElectronicsMag5",
            "EngineerMagazine1","EngineerMagazine2","EngineerMagazine3",
            "FarmingMag1","FarmingMag2","FarmingMag3","FarmingMag4","FarmingMag5",
            "FarmingMag6","FarmingMag7","FarmingMag8","FarmingMag9",
            "FishingMag1","FishingMag2",
            "GlassmakingMag1","GlassmakingMag2","GlassmakingMag3",
            "HempMag1","HerbalistMag",
            "HuntingMag1","HuntingMag2","HuntingMag3","HuntingMag4",
            "KeyMag1","KnittingMag1","KnittingMag2",
            "MechanicMag1","MechanicMag2","MechanicMag3",
            "MetalworkMag1","MetalworkMag2","MetalworkMag3","MetalworkMag4",
            "PrimitiveToolMag1","PrimitiveToolMag2","PrimitiveToolMag3",
            "TailoringMag1","TailoringMag2","TailoringMag3","TailoringMag4","TailoringMag5",
            "TailoringMag6","TailoringMag7","TailoringMag8","TailoringMag9","TailoringMag10",
            "TrickMag1","TrickMag2",
            "WeaponMag1","WeaponMag2","WeaponMag3","WeaponMag4","WeaponMag5","WeaponMag6","WeaponMag7",
            "RadioMag1","RadioMag2","RadioMag3",
        };
        for (int i = 0; i < mags.length; i++) MAG_INDEX.put(mags[i], i);
    }

    // Same order as the APWorld, only append
    static final String[] POSITIVE_TRAITS = {
        "adrenalinejunkie","artisan","athletic","baseballplayer","blacksmith","brave","brawler",
        "cook","crafty","dextrous","eagleeyed","fasthealer","fastlearner","fastreader","firstaid",
        "fishing","fit","formerscout","gardener","graceful","gymnast","handy","herbalist","hiker",
        "hunter","inconspicuous","inventive","irongut","jogger","keenhearing","lighteater","lowthirst",
        "mason","mechanics","needslesssleep","nightvision","nutritionist","organized","outdoorsman",
        "resilient","speeddemon","stout","strong","tailor","thickskinned","whittler","wildernessknowledge",
        "target_shooter","tinkerer","axeman","burglar","desensitized","marksman","nightowl",
    };
    // Same order as the APWorld, only append
    static final String[] NEGATIVE_TRAITS = {
        "agoraphobic","allthumbs","asthmatic","claustrophobic","clumsy","conspicuous","cowardly","deaf",
        "disorganized","feeble","hardofhearing","heartyappetite","hemophobic","highthirst","illiterate",
        "insomniac","needsmoresleep","pacifist","pronetoillness","shortsighted","slowhealer","slowlearner",
        "slowreader","smoker","sundaydriver","thinskinned","unfit","weak","weakstomach","weightgain","weightloss",
        "out of shape",
    };

    private void handleBookRead(String fullType) {
        String itemName = fullType.contains(".") ? fullType.substring(fullType.lastIndexOf('.') + 1) : fullType;

        if (!itemName.startsWith("Book")) {
            APLog.debug("[APClient] Not a skill book: " + fullType);
            return;
        }

        String rest = itemName.substring(4);

        int volStart = rest.length() - 1;
        while (volStart > 0 && Character.isDigit(rest.charAt(volStart - 1))) volStart--;
        String pzBookName = rest.substring(0, volStart);
        int volume;
        try {
            volume = Integer.parseInt(rest.substring(volStart));
        } catch (NumberFormatException e) {
            APLog.log("[APClient] Could not parse book volume from: " + fullType);
            return;
        }

        String skillName = BOOK_SKILL_MAP.get(pzBookName);
        if (skillName == null) {
            APLog.log("[APClient] Unknown book skill: " + pzBookName + " from " + fullType);
            return;
        }

        int skillIdx = indexOf(SKILLS, skillName);
        if (skillIdx < 0) {
            APLog.log("[APClient] Skill not in SKILLS array: " + skillName);
            return;
        }

        long locId = BOOK_LOCATION_BASE + (skillIdx * 10L) + volume;
        Set<Long> missing = getLocationManager().getMissingLocations();
        if (!missing.contains(locId)) {
            APLog.debug("[APClient] Book location already checked: " + skillName + " Vol." + volume);
            return;
        }

        sendChecks(List.of(locId));
        APLog.log("[APClient] Book check sent: " + skillName + " Vol." + volume + " (loc=" + locId + ")");
    }

    private static final int MEDIA_LOCATION_BASE = 20093000;

    private int mediaLimit() { return sd.media_milestone_count > 0 ? sd.media_milestone_count : sd.vhs_milestone_count; }

    private void handleMediaDone() {
        int totalWatched = save.watchedVhs.size();
        if (totalWatched > mediaLimit()) return;

        Set<Long> missing = getLocationManager().getMissingLocations();
        long locId = MEDIA_LOCATION_BASE + totalWatched;
        if (!missing.contains(locId)) return;

        sendChecks(List.of(locId));
        APLog.log("[APClient] Media milestone " + totalWatched + " sent (loc=" + locId + ")");
    }

    private void handleMagazineRead(String magName) {
        Integer idx = MAG_INDEX.get(magName);
        if (idx == null) {
            APLog.log("[APClient] Unknown magazine: " + magName);
            return;
        }
        long locId = MAG_LOCATION_BASE + idx;
        Set<Long> missing = getLocationManager().getMissingLocations();
        if (!missing.contains(locId)) {
            APLog.debug("[APClient] Magazine already checked: " + magName);
            return;
        }
        sendChecks(List.of(locId));
        APLog.log("[APClient] Magazine check sent: " + magName + " (loc=" + locId + ")");
    }

    private void handleTraitReceived(String traitName, boolean isNegative) {
        if (sd.enable_trait_locations != 1) return;
        APLog.debug("[APClient] -> queuing trait: " + traitName + " negative=" + isNegative);
        APActions.queueTrait(traitName, isNegative);
        save.receivedTraits.add((isNegative ? "trap:" : "trait:") + traitName);
        scheduleSave();
    }

    @ArchipelagoEventListener
    public void onDeathLink(io.github.archipelagomw.events.DeathLinkEvent event) {
        if (!deathLinkEnabled) return;
        String msg = (event.cause != null && !event.cause.isEmpty()) ? event.cause : event.source + " died.";
        APLog.log("[APClient] DeathLink received: " + msg);
        APConsole.add("DeathLink: " + msg, APConsole.RED);
        APActions.queueDeathLink(msg);
    }

    private volatile boolean reconnecting = false;

    public boolean isConnecting()     { return !attemptResolved.get(); }
    public boolean attemptHasFailed() { return attemptFailed.get(); }

    @ArchipelagoEventListener
    public void onPrint(io.github.archipelagomw.events.PrintJSONEvent event) {
        APConsole.print(event.apPrint, getSlot(), playerAlias(getSlot()));
        try {
            noteGameState(event.apPrint);
        } catch (RuntimeException e) {
            APLog.log("[APClient] Could not read a server message: " + e);
        }
    }

    private volatile boolean goalReached = false;
    private volatile long ownReleaseMs = 0, goalMs = 0;
    private static final long RELEASE_WINDOW_MS = 10_000;

    private void noteGameState(io.github.archipelagomw.Print.APPrint p) {
        if (p == null || p.type == null || p.slot != getSlot()) return;
        long now = System.currentTimeMillis();
        switch (p.type) {
            case Chat -> {
                if (p.message != null && p.message.strip().equalsIgnoreCase("!release")) ownReleaseMs = now;
            }
            case Goal -> {
                goalReached = true;
                goalMs = now;
            }
            case Release -> {
                if (!saveLoaded) return;
                save.releasedBy = now - ownReleaseMs < RELEASE_WINDOW_MS ? "you"
                        : now - goalMs < RELEASE_WINDOW_MS ? "victory" : "admin";
                APLog.log("[APClient] Released by: " + save.releasedBy);
                scheduleSave();
            }
            default -> { }
        }
    }

    private String clientStatusKey() { return "_read_client_status_" + getTeam() + "_" + getSlot(); }

    @ArchipelagoEventListener
    public void onClientStatus(io.github.archipelagomw.events.RetrievedEvent event) {
        if (!event.containsKey(clientStatusKey())) return;
        if (event.getObject(clientStatusKey()) instanceof Number n
                && n.intValue() == ClientStatus.CLIENT_GOAL.getValue()) { goalReached = true; scheduleSave(); }
    }

    // Every connection starts here, also the retries of the library
    @Override
    public void connect(java.net.URI address, boolean allowDeflate, javax.net.SocketFactory factory) {
        super.connect(address, allowDeflate, factory);
        APHints.watch(this);
    }

    private String hintsKey() { return "_read_hints_" + getTeam() + "_" + getSlot(); }

    private static final class ServerHint {
        int receiving_player, finding_player, item_flags, status;
        long location, item;
        boolean found;
        String entrance;
    }

    @ArchipelagoEventListener
    public void onHints(io.github.archipelagomw.events.RetrievedEvent event) {
        if (event.containsKey(hintsKey())) setHints(event.getObject(hintsKey()));
    }

    @ArchipelagoEventListener
    public void onHintsChanged(io.github.archipelagomw.events.SetReplyEvent event) {
        if (hintsKey().equals(event.key)) setHints(event.value);
    }

    private void setHints(Object value) {
        try {
            com.google.gson.Gson gson = new com.google.gson.Gson();
            ServerHint[] all = gson.fromJson(gson.toJson(value), ServerHint[].class);
            List<APHints.Hint> list = new ArrayList<>();
            for (ServerHint h : all == null ? new ServerHint[0] : all) {
                String item = getDataPackage().getItem(h.item, gameOf(h.receiving_player));
                String where = getDataPackage().getLocation(h.location, gameOf(h.finding_player));
                if (where == null) where = "Location " + h.location;
                if (h.entrance != null && !h.entrance.isBlank()) where += " (" + h.entrance + ")";
                list.add(new APHints.Hint(h.receiving_player, playerAlias(h.receiving_player), h.finding_player,
                        playerAlias(h.finding_player), item == null ? "Item " + h.item : item,
                        APConsole.itemColor(h.item_flags), h.location, where, h.found,
                        h.found ? APHints.FOUND : h.status));
            }
            APHints.set(list);
        } catch (RuntimeException e) {
            APLog.log("[AP Hints] the list could not be read: " + e);
        }
    }

    void setHintStatus(APHints.Hint hint, int status) {
        if (hint.receiver() != getSlot() || hint.found()) return;
        sendPackets(List.of(new APHints.StatusUpdate(hint, status)));
    }

    List<String> itemNames() {
        io.github.archipelagomw.parts.Game g = getDataPackage().getGame(getGame());
        if (g == null) return List.of();
        List<String> names = new ArrayList<>(g.itemNameToId.keySet());
        Collections.sort(names);
        return names;
    }

    int locationCount() {
        return getLocationManager().getCheckedLocations().size() + getLocationManager().getMissingLocations().size();
    }

    private String gameStateText(boolean allChecked) {
        String by = save.releasedBy;
        if (goalReached) {
            if (by != null) {
                return "Victory, released" + (by.equals("admin") ? " (admin)" : by.equals("you") ? " (!release)" : "");
            }
            return allChecked ? "Victory, every check done" : "Victory, not released";
        }
        if (by != null) return by.equals("admin") ? "Released (admin), goal not reached" : "Released (!release), goal not reached";
        if (allChecked) return "Every check done (or released while you were away), goal not reached";
        return "In progress";
    }

    private String playerAlias(int slot) {
        if (slot == 0) return "Server";
        try {
            io.github.archipelagomw.parts.NetworkPlayer p = getRoomInfo().getPlayer(getTeam(), slot);
            if (p != null && p.alias != null) return p.alias;
        } catch (RuntimeException ignored) { }
        return "Player " + slot;
    }

    private String gameOf(int slot) {
        io.github.archipelagomw.parts.NetworkSlot s = getSlotInfo() == null ? null : getSlotInfo().get(slot);
        return s == null ? getGame() : s.game;
    }

    private static APConsole.Part part(String text, int color) { return new APConsole.Part(text, color); }

    void printReceived() {
        List<io.github.archipelagomw.parts.NetworkItem> items = new ArrayList<>(getItemManager().getReceivedItems());
        APConsole.add(items.size() + " received items, sorted by time:");
        for (io.github.archipelagomw.parts.NetworkItem i : items) {
            String from = i.locationID > 0 ? getDataPackage().getLocation(i.locationID, gameOf(i.playerID)) : "the server";
            APConsole.add(List.of(
                    part(String.valueOf(getDataPackage().getItem(i.itemID, getGame())), APConsole.itemColor(i.flags)),
                    part(" from ", APConsole.WHITE), part(String.valueOf(from), APConsole.GREEN),
                    part(" by ", APConsole.WHITE),
                    part(playerAlias(i.playerID), i.playerID == getSlot() ? APConsole.MAGENTA : APConsole.YELLOW)));
        }
    }

    void printMissing(String filter) {
        String wanted = filter.toLowerCase(Locale.ROOT);
        List<String> names = new ArrayList<>();
        for (long id : new ArrayList<>(getLocationManager().getMissingLocations())) {
            String name = getDataPackage().getLocation(id, getGame());
            if (name != null && name.toLowerCase(Locale.ROOT).contains(wanted)) names.add(name);
        }
        Collections.sort(names);
        for (String n : names) APConsole.add(List.of(part("Missing: ", APConsole.WHITE), part(n, APConsole.GREEN)));
        APConsole.add(names.isEmpty() ? "No missing location checks found."
                : "Found " + names.size() + " missing location checks.");
    }

    void printNames(boolean items) {
        io.github.archipelagomw.parts.Game g = getDataPackage().getGame(getGame());
        List<String> names = new ArrayList<>((items ? g.itemNameToId : g.locationNameToId).keySet());
        Collections.sort(names);
        for (String n : names) APConsole.add(n, items ? APConsole.CYAN : APConsole.GREEN);
        APConsole.add(names.size() + (items ? " item names." : " location names."));
    }

    void setReady(boolean ready) {
        setGameState(ready ? ClientStatus.CLIENT_READY : ClientStatus.CLIENT_UNKNOWN);
    }

    private static void statusLine(String label, String value) {
        APConsole.add(List.of(part(label + ": ", APConsole.YELLOW), part(value, APConsole.WHITE)));
    }

    void printStatus() {
        int done = getLocationManager().getCheckedLocations().size();
        int all  = done + getLocationManager().getMissingLocations().size();
        statusLine("Slot", (offline ? getMyName() : playerAlias(getSlot())) + " (seed " + seedName + ")");
        if (offline) statusLine("Connection", "offline, " + unsent.size() + (unsent.size() == 1 ? " check" : " checks")
                + " waiting to be sent (/reconnect)");
        statusLine("Game", gameStateText(all > 0 && done == all));
        if (sd.enable_kill_goal == 1) {
            statusLine("Kill goal", currentKillCount + " / " + sd.kill_goal + " zombies"
                    + (currentKillCount >= sd.kill_goal ? " - done" : ""));
        }
        if (sd.enable_skill_goal == 1) {
            statusLine("Skill goal", getCompletedSkillsCount() + " / " + sd.required_completed_skills + " skills completed"
                    + (getCompletedSkillsCount() >= sd.required_completed_skills ? " - done" : ""));
        }
        statusLine("Checks", done + " / " + all + (all > 0 ? " (" + done * 100 / all + "%)" : ""));
        statusLine("Items received", String.valueOf(lastReceivedItemIndex));
        int media = sd.media_milestone_count > 0 ? sd.media_milestone_count : sd.vhs_milestone_count;
        statusLine("Media", Math.min(save.watchedVhs.size(), media) + " / " + media);
        statusLine("Magazine items", save.receivedMagazines.size() + " / " + MAG_INDEX.size());
        int tiers = 0;
        for (int t : save.recipeTiers.values()) tiers += t;
        statusLine("Recipe tiers", tiers + " received in " + save.recipeTiers.size() + " categories");
        if (APConsume.status() != null) statusLine("Extreme mode", APConsume.status());
        statusLine("DeathLink", deathLinkEnabled ? "on" : "off");
        for (String skill : new TreeSet<>(Arrays.asList(SKILLS))) {
            double xp  = currentXpTotals.getOrDefault(skill, 0.0);
            int checks = save.checkedSkills.getOrDefault(skill, 0);
            int level  = save.progressiveSkills.getOrDefault(skill, 0);
            double mult = getXpMultiplier(skill);
            if (xp <= 0 && checks == 0 && level == 0 && mult == 1.0) continue;
            String next = checks < sd.checks_per_skill
                    ? ", " + (long) xp + " / " + calculateXpForLevel(checks + 1) + " XP" : "";
            statusLine("  " + skill, "checks " + checks + " / " + sd.checks_per_skill + next + ", levels received " + level
                    + (mult != 1.0 ? ", x" + formatMultiplier(mult) : ""));
        }
    }

    private synchronized void updateKills(String uid, int count) {
        if (count < lastReportedKills) {
            // A new character starts at 0 kills
            save.killBase += lastReportedKills;
        }
        lastReportedKills = count;
        save.lastKills    = count;
        int total = save.killBase + count;
        boolean changed = total != currentKillCount;
        currentKillCount = total;
        if (changed) {
            APLog.debug("[APClient] Kills: " + total + (sd.enable_kill_goal == 1 ? " / " + sd.kill_goal : ""));
            scheduleSave();
        }
        checkKillMilestones();
    }

    public synchronized void debugSetKills(int total) {
        save.killBase = Math.max(0, total - lastReportedKills);
        updateKills("debug", lastReportedKills);
    }

    private void checkKillMilestones() {
        if (sd.enable_kill_goal != 1 || sd.kill_goal <= 0) return;

        double progressPct     = (currentKillCount / (double) sd.kill_goal) * 100.0;
        int    milestonesCount = (int)(progressPct / sd.milestone_interval);

        Set<Long> missing = getLocationManager().getMissingLocations();
        List<Long> newChecks = new ArrayList<>();

        for (int i = 1; i <= milestonesCount; i++) {
            int locId = LOCATION_BASE + i;
            if (save.checkedMilestones.add(locId) && missing.contains((long) locId)) {
                newChecks.add((long) locId);
            }
        }

        if (!newChecks.isEmpty()) {
            sendChecks(newChecks);
            APLog.log("[APClient] Kill milestones sent: " + newChecks);
            scheduleSave();
        }

        checkVictory();
    }

    private double[] multiplierTable() {
        double[] t = sd.xp_multipliers;
        if (t == null || t.length == 0) return new double[] {3, 5, 8, 12, 16};
        if (t.length > 10) t = java.util.Arrays.copyOf(t, 10);
        double[] clean = new double[t.length];
        for (int i = 0; i < t.length; i++) clean[i] = (t[i] >= 1.0 && !Double.isNaN(t[i])) ? t[i] : 1.0;
        return clean;
    }

    private static String formatMultiplier(double m) {
        return m == Math.rint(m) ? String.valueOf((long) m) : String.valueOf(m);
    }

    public double getXpMultiplier(String perk) {
        int tier = save.xpMultiplierTiers.getOrDefault(perk, 0);
        if (tier <= 0) return 1.0;
        double[] table = multiplierTable();
        return table[Math.min(tier, table.length) - 1];
    }

    java.util.Set<String> unlockedKinds() { return java.util.Set.copyOf(save.unlockedKinds); }

    void debugUnlock(String kind) {
        if (!save.unlockedKinds.remove(kind)) save.unlockedKinds.add(kind);
        scheduleSave();
    }

    int recipeTier(String category) {
        return save.recipeTiers == null ? 0 : save.recipeTiers.getOrDefault(category, 0);
    }

    public String debugSetRecipeTier(String category, int tier) {
        tier = Math.max(0, Math.min(tier, APRecipes.TIERS));
        save.recipeTiers.put(category, tier);
        scheduleSave();
        APActions.queueRecipeTier(category, tier);
        return category + ": recipe tier " + tier + "/" + APRecipes.TIERS + " (queued)";
    }

    public String debugSetMultiplierTier(String skill, int tier) {
        String perk = PerkNames.canonical(skill);
        int max = multiplierTable().length;
        tier = Math.max(0, Math.min(tier, max));
        save.xpMultiplierTiers.put(perk, tier);
        scheduleSave();
        return perk + ": tier " + tier + "/" + max + " -> x" + formatMultiplier(getXpMultiplier(perk));
    }

    private synchronized void updateXp(String uid, String perk, double xpAmount) {
        double mult = getXpMultiplier(perk);
        double gained = xpAmount;
        xpAmount = xpAmount * mult;
        save.xpByUid.computeIfAbsent(uid, k -> new ConcurrentHashMap<>())
                .merge(perk, xpAmount, Double::sum);

        double total = save.xpByUid.values().stream()
                .mapToDouble(m -> m.getOrDefault(perk, 0.0))
                .sum();
        currentXpTotals.put(perk, total);

        APLog.debug("[APClient] XP in " + perk + ": +" + gained
                + (mult != 1.0 ? " x" + formatMultiplier(mult) + " = " + xpAmount : "")
                + " (total=" + total + ")");
        if (GIVE_BACK_XP) APActions.queueXp(perk, (float) xpAmount);
        scheduleSave();
        checkSkillMilestones(perk);
    }

    private void checkSkillMilestones(String perk) {
        int skillIdx = indexOf(SKILLS, perk);
        if (skillIdx < 0) return;

        double currentXp = currentXpTotals.getOrDefault(perk, 0.0);
        int currentLevel = save.checkedSkills.getOrDefault(perk, 0);

        Set<Long> missing = getLocationManager().getMissingLocations();
        List<Long> newChecks = new ArrayList<>();
        boolean levelsChanged = false;

        for (int level = currentLevel + 1; level <= sd.checks_per_skill; level++) {
            if (currentXp >= calculateXpForLevel(level)) {
                long locId = SKILL_LOCATION_BASE + (long)(skillIdx * 1000) + level;
                save.checkedSkills.put(perk, level);
                levelsChanged = true;
                if (missing.contains(locId)) newChecks.add(locId);
                APLog.log("[APClient] Skill milestone: " + perk
                        + " L" + level + " (" + currentXp + " XP)");
            } else {
                break;
            }
        }

        if (!newChecks.isEmpty()) sendChecks(newChecks);
        if (levelsChanged) scheduleSave();

        checkVictory();
    }

    private void recheckSkillMilestones() {
        for (String perk : new ArrayList<>(currentXpTotals.keySet())) checkSkillMilestones(perk);
    }

    private void checkVictory() {
        if (victorySent.get() || offline || !isConnected()) return;

        boolean killsMet  = sd.enable_kill_goal  != 1 || currentKillCount >= sd.kill_goal;
        boolean skillsMet = sd.enable_skill_goal != 1 || getCompletedSkillsCount() >= sd.required_completed_skills;

        if (killsMet && skillsMet) {
            victorySent.set(true);
            setGameState(ClientStatus.CLIENT_GOAL);
            APEvents.fireVictory();
            APLog.log("[APClient] Victory sent!");
        }
    }

    public String   getSeedName()  { return seedName; }
    public SlotData getSlotData()  { return sd; }
    public int      getKillCount() { return currentKillCount; }
    public int      getLastReceivedItemIndex() { return lastReceivedItemIndex; }

    public int getCompletedSkillsCount() {
        return (int) save.checkedSkills.values().stream()
                .filter(l -> l >= sd.checks_per_skill).count();
    }

    public String getReceivedTraits() {
        if (save.receivedTraits == null || save.receivedTraits.isEmpty()) return "";
        return String.join(";", save.receivedTraits);
    }

    public String getReceivedMagazines() {
        if (save.receivedMagazines == null || save.receivedMagazines.isEmpty()) return "";
        return String.join(";", save.receivedMagazines);
    }

    public APSave.SaveData saveData() { return save; }
    public SlotData slotData() { return sd; }
    public void saveSoon() { scheduleSave(); }
    public boolean isSaveLoaded() { return saveLoaded; }
    public int getElecShutModif()  { return APUtilities.worldShutDay("elec"); }
    public int getWaterShutModif() { return APUtilities.worldShutDay("water"); }

    public void replayReceivedItems() {
        int queued = 0;
        APActions.queueStartingRecipes();
        queued++;
        if (save.receivedTraits != null) {
            for (String entry : save.receivedTraits) {
                if (entry.startsWith("trait:")) {
                    APActions.queueTrait(entry.substring(6), false);
                    queued++;
                } else if (entry.startsWith("trap:")) {
                    APActions.queueTrait(entry.substring(5), false);
                    queued++;
                }
            }
        }
        if (save.receivedMagazines != null) {
            for (String mag : save.receivedMagazines) {
                APActions.queueRecipe(mag);
                queued++;
            }
        }
        if (save.recipeTiers != null) {
            for (Map.Entry<String, Integer> entry : save.recipeTiers.entrySet()) {
                if (entry.getValue() > 0) {
                    APActions.queueRecipeTier(entry.getKey(), entry.getValue());
                    queued++;
                }
            }
        }
        if (save.progressiveSkills != null) {
            for (Map.Entry<String, Integer> entry : save.progressiveSkills.entrySet()) {
                if (entry.getValue() > 0) {
                    APEvents.fireItemReceived("AP_PROGRESSIVE_SKILL_" + entry.getKey() + "_" + entry.getValue());
                    queued++;
                }
            }
        }
        APLog.debug("[APClient] Replay queued: " + queued + " entries.");
    }

    public int calculateXpForLevel(int level) {
        if (level <= 0) return 0;
        return switch (sd.xp_progression) {
            case 0 -> (int)((sd.max_xp_required / (double) sd.checks_per_skill) * level);
            case 1 -> (int)(sd.max_xp_required * Math.pow(level / (double) sd.checks_per_skill, 2));
            default -> {
                int[] t = {0, 75, 225, 525, 1275, 2775, 5775, 10275, 16275, 23775, 32775};
                yield level <= 10 ? t[level] : t[10];
            }
        };
    }

    private static int indexOf(String[] arr, String val) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(val)) return i;
        return -1;
    }
}
