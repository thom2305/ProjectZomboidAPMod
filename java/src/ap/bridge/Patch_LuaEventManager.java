package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.Lua.LuaEventManager", methodName = "register")
public class Patch_LuaEventManager {
    @Patch.OnExit
    public static void exit() {
        APBridge.register();
    }
}
