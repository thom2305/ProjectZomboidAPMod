package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "org.lwjglx.input.Mouse", methodName = "addButtonEvent")
public class Patch_OverlayButton {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) int button, @Patch.Argument(1) boolean down) {
        return APOverlay.onButton(button, down);
    }
}
