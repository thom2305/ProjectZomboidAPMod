package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "org.lwjglx.input.Keyboard", methodName = "isKeyDown")
public class Patch_OverlayKeyPoll {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) int key) {
        return APOverlay.hideKey(key);
    }
}
