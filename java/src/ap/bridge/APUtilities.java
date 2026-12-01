package ap.bridge;

import zombie.SandboxOptions;
import zombie.characters.IsoPlayer;
import zombie.iso.IsoWorld;
import zombie.world.moddata.GlobalModData;
import se.krka.kahlua.vm.KahluaTable;

public final class APUtilities {
    public static final int MODE_PERMANENT_RESTORE = 0;
    public static final int MODE_PERMANENT_LOSS    = 1;
    public static final int MODE_ALL_TIMED         = 2;

    private static final int OFF = 0, ON = 1, DEFAULT = 2;

    private static final int[] lastState = {-1, -1};

    private static final String WORLD_TABLE = "APUtilityBase";

    private static int idx(String key) { return key.equals("water") ? 0 : 1; }
    private static String label(String key) { return key.equals("water") ? "Water" : "Electricity"; }

    private APUtilities() {}

    private static int sandboxDay(boolean water) {
        SandboxOptions so = SandboxOptions.getInstance();
        return water ? so.getWaterShutModifier() : so.getElecShutModifier();
    }

    private static KahluaTable worldTable() {
        KahluaTable t = GlobalModData.instance.getOrCreate(WORLD_TABLE);
        if (t.rawget("id") == null) {
            if (t.rawget("water") != null || t.rawget("elec") != null) t.rawset("legacy", Boolean.TRUE);
            t.rawset("id", java.util.UUID.randomUUID().toString());
        }
        return t;
    }

    private static void checkWorld(APClient c) {
        KahluaTable t = worldTable();
        String id = String.valueOf(t.rawget("id"));
        APSave.SaveData s = c.saveData();
        if (id.equals(s.utilityWorld)) return;
        boolean sameWorld = s.utilityWorld == null && t.rawget("legacy") != null;
        boolean ended = false;
        if (!sameWorld) {
            for (APSave.UtilityState u : s.utilities.values()) {
                ended |= u.restoredUntil > 0 || u.outageUntil > 0;
                u.restoredUntil = 0;
                u.outageUntil = 0;
            }
        }
        s.utilityWorld = id;
        c.saveSoon();
        if (ended) APLog.log("[APUtilities] Different world: timed water/electricity effects are over, permanent ones are kept.");
    }

    // Captured once per world, outages overwrite the sandbox option
    public static int worldShutDay(String key) {
        KahluaTable t = worldTable();
        Object v = t.rawget(key);
        if (v instanceof Number n) return n.intValue();
        int day = sandboxDay(key.equals("water"));
        t.rawset(key, Double.valueOf(day));
        APLog.debug("[APUtilities] " + label(key) + ": this world's own shutoff day is " + day + " (captured).");
        return day;
    }

    public static void refresh(String key) {
        APClient c = APBridge.getClient();
        if (!ready(c)) return;
        lastState[idx(key)] = -1;
        apply(c, key, false);
    }

    private static boolean ready(APClient c) {
        return c != null && c.isSaveLoaded() && IsoWorld.instance != null && IsoPlayer.players[0] != null;
    }

    public static void onItem(String key, boolean restore) {
        APClient c = APBridge.getClient();
        if (c == null) return;
        checkWorld(c);
        APSave.UtilityState u = c.saveData().utilities.computeIfAbsent(key, k -> new APSave.UtilityState());
        APClient.SlotData sd = c.slotData();
        double now = IsoWorld.instance.getWorldAgeDays();
        int mode = sd.utility_mode;
        boolean water = key.equals("water");
        double days = restore ? (water ? sd.water_restore_days : sd.elec_restore_days)
                              : (water ? sd.water_outage_days  : sd.elec_outage_days);
        String msg;

        if (restore) {
            switch (mode) {
                case MODE_PERMANENT_RESTORE -> {
                    u.permanentRestore = true;
                    msg = label(key) + " restored for good.";
                }
                case MODE_PERMANENT_LOSS -> {
                    u.restoredUntil = Math.max(u.restoredUntil, now) + days;
                    msg = label(key) + " restored for " + fmt(days) + " more days.";
                }
                default -> {
                    if (u.outageUntil > now) {
                        msg = label(key) + " restore lost: an outage is running!";
                    } else {
                        u.restoredUntil = Math.max(u.restoredUntil, now) + days;
                        msg = label(key) + " restored for " + fmt(days) + " more days.";
                    }
                }
            }
        } else {
            switch (mode) {
                case MODE_PERMANENT_RESTORE -> {
                    u.outageUntil = Math.max(u.outageUntil, now) + days;
                    msg = label(key) + " cut for " + fmt(days) + " more days!";
                }
                case MODE_PERMANENT_LOSS -> {
                    u.permanentLoss = true;
                    u.restoredUntil = 0;
                    msg = label(key) + " is gone for good!";
                }
                default -> {
                    u.outageUntil = Math.max(u.outageUntil, now) + days;
                    u.restoredUntil = 0;
                    msg = label(key) + " cut for " + fmt(days) + " more days!";
                }
            }
        }
        c.saveSoon();
        APLog.log("[APUtilities] " + msg);
        APEvents.fireItemReceived("AP_UTILMSG_" + msg);
        apply(c, key, true);
    }

    public static void tick() {
        APClient c = APBridge.getClient();
        if (!ready(c) || !c.isActive()) return;
        apply(c, "water", false);
        apply(c, "elec", false);
    }

    private static int desired(APSave.UtilityState u, double now, int mode) {
        switch (mode) {
            case MODE_PERMANENT_RESTORE:
                if (u.outageUntil > now) return OFF;
                return u.permanentRestore ? ON : DEFAULT;
            case MODE_PERMANENT_LOSS:
                if (u.restoredUntil > now) return ON;
                return u.permanentLoss ? OFF : DEFAULT;
            default:
                if (u.outageUntil > now) return OFF;
                return u.restoredUntil > now ? ON : DEFAULT;
        }
    }

    private static void apply(APClient c, String key, boolean announce) {
        checkWorld(c);
        APSave.UtilityState u = c.saveData().utilities.get(key);
        if (u == null) u = new APSave.UtilityState();
        double nowD = IsoWorld.instance.getWorldAgeDays();
        int today = (int) nowD;
        int state = desired(u, nowD, c.slotData().utility_mode);
        boolean water = key.equals("water");
        int vanilla = water ? c.getWaterShutModif() : c.getElecShutModif();

        long value = switch (state) {
            case OFF -> -1;
            case ON  -> today + 2;
            default  -> vanilla;
        };
        int i = idx(key);
        if (lastState[i] == state && sandboxDay(water) == value) return;

        if (water) SandboxOptions.getInstance().waterShutModifier.setValue((int) value);
        else       SandboxOptions.getInstance().elecShutModifier.setValue((int) value);

        if (!water) {
            boolean powered = state == ON || (state == DEFAULT && vanilla >= 0 && today < vanilla);
            try { IsoWorld.instance.setHydroPowerOn(powered); } catch (Throwable t) {
                APLog.log("[APUtilities] setHydroPowerOn failed: " + t);
            }
        }

        boolean stateChanged = lastState[i] != state;
        boolean first = lastState[i] == -1;
        lastState[i] = state;
        if (stateChanged && !first && !announce) {
            String m = switch (state) {
                case OFF -> label(key) + " is cut.";
                case ON  -> label(key) + " is on.";
                default  -> label(key) + " is back on the normal schedule.";
            };
            APLog.log("[APUtilities] " + m);
            APEvents.fireItemReceived("AP_UTILMSG_" + m);
        }
    }

    public static String status() {
        APClient c = APBridge.getClient();
        if (c == null) return "not connected";
        double now = IsoWorld.instance.getWorldAgeDays();
        StringBuilder sb = new StringBuilder("mode=" + c.slotData().utility_mode + " (0 perm restore, 1 perm loss, 2 all timed) day=" + fmt(now) + "\n");
        for (String key : new String[] {"water", "elec"}) {
            APSave.UtilityState u = c.saveData().utilities.getOrDefault(key, new APSave.UtilityState());
            int st = desired(u, now, c.slotData().utility_mode);
            sb.append(label(key)).append(": ").append(st == OFF ? "OFF" : st == ON ? "ON" : "normal schedule")
              .append(" | permRestore=").append(u.permanentRestore)
              .append(" permLoss=").append(u.permanentLoss)
              .append(" restoreLeft=").append(fmt(Math.max(0, u.restoredUntil - now)))
              .append(" outageLeft=").append(fmt(Math.max(0, u.outageUntil - now)))
              .append(" | vanilla shut day=").append(key.equals("water") ? c.getWaterShutModif() : c.getElecShutModif())
              .append('\n');
        }
        return sb.toString();
    }

    public static String shortStatus() {
        APClient c = APBridge.getClient();
        if (c == null) return "Not connected.";
        double now = IsoWorld.instance.getWorldAgeDays();
        StringBuilder sb = new StringBuilder();
        for (String key : new String[] {"water", "elec"}) {
            APSave.UtilityState u = c.saveData().utilities.getOrDefault(key, new APSave.UtilityState());
            int st = desired(u, now, c.slotData().utility_mode);
            double left = (st == OFF ? u.outageUntil : st == ON ? u.restoredUntil : 0) - now;
            sb.append(sb.length() == 0 ? "" : "\n").append(label(key)).append(": ")
              .append(st == OFF ? "cut by a trap" : st == ON ? "kept on by an item" : "normal schedule (shutoff day "
                      + (key.equals("water") ? c.getWaterShutModif() : c.getElecShutModif()) + ")")
              .append(st != OFF && st != ON ? "" : left > 0 ? ", " + fmt(left) + " days left" : ", permanently");
        }
        return sb.toString();
    }

    private static String fmt(double d) {
        return d == Math.floor(d) ? String.valueOf((long) d) : String.format(java.util.Locale.ROOT, "%.1f", d);
    }
}
