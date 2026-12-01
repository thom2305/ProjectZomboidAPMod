package ap.bridge;

import imgui.ImDrawData;
import imgui.ImFontConfig;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.ImGuiInputTextCallbackData;
import imgui.callback.ImGuiInputTextCallback;
import imgui.callback.ImStrConsumer;
import imgui.callback.ImStrSupplier;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiInputTextFlags;
import imgui.flag.ImGuiKey;
import imgui.flag.ImGuiTableColumnFlags;
import imgui.flag.ImGuiTableFlags;
import imgui.flag.ImGuiTableRowFlags;
import imgui.gl3.ImGuiImplGl3;
import imgui.type.ImBoolean;
import imgui.type.ImString;
import org.lwjgl.glfw.GLFW;
import org.lwjglx.opengl.Display;
import zombie.ui.TextManager;
import zombie.ui.UIFont;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// A failed ImGui assertion closes the game
final class APOverlayWindow {
    private final long handle = Display.getWindow();
    private final ImGuiImplGl3 gl3 = new ImGuiImplGl3();
    private final int[] winW = new int[1], winH = new int[1], fbW = new int[1], fbH = new int[1];
    private final double[] mouseX = new double[1], mouseY = new double[1];
    private double lastTime = 0;
    private final int fontScale;

    private final boolean[] buttonDown = new boolean[5], buttonPressed = new boolean[5];
    private float wheelX = 0, wheelY = 0;

    private final ImStrSupplier getClipboard;
    private final ImStrConsumer setClipboard;

    APOverlayWindow() {
        ImGui.createContext();
        ImGuiIO io = ImGui.getIO();
        io.setIniFilename(null);
        getClipboard = new ImStrSupplier() {
            @Override public String get() {
                String s = GLFW.glfwGetClipboardString(handle);
                return s == null ? "" : s;
            }
        };
        setClipboard = new ImStrConsumer() {
            @Override public void accept(String s) { GLFW.glfwSetClipboardString(handle, s); }
        };
        io.setGetClipboardTextFn(getClipboard);
        io.setSetClipboardTextFn(setClipboard);

        int[][] keys = {
            {ImGuiKey.Tab, GLFW.GLFW_KEY_TAB}, {ImGuiKey.LeftArrow, GLFW.GLFW_KEY_LEFT},
            {ImGuiKey.RightArrow, GLFW.GLFW_KEY_RIGHT}, {ImGuiKey.UpArrow, GLFW.GLFW_KEY_UP},
            {ImGuiKey.DownArrow, GLFW.GLFW_KEY_DOWN}, {ImGuiKey.PageUp, GLFW.GLFW_KEY_PAGE_UP},
            {ImGuiKey.PageDown, GLFW.GLFW_KEY_PAGE_DOWN}, {ImGuiKey.Home, GLFW.GLFW_KEY_HOME},
            {ImGuiKey.End, GLFW.GLFW_KEY_END}, {ImGuiKey.Insert, GLFW.GLFW_KEY_INSERT},
            {ImGuiKey.Delete, GLFW.GLFW_KEY_DELETE}, {ImGuiKey.Backspace, GLFW.GLFW_KEY_BACKSPACE},
            {ImGuiKey.Space, GLFW.GLFW_KEY_SPACE}, {ImGuiKey.Enter, GLFW.GLFW_KEY_ENTER},
            {ImGuiKey.Escape, GLFW.GLFW_KEY_ESCAPE}, {ImGuiKey.KeyPadEnter, GLFW.GLFW_KEY_KP_ENTER},
            {ImGuiKey.A, GLFW.GLFW_KEY_A}, {ImGuiKey.C, GLFW.GLFW_KEY_C}, {ImGuiKey.V, GLFW.GLFW_KEY_V},
            {ImGuiKey.X, GLFW.GLFW_KEY_X}, {ImGuiKey.Y, GLFW.GLFW_KEY_Y}, {ImGuiKey.Z, GLFW.GLFW_KEY_Z},
        };
        for (int[] k : keys) io.setKeyMap(k[0], k[1]);

        readSizes();
        float scale = winW[0] > 0 ? Math.max(1f, (float) fbW[0] / winW[0]) : 1f;
        float wanted = 13f;
        try {
            wanted = TextManager.instance.getFontHeight(UIFont.Small) / scale;
        } catch (RuntimeException e) {
        }
        ImFontConfig font = new ImFontConfig();
        fontScale = Math.max(1, Math.round(wanted / 13f));
        font.setSizePixels(13f * fontScale);
        try {
            io.getFonts().addFontDefault(font);
        } finally {
            font.destroy();
        }
        ImGui.styleColorsDark();
        gl3.init(GLFW.glfwGetPlatform() == GLFW.GLFW_PLATFORM_COCOA ? "#version 120" : null);
        gl3.updateFontsTexture();
    }

    String version() { return ImGui.getVersion(); }

    boolean wantsKeyboard() { return ImGui.getIO().getWantCaptureKeyboard(); }
    boolean wantsMouse()    { return ImGui.getIO().getWantCaptureMouse(); }

    void key(int key, boolean down) { ImGui.getIO().setKeysDown(key, down); }

    void character(char c) { ImGui.getIO().addInputCharacterUTF16((short) c); }

    void button(int button, boolean down) {
        if (button >= buttonDown.length) return;
        buttonDown[button] = down;
        if (down) buttonPressed[button] = true;
    }

    void forgetInput() {
        for (int k = 0; k < 512; k++) ImGui.getIO().setKeysDown(k, false);
        for (int i = 0; i < buttonDown.length; i++) buttonDown[i] = buttonPressed[i] = false;
        wheelX = wheelY = 0;
    }

    void wheel(double dx, double dy) {
        wheelX += (float) dx;
        wheelY += (float) dy;
    }

    private boolean isDown(int glfwKey) { return GLFW.glfwGetKey(handle, glfwKey) == GLFW.GLFW_PRESS; }

    private void readSizes() {
        GLFW.glfwGetWindowSize(handle, winW, winH);
        GLFW.glfwGetFramebufferSize(handle, fbW, fbH);
    }

    private void updateIo() {
        ImGuiIO io = ImGui.getIO();
        readSizes();
        io.setDisplaySize(winW[0], winH[0]);
        if (winW[0] > 0 && winH[0] > 0) {
            io.setDisplayFramebufferScale((float) fbW[0] / winW[0], (float) fbH[0] / winH[0]);
        }
        double now = GLFW.glfwGetTime();
        io.setDeltaTime(lastTime > 0 && now > lastTime ? (float) (now - lastTime) : 1f / 60f);
        lastTime = now;

        GLFW.glfwGetCursorPos(handle, mouseX, mouseY);
        io.setMousePos((float) mouseX[0], (float) mouseY[0]);
        for (int i = 0; i < buttonDown.length; i++) {
            io.setMouseDown(i, buttonDown[i] || buttonPressed[i]);
            buttonPressed[i] = false;
        }
        io.setMouseWheel(wheelY);
        io.setMouseWheelH(wheelX);
        wheelX = wheelY = 0;
        io.setKeyCtrl(isDown(GLFW.GLFW_KEY_LEFT_CONTROL) || isDown(GLFW.GLFW_KEY_RIGHT_CONTROL));
        io.setKeyShift(isDown(GLFW.GLFW_KEY_LEFT_SHIFT) || isDown(GLFW.GLFW_KEY_RIGHT_SHIFT));
        io.setMouseDrawCursor(io.getWantCaptureMouse()
                && GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR) != GLFW.GLFW_CURSOR_NORMAL);
    }

    void frame() {
        updateIo();
        ImGui.newFrame();
        try {
            draw();
        } finally {
            ImGui.render();
        }
        ImDrawData data = ImGui.getDrawData();
        if (data == null) return;
        try {
            gl3.renderDrawData(data);
        } finally {
            ImGui.freeDrawData(data);
        }
    }

    private final ImBoolean shown = new ImBoolean(true);
    private final ImString host = new ImString(APConsole.host(), 256), slot = new ImString(64), password = new ImString(128);
    private final ImString chat = new ImString(1024);
    private final ImBoolean remember = new ImBoolean(), autoconnect = new ImBoolean();
    private int loginVersion = -1;
    private boolean focusChat = false;

    private static boolean enterPressed() {
        return ImGui.isKeyPressed(ImGui.getKeyIndex(ImGuiKey.Enter)) || ImGui.isKeyPressed(ImGui.getKeyIndex(ImGuiKey.KeyPadEnter));
    }

    private boolean loginBox(String label, ImString value, int flags) {
        ImGui.setNextItemWidth(-90 * fontScale);
        if (ImGui.inputText(label, value, flags)) APConsole.setLogin(host.get(), slot.get(), password.get());
        return ImGui.isItemDeactivated() && enterPressed();
    }

    private void draw() {
        shown.set(true);
        ImGui.setNextWindowPos(80, 80, ImGuiCond.FirstUseEver);
        ImGui.setNextWindowSize(640 * fontScale, 420 * fontScale, ImGuiCond.FirstUseEver);
        ImGui.setNextWindowSizeConstraints(360 * fontScale, 240 * fontScale, 8192, 8192);
        if (ImGui.begin("Archipelago", shown)) {
            drawLogin();
            ImGui.separator();
            if (ImGui.beginTabBar("tabs")) {
                if (ImGui.beginTabItem("Console")) {
                    drawConsole();
                    drawChat();
                    ImGui.endTabItem();
                }
                if (ImGui.beginTabItem("Hints")) {
                    drawHints();
                    ImGui.endTabItem();
                }
                ImGui.endTabBar();
            }
        }
        ImGui.end();
        if (!shown.get()) APOverlay.close();
    }

    private void drawLogin() {
        if (loginVersion != APConsole.loginVersion()) {
            loginVersion = APConsole.loginVersion();
            host.set(APConsole.host());
            slot.set(APConsole.slot());
            password.set(APConsole.password());
        }
        APConsole.State state = APConsole.state();
        if (state == APConsole.State.NOT_CONNECTED) {
            if (!APConsole.host().equals(host.get().strip())) host.set(APConsole.host());
            boolean go = loginBox("Host:Port", host, ImGuiInputTextFlags.None);
            go |= loginBox("Slot name", slot, ImGuiInputTextFlags.None);
            go |= loginBox("Password", password, ImGuiInputTextFlags.Password);
            drawRemember();
            go |= ImGui.button("Connect");
            if (go) {
                APConsole.connect();
                focusChat = true;
            }
            return;
        }
        int color = switch (state) {
            case CONNECTED -> APConsole.GREEN;
            default        -> APConsole.ORANGE;
        };
        ImGui.alignTextToFramePadding();
        text(switch (state) {
            case CONNECTED    -> "Connected";
            case OFFLINE      -> "Offline (" + APConsole.waitingChecks() + (APConsole.waitingChecks() == 1 ? " check" : " checks") + " waiting)";
            default           -> "Connecting...";
        }, color);
        ImGui.sameLine();
        text(APConsole.slot() + " @ " + APConsole.host(), APConsole.GREY);
        ImGui.sameLine();
        if (state == APConsole.State.OFFLINE) {
            if (ImGui.button("Reconnect")) APConsole.reconnect();
            ImGui.sameLine();
        }
        if (ImGui.button(state == APConsole.State.CONNECTING ? "Cancel" : "Disconnect")) APConsole.disconnect();
        drawRemember();
    }

    private void drawRemember() {
        remember.set(APLogin.remember());
        if (ImGui.checkbox("Remember login for this save", remember)) APLogin.setRemember(remember.get());
        ImGui.sameLine();
        autoconnect.set(APLogin.autoconnect());
        ImGui.beginDisabled(!APLogin.remember());
        if (ImGui.checkbox("Autoconnect", autoconnect)) APLogin.setAutoconnect(autoconnect.get());
        ImGui.endDisabled();
    }

    private static void text(String s, int rgb) {
        ImGui.pushStyleColor(ImGuiCol.Text, rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, 255);
        // text() would treat % as a format
        ImGui.textUnformatted(s);
        ImGui.popStyleColor();
    }

    private final List<List<APConsole.Part>> rows = new ArrayList<>();
    private long shownVersion = -1;
    private int  shownWidth   = -1;
    private boolean stickToBottom = true;
    private int menuRow = -1;

    private static String plain(List<APConsole.Part> row) {
        StringBuilder sb = new StringBuilder();
        for (APConsole.Part p : row) sb.append(p.text());
        return sb.toString();
    }

    private void layout(int width) {
        long version = APConsole.version();
        if (version == shownVersion && width == shownWidth) return;
        shownVersion = version;
        shownWidth = width;
        rows.clear();
        for (List<APConsole.Part> line : APConsole.lines()) rows.addAll(wrap(line, width));
    }

    static List<List<APConsole.Part>> wrap(List<APConsole.Part> line, int width) {
        List<List<APConsole.Part>> out = new ArrayList<>();
        String all = plain(line);
        int from = 0;
        do {
            int to = Math.min(all.length(), from + width);
            int next = to;
            if (to < all.length() && all.charAt(to) != ' ') {
                int space = all.lastIndexOf(' ', to - 1);
                if (space > from) { to = space; next = space + 1; }
            } else if (to < all.length()) {
                next = to + 1;
            }
            List<APConsole.Part> row = new ArrayList<>();
            int at = 0;
            for (APConsole.Part p : line) {
                int a = Math.max(from, at), b = Math.min(to, at + p.text().length());
                if (a < b) row.add(new APConsole.Part(p.text().substring(a - at, b - at), p.color()));
                at += p.text().length();
            }
            out.add(row);
            from = next;
        } while (from < all.length());
        return out;
    }

    private void drawConsole() {
        float rowHeight = ImGui.getTextLineHeightWithSpacing();
        if (ImGui.beginChild("console", 0, -ImGui.getFrameHeightWithSpacing())) {
            float charWidth = ImGui.calcTextSize("MMMMMMMMMM").x / 10;
            layout(Math.max(10, (int) (ImGui.getContentRegionAvailX() / charWidth)));
            float top = ImGui.getScrollY();
            int first = Math.max(0, (int) (top / rowHeight));
            int last  = Math.min(rows.size(), first + (int) (ImGui.getWindowHeight() / rowHeight) + 2);
            for (int i = first; i < last; i++) {
                ImGui.setCursorPosY(i * rowHeight);
                List<APConsole.Part> row = rows.get(i);
                for (int k = 0; k < row.size(); k++) {
                    if (k > 0) ImGui.sameLine(0, 0);
                    text(row.get(k).text(), row.get(k).color());
                }
            }
            ImGui.setCursorPosY(rows.size() * rowHeight);
            ImGui.dummy(0, 0);

            if (ImGui.isWindowHovered() && ImGui.isMouseClicked(1)) {
                menuRow = (int) ((ImGui.getMousePosY() - ImGui.getWindowPosY() + top) / rowHeight);
                ImGui.openPopup("consoleMenu");
            }
            if (ImGui.beginPopup("consoleMenu")) {
                if (ImGui.menuItem("Copy this row") && menuRow >= 0 && menuRow < rows.size()) {
                    ImGui.setClipboardText(plain(rows.get(menuRow)));
                }
                if (ImGui.menuItem("Copy everything")) {
                    StringBuilder sb = new StringBuilder();
                    for (List<APConsole.Part> l : APConsole.lines()) sb.append(plain(l)).append('\n');
                    ImGui.setClipboardText(sb.toString());
                }
                ImGui.endPopup();
            }

            if (ImGui.getIO().getMouseWheel() > 0) stickToBottom = false;
            else if (ImGui.getScrollY() >= ImGui.getScrollMaxY() - 1) stickToBottom = true;
            else if (ImGui.isMouseDown(0) && ImGui.isWindowFocused()) stickToBottom = false;
            if (stickToBottom) ImGui.setScrollY(rows.size() * rowHeight);
        }
        ImGui.endChild();
    }

    private int historyAt = -1;

    private final ImGuiInputTextCallback browseHistory = new ImGuiInputTextCallback() {
        @Override public void accept(ImGuiInputTextCallbackData data) {
            List<String> history = APConsole.history();
            if (history.isEmpty()) return;
            if (data.getEventKey() == ImGuiKey.UpArrow) {
                historyAt = historyAt < 0 ? history.size() - 1 : Math.max(0, historyAt - 1);
            } else if (historyAt >= 0 && ++historyAt >= history.size()) {
                historyAt = -1;
            }
            data.deleteChars(0, data.getBuf().getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
            data.insertChars(0, historyAt < 0 ? "" : history.get(historyAt));
        }
    };

    private void drawChat() {
        ImGui.setNextItemWidth(-60 * fontScale);
        if (focusChat) {
            ImGui.setKeyboardFocusHere();
            focusChat = false;
        }
        ImGui.inputTextWithHint("##chat", "Chat, !command or /command (/help)", chat,
                ImGuiInputTextFlags.CallbackHistory, browseHistory);
        boolean send = ImGui.isItemDeactivated() && enterPressed();
        ImGui.sameLine();
        send |= ImGui.button("Send");
        if (!send) return;
        String line = chat.get();
        chat.set("");
        historyAt = -1;
        focusChat = true;
        stickToBottom = true;
        APConsole.submit(line);
    }

    private static final String[] HINT_COLUMNS = {"Receiver", "Item", "Finder", "Location", "Status"};
    private static final int[] HINT_STATUSES = {APHints.PRIORITY, APHints.NO_PRIORITY, APHints.AVOID, APHints.UNSPECIFIED};
    private static final int SUGGESTIONS = 6;

    private final ImString hintItem = new ImString(128);
    private final ImBoolean hideFound = new ImBoolean(true);
    private int hintFilter = 0;
    private int sortColumn = 4;
    private boolean sortDown = false;
    private List<String> itemNames = List.of();
    private APClient itemNamesOf = null;
    private long askedAt = -1;
    private double askedTime = 0;
    private String answer = "";

    private static boolean sameText(String a, String b) { return a.equalsIgnoreCase(b); }

    private static Comparator<APHints.Hint> hintOrder(int column) {
        Comparator<String> text = String.CASE_INSENSITIVE_ORDER;
        return switch (column) {
            case 0  -> Comparator.comparing(APHints.Hint::receiverName, text);
            case 1  -> Comparator.comparing(APHints.Hint::item, text);
            case 2  -> Comparator.comparing(APHints.Hint::finderName, text);
            case 3  -> Comparator.comparing(APHints.Hint::location, text);
            default -> Comparator.comparingInt(h -> switch (h.status()) {
                case APHints.PRIORITY -> 0;
                case APHints.UNSPECIFIED -> 1;
                case APHints.NO_PRIORITY -> 2;
                case APHints.AVOID -> 3;
                default -> 4;
            });
        };
    }

    static List<APHints.Hint> hintRows(List<APHints.Hint> all, int me, boolean hideFound, int filter, int column, boolean down) {
        List<APHints.Hint> rows = new ArrayList<>();
        for (APHints.Hint h : all) {
            if (hideFound && h.found()) continue;
            if (filter == 1 && h.receiver() != me) continue;
            if (filter == 2 && h.finder() != me) continue;
            rows.add(h);
        }
        Comparator<APHints.Hint> order = hintOrder(column);
        rows.sort((down ? order.reversed() : order).thenComparing(hintOrder(1)).thenComparing(hintOrder(3)));
        return rows;
    }

    private void drawHints() {
        APClient client = APBridge.getClient();
        APConsole.State state = APConsole.state();
        List<APHints.Hint> all = APHints.hints();
        boolean connected = state == APConsole.State.CONNECTED && client != null;
        if (connected) drawHintRequest(client);
        else if (state == APConsole.State.OFFLINE && all != null) text("Offline: this is the last list received.", APConsole.ORANGE);
        if (all == null || client == null) {
            text(connected ? "Waiting for the server..." : "The hints are shown once you are connected.", APConsole.GREY);
            return;
        }

        ImGui.checkbox("Hide found", hideFound);
        String[] filters = {"All", "For me", "In my world"};
        for (int i = 0; i < filters.length; i++) {
            ImGui.sameLine();
            if (ImGui.radioButton(filters[i], hintFilter == i)) hintFilter = i;
        }
        int me = client.getSlot();
        List<APHints.Hint> rows = hintRows(all, me, hideFound.get(), hintFilter, sortColumn, sortDown);
        ImGui.sameLine();
        text(rows.size() + " of " + all.size(), APConsole.GREY);

        int flags = ImGuiTableFlags.ScrollY | ImGuiTableFlags.RowBg | ImGuiTableFlags.Borders | ImGuiTableFlags.Resizable;
        ImGui.beginDisabled(!connected);
        if (ImGui.beginTable("hints", HINT_COLUMNS.length, flags)) {
            ImGui.tableSetupScrollFreeze(0, 1);
            float[] widths = {2f, 3f, 2f, 4f, 1.6f};
            for (int i = 0; i < HINT_COLUMNS.length; i++) ImGui.tableSetupColumn(HINT_COLUMNS[i], ImGuiTableColumnFlags.WidthStretch, widths[i]);
            ImGui.tableNextRow(ImGuiTableRowFlags.Headers);
            for (int i = 0; i < HINT_COLUMNS.length; i++) {
                ImGui.tableNextColumn();
                String arrow = i != sortColumn ? "" : sortDown ? " v" : " ^";
                if (ImGui.selectable(HINT_COLUMNS[i] + arrow + "##column" + i)) {
                    sortDown = i == sortColumn && !sortDown;
                    sortColumn = i;
                }
            }
            for (int i = 0; i < rows.size(); i++) {
                APHints.Hint h = rows.get(i);
                ImGui.tableNextRow();
                ImGui.pushID(h.finder() + "/" + h.locationId());
                cell(h.receiverName(), h.receiver() == me ? APConsole.MAGENTA : APConsole.YELLOW);
                cell(h.item(), h.itemColor());
                cell(h.finderName(), h.finder() == me ? APConsole.MAGENTA : APConsole.YELLOW);
                cell(h.location(), APConsole.GREEN);
                drawHintStatus(client, h, connected && h.receiver() == me && !h.found());
                ImGui.popID();
            }
            ImGui.endTable();
        }
        ImGui.endDisabled();
    }

    private static void cell(String s, int color) {
        ImGui.tableNextColumn();
        text(s, color);
        if (ImGui.isItemHovered() && ImGui.calcTextSize(s).x > ImGui.getColumnWidth()) {
            ImGui.beginTooltip();
            ImGui.textUnformatted(s);
            ImGui.endTooltip();
        }
    }

    private static void drawHintStatus(APClient client, APHints.Hint h, boolean mayChange) {
        ImGui.tableNextColumn();
        int rgb = APHints.statusColor(h.status());
        if (!mayChange) {
            text(APHints.statusName(h.status()), rgb);
            return;
        }
        ImGui.pushStyleColor(ImGuiCol.Text, rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, 255);
        if (ImGui.selectable(APHints.statusName(h.status()) + "##status")) ImGui.openPopup("status");
        ImGui.popStyleColor();
        if (ImGui.beginPopup("status")) {
            for (int s : HINT_STATUSES) {
                if (ImGui.menuItem(APHints.statusName(s), "", s == h.status())) client.setHintStatus(h, s);
            }
            ImGui.endPopup();
        }
    }

    private void drawHintRequest(APClient client) {
        int points = APHints.points(), cost = APHints.cost(client.locationCount());
        String info = "Hint points: " + (points < 0 ? "?" : points)
                + (cost < 0 ? "" : cost == 0 ? ", hints are free" : ", a hint costs " + cost
                + (points < 0 ? "" : " (" + Math.max(0, points) / cost + " available)"));
        text(info, APConsole.WHITE);
        ImGui.setNextItemWidth(-60 * fontScale);
        ImGui.inputTextWithHint("##hintItem", "Item to ask for", hintItem, ImGuiInputTextFlags.None);
        boolean ask = ImGui.isItemDeactivated() && enterPressed();
        ImGui.sameLine();
        ask |= ImGui.button("Hint");

        String typed = hintItem.get().strip();
        if (ask && !typed.isEmpty()) {
            client.sendChat("!hint " + typed);
            hintItem.set("");
            askedAt = APConsole.version();
            askedTime = GLFW.glfwGetTime();
            answer = "Asked...";
            return;
        }
        if (askedAt >= 0 && GLFW.glfwGetTime() - askedTime < 3 && APConsole.version() > askedAt) {
            List<List<APConsole.Part>> lines = APConsole.lines();
            if (!lines.isEmpty()) answer = plain(lines.get(lines.size() - 1));
        }
        if (askedAt >= 0) {
            ImGui.pushTextWrapPos(0);
            text(answer, APConsole.GREY);
            ImGui.popTextWrapPos();
        }
        if (typed.isEmpty()) return;
        if (itemNamesOf != client) {
            itemNames = client.itemNames();
            itemNamesOf = client;
        }
        int shownNames = 0;
        for (String name : itemNames) {
            if (sameText(name, typed)) continue;
            if (!name.toLowerCase(java.util.Locale.ROOT).contains(typed.toLowerCase(java.util.Locale.ROOT))) continue;
            if (ImGui.selectable(name + "##suggestion")) hintItem.set(name);
            if (++shownNames == SUGGESTIONS) break;
        }
    }
}
