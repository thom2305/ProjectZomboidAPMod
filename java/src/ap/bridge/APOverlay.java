package ap.bridge;

import org.lwjglx.input.KeyCodes;

public final class APOverlay {
    private APOverlay() {}

    private static volatile boolean open   = false;
    private static volatile boolean hidden = false;
    private static volatile String  failed = null;
    private static APOverlayWindow  window = null;
    private static boolean drawing = false;

    private static volatile boolean wantKeyboard = false;
    private static volatile boolean wantMouse    = false;

    // Presses taken by the window stay hidden from the game until released
    private static final boolean[] heldKeys    = new boolean[512];
    private static final boolean[] heldButtons = new boolean[8];

    static volatile boolean sawSwap, sawKey, sawChar, sawKeyPoll, sawButton, sawButtonPoll, sawWheel;

    private static String problem() {
        if (failed != null) return failed;
        // ImGui has one current context for all threads
        if (zombie.core.Core.isImGui()) {
            return "the game was started with -imgui.";
        }
        if (!sawSwap) return "the drawing patch is not active.";
        if (!sawKeyPoll || !sawButtonPoll) return "the input patches are not active.";
        return null;
    }

    private static volatile boolean wantLua = false;

    static boolean takeLuaRequest() {
        boolean want = wantLua;
        wantLua = false;
        return want;
    }

    static void forgetLuaRequest() { wantLua = false; }

    public static String toggle() {
        String problem = problem();
        if (problem == null) open = !open;
        return problem;
    }

    static void open() {
        String problem = problem();
        if (problem == null) open = true;
        else {
            report(problem);
            wantLua = true;
        }
    }

    private static String reported = null;

    static void report(String problem) {
        if (problem.equals(reported) || failed != null) return;
        reported = problem;
        APLog.log("[AP Overlay] not available: " + problem);
    }

    public static boolean isOpen() { return open; }

    static void close() { open = false; }

    static void setHidden(boolean hide) { hidden = hide; }

    private static boolean shown() { return open && !hidden; }

    static void failForTest() { fail("test", new RuntimeException("apDebugOverlayFail")); }

    private static void fail(String where, Throwable t) {
        failed = where + ": " + t;
        if (open) wantLua = true;
        open = wantKeyboard = wantMouse = false;
        APLog.log("[AP Overlay] switched off, " + failed);
        StackTraceElement[] trace = t.getStackTrace();
        for (int i = 0; i < Math.min(8, trace.length); i++) APLog.log("[AP Overlay]   at " + trace[i]);
    }

    public static void onSwap() {
        sawSwap = true;
        if (!shown() || failed != null) {
            wantKeyboard = wantMouse = drawing = false;
            return;
        }
        try {
            if (window == null) {
                window = new APOverlayWindow();
                APLog.debug("[AP Overlay] ImGui " + window.version() + " started.");
            }
            if (!drawing) window.forgetInput();
            drawing = true;
            window.frame();
            wantKeyboard = shown() && window.wantsKeyboard();
            wantMouse    = shown() && window.wantsMouse();
        } catch (Throwable t) {
            fail("drawing", t);
        }
    }

    private static boolean active() { return shown() && window != null; }

    public static boolean onKey(int key, int action) {
        sawKey = true;
        if (key < 0 || key >= heldKeys.length) return active() && wantKeyboard;
        if (active()) {
            try { window.key(key, action != 0); } catch (Throwable t) { fail("key input", t); }
        }
        if (action == 0) {
            boolean hidden = heldKeys[key];
            heldKeys[key] = false;
            return hidden;
        }
        if (active() && wantKeyboard) heldKeys[key] = true;
        return heldKeys[key];
    }

    public static boolean onChar(char c) {
        sawChar = true;
        if (!active() || !wantKeyboard) return false;
        try {
            window.character(c);
        } catch (Throwable t) {
            fail("text input", t);
            return false;
        }
        return true;
    }

    public static boolean hideKey(int gameKey) {
        sawKeyPoll = true;
        if (wantKeyboard) return true;
        int key = KeyCodes.toGlfwKey(gameKey);
        return key >= 0 && key < heldKeys.length && heldKeys[key];
    }

    public static boolean onButton(int button, boolean down) {
        sawButton = true;
        if (button < 0 || button >= heldButtons.length) return false;
        if (active()) window.button(button, down);
        if (!down) {
            boolean hidden = heldButtons[button];
            heldButtons[button] = false;
            return hidden;
        }
        if (active() && wantMouse) heldButtons[button] = true;
        return heldButtons[button];
    }

    public static boolean hideButton(int button) {
        sawButtonPoll = true;
        return button >= 0 && button < heldButtons.length && heldButtons[button];
    }

    public static boolean onWheel(double dx, double dy) {
        sawWheel = true;
        if (!active() || !wantMouse) return false;
        window.wheel(dx, dy);
        return true;
    }
}
