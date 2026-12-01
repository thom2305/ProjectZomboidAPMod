package ap.bridge;

import zombie.Lua.LuaEventManager;

public class APEvents {
    public static final String CONNECTED          = "OnApConnected";
    public static final String OFFLINE            = "OnApOffline";
    public static final String DISCONNECTED       = "OnApDisconnected";
    public static final String CONNECTION_REFUSED = "OnApConnectionRefused";
    public static final String ITEM_RECEIVED      = "OnApItemReceived";
    public static final String VICTORY            = "OnApVictory";
    public static final String LITERATURE_READ    = "OnApLiteratureRead";

    public static void register() {
        LuaEventManager.AddEvent(CONNECTED);
        LuaEventManager.AddEvent(OFFLINE);
        LuaEventManager.AddEvent(DISCONNECTED);
        LuaEventManager.AddEvent(CONNECTION_REFUSED);
        LuaEventManager.AddEvent(ITEM_RECEIVED);
        LuaEventManager.AddEvent(VICTORY);
        LuaEventManager.AddEvent(LITERATURE_READ);
    }

    // Kahlua is not thread-safe: Lua is only called on the game thread
    private static void fire(String event, Runnable trigger) {
        APActions.queueLua(() -> {
            try {
                trigger.run();
            } catch (Exception e) {
                APLog.log("[APEvents] Failed to fire " + event + ": " + e.getMessage());
            }
        });
    }

    public static void fireConnected(String seedName, int killGoal, int skillGoal) {
        fire(CONNECTED, () -> LuaEventManager.triggerEvent(CONNECTED, seedName, (double) killGoal, (double) skillGoal));
    }

    public static void fireOffline() {
        fire(OFFLINE, () -> LuaEventManager.triggerEvent(OFFLINE));
    }

    public static void fireDisconnected() {
        fire(DISCONNECTED, () -> LuaEventManager.triggerEvent(DISCONNECTED));
    }

    public static void fireConnectionRefused(String reason) {
        fire(CONNECTION_REFUSED, () -> LuaEventManager.triggerEvent(CONNECTION_REFUSED, reason));
    }

    public static void fireItemReceived(String itemMsg) {
        fire(ITEM_RECEIVED, () -> LuaEventManager.triggerEvent(ITEM_RECEIVED, itemMsg));
    }

    public static void fireVictory() {
        fire(VICTORY, () -> LuaEventManager.triggerEvent(VICTORY));
    }
}
