package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "org.lwjglx.input.Mouse", methodName = "isButtonDown")
public class Patch_OverlayButtonPoll {
    @Patch.OnEnter(skipOn = true)
    public static boolean enter(@Patch.Argument(0) int button) {
        return APOverlay.hideButton(button);
    }
}
