package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "org.lwjglx.input.Keyboard", methodName = "addKeyEvent")
public class Patch_OverlayKey {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) int key, @Patch.Argument(1) int action) {
        return APOverlay.onKey(key, action);
    }
}
