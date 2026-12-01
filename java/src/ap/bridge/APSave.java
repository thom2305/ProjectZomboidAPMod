package ap.bridge;

import com.google.gson.Gson;
import io.github.archipelagomw.events.ArchipelagoEventListener;
import io.github.archipelagomw.events.RetrievedEvent;
import io.github.archipelagomw.network.client.SetPacket;
import zombie.iso.IsoWorld;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class APSave {
    public static class UtilityState {
        public boolean permanentRestore = false;
        public boolean permanentLoss    = false;
        public double  restoredUntil    = 0;
        public double  outageUntil      = 0;
    }

    public static class SaveData {
        public Map<String, Map<String, Double>>  xpByUid               = new ConcurrentHashMap<>();
        public Set<Integer>                      checkedMilestones     = ConcurrentHashMap.newKeySet();
        public Map<String, Integer>              checkedSkills         = new ConcurrentHashMap<>();
        public Map<String, Integer>              progressiveSkills     = new ConcurrentHashMap<>();
        public Map<String, Integer>              progressiveBooks      = new ConcurrentHashMap<>();
        public Map<String, Integer>              xpMultiplierTiers     = new ConcurrentHashMap<>();
        public Map<String, Integer>              recipeTiers           = new ConcurrentHashMap<>();
        public Map<String, UtilityState>         utilities             = new ConcurrentHashMap<>();
        public String                            utilityWorld          = null;
        public int                               lastReceivedItemIndex = 0;
        public Set<String>                       watchedVhs            = ConcurrentHashMap.newKeySet();
        public Set<String>                       receivedTraits        = ConcurrentHashMap.newKeySet();
        public Set<String>                       receivedMagazines     = ConcurrentHashMap.newKeySet();
        public Set<String>                       unlockedKinds         = ConcurrentHashMap.newKeySet();
        public int                               elecshutmodif         = 0;
        public int                               watershutmodif        = 0;
        public float                             worldagedays          = 0;
        public int                               killBase              = 0;
        public int                               lastKills             = 0;

        public String                            releasedBy            = null;

        public SaveData() {}

        // Gson puts its own collections in the fields
        void makeThreadSafe() {
            Map<String, Map<String, Double>> xp = new ConcurrentHashMap<>();
            if (xpByUid != null) xpByUid.forEach((uid, m) -> { if (uid != null) xp.put(uid, copy(m)); });
            xpByUid           = xp;
            checkedSkills     = copy(checkedSkills);
            progressiveSkills = copy(progressiveSkills);
            progressiveBooks  = copy(progressiveBooks);
            xpMultiplierTiers = copy(xpMultiplierTiers);
            recipeTiers       = copy(recipeTiers);
            utilities         = copy(utilities);
            checkedMilestones = copy(checkedMilestones);
            watchedVhs        = copy(watchedVhs);
            receivedTraits    = copy(receivedTraits);
            receivedMagazines = copy(receivedMagazines);
            unlockedKinds     = copy(unlockedKinds);
        }

        private static <K, V> Map<K, V> copy(Map<K, V> from) {
            Map<K, V> to = new ConcurrentHashMap<>();
            if (from != null) from.forEach((k, v) -> { if (k != null && v != null) to.put(k, v); });
            return to;
        }

        private static <T> Set<T> copy(Set<T> from) {
            Set<T> to = ConcurrentHashMap.newKeySet();
            if (from != null) for (T v : from) if (v != null) to.add(v);
            return to;
        }
    }

    private final APClient         client;
    private final String           storageKey;
    private       Consumer<SaveData> onLoaded;

    public APSave(APClient client, String slotName) {
        this.client     = client;
        this.storageKey = "ProjectZomboid_" + slotName + "_save";
        client.getEventManager().registerListener(this);
    }

    public void load(Consumer<SaveData> onLoaded) {
        this.onLoaded = onLoaded;
        try {
            client.dataStorageGet(java.util.List.of(storageKey));
            APLog.debug("[APSave] Requested save data (key=" + storageKey + ")");
        } catch (Exception e) {
            APLog.log("[APSave] dataStorageGet failed: " + e.getMessage() + " — starting fresh.");
            Consumer<SaveData> cb = onLoaded;
            this.onLoaded = null;
            cb.accept(new SaveData());
        }
    }

    public boolean save(SaveData data) {
        String json = new Gson().toJson(data);
        SetPacket pkt = new SetPacket(storageKey, "{}");
        pkt.addDataStorageOperation(SetPacket.Operation.REPLACE, json);
        io.github.archipelagomw.APResult.ResultCode code = client.dataStorageSet(pkt).getCode();
        if (code != io.github.archipelagomw.APResult.ResultCode.SUCCESS) {
            APLog.log("[APSave] NOT saved: " + code);
            return false;
        }
        APLog.debug("[APSave] Saved " + data.xpByUid.size() + " UIDs, "
                + data.checkedMilestones.size() + " milestones, "
                + data.checkedSkills.size() + " skills.");
        return true;
    }

    @ArchipelagoEventListener
    public void onRetrieved(RetrievedEvent event) {
        if (onLoaded == null) return;
        if (!event.containsKey(storageKey)) return;

        SaveData data = new SaveData();
        try {
            Object raw = event.getObject(storageKey);
            String json = raw instanceof String ? (String) raw : new Gson().toJson(raw);
            if (json != null && !json.isEmpty() && !json.equals("{}") && !json.equals("null")) {
                data = new Gson().fromJson(json, SaveData.class);
                if (data == null) data = new SaveData();
                data.makeThreadSafe();
                if (data.worldagedays       == 0) data.worldagedays          = IsoWorld.instance.getWorldAgeDays();
                APLog.debug("[APSave] Loaded: " + data.xpByUid.size() + " UIDs, "
                        + data.checkedMilestones.size() + " milestones, "
                        + data.checkedSkills.size() + " skills.");
            } else {
                APLog.debug("[APSave] No existing save data, starting fresh.");
            }
        } catch (Exception e) {
            APLog.log("[APSave] Failed to parse save data: " + e.getMessage());
        }

        Consumer<SaveData> cb = onLoaded;
        onLoaded = null;
        cb.accept(data);
    }
}
