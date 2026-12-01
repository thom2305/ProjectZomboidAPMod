package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "zombie.Lua.LuaManager", methodName = "LoadDirBase")
public class Patch_LuaManager {
    @Patch.OnEnter
    public static void enter() {
        APBridge.register();
    }
}
