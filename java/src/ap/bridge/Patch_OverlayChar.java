package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "org.lwjglx.input.Keyboard", methodName = "addCharEvent")
public class Patch_OverlayChar {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) char c) {
        return APOverlay.onChar(c);
    }
}
