package ap.bridge;

import me.zed_0xff.zombie_buddy.Patch;

@Patch(className = "org.lwjglx.opengl.Display", methodName = "swapBuffers")
public class Patch_OverlaySwap {
    @Patch.OnEnter
    public static void enter() {
        APOverlay.onSwap();
    }
}
