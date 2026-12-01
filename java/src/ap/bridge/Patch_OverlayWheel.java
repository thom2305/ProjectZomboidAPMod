package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "org.lwjglx.input.Mouse", methodName = "setDWheel")
public class Patch_OverlayWheel {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) double dx, @Patch.Argument(1) double dy) {
        return APOverlay.onWheel(dx, dy);
    }
}
